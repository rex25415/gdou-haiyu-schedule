package io.github.rex25415.haiyu.schedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.rex25415.haiyu.schedule.MainActivity
import io.github.rex25415.haiyu.schedule.R
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler

/**
 * 桌面小组件 4：「海屿极简方卡（2×2）」— 不占桌面宽幅，一眼看清状态、课名、教室与上下课时间
 */
class CompactSquareWidgetProvider : AppWidgetProvider() {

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
            val cn = ComponentName(context, CompactSquareWidgetProvider::class.java)
            return manager.getAppWidgetIds(cn).isNotEmpty()
        }

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val cn = ComponentName(context, CompactSquareWidgetProvider::class.java)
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
                30,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // 应用锁开启且“跟随应用锁”：整体替换为独立占位布局，不写入课程名/地点/时间任何字段。
            if (shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock)) {
                val privacy = RemoteViews(context.packageName, R.layout.widget_compact_square_privacy)
                val copy = buildWidgetPrivacyModel(WidgetKind.COMPACT_SQUARE)
                privacy.setTextViewText(R.id.privacy_badge, copy.badge)
                privacy.setTextViewText(R.id.privacy_title, copy.title)
                privacy.setTextViewText(R.id.privacy_hint, copy.hint)
                privacy.setOnClickPendingIntent(R.id.privacy_root, launchPi)
                appWidgetManager.updateAppWidget(appWidgetId, privacy)
                return
            }

            val summary = WidgetScheduleHelper.resolveFocusClassSummary(snapshot)
            val views = RemoteViews(context.packageName, R.layout.widget_compact_square)
            views.setOnClickPendingIntent(R.id.cs_widget_root, launchPi)

            val refreshIntent = Intent(context, WidgetRefreshReceiver::class.java).apply {
                action = WidgetRefreshReceiver.ACTION_REFRESH_ALL_WIDGETS
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                31,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.cs_refresh, refreshPi)

            views.setTextViewText(R.id.cs_status_badge, summary.badge)
            views.setTextViewText(R.id.cs_week_label, summary.compactHeaderMeta)
            views.setTextViewText(R.id.cs_course_name, summary.primaryTitle)
            views.setTextViewText(R.id.cs_location, summary.highlightLocation)
            views.setTextViewText(R.id.cs_section_meta, summary.compactSectionMeta)
            views.setTextViewText(R.id.cs_time_text, summary.compactTimeOnly)
            if (summary.footerBadge.isNotBlank()) {
                views.setViewVisibility(R.id.cs_footer_tag, View.VISIBLE)
                views.setTextViewText(R.id.cs_footer_tag, summary.footerBadge)
            } else {
                views.setViewVisibility(R.id.cs_footer_tag, View.GONE)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
