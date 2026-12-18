package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialFeed
import io.github.rex25415.haiyu.schedule.data.NoticeSeen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeSeenTest {

    private fun notice(url: String, title: String = "教务公告"): CampusNoticeItem =
        CampusNoticeItem(title = title, date = "2026-12-18", url = url)

    @Test
    fun firstFeedWithoutHistoryIsBaselineInsteadOfAllNew() {
        val notices = (1..24).map { notice("https://jwc.gdou.edu.cn/info/1166/$it.htm") }
        val feed = CampusOfficialFeed(notices = notices)

        assertFalse(NoticeSeen.hasSeenHistory(emptyList()))
        assertFalse(NoticeSeen.hasSeenHistory(listOf("", "  ")))
        assertTrue(NoticeSeen.newNoticeKeys(notices, emptyList()).isEmpty())
        assertEquals(0, NoticeSeen.newNoticeCount(feed, emptyList()))
        assertEquals(0, NoticeSeen.newNoticeCount(feed, listOf("", "  ")))
    }

    @Test
    fun newCountReportsOnlyUnseenDistinctNonBlankUrlsAfterBaseline() {
        val notices = listOf(
            notice(" https://jwc.gdou.edu.cn/info/1166/1.htm "),
            notice("https://jwc.gdou.edu.cn/info/1166/2.htm"),
            notice("https://jwc.gdou.edu.cn/info/1166/2.htm", title = "重复 URL"),
            notice("https://jwc.gdou.edu.cn/info/1166/3.htm"),
            notice("   ")
        )
        val feed = CampusOfficialFeed(notices = notices)
        val seen = listOf("https://jwc.gdou.edu.cn/info/1166/1.htm", " https://jwc.gdou.edu.cn/info/1166/2.htm ")

        assertEquals(1, NoticeSeen.newNoticeCount(feed, seen))
        assertEquals(
            listOf("https://jwc.gdou.edu.cn/info/1166/3.htm"),
            NoticeSeen.newNoticeKeys(notices, seen)
        )
        assertEquals(0, NoticeSeen.newNoticeCount(null, seen))
        assertEquals(0, NoticeSeen.newNoticeCount(CampusOfficialFeed(), seen))
    }

    @Test
    fun mergeSeenKeysDeduplicatesTrimsMovesCurrentToFrontAndCapsAt200() {
        val existing = (1..205).map { "old-$it" } + listOf(" current-2 ", "", "current-1")
        val current = listOf("current-3", "current-2", " current-1 ", "current-2", "   ")

        val merged = NoticeSeen.mergeSeenKeys(existing, current)

        assertEquals(NoticeSeen.MAX_SEEN_KEYS, 200)
        assertEquals(200, merged.size)
        assertEquals(listOf("current-3", "current-2", "current-1"), merged.take(3))
        assertEquals("old-197", merged.last())
        assertEquals(merged.size, merged.distinct().size)
        assertTrue(merged.none { it.isBlank() })
    }

    @Test
    fun mergeSeenKeysHonorsCustomLimitAndRejectsNonPositiveLimitSafely() {
        assertEquals(
            listOf("new-1", "new-2"),
            NoticeSeen.mergeSeenKeys(listOf("old-1", "old-2"), listOf("new-1", "new-2"), maxKeys = 2)
        )
        assertEquals(
            listOf("new-1"),
            NoticeSeen.mergeSeenKeys(listOf("old-1"), listOf("new-1"), maxKeys = 0)
        )
    }
}
