package io.github.rex25415.haiyu.schedule.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import java.io.File

/**
 * Offline CSV exports for grades and the effective timetable.
 *
 * Generated files are UTF-8 with a BOM, RFC 4180 field escaping, and CRLF record terminators so
 * they open cleanly in Excel/WPS while remaining easy to verify with plain JVM unit tests.
 */
object CsvExporter {

    private const val UTF8_BOM = "\uFEFF"
    private const val CRLF = "\r\n"

    private val GRADE_HEADERS = listOf(
        "学年",
        "学期",
        "课程名",
        "分数",
        "绩点",
        "学分",
        "课程性质",
        "考试性质",
        "教师",
        "平时/实验/期末明细",
        "我的备注",
        "记录类型"
    )

    private val TIMETABLE_HEADERS = listOf(
        "课程名",
        "教师",
        "教室",
        "星期",
        "开始节次",
        "结束节次",
        "周次",
        "学分",
        "课程性质",
        "考核方式",
        "教学班",
        "备注"
    )

    // Newest terms first (matching the in-app ledger), using ordinal rank so 第三学期 > 第二学期 > 第一学期.
    private val gradeOrder = compareByDescending<GradeItem> { it.academicYear.trim() }
        .thenByDescending { semesterSortRank(it.semester) }
        .thenByDescending { it.semester.trim() }
        .thenBy { it.courseName.trim() }
        .thenBy { it.examNature.trim() }
        .thenByDescending { it.gradePoint }
        .thenBy { it.score.trim() }
        .thenBy { it.teacher.trim() }

    private val timetableOrder = compareBy<CourseItem> { it.dayOfWeek }
        .thenBy { it.startSection }
        .thenBy { it.endSection }
        .thenBy { it.name.trim() }
        .thenBy { it.teacher.trim() }
        .thenBy { it.location.trim() }

    /**
     * Export every grade record in [snapshot], including simulated/demo entries. The final
     * "记录类型" column identifies those records so they are not mistaken for official grades.
     */
    fun exportGradesCsv(snapshot: AppDataSnapshot): String {
        val rows = snapshot.grades.sortedWith(gradeOrder).map { grade ->
            listOf(
                grade.academicYear,
                grade.semester,
                grade.courseName,
                grade.score,
                grade.gradePoint.toString(),
                grade.credit.toString(),
                grade.courseType,
                grade.examNature,
                grade.teacher,
                grade.breakdown,
                grade.userMemo,
                gradeRecordType(grade)
            )
        }
        return buildCsv(title = "成绩导出", headers = GRADE_HEADERS, rows = rows)
    }

    /**
     * Export all effective timetable rows in [snapshot], including manual courses and single-week
     * reschedule/holiday-shift copies. Sorted Monday..Sunday, then by section and course name.
     */
    fun exportTimetableCsv(snapshot: AppDataSnapshot): String {
        val rows = snapshot.courses.sortedWith(timetableOrder).map { course ->
            listOf(
                course.name,
                course.teacher,
                course.location,
                GdouTimeRules.dayOfWeekLabel(course.dayOfWeek),
                course.startSection.toString(),
                course.endSection.toString(),
                formatWeeksForCsv(course.weeks),
                course.credit,
                course.courseType,
                course.examMethod,
                course.classGroup,
                course.note
            )
        }
        return buildCsv(title = "课表导出", headers = TIMETABLE_HEADERS, rows = rows)
    }

    /** Generate the full grades CSV and launch the system share/save chooser. */
    fun exportGradesCsvAndShare(context: Context, snapshot: AppDataSnapshot): Boolean {
        val filename = "海屿空间_成绩_${System.currentTimeMillis()}.csv"
        return writeCsvAndShare(context, filename, exportGradesCsv(snapshot))
    }

    /** Generate the full timetable CSV and launch the system share/save chooser. */
    fun exportTimetableCsvAndShare(context: Context, snapshot: AppDataSnapshot): Boolean {
        val filename = "海屿空间_课表_${System.currentTimeMillis()}.csv"
        return writeCsvAndShare(context, filename, exportTimetableCsv(snapshot))
    }

    /**
     * Write [content] to a private cache export file and share it via the app's existing
     * FileProvider authority. No public storage or storage permission is required.
     */
    fun writeCsvAndShare(context: Context, filename: String, content: String): Boolean {
        return try {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = sanitizeCsvFileName(filename)
            val csvFile = File(exportDir, safeName)
            csvFile.writeText(content, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                csvFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, safeName.removeSuffix(".csv"))
                clipData = ClipData.newRawUri(safeName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(shareIntent, "保存或发送 CSV 文件").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun sanitizeCsvFileName(filename: String): String {
        val leaf = filename.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .ifBlank { "海屿空间_导出" }
        return if (leaf.endsWith(".csv", ignoreCase = true)) leaf else "$leaf.csv"
    }

    private fun gradeRecordType(grade: GradeItem): String = when {
        grade.isSimulated -> "模拟成绩"
        grade.isDemo -> "示例成绩"
        else -> "教务成绩"
    }

    private fun buildCsv(
        title: String,
        headers: List<String>,
        rows: List<List<String>>
    ): String {
        val sb = StringBuilder()
        sb.append(UTF8_BOM)
        appendCsvRow(sb, listOf(title))
        appendCsvRow(sb, headers)
        rows.forEach { row -> appendCsvRow(sb, row) }
        return sb.toString()
    }

    private fun appendCsvRow(sb: StringBuilder, fields: List<String>) {
        fields.forEachIndexed { index, field ->
            if (index > 0) sb.append(',')
            // 单元格输出层统一做公式中和 + RFC 4180 转义；固定标题/表头不含危险前缀，输出不变。
            sb.append(escapeCsvCell(field))
        }
        sb.append(CRLF)
    }
}

/**
 * 中文学期名称序号（B-14.3）：避免 UTF-16 字典序导致 `'二'(4E8C) > '三'(4E09) > '一'(4E00)` 错排。
 * 识别常见格式「第一/二/三学期」「第1/2/3学期」「1/2/3」，未知标签返回 0（交由原字符串次级排序兜底）。
 */
internal fun semesterSortRank(raw: String): Int {
    val text = raw.trim()
    if (text.isEmpty()) return 0
    return when {
        text == "1" || text == "第1学期" || text == "第一学期" -> 1
        text == "2" || text == "第2学期" || text == "第二学期" -> 2
        text == "3" || text == "第3学期" || text == "第三学期" -> 3
        text == "4" || text == "第4学期" || text == "第四学期" -> 4
        text.contains("第一学期") || text.contains("第1学期") -> 1
        text.contains("第二学期") || text.contains("第2学期") -> 2
        text.contains("第三学期") || text.contains("第3学期") -> 3
        text.contains("第四学期") || text.contains("第4学期") -> 4
        else -> 0
    }
}

/**
 * CSV 单元格输出：先中和公式注入引导字符，再按 RFC 4180 转义。
 * 表头与固定标题是静态文案，经同一函数后输出不变。
 */
internal fun escapeCsvCell(raw: String): String = escapeCsvField(neutralizeCsvFormula(raw))

/**
 * CSV 公式注入防护（OWASP）：字段以 `\t` / `\r` 开头，或首个非空白字符是 `=` `+` `-` `@` 时，
 * 在字段最前面加一个单引号 `'`，让 Excel/WPS 按纯文本而不是公式解析。
 * 已以 `'` 开头的文本不会被再次前缀（不会双重转义）；空串保持空串。
 */
internal fun neutralizeCsvFormula(raw: String): String {
    if (raw.isEmpty()) return raw
    if (needsCsvFormulaNeutralization(raw)) return "'$raw"
    return raw
}

private fun needsCsvFormulaNeutralization(raw: String): Boolean {
    val first = raw[0]
    if (first == '\t' || first == '\r') return true
    var index = 0
    while (index < raw.length && raw[index].isWhitespace()) index++
    if (index >= raw.length) return false
    return when (raw[index]) {
        '=', '+', '-', '@' -> true
        else -> false
    }
}

/** RFC 4180 field escaping: quote only when required and double embedded quotes. */
internal fun escapeCsvField(raw: String): String {
    val needsQuotes = raw.any { ch -> ch == ',' || ch == '"' || ch == '\n' || ch == '\r' }
    if (!needsQuotes) return raw
    return buildString(raw.length + 2) {
        append('"')
        raw.forEach { ch ->
            if (ch == '"') append("\"\"") else append(ch)
        }
        append('"')
    }
}

/**
 * Compact sorted teaching weeks into ranges, e.g. [1,2,3,5,7,8,8] -> "1-3,5,7-8".
 * Empty input yields an empty cell; input order and duplicates do not affect the result.
 */
internal fun formatWeeksForCsv(weeks: Iterable<Int>): String {
    val sorted = weeks.distinct().sorted()
    if (sorted.isEmpty()) return ""

    val ranges = mutableListOf<String>()
    var rangeStart = sorted.first()
    var previous = rangeStart
    for (index in 1 until sorted.size) {
        val week = sorted[index]
        if (week == previous + 1) {
            previous = week
        } else {
            ranges += if (rangeStart == previous) "$rangeStart" else "$rangeStart-$previous"
            rangeStart = week
            previous = week
        }
    }
    ranges += if (rangeStart == previous) "$rangeStart" else "$rangeStart-$previous"
    return ranges.joinToString(",")
}
