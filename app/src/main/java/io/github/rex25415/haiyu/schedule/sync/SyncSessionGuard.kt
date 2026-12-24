package io.github.rex25415.haiyu.schedule.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 会话刚被实时证明有效后的内存新鲜期（毫秒）。 */
internal const val SESSION_WARM_TTL_MS = 90_000L

/**
 * 统一的“缓存时间戳是否仍新鲜”判断：
 * - 必须同时满足 `age >= 0` 与 `age < ttlMs`。旧实现只判断 `now - ts < ttlMs`，
 *   设备时钟回拨后 `age` 为负，会让会话 warm / options / 校历 / 空教室缓存被无限期当作新鲜；
 * - 持久化路径原本就显式拒绝未来时间戳，这里把同一规则推广到所有内存 TTL。
 */
internal fun isFresh(savedAtMs: Long, ttlMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
    val age = nowMs - savedAtMs
    return age >= 0L && age < ttlMs
}

/**
 * 会话代次 / 操作级 epoch / singleFlight / 提交锁。
 *
 * 并发模型：
 * - `sessionEpoch` 仅在退出登录、清空全部缓存（clearAllCookiesAndCache）时递增；
 *   鉴权失败触发的 `invalidateSessionCache(channel)` 不递增，避免作废同一操作正在进行的静默续期。
 * - `commitIfEpoch(epoch) { ... }` 在同一把锁内“检查代次 + 提交 Cookie/缓存”；退出登录的
 *   `withCommitLock { epoch++ ; 清空; cookieStore.clearAll() }` 也在同一把锁内执行。
 *   因此两者严格二选一：提交先发生则随后被退出清掉，退出先发生则提交看到代次变化而跳过。
 *   仅靠 `runSyncOperation` 返回时比较 epoch 无法阻止已经落地的副作用（SYNC-01）。
 * - 三张 singleFlight 表在 epoch 递增时清空（SYNC-02）：退出后新会话不会加入旧代次 in-flight。
 *   同一代次内的并发调用仍共享一次请求与失败结果（既有契约）。
 */
internal class SyncSessionGuard {
    private val commitLock = Any()
    private val sessionEpoch = AtomicLong(0L)

    internal val optionsFlights =
        ConcurrentHashMap<SyncChannel, CompletableDeferred<NativeCallResult<TermOptionsPayload>>>()
    internal val menuFlights =
        ConcurrentHashMap<SyncChannel, CompletableDeferred<DiscoveredMenuEndpoints>>()
    internal val verifyFlights =
        ConcurrentHashMap<SyncChannel, CompletableDeferred<SessionCheckResult>>()

    fun currentEpoch(): Long = sessionEpoch.get()

    private class SyncOperationEpoch(val epoch: Long) :
        AbstractCoroutineContextElement(SyncOperationEpoch) {
        companion object Key : CoroutineContext.Key<SyncOperationEpoch>
    }

    /**
     * 取得当前操作代次；不在 [SyncOperationEpoch] 上下文中时退化为当前会话代次（便于单测直接调用内部实现）。
     */
    suspend fun operationEpoch(): Long =
        currentCoroutineContext()[SyncOperationEpoch]?.epoch ?: sessionEpoch.get()

    /**
     * 安装/复用操作级 epoch，并在操作返回前再次确认代次未变；退出登录后即使结果已算好，
     * 也返回 [onAborted] 指定的“已取消”结果。注意：这里只负责返回值语义；
     * Cookie/缓存写入必须另外经过 [commitIfEpoch] 门控。
     */
    suspend fun <T> runSyncOperation(onAborted: () -> T, block: suspend () -> T): T {
        val existing = currentCoroutineContext()[SyncOperationEpoch]
        val opEpoch = existing?.epoch ?: sessionEpoch.get()
        val result = if (existing != null) {
            block()
        } else {
            withContext(SyncOperationEpoch(opEpoch)) { block() }
        }
        // N4：退出登录（代次变化）或本操作协程被取消/切走，都不得再把结果交给上层落库/展示为成功。
        return if (sessionEpoch.get() != opEpoch || !currentCoroutineContext().isActive) onAborted() else result
    }

    /**
     * 通用单飞：同通道并发调用共享一个 in-flight 结果。
     * - leader 正常完成（含失败的结果对象，如 NeedsAuth/NetworkError）→ 所有等待者拿同一结果，不会重复发包；
     * - leader 被取消或抛异常 → 等待者如果自身仍活跃，会重新尝试成为 leader 自己执行，避免被别人的取消误伤。
     */
    suspend fun <T> singleFlight(
        flights: ConcurrentHashMap<SyncChannel, CompletableDeferred<T>>,
        channel: SyncChannel,
        block: suspend () -> T
    ): T {
        while (true) {
            val mine = CompletableDeferred<T>()
            val existing = flights.putIfAbsent(channel, mine)
            if (existing != null) {
                try {
                    return existing.await()
                } catch (e: CancellationException) {
                    // 自身被取消：照常传播；若只是 leader 被取消（本协程仍活跃），重新抢当 leader。
                    currentCoroutineContext().ensureActive()
                    flights.remove(channel, existing)
                    continue
                } catch (_: Throwable) {
                    // leader 抛了普通异常：本轮不可复用，自己重试。
                    flights.remove(channel, existing)
                    continue
                }
            }
            try {
                val result = block()
                mine.complete(result)
                return result
            } catch (e: Throwable) {
                mine.completeExceptionally(e)
                throw e
            } finally {
                flights.remove(channel, mine)
            }
        }
    }

    suspend fun verifyFlight(channel: SyncChannel, block: suspend () -> SessionCheckResult): SessionCheckResult =
        singleFlight(verifyFlights, channel, block)

    suspend fun optionsFlight(
        channel: SyncChannel,
        block: suspend () -> NativeCallResult<TermOptionsPayload>
    ): NativeCallResult<TermOptionsPayload> = singleFlight(optionsFlights, channel, block)

    suspend fun menuFlight(channel: SyncChannel, block: suspend () -> DiscoveredMenuEndpoints): DiscoveredMenuEndpoints =
        singleFlight(menuFlights, channel, block)

    /** 串行化 Cookie/缓存提交与退出清空；同一线程可重入。 */
    fun <T> withCommitLock(block: () -> T): T = synchronized(commitLock, block)

    /** 必须在 [withCommitLock] 内调用。 */
    fun bumpEpochAndClearFlightsLocked() {
        sessionEpoch.incrementAndGet()
        optionsFlights.clear()
        menuFlights.clear()
        verifyFlights.clear()
    }

    /**
     * 仅当会话代次仍为 [epoch] 时，在提交锁内执行 [block]（Cookie 写入、缓存提交、warm 标记）。
     * 返回 true 表示已提交；false 表示期间发生过退出登录，调用方不得再提交/标记成功。
     */
    /**
     * 仅当会话代次仍为 [epoch]、且 [isActive]（若提供）仍为 true 时，在提交锁内执行 [block]
     * （Cookie 写入、缓存提交、warm 标记）。返回 true 表示已提交；false 表示期间发生过退出登录
     * 或调用方协程已取消，调用方不得再提交/标记成功。
     */
    fun commitIfEpoch(
        epoch: Long,
        isActive: () -> Boolean = { true },
        block: () -> Unit
    ): Boolean = synchronized(commitLock) {
        if (sessionEpoch.get() != epoch || !isActive()) {
            false
        } else {
            block()
            true
        }
    }

    /**
     * N4：协程上下文感知的提交门控。除代次外同时校验当前协程 [Job.isActive]：
     * - 被取消（非退出登录）的旧 verify / 同步请求即使阻塞响应随后才返回，也不能写 Cookie、markVerified、
     *   写 lastReadyChannel 或任何缓存（取消不会递增 sessionEpoch）；
     * - 与退出登录共用同一把提交锁与 sessionEpoch，二者仍是严格二选一。
     */
    suspend fun commitIfActive(epoch: Long, block: () -> Unit): Boolean {
        val job = currentCoroutineContext()[Job]
        return commitIfEpoch(epoch, isActive = { job?.isActive != false }, block = block)
    }

    fun isCurrent(epoch: Long): Boolean = sessionEpoch.get() == epoch
}
