package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.UNKNOWN_SYNC_FRESHNESS
import io.github.rex25415.haiyu.schedule.sync.formatSyncFreshness
import io.github.rex25415.haiyu.schedule.sync.hasSyncFreshnessRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncFreshnessTest {

    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    @Test
    fun epochBasedFreshnessCoversJustNowMinutesHoursAndDays() {
        assertEquals("刚刚", formatSyncFreshness(now, "", now))
        assertEquals("刚刚", formatSyncFreshness(now - 59_000L, "", now))
        assertEquals("1 分钟前", formatSyncFreshness(now - minute, "", now))
        assertEquals("59 分钟前", formatSyncFreshness(now - 59 * minute, "", now))
        assertEquals("1 小时前", formatSyncFreshness(now - 60 * minute, "", now))
        assertEquals("23 小时前", formatSyncFreshness(now - 23 * 60 * minute, "", now))
        assertEquals("1 天前", formatSyncFreshness(now - 24 * 60 * minute, "", now))
        assertEquals("3 天前", formatSyncFreshness(now - 3 * 24 * 60 * minute, "", now))
    }

    @Test
    fun futureEpochIsClampedToJustNowInsteadOfNegativeText() {
        assertEquals("刚刚", formatSyncFreshness(now + 5 * minute, "", now))
        assertEquals("刚刚", formatSyncFreshness(now + 24 * 60 * minute, "", now))
    }

    @Test
    fun zeroOrMissingEpochFallsBackToLegacyTextAndNeverShows1970() {
        assertEquals("12-18 16:30", formatSyncFreshness(0L, " 12-18 16:30 ", now))
        assertFalse(formatSyncFreshness(0L, "12-18 16:30", now).contains("1970"))
        assertEquals(UNKNOWN_SYNC_FRESHNESS, formatSyncFreshness(0L, "", now))
        assertEquals(UNKNOWN_SYNC_FRESHNESS, formatSyncFreshness(0L, "   ", now))
        assertEquals("未知", formatSyncFreshness(-1L, "", now))
        assertEquals("旧文本", formatSyncFreshness(-1L, "旧文本", now))
    }

    @Test
    fun legacyTextFallbackStillWorksWhenEpochIsEpochZero() {
        val text = formatSyncFreshness(0L, "2026-12-18 16:30", now)
        assertTrue(text.contains("2026-12-18"))
        assertFalse(text.contains("分钟前"))
    }

    @Test
    fun hasSyncFreshnessRecordChecksEpochOrLegacyText() {
        assertFalse(hasSyncFreshnessRecord(0L, ""))
        assertFalse(hasSyncFreshnessRecord(0L, "  "))
        assertTrue(hasSyncFreshnessRecord(0L, "12-18 16:30"))
        assertTrue(hasSyncFreshnessRecord(now, ""))
    }
}
