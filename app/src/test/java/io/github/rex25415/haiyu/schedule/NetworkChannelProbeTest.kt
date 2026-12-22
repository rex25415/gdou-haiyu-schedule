package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Q2：网络探针缓存 TTL 纯函数回归（时钟回拨 / 边界）。
 */
class NetworkChannelProbeTest {

    private val campusSignature = NetworkChannelProbe.formatNetworkSignature(
        networkHandle = "101",
        hasWifiOrEthernet = true,
        hasCellular = false,
        hasVpn = false
    )

    private val campusResult = NetworkProbeResult(
        state = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
        isOnWifi = true,
        jwLatencyMs = 45L
    )

    private fun isValid(
        cachedResult: NetworkProbeResult? = campusResult,
        cachedAtMs: Long,
        nowMs: Long,
        maxAgeMs: Long = 45_000L,
        cachedSignature: String? = campusSignature,
        currentSignature: String = campusSignature,
        ignoreBlocked: Boolean = true
    ): Boolean = NetworkChannelProbe.isCacheValidForNetwork(
        cachedResult = cachedResult,
        cachedAtMs = cachedAtMs,
        cachedSignature = cachedSignature,
        currentSignature = currentSignature,
        nowMs = nowMs,
        maxAgeMs = maxAgeMs,
        ignoreBlocked = ignoreBlocked
    )

    @Test
    fun futureCachedAtFromClockRollbackIsNeverFresh() {
        val cachedAt = 1_700_000_100_000L
        assertFalse("时钟回拨 1 分钟后必须视为过期", isValid(cachedAtMs = cachedAt, nowMs = cachedAt - 60_000L))
        assertFalse("未来 1ms 也不得命中缓存", isValid(cachedAtMs = cachedAt, nowMs = cachedAt - 1L))
        assertFalse("远小于 cachedAt 的 now 也不得命中", isValid(cachedAtMs = cachedAt, nowMs = 0L))
    }

    @Test
    fun ttlBoundariesRequireNonNegativeAgeAndStrictlyLessThanMaxAge() {
        val cachedAt = 1_700_000_000_000L
        assertTrue("now == cachedAt（age=0）必须新鲜", isValid(cachedAtMs = cachedAt, nowMs = cachedAt))
        assertTrue("age=1ms 必须新鲜", isValid(cachedAtMs = cachedAt, nowMs = cachedAt + 1L))
        assertTrue(
            "age=maxAge-1 必须新鲜",
            isValid(cachedAtMs = cachedAt, nowMs = cachedAt + 45_000L - 1L)
        )
        assertFalse(
            "age==maxAge 必须过期",
            isValid(cachedAtMs = cachedAt, nowMs = cachedAt + 45_000L)
        )
        assertFalse(
            "age>maxAge 必须过期",
            isValid(cachedAtMs = cachedAt, nowMs = cachedAt + 45_000L + 1L)
        )
    }

    @Test
    fun customTtlAlsoRejectsFutureTimestamps() {
        val cachedAt = 5_000L
        assertTrue(isValid(cachedAtMs = cachedAt, nowMs = cachedAt + 999L, maxAgeMs = 1_000L))
        assertFalse(isValid(cachedAtMs = cachedAt, nowMs = cachedAt + 1_000L, maxAgeMs = 1_000L))
        assertFalse(isValid(cachedAtMs = cachedAt, nowMs = cachedAt - 1L, maxAgeMs = 1_000L))
    }

    @Test
    fun signatureAndBlockedStateStillGateCacheHit() {
        val cellularSignature = NetworkChannelProbe.formatNetworkSignature(
            networkHandle = "102",
            hasWifiOrEthernet = false,
            hasCellular = true,
            hasVpn = false
        )
        assertFalse(
            "网络指纹变化必须立即失效",
            isValid(cachedAtMs = 1_000L, nowMs = 10_000L, currentSignature = cellularSignature)
        )
        assertFalse("无缓存结果不得命中", isValid(cachedResult = null, cachedAtMs = 1_000L, nowMs = 10_000L))
        val blocked = campusResult.copy(state = CampusNetworkState.OFFLINE_OR_BLOCKED)
        assertFalse(
            "默认忽略离线/被劫持缓存",
            isValid(cachedResult = blocked, cachedAtMs = 1_000L, nowMs = 10_000L)
        )
        assertTrue(
            "ignoreBlocked=false 时允许读取离线缓存",
            isValid(cachedResult = blocked, cachedAtMs = 1_000L, nowMs = 10_000L, ignoreBlocked = false)
        )
    }
}
