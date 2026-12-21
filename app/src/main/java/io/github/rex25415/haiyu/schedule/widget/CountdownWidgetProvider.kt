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

/**
 * 桌面小组件 2：「海屿考试与 DDL 倒计时」（自动深浅色适配，聚合展示最近 3 条考试与待办截止倒计时）
 */
class CountdownWidgetProvider : AppWidgetProvider() {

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
            val cn = ComponentName(context, CountdownWidgetProvider::class.java)
            return manager.getAppWidgetIds(cn).isNotEmpty()
        }

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val cn = ComponentName(context, CountdownWidgetProvider::class.java)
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

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val launchPi = PendingIntent.getActivity(
                context,
                10,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // 应用锁开启且“跟随应用锁”：整体替换为独立占位布局，不写入考试/DDL 任何字段。
            if (shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock)) {
                val privacy = RemoteViews(context.packageName, R.layout.widget_countdown_privacy)
                val copy = buildWidgetPrivacyModel(WidgetKind.COUNTDOWN)
                privacy.setTextViewText(R.id.privacy_badge, copy.badge)
                privacy.setTextViewText(R.id.privacy_title, copy.title)
                privacy.setTextViewText(R.id.privacy_hint, copy.hint)
                privacy.setOnClickPendingIntent(R.id.privacy_root, launchPi)
                appWidgetManager.updateAppWidget(appWidgetId, privacy)
                return
            }

            val views = RemoteViews(context.packageName, R.layout.widget_countdown)
            views.setOnClickPendingIntent(R.id.cd_widget_root, launchPi)

            val refreshIntent = Intent(context, WidgetRefreshReceiver::class.java).apply {
                action = WidgetRefreshReceiver.ACTION_REFRESH_ALL_WIDGETS
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                11,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.cd_widget_refresh, refreshPi)

            val model = buildCountdownWidgetModel(snapshot, now)
            views.setTextViewText(R.id.cd_widget_badge, model.totalLabel)

            val rowIds = listOf(
                Triple(R.id.cd_row_1, R.id.cd_badge_1, Pair(R.id.cd_title_1, R.id.cd_sub_1)),
                Triple(R.id.cd_row_2, R.id.cd_badge_2, Pair(R.id.cd_title_2, R.id.cd_sub_2)),
                Triple(R.id.cd_row_3, R.id.cd_badge_3, Pair(R.id.cd_title_3, R.id.cd_sub_3))
            )

            if (model.rows.isEmpty()) {
                views.setViewVisibility(R.id.cd_widget_empty, View.VISIBLE)
                rowIds.forEach { views.setViewVisibility(it.first, View.GONE) }
            } else {
                views.setViewVisibility(R.id.cd_widget_empty, View.GONE)
                rowIds.forEachIndexed { idx, (rowId, badgeId, textPair) ->
                    val row = model.visibleRows.getOrNull(idx)
                    if (row == null) {
                        views.setViewVisibility(rowId, View.GONE)
                    } else {
                        views.setViewVisibility(rowId, View.VISIBLE)
                        views.setTextViewText(badgeId, row.badgeText)
                        views.setTextViewText(textPair.first, row.titleText)
                        views.setTextViewText(textPair.second, row.subText)
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
