package io.github.rex25415.haiyu.schedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import io.github.rex25415.haiyu.schedule.MainActivity
import io.github.rex25415.haiyu.schedule.R
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.ui.AppShortcut
import java.time.LocalDateTime

/** 纯路由策略：按倒计时首行前缀决定点击小组件时直达 DDL 或考试页；空列表默认进考试页。 */
internal fun resolveCountdownLaunchShortcut(firstRowTitle: String?): AppShortcut =
    if (firstRowTitle?.startsWith("DDL｜") == true) AppShortcut.OPEN_DDL_LIST else AppShortcut.OPEN_EXAMS

/** 区分不同深链目标的 PendingIntent requestCode，避免 FLAG_UPDATE_CURRENT 互相覆盖。 */
internal fun countdownLaunchRequestCode(shortcut: AppShortcut): Int = when (shortcut) {
    AppShortcut.OPEN_DDL_LIST -> 12
    else -> 10
}

/**
 * 桌面小组件 2：「海屿考试与 DDL 倒计时」（自动深浅色适配，聚合展示最近 3 条考试与待办截止倒计时）
 */
class CountdownWidgetProvider : AppWidgetProvider() {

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

            // 应用锁开启且“跟随应用锁”：整体替换为独立占位布局，不写入考试/DDL 任何字段，
            // 深链也固定指向 exams，避免通过 Intent extra 侧信道泄露首条数据类型。
            if (shouldRedactWidgetDetails(settings.appLockEnabled, settings.widgetFollowsAppLock)) {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(AppShortcut.EXTRA_KEY, AppShortcut.OPEN_EXAMS.intentKey)
                }
                val launchPi = PendingIntent.getActivity(
                    context,
                    13,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val privacy = RemoteViews(context.packageName, R.layout.widget_countdown_privacy)
                val copy = buildWidgetPrivacyModel(WidgetKind.COUNTDOWN)
                privacy.setTextViewText(R.id.privacy_badge, copy.badge)
                privacy.setTextViewText(R.id.privacy_title, copy.title)
                privacy.setTextViewText(R.id.privacy_hint, copy.hint)
                privacy.setOnClickPendingIntent(R.id.privacy_root, launchPi)
                appWidgetManager.updateAppWidget(appWidgetId, privacy)
                return
            }

            val model = buildCountdownWidgetModel(snapshot, now)
            val targetShortcut = resolveCountdownLaunchShortcut(model.visibleRows.firstOrNull()?.titleText)
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AppShortcut.EXTRA_KEY, targetShortcut.intentKey)
            }
            val launchPi = PendingIntent.getActivity(
                context,
                countdownLaunchRequestCode(targetShortcut),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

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

            views.setTextViewText(R.id.cd_widget_badge, model.totalLabel)

            val rowIds = listOf(
                Triple(R.id.cd_row_1, R.id.cd_rail_1 to R.id.cd_badge_1, Pair(R.id.cd_title_1, R.id.cd_sub_1)),
                Triple(R.id.cd_row_2, R.id.cd_rail_2 to R.id.cd_badge_2, Pair(R.id.cd_title_2, R.id.cd_sub_2)),
                Triple(R.id.cd_row_3, R.id.cd_rail_3 to R.id.cd_badge_3, Pair(R.id.cd_title_3, R.id.cd_sub_3))
            )

            val urgentTextColor = ContextCompat.getColor(context, R.color.widget_urgent_text)
            val normalTextColor = ContextCompat.getColor(context, R.color.widget_normal_pill_text)
            val urgentDayColor = 0xFF7A3408.toInt()
            val urgentNightColor = 0xFFF7DCAC.toInt()
            val normalDayColor = 0xFF14483F.toInt()
            val normalNightColor = 0xFFA5DDD1.toInt()

            if (model.rows.isEmpty()) {
                views.setViewVisibility(R.id.cd_widget_empty, View.VISIBLE)
                rowIds.forEach { views.setViewVisibility(it.first, View.GONE) }
            } else {
                views.setViewVisibility(R.id.cd_widget_empty, View.GONE)
                rowIds.forEachIndexed { idx, (rowId, railBadgePair, textPair) ->
                    val row = model.visibleRows.getOrNull(idx)
                    if (row == null) {
                        views.setViewVisibility(rowId, View.GONE)
                    } else {
                        val (railId, badgeId) = railBadgePair
                        val isUrgent = isUrgentCountdownBadge(row.badgeText)
                        views.setViewVisibility(rowId, View.VISIBLE)
                        views.setInt(
                            railId,
                            "setBackgroundResource",
                            if (isUrgent) R.drawable.widget_rail_brass else R.drawable.widget_rail_pine
                        )
                        views.setInt(
                            badgeId,
                            "setBackgroundResource",
                            if (isUrgent) R.drawable.widget_pill_urgent_bg else R.drawable.widget_pill_bg
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            views.setColorInt(
                                badgeId,
                                "setTextColor",
                                if (isUrgent) urgentDayColor else normalDayColor,
                                if (isUrgent) urgentNightColor else normalNightColor
                            )
                        } else {
                            views.setTextColor(badgeId, if (isUrgent) urgentTextColor else normalTextColor)
                        }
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
