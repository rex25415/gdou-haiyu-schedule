package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.reminder.BriefingPreviewNoteKind
import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_TIME_PRESET_MINUTES
import io.github.rex25415.haiyu.schedule.reminder.buildDailyBriefing
import io.github.rex25415.haiyu.schedule.reminder.buildDailyBriefingPreview
import io.github.rex25415.haiyu.schedule.reminder.formatNextDailyBriefingTriggerLabel
import io.github.rex25415.haiyu.schedule.reminder.nextDailyBriefingTriggerMs
import io.github.rex25415.haiyu.schedule.reminder.nextDailyBriefingTriggerMsForMinuteOfDay
import io.github.rex25415.haiyu.schedule.ui.screens.CLASS_REMINDER_NOTIFICATION_CHANNEL_LABEL
import io.github.rex25415.haiyu.schedule.ui.screens.DAILY_BRIEFING_NOTIFICATION_CHANNEL_LABEL
import io.github.rex25415.haiyu.schedule.ui.screens.ReminderNotificationBlock
import io.github.rex25415.haiyu.schedule.ui.screens.classReminderBlockedWarning
import io.github.rex25415.haiyu.schedule.ui.screens.classReminderNotificationBlock
import io.github.rex25415.haiyu.schedule.ui.screens.dailyBriefingBlockedWarning
import io.github.rex25415.haiyu.schedule.ui.screens.dailyBriefingNotificationBlock
import io.github.rex25415.haiyu.schedule.ui.screens.reminderNotificationBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 第 10 轮交付 B（每日简报预览 + 下次发送时间）与交付 A（通知被系统阻止的判定/文案矩阵）纯 JVM 测试：
 * - 下次触发标签：今天 / 明天 / 跨月跨年 / 更远日期的具体日期兜底 / 时区；
 * - 预览 title/body 与真实 07:00 通知同源（buildDailyBriefing），按设置分钟数排下一次触发；
 * - 关闭态仍可预览并说明不会发送；示例态如实说明不会触发真实提醒且不伪造陈旧提示；
 * - 课表 >7 天未同步时预览正文首行仍是第 9 轮陈旧提示；
 * - 应用级通知关闭 / 主提醒频道关闭 / 简报频道关闭 / 频道尚未创建 的完整判定矩阵与红字文案区分；
 * - 源码护栏：SettingsScreen 读取两个频道、RemindersCategoryBody 接线红字与预览弹窗、预览不触达通知/权限。
 */
class BriefingPreviewTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val utc = ZoneId.of("UTC")
    private val dayMs = 24L * 60L * 60L * 1000L
    private val allWeeks = (1..20).toList()

    // ---------------------------------------------------------------------
    // 下次触发时间与标签
    // ---------------------------------------------------------------------

    @Test
    fun previewBeforeConfiguredTime_sendsToday_andMatchesRealBriefing() {
        val now = epochMs(2026, 12, 18, 6, 30)
        val snap = snapshot(
            courses = listOf(course("早课", dayOfWeek = 5, weeks = allWeeks)),
            tasks = listOf(task("实验报告", due = "2026-12-18"))
        )

        val preview = buildDailyBriefingPreview(snap, now, shanghai)

        assertEquals(epochMs(2026, 12, 18, 7, 0), preview.nextTriggerMs)
        assertEquals("今天 07:00", preview.nextTriggerLabel)
        assertEquals("下次发送：今天 07:00", preview.scheduleStatusText)
        assertEquals(ReminderNotificationBlock.NONE, preview.notificationBlock)
        assertTrue(preview.statusNotes.isEmpty())
        assertTrue(preview.enabled)
        assertFalse(preview.demoDataActive)

        // 与真实通知同一入口（buildDailyBriefing(snapshot, 触发时刻)），标题正文逐字一致
        val expected = buildDailyBriefing(snap, LocalDateTime.of(2026, 12, 18, 7, 0))
        assertEquals(expected.title, preview.title)
        assertEquals(expected.body, preview.body)
        assertTrue(preview.title.contains("12月18日"))
        assertTrue(preview.body.contains("今天有 1 节课"))
        assertTrue(preview.body.contains("早课"))
        assertTrue(preview.body.contains("实验报告"))
    }

    @Test
    fun previewAfterOrExactlyAtConfiguredTime_sendsTomorrow_andMatchesRealBriefing() {
        val snap = snapshot(
            courses = listOf(
                course("周五课", dayOfWeek = 5, weeks = allWeeks),
                course("周六课", dayOfWeek = 6, weeks = allWeeks)
            )
        )
        // 08:15 已过 07:00；07:00:00.000 整与真实排程一致：今天已到点，排明天。
        listOf(epochMs(2026, 12, 18, 7, 0), epochMs(2026, 12, 18, 8, 15)).forEach { now ->
            val preview = buildDailyBriefingPreview(snap, now, shanghai)

            assertEquals(epochMs(2026, 12, 19, 7, 0), preview.nextTriggerMs)
            assertEquals("明天 07:00", preview.nextTriggerLabel)
            assertEquals("下次发送：明天 07:00", preview.scheduleStatusText)

            val expected = buildDailyBriefing(snap, LocalDateTime.of(2026, 12, 19, 7, 0))
            assertEquals(expected.title, preview.title)
            assertEquals(expected.body, preview.body)
            assertTrue("明天是周六，应展示周六课的简报：${preview.body}", preview.body.contains("周六课"))
            assertTrue(preview.title.contains("12月19日"))
        }
    }

    @Test
    fun previewAcrossMonthAndYearBoundary_keepsTomorrowLabel_andJanuaryTitle() {
        val snap = snapshot(
            courses = listOf(course("元旦前课", dayOfWeek = 5, weeks = allWeeks)),
            totalWeeks = 20
        )
        val now = epochMs(2026, 12, 31, 23, 30)

        val preview = buildDailyBriefingPreview(snap, now, shanghai)

        assertEquals(epochMs(2027, 1, 1, 7, 0), preview.nextTriggerMs)
        assertEquals("明天 07:00", preview.nextTriggerLabel)
        val expected = buildDailyBriefing(snap, LocalDateTime.of(2027, 1, 1, 7, 0))
        assertEquals(expected.title, preview.title)
        assertEquals(expected.body, preview.body)
        assertTrue("跨年后标题应显示 1月1日：${preview.title}", preview.title.contains("1月1日"))
        assertFalse("不应出现不存在的 12月32日：${preview.title}", preview.title.contains("12月32日"))
        assertTrue(preview.body.contains("元旦前课"))
    }

    @Test
    fun triggerLabel_usesConcreteMonthDayBeyondTomorrow() {
        val now = epochMs(2026, 12, 20, 9, 0)
        // 通用兜底：比明天更远的目标日显示具体日期（例如 12月23日 07:00）。
        assertEquals(
            "12月23日 07:00",
            formatNextDailyBriefingTriggerLabel(now, epochMs(2026, 12, 23, 7, 0), shanghai)
        )
        // 同时验证普通 今天 / 明天 分支。
        assertEquals(
            "今天 23:00",
            formatNextDailyBriefingTriggerLabel(now, epochMs(2026, 12, 20, 23, 0), shanghai)
        )
        assertEquals(
            "明天 07:00",
            formatNextDailyBriefingTriggerLabel(epochMs(2026, 12, 20, 9, 0), epochMs(2026, 12, 21, 7, 0), shanghai)
        )
    }

    @Test
    fun triggerLabel_respectsProvidedZone() {
        // 2026-12-17T16:30Z = 上海 12 月 18 日 00:30（UTC 仍是 12 月 17 日 16:30）：
        // 上海视角下一次是 12 月 18 日 07:00（今天），UTC 视角下一次是 12 月 18 日 07:00 UTC（明天）。
        // 与 nextDailyBriefingTriggerMs 的时区语义一致：标签按传入时区相对「今天」计算。
        val now = Instant.parse("2026-12-17T16:30:00Z").toEpochMilli()
        val nextShanghai = epochMs(2026, 12, 18, 7, 0, shanghai)
        val nextUtc = epochMs(2026, 12, 18, 7, 0, utc)
        assertEquals("今天 07:00", formatNextDailyBriefingTriggerLabel(now, nextShanghai, shanghai))
        assertEquals("明天 07:00", formatNextDailyBriefingTriggerLabel(now, nextUtc, utc))

        val snap = snapshot()
        assertEquals(nextShanghai, buildDailyBriefingPreview(snap, now, shanghai).nextTriggerMs)
        assertEquals("今天 07:00", buildDailyBriefingPreview(snap, now, shanghai).nextTriggerLabel)
        assertEquals(nextUtc, buildDailyBriefingPreview(snap, now, utc).nextTriggerMs)
        assertEquals("明天 07:00", buildDailyBriefingPreview(snap, now, utc).nextTriggerLabel)
    }

    @Test
    fun previewHonorsConfiguredMinuteOfDayPresets() {
        val now = epochMs(2026, 12, 18, 6, 0)
        DAILY_BRIEFING_TIME_PRESET_MINUTES.forEach { minute ->
            val snap = snapshot(dailyBriefingMinuteOfDay = minute)
            val preview = buildDailyBriefingPreview(snap, now, shanghai)
            val expectedMs = nextDailyBriefingTriggerMsForMinuteOfDay(now, shanghai, minute)
            assertEquals("preset=$minute", expectedMs, preview.nextTriggerMs)
            assertEquals(
                "preset=$minute 必须与旧的两参入口在默认 07:00 之外仍等价",
                nextDailyBriefingTriggerMs(now, shanghai, minute / 60, minute % 60),
                preview.nextTriggerMs
            )
            val timeLabel = "%02d:%02d".format(minute / 60, minute % 60)
            assertEquals("今天 $timeLabel", preview.nextTriggerLabel)
            assertEquals("下次发送：今天 $timeLabel", preview.scheduleStatusText)
        }
    }

    @Test
    fun previewMovesPresetToTomorrowOnceItsTimeHasPassed() {
        val now = epochMs(2026, 12, 18, 6, 30)
        val earliest = buildDailyBriefingPreview(snapshot(dailyBriefingMinuteOfDay = 390), now, shanghai)
        assertEquals(epochMs(2026, 12, 19, 6, 30), earliest.nextTriggerMs)
        assertEquals("明天 06:30", earliest.nextTriggerLabel)

        val later = buildDailyBriefingPreview(snapshot(dailyBriefingMinuteOfDay = 420), now, shanghai)
        assertEquals(epochMs(2026, 12, 18, 7, 0), later.nextTriggerMs)
        assertEquals("今天 07:00", later.nextTriggerLabel)
    }

    @Test
    fun previewClampsCorruptMinuteOfDayLikeRealScheduler() {
        val now = epochMs(2026, 12, 18, 6, 0)
        listOf(5000, -1).forEach { raw ->
            val snap = snapshot(dailyBriefingMinuteOfDay = raw)
            val preview = buildDailyBriefingPreview(snap, now, shanghai)
            assertEquals(nextDailyBriefingTriggerMsForMinuteOfDay(now, shanghai, raw), preview.nextTriggerMs)
            // 5000 → clamp 到 23:59（今天还没到）；-1 → clamp 到 00:00（今天已过，排明天）。
            val expectedLabel = if (raw > 0) "今天 23:59" else "明天 00:00"
            assertEquals(expectedLabel, preview.nextTriggerLabel)
        }
    }

    // ---------------------------------------------------------------------
    // 关闭态 / 示例态 / 陈旧同步提示
    // ---------------------------------------------------------------------

    @Test
    fun disabledPreview_stillShowsWhatWouldBeSent_andSaysItWillNotSend() {
        val now = epochMs(2026, 12, 18, 8, 0)
        val snap = snapshot(
            courses = listOf(course("周五课", dayOfWeek = 5, weeks = allWeeks)),
            dailyBriefingEnabled = false
        )

        val preview = buildDailyBriefingPreview(snap, now, shanghai)

        assertFalse(preview.enabled)
        assertEquals("明天 07:00", preview.nextTriggerLabel)
        assertEquals("当前已关闭", preview.scheduleStatusText)
        // 关闭态仍预览「开启后会发什么」：与真实 buildDailyBriefing 对同一触发时刻的输出逐字一致。
        val expected = buildDailyBriefing(snap, LocalDateTime.of(2026, 12, 19, 7, 0))
        assertEquals(expected.title, preview.title)
        assertEquals(expected.body, preview.body)
        assertTrue(preview.title.isNotBlank())
        assertTrue(preview.body.isNotBlank())

        val disabledNote = preview.statusNotes.single { it.kind == BriefingPreviewNoteKind.DISABLED }
        assertTrue("关闭态说明应写明不会发送：${disabledNote.text}", disabledNote.text.contains("不会发送"))
        assertTrue("关闭态说明应写明开启后的行为：${disabledNote.text}", disabledNote.text.contains("开启后"))
        assertTrue("关闭态说明应给出假设的下一次时刻：${disabledNote.text}", disabledNote.text.contains("明天 07:00"))
        assertTrue(preview.statusNotes.none { it.kind == BriefingPreviewNoteKind.DEMO_DATA })
        assertTrue(preview.statusNotes.none { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED })
    }

    @Test
    fun disabledPreview_doesNotReportNotificationBlocked() {
        // 与 F4 红字口径一致：开关关闭时即使系统通知被关/频道被关也不报「被阻止」。
        val now = epochMs(2026, 12, 18, 8, 0)
        val snap = snapshot(dailyBriefingEnabled = false)
        val preview = buildDailyBriefingPreview(
            snapshot = snap,
            nowMs = now,
            zoneId = shanghai,
            appNotificationsEnabled = false,
            briefingChannelImportance = 0
        )
        assertEquals(ReminderNotificationBlock.NONE, preview.notificationBlock)
        assertTrue(preview.statusNotes.none { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED })
        assertEquals("当前已关闭", preview.scheduleStatusText)
    }

    @Test
    fun demoPreview_usesActualBuildDailyBriefingResult_andExplainsNoRealReminder() {
        val now = epochMs(2026, 12, 18, 6, 30)
        val snap = snapshot(
            courses = listOf(course("示例课程", dayOfWeek = 5, weeks = allWeeks)),
            demoDataActive = true,
            // 故意给一个很旧的同步时间：示例态下 buildDailyBriefing 不会输出真实数据的陈旧提示。
            lastSyncEpochMs = now - 30 * dayMs
        )

        val preview = buildDailyBriefingPreview(snap, now, shanghai)

        // 内容完全取自 buildDailyBriefing 的实际结果，不另行伪造示例文案。
        val expected = buildDailyBriefing(snap, LocalDateTime.of(2026, 12, 18, 7, 0))
        assertEquals(expected.title, preview.title)
        assertEquals(expected.body, preview.body)
        assertTrue("应真实展示示例课表生成的简报正文：${preview.body}", preview.body.contains("示例课程"))
        assertTrue(preview.body.contains("今天有 1 节课"))
        assertFalse("示例态不得伪造真实数据的陈旧同步提示：${preview.body}", preview.body.contains("未同步"))

        assertTrue(preview.demoDataActive)
        assertTrue(preview.enabled)
        assertTrue(preview.scheduleStatusText.contains("示例"))
        assertTrue(preview.scheduleStatusText.contains("不会触发真实提醒"))
        val demoNote = preview.statusNotes.single { it.kind == BriefingPreviewNoteKind.DEMO_DATA }
        assertTrue("示例态说明应写明示例：${demoNote.text}", demoNote.text.contains("示例"))
        assertTrue("示例态说明应写明不触发真实提醒：${demoNote.text}", demoNote.text.contains("不会触发真实提醒"))
        assertTrue(preview.statusNotes.none { it.kind == BriefingPreviewNoteKind.DISABLED })
        assertTrue(preview.statusNotes.none { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED })
    }

    @Test
    fun disabledDemoPreview_carriesBothDisabledAndDemoNotes() {
        val now = epochMs(2026, 12, 18, 6, 30)
        val snap = snapshot(demoDataActive = true, dailyBriefingEnabled = false)
        val preview = buildDailyBriefingPreview(snap, now, shanghai)
        assertEquals("当前已关闭", preview.scheduleStatusText)
        assertEquals(
            listOf(BriefingPreviewNoteKind.DISABLED, BriefingPreviewNoteKind.DEMO_DATA),
            preview.statusNotes.map { it.kind }
        )
        assertEquals(buildDailyBriefing(snap, LocalDateTime.of(2026, 12, 18, 7, 0)).body, preview.body)
    }

    @Test
    fun staleRealDataPreview_stillCarriesRound9StaleWarningAtFirstLine() {
        // 用系统默认时区（生产里预览与真实通知都用它），不依赖测试 JVM 的默认时区设定。
        val zone = ZoneId.systemDefault()
        val nowLocal = LocalDateTime.of(2026, 8, 31, 6, 30)
        val now = nowLocal.atZone(zone).toInstant().toEpochMilli()
        val snap = snapshot(
            courses = listOf(course("早课", dayOfWeek = 1, weeks = allWeeks)),
            lastSyncEpochMs = now - 8 * dayMs
        )

        val preview = buildDailyBriefingPreview(snap, now, zone)

        assertEquals(
            nowLocal.toLocalDate().atTime(7, 0).atZone(zone).toInstant().toEpochMilli(),
            preview.nextTriggerMs
        )
        assertEquals("今天 07:00", preview.nextTriggerLabel)
        val expected = buildDailyBriefing(snap, LocalDateTime.of(2026, 8, 31, 7, 0))
        assertEquals(expected.title, preview.title)
        assertEquals(expected.body, preview.body)
        assertEquals(
            "课表已 8 天未同步，以下安排可能已变，请打开海屿空间刷新。",
            preview.body.lineSequence().first()
        )
        assertTrue(preview.body.contains("今天有 1 节课"))

        // 对照：刚同步过（<7 天）不出现该提示，证明陈旧提示来自 buildDailyBriefing 而非预览硬编码。
        val fresh = buildDailyBriefingPreview(
            snapshot = snap.copy(settings = snap.settings.copy(lastSyncEpochMs = now - dayMs)),
            nowMs = now,
            zoneId = zone
        )
        assertFalse(fresh.body.contains("未同步"))
        assertTrue(fresh.body.contains("今天有 1 节课"))
    }

    // ---------------------------------------------------------------------
    // 预览中的通知被阻止状态（F4 与 B 的交汇）
    // ---------------------------------------------------------------------

    @Test
    fun previewNotificationBlocked_reflectsAppAndChannel_withAppLevelPrecedence() {
        val now = epochMs(2026, 12, 18, 6, 30)
        val snap = snapshot(
            courses = listOf(course("早课", dayOfWeek = 5, weeks = allWeeks)),
            dailyBriefingEnabled = true
        )
        val healthy = buildDailyBriefingPreview(
            snap, now, shanghai,
            appNotificationsEnabled = true,
            briefingChannelImportance = 4
        )
        assertEquals(ReminderNotificationBlock.NONE, healthy.notificationBlock)
        assertTrue(healthy.statusNotes.none { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED })
        assertEquals("下次发送：今天 07:00", healthy.scheduleStatusText)

        // 应用级通知关闭（频道本身正常）
        val appOff = buildDailyBriefingPreview(
            snap, now, shanghai,
            appNotificationsEnabled = false,
            briefingChannelImportance = 4
        )
        assertEquals(ReminderNotificationBlock.APP_NOTIFICATIONS_OFF, appOff.notificationBlock)
        val appOffNote = appOff.statusNotes.single { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED }
        assertEquals(dailyBriefingBlockedWarning(true, false, 4), appOffNote.text)
        assertTrue(appOffNote.text.contains("系统通知权限未开启"))
        assertFalse(appOffNote.text.contains("通知类别被关闭"))
        assertEquals("下次发送：今天 07:00", appOff.scheduleStatusText)

        // 简报频道被单独关闭（应用级通知开启）
        val channelOff = buildDailyBriefingPreview(
            snap, now, shanghai,
            appNotificationsEnabled = true,
            briefingChannelImportance = 0
        )
        assertEquals(ReminderNotificationBlock.CHANNEL_OFF, channelOff.notificationBlock)
        val channelOffNote = channelOff.statusNotes.single { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED }
        assertEquals(dailyBriefingBlockedWarning(true, true, 0), channelOffNote.text)
        assertTrue(channelOffNote.text.contains("通知类别被关闭"))
        assertTrue(channelOffNote.text.contains("每日课程简报"))
        assertFalse(channelOffNote.text.contains("系统通知权限未开启"))

        // 应用级与频道级同时关闭：应用级优先，文案不混用
        val bothOff = buildDailyBriefingPreview(
            snap, now, shanghai,
            appNotificationsEnabled = false,
            briefingChannelImportance = 0
        )
        assertEquals(ReminderNotificationBlock.APP_NOTIFICATIONS_OFF, bothOff.notificationBlock)
        assertTrue(
            bothOff.statusNotes.single { it.kind == BriefingPreviewNoteKind.NOTIFICATION_BLOCKED }
                .text.contains("系统通知权限未开启")
        )

        // 简报频道尚未创建（importance == null）不视为阻止
        val notCreated = buildDailyBriefingPreview(
            snap, now, shanghai,
            appNotificationsEnabled = true,
            briefingChannelImportance = null
        )
        assertEquals(ReminderNotificationBlock.NONE, notCreated.notificationBlock)
        assertTrue(notCreated.statusNotes.isEmpty())

        // 预览正文不受通知状态影响（仍与真实简报同源）
        assertEquals(healthy.title, channelOff.title)
        assertEquals(healthy.body, channelOff.body)
    }

    // ---------------------------------------------------------------------
    // 交付 A：通知被阻止纯判定矩阵 + 红字文案
    // ---------------------------------------------------------------------

    @Test
    fun reminderNotificationBlock_coversEnabledAppAndChannelMatrix() {
        val importances = listOf<Int?>(null, 0, 1, 2, 3, 4, 5)
        // 1) App 内开关关闭：无论系统状态如何都不提示
        for (appEnabled in listOf(true, false)) {
            for (importance in importances) {
                assertEquals(
                    "enabled=false app=$appEnabled importance=$importance 不应提示",
                    ReminderNotificationBlock.NONE,
                    reminderNotificationBlock(
                        enabled = false,
                        appNotificationsEnabled = appEnabled,
                        channelImportance = importance
                    )
                )
            }
        }
        // 2) 开关开启 + 应用级通知关闭：总是 APP_NOTIFICATIONS_OFF（优先于频道级）
        for (importance in importances) {
            assertEquals(
                "enabled=true app=false importance=$importance 应报应用级",
                ReminderNotificationBlock.APP_NOTIFICATIONS_OFF,
                reminderNotificationBlock(
                    enabled = true,
                    appNotificationsEnabled = false,
                    channelImportance = importance
                )
            )
        }
        // 3) 开关开启 + 应用级开启：只有 importance == IMPORTANCE_NONE(0) 才是频道级阻止
        assertEquals(
            ReminderNotificationBlock.CHANNEL_OFF,
            reminderNotificationBlock(enabled = true, appNotificationsEnabled = true, channelImportance = 0)
        )
        for (importance in listOf<Int?>(null, 1, 2, 3, 4, 5)) {
            assertEquals(
                "enabled=true app=true importance=$importance 不应阻止",
                ReminderNotificationBlock.NONE,
                reminderNotificationBlock(
                    enabled = true,
                    appNotificationsEnabled = true,
                    channelImportance = importance
                )
            )
        }
    }

    @Test
    fun classAndDailyBriefingBlocks_areEvaluatedIndependently() {
        // 主提醒开关/频道正常，但简报频道被关闭 → 仅简报被阻止
        assertEquals(
            ReminderNotificationBlock.NONE,
            classReminderNotificationBlock(reminderEnabled = true, appNotificationsEnabled = true, classChannelImportance = 4)
        )
        assertEquals(
            ReminderNotificationBlock.CHANNEL_OFF,
            dailyBriefingNotificationBlock(dailyBriefingEnabled = true, appNotificationsEnabled = true, briefingChannelImportance = 0)
        )
        // 主提醒频道被关闭，但简报频道正常 → 仅主提醒被阻止（两个频道互不串扰）
        assertEquals(
            ReminderNotificationBlock.CHANNEL_OFF,
            classReminderNotificationBlock(reminderEnabled = true, appNotificationsEnabled = true, classChannelImportance = 0)
        )
        assertEquals(
            ReminderNotificationBlock.NONE,
            dailyBriefingNotificationBlock(dailyBriefingEnabled = true, appNotificationsEnabled = true, briefingChannelImportance = 4)
        )
        // 各自开关关闭时不提示，即使系统层已关闭
        assertEquals(
            ReminderNotificationBlock.NONE,
            classReminderNotificationBlock(reminderEnabled = false, appNotificationsEnabled = false, classChannelImportance = 0)
        )
        assertEquals(
            ReminderNotificationBlock.NONE,
            dailyBriefingNotificationBlock(dailyBriefingEnabled = false, appNotificationsEnabled = false, briefingChannelImportance = 0)
        )
        // 应用级关闭时，各自开启的那一项都报 APP_NOTIFICATIONS_OFF
        assertEquals(
            ReminderNotificationBlock.APP_NOTIFICATIONS_OFF,
            classReminderNotificationBlock(reminderEnabled = true, appNotificationsEnabled = false, classChannelImportance = 4)
        )
        assertEquals(
            ReminderNotificationBlock.APP_NOTIFICATIONS_OFF,
            dailyBriefingNotificationBlock(dailyBriefingEnabled = true, appNotificationsEnabled = false, briefingChannelImportance = 4)
        )
        // 频道尚未创建（null）不阻止
        assertEquals(
            ReminderNotificationBlock.NONE,
            classReminderNotificationBlock(reminderEnabled = true, appNotificationsEnabled = true, classChannelImportance = null)
        )
        assertEquals(
            ReminderNotificationBlock.NONE,
            dailyBriefingNotificationBlock(dailyBriefingEnabled = true, appNotificationsEnabled = true, briefingChannelImportance = null)
        )
    }

    @Test
    fun blockedWarnings_distinguishAppPermissionFromDisabledChannel() {
        // 主提醒：关闭 / 正常 / 频道未创建 → 无红字
        assertNull(classReminderBlockedWarning(false, true, 4))
        assertNull(classReminderBlockedWarning(false, false, 0))
        assertNull(classReminderBlockedWarning(true, true, null))
        listOf(1, 2, 3, 4, 5).forEach { importance ->
            assertNull(classReminderBlockedWarning(true, true, importance))
        }
        val classApp = classReminderBlockedWarning(true, false, 4)!!
        assertTrue(classApp.contains("系统通知权限未开启"))
        assertTrue(classApp.contains("上课、考试与 DDL 提醒"))
        assertTrue(classApp.contains("海屿空间"))
        assertFalse(classApp.contains("通知类别被关闭"))
        val classChannel = classReminderBlockedWarning(true, true, 0)!!
        assertTrue(classChannel.contains("通知类别被关闭"))
        assertTrue(classChannel.contains(CLASS_REMINDER_NOTIFICATION_CHANNEL_LABEL))
        assertFalse(classChannel.contains("系统通知权限未开启"))
        // 同时发生时应用级优先，不混用两种文案
        val classBoth = classReminderBlockedWarning(true, false, 0)!!
        assertTrue(classBoth.contains("系统通知权限未开启"))
        assertFalse(classBoth.contains("通知类别被关闭"))

        // 每日简报：关闭 / 正常 / 频道未创建 → 无红字
        assertNull(dailyBriefingBlockedWarning(false, true, 4))
        assertNull(dailyBriefingBlockedWarning(false, false, 0))
        assertNull(dailyBriefingBlockedWarning(true, true, null))
        listOf(1, 2, 3, 4, 5).forEach { importance ->
            assertNull(dailyBriefingBlockedWarning(true, true, importance))
        }
        // 应用级文案保持既有措辞不变
        assertEquals(
            "系统通知权限未开启，每日课程简报目前不会显示；请到系统设置允许「海屿空间」发送通知后重试。",
            dailyBriefingBlockedWarning(true, false, 4)
        )
        val briefingChannel = dailyBriefingBlockedWarning(true, true, 0)!!
        assertTrue(briefingChannel.contains("通知类别被关闭"))
        assertTrue(briefingChannel.contains(DAILY_BRIEFING_NOTIFICATION_CHANNEL_LABEL))
        assertFalse(briefingChannel.contains("系统通知权限未开启"))
        val briefingBoth = dailyBriefingBlockedWarning(true, false, 0)!!
        assertTrue(briefingBoth.contains("系统通知权限未开启"))
        assertFalse(briefingBoth.contains("通知类别被关闭"))
    }

    // ---------------------------------------------------------------------
    // 源码护栏
    // ---------------------------------------------------------------------

    @Test
    fun settingsScreen_readsBothNotificationChannelsAndPassesThemToRemindersBody() {
        val screen = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SettingsScreen.kt")
        assertTrue("必须同时保留应用级 areNotificationsEnabled()", screen.contains("areNotificationsEnabled()"))
        assertTrue("必须读取频道 importance（getNotificationChannel）", screen.contains("getNotificationChannel"))
        assertTrue(screen.contains("ClassReminderScheduler.CHANNEL_ID"))
        assertTrue(screen.contains("DAILY_BRIEFING_CHANNEL_ID"))
        // R13 K-23：合并为单源 readSettingsSystemState(appContext) 在 Dispatchers.IO 异步刷新（避免组合期同步 IPC）。
        assertTrue(
            "应通过 readSettingsSystemState 统一读取两频道并在 RESUMED 时 IO 异步刷新",
            screen.contains("readSettingsSystemState(") &&
                screen.contains("Dispatchers.IO") &&
                screen.contains("readNotificationChannelImportance(appContext, ClassReminderScheduler.CHANNEL_ID)") &&
                screen.contains("readNotificationChannelImportance(appContext, DAILY_BRIEFING_CHANNEL_ID)")
        )
        assertTrue(screen.contains("classReminderChannelImportance = classReminderChannelImportance"))
        assertTrue(screen.contains("dailyBriefingChannelImportance = dailyBriefingChannelImportance"))
        assertTrue("预览需要 snapshot（示例态/陈旧同步/课程数据）", screen.contains("snapshot = snapshot"))
    }

    @Test
    fun remindersBody_wiresBlockedWarningsNextToBothSectionsAndOpensPreviewDialog() {
        val parts = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SettingsCategoryParts.kt")
        assertTrue(parts.contains("classReminderBlockedWarning("))
        assertTrue(parts.contains("dailyBriefingBlockedWarning("))
        assertTrue(parts.contains("text = classReminderBlockedWarningText"))
        assertTrue(parts.contains("text = dailyBriefingBlockedWarningText"))
        assertTrue("预览必须调用同源构建器", parts.contains("buildDailyBriefingPreview("))
        assertTrue(parts.contains("\"预览下次简报\""))
        assertTrue(parts.contains("\"下次简报预览\""))
        assertTrue(parts.contains("verticalScroll(rememberScrollState())"))
        assertTrue(parts.contains("\"关闭\""))
        // 旧实现只在「简报开启 && 应用通知关」时显示红字；不得回归为硬编码条件。
        assertFalse(parts.contains("settings.dailyBriefingEnabled && !notificationsEnabled"))
        // 文案常量与真实创建频道的名称一致，避免系统设置里的类别名与提示不一致。
        val scheduler = readMain("java/io/github/rex25415/haiyu/schedule/reminder/ClassReminderScheduler.kt")
        assertTrue(scheduler.contains("\"$CLASS_REMINDER_NOTIFICATION_CHANNEL_LABEL\""))
        assertTrue(scheduler.contains("\"$DAILY_BRIEFING_NOTIFICATION_CHANNEL_LABEL\""))
        // 频道 importance == IMPORTANCE_NONE 的数值契约（Android 常量 0）与读取方式。
        val logic = readMain("java/io/github/rex25415/haiyu/schedule/ui/screens/SettingsCategoryLogic.kt")
        assertTrue(logic.contains("internal const val REMINDER_NOTIFICATION_IMPORTANCE_NONE = 0"))
        assertTrue(screenUsesChannelImportanceDirectly(parts).not())
    }

    @Test
    fun briefingPreview_isPureAndNeverNotifiesOrRequestsPermissions() {
        val preview = readMain("java/io/github/rex25415/haiyu/schedule/reminder/BriefingPreview.kt")
        listOf(
            "NotificationManager",
            "NotificationCompat",
            ".notify(",
            "sendBroadcast",
            "startActivity",
            "Permission",
            "AlarmManager",
            "PendingIntent",
            "System.currentTimeMillis",
            "LocalDateTime.now"
        ).forEach { forbidden ->
            assertFalse("BriefingPreview.kt 必须是纯函数构建器，不应出现 $forbidden", preview.contains(forbidden))
        }
        assertTrue(preview.contains("nextDailyBriefingTriggerMsForMinuteOfDay("))
        assertTrue(preview.contains("buildDailyBriefing(snapshot, triggerDateTime)"))
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun screenUsesChannelImportanceDirectly(parts: String): Boolean =
        // 提醒与简报区不应自行读取 Android 通知服务；所有状态由 SettingsScreen 采集后传入。
        parts.contains("NotificationManagerCompat") || parts.contains("NotificationManager")

    private fun readMain(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main")
            if (direct.isDirectory) return File(direct, relative).readText(Charsets.UTF_8)
            val nested = File(dir, "app/src/main")
            if (nested.isDirectory) return File(nested, relative).readText(Charsets.UTF_8)
            dir = dir.parentFile
        }
        error("无法定位 app/src/main（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun snapshot(
        courses: List<CourseItem> = listOf(course("早课", dayOfWeek = 5, weeks = allWeeks)),
        exams: List<ExamItem> = emptyList(),
        tasks: List<TodoTaskItem> = emptyList(),
        totalWeeks: Int = 20,
        lastSyncEpochMs: Long = 0L,
        demoDataActive: Boolean = false,
        dailyBriefingEnabled: Boolean = true,
        dailyBriefingMinuteOfDay: Int = 420
    ): AppDataSnapshot = AppDataSnapshot(
        courses = courses,
        exams = exams,
        tasks = tasks,
        settings = AppSettings(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = "2026-08-31",
            totalWeeks = totalWeeks,
            lastSyncEpochMs = lastSyncEpochMs,
            demoDataActive = demoDataActive,
            dailyBriefingEnabled = dailyBriefingEnabled,
            dailyBriefingMinuteOfDay = dailyBriefingMinuteOfDay
        )
    )

    private fun course(
        name: String,
        start: String = "08:10",
        end: String = "09:45",
        dayOfWeek: Int = 5,
        weeks: List<Int> = listOf(16),
        location: String = "教学楼101"
    ): CourseItem = CourseItem(
        name = name,
        location = location,
        dayOfWeek = dayOfWeek,
        startSection = 1,
        endSection = 2,
        weeks = weeks,
        customStartTime = start,
        customEndTime = end,
        isManual = true
    )

    private fun task(
        title: String,
        due: String = "2026-12-18",
        done: Boolean = false,
        dueTime: String = ""
    ): TodoTaskItem = TodoTaskItem(title = title, dueDate = due, isDone = done, dueTime = dueTime)

    private fun epochMs(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        zone: ZoneId = shanghai
    ): Long = LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
}
