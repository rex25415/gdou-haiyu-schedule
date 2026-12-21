package io.github.rex25415.haiyu.schedule.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler

/**
 * 桌面小组件“刷新”按钮的**唯一**刷新广播入口。
 *
 * 为什么单独拆出来：四个 AppWidgetProvider 为了接收系统 `APPWIDGET_UPDATE` 必须保持
 * `android:exported="true"`，之前它们同时在自己的 intent-filter/onReceive 里接受自定义
 * `ACTION_*_REFRESH`，任意已安装应用都能用显式广播触发整轮刷新（耗电/保活，无网络无写入）。
 * 现在刷新按钮的 PendingIntent 改投本接收器（manifest `exported="false"`、不声明 filter），
 * 四个 provider 的 onReceive 不再接受任何自定义 action；只删 manifest 里的 action 不够，
 * 因为显式广播可以绕过 intent-filter。
 *
 * PendingIntent 由本应用创建、以本应用身份投递，因此能送达非导出的本接收器（与通知按钮同型
 * 标准用法）；其它应用显式发来同一 action 会被系统以“not exported”拒绝。
 * 本接收器只做本地快照重绘 + 续排下一次上下课/零点刷新，不发起网络同步、不写业务数据。
 */
class WidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_REFRESH_ALL_WIDGETS) return
        val appContext = context.applicationContext
        WidgetAsyncRunner.launch(goAsync()) {
            // IR-02：启动未就绪（或 3s 超时）时保留旧桌面内容，待下次刷新自愈。
            if (AppStartup.awaitReadyBlocking(AppStartup.SYSTEM_ENTRY_WAIT_TIMEOUT_MS) == null) return@launch
            WidgetScheduleHelper.refreshAllWidgets(appContext)
            ClassReminderScheduler.scheduleMidnightWidgetRefresh(appContext)
        }
    }

    companion object {
        /** 仅由本应用四款小组件刷新按钮的 PendingIntent 使用；不导出、无 intent-filter。 */
        const val ACTION_REFRESH_ALL_WIDGETS =
            "io.github.rex25415.haiyu.schedule.ACTION_WIDGET_REFRESH_BUTTON"
    }
}
