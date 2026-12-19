package io.github.rex25415.haiyu.schedule.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v4.1 跨进程暖缓存编解码的独立 JVM 单测：覆盖版本号、损坏值、非法结构、fallback 拒绝与
 * “持久内容不包含 URL/查询串/Cookie/凭据”约束。
 */
class GdouSyncWarmCacheCodecTest {

    private fun optionsPayload(isFallback: Boolean = false) = TermOptionsPayload(
        yearOptions = listOf(TermOption("2025", "2025-2026"), TermOption("2026", "2026-2027")),
        semesterOptions = listOf(TermOption("3", "第一学期"), TermOption("12", "第二学期")),
        defaultYearIndex = 1,
        defaultSemesterIndex = 0,
        isFallback = isFallback
    )

    @Test
    fun termOptionsCodecRoundTripsAndRejectsFallbackCorruptionAndVersionMismatch() {
        val snapshot = PersistedTermOptions(1_700_000_000_000L, optionsPayload())
        val raw = SyncWarmCacheCodec.encodeTermOptions(snapshot)
        assertNotNull("valid non-fallback snapshot must encode", raw)
        assertEquals(snapshot, SyncWarmCacheCodec.decodeTermOptions(raw))
        assertTrue(SyncWarmCacheCodec.isValidTermOptions(snapshot))

        // fallback 启发式永不编码
        assertNull(
            "fallback payload must never be encoded",
            SyncWarmCacheCodec.encodeTermOptions(snapshot.copy(payload = optionsPayload(isFallback = true)))
        )
        // 空选项 / 越界默认下标 / 非法时间戳都不编码
        assertNull(SyncWarmCacheCodec.encodeTermOptions(snapshot.copy(savedAtMs = 0L)))
        assertNull(
            SyncWarmCacheCodec.encodeTermOptions(
                snapshot.copy(payload = optionsPayload().copy(yearOptions = emptyList(), defaultYearIndex = 0))
            )
        )
        assertNull(
            SyncWarmCacheCodec.encodeTermOptions(
                snapshot.copy(payload = optionsPayload().copy(defaultSemesterIndex = 99))
            )
        )

        // 损坏 JSON / 空串 / 版本不符 / 字段缺失 / 截断 / 类型不符 → 全部 null
        assertNull(SyncWarmCacheCodec.decodeTermOptions(null))
        assertNull(SyncWarmCacheCodec.decodeTermOptions(""))
        assertNull(SyncWarmCacheCodec.decodeTermOptions("not-json"))
        assertNull(SyncWarmCacheCodec.decodeTermOptions("{}"))
        assertNull(SyncWarmCacheCodec.decodeTermOptions(raw!!.replace("\"v\":1", "\"v\":2")))
        assertNull(SyncWarmCacheCodec.decodeTermOptions(raw.replace("\"savedAt\":1700000000000", "\"savedAt\":\"1700000000000\"")))
        assertNull(SyncWarmCacheCodec.decodeTermOptions(raw.replace("\"savedAt\":1700000000000", "\"savedAt\":0")))
        assertNull(SyncWarmCacheCodec.decodeTermOptions(raw.dropLast(5)))
        assertNull(SyncWarmCacheCodec.decodeTermOptions(raw.replaceFirst("\"dy\":1", "\"dy\":9")))
    }

    @Test
    fun semesterInfoCodecRoundTripsAndRejectsBadDatesCodesAndVersions() {
        val info = PersistedSemesterInfo(
            savedAtMs = 1_700_000_000_000L,
            xnm = "2026",
            xqm = "3",
            startDate = "2026-08-31",
            totalWeeks = 20
        )
        val raw = SyncWarmCacheCodec.encodeSemesterInfo(info)
        assertNotNull(raw)
        assertEquals(info, SyncWarmCacheCodec.decodeSemesterInfo(raw))

        val bad = listOf(
            info.copy(savedAtMs = 0L),
            info.copy(startDate = "2026-02-30"),
            info.copy(startDate = "2026/08/31"),
            info.copy(startDate = ""),
            info.copy(totalWeeks = 0),
            info.copy(totalWeeks = 61),
            info.copy(xnm = ""),
            info.copy(xqm = ""),
            info.copy(xnm = "2026/3"),
            info.copy(xnm = "a".repeat(17))
        )
        bad.forEach { invalid ->
            assertNull("invalid semester snapshot must not encode: $invalid", SyncWarmCacheCodec.encodeSemesterInfo(invalid))
        }
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo(null))
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo("garbage"))
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo("[]"))
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo(raw!!.replace("\"v\":1", "\"v\":9")))
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo(raw.replace("2026-08-31", "2026-13-01")))
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo(raw.replace("\"xnm\":\"2026\"", "\"xnm\":\"\"")))
        assertNull(SyncWarmCacheCodec.decodeSemesterInfo(raw.replace("\"totalWeeks\":20", "\"totalWeeks\":\"20\"")))

        assertTrue(SyncWarmCacheCodec.isSafeTermCode("2026"))
        assertTrue(SyncWarmCacheCodec.isSafeTermCode("3"))
        assertTrue(SyncWarmCacheCodec.isSafeTermCode("2026-2027"))
        assertFalse(SyncWarmCacheCodec.isSafeTermCode(""))
        assertFalse(SyncWarmCacheCodec.isSafeTermCode("2026 3"))
        assertFalse(SyncWarmCacheCodec.isSafeTermCode("2026/3"))
        assertFalse(SyncWarmCacheCodec.isSafeTermCode("第一学期"))
        assertFalse(SyncWarmCacheCodec.isSafeTermCode("a".repeat(17)))
    }

    @Test
    fun emptyRoomContextCodecRoundTripsAndRejectsInvalidShapesAndVersions() {
        val snapshot = PersistedEmptyRoomContext(
            savedAtMs = 1_700_000_000_000L,
            campusKeyword = "湖光",
            fallbackYear = "2026",
            fallbackSemester = "3",
            xnm = "2026",
            xqm = "3",
            xqhId = "1"
        )
        val raw = SyncWarmCacheCodec.encodeEmptyRoomContext(snapshot)
        assertNotNull(raw)
        assertEquals(snapshot, SyncWarmCacheCodec.decodeEmptyRoomContext(raw))

        val bad = listOf(
            snapshot.copy(savedAtMs = 0L),
            snapshot.copy(xnm = ""),
            snapshot.copy(xqm = " "),
            snapshot.copy(xnm = "x".repeat(81)),
            snapshot.copy(campusKeyword = "湖光\nX"),
            snapshot.copy(xqhId = "1\u0000")
        )
        bad.forEach { invalid ->
            assertNull("invalid empty-room context must not encode: $invalid", SyncWarmCacheCodec.encodeEmptyRoomContext(invalid))
        }
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext(null))
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext(""))
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext("garbage"))
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext("{}"))
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext(raw!!.replace("\"v\":1", "\"v\":3")))
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext(raw.replace("\"xnm\":\"2026\"", "\"xnm\":\"\"")))
        assertNull(SyncWarmCacheCodec.decodeEmptyRoomContext(raw.replace("\"savedAt\":1700000000000", "\"savedAt\":\"1700000000000\"")))
    }

    @Test
    fun encodedSnapshotsContainNoUrlQueryCookieOrCredentialLikeFields() {
        val rawOptions = SyncWarmCacheCodec.encodeTermOptions(
            PersistedTermOptions(1_700_000_000_000L, optionsPayload())
        )!!
        val rawSemester = SyncWarmCacheCodec.encodeSemesterInfo(
            PersistedSemesterInfo(1_700_000_000_000L, "2026", "3", "2026-08-31", 20)
        )!!
        val rawContext = SyncWarmCacheCodec.encodeEmptyRoomContext(
            PersistedEmptyRoomContext(1_700_000_000_000L, "湖光", "2026", "3", "2026", "3", "1")
        )!!
        for (raw in listOf(rawOptions, rawSemester, rawContext)) {
            assertFalse("persisted JSON must not contain URLs: $raw", raw.contains("http", ignoreCase = true))
            assertFalse(raw.contains("cookie", ignoreCase = true))
            assertFalse(raw.contains("JSESSIONID", ignoreCase = true))
            assertFalse(raw.contains("CASTGC", ignoreCase = true))
            assertFalse(raw.contains("ticket=", ignoreCase = true))
            assertFalse(raw.contains("gnmkdm", ignoreCase = true))
            assertFalse(raw.contains("xskbcx", ignoreCase = true))
            assertFalse(raw.contains("cdjy", ignoreCase = true))
            assertFalse(raw.contains("?"))
        }

        // 未知/多余字段不会被保留：即使持久值被塞入 URL 字段，重新编码也只输出白名单字段
        val tampered = rawOptions.dropLast(1) + ",\"endpoint\":\"https://evil.example/cjcx?gnmkdm=1&cookie=1\"}"
        val decoded = SyncWarmCacheCodec.decodeTermOptions(tampered)
        assertNotNull("valid snapshot with unknown extra keys should still decode", decoded)
        val reencoded = SyncWarmCacheCodec.encodeTermOptions(decoded!!)!!
        assertFalse("re-encoding must drop URL/unknown fields", reencoded.contains("evil.example", ignoreCase = true))
        assertFalse(reencoded.contains("endpoint", ignoreCase = true))
        assertFalse(reencoded.contains("gnmkdm", ignoreCase = true))
    }
}
