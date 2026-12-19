package io.github.rex25415.haiyu.schedule.widget

import android.content.BroadcastReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 小组件刷新广播的异步执行器：
 * 四个 provider 对自定义 `ACTION_REFRESH` 原先都在主线程同步读仓库并刷新全部实例；
 * 现改为 `goAsync()` + IO 执行，`finally` 里必定 `finish()`，异常也不会让广播接收器崩溃。
 */
internal object WidgetAsyncRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun launch(pendingResult: BroadcastReceiver.PendingResult, block: () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (_: Throwable) {
                // 小组件刷新失败不应崩溃；PendingResult 必须在 finally 收尾。
            } finally {
                pendingResult.finish()
            }
        }
    }
}
