package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.SyncPerfProfile
import io.github.rex25415.haiyu.schedule.sync.formatSyncPerfProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncPerfProfileTest {

    @Test
    fun formatsTotalRequestCountAndPhases() {
        val profile = SyncPerfProfile(
            action = "一键刷新",
            channelLabel = "校外 WebVPN",
            totalMs = 820L,
            phasesMs = linkedMapOf("verify" to 120L, "options" to 200L, "courses" to 420L),
            requestCount = 6,
            recordedAtMs = 1L
        )
        assertEquals(
            "一键刷新（校外 WebVPN · 总计 820ms · 请求 6 次）：verify 120ms · options 200ms · courses 420ms",
            formatSyncPerfProfile(profile)
        )
    }

    @Test
    fun emptyOrBlankProfileReturnsNull() {
        assertNull(formatSyncPerfProfile(null))
        assertNull(formatSyncPerfProfile(SyncPerfProfile()))
        assertNull(formatSyncPerfProfile(SyncPerfProfile(action = "   ", channelLabel = "x", totalMs = 1L)))
    }

    @Test
    fun profileWithoutPhasesHasNoSuffix() {
        val profile = SyncPerfProfile(
            action = "单模块同步(grades)",
            channelLabel = "校园网直连",
            totalMs = 5L,
            phasesMs = emptyMap(),
            requestCount = 0
        )
        assertEquals(
            "单模块同步(grades)（校园网直连 · 总计 5ms · 请求 0 次）",
            formatSyncPerfProfile(profile)
        )
    }
}
