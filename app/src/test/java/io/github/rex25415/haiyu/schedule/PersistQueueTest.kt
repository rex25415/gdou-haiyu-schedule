package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.PERSIST_FAILURE_MESSAGE
import io.github.rex25415.haiyu.schedule.data.PersistQueue
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 持久化队列纯 JVM 单测（F3/O1）：
 * - 合并写：高频 enqueue 只写最新完整快照，写盘期间到达的新快照最后必写；
 * - 失败保留：写失败/抛异常不丢快照，错误置位、有界退避重试、成功后清错；
 * - 重试耗尽：保留待写与错误、不忙等，之后 retryPersistNow / 新 enqueue / flushBlocking 都能再触发；
 * - flushBlocking：成功/超时/失败耗尽语义，以及在 drain 回调、executor 线程上调用不会自等死锁。
 */
class PersistQueueTest {

    /** 手动 executor：测试自己决定何时运行排队的 drain 任务，便于观察“写盘前合并”和“重试耗尽后不自动重排”。 */
    private class ManualExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            synchronized(tasks) { tasks.addLast(command) }
        }

        fun queuedCount(): Int = synchronized(tasks) { tasks.size }

        fun runNext(): Boolean {
            val next = synchronized(tasks) { tasks.removeFirstOrNull() } ?: return false
            next.run()
            return true
        }

        fun runAll() {
            var guard = 0
            while (runNext()) {
                guard++
                check(guard < 10_000) { "drain loop did not settle" }
            }
        }
    }

    /** 同步 executor：execute 立即在调用线程跑完，等价于“入队即写完”。 */
    private class DirectExecutor : Executor {
        override fun execute(command: Runnable) {
            command.run()
        }
    }

    private fun snapshot(label: String): AppDataSnapshot {
        val base = createFreshSnapshot(LocalDate.of(2026, 8, 15))
        return base.copy(settings = base.settings.copy(academicYearLabel = label))
    }

    @Test
    fun enqueueCoalescesBurstsAndPersistsOnlyLatestSnapshot() {
        val executor = ManualExecutor()
        val persisted = mutableListOf<AppDataSnapshot>()
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot -> persisted.add(snapshot); true },
            sleeper = {}
        )
        val s1 = snapshot("s1")
        val s2 = snapshot("s2")
        val s3 = snapshot("s3")

        queue.enqueue(s1)
        queue.enqueue(s2)
        queue.enqueue(s3)
        assertTrue(queue.hasPendingSnapshot())
        assertEquals(1, executor.queuedCount())
        assertTrue(persisted.isEmpty())

        executor.runAll()
        assertEquals(listOf(s3), persisted)
        assertFalse(queue.hasPendingSnapshot())
        assertFalse(queue.isDraining())
        assertEquals(0, executor.queuedCount())
    }

    @Test
    fun enqueueDuringInFlightWriteIsPersistedAfterCurrentWrite() {
        val executor = ManualExecutor()
        val persisted = mutableListOf<AppDataSnapshot>()
        val s1 = snapshot("s1")
        val s2 = snapshot("s2")
        lateinit var queue: PersistQueue
        queue = PersistQueue(
            executor = executor,
            persist = { snapshot ->
                persisted.add(snapshot)
                if (snapshot == s1) queue.enqueue(s2)
                true
            },
            sleeper = {}
        )

        queue.enqueue(s1)
        executor.runAll()

        assertEquals(listOf(s1, s2), persisted)
        assertFalse(queue.hasPendingSnapshot())
        assertNull(queue.currentErrorOrNull())
        assertEquals(0, executor.queuedCount())
    }

    @Test
    fun concurrentEnqueuesDuringBlockedWriteNeverLoseLatestSnapshot() {
        val executor = Executors.newSingleThreadExecutor()
        val firstWriteStarted = CountDownLatch(1)
        val releaseFirstWrite = CountDownLatch(1)
        val persisted = Collections.synchronizedList(mutableListOf<AppDataSnapshot>())
        val s1 = snapshot("s1")
        val s2 = snapshot("s2")
        val s3 = snapshot("s3")
        val s4 = snapshot("s4")
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot ->
                persisted.add(snapshot)
                if (snapshot == s1) {
                    firstWriteStarted.countDown()
                    releaseFirstWrite.await(3, TimeUnit.SECONDS)
                }
                true
            },
            sleeper = {}
        )
        try {
            queue.enqueue(s1)
            assertTrue("first write should start", firstWriteStarted.await(3, TimeUnit.SECONDS))
            queue.enqueue(s2)
            queue.enqueue(s3)
            queue.enqueue(s4)
            releaseFirstWrite.countDown()

            assertTrue("flush should persist latest snapshot", queue.flushBlocking(3000L))
            assertFalse(queue.hasPendingSnapshot())
            assertEquals(s1, persisted.first())
            assertEquals(s4, persisted.last())
            assertFalse("superseded s2/s3 need not be written", persisted.contains(s2))
            assertFalse(persisted.contains(s3))
            assertNull(queue.currentErrorOrNull())
        } finally {
            releaseFirstWrite.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun manyConcurrentProducersConvergeOnLatestSnapshot() {
        val writeExecutor = Executors.newSingleThreadExecutor()
        val producers = Executors.newFixedThreadPool(4)
        val startGate = CountDownLatch(1)
        val persisted = Collections.synchronizedList(mutableListOf<AppDataSnapshot>())
        val queue = PersistQueue(
            executor = writeExecutor,
            persist = { snapshot -> persisted.add(snapshot); true },
            sleeper = {}
        )
        try {
            val futures = (0 until 4).map { producer ->
                producers.submit {
                    startGate.await(2, TimeUnit.SECONDS)
                    for (i in 0 until 25) {
                        queue.enqueue(snapshot("p$producer-$i"))
                    }
                }
            }
            startGate.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }

            val finalSnapshot = snapshot("final")
            queue.enqueue(finalSnapshot)
            assertTrue(queue.flushBlocking(3000L))
            assertEquals(finalSnapshot, persisted.last())
            assertFalse(queue.hasPendingSnapshot())
            assertNull(queue.currentErrorOrNull())
        } finally {
            producers.shutdownNow()
            writeExecutor.shutdownNow()
        }
    }

    @Test
    fun failedWriteRetainsSnapshotRetriesWithBackoffAndClearsErrorOnSuccess() {
        val executor = ManualExecutor()
        val persisted = mutableListOf<AppDataSnapshot>()
        val sleeps = mutableListOf<Long>()
        val errors = mutableListOf<String?>()
        var failuresLeft = 2
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot ->
                persisted.add(snapshot)
                if (failuresLeft > 0) {
                    failuresLeft--
                    false
                } else {
                    true
                }
            },
            onErrorChanged = { errors.add(it) },
            retryDelaysMs = listOf(10L, 20L, 30L),
            sleeper = { sleeps.add(it) }
        )

        queue.enqueue(snapshot("retry"))
        executor.runAll()

        // 第 1 次失败 + 2 次退避重试后第 3 次成功
        assertEquals(3, persisted.size)
        assertEquals(listOf(10L, 20L), sleeps)
        assertFalse(queue.hasPendingSnapshot())
        assertNull(queue.currentErrorOrNull())
        assertEquals(listOf(PERSIST_FAILURE_MESSAGE, null), errors)
    }

    @Test
    fun exhaustedRetriesKeepPendingAndErrorWithoutBusyLoopThenRetryPersistNowSucceeds() {
        val executor = ManualExecutor()
        val attempts = mutableListOf<AppDataSnapshot>()
        val sleeps = mutableListOf<Long>()
        val errors = mutableListOf<String?>()
        var shouldSucceed = false
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot -> attempts.add(snapshot); shouldSucceed },
            onErrorChanged = { errors.add(it) },
            retryDelaysMs = listOf(10L, 20L, 30L),
            sleeper = { sleeps.add(it) }
        )
        val s = snapshot("always-fail")

        queue.enqueue(s)
        executor.runAll()

        // 初次 + 3 次重试 = 4 次尝试；随后必须有界退出，不自动重排（不忙等）。
        assertEquals(4, attempts.size)
        assertEquals(listOf(10L, 20L, 30L), sleeps)
        assertTrue(queue.hasPendingSnapshot())
        assertEquals(PERSIST_FAILURE_MESSAGE, queue.currentErrorOrNull())
        assertFalse(queue.isDraining())
        assertEquals(0, executor.queuedCount())
        assertEquals(listOf<String?>(PERSIST_FAILURE_MESSAGE), errors)

        // 用户清理空间后手动重试：再开一轮（预算重置），成功写入并清错。
        shouldSucceed = true
        queue.retryPersistNow()
        assertEquals(1, executor.queuedCount())
        executor.runAll()

        assertEquals(5, attempts.size)
        assertFalse(queue.hasPendingSnapshot())
        assertNull(queue.currentErrorOrNull())
        assertEquals(listOf<String?>(PERSIST_FAILURE_MESSAGE, null), errors)
        assertEquals(0, executor.queuedCount())
    }

    @Test
    fun newEnqueueAfterExhaustionTriggersFreshRetryCycleWithLatestSnapshot() {
        val executor = ManualExecutor()
        val attempts = mutableListOf<AppDataSnapshot>()
        var shouldSucceed = false
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot -> attempts.add(snapshot); shouldSucceed },
            retryDelaysMs = emptyList(),
            sleeper = {}
        )
        val s1 = snapshot("s1")
        val s2 = snapshot("s2")

        queue.enqueue(s1)
        executor.runAll()
        assertEquals(1, attempts.size)
        assertTrue(queue.hasPendingSnapshot())
        assertEquals(PERSIST_FAILURE_MESSAGE, queue.currentErrorOrNull())

        shouldSucceed = true
        queue.enqueue(s2)
        executor.runAll()

        assertEquals(listOf(s1, s2), attempts)
        assertFalse(queue.hasPendingSnapshot())
        assertNull(queue.currentErrorOrNull())
    }

    @Test
    fun enqueueDuringFinalFailingAttemptGetsAnotherRetryCycle() {
        val executor = ManualExecutor()
        val attempts = mutableListOf<AppDataSnapshot>()
        val sleeps = mutableListOf<Long>()
        val s1 = snapshot("s1")
        val s2 = snapshot("s2")
        lateinit var queue: PersistQueue
        queue = PersistQueue(
            executor = executor,
            persist = { snapshot ->
                attempts.add(snapshot)
                // 第 4 次（本轮最后一次）尝试期间到达新快照：尚未被尝试，收尾时必须自动再排一轮。
                if (snapshot == s1 && attempts.size == 4) queue.enqueue(s2)
                false
            },
            retryDelaysMs = listOf(5L, 6L, 7L),
            sleeper = { sleeps.add(it) }
        )

        queue.enqueue(s1)
        executor.runAll()

        assertEquals(8, attempts.size)
        assertEquals(4, attempts.count { it == s1 })
        assertEquals(4, attempts.count { it == s2 })
        assertEquals(listOf(5L, 6L, 7L, 5L, 6L, 7L), sleeps)
        assertTrue(queue.hasPendingSnapshot())
        assertEquals(PERSIST_FAILURE_MESSAGE, queue.currentErrorOrNull())
        assertEquals(0, executor.queuedCount())
    }

    @Test
    fun persistExceptionIsTreatedAsFailureAndRetried() {
        val executor = ManualExecutor()
        val attempts = mutableListOf<AppDataSnapshot>()
        val errors = mutableListOf<String?>()
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot ->
                attempts.add(snapshot)
                if (attempts.size == 1) throw IllegalStateException("simulated disk error")
                true
            },
            onErrorChanged = { errors.add(it) },
            retryDelaysMs = listOf(1L),
            sleeper = {}
        )

        queue.enqueue(snapshot("throws-once"))
        executor.runAll()

        assertEquals(2, attempts.size)
        assertFalse(queue.hasPendingSnapshot())
        assertNull(queue.currentErrorOrNull())
        assertEquals(listOf(PERSIST_FAILURE_MESSAGE, null), errors)
    }

    @Test
    fun retryPersistNowIsNoOpWhenNothingPending() {
        val executor = ManualExecutor()
        val queue = PersistQueue(executor, persist = { true }, sleeper = {})

        queue.retryPersistNow()

        assertEquals(0, executor.queuedCount())
        assertFalse(queue.isDraining())
        assertFalse(queue.hasPendingSnapshot())
    }

    @Test
    fun flushBlockingReturnsTrueImmediatelyWhenNothingPending() {
        val executor = ManualExecutor()
        val queue = PersistQueue(executor, persist = { true }, sleeper = {})

        assertTrue(queue.flushBlocking(50L))
        assertEquals(0, executor.queuedCount())
    }

    @Test
    fun flushBlockingTriggersRetryAfterExhaustionAndReportsFailureWhenStillFailing() {
        val executor = DirectExecutor()
        val attempts = mutableListOf<AppDataSnapshot>()
        var shouldSucceed = false
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot -> attempts.add(snapshot); shouldSucceed },
            retryDelaysMs = emptyList(),
            sleeper = {}
        )
        val s = snapshot("flush-retry")

        queue.enqueue(s)
        assertEquals(1, attempts.size)
        assertTrue(queue.hasPendingSnapshot())
        assertEquals(PERSIST_FAILURE_MESSAGE, queue.currentErrorOrNull())

        // 仍失败：flushBlocking 只尝试一轮（无退避）后返回 false，快照与错误保留。
        assertFalse(queue.flushBlocking(2000L))
        assertEquals(2, attempts.size)
        assertTrue(queue.hasPendingSnapshot())
        assertEquals(PERSIST_FAILURE_MESSAGE, queue.currentErrorOrNull())

        // 恢复可写：flushBlocking 再次触发重试并等待成功，返回 true 且清错。
        shouldSucceed = true
        assertTrue(queue.flushBlocking(2000L))
        assertEquals(3, attempts.size)
        assertFalse(queue.hasPendingSnapshot())
        assertNull(queue.currentErrorOrNull())
    }

    @Test
    fun flushBlockingTimesOutWhileWriteIsBlockedThenSucceedsAfterRelease() {
        val executor = Executors.newSingleThreadExecutor()
        val writeStarted = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        val queue = PersistQueue(
            executor = executor,
            persist = {
                writeStarted.countDown()
                releaseWrite.await(3, TimeUnit.SECONDS)
                true
            },
            sleeper = {}
        )
        try {
            queue.enqueue(snapshot("blocked"))
            assertTrue(writeStarted.await(3, TimeUnit.SECONDS))

            assertFalse("timeout must return false while write is still in flight", queue.flushBlocking(100L))
            assertTrue(queue.hasPendingSnapshot())

            releaseWrite.countDown()
            assertTrue(queue.flushBlocking(3000L))
            assertFalse(queue.hasPendingSnapshot())
            assertNull(queue.currentErrorOrNull())
        } finally {
            releaseWrite.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun flushBlockingOnAnotherThreadWaitsForInFlightWriteToFinish() {
        val executor = Executors.newSingleThreadExecutor()
        val writeStarted = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        val flushDone = CountDownLatch(1)
        val flushResult = AtomicReference<Boolean>()
        val queue = PersistQueue(
            executor = executor,
            persist = {
                writeStarted.countDown()
                releaseWrite.await(3, TimeUnit.SECONDS)
                true
            },
            sleeper = {}
        )
        try {
            queue.enqueue(snapshot("wait-for-write"))
            assertTrue(writeStarted.await(3, TimeUnit.SECONDS))

            val flusher = Thread {
                flushResult.set(queue.flushBlocking(3000L))
                flushDone.countDown()
            }
            flusher.start()
            // 写盘仍被阻塞时 flush 不应提前返回。
            assertFalse(flushDone.await(80, TimeUnit.MILLISECONDS))
            releaseWrite.countDown()

            assertTrue(flushDone.await(3, TimeUnit.SECONDS))
            assertTrue(flushResult.get())
            assertFalse(queue.hasPendingSnapshot())
        } finally {
            releaseWrite.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun flushBlockingInsideDrainCallbackDoesNotSelfWait() {
        val executor = ManualExecutor()
        val queueRef = AtomicReference<PersistQueue>()
        val insideFlushResult = AtomicReference<Boolean>()
        val s = snapshot("drain-callback")
        val queue = PersistQueue(
            executor = executor,
            persist = {
                insideFlushResult.set(queueRef.get().flushBlocking(10_000L))
                true
            },
            sleeper = {}
        )
        queueRef.set(queue)

        val startedAt = System.nanoTime()
        queue.enqueue(s)
        executor.runAll()
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

        assertEquals(false, insideFlushResult.get())
        assertFalse(queue.hasPendingSnapshot())
        assertTrue("drain-thread flush must return immediately, took ${elapsedMs}ms", elapsedMs < 2000L)
    }

    @Test
    fun flushBlockingOnExecutorThreadRunsInlineInsteadOfWaitingForItself() {
        val executor = ManualExecutor()
        val persisted = mutableListOf<AppDataSnapshot>()
        val pretendingExecutorThread = AtomicBoolean(false)
        val queue = PersistQueue(
            executor = executor,
            persist = { snapshot -> persisted.add(snapshot); true },
            sleeper = {},
            isExecutorThread = { pretendingExecutorThread.get() }
        )

        // 模拟：drain 任务已排进单线程 executor 但尚未执行，此时占用该 executor 线程的另一个任务调用 flushBlocking。
        queue.enqueue(snapshot("inline"))
        assertTrue(queue.isDraining())
        assertEquals(1, executor.queuedCount())

        pretendingExecutorThread.set(true)
        val flushed = queue.flushBlocking(1000L)
        pretendingExecutorThread.set(false)

        assertTrue(flushed)
        assertEquals(1, persisted.size)
        assertFalse(queue.hasPendingSnapshot())
        assertFalse(queue.isDraining())
        // 已排队的 drain 任务之后仍会被 executor 执行，但无事可做，不会重复写。
        executor.runAll()
        assertEquals(1, persisted.size)
    }
}
