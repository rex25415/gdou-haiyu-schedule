package io.github.rex25415.haiyu.schedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.rex25415.haiyu.schedule.MainActivity
import io.github.rex25415.haiyu.schedule.R
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler

/**
 * 桌面小组件 3：「海屿下一节课（极简 4×1）」— 单行深浅自适应，不占桌面空间，一眼看清下一节课与教室
 */
class NextClassWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { id ->
            updateWidget(context, appWidgetManager, id)
        }
        // 新添加的小组件要立刻纳入「跨零点 / 上下课切换」的轻量闹钟排程
        ClassReminderScheduler.scheduleMidnightWidgetRefresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        // 只接管系统受保护的 APPWIDGET_UPDATE；刷新按钮的自定义 action 由非导出 WidgetRefreshReceiver 处理。
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) {
            val appContext = context.applicationContext
            WidgetAsyncRunner.launch(goAsync()) {
                // IR-02：启动/迁移未就绪（或 3s 超时）时不按空状态刷新；保留旧桌面内容，下次触发自愈。
                if (AppStartup.awaitReadyBlocking(AppStartup.SYSTEM_ENTRY_WAIT_TIMEOUT_MS) == null) return@launch
                refreshAllWidgets(appContext)
                ClassReminderScheduler.scheduleMidnightWidgetRefresh(appContext)
            }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {

        fun hasAnyWidget(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            val cn = ComponentName(context, NextClassWidgetProvider::class.java)
            return manager.getAppWidgetIds(cn).isNotEmpty()
        }

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val cn = ComponentName(context, NextClassWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(cn)
            ids.forEach { id ->
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val snapshot = AppRepository.getInstance(context).state.value
            val settings = snapshot.settings

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val launchPi = PendingIntent.getActivity(
                context,
                20,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // 应用锁开启且“跟随应用锁”：整体替换为独立占位布局，不写入课程名/地点/时间任何字段。
            if (shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock)) {
                val privacy = RemoteViews(context.packageName, R.layout.widget_next_class_privacy)
                val copy = buildWidgetPrivacyModel(WidgetKind.NEXT_CLASS)
                privacy.setTextViewText(R.id.privacy_badge, copy.badge)
                privacy.setTextViewText(R.id.privacy_title, copy.title)
                privacy.setTextViewText(R.id.privacy_hint, copy.hint)
                privacy.setOnClickPendingIntent(R.id.privacy_root, launchPi)
                appWidgetManager.updateAppWidget(appWidgetId, privacy)
                return
            }

            val summary = WidgetScheduleHelper.resolveFocusClassSummary(snapshot)
            val views = RemoteViews(context.packageName, R.layout.widget_next_class)
            views.setOnClickPendingIntent(R.id.nc_widget_root, launchPi)

            val refreshIntent = Intent(context, WidgetRefreshReceiver::class.java).apply {
                action = WidgetRefreshReceiver.ACTION_REFRESH_ALL_WIDGETS
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                21,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.nc_refresh, refreshPi)

            views.setTextViewText(R.id.nc_status_badge, summary.badge)
            views.setTextViewText(R.id.nc_title, summary.oneLineTitle)
            views.setTextViewText(R.id.nc_subtitle, summary.oneLineSubtitle)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
