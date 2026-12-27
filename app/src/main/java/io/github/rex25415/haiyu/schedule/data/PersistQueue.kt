package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/** 本地落盘失败的对外提示文案：与改造前 AppRepository 保持一致，UI 只收集 persistError 展示。 */
internal const val PERSIST_FAILURE_MESSAGE =
    "本地保存失败：最近的修改可能尚未写入存储，请检查存储空间后重试"

/** 默认有界退避序列：初次失败后依次等待 120ms / 400ms / 1000ms 再重试，共 1 + 3 次尝试。 */
internal val DEFAULT_PERSIST_RETRY_DELAYS_MS: List<Long> = listOf(120L, 400L, 1000L)

/** [PersistQueue.flushBlocking] 的默认等待上限：覆盖一轮完整退避（120 + 400 + 1000 = 1520ms）。 */
internal const val DEFAULT_PERSIST_FLUSH_TIMEOUT_MS: Long = 2000L

/**
 * 可单测的本地快照持久化队列（纯 Kotlin，无 Android 依赖）。
 *
 * 语义：
 * - 合并写：同一时刻最多一个 drain 在跑；[enqueue] 只更新“最新待写快照”，写盘期间到达的新快照会在本轮循环里继续写，
 *   绝不丢最新（写入成功后只有 `pending === 正在写的快照` 才清空 pending，新快照会再写一轮）；
 * - 失败保留：写失败（[persist] 返回 false 或抛异常）时快照留在 pending，通过 [onErrorChanged] 置错误文案，并在本轮内按
 *   [retryDelaysMs] 有界退避重试；重试耗尽后保留待写状态与错误并结束本轮，不会在磁盘满时忙等/卡死队列；
 * - 再次触发：之后任何 [enqueue]、[retryPersistNow] 或 [flushBlocking] 都会为最新 pending 再开一轮尝试（重置退避预算）；
 *   若在“最后一次失败尝试”期间又有新 persist/重试请求，本轮收尾时会自动再排一轮，覆盖最新触发；
 * - 成功后通过 [onErrorChanged] 清空错误；
 * - [flushBlocking] 等待 pending 清空（主线程 onStop 可调用）；在持久化线程内（drain 回调 / 注入的 executor 线程）调用
 *   不会自等死锁：drain 线程内直接返回当前是否已无待写；executor 线程上则就地接管执行这一轮 drain。
 *
 * 线程安全：内部状态由 [lock] 保护；[persist]、[onErrorChanged]、[sleeper]、[executor]、[isExecutorThread] 都在锁外调用，
 * 因此不会与 AppRepository 的 `stateLock` 形成锁嵌套。drain 单飞由 [draining] 保证。
 */
internal class PersistQueue(
    private val executor: Executor,
    private val persist: (AppDataSnapshot) -> Boolean,
    private val onErrorChanged: (String?) -> Unit = {},
    private val retryDelaysMs: List<Long> = DEFAULT_PERSIST_RETRY_DELAYS_MS,
    private val sleeper: (Long) -> Unit = { delayMs -> if (delayMs > 0L) TimeUnit.MILLISECONDS.sleep(delayMs) },
    private val isExecutorThread: () -> Boolean = { false }
) {
    private val lock = ReentrantLock()
    private val idleCondition = lock.newCondition()

    /** 最新待落盘快照；写失败后仍保留（只有确认写入磁盘后才清空）。 */
    private var pendingSnapshot: AppDataSnapshot? = null

    /** 是否已有一轮 drain 被调度/正在执行（含退避等待）。 */
    private var draining = false

    /** 当前正在执行 drain 的线程（用于 flushBlocking 防自等）。 */
    private var drainThread: Thread? = null

    /** 每次 enqueue / retryPersistNow / flushBlocking 递增：判断最后一次尝试之后是否又有新的触发。 */
    private var triggerEpoch = 0L

    /** 最近一次通过 [onErrorChanged] 回调的错误文案；与 AppRepository 的 persistError 保持一致。 */
    private var currentError: String? = null

    /** 已完成的 persist 尝试次数（成功或失败均递增），用于 waitForRetry = false 时识别首写失败。 */
    private var completedAttemptCount = 0L

    /** 最近一次已完成 persist 尝试是否成功。 */
    private var lastAttemptSucceeded = true

    /** drain 当前是否正处于失败后的退避睡眠窗口内。 */
    private var inRetryBackoff = false

    /** 是否有尚未确认落盘的快照（含写失败后保留待重试的快照）。 */
    fun hasPendingSnapshot(): Boolean {
        lock.lock()
        try {
            return pendingSnapshot != null
        } finally {
            lock.unlock()
        }
    }

    /** 当前是否有一轮 drain 在执行（含退避等待）。主要供测试/诊断。 */
    fun isDraining(): Boolean {
        lock.lock()
        try {
            return draining
        } finally {
            lock.unlock()
        }
    }

    /** 当前错误状态（与最近一次 [onErrorChanged] 回调一致）。 */
    fun currentErrorOrNull(): String? {
        lock.lock()
        try {
            return currentError
        } finally {
            lock.unlock()
        }
    }

    /**
     * 提交一份最新完整快照：覆盖任何尚未写入的旧 pending。
     * 若当前没有 drain 在跑则调度一轮；若已有 drain 在跑（含退避中），本轮循环会负责写入这份最新快照。
     */
    fun enqueue(snapshot: AppDataSnapshot) {
        var launch = false
        lock.lock()
        try {
            pendingSnapshot = snapshot
            triggerEpoch++
            if (!draining) {
                draining = true
                launch = true
            }
        } finally {
            lock.unlock()
        }
        if (launch) launchDrain()
    }

    /**
     * 立即为当前待写（或上次失败保留）的快照再试一轮，重置退避预算。
     * 无待写内容时为空操作；若已有一轮 drain 在跑，则要求其在本次尝试结束后（若仍失败/有新触发）再开一轮。
     */
    fun retryPersistNow() {
        var launch = false
        lock.lock()
        try {
            if (pendingSnapshot == null) return
            triggerEpoch++
            if (!draining) {
                draining = true
                launch = true
            }
        } finally {
            lock.unlock()
        }
        if (launch) launchDrain()
    }

    /**
     * 等待当前排队/待重试的快照落盘，最多等待 [timeoutMs] 毫秒。
     *
     * @param waitForRetry true（默认）时等待本轮有界退避重试或超时；false（主线程 onStop 快捷路径）时
     * 若当前已处于退避睡眠、或本轮首次写入失败，立即返回 false 并保留 pending 交 IO 线程继续退避。
     * @return true 表示调用返回时已无待写快照（已成功落盘）；false 表示超时，或写盘仍失败且快照保留待重试。
     * 若调用时没有待写内容，立即返回 true。若上一轮重试已耗尽，会先重新触发一轮尝试再等待。
     *
     * 不会自等死锁：
     * - 在 drain 线程（persist/onErrorChanged/sleeper 回调）内调用：有待写内容时直接返回 false，由外层 drain 继续写；
     * - 在注入的 executor 线程（例如单线程 ioExecutor 上的其它任务）内调用：若没有 drain 在跑，或 drain 只是排队还没开始，
     *   就地接管执行这一轮 drain 后再返回，不等待一个被自己阻塞的任务。
     */
    fun flushBlocking(
        timeoutMs: Long = DEFAULT_PERSIST_FLUSH_TIMEOUT_MS,
        waitForRetry: Boolean = true
    ): Boolean {
        val self = Thread.currentThread()
        val onExecutorThread = isExecutorThread()
        var launch = false
        var runInline = false
        var startCompletedAttempts = 0L
        lock.lock()
        try {
            if (pendingSnapshot == null) return true
            triggerEpoch++
            startCompletedAttempts = completedAttemptCount
            if (drainThread === self) {
                // 正在 drain 的回调里自等会死锁：不阻塞，如实返回仍有待写内容。
                return false
            }
            if (!waitForRetry && draining && inRetryBackoff) {
                // 后台 IO 线程已在上一轮失败后的退避窗口里：主线程不等待退避，交由后台继续重试与 onStart 补写。
                return false
            }
            if (!draining) {
                draining = true
                if (onExecutorThread) runInline = true else launch = true
            } else if (onExecutorThread && drainThread == null) {
                // drain 任务已排队但尚未开始，而调用方自己占着该 executor 线程：等待会让排在前面的 drain 永远轮不到。
                runInline = true
            }
        } finally {
            lock.unlock()
        }
        if (runInline) {
            drainLoop()
            if (!hasPendingSnapshot()) return true
            // 极端情况下（多线程 executor）另一线程已接管本轮 drain：继续走下面的等待逻辑，不重复写。
        }
        if (launch) launchDrain()

        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(0L))
        lock.lock()
        try {
            while (pendingSnapshot != null) {
                if (drainThread === self) return false
                // 本轮 drain 已收尾（成功会清空 pending；失败会保留 pending 且不再自动重排，等待只白等到超时）。
                if (!draining) return false
                if (!waitForRetry && (inRetryBackoff || (completedAttemptCount > startCompletedAttempts && !lastAttemptSucceeded))) {
                    return false
                }
                val remainingNanos = deadlineNanos - System.nanoTime()
                if (remainingNanos <= 0L) return false
                try {
                    idleCondition.awaitNanos(remainingNanos)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return pendingSnapshot == null
                }
            }
            return true
        } finally {
            lock.unlock()
        }
    }

    /**
     * 调度一轮 drain。进入前调用方已在锁内置 [draining] = true。
     * executor 拒绝任务（例如已关闭）时保留 pending 与错误、释放 draining，避免队列永久卡死。
     */
    private fun launchDrain() {
        var scheduledEpoch = 0L
        lock.lock()
        try {
            scheduledEpoch = triggerEpoch
        } finally {
            lock.unlock()
        }
        try {
            executor.execute { drainLoop() }
        } catch (e: Exception) {
            var relaunch = false
            var errorChanged = false
            lock.lock()
            try {
                drainThread = null
                draining = false
                errorChanged = updateErrorLocked(PERSIST_FAILURE_MESSAGE)
                if (pendingSnapshot != null && triggerEpoch != scheduledEpoch) {
                    // 调度失败与新触发并发：只在确实有新触发时再排一次，避免 executor 关闭时无限重排。
                    draining = true
                    relaunch = true
                }
                idleCondition.signalAll()
            } finally {
                lock.unlock()
            }
            if (errorChanged) notifyError(PERSIST_FAILURE_MESSAGE)
            if (relaunch) launchDrain()
        }
    }

    /**
     * 单飞 drain 循环：每次尝试开始前取最新 pending，锁外调用 [persist]。
     * - 成功：仅当 pending 仍是本次写入的同一实例时清空（写入期间到达的新快照会继续写）；
     * - 失败：置错误并按 [retryDelaysMs] 退避重试；预算用尽后退出循环，保留 pending 与错误。
     */
    private fun drainLoop() {
        val self = Thread.currentThread()
        lock.lock()
        try {
            // 同一时刻只允许一个 drain 真正执行：若已有其它线程在跑（理论上只在多线程 executor 的就地接管竞态下出现），
            // 本次任务直接退出，由正在运行的 drain 负责收尾与唤醒等待者。
            if (drainThread != null && drainThread !== self) return
            drainThread = self
        } finally {
            lock.unlock()
        }
        var retryIndex = 0
        var attemptEpoch = 0L
        var lastAttemptFailed = false
        try {
            while (true) {
                var snapshot: AppDataSnapshot? = null
                lock.lock()
                try {
                    val next = pendingSnapshot
                    if (next == null) {
                        lastAttemptFailed = false
                        break
                    }
                    snapshot = next
                    attemptEpoch = triggerEpoch
                } finally {
                    lock.unlock()
                }
                val toWrite = snapshot ?: break
                val ok = try {
                    persist(toWrite)
                } catch (e: Exception) {
                    false
                }
                if (ok) {
                    var errorChanged = false
                    lock.lock()
                    try {
                        completedAttemptCount++
                        lastAttemptSucceeded = true
                        // 只有没有更新快照覆盖时才清 pending；写盘期间到达的新快照需要再写一轮。
                        if (pendingSnapshot === toWrite) pendingSnapshot = null
                        // 必须在 signalAll() 前清 currentError，保证 flushBlocking 返回 true 时立即可见 null。
                        errorChanged = updateErrorLocked(null)
                        idleCondition.signalAll()
                    } finally {
                        lock.unlock()
                    }
                    if (errorChanged) notifyError(null)
                    retryIndex = 0
                    lastAttemptFailed = false
                    continue
                }
                var errorChanged = false
                lock.lock()
                try {
                    completedAttemptCount++
                    lastAttemptSucceeded = false
                    if (retryIndex < retryDelaysMs.size) {
                        inRetryBackoff = true
                    }
                    // 必须在 signalAll() 前置错误，保证 waitForRetry = false 返回 false 时立即可见失败文案。
                    errorChanged = updateErrorLocked(PERSIST_FAILURE_MESSAGE)
                    idleCondition.signalAll()
                } finally {
                    lock.unlock()
                }
                if (errorChanged) notifyError(PERSIST_FAILURE_MESSAGE)
                lastAttemptFailed = true
                if (retryIndex < retryDelaysMs.size) {
                    val delayMs = retryDelaysMs[retryIndex]
                    retryIndex++
                    try {
                        if (delayMs > 0L) {
                            sleeper(delayMs)
                        }
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    } finally {
                        lock.lock()
                        try {
                            inRetryBackoff = false
                        } finally {
                            lock.unlock()
                        }
                    }
                    continue
                }
                // 有界重试已耗尽：保留 pending 与错误并退出本轮（不忙等、不自动重排）。
                break
            }
        } finally {
            var relaunch = false
            lock.lock()
            try {
                inRetryBackoff = false
                drainThread = null
                draining = false
                val hasPending = pendingSnapshot != null
                // 两种需要立刻再排一轮的情况：
                // 1) 本轮成功清空 pending 后、收尾释放 draining 之前又有新 persist 到达（enqueue 看到 draining=true 没排队）；
                // 2) 本轮以失败/中断结束，但最后一次尝试期间/之后又有新 persist、retryPersistNow 或 flush，
                //    最新触发尚未被尝试（或明确要求再试）。
                if (hasPending && (!lastAttemptFailed || triggerEpoch != attemptEpoch)) {
                    draining = true
                    relaunch = true
                }
                idleCondition.signalAll()
            } finally {
                lock.unlock()
            }
            if (relaunch) launchDrain()
        }
    }

    /** 在持有 [lock] 时原子更新错误文案，避免唤醒等待者后仍短暂读到旧错误。 */
    private fun updateErrorLocked(message: String?): Boolean {
        if (currentError == message) return false
        currentError = message
        return true
    }

    /** 回调在锁外执行，且回调异常不影响 drain 循环。 */
    private fun notifyError(message: String?) {
        try {
            onErrorChanged(message)
        } catch (e: Exception) {
            // 状态回调失败不应中断持久化；错误状态本身仍记录在 currentError。
        }
    }
}
