package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeCoordinator
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 第 12 轮 F5/R5：NetworkProbeCoordinator 的真实并发计数、取消/异常清理与代次陈旧保护。
 * 不依赖 Android Context；协程用 UNDISPATCHED 精确控制进入顺序，所有等待都有超时保护。
 */
class Round12ProbeFlightTest {

    private fun result(
        latencyMs: Long,
        state: CampusNetworkState = CampusNetworkState.ON_CAMPUS_DIRECT_READY
    ): NetworkProbeResult = NetworkProbeResult(
        state = state,
        isOnWifi = state == CampusNetworkState.ON_CAMPUS_DIRECT_READY,
        jwLatencyMs = latencyMs,
        wfwLatencyMs = latencyMs,
        authLatencyMs = latencyMs
    )

    @Test
    fun sameKeyConcurrentCallersShareOneProbeAndForceRefreshBypassesCache() = runBlocking {
        withTimeout(5_000L) {
            var nowMs = 1_000L
            val coordinator = NetworkProbeCoordinator(clock = { nowMs })
            var networkKey = "A"
            val runnerCalls = AtomicInteger(0)
            val unexpectedCalls = AtomicInteger(0)
            val generations = CopyOnWriteArrayList<Long>()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val runner: suspend (Long) -> NetworkProbeResult = { generation ->
                runnerCalls.incrementAndGet()
                generations.add(generation)
                started.complete(Unit)
                release.await()
                result(latencyMs = generation)
            }
            val sameNetwork = { networkKey == "A" }
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.probeCached("A", 45_000L, forceRefresh = false, probe = runner, stillOnSameNetwork = sameNetwork)
            }
            started.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.probeCached("A", 45_000L, forceRefresh = false, probe = runner, stillOnSameNetwork = sameNetwork)
            }
            val forcedWhileInFlight = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.probeCached("A", 45_000L, forceRefresh = true, probe = runner, stillOnSameNetwork = sameNetwork)
            }
            try {
                assertEquals("同 key 在途（含 forceRefresh）应只调用真实探测一次", 1, runnerCalls.get())
            } finally {
                release.complete(Unit)
            }

            val expected = result(latencyMs = 1L)
            assertEquals(expected, first.await())
            assertEquals(expected, second.await())
            assertEquals(expected, forcedWhileInFlight.await())
            assertEquals(1, runnerCalls.get())
            assertEquals(listOf(1L), generations)

            // 在途结束且缓存新鲜：普通 probeCached 不应再调用 runner。
            val cached = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { unexpectedCalls.incrementAndGet(); result(latencyMs = 999L) },
                stillOnSameNetwork = sameNetwork
            )
            assertEquals(expected, cached)
            assertEquals(0, unexpectedCalls.get())
            assertEquals(1, runnerCalls.get())
            assertEquals("缓存应属于 A 指纹", expected, coordinator.freshCached("A", 45_000L, nowMs))
            assertNull("缓存不能跨指纹命中", coordinator.freshCached("B", 45_000L, nowMs))
            assertNull("恰好到 TTL 边界不算新鲜", coordinator.freshCached("A", 45_000L, nowMs + 45_000L))

            // forceRefresh 绕过已完成的新鲜缓存：无在途时启动新一次探测（generation=2）。
            nowMs = 2_000L
            val refreshed = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = true,
                probe = { generation ->
                    runnerCalls.incrementAndGet()
                    generations.add(generation)
                    result(latencyMs = 200L)
                },
                stillOnSameNetwork = sameNetwork
            )
            assertEquals(200L, refreshed.jwLatencyMs)
            assertEquals(2, runnerCalls.get())
            assertEquals(listOf(1L, 2L), generations)
            assertEquals(refreshed, coordinator.freshCached("A", 45_000L, nowMs))

            // 强制刷新后恢复普通读取缓存，不重复探测。
            val reused = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { unexpectedCalls.incrementAndGet(); result(latencyMs = 777L) },
                stillOnSameNetwork = sameNetwork
            )
            assertEquals(refreshed, reused)
            assertEquals(0, unexpectedCalls.get())
            assertEquals(2, runnerCalls.get())
        }
    }

    @Test
    fun differentKeysRunConcurrentlyWithoutSharingAndOnlyLatestWritesCache() = runBlocking {
        withTimeout(5_000L) {
            val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
            val callsA = AtomicInteger(0)
            val callsB = AtomicInteger(0)
            val startedA = CompletableDeferred<Unit>()
            val startedB = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val resultA = result(latencyMs = 110L)
            val resultB = result(latencyMs = 220L)
            var networkKey = "A"
            val jobA = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.probeCached(
                    key = "A",
                    maxAgeMs = 45_000L,
                    forceRefresh = false,
                    probe = {
                        callsA.incrementAndGet()
                        startedA.complete(Unit)
                        release.await()
                        resultA
                    },
                    stillOnSameNetwork = { networkKey == "A" }
                )
            }
            startedA.await()
            networkKey = "B"
            val jobB = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.probeCached(
                    key = "B",
                    maxAgeMs = 45_000L,
                    forceRefresh = false,
                    probe = {
                        callsB.incrementAndGet()
                        startedB.complete(Unit)
                        release.await()
                        resultB
                    },
                    stillOnSameNetwork = { networkKey == "B" }
                )
            }
            try {
                startedB.await()
                assertEquals("A 应已执行 1 次", 1, callsA.get())
                assertEquals("B 应独立执行 1 次，不能加入 A 的在途", 1, callsB.get())
            } finally {
                release.complete(Unit)
            }
            assertEquals(resultA, jobA.await())
            assertEquals(resultB, jobB.await())
            assertEquals(1, callsA.get())
            assertEquals(1, callsB.get())
            assertEquals("最终缓存必须是较新的 B 代次", resultB, coordinator.freshCached("B", 45_000L, 1_000L))
            assertNull("被 B 接管的旧 A 结果不得写缓存", coordinator.freshCached("A", 45_000L, 1_000L))
        }
    }

    @Test
    fun staleSameKeyAfterBToAProbeCannotOverwriteNewerGeneration() = runBlocking {
        withTimeout(5_000L) {
            val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
            val generations = CopyOnWriteArrayList<Long>()
            val oldStarted = CompletableDeferred<Unit>()
            val releaseOld = CompletableDeferred<Unit>()
            val oldResult = result(latencyMs = 111L)
            val middleResult = result(latencyMs = 222L)
            val newResult = result(latencyMs = 333L)
            val oldJob = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.probeCached(
                    key = "A",
                    maxAgeMs = 45_000L,
                    forceRefresh = false,
                    probe = { generation ->
                        generations.add(generation)
                        oldStarted.complete(Unit)
                        releaseOld.await()
                        oldResult
                    },
                    // 网络最终回到 A：只靠 generation 也必须拒绝旧代次写缓存。
                    stillOnSameNetwork = { true }
                )
            }
            oldStarted.await()
            val middle = coordinator.probeCached(
                key = "B",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { generation ->
                    generations.add(generation)
                    middleResult
                },
                stillOnSameNetwork = { true }
            )
            assertEquals(middleResult, middle)
            val newer = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { generation ->
                    generations.add(generation)
                    newResult
                },
                stillOnSameNetwork = { true }
            )
            assertEquals("A→B→A 下的新 A 调用应创建新探测而不是复用旧 A", newResult, newer)
            releaseOld.complete(Unit)
            assertEquals("旧调用仍拿到自己的结果", oldResult, oldJob.await())
            assertEquals(listOf(1L, 2L, 3L), generations)
            assertEquals("最终缓存必须来自最新 A 代次", newResult, coordinator.freshCached("A", 45_000L, 1_000L))
            assertNull("中间 B 缓存已被更新的 A 取代", coordinator.freshCached("B", 45_000L, 1_000L))
        }
    }

    @Test
    fun latestProbeStillSkipsCacheWhenEndNetworkSignatureChanged() = runBlocking {
        withTimeout(5_000L) {
            val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
            val calls = AtomicInteger(0)
            val expected = result(latencyMs = 330L)
            val changedDuringProbe = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { calls.incrementAndGet(); expected },
                stillOnSameNetwork = { false }
            )
            assertEquals("即使不写缓存，成功结果仍须返回调用方", expected, changedDuringProbe)
            assertNull("结束指纹不同则不得写缓存", coordinator.freshCached("A", 45_000L, 1_000L))

            val next = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { calls.incrementAndGet(); expected },
                stillOnSameNetwork = { true }
            )
            assertEquals("未缓存时下一次必须重新探测", expected, next)
            assertEquals(2, calls.get())
            assertEquals(expected, coordinator.freshCached("A", 45_000L, 1_000L))
        }
    }

    @Test
    fun leaderFailureCleansFlightAndWaitingFollowerRetries() = runBlocking {
        withTimeout(5_000L) {
            supervisorScope {
                val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
                val calls = AtomicInteger(0)
                val generations = CopyOnWriteArrayList<Long>()
                val started = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val retryResult = result(latencyMs = 420L)
                val leader = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached(
                        key = "A",
                        maxAgeMs = 45_000L,
                        forceRefresh = false,
                        probe = { generation ->
                            calls.incrementAndGet()
                            generations.add(generation)
                            started.complete(Unit)
                            release.await()
                            throw IllegalStateException("simulated probe failure")
                        },
                        stillOnSameNetwork = { true }
                    )
                }
                started.await()
                val follower = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached(
                        key = "A",
                        maxAgeMs = 45_000L,
                        forceRefresh = false,
                        probe = { generation ->
                            calls.incrementAndGet()
                            generations.add(generation)
                            retryResult
                        },
                        stillOnSameNetwork = { true }
                    )
                }
                try {
                    assertEquals("领导者在途时跟随者应共享等待", 1, calls.get())
                } finally {
                    release.complete(Unit)
                }
                val leaderOutcome = runCatching { leader.await() }
                assertTrue(leaderOutcome.isFailure)
                assertEquals("simulated probe failure", leaderOutcome.exceptionOrNull()?.message)
                assertEquals("共享探测失败后等待者应重新竞选并成功", retryResult, follower.await())
                assertEquals(2, calls.get())
                assertEquals(listOf(1L, 2L), generations)
                assertEquals(retryResult, coordinator.freshCached("A", 45_000L, 1_000L))
            }
        }
    }

    @Test
    fun runnerTimeoutCleansFlightAndNextCallRetries() = runBlocking {
        withTimeout(5_000L) {
            val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
            val failed = runCatching {
                coordinator.probeCached(
                    key = "A",
                    maxAgeMs = 45_000L,
                    forceRefresh = false,
                    probe = {
                        withTimeout(20L) { CompletableDeferred<NetworkProbeResult>().await() }
                    },
                    stillOnSameNetwork = { true }
                )
            }
            assertTrue("超时应使本次探测失败", failed.isFailure)
            assertTrue(failed.exceptionOrNull() is TimeoutCancellationException)
            assertNull("超时不得写入缓存", coordinator.freshCached("A", 45_000L, 1_000L))

            val retryCalls = AtomicInteger(0)
            val expected = result(latencyMs = 520L)
            val retried = coordinator.probeCached(
                key = "A",
                maxAgeMs = 45_000L,
                forceRefresh = false,
                probe = { retryCalls.incrementAndGet(); expected },
                stillOnSameNetwork = { true }
            )
            assertEquals("异常后 in-flight 已清理，下一次调用可重试", expected, retried)
            assertEquals(1, retryCalls.get())
            assertEquals(expected, coordinator.freshCached("A", 45_000L, 1_000L))
        }
    }

    @Test
    fun leaderCancellationLetsFollowerRetryWithoutHanging() = runBlocking {
        withTimeout(5_000L) {
            supervisorScope {
                val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
                val calls = AtomicInteger(0)
                val started = CompletableDeferred<Unit>()
                val neverReleased = CompletableDeferred<Unit>()
                val retryResult = result(latencyMs = 640L)
                val runner: suspend (Long) -> NetworkProbeResult = { _ ->
                    if (calls.incrementAndGet() == 1) {
                        started.complete(Unit)
                        neverReleased.await()
                        result(latencyMs = 6400L)
                    } else {
                        retryResult
                    }
                }
                val leader = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached("A", 45_000L, false, runner, { true })
                }
                started.await()
                val follower = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached("A", 45_000L, false, runner, { true })
                }
                try {
                    assertEquals(1, calls.get())
                    leader.cancelAndJoin()
                    assertEquals("leader 取消后 follower 应重新竞选成功", retryResult, follower.await())
                    assertEquals(2, calls.get())
                    assertEquals(retryResult, coordinator.freshCached("A", 45_000L, 1_000L))
                } finally {
                    neverReleased.complete(Unit)
                }
            }
        }
    }

    @Test
    fun waitingFollowerCancellationDoesNotCancelLeaderOrPeers() = runBlocking {
        withTimeout(5_000L) {
            supervisorScope {
                val coordinator = NetworkProbeCoordinator(clock = { 1_000L })
                val calls = AtomicInteger(0)
                val started = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val expected = result(latencyMs = 760L)
                val runner: suspend (Long) -> NetworkProbeResult = { _ ->
                    calls.incrementAndGet()
                    started.complete(Unit)
                    release.await()
                    expected
                }
                val leader = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached("A", 45_000L, false, runner, { true })
                }
                started.await()
                val cancelMe = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached("A", 45_000L, false, runner, { true })
                }
                val peer = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.probeCached("A", 45_000L, false, runner, { true })
                }
                assertEquals(1, calls.get())
                cancelMe.cancelAndJoin()
                assertTrue("取消等待者不得取消 leader", leader.isActive)
                assertTrue("其他等待者不得被连带取消", peer.isActive)
                try {
                    assertEquals(1, calls.get())
                } finally {
                    release.complete(Unit)
                }
                assertEquals(expected, leader.await())
                assertEquals(expected, peer.await())
                assertTrue(cancelMe.isCancelled)
                assertFalse(cancelMe.isActive)
                assertEquals(1, calls.get())
                assertEquals(expected, coordinator.freshCached("A", 45_000L, 1_000L))
            }
        }
    }
}
