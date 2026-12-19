package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.escapeCsvCell
import io.github.rex25415.haiyu.schedule.data.escapeCsvField
import io.github.rex25415.haiyu.schedule.data.neutralizeCsvFormula
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F2：CSV 公式注入防护。
 * - `escapeCsvCell` / `neutralizeCsvFormula` 在单元格输出层做公式中和；
 * - `escapeCsvField` 的纯 RFC 4180 语义与既有断言保持不变；
 * - 导出结果仍逐格可被标准 CSV 解析器还原（还原后的文本带前置单引号）。
 */
class CsvFormulaInjectionTest {

    private val gradeHeaders = listOf(
        "学年", "学期", "课程名", "分数", "绩点", "学分", "课程性质", "考试性质",
        "教师", "平时/实验/期末明细", "我的备注", "记录类型"
    )
    private val timetableHeaders = listOf(
        "课程名", "教师", "教室", "星期", "开始节次", "结束节次", "周次",
        "学分", "课程性质", "考核方式", "教学班", "备注"
    )

    @Test
    fun escapeCsvCellNeutralizesFormulaPrefixesWhileEscapeCsvFieldStaysRfc4180() {
        assertEquals("'=1+1", escapeCsvCell("=1+1"))
        assertEquals("'+SUM(A1)", escapeCsvCell("+SUM(A1)"))
        assertEquals("'-cmd|'/C calc'!A0", escapeCsvCell("-cmd|'/C calc'!A0"))
        assertEquals("\"'@SUM(1,2)\"", escapeCsvCell("@SUM(1,2)"))
        assertEquals("'\t=1+1", escapeCsvCell("\t=1+1"))
        assertEquals("\"'\r=1+1\"", escapeCsvCell("\r=1+1"))
        assertEquals("'  =1+1", escapeCsvCell("  =1+1"))
        assertEquals("' \t@SUM", escapeCsvCell(" \t@SUM"))
        assertEquals("'\t普通文本", escapeCsvCell("\t普通文本"))
        assertEquals("\"'\r普通文本\"", escapeCsvCell("\r普通文本"))
        assertEquals("\"'\n=1+1\"", escapeCsvCell("\n=1+1"))
        assertEquals("'-5", escapeCsvCell("-5"))
        assertEquals("' -5", escapeCsvCell(" -5"))

        // 已带单引号的文本不重复前缀
        assertEquals("'=1+1", escapeCsvCell("'=1+1"))
        assertEquals("'@SUM(A1)", escapeCsvCell("'@SUM(A1)"))
        // 危险字符不在开头时保持不变
        assertEquals("a=1+1", escapeCsvCell("a=1+1"))
        assertEquals("备注 - 1", escapeCsvCell("备注 - 1"))
        assertEquals("普通中文", escapeCsvCell("普通中文"))
        assertEquals("", escapeCsvCell(""))
        assertEquals("a,b", neutralizeCsvFormula("a,b"))
        assertEquals("=1+1", neutralizeCsvFormula("=1+1").removePrefix("'"))

        // 纯 RFC 4180 转义函数保持原样（不承担公式防护）
        assertEquals("=1+1", escapeCsvField("=1+1"))
        assertEquals("+SUM(A1)", escapeCsvField("+SUM(A1)"))
        assertEquals("\"=1+1,2\"", escapeCsvField("=1+1,2"))
        assertEquals("\"a,b\"", escapeCsvField("a,b"))
        assertEquals("", escapeCsvField(""))
        assertEquals("\"第一行\r\n第二行\"", escapeCsvField("第一行\r\n第二行"))
    }

    @Test
    fun formulaCellsWithCommasQuotesAndLineBreaksAreNeutralizedThenRfcEscaped() {
        assertEquals("\"'=1+1,2\"", escapeCsvCell("=1+1,2"))
        assertEquals("\"'@SUM(1,2)\"", escapeCsvCell("@SUM(1,2)"))
        assertEquals("\"'+SUM(A1,A2)\"", escapeCsvCell("+SUM(A1,A2)"))
        assertEquals("\"'-1\n-2\"", escapeCsvCell("-1\n-2"))
        assertEquals(
            "\"'=HYPERLINK(\"\"http://evil\"\",\"\"click me\"\")\"",
            escapeCsvCell("=HYPERLINK(\"http://evil\",\"click me\")")
        )
    }

    @Test
    fun timetableExportNeutralizesFormulaCellsAndKeepsFixedTitleAndHeaders() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "evil",
                    name = "=cmd|'/C calc'!A0",
                    teacher = "+SUM(A1:A2)",
                    location = "@SUM(1,2)",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2),
                    credit = "-3.0",
                    courseType = "=1+1",
                    examMethod = "\t=1+1",
                    classGroup = "\r=1+1",
                    note = "=HYPERLINK(\"http://evil.example\",\"点我\")"
                )
            )
        )
        val csv = CsvExporter.exportTimetableCsv(snapshot)
        assertTrue(csv.startsWith("\uFEFF课表导出\r\n"))
        assertTrue(csv.endsWith("\r\n"))
        // 固定标题/表头不被前缀：解析后与原始文案完全一致
        val rows = parseCsv(csv)
        assertEquals(listOf("课表导出"), rows[0])
        assertEquals(timetableHeaders, rows[1])
        assertEquals(3, rows.size)

        val cells = rows[2]
        assertEquals("'=cmd|'/C calc'!A0", cells[0])
        assertEquals("'+SUM(A1:A2)", cells[1])
        assertEquals("'@SUM(1,2)", cells[2])
        assertEquals("周一", cells[3])
        assertEquals("1", cells[4])
        assertEquals("2", cells[5])
        assertEquals("1-2", cells[6])
        assertEquals("'-3.0", cells[7])
        assertEquals("'=1+1", cells[8])
        assertEquals("'\t=1+1", cells[9])
        assertEquals("'\r=1+1", cells[10])
        assertEquals("'=HYPERLINK(\"http://evil.example\",\"点我\")", cells[11])

        // 原始报文里不存在未中和的危险单元格
        assertFalse(csv.contains(",=cmd"))
        assertFalse(csv.contains(",+SUM"))
        assertFalse(csv.contains(",@SUM"))
        assertFalse(csv.contains(",=1+1"))
        assertFalse(csv.contains(",-3.0"))
        assertFalse(csv.contains(",\t=1+1"))
        assertTrue(csv.contains("'=cmd"))
        assertTrue(csv.contains("'+SUM"))
        assertTrue(csv.contains("'@SUM(1,2)"))
        assertTrue(csv.contains("\"'\r=1+1\""))
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil.example\"\",\"\"点我\"\")\""))
    }

    @Test
    fun gradeExportNeutralizesFormulaCellsAndKeepsFixedRecordType() {
        val snapshot = AppDataSnapshot(
            grades = listOf(
                GradeItem(
                    id = "g1",
                    academicYear = "=1+1",
                    semester = "+1",
                    courseName = "-cmd",
                    score = "@SUM(A1)",
                    gradePoint = 4.0,
                    credit = 2.0,
                    courseType = "=x",
                    examNature = "\t=y",
                    teacher = "=T",
                    breakdown = "=B",
                    userMemo = "=HYPERLINK(\"http://x\",\"y\")",
                    isSimulated = true
                )
            )
        )
        val csv = CsvExporter.exportGradesCsv(snapshot)
        assertTrue(csv.startsWith("\uFEFF成绩导出\r\n"))
        val rows = parseCsv(csv)
        assertEquals(listOf("成绩导出"), rows[0])
        assertEquals(gradeHeaders, rows[1])
        val cells = rows[2]
        assertEquals("'=1+1", cells[0])
        assertEquals("'+1", cells[1])
        assertEquals("'-cmd", cells[2])
        assertEquals("'@SUM(A1)", cells[3])
        assertEquals("4.0", cells[4])
        assertEquals("2.0", cells[5])
        assertEquals("'=x", cells[6])
        assertEquals("'\t=y", cells[7])
        assertEquals("'=T", cells[8])
        assertEquals("'=B", cells[9])
        assertEquals("'=HYPERLINK(\"http://x\",\"y\")", cells[10])
        // 固定记录类型不受影响
        assertEquals("模拟成绩", cells[11])
        assertTrue(csv.contains("'@SUM(A1)"))
        assertFalse(csv.contains(",=1+1"))
        assertFalse(csv.contains(",@SUM"))
    }

    /** Minimal RFC 4180 reader mirroring the existing CsvExporterTest helper. */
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
