package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_NOTIFICATION_ID
import io.github.rex25415.haiyu.schedule.reminder.REMINDER_NOTIFICATION_TAG_CLASS
import io.github.rex25415.haiyu.schedule.reminder.REMINDER_NOTIFICATION_TAG_DAILY_BRIEFING
import io.github.rex25415.haiyu.schedule.reminder.REMINDER_NOTIFICATION_TAG_DDL
import io.github.rex25415.haiyu.schedule.reminder.REMINDER_NOTIFICATION_TAG_EXAM
import io.github.rex25415.haiyu.schedule.reminder.classReminderNotificationId
import io.github.rex25415.haiyu.schedule.reminder.ddlReminderNotificationId
import io.github.rex25415.haiyu.schedule.reminder.examReminderNotificationId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 12 轮 D3 回归：四类提醒通知的 (tag, id) 命名空间互不重叠，同类仍保持原毫秒哈希语义。
 * 通知唯一键是包内 `(tag, id)`，channel 不参与去重。
 */
class Round12ReminderIdTest {

    private fun classKey(t: Long) = REMINDER_NOTIFICATION_TAG_CLASS to classReminderNotificationId(t)
    private fun ddlKey(t: Long) = REMINDER_NOTIFICATION_TAG_DDL to ddlReminderNotificationId(t)
    private fun examKey(t: Long) = REMINDER_NOTIFICATION_TAG_EXAM to examReminderNotificationId(t)
    private fun briefingKey() = REMINDER_NOTIFICATION_TAG_DAILY_BRIEFING to DAILY_BRIEFING_NOTIFICATION_ID

    @Test
    fun fourKindsUsePairwiseDistinctTags() {
        val tags = listOf(
            REMINDER_NOTIFICATION_TAG_CLASS,
            REMINDER_NOTIFICATION_TAG_DDL,
            REMINDER_NOTIFICATION_TAG_EXAM,
            REMINDER_NOTIFICATION_TAG_DAILY_BRIEFING
        )
        assertEquals(4, tags.toSet().size)
        assertTrue(tags.all { it.isNotBlank() })
    }

    @Test
    fun sameTimestampAcrossAllFourKindsNeverCollides() {
        val t = 1_700_000_000_007L
        val keys = setOf(classKey(t), ddlKey(t), examKey(t), briefingKey())
        assertEquals(4, keys.size)
    }

    @Test
    fun classReminderHashEqualToBriefingIdStillDoesNotOverwriteBriefing() {
        // t % 100000 == 7007：旧实现下课程提醒与每日简报共用同一无 tag id=7007，后到者顶掉先到者。
        val t = 7007L
        assertEquals(7007, classReminderNotificationId(t))
        assertEquals(7007, DAILY_BRIEFING_NOTIFICATION_ID)
        assertNotEquals(REMINDER_NOTIFICATION_TAG_CLASS, REMINDER_NOTIFICATION_TAG_DAILY_BRIEFING)
        assertNotEquals(classKey(t), briefingKey())
        // 即便数值 id 相同，四类在任意时刻的 (tag,id) 也两两不同（tag 隔离）。
        for (millis in listOf(7007L, 1_700_000_007_007L, 123_456_789L)) {
            val keys = setOf(classKey(millis), ddlKey(millis), examKey(millis), briefingKey())
            assertEquals(4, keys.size)
        }
    }

    @Test
    fun idsStayInNonNegativePerKindRangesForLargeTimestamps() {
        val samples = listOf(0L, 1L, 7007L, 1_700_000_000_000L, Long.MAX_VALUE)
        for (t in samples) {
            assertTrue(classReminderNotificationId(t) in 0 until 100_000)
            assertTrue(ddlReminderNotificationId(t) in 10_000 until 100_000)
            assertTrue(examReminderNotificationId(t) in 20_000 until 100_000)
        }
        assertEquals(0, classReminderNotificationId(100_000L))
        assertEquals(10_000, ddlReminderNotificationId(90_000L))
        assertEquals(20_000, examReminderNotificationId(80_000L))
    }

    @Test
    fun sameKindDifferentMillisecondsProduceDistinctKeysSoNotificationsAccumulate() {
        val t = 1_700_000_000_000L
        val later = t + 1L
        assertNotEquals(classKey(t), classKey(later))
        assertNotEquals(ddlKey(t), ddlKey(later))
        assertNotEquals(examKey(t), examKey(later))
        // 不同类之间即使毫秒相同也保留各自独立的一条。
        assertNotEquals(classKey(t), ddlKey(t))
        assertNotEquals(classKey(t), examKey(t))
        assertNotEquals(ddlKey(t), examKey(t))
        assertNotEquals(ddlKey(t), briefingKey())
        assertNotEquals(examKey(t), briefingKey())
    }

    @Test
    fun sameKindSameMillisecondMergesExactlyAsBefore() {
        val t = 1_700_000_000_123L
        assertEquals(classKey(t), classKey(t))
        assertEquals(ddlKey(t), ddlKey(t))
        assertEquals(examKey(t), examKey(t))
        assertEquals(briefingKey(), briefingKey())
    }
}
