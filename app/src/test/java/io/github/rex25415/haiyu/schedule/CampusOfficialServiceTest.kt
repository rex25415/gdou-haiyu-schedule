package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CampusCalendarEntry
import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialFeed
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.mergeOfficialFeed
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusOfficialServiceTest {

    @Test
    fun parseJwcNoticeList_extractsAndClassifiesOfficialItemsSafely() {
        val sampleHtml = """
            <ul>
              <li class="mainmenu"><a href="../jshj.htm">教师获奖</a><dl><dd><a href="../jshj/jxms.htm">教学名师</a></dd></dl>
            </ul>
            <div class="main_conRCb">
              <ul>
                <li id="line_u8_0"><a href="../info/1166/13334.htm"><span>2026-11-20</span><em>关于公布2026-2027学年第一学期第13周课程考核和巡查安排的通知</em></a></li>
                <li id="line_u8_0b"><a href="../info/1166/13304.htm"><span>2026-11-20</span><em>关于做好广东海洋大学2026年教师授课观摩竞赛决赛工作的通知</em></a></li>
                <li id="line_u8_1"><a href="../info/1166/13274.htm"><span>2026-11-12</span><em>关于2026-2027-1学期课程成绩录入的通知</em></a></li>
                <li id="line_u8_2"><span>2026-11-05</span><a href="../info/1166/13254.htm">关于2026-2027学年第二学期专业任选课的预选通知</a></li>
                <li id="line_u8_bad1"><a href="javascript:void(0)"><span>2026-11-01</span><em>无效脚本链接</em></a></li>
                <li id="line_u8_bad2"><a href="https://evil.gdou.edu.cn.attacker.com/info/1/2.htm"><span>2026-11-01</span><em>伪造子域名</em></a></li>
              </ul>
            </div>
        """.trimIndent()

        val parsed = CampusOfficialService.parseJwcNoticeList(sampleHtml)
        assertEquals(4, parsed.size)

        // Same-date notices keep official JWC page order rather than alphabetical shuffle
        assertEquals("2026-11-20", parsed[0].date)
        assertEquals("https://jwc.gdou.edu.cn/info/1166/13334.htm", parsed[0].url)
        assertEquals("考试/考核", parsed[0].categoryLabel)
        assertEquals("https://jwc.gdou.edu.cn/info/1166/13304.htm", parsed[1].url)

        assertEquals("成绩/学籍", parsed[2].categoryLabel)
        assertEquals("选课/重修", parsed[3].categoryLabel)
    }

    @Test
    fun parseJwcCalendarEntriesAndSheetImage_extractsOfficialCalendarAndAttachment() {
        val calendarListHtml = """
            <ul>
              <li><a href="../info/1167/11883.htm"><span>2026-07-13</span><em>2026-2027学年第一学期第一轮选课名单公布</em></a></li>
              <li><a href="../info/1167/11863.htm"><span>2026-07-09</span><em>广东海洋大学2026-2027学年校历表</em></a></li>
              <li><a href="../info/1167/10533.htm"><span>2025-04-23</span><em>广东海洋大学2025-2026学年校历表</em></a></li>
            </ul>
        """.trimIndent()

        val entries = CampusOfficialService.parseJwcCalendarEntries(calendarListHtml)
        assertEquals(2, entries.size)
        assertEquals("广东海洋大学2026-2027学年校历表", entries[0].title)
        assertEquals("https://jwc.gdou.edu.cn/info/1167/11863.htm", entries[0].articleUrl)

        val articleHtml = """
            <img src="../../images/jwc.png" />
            <div class="v_news_content">
              <img src="/virtual_attach_file.vsb?afc=test123&oid=1624059868&e=.png" />
            </div>
        """.trimIndent()

        val imgUrl = CampusOfficialService.parseCalendarSheetImageUrl(articleHtml, entries[0].articleUrl)
        assertNotNull(imgUrl)
        assertEquals(
            "https://jwc.gdou.edu.cn/virtual_attach_file.vsb?afc=test123&oid=1624059868&e=.png",
            imgUrl
        )

        assertNull(CampusOfficialService.parseCalendarSheetImageUrl("<img src='../../images/jwc.png'/>", entries[0].articleUrl))
    }

    @Test
    fun externalPortalAllowlist_rejectsUntrustedOrCleartextUrls() {
        assertTrue(CampusOfficialService.isAllowedExternalPortalUrl("https://jwc.gdou.edu.cn/jwdt/jwtz.htm"))
        assertTrue(CampusOfficialService.isAllowedExternalPortalUrl("https://i.gdou.edu.cn/"))
        assertTrue(CampusOfficialService.isAllowedExternalPortalUrl("https://zhhq.gdou.edu.cn/"))
        assertTrue(CampusOfficialService.isAllowedExternalPortalUrl("https://lib.gdou.edu.cn/"))
        assertTrue(CampusOfficialService.isAllowedExternalPortalUrl("https://webvpn.gdou.edu.cn/"))
        assertTrue(CampusOfficialService.isAllowedExternalPortalUrl("https://gdhydx.fanya.chaoxing.com/portal"))

        assertFalse(CampusOfficialService.isAllowedExternalPortalUrl("http://jwc.gdou.edu.cn/"))
        assertFalse(CampusOfficialService.isAllowedExternalPortalUrl("https://gdou.edu.cn.phish.com/"))
        assertFalse(CampusOfficialService.isAllowedExternalPortalUrl("javascript:alert(1)"))
        assertFalse(CampusOfficialService.isAllowedExternalPortalUrl(""))
    }

    // ---------------- Q3：公告回退不能冒充新鲜 ----------------

    private val oldNotice = CampusNoticeItem(
        title = "往期公告",
        date = "2026-11-01",
        url = "https://jwc.gdou.edu.cn/info/1166/13000.htm"
    )
    private val oldCalendar = CampusCalendarEntry(
        title = "广东海洋大学2025-2026学年校历表",
        publishDate = "2025-04-23",
        articleUrl = "https://jwc.gdou.edu.cn/info/1167/10533.htm"
    )

    @Test
    fun mergeOfficialFeed_noticeFallbackKeepsOldTimestampWhileCalendarRefreshes() {
        val oldFetchedAt = 1_700_000_000_000L
        val nowMs = oldFetchedAt + 60 * 60 * 1000L
        val existing = CampusOfficialFeed(
            notices = listOf(oldNotice),
            latestCalendar = oldCalendar,
            fetchedAtMillis = oldFetchedAt,
            fromCache = true
        )
        val refreshedCalendar = CampusCalendarEntry(
            title = "广东海洋大学2026-2027学年校历表",
            publishDate = "2026-07-09",
            articleUrl = "https://jwc.gdou.edu.cn/info/1167/11863.htm"
        )

        val merged = mergeOfficialFeed(
            existing = existing,
            notices = emptyList(),
            latestCalendar = refreshedCalendar,
            nowMs = nowMs
        )

        assertEquals("公告抓取为空时必须回退旧公告", listOf(oldNotice), merged.notices)
        assertEquals("校历确实刷新成功，应保留新校历", refreshedCalendar, merged.latestCalendar)
        assertEquals("旧公告不得盖上 now 时间戳冒充新鲜", oldFetchedAt, merged.fetchedAtMillis)
        assertTrue("公告来自旧缓存应标记 fromCache", merged.fromCache)
        assertTrue(
            "保留旧时间后年龄仍超 15 分钟 TTL，loader 不会跳过重抓",
            nowMs - merged.fetchedAtMillis >= CampusOfficialService.CACHE_TTL_MS
        )
    }

    @Test
    fun mergeOfficialFeed_freshNoticesRefreshTimestampAndKeepOriginalFreshness() {
        val oldFetchedAt = 1_700_000_000_000L
        val nowMs = oldFetchedAt + 60 * 60 * 1000L
        val existing = CampusOfficialFeed(
            notices = listOf(oldNotice),
            latestCalendar = oldCalendar,
            fetchedAtMillis = oldFetchedAt,
            fromCache = true
        )
        val freshNotice = CampusNoticeItem(
            title = "关于期末考试安排的通知",
            date = "2026-12-20",
            url = "https://jwc.gdou.edu.cn/info/1001/1234.htm",
            categoryLabel = "考试/考核"
        )
        val refreshedCalendar = oldCalendar.copy(title = "广东海洋大学2026-2027学年校历表")

        val merged = mergeOfficialFeed(
            existing = existing,
            notices = listOf(freshNotice),
            latestCalendar = refreshedCalendar,
            nowMs = nowMs
        )

        assertEquals(listOf(freshNotice), merged.notices)
        assertEquals(refreshedCalendar, merged.latestCalendar)
        assertEquals("确实抓到新公告时保持原有的新鲜时间语义", nowMs, merged.fetchedAtMillis)
        assertFalse("新抓到的公告不属于缓存回退", merged.fromCache)
        assertTrue(nowMs - merged.fetchedAtMillis < CampusOfficialService.CACHE_TTL_MS)
    }

    @Test
    fun mergeOfficialFeed_emptyNoticesWithoutExistingNeverPretendsFresh() {
        val nowMs = 1_700_000_060_000L
        val calendar = oldCalendar.copy(title = "仅校历成功")

        val merged = mergeOfficialFeed(
            existing = null,
            notices = emptyList(),
            latestCalendar = calendar,
            nowMs = nowMs
        )

        assertTrue(merged.notices.isEmpty())
        assertEquals(calendar, merged.latestCalendar)
        assertEquals("无旧公告可回退时不得写入 now 时间戳", 0L, merged.fetchedAtMillis)
        assertFalse(merged.fromCache)
    }

    @Test
    fun legacyCachedFeedJsonWithoutNewerFieldsDecodesAndFallbackPreservesOldTimestamp() {
        // 旧版本落盘的缓存 JSON 没有后来新增的可选字段；解码必须成功，且回退时仍保留旧公告时间。
        val legacyJson = """
            {
              "notices": [
                {"title":"往期公告","date":"2026-11-01","url":"https://jwc.gdou.edu.cn/info/1166/13000.htm"}
              ],
              "latestCalendar": {
                "title":"广东海洋大学2025-2026学年校历表",
                "publishDate":"2025-04-23",
                "articleUrl":"https://jwc.gdou.edu.cn/info/1167/10533.htm"
              },
              "fetchedAtMillis": 1700000000000
            }
        """.trimIndent()
        val codec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val legacy = codec.decodeFromString(CampusOfficialFeed.serializer(), legacyJson)
        assertFalse("旧缓存缺少 fromCache 时使用默认值 false", legacy.fromCache)
        assertEquals(1_700_000_000_000L, legacy.fetchedAtMillis)
        assertEquals("往期公告", legacy.notices.single().title)
        assertEquals("教务通知", legacy.notices.single().categoryLabel)

        val merged = mergeOfficialFeed(
            existing = legacy,
            notices = emptyList(),
            latestCalendar = legacy.latestCalendar?.copy(title = "校历刷新成功"),
            nowMs = 1_700_003_600_000L
        )
        assertEquals("旧缓存回退后仍保留原 fetchedAtMillis", 1_700_000_000_000L, merged.fetchedAtMillis)
        assertTrue(merged.fromCache)
        val roundTrip = codec.decodeFromString(
            CampusOfficialFeed.serializer(),
            codec.encodeToString(CampusOfficialFeed.serializer(), merged)
        )
        assertEquals("带默认值的模型可无损序列化/反序列化", merged, roundTrip)
    }

}
