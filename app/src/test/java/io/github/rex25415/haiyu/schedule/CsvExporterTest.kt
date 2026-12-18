package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.escapeCsvField
import io.github.rex25415.haiyu.schedule.data.formatWeeksForCsv
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {

    private val gradeHeaders = listOf(
        "学年", "学期", "课程名", "分数", "绩点", "学分", "课程性质", "考试性质",
        "教师", "平时/实验/期末明细", "我的备注", "记录类型"
    )
    private val timetableHeaders = listOf(
        "课程名", "教师", "教室", "星期", "开始节次", "结束节次", "周次",
        "学分", "课程性质", "考核方式", "教学班", "备注"
    )

    @Test
    fun escapeCsvFieldFollowsRfc4180ForCommaQuoteAndLineBreaks() {
        assertEquals("普通中文", escapeCsvField("普通中文"))
        assertEquals("", escapeCsvField(""))
        assertEquals("\"a,b\"", escapeCsvField("a,b"))
        assertEquals("\"他说\"\"你好\"\"\"", escapeCsvField("他说\"你好\""))
        assertEquals("\"第一行\n第二行\"", escapeCsvField("第一行\n第二行"))
        assertEquals("\"第一行\r\n第二行\"", escapeCsvField("第一行\r\n第二行"))
        assertEquals("\"第一行\r第二行\"", escapeCsvField("第一行\r第二行"))
        assertEquals("\",\n\"\"\"", escapeCsvField(",\n\""))
    }

    @Test
    fun formatWeeksForCsvSortsDeduplicatesAndCompactsConsecutiveRanges() {
        assertEquals("", formatWeeksForCsv(emptyList()))
        assertEquals("5", formatWeeksForCsv(listOf(5, 5)))
        assertEquals("1-9,12", formatWeeksForCsv(listOf(12, 9, 1, 3, 2, 5, 4, 6, 7, 8, 5)))
        assertEquals("1-3,5,7-8,10", formatWeeksForCsv(listOf(10, 8, 7, 5, 3, 2, 1, 5)))
    }

    @Test
    fun gradeExportHasBomCrlfTitleHeadersSortingAndSimulatedMarker() {
        val snapshot = AppDataSnapshot(
            grades = listOf(
                GradeItem(
                    id = "old",
                    academicYear = "2024-2025",
                    semester = "第二学期",
                    courseName = "旧课",
                    score = "80",
                    gradePoint = 3.0,
                    credit = 2.0,
                    courseType = "必修",
                    examNature = "正常考试",
                    teacher = "李老师"
                ),
                GradeItem(
                    id = "sim",
                    academicYear = "2025-2026",
                    semester = "第一学期",
                    courseName = "A,模拟课程",
                    score = "90",
                    gradePoint = 4.0,
                    credit = 3.0,
                    courseType = "模拟课程",
                    examNature = "正常考试",
                    teacher = "张\"老师\"",
                    breakdown = "平时:95\n期末:85",
                    userMemo = "带计算器, 开卷",
                    isSimulated = true
                ),
                GradeItem(
                    id = "demo",
                    academicYear = "2025-2026",
                    semester = "第一学期",
                    courseName = "B高数",
                    score = "88",
                    gradePoint = 3.8,
                    credit = 4.0,
                    teacher = "",
                    breakdown = "",
                    userMemo = "",
                    isDemo = true
                )
            )
        )

        val csv = CsvExporter.exportGradesCsv(snapshot)
        val bytes = csv.toByteArray(Charsets.UTF_8)
        assertArrayEquals(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), bytes.copyOfRange(0, 3))
        assertTrue(csv.startsWith("\uFEFF成绩导出\r\n"))
        assertTrue(csv.endsWith("\r\n"))
        assertTrue(csv.contains(",\"A,模拟课程\",90,4.0,3.0,"))
        assertTrue(csv.contains("\"张\"\"老师\"\""))
        assertTrue(csv.contains("\"平时:95\n期末:85\""))
        assertTrue(csv.contains("\"带计算器, 开卷\""))
        assertFalse(csv.contains("\"\"\"\""))

        val rows = parseCsv(csv)
        assertEquals(listOf("成绩导出"), rows[0])
        assertEquals(gradeHeaders, rows[1])
        assertEquals(5, rows.size)
        // Newest academic year first, then course name; both older and simulated rows survive.
        assertEquals("A,模拟课程", rows[2][2])
        assertEquals("模拟成绩", rows[2][11])
        assertEquals("平时:95\n期末:85", rows[2][9])
        assertEquals("带计算器, 开卷", rows[2][10])
        assertEquals("B高数", rows[3][2])
        assertEquals("示例成绩", rows[3][11])
        assertEquals("旧课", rows[4][2])
        assertEquals("教务成绩", rows[4][11])
        assertEquals("", rows[3][8])
        assertEquals("", rows[3][9])
        assertEquals("", rows[3][10])
    }

    @Test
    fun timetableExportEscapesFieldsCompactsWeeksAndKeepsManualCopies() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "tue-main",
                    name = "数据结构, 实验",
                    teacher = "王\"老师\"",
                    location = "实验楼\n205",
                    dayOfWeek = 2,
                    startSection = 3,
                    endSection = 4,
                    weeks = listOf(12, 9, 1, 3, 2, 5, 4, 6, 7, 8, 5),
                    credit = "2.0",
                    courseType = "必修",
                    examMethod = "考试",
                    classGroup = "计科1班",
                    note = "第一行\n第二行, \"重点\""
                ),
                CourseItem(
                    id = "mon",
                    name = "高等数学",
                    teacher = "",
                    location = "",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = emptyList(),
                    credit = "4.0",
                    courseType = "",
                    examMethod = "",
                    classGroup = "",
                    note = ""
                ),
                CourseItem(
                    id = "tue-moved",
                    name = "数据结构, 实验",
                    teacher = "王\"老师\"",
                    location = "实验楼\n205",
                    dayOfWeek = 2,
                    startSection = 3,
                    endSection = 4,
                    weeks = listOf(9),
                    credit = "2.0",
                    courseType = "必修",
                    examMethod = "考试",
                    classGroup = "计科1班",
                    note = "第9周临时调课",
                    isManual = true,
                    rescheduleMoveId = "move-1"
                )
            )
        )

        val csv = CsvExporter.exportTimetableCsv(snapshot)
        assertTrue(csv.startsWith("\uFEFF课表导出\r\n"))
        assertTrue(csv.contains("\"数据结构, 实验\""))
        assertTrue(csv.contains("\"王\"\"老师\"\""))
        assertTrue(csv.contains("\"实验楼\n205\""))
        assertTrue(csv.contains("\"第一行\n第二行, \"\"重点\"\"\""))

        val rows = parseCsv(csv)
        assertEquals(listOf("课表导出"), rows[0])
        assertEquals(timetableHeaders, rows[1])
        assertEquals(5, rows.size)
        assertEquals("高等数学", rows[2][0])
        assertEquals("周一", rows[2][3])
        assertEquals("", rows[2][6])
        assertEquals("4.0", rows[2][7])
        assertEquals("", rows[2][11])

        val dataRows = rows.drop(2)
        assertEquals(3, dataRows.size)
        val main = dataRows.single { it[0] == "数据结构, 实验" && it[6] == "1-9,12" }
        assertEquals("王\"老师\"", main[1])
        assertEquals("实验楼\n205", main[2])
        assertEquals("周二", main[3])
        assertEquals(listOf("3", "4", "1-9,12", "2.0", "必修", "考试", "计科1班"), main.subList(4, 11))
        assertEquals("第一行\n第二行, \"重点\"", main[11])

        val moved = dataRows.single { it[0] == "数据结构, 实验" && it[6] == "9" }
        assertEquals("第9周临时调课", moved[11])
    }

    @Test
    fun emptySnapshotsExportOnlyTitleAndHeaderWithoutCrashing() {
        val expectedGrades = "\uFEFF成绩导出\r\n" + gradeHeaders.joinToString(",") + "\r\n"
        val expectedTimetable = "\uFEFF课表导出\r\n" + timetableHeaders.joinToString(",") + "\r\n"

        assertEquals(expectedGrades, CsvExporter.exportGradesCsv(AppDataSnapshot()))
        assertEquals(expectedTimetable, CsvExporter.exportTimetableCsv(AppDataSnapshot()))
        assertEquals(2, parseCsv(expectedGrades).size)
        assertEquals(2, parseCsv(expectedTimetable).size)
    }

    @Test
    fun csvFileNamesStayInsideExportDirectoryAndGainCsvExtension() {
        assertEquals("report.csv", CsvExporter.sanitizeCsvFileName("report"))
        assertEquals("report.CSV", CsvExporter.sanitizeCsvFileName("report.CSV"))
        assertEquals("name.csv", CsvExporter.sanitizeCsvFileName("..\\evil/name"))
        assertEquals("海屿空间_导出.csv", CsvExporter.sanitizeCsvFileName("   "))
    }

    /** Minimal RFC 4180 reader used to verify title/header/rows and round-trip escaped fields. */
    private fun parseCsv(csv: String): List<List<String>> {
        val text = csv.removePrefix("\uFEFF")
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (inQuotes) {
                if (ch == '"') {
                    if (index + 1 < text.length && text[index + 1] == '"') {
                        field.append('"')
                        index += 2
                    } else {
                        inQuotes = false
                        index++
                    }
                } else {
                    field.append(ch)
                    index++
                }
            } else {
                when (ch) {
                    '"' -> {
                        require(field.isEmpty()) { "Unexpected quote inside unquoted field" }
                        inQuotes = true
                        index++
                    }
                    ',' -> {
                        row.add(field.toString())
                        field.clear()
                        index++
                    }
                    '\r' -> {
                        require(index + 1 < text.length && text[index + 1] == '\n') {
                            "CSV record must end with CRLF"
                        }
                        row.add(field.toString())
                        field.clear()
                        rows.add(row.toList())
                        row.clear()
                        index += 2
                    }
                    '\n' -> error("CSV record must end with CRLF")
                    else -> {
                        field.append(ch)
                        index++
                    }
                }
            }
        }
        require(!inQuotes) { "Unclosed quoted field" }
        require(field.isEmpty() && row.isEmpty()) { "Unterminated final CSV record" }
        return rows
    }
}
