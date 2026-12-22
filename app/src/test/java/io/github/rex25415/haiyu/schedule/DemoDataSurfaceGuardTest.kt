package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.reminder.ACTION_DAILY_BRIEFING
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.reminder.shouldDeliverScheduledReminder
import io.github.rex25415.haiyu.schedule.reminder.shouldScheduleDailyBriefing
import io.github.rex25415.haiyu.schedule.reminder.shouldScheduleRealWorldReminders
import io.github.rex25415.haiyu.schedule.widget.DEMO_WIDGET_BADGE
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import io.github.rex25415.haiyu.schedule.widget.buildCountdownWidgetModel
import io.github.rex25415.haiyu.schedule.widget.buildTodayWidgetModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 示例态（settings.demoDataActive）系统出口可信度：
 * - 提醒/每日简报不排程、不投递，但用户开关原值不变；退出示例/真实数据后自动恢复；
 * - 四款桌面小组件有清晰可见的「示例」徽标，且真实数据文案不变；
 * - 首页「数据已 N 天未同步」不在示例态出现，真实数据 7/8 天边界不变。
 */
class DemoDataSurfaceGuardTest {

    private val baseSettings = AppSettings(
        campus = GdouCampus.HAIBIN,
        semesterStartDate = "2026-08-31",
        totalWeeks = 20
    )

    private fun snapshot(demo: Boolean) = AppDataSnapshot(
        courses = listOf(
            CourseItem(
                name = "电路原理",
                teacher = "陈老师",
                location = "实验楼401",
                dayOfWeek = 1,
                startSection = 3,
                endSection = 4,
                weeks = (1..16).toList()
            )
        ),
        exams = listOf(
            ExamItem(
                courseName = "高等数学",
                examTimeRaw = "2026-09-07(09:00-11:00)",
                location = "考场A",
                seatNumber = "1",
                examType = "期末考试"
            )
        ),
        tasks = listOf(
            TodoTaskItem(
                title = "示例作业",
                courseName = "电路原理",
                dueDate = "2026-09-08"
            )
        ),
        settings = baseSettings.copy(demoDataActive = demo)
    )

    // ------------------------------------------------------------ 提醒/简报排程与投递

    @Test
    fun demoState_suppressesReminderAndBriefingScheduling_butPreservesUserSwitches() {
        // 示例态：即使用户开关为 true，也不排真实提醒/简报。
        assertFalse(shouldScheduleRealWorldReminders(demoDataActive = true, reminderEnabled = true))
        assertFalse(shouldScheduleDailyBriefing(demoDataActive = true, dailyBriefingEnabled = true))
        // 真正关闭开关时仍不排（旧行为不变）。
        assertFalse(shouldScheduleRealWorldReminders(demoDataActive = false, reminderEnabled = false))
        assertFalse(shouldScheduleDailyBriefing(demoDataActive = false, dailyBriefingEnabled = false))
        // 真实数据：按开关原值排程。
        assertTrue(shouldScheduleRealWorldReminders(demoDataActive = false, reminderEnabled = true))
        assertTrue(shouldScheduleDailyBriefing(demoDataActive = false, dailyBriefingEnabled = true))
        // 门控只读 demoDataActive，不修改开关本身；退出示例（false）后同样的 true 立即恢复。
        val before = baseSettings.copy(demoDataActive = true, reminderEnabled = true, dailyBriefingEnabled = true)
        assertEquals(true, before.reminderEnabled)
        assertEquals(true, before.dailyBriefingEnabled)
        val afterExit = before.copy(demoDataActive = false)
        assertTrue(shouldScheduleRealWorldReminders(afterExit.demoDataActive, afterExit.reminderEnabled))
        assertTrue(shouldScheduleDailyBriefing(afterExit.demoDataActive, afterExit.dailyBriefingEnabled))
    }

    @Test
    fun demoState_dropsAlreadyQueuedContentReminders_butKeepsWidgetAndSystemRefreshActions() {
        val contentActions = listOf(
            ClassReminderScheduler.ACTION_CLASS_REMINDER,
            ClassReminderScheduler.ACTION_DDL_REMINDER,
            ClassReminderScheduler.ACTION_EXAM_REMINDER,
            ACTION_DAILY_BRIEFING
        )
        for (action in contentActions) {
            assertFalse(
                "demo must drop queued $action",
                shouldDeliverScheduledReminder(
                    action = action,
                    demoDataActive = true,
                    reminderEnabled = true,
                    dailyBriefingEnabled = true
                )
            )
            assertTrue(
                "real data must keep $action",
                shouldDeliverScheduledReminder(
                    action = action,
                    demoDataActive = false,
                    reminderEnabled = true,
                    dailyBriefingEnabled = true
                )
            )
        }
        // 小组件午夜刷新 / 开机与时间变更重排等非内容投递 action 不受示例态影响。
        val otherActions = listOf(
            ClassReminderScheduler.ACTION_MIDNIGHT_WIDGET_REFRESH,
            android.content.Intent.ACTION_BOOT_COMPLETED,
            android.content.Intent.ACTION_MY_PACKAGE_REPLACED,
            android.content.Intent.ACTION_TIME_CHANGED,
            android.content.Intent.ACTION_TIMEZONE_CHANGED,
            android.content.Intent.ACTION_DATE_CHANGED,
            android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            null
        )
        for (action in otherActions) {
            assertTrue(
                "non-delivery action $action must not be dropped by demo gate",
                shouldDeliverScheduledReminder(
                    action = action,
                    demoDataActive = true,
                    reminderEnabled = false,
                    dailyBriefingEnabled = false
                )
            )
        }
    }

    @Test
    fun deliveryGate_combinesDemoStateAndUserSwitches_forEachContentAction() {
        val reminderActions = listOf(
            ClassReminderScheduler.ACTION_CLASS_REMINDER,
            ClassReminderScheduler.ACTION_DDL_REMINDER,
            ClassReminderScheduler.ACTION_EXAM_REMINDER
        )
        for (action in reminderActions) {
            for (demo in listOf(false, true)) {
                for (reminder in listOf(false, true)) {
                    for (briefing in listOf(false, true)) {
                        val expected = reminder && !demo
                        assertEquals(
                            "action=$action demo=$demo reminder=$reminder briefing=$briefing",
                            expected,
                            shouldDeliverScheduledReminder(action, demo, reminder, briefing)
                        )
                    }
                }
            }
            // 只开每日简报不能放行提醒类；只关简报不影响提醒类；示例态开关全开也不送。
            assertFalse(shouldDeliverScheduledReminder(action, demoDataActive = false, reminderEnabled = false, dailyBriefingEnabled = true))
            assertTrue(shouldDeliverScheduledReminder(action, demoDataActive = false, reminderEnabled = true, dailyBriefingEnabled = false))
            assertFalse(shouldDeliverScheduledReminder(action, demoDataActive = true, reminderEnabled = true, dailyBriefingEnabled = true))
        }

        for (demo in listOf(false, true)) {
            for (reminder in listOf(false, true)) {
                for (briefing in listOf(false, true)) {
                    val expected = briefing && !demo
                    assertEquals(
                        "briefing demo=$demo reminder=$reminder briefing=$briefing",
                        expected,
                        shouldDeliverScheduledReminder(ACTION_DAILY_BRIEFING, demo, reminder, briefing)
                    )
                }
            }
        }
        // 每日简报不受提醒开关影响；示例态一律不展示。
        assertTrue(shouldDeliverScheduledReminder(ACTION_DAILY_BRIEFING, demoDataActive = false, reminderEnabled = false, dailyBriefingEnabled = true))
        assertFalse(shouldDeliverScheduledReminder(ACTION_DAILY_BRIEFING, demoDataActive = true, reminderEnabled = true, dailyBriefingEnabled = true))

        // 非内容投递 action 与三个门控都无关，照常处理。
        val otherActions = listOf(
            null,
            ClassReminderScheduler.ACTION_MIDNIGHT_WIDGET_REFRESH,
            android.content.Intent.ACTION_BOOT_COMPLETED
        )
        for (action in otherActions) {
            for (demo in listOf(false, true)) {
                for (reminder in listOf(false, true)) {
                    for (briefing in listOf(false, true)) {
                        assertTrue(
                            "non-delivery action=$action demo=$demo reminder=$reminder briefing=$briefing",
                            shouldDeliverScheduledReminder(action, demo, reminder, briefing)
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ 四款桌面小组件

    @Test
    fun demoState_allFourWidgetModelsShowDemoBadge_whileRealDataKeepsOriginalCopy() {
        val at = LocalDateTime.of(2026, 9, 7, 8, 30) // 周一第 2 周，考试 09:00 未开始
        val demo = snapshot(demo = true)
        val real = snapshot(demo = false)

        // Today（4×2）：头部周次徽标「第2周」→「示例」；课程行仍正常展示。
        val demoToday = buildTodayWidgetModel(demo, at)
        val realToday = buildTodayWidgetModel(real, at)
        assertEquals(DEMO_WIDGET_BADGE, demoToday.weekBadge)
        assertEquals("第2周", realToday.weekBadge)
        assertEquals(realToday.rows, demoToday.rows)

        // Today 明日预告分支与空/待同步分支也必须带「示例」，避免换一天标识消失。
        val demoTomorrow = buildTodayWidgetModel(demo, LocalDateTime.of(2026, 9, 6, 21, 0))
        assertEquals(DEMO_WIDGET_BADGE, demoTomorrow.weekBadge)
        val realTomorrow = buildTodayWidgetModel(real, LocalDateTime.of(2026, 9, 6, 21, 0))
        assertEquals("明日早课", realTomorrow.weekBadge)
        val demoEmpty = snapshot(demo = true).copy(courses = emptyList())
        assertEquals(DEMO_WIDGET_BADGE, buildTodayWidgetModel(demoEmpty, at).weekBadge)
        assertEquals("待同步", buildTodayWidgetModel(real.copy(courses = emptyList()), at).weekBadge)

        // Countdown（4×2）：头部「共 N 项」→「示例」；行内容不变，避免桌面把示例 DDL/考试当真实倒计时。
        val demoCountdown = buildCountdownWidgetModel(demo, at)
        val realCountdown = buildCountdownWidgetModel(real, at)
        assertEquals(DEMO_WIDGET_BADGE, demoCountdown.totalLabel)
        assertEquals("共 ${realCountdown.totalCount} 项", realCountdown.totalLabel)
        assertTrue(realCountdown.totalLabel.startsWith("共 "))
        assertEquals(realCountdown.rows, demoCountdown.rows)
        assertTrue(demoCountdown.totalCount > 0)

        // NextClass（4×1）与 CompactSquare（2×2）共用 FocusClassSummary：左上角状态徽标「下一节」→「示例」。
        val demoFocus = WidgetScheduleHelper.resolveFocusClassSummary(demo, at)
        val realFocus = WidgetScheduleHelper.resolveFocusClassSummary(real, at)
        assertEquals(DEMO_WIDGET_BADGE, demoFocus.badge)
        assertEquals("下一节", realFocus.badge)
        assertEquals(realFocus.primaryTitle, demoFocus.primaryTitle)
        assertEquals(realFocus.highlightLocation, demoFocus.highlightLocation)
        assertEquals(realFocus.oneLineSubtitle, demoFocus.oneLineSubtitle)
    }

    @Test
    fun exitingDemoRestoresNormalWidgetBadges() {
        val at = LocalDateTime.of(2026, 9, 7, 8, 30)
        val demo = snapshot(demo = true)
        val afterExit = demo.copy(settings = demo.settings.copy(demoDataActive = false))

        assertEquals(DEMO_WIDGET_BADGE, buildTodayWidgetModel(demo, at).weekBadge)
        assertNotEquals(DEMO_WIDGET_BADGE, buildTodayWidgetModel(afterExit, at).weekBadge)
        assertEquals(DEMO_WIDGET_BADGE, buildCountdownWidgetModel(demo, at).totalLabel)
        assertTrue(buildCountdownWidgetModel(afterExit, at).totalLabel.startsWith("共 "))
        assertEquals(DEMO_WIDGET_BADGE, WidgetScheduleHelper.resolveFocusClassSummary(demo, at).badge)
        assertEquals("下一节", WidgetScheduleHelper.resolveFocusClassSummary(afterExit, at).badge)
    }

    // ------------------------------------------------------------ 首页陈旧提示

    @Test
    fun demoState_neverShowsStaleSyncWarning_whileRealDataBoundaryStays() {
        val nowMs = 1_800_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val oldSync = nowMs - 30 * dayMs

        // 示例态：即使保留着很久以前真实同步的 lastSyncEpochMs、有课程、学期进行中，也不报「数据已 N 天未同步」。
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = oldSync,
                nowMs = nowMs,
                isDemoData = true
            )
        )
        // 默认参数（非示例）代表真实数据：30 天未同步仍必须提示；退出示例后恢复原口径。
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = oldSync,
                nowMs = nowMs
            )
        )
        // 真实数据边界保持：7 天不报、8 天报；退出示例后旧同步时间重新按原口径提示。
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                TermWeekPhase.IN_TERM, true, nowMs - 7 * dayMs, nowMs, isDemoData = false
            )
        )
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                TermWeekPhase.IN_TERM, true, nowMs - 8 * dayMs, nowMs, isDemoData = false
            )
        )
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                TermWeekPhase.IN_TERM, true, oldSync, nowMs, isDemoData = false
            )
        )
        assertEquals(30L, AgendaBuilder.daysSinceSync(oldSync, nowMs))
    }
}
