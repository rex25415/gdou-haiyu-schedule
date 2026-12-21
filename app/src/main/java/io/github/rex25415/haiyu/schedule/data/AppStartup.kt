package io.github.rex25415.haiyu.schedule.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 进程级启动状态（IR-02 最小安全异步启动）。
 *
 * - [Loading]：壳阶段。此时没有任何 AppRepository 单例暴露，任何路径都拿不到空/默认快照；
 * - [Ready]：主快照（含迁移写回）与安全快照摘要都已在 IO 读完、AppRepository 已构造并安装；
 * - [Failed]：启动读取抛出异常（不写盘、不建空 repo）；UI 显示错误壳 + 重试，系统入口跳过本次动作。
 *
 * 线程约定：
 * - [start] 只在主线程（HaiyuApplication.onCreate / MainActivity.onCreate 兜底）调用，**只调度 IO，不做 IO**；
 * - [awaitReady] 供 IO 协程（接收器等）挂起等待；[awaitReadyBlocking] 供已有后台线程（小组件 goAsync 等）
 *   以有界等待接入；主线程禁止调用阻塞版（Compose 用 [bootState]）。
 */
sealed interface AppBootState {
    data object Loading : AppBootState
    data class Ready(val repository: AppRepository) : AppBootState
    data class Failed(val reason: String) : AppBootState
}

internal object AppStartup {
    private const val TAG = "HaiyuBoot"

    /** 系统入口（接收器/小组件 goAsync）等待启动完成的统一上限；超时=跳过本次、保留旧闹钟/旧 widget，不按空状态行事。 */
    const val SYSTEM_ENTRY_WAIT_TIMEOUT_MS: Long = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _bootState = MutableStateFlow<AppBootState>(AppBootState.Loading)
    val bootState: StateFlow<AppBootState> = _bootState.asStateFlow()

    /**
     * Ready/Failed 任一落定即放行，供阻塞等待的后台线程尽早返回（Ready 返回 repo，Failed 返回 null）。
     * 每次 attempt（含 Failed 后 retry）都换一个新的 latch：旧实现 latch 归零后 retry 期间的新等待者
     * 会立即误判为失败（P2-1）。
     */
    @Volatile
    private var settledLatch = CountDownLatch(1)
    private val startLock = Any()

    @Volatile
    private var started = false
    private var attempt: Deferred<Unit>? = null

    fun start(context: Context) {
        if (started) return
        synchronized(startLock) {
            if (started) return
            started = true
            val appContext = context.applicationContext
            val latch = settledLatch
            attempt = scope.async { runBoot(appContext, latch) }
        }
    }

    /** Failed 后由 UI 错误壳的「重试」调用：重新跑一次启动加载（不修改任何数据文件）。 */
    fun retry(context: Context) {
        synchronized(startLock) {
            if (_bootState.value is AppBootState.Ready) return
            if (attempt?.isActive == true) return
            started = true
            val appContext = context.applicationContext
            val latch = CountDownLatch(1)
            settledLatch = latch
            // P2-A：先换新 latch 再发布 Loading，避免「已 Loading 但仍读到旧零 latch」的窄窗口。
            _bootState.value = AppBootState.Loading
            attempt = scope.async { runBoot(appContext, latch) }
        }
    }

    private fun runBoot(context: Context, latch: CountDownLatch) {
        val startedAt = SystemClock.elapsedRealtime()
        try {
            val payload = AppBootLoader.load(context.filesDir)
            val repository = AppRepository(context, payload.snapshot, payload.safetyInfo)
            AppRepository.installInstance(repository)
            // 镜像自愈：把当前（可能是刚迁移过的）设置写回 BootPrefs，供下次冷启动首帧使用。
            BootPrefs(context).syncFrom(payload.snapshot)
            _bootState.value = AppBootState.Ready(repository)
            latch.countDown()
            Log.i(
                TAG,
                "boot_ready totalMs=${SystemClock.elapsedRealtime() - startedAt} mainBytes=${payload.mainFileBytes} " +
                    "tmpBytes=${payload.tmpFileBytes} safetyLoaded=${payload.safetyInfo != null}"
            )
        } catch (t: Throwable) {
            _bootState.value = AppBootState.Failed(t.message ?: t.javaClass.simpleName)
            latch.countDown()
            Log.e(TAG, "boot_failed", t)
        }
    }

    /** 挂起等待启动落定（有超时）；Failed/超时返回 null。系统入口拿到 null 必须跳过本次动作。 */
    suspend fun awaitReady(
        context: Context,
        timeoutMs: Long = SYSTEM_ENTRY_WAIT_TIMEOUT_MS
    ): AppRepository? {
        start(context)
        val settled = withTimeoutOrNull(timeoutMs.coerceAtLeast(0L)) {
            bootState.first { it !is AppBootState.Loading }
        } ?: return null
        return (settled as? AppBootState.Ready)?.repository
    }

    /** 阻塞等待启动落定（仅后台线程可用；有上限）。Ready 后立即返回。 */
    fun awaitReadyBlocking(timeoutMs: Long = SYSTEM_ENTRY_WAIT_TIMEOUT_MS): AppRepository? {
        readyOrNull()?.let { return it }
        val latch = settledLatch
        return try {
            if (latch.await(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)) readyOrNull() else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    /** 仅当 Ready 时返回仓库；Loading/Failed 返回 null（调用方必须处理 null，绝不回退到空快照）。 */
    fun readyOrNull(): AppRepository? = AppRepository.instanceOrNull()
}
