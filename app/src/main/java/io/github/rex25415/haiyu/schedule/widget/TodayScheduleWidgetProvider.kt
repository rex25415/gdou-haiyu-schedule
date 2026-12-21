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
import java.time.LocalDateTime

class TodayScheduleWidgetProvider : AppWidgetProvider() {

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
        // 只接管系统受保护的 APPWIDGET_UPDATE（加桌/重启/launcher 周期刷新）。
        // 刷新按钮的自定义 action 已迁到非导出 WidgetRefreshReceiver，这里不再接受任何自定义 action，
        // 防止任意应用显式广播拉起进程/触发整轮刷新。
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
            val cn = ComponentName(context, TodayScheduleWidgetProvider::class.java)
            return manager.getAppWidgetIds(cn).isNotEmpty()
        }

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val cn = ComponentName(context, TodayScheduleWidgetProvider::class.java)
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
            val now = LocalDateTime.now()

            // Click root -> launch MainActivity
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val launchPi = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // 应用锁开启且“跟随应用锁”时：整体替换为独立占位布局，不写入任何课程/考试详情字段。
            // 占位布局里根本没有详情 id，从结构上保证旧文本不会残留；点按仍进 App 由应用锁拦截。
            if (shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock)) {
                val privacy = RemoteViews(context.packageName, R.layout.widget_today_privacy)
                val copy = buildWidgetPrivacyModel(WidgetKind.TODAY)
                privacy.setTextViewText(R.id.privacy_badge, copy.badge)
                privacy.setTextViewText(R.id.privacy_title, copy.title)
                privacy.setTextViewText(R.id.privacy_hint, copy.hint)
                privacy.setOnClickPendingIntent(R.id.privacy_root, launchPi)
                appWidgetManager.updateAppWidget(appWidgetId, privacy)
                return
            }

            val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
            views.setOnClickPendingIntent(R.id.widget_root, launchPi)

            // Click refresh -> 非导出 WidgetRefreshReceiver（只做本地重绘，不触发网络同步）
            val refreshIntent = Intent(context, WidgetRefreshReceiver::class.java).apply {
                action = WidgetRefreshReceiver.ACTION_REFRESH_ALL_WIDGETS
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                1,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPi)

            val model = buildTodayWidgetModel(snapshot, now)
            views.setTextViewText(R.id.widget_title, model.headerTitle)
            views.setTextViewText(R.id.widget_week_badge, model.weekBadge)

            val rowIds = listOf(
                Triple(R.id.widget_row_1, R.id.widget_time_1, Pair(R.id.widget_name_1, R.id.widget_loc_1)),
                Triple(R.id.widget_row_2, R.id.widget_time_2, Pair(R.id.widget_name_2, R.id.widget_loc_2)),
                Triple(R.id.widget_row_3, R.id.widget_time_3, Pair(R.id.widget_name_3, R.id.widget_loc_3)),
                Triple(R.id.widget_row_4, R.id.widget_time_4, Pair(R.id.widget_name_4, R.id.widget_loc_4))
            )

            if (model.emptyText != null) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty, model.emptyText)
                rowIds.forEach { views.setViewVisibility(it.first, View.GONE) }
                views.setViewVisibility(R.id.widget_more, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_empty, View.GONE)
                rowIds.forEachIndexed { index, (rowId, timeId, nameLoc) ->
                    val row = model.visibleRows.getOrNull(index)
                    if (row == null) {
                        views.setViewVisibility(rowId, View.GONE)
                    } else {
                        views.setViewVisibility(rowId, View.VISIBLE)
                        views.setTextViewText(timeId, "${row.startTime}\n${row.endTime}")
                        views.setTextViewText(nameLoc.first, row.titleText)
                        views.setTextViewText(nameLoc.second, row.subText)
                    }
                }
                val footer = model.footerText
                if (footer != null) {
                    views.setViewVisibility(R.id.widget_more, View.VISIBLE)
                    views.setTextViewText(R.id.widget_more, footer)
                } else {
                    views.setViewVisibility(R.id.widget_more, View.GONE)
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
