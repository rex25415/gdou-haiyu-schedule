package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.reminder.BootRetryPolicy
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
}
