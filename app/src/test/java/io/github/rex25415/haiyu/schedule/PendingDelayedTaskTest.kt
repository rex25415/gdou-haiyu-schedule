package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.ui.components.PendingDelayedTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C3 回归：EphemeralGdouWebSheet 断连 260ms 自动重试的延迟任务必须可取消、
 * 新任务替换旧任务、销毁后不再执行（避免 WebView.destroy() 之后 loadUrl 崩溃/泄漏）。
 */
class PendingDelayedTaskTest {

    private class FakeMainScheduler {
        data class Entry(val delayMs: Long, val runnable: Runnable)

        val entries = mutableListOf<Entry>()
        val pendingCount: Int get() = entries.size

        fun schedule(runnable: Runnable, delayMs: Long) {
            entries += Entry(delayMs, runnable)
        }

        fun cancel(runnable: Runnable) {
            entries.removeAll { it.runnable === runnable }
        }

        fun takeFirst(): Runnable = entries.removeAt(0).runnable

        fun runAll() {
            while (entries.isNotEmpty()) {
                entries.removeAt(0).runnable.run()
            }
        }
    }

    @Test
    fun scheduledRetryRunsOnceAfterDelayAndReleasesSlot() {
        val scheduler = FakeMainScheduler()
        var runs = 0
        val task = PendingDelayedTask(scheduler::schedule, scheduler::cancel)

        assertTrue(task.schedule(260L) { runs++ })
        assertEquals(1, scheduler.pendingCount)
        assertEquals(260L, scheduler.entries.single().delayMs)

        scheduler.runAll()
        assertEquals(1, runs)
        assertEquals(0, scheduler.pendingCount)

        // 一次性任务：不会因再次触发 runAll 而重跑
        scheduler.runAll()
        assertEquals(1, runs)
    }

    @Test
    fun reschedulingCancelsOlderTaskAndStaleRunnableIsIgnored() {
        val scheduler = FakeMainScheduler()
        var firstRuns = 0
        var secondRuns = 0
        val task = PendingDelayedTask(scheduler::schedule, scheduler::cancel)

        task.schedule(260L) { firstRuns++ }
        val staleRunnable = scheduler.takeFirst()
        task.schedule(260L) { secondRuns++ }
        // 模拟已排队但被顶替的旧 Runnable 仍被误执行：必须 no-op
        staleRunnable.run()
        assertEquals(0, firstRuns)
        assertEquals(1, scheduler.pendingCount)

        scheduler.runAll()
        assertEquals(1, secondRuns)
        assertEquals(0, firstRuns)
    }

    @Test
    fun schedulingAgainWhilePreviousStillQueuedRemovesIt() {
        val scheduler = FakeMainScheduler()
        var firstRuns = 0
        var secondRuns = 0
        val task = PendingDelayedTask(scheduler::schedule, scheduler::cancel)

        task.schedule(260L) { firstRuns++ }
        task.schedule(100L) { secondRuns++ }
        assertEquals(1, scheduler.pendingCount)
        assertEquals(100L, scheduler.entries.single().delayMs)

        scheduler.runAll()
        assertEquals(0, firstRuns)
        assertEquals(1, secondRuns)
    }

    @Test
    fun cancelPreventsPendingRetryAndAllowsLaterRetry() {
        val scheduler = FakeMainScheduler()
        var runs = 0
        val task = PendingDelayedTask(scheduler::schedule, scheduler::cancel)

        task.schedule(260L) { runs++ }
        task.cancel()
        assertEquals(0, scheduler.pendingCount)
        scheduler.runAll()
        assertEquals(0, runs)

        // cancel 只取消当前任务，不销毁控制器；后续仍可登记新重试
        assertTrue(task.schedule(260L) { runs++ })
        scheduler.runAll()
        assertEquals(1, runs)
    }

    @Test
    fun disposeCancelsPendingRetryAndPermanentlyRejectsNewTasks() {
        val scheduler = FakeMainScheduler()
        var runs = 0
        val task = PendingDelayedTask(scheduler::schedule, scheduler::cancel)

        task.schedule(260L) { runs++ }
        task.dispose()
        assertEquals(0, scheduler.pendingCount)
        scheduler.runAll()
        assertEquals(0, runs)

        assertFalse(task.schedule(260L) { runs++ })
        assertEquals(0, scheduler.pendingCount)
        scheduler.runAll()
        assertEquals(0, runs)

        // dispose/cancel 幂等
        task.dispose()
        task.cancel()
    }

    @Test
    fun actionCanRescheduleItselfBecauseSlotIsReleasedBeforeExecution() {
        val scheduler = FakeMainScheduler()
        var runs = 0
        val task = PendingDelayedTask(scheduler::schedule, scheduler::cancel)

        task.schedule(260L) {
            runs++
            if (runs == 1) {
                assertTrue(task.schedule(50L) { runs++ })
            }
        }
        scheduler.runAll()
        assertEquals(2, runs)
        assertEquals(0, scheduler.pendingCount)
    }
}
