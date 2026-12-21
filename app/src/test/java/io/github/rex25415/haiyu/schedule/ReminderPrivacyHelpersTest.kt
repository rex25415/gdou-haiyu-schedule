package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_TIME_PRESET_MINUTES
import io.github.rex25415.haiyu.schedule.reminder.DEFAULT_DAILY_BRIEFING_MINUTE_OF_DAY
import io.github.rex25415.haiyu.schedule.reminder.ReminderNotificationKind
import io.github.rex25415.haiyu.schedule.reminder.clampDailyBriefingMinuteOfDay
import io.github.rex25415.haiyu.schedule.reminder.dailyBriefingHourOfDay
import io.github.rex25415.haiyu.schedule.reminder.dailyBriefingMinuteOfHour
import io.github.rex25415.haiyu.schedule.reminder.formatDailyBriefingTimeLabel
import io.github.rex25415.haiyu.schedule.reminder.lockScreenPublicContent
import io.github.rex25415.haiyu.schedule.reminder.nextDailyBriefingTriggerMs
import io.github.rex25415.haiyu.schedule.reminder.nextDailyBriefingTriggerMsForMinuteOfDay
import io.github.rex25415.haiyu.schedule.reminder.shouldRedactLockScreenNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderPrivacyHelpersTest {

    @Test
    fun lockScreenRedactionIsFailClosedAndAlsoCoversAppLock() {
        // lockScreenPrivacy / appLockEnabled / settingsKnown → 是否必须脱敏
        val table = listOf(
            Triple(false, false, true) to false,
            Triple(true, false, true) to true,
            Triple(false, true, true) to true,   // 应用锁开启即脱敏（即使没单独开锁屏隐私）
            Triple(true, true, true) to true,
            Triple(false, false, false) to true, // 设置未知/读取异常 → fail-closed
            Triple(true, false, false) to true,
            Triple(false, true, false) to true
        )
        for ((input, expected) in table) {
            val (lockScreenPrivacy, appLockEnabled, known) = input
            assertEquals(
                "privacy=$lockScreenPrivacy appLock=$appLockEnabled known=$known",
                expected,
                shouldRedactLockScreenNotification(
                    lockScreenPrivacy = lockScreenPrivacy,
                    appLockEnabled = appLockEnabled,
                    settingsKnown = known
                )
            )
        }
        assertEquals(
            "默认参数必须把未知视作已知（仅靠 settingsKnown 显式 false 表示未知）",
            false,
            shouldRedactLockScreenNotification(lockScreenPrivacy = false, appLockEnabled = false)
        )
    }

    @Test
    fun lockScreenPublicContentIsGenericAndContainsNoSensitiveFields() {
        val sensitiveSamples = listOf(
            "高等数学",
            "张老师",
            "广学楼302",
            "01号座",
            "实验报告",
            "今日课程简报",
            "第12周"
        )
        for (kind in ReminderNotificationKind.entries) {
            val content = lockScreenPublicContent(kind)

            assertEquals("海屿空间提醒", content.title)
            assertTrue(content.body.startsWith("解锁后查看"))
            assertTrue(content.body.isNotEmpty())
            sensitiveSamples.forEach { sample ->
                assertFalse("public title leaked $sample for $kind", content.title.contains(sample))
                assertFalse("public body leaked $sample for $kind", content.body.contains(sample))
            }
        }
        assertEquals("解锁后查看今日课程与考试提醒", lockScreenPublicContent(ReminderNotificationKind.CLASS).body)
        assertEquals("解锁后查看待办事项提醒", lockScreenPublicContent(ReminderNotificationKind.DDL).body)
        assertEquals("解锁后查看考试安排提醒", lockScreenPublicContent(ReminderNotificationKind.EXAM).body)
        assertEquals("解锁后查看今日课程与考试提醒", lockScreenPublicContent(ReminderNotificationKind.DAILY_BRIEFING).body)
    }

    @Test
    fun dailyBriefingMinuteIsClampedParsedAndFormatted() {
        assertEquals(0, clampDailyBriefingMinuteOfDay(-1))
        assertEquals(0, clampDailyBriefingMinuteOfDay(-999))
        assertEquals(420, clampDailyBriefingMinuteOfDay(420))
        assertEquals(1439, clampDailyBriefingMinuteOfDay(1440))
        assertEquals(1439, clampDailyBriefingMinuteOfDay(99999))

        assertEquals(7, dailyBriefingHourOfDay(420))
        assertEquals(0, dailyBriefingMinuteOfHour(420))
        assertEquals(6, dailyBriefingHourOfDay(390))
        assertEquals(30, dailyBriefingMinuteOfHour(390))
        assertEquals(23, dailyBriefingHourOfDay(1439))
        assertEquals(59, dailyBriefingMinuteOfHour(1439))
        assertEquals(0, dailyBriefingHourOfDay(-10))
        assertEquals(0, dailyBriefingMinuteOfHour(-10))

        assertEquals("06:30", formatDailyBriefingTimeLabel(390))
        assertEquals("07:00", formatDailyBriefingTimeLabel(420))
        assertEquals("07:30", formatDailyBriefingTimeLabel(450))
        assertEquals("08:00", formatDailyBriefingTimeLabel(480))
        assertEquals("08:30", formatDailyBriefingTimeLabel(510))
        assertEquals("00:00", formatDailyBriefingTimeLabel(-1))
        assertEquals("23:59", formatDailyBriefingTimeLabel(9999))

        assertEquals(420, DEFAULT_DAILY_BRIEFING_MINUTE_OF_DAY)
        assertEquals(listOf(390, 420, 450, 480, 510), DAILY_BRIEFING_TIME_PRESET_MINUTES)
    }

    @Test
    fun configuredMinuteSchedulesCorrectNextTriggerAndKeepsSevenAmDefault() {
        val zone = ZoneId.of("Asia/Shanghai")
        fun ms(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
            LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

        val now = ms(2026, 12, 18, 6, 0)

        // 默认 420 = 07:00，与原有 nextDailyBriefingTriggerMs 默认参数行为完全一致
        assertEquals(
            ms(2026, 12, 18, 7, 0),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 420)
        )
        assertEquals(
            nextDailyBriefingTriggerMs(now, zone),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 420)
        )
        // 自定义时间 06:30 / 07:30 / 08:30 生效
        assertEquals(
            ms(2026, 12, 18, 6, 30),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 390)
        )
        assertEquals(
            ms(2026, 12, 18, 7, 30),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 450)
        )
        assertEquals(
            ms(2026, 12, 18, 8, 30),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 510)
        )

        // 今天已过设定时间 -> 排到明天同一时间
        val afterSeven = ms(2026, 12, 18, 7, 1)
        assertEquals(
            ms(2026, 12, 19, 7, 0),
            nextDailyBriefingTriggerMsForMinuteOfDay(afterSeven, zone, 420)
        )
        // 正在触发时刻 -> 严格晚于 now，排明天
        assertEquals(
            ms(2026, 12, 19, 7, 0),
            nextDailyBriefingTriggerMsForMinuteOfDay(ms(2026, 12, 18, 7, 0), zone, 420)
        )

        // 越界设置值被 clamp，不抛 IllegalArgumentException
        assertEquals(
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 1439),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 5000)
        )
        assertEquals(
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, 0),
            nextDailyBriefingTriggerMsForMinuteOfDay(now, zone, -1)
        )
    }
}
