package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.buildStableIcsCourseUidBases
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
import java.time.LocalDate
import java.util.UUID

class IcsExporterTest {

    @Test
    fun buildIcsCalendarReturnsEmptyWhenNoCoursesPresent() {
        val emptySnapshot = AppDataSnapshot(courses = emptyList())
        assertEquals("", IcsExporter.buildIcsCalendarContent(emptySnapshot, now = Instant.EPOCH))
    }

    @Test
    fun courseOnlyOutputRemainsByteForByteStableForFixedNow() {
        // Round 12 导出 2.0 的旧行为护栏：这门课在固定 now 下的完整 .ics 文本（含稳定 UID、
        // 换行、转义、VALARM 与事件顺序）是新增考试/DDL 前必须原样保持的黄金输出。
        // UID 语义键：v1 / 2026-08-31 / 金课A / 李老师 / 1 / 1 / 2 / 1,2 / 空 moveId / #1。
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "golden-random-id",
                    name = "金课A",
                    teacher = "李老师",
                    location = "教学楼101",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2),
                    note = "带教材"
                )
            ),
            settings = AppSettings(
                campus = GdouCampus.HUGUANG,
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                academicYearLabel = "2026-2027 第一学期",
                reminderMinutesBefore = 15
            )
        )
        val expected = """
BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//HaiyuSchedule//OpenSource//CN
CALSCALE:GREGORIAN
X-WR-CALNAME:海屿空间-2026-2027 第一学期
X-WR-TIMEZONE:Asia/Shanghai
BEGIN:VEVENT
UID:a7dd5cc8cde02856f8cfb509-w1@haiyu-schedule.local
DTSTAMP:20261124T120000Z
DTSTART:20260831T001000Z
DTEND:20260831T014500Z
SUMMARY:金课A
LOCATION:教学楼101
DESCRIPTION:教师：李老师\n节次：第1-2节\n备注：带教材
BEGIN:VALARM
TRIGGER:-PT15M
ACTION:DISPLAY
DESCRIPTION:即将上课：金课A @教学楼101
END:VALARM
END:VEVENT
BEGIN:VEVENT
UID:a7dd5cc8cde02856f8cfb509-w2@haiyu-schedule.local
DTSTAMP:20261124T120000Z
DTSTART:20260907T001000Z
DTEND:20260907T014500Z
SUMMARY:金课A
LOCATION:教学楼101
DESCRIPTION:教师：李老师\n节次：第1-2节\n备注：带教材
BEGIN:VALARM
TRIGGER:-PT15M
ACTION:DISPLAY
DESCRIPTION:即将上课：金课A @教学楼101
END:VALARM
END:VEVENT
END:VCALENDAR
""".trimIndent().replace("\n", "\r\n") + "\r\n"

        val actual = IcsExporter.buildIcsCalendarContent(snapshot, now = Instant.parse("2026-11-24T12:00:00Z"))
        assertEquals(expected, actual)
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
        // S3：UID 由语义字段稳定哈希生成，不再依赖每次同步都会变化的 course.id（c1）。
        val stableBase = buildStableIcsCourseUidBases(snapshot.courses, LocalDate.of(2026, 8, 31), 20).single()
        assertTrue(unfolded.contains("UID:$stableBase-w1@haiyu-schedule.local\r\n"))
        assertTrue(unfolded.contains("UID:$stableBase-w3@haiyu-schedule.local\r\n"))
        assertFalse("UID 不应再包含随机课程 id", unfolded.contains("UID:c1-"))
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
        val dirtyBase = buildStableIcsCourseUidBases(snapshot.courses.take(1), LocalDate.of(2026, 8, 31), 20).single()
        assertTrue(unfolded.contains("UID:$dirtyBase-w1@haiyu-schedule.local\r\n"))
        assertTrue(unfolded.contains("UID:$dirtyBase-w20@haiyu-schedule.local\r\n"))
        assertFalse(unfolded.contains("bad-day"))
        assertFalse(unfolded.contains("UID:$dirtyBase-w21@"))
        assertFalse(unfolded.contains("UID:$dirtyBase-w99@"))
        assertFalse(unfolded.contains("UID:$dirtyBase-w0@"))
        assertFalse(unfolded.contains("UID:$dirtyBase-w-3@"))
        assertFalse(unfolded.contains("UID:$dirtyBase-w2147483647@"))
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
        val hugeBase = buildStableIcsCourseUidBases(hugeTotal.courses, LocalDate.of(2026, 8, 31), 30).single()
        assertTrue(hugeUnfolded.contains("UID:$hugeBase-w1@haiyu-schedule.local\r\n"))
        assertTrue(hugeUnfolded.contains("UID:$hugeBase-w30@haiyu-schedule.local\r\n"))
        assertFalse(hugeUnfolded.contains("UID:$hugeBase-w31@"))
        assertFalse(hugeUnfolded.contains("UID:$hugeBase-w100@"))
        assertPhysicalLinesAreFolded(hugeIcs)
    }

    // ==================== S3：跨同步稳定的语义 UID ====================

    private fun icsUids(ics: String): List<String> =
        ics.replace("\r\n ", "")
            .split("\r\n")
            .filter { it.startsWith("UID:") }
            .map { it.removePrefix("UID:") }

    private fun course(
        id: String,
        name: String = "海洋科学导论",
        teacher: String = "张老师",
        location: String = "钟海楼0203",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = listOf(1, 2, 3),
        moveId: String = ""
    ) = CourseItem(
        id = id,
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks,
        rescheduleMoveId = moveId
    )

    private val defaultSettings = AppSettings(semesterStartDate = "2026-08-31", totalWeeks = 20)

    @Test
    fun sameSemanticScheduleWithFreshIdsProducesIdenticalUidSets() {
        // 模拟两次教务同步：每次同步全部课程都换新随机 id，但语义完全一致。
        val firstSync = listOf(
            course(id = "old-a", name = "海洋科学导论", day = 1, start = 1, end = 2, weeks = (1..16).toList()),
            course(id = "old-b", name = "大学英语", teacher = "李老师", day = 3, start = 3, end = 4, weeks = (1..16).toList())
        )
        val secondSync = listOf(
            firstSync[0].copy(id = UUID.randomUUID().toString()),
            firstSync[1].copy(id = UUID.randomUUID().toString())
        )
        val icsA = IcsExporter.buildIcsCalendarContent(
            AppDataSnapshot(courses = firstSync, settings = defaultSettings),
            now = Instant.parse("2026-11-24T12:00:00Z")
        )
        val icsB = IcsExporter.buildIcsCalendarContent(
            AppDataSnapshot(courses = secondSync, settings = defaultSettings),
            now = Instant.parse("2026-12-01T12:00:00Z")
        )
        val uidsA = icsUids(icsA)
        val uidsB = icsUids(icsB)
        assertEquals(32, uidsA.size)
        assertEquals("同语义不同 id 两次导出的 UID 集合必须一致", uidsA, uidsB)
        assertEquals(32, uidsA.toSet().size)
        assertTrue(uidsA.none { it.contains("old-a") || it.contains("old-b") })
    }

    @Test
    fun duplicateIdenticalCoursesGetDistinctStableUidsWithoutCollision() {
        val duplicateOne = course(id = "dup-1", name = "大学物理", teacher = "王老师", day = 2, start = 3, end = 4, weeks = listOf(1, 2), location = "A101")
        val duplicateTwo = duplicateOne.copy(id = "dup-2", location = "B202")
        val snapshotA = AppDataSnapshot(courses = listOf(duplicateOne, duplicateTwo), settings = defaultSettings)
        // 重新同步后 id 与教室都变了，但语义字段（课名/教师/星期/节次/周次）完全相同
        val snapshotB = snapshotA.copy(
            courses = listOf(
                duplicateOne.copy(id = "fresh-1", location = "C303"),
                duplicateTwo.copy(id = "fresh-2", location = "D404")
            )
        )
        val bases = buildStableIcsCourseUidBases(snapshotA.courses, LocalDate.of(2026, 8, 31), 20)
        assertEquals(2, bases.toSet().size)
        val icsA = IcsExporter.buildIcsCalendarContent(snapshotA, now = Instant.parse("2026-11-24T12:00:00Z"))
        val icsB = IcsExporter.buildIcsCalendarContent(snapshotB, now = Instant.parse("2026-12-01T12:00:00Z"))
        val uidsA = icsUids(icsA)
        val uidsB = icsUids(icsB)
        assertEquals(4, uidsA.size)
        assertEquals("重复课程每周各生成唯一 UID", 4, uidsA.toSet().size)
        assertEquals("重复课程的稳定序号在重新导出后保持不变", uidsA, uidsB)
        // 相同星期/节次但课名不同，或同一门课不同周次，都不会碰撞。
        val otherCourse = duplicateOne.copy(id = "other", name = "线性代数")
        val differentWeeks = duplicateOne.copy(id = "other-weeks", weeks = listOf(1))
        val extraBases = buildStableIcsCourseUidBases(
            listOf(duplicateOne, otherCourse, differentWeeks),
            LocalDate.of(2026, 8, 31),
            20
        )
        assertEquals(3, extraBases.toSet().size)
    }

    @Test
    fun differentSemanticFieldsSemesterStartAndRescheduleMoveNeverCollide() {
        val base = course(id = "base", weeks = listOf(1, 2))
        val variants = listOf(
            base,
            base.copy(id = "n", name = "另一门课"),
            base.copy(id = "t", teacher = "李老师"),
            base.copy(id = "d", dayOfWeek = 2),
            base.copy(id = "s", startSection = 3, endSection = 4),
            base.copy(id = "e", endSection = 3),
            base.copy(id = "w", weeks = listOf(1, 2, 3)),
            base.copy(id = "m", rescheduleMoveId = "move-1")
        )
        val bases = buildStableIcsCourseUidBases(variants, LocalDate.of(2026, 8, 31), 20)
        assertEquals("每个语义字段不同都应得到不同前缀", variants.size, bases.toSet().size)
        // 不同学期起点（不同周次日期）也不应共用 UID。
        val otherTerm = buildStableIcsCourseUidBases(listOf(base), LocalDate.of(2027, 2, 22), 20).single()
        assertFalse(otherTerm in bases)

        // 同一门课的每个周次 UID 各不相同；只改教室/备注不改变 UID（仍是同一事件）。
        val ics = IcsExporter.buildIcsCalendarContent(
            AppDataSnapshot(courses = listOf(base), settings = defaultSettings),
            now = Instant.parse("2026-11-24T12:00:00Z")
        )
        val uids = icsUids(ics)
        assertEquals(2, uids.size)
        assertEquals(2, uids.toSet().size)
        val sameEventNewLocation = base.copy(id = "resync", location = "科技楼301")
        val icsAfterLocationEdit = IcsExporter.buildIcsCalendarContent(
            AppDataSnapshot(courses = listOf(sameEventNewLocation), settings = defaultSettings),
            now = Instant.parse("2026-12-01T12:00:00Z")
        )
        assertEquals("改教室不应换 UID", uids, icsUids(icsAfterLocationEdit))
    }

    @Test
    fun generatedUidsAreValidStableHexAndWithinRfc5545Length() {
        val courses = listOf(
            course(id = "x", weeks = (1..30).toList()),
            course(id = "y", name = "超长课程名称".repeat(10), teacher = "超长教师姓名".repeat(5), day = 7, start = 5, end = 6, weeks = listOf(1, 30), moveId = "move-".repeat(20))
        )
        val ics = IcsExporter.buildIcsCalendarContent(
            AppDataSnapshot(courses = courses, settings = AppSettings(semesterStartDate = "2026-08-31", totalWeeks = 30)),
            now = Instant.parse("2026-11-24T12:00:00Z")
        )
        val unfolded = ics.replace("\r\n ", "")
        val uidLines = unfolded.split("\r\n").filter { it.startsWith("UID:") }
        assertEquals(32, uidLines.size)
        val uidPattern = Regex("""^UID:[0-9a-f]{24}-w([0-9]|[12][0-9]|30)@haiyu-schedule\.local$""")
        uidLines.forEach { line ->
            assertTrue("UID 应合法且只含安全字符：$line", uidPattern.matches(line))
            assertTrue("UID 行应 <= 75 octets：${line.toByteArray(Charsets.UTF_8).size}", line.toByteArray(Charsets.UTF_8).size <= 75)
            assertTrue("UID 值应 <= 75 octets", line.removePrefix("UID:").toByteArray(Charsets.UTF_8).size <= 75)
        }
        assertEquals(32, uidLines.toSet().size)
        assertPhysicalLinesAreFolded(ics)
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
