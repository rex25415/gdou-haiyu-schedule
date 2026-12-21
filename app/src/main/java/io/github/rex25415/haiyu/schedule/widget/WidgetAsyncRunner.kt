package io.github.rex25415.haiyu.schedule.widget

import android.content.BroadcastReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 小组件刷新广播的异步执行器（WP-B 后入口收敛为两类）：
 * - 四个 provider 只接管系统受保护的 `APPWIDGET_UPDATE`（加桌/重启/launcher 周期刷新）；
 * - 刷新按钮的本地重绘走非导出 [WidgetRefreshReceiver]。
 * 两者都通过 `goAsync()` + IO 执行，主线程只读出 action；`finally` 里必定 `finish()`，
 * 异常也不会让广播接收器崩溃。自定义刷新 action 不再被任何导出组件接受。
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
