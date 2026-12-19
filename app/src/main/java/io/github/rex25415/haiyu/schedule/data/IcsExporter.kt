package io.github.rex25415.haiyu.schedule.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object IcsExporter {

    private val UTC_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai")

    fun exportToIcsAndShare(context: Context, snapshot: AppDataSnapshot): Boolean {
        val icsContent = buildIcsCalendarContent(snapshot)
        if (icsContent.isEmpty()) return false

        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val icsFile = File(exportDir, "海屿空间_广海_${System.currentTimeMillis()}.ics")
        icsFile.writeText(icsContent, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            icsFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/calendar"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "海屿空间课程日历 (.ics)")
            clipData = ClipData.newRawUri("海屿空间.ics", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "分享/导入到系统日历").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        return true
    }

    /**
     * 生成遵循 RFC 5545 规范的纯净 .ics 日历文本，方便在无 Android Context 下做单测验证。
     * 事件时间统一转为 UTC，避免依赖客户端解析 TZID；所有行按 75 UTF-8 octets 折行。
     */
    internal fun buildIcsCalendarContent(
        snapshot: AppDataSnapshot,
        now: Instant = Instant.now()
    ): String {
        if (snapshot.courses.isEmpty()) return ""
        val startMonday = GdouTimeRules.parseLocalDate(snapshot.settings.semesterStartDate)
            .with(DayOfWeek.MONDAY)
        val campus = snapshot.settings.campus
        val alarmMins = snapshot.settings.reminderMinutesBefore.coerceIn(5, 60)
        val nowStamp = UTC_FORMAT.format(now)
        // 导出层兜底：即使快照来自旧数据/直接构造，也只展开学期范围内的周次，避免 plusWeeks 溢出。
        val safeTotalWeeks = snapshot.settings.totalWeeks.coerceIn(
            IMPORT_MIN_TOTAL_WEEKS,
            IMPORT_MAX_TOTAL_WEEKS
        )

        val sb = StringBuilder()
        sb.append("BEGIN:VCALENDAR\r\n")
        sb.append("VERSION:2.0\r\n")
        sb.append("PRODID:-//HaiyuSchedule//OpenSource//CN\r\n")
        sb.append("CALSCALE:GREGORIAN\r\n")
        sb.append("X-WR-CALNAME:海屿空间-${escapeIcs(snapshot.settings.academicYearLabel)}\r\n")
        sb.append("X-WR-TIMEZONE:Asia/Shanghai\r\n")

        snapshot.courses.forEach { course ->
            // 星期越界（非 1..7）的脏课程不生成事件，避免把日期推到本周之外。
            if (course.dayOfWeek !in IMPORT_MIN_DAY_OF_WEEK..IMPORT_MAX_DAY_OF_WEEK) return@forEach
            val resolved = GdouTimeRules.resolveCourseTime(course, campus)
            val startTime = GdouTimeRules.parseLocalTime(resolved.startTime)
            val endTime = GdouTimeRules.parseLocalTime(resolved.endTime)

            // 仅展开 1..totalWeeks（规范化后 1..30）内的周次：0、负数、超学期/超大周次一律跳过，
            // 不再让 LocalDate.plusWeeks 抛 DateTimeException。
            course.weeks
                .asSequence()
                .filter { it in 1..safeTotalWeeks }
                .distinct()
                .sorted()
                .forEach { week ->
                    val date = startMonday
                        .plusWeeks((week - 1).toLong())
                        .plusDays((course.dayOfWeek - 1).toLong())
                    val dtStart = LocalDateTime.of(date, startTime)
                        .atZone(SHANGHAI_ZONE)
                        .withZoneSameInstant(ZoneOffset.UTC)
                        .format(UTC_FORMAT)
                    val dtEnd = LocalDateTime.of(date, endTime)
                        .atZone(SHANGHAI_ZONE)
                        .withZoneSameInstant(ZoneOffset.UTC)
                        .format(UTC_FORMAT)
                    val descParts = buildList {
                        if (course.teacher.isNotBlank()) add("教师：${course.teacher}")
                        add("节次：第${course.startSection}-${course.endSection}节")
                        if (resolved.isSpecialStaggered && resolved.reason != null) {
                            add("作息：${resolved.reason} (${resolved.startTime}-${resolved.endTime})")
                        }
                        if (course.note.isNotBlank()) add("备注：${course.note}")
                    }
                    sb.append("BEGIN:VEVENT\r\n")
                    sb.append("UID:${escapeIcs("${course.id}-w${week}@haiyu-schedule.local")}\r\n")
                    sb.append("DTSTAMP:${nowStamp}\r\n")
                    sb.append("DTSTART:${dtStart}\r\n")
                    sb.append("DTEND:${dtEnd}\r\n")
                    sb.append("SUMMARY:${escapeIcs(course.name)}\r\n")
                    if (course.location.isNotBlank()) {
                        sb.append("LOCATION:${escapeIcs(course.location)}\r\n")
                    }
                    sb.append("DESCRIPTION:${escapeIcs(descParts.joinToString("\n"))}\r\n")
                    sb.append("BEGIN:VALARM\r\n")
                    sb.append("TRIGGER:-PT${alarmMins}M\r\n")
                    sb.append("ACTION:DISPLAY\r\n")
                    sb.append("DESCRIPTION:${escapeIcs("即将上课：${course.name} @${course.location.ifBlank { "地点待定" }}")}\r\n")
                    sb.append("END:VALARM\r\n")
                    sb.append("END:VEVENT\r\n")
                }
        }
        sb.append("END:VCALENDAR\r\n")
        return foldIcsContent(sb.toString())
    }

    private fun escapeIcs(text: String): String {
        return text
            .replace("\\", "\\\\")
            .replace("\r\n", "\\n")
            .replace("\r", "\\n")
            .replace("\n", "\\n")
            .replace(",", "\\,")
            .replace(";", "\\;")
    }
}

internal const val ICS_FOLD_OCTETS = 75

/**
 * RFC 5545 3.1 折行：每行不超过 75 个 UTF-8 八位组（不含 CRLF），
 * 续行以一个空格开头，并且只在完整 Unicode 码点边界切分。
 */
internal fun foldIcsLine(line: String, maxOctets: Int = ICS_FOLD_OCTETS): String {
    require(maxOctets >= 6) { "maxOctets 必须至少容纳续行空格与一个 4 字节字符" }
    if (line.isEmpty()) return ""

    val result = StringBuilder()
    val physical = StringBuilder()
    var physicalOctets = 0
    var firstPhysicalLine = true
    var index = 0

    fun flushPhysicalLine() {
        if (!firstPhysicalLine) result.append(' ')
        result.append(physical).append("\r\n")
        physical.clear()
        physicalOctets = 0
        firstPhysicalLine = false
    }

    while (index < line.length) {
        val codePoint = line.codePointAt(index)
        val charCount = Character.charCount(codePoint)
        val chunk = line.substring(index, index + charCount)
        val octets = chunk.toByteArray(Charsets.UTF_8).size
        val capacity = if (firstPhysicalLine) maxOctets else maxOctets - 1
        if (physicalOctets > 0 && physicalOctets + octets > capacity) {
            flushPhysicalLine()
        }
        physical.append(chunk)
        physicalOctets += octets
        index += charCount
    }
    if (!firstPhysicalLine) result.append(' ')
    result.append(physical)
    return result.toString()
}

private fun foldIcsContent(content: String): String {
    val withoutTrailingCrlf = content.removeSuffix("\r\n")
    return withoutTrailingCrlf.split("\r\n").joinToString("\r\n") { foldIcsLine(it) } + "\r\n"
}
