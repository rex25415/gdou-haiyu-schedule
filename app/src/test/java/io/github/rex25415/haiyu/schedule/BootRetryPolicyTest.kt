package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.reminder.BootRetryPolicy
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.reminder.ACTION_DAILY_BRIEFING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1-2：冷进程提醒广播的等待预算与超时重投策略。 */
class BootRetryPolicyTest {

    @Test
    fun receiverWaitBudgetFitsInsideGoAsyncWindow() {
        assertEquals(6_000L, BootRetryPolicy.RECEIVER_WAIT_MS)
        assertTrue("等待上限需明显低于系统 ~10s 的 goAsync 预算", BootRetryPolicy.RECEIVER_WAIT_MS <= 8_000L)
        assertTrue("等待上限需大于普通启动耗时", BootRetryPolicy.RECEIVER_WAIT_MS >= 3_000L)
    }

    @Test
    fun retriesAreBounded() {
        assertTrue("原始广播（retryCount=0）超时应重投一次", BootRetryPolicy.shouldRetry(0))
        assertTrue("第一次重投超时仍可再投一次", BootRetryPolicy.shouldRetry(1))
        assertFalse("达到上限后不再无限重投", BootRetryPolicy.shouldRetry(2))
        assertFalse(BootRetryPolicy.shouldRetry(99))
        assertEquals(2, BootRetryPolicy.MAX_RETRIES)
    }

    @Test
    fun retryDelaysGrowAndAreClamped() {
        assertEquals(15_000L, BootRetryPolicy.retryDelayMs(1))
        assertEquals(30_000L, BootRetryPolicy.retryDelayMs(2))
        assertEquals("异常 retryCount 不得让延迟为负/无限", 15_000L, BootRetryPolicy.retryDelayMs(0))
        assertEquals(30_000L, BootRetryPolicy.retryDelayMs(99))
    }

    @Test
    fun retryRequestCodesMatchReceiverRule_andAreUniquePerActionAndRetryCount() {
        val contentActions = listOf(
            ClassReminderScheduler.ACTION_CLASS_REMINDER,
            ClassReminderScheduler.ACTION_DDL_REMINDER,
            ClassReminderScheduler.ACTION_EXAM_REMINDER,
            ACTION_DAILY_BRIEFING
        )
        val allCodes = contentActions.flatMap { BootRetryPolicy.bootRetryRequestCodes(it) }
        assertEquals("4 类内容广播 × 2 次可能重投", 8, allCodes.size)
        assertEquals("不同 action/retryCount 的 requestCode 不得碰撞", 8, allCodes.toSet().size)

        for (action in contentActions) {
            val codes = BootRetryPolicy.bootRetryRequestCodes(action)
            assertEquals(BootRetryPolicy.MAX_RETRIES, codes.size)
            codes.forEachIndexed { index, code ->
                val retryCount = index + 1
                val expected = 0x6A000000 + (action.hashCode() and 0xFFFF) * 4 + (retryCount and 0x3)
                assertEquals(expected, code)
                assertEquals(BootRetryPolicy.bootRetryRequestCode(action, retryCount), code)
                assertTrue("高位保留区避开提醒/简报 requestCode", code >= 0x6A000000)
            }
        }
        // 原始 receiver 对 null action 的兜底 key 与低两位掩码保持不变。
        assertEquals(
            0x6A000000 + ("haiyu_boot_retry".hashCode() and 0xFFFF) * 4 + 1,
            BootRetryPolicy.bootRetryRequestCode(null, 1)
        )
        assertEquals(
            BootRetryPolicy.bootRetryRequestCode(ClassReminderScheduler.ACTION_CLASS_REMINDER, 1),
            BootRetryPolicy.bootRetryRequestCode(ClassReminderScheduler.ACTION_CLASS_REMINDER, 5)
        )
    }

    @Test
    fun bootRetriesToCancel_onlyCoversDisabledOrDemoGatedContentActions() {
        val reminderCodes = listOf(
            ClassReminderScheduler.ACTION_CLASS_REMINDER,
            ClassReminderScheduler.ACTION_DDL_REMINDER,
            ClassReminderScheduler.ACTION_EXAM_REMINDER
        ).flatMap { action -> BootRetryPolicy.bootRetryRequestCodes(action).map { action to it } }
        val briefingCodes = BootRetryPolicy.bootRetryRequestCodes(ACTION_DAILY_BRIEFING)
            .map { ACTION_DAILY_BRIEFING to it }

        // 开关全开、非示例：不取消任何重投（开机重试在开启时仍有效）。
        assertTrue(BootRetryPolicy.bootRetriesToCancel(false, true, true).isEmpty())

        // 关闭提醒（简报仍开）：只取消课程/DDL/考试的旧重投，简报重投保留。
        val reminderOff = BootRetryPolicy.bootRetriesToCancel(
            demoDataActive = false,
            reminderEnabled = false,
            dailyBriefingEnabled = true
        )
        assertEquals(reminderCodes, reminderOff)
        assertEquals(6, reminderOff.size)

        // 关闭简报（提醒仍开）：只取消简报重投，提醒类重投保留。
        val briefingOff = BootRetryPolicy.bootRetriesToCancel(
            demoDataActive = false,
            reminderEnabled = true,
            dailyBriefingEnabled = false
        )
        assertEquals(briefingCodes, briefingOff)

        // 两个开关都关：全部内容类重投取消。
        assertEquals(
            reminderCodes + briefingCodes,
            BootRetryPolicy.bootRetriesToCancel(false, false, false)
        )

        // 示例态：无论开关值一律取消全部内容类重投。
        assertEquals(
            reminderCodes + briefingCodes,
            BootRetryPolicy.bootRetriesToCancel(true, true, true)
        )
        assertEquals(
            reminderCodes + briefingCodes,
            BootRetryPolicy.bootRetriesToCancel(true, true, false)
        )
        assertEquals(
            reminderCodes + briefingCodes,
            BootRetryPolicy.bootRetriesToCancel(true, false, true)
        )

        // 小组件午夜刷新等非内容广播的重投永远不在取消范围内。
        val cancelledActions = BootRetryPolicy.bootRetriesToCancel(true, false, false).map { it.first }.toSet()
        assertFalse(ClassReminderScheduler.ACTION_MIDNIGHT_WIDGET_REFRESH in cancelledActions)
        assertEquals(
            setOf(
                ClassReminderScheduler.ACTION_CLASS_REMINDER,
                ClassReminderScheduler.ACTION_DDL_REMINDER,
                ClassReminderScheduler.ACTION_EXAM_REMINDER,
                ACTION_DAILY_BRIEFING
            ),
            cancelledActions
        )
    }
}
