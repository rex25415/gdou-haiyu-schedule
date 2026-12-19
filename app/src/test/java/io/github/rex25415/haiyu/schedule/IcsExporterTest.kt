package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.foldIcsLine
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class IcsExporterTest {

    @Test
    fun buildIcsCalendarReturnsEmptyWhenNoCoursesPresent() {
        val emptySnapshot = AppDataSnapshot(courses = emptyList())
        assertEquals("", IcsExporter.buildIcsCalendarContent(emptySnapshot, now = Instant.EPOCH))
    }

    @Test
    fun buildIcsCalendarUsesRfc5545EscapingStaggeredTimesAndClampedAlarm() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1",
                    name = "电路原理, 第1讲;重点",
                    location = "实验楼401",
                    teacher = "王老师",
                    dayOfWeek = 1,
                    startSection = 3,
                    endSection = 4,
                    weeks = listOf(1, 3, 1),
                    note = "带万用表\\实验册\n注意安全"
                )
            ),
            settings = AppSettings(
                campus = GdouCampus.HAIBIN,
                semesterStartDate = "2026-08-31",
                academicYearLabel = "2026-2027 第一学期",
                reminderMinutesBefore = 2 // clamped cleanly to >= 5
            )
        )

        val ics = IcsExporter.buildIcsCalendarContent(snapshot, now = Instant.parse("2026-11-24T12:00:00Z"))
        val unfolded = ics.replace("\r\n ", "")
        assertTrue(ics.contains("\r\n"))
        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertTrue(unfolded.contains("X-WR-CALNAME:海屿空间-2026-2027 第一学期\r\n"))
        assertTrue(unfolded.contains("DTSTAMP:20261124T120000Z\r\n"))
        // Haibin 实验楼 3-4 section is staggered 10:05-11:35 China time = 02:05-03:35 UTC.
        assertTrue(unfolded.contains("DTSTART:20260831T020500Z\r\n"))
        assertTrue(unfolded.contains("DTEND:20260831T033500Z\r\n"))
        assertFalse(unfolded.contains("DTSTART;TZID="))
        // Week 3 (2026-08-31 + 14 days = 2026-09-14) appears, duplicate week 1 deduplicated
        assertTrue(unfolded.contains("UID:c1-w1@haiyu-schedule.local\r\n"))
        assertTrue(unfolded.contains("UID:c1-w3@haiyu-schedule.local\r\n"))
        assertTrue(unfolded.contains("DTSTART:20260914T020500Z\r\n"))
        assertEquals(2, ics.split("BEGIN:VEVENT").size - 1)
        // Escaped special RFC 5545 characters survive folding/unfolding.
        assertTrue(unfolded.contains("SUMMARY:电路原理\\, 第1讲\\;重点\r\n"))
        assertTrue(unfolded.contains("带万用表\\\\实验册\\n注意安全"))
        assertFalse(unfolded.contains("TZID=Asia/Shanghai:"))
        // Clamped VALARM trigger
        assertTrue(unfolded.contains("TRIGGER:-PT5M\r\n"))
        assertFalse(unfolded.contains("TRIGGER:-PT2M"))
        assertPhysicalLinesAreFolded(ics)
    }

    @Test
    fun longChineseDescriptionFoldsByUtf8OctetsWithoutSplittingCodePoints() {
        val longNote = "备注" + "汉".repeat(70) + "😀".repeat(8)
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "fold-1",
                    name = "中文长课程名称，用于验证折行",
                    location = "实验楼401",
                    teacher = "王老师",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1),
                    note = longNote
                )
            ),
            settings = AppSettings(semesterStartDate = "2026-08-31")
        )

        val ics = IcsExporter.buildIcsCalendarContent(snapshot, now = Instant.parse("2026-11-24T12:00:00Z"))
        assertPhysicalLinesAreFolded(ics)
        assertTrue(ics.split("\r\n").any { it.startsWith(" ") })

        val unfolded = ics.replace("\r\n ", "")
        assertTrue(unfolded.contains("备注：$longNote"))
        assertTrue(unfolded.contains("SUMMARY:中文长课程名称，用于验证折行"))
    }

    @Test
    fun foldIcsLineRespectsOctetLimitAndUnfoldsToOriginalText() {
        val original = "DESCRIPTION:" + "课".repeat(40) + "😀".repeat(8) + "-END"
        val folded = foldIcsLine(original)
        val physicalLines = folded.split("\r\n")

        assertTrue(physicalLines.all { it.toByteArray(Charsets.UTF_8).size <= 75 })
        assertTrue(physicalLines.drop(1).all { it.startsWith(" ") })
        val unfolded = physicalLines.first() + physicalLines.drop(1).joinToString("") { it.removePrefix(" ") }
        assertEquals(original, unfolded)
    }

    @Test
    fun escapeIcsNormalizesAllCarriageReturnVariants() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "cr-1",
                    name = "换行测试",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1),
                    note = "第一行\r\n第二行\r第三行\n第四行"
                )
            ),
            settings = AppSettings(semesterStartDate = "2026-08-31")
        )

        val ics = IcsExporter.buildIcsCalendarContent(snapshot, now = Instant.parse("2026-11-24T12:00:00Z"))
        val logicalLines = ics.split("\r\n")
        assertTrue(logicalLines.none { it.contains('\r') || it.contains('\n') })
        val unfolded = ics.replace("\r\n ", "")
        assertTrue(unfolded.contains("备注：第一行\\n第二行\\n第三行\\n第四行"))
    }

    @Test
    fun buildIcsCalendarSkipsOutOfRangeWeeksAndInvalidDaysWithoutCrashing() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "dirty",
                    name = "越界周次",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(0, -3, 1, 20, 21, 99, Int.MAX_VALUE, Int.MIN_VALUE)
                ),
                CourseItem(
                    id = "bad-day",
                    name = "非法星期",
                    dayOfWeek = 8,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2)
                )
            ),
            settings = AppSettings(semesterStartDate = "2026-08-31", totalWeeks = 20)
        )
        val ics = IcsExporter.buildIcsCalendarContent(snapshot, now = Instant.parse("2026-11-24T12:00:00Z"))
        val unfolded = ics.replace("\r\n ", "")
        assertEquals(2, ics.split("BEGIN:VEVENT").size - 1)
        assertTrue(unfolded.contains("UID:dirty-w1@haiyu-schedule.local\r\n"))
        assertTrue(unfolded.contains("UID:dirty-w20@haiyu-schedule.local\r\n"))
        assertFalse(unfolded.contains("bad-day"))
        assertFalse(unfolded.contains("UID:dirty-w21@"))
        assertFalse(unfolded.contains("UID:dirty-w99@"))
        assertFalse(unfolded.contains("UID:dirty-w0@"))
        assertFalse(unfolded.contains("UID:dirty-w-3@"))
        assertFalse(unfolded.contains("UID:dirty-w2147483647@"))
        assertPhysicalLinesAreFolded(ics)

        // totalWeeks 本身越界（Int.MAX_VALUE）时导出层按 30 周兜底，不触发 plusWeeks 溢出
        val hugeTotal = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "huge",
                    name = "总周数越界",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 30, 31, 100, Int.MAX_VALUE)
                )
            ),
            settings = AppSettings(semesterStartDate = "2026-08-31", totalWeeks = Int.MAX_VALUE)
        )
        val hugeIcs = IcsExporter.buildIcsCalendarContent(hugeTotal, now = Instant.parse("2026-11-24T12:00:00Z"))
        val hugeUnfolded = hugeIcs.replace("\r\n ", "")
        assertEquals(2, hugeIcs.split("BEGIN:VEVENT").size - 1)
        assertTrue(hugeUnfolded.contains("UID:huge-w1@haiyu-schedule.local\r\n"))
        assertTrue(hugeUnfolded.contains("UID:huge-w30@haiyu-schedule.local\r\n"))
        assertFalse(hugeUnfolded.contains("UID:huge-w31@"))
        assertFalse(hugeUnfolded.contains("UID:huge-w100@"))
        assertPhysicalLinesAreFolded(hugeIcs)
    }

    private fun assertPhysicalLinesAreFolded(ics: String) {
        ics.split("\r\n").forEach { line ->
            assertTrue(
                "ICS 物理行超过 75 UTF-8 octets: ${line.take(20)}…",
                line.toByteArray(Charsets.UTF_8).size <= 75
            )
        }
        // 不能留下裸 CR/LF；折行与记录分隔都必须是 CRLF。
        assertFalse(ics.replace("\r\n", "").contains('\r'))
        assertFalse(ics.replace("\r\n", "").contains('\n'))
    }
}
