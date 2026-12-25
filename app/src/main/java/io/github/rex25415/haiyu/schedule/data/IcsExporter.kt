package io.github.rex25415.haiyu.schedule.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.reminder.isCountdownOnlyExam
import java.io.File
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal const val ICS_UID_DOMAIN = "haiyu-schedule.local"
private const val ICS_UID_HASH_HEX_LENGTH = 24

/**
 * 稳定 UID 的课程级前缀（不含 `-w<week>@domain`）。
 * 教务每次同步都会重新生成随机 `CourseItem.id`（调课副本也会新建 UUID），所以 UID 不能依赖 id；
 * 这里只对跨同步稳定的语义字段做 SHA-256：学期起点（周一，决定事件日期所在学期）、课名、教师、星期、
 * 起止节次、课程自身周次（去重排序的正周次）以及单周调课归属 `rescheduleMoveId`。地点/备注/学分等可变展示字段不参与，
 * 改教室不会换 UID；改名/改时间/改周次/换学期起点时 UID 变化是新事件，符合日历语义。
 *
 * D6：周次语义只取课程自身存储的 [CourseItem.weeks]，**不再按设置里的「总周数」过滤**。totalWeeks 是展示/排程范围，
 * 调小或调大它只应改变导出展开的事件范围，不应让既有事件的 UID 漂移（否则重新导出再导入同一系统日历会按新 UID
 * 新增一整套重复事件）。脏数据里的 0/负数周次从不产生事件，也不参与语义键。
 *
 * 完全相同语义的多门课（真重复行）按出现顺序追加稳定序号（1、2、…）后再哈希，保证不碰撞且多次导出稳定。
 * 已知边界：删除排在前面的同语义重复课会让后面那门的序号前移、UID 随之改变（旧 UID 事件会留在日历里，需要手动清理），
 * 因为 [CourseItem] 没有跨同步稳定且可区分的来源标识。极少数哈希前缀碰撞会用稳定盐值重算直到唯一。
 * 前缀固定 24 位十六进制（96 bit），连同 `-w<week>@haiyu-schedule.local` 全长 <= 52 字节，远低于 RFC 5545 的 75 octets 折行阈值。
 */
internal fun buildStableIcsCourseUidBases(
    courses: List<CourseItem>,
    semesterStartMonday: LocalDate,
    // 兼容旧调用（旧测试/调用点传 maxWeek）：D6 起该参数不参与 UID 语义键，仅保留签名不改调用方。
    @Suppress("UNUSED_PARAMETER") legacyMaxWeek: Int = IMPORT_MAX_TOTAL_WEEKS
): List<String> {
    val occurrenceBySemantic = HashMap<String, Int>()
    val usedBases = HashMap<String, String>()
    return courses.map { course ->
        val semanticWeeks = course.weeks
            .asSequence()
            .filter { it > 0 }
            .distinct()
            .sorted()
            .joinToString(",")
        val semantic = listOf(
            "v1",
            semesterStartMonday.toString(),
            course.name.trim(),
            course.teacher.trim(),
            course.dayOfWeek.toString(),
            course.startSection.toString(),
            course.endSection.toString(),
            semanticWeeks,
            course.rescheduleMoveId.trim()
        ).joinToString("\u001F")
        val occurrence = (occurrenceBySemantic[semantic] ?: 0) + 1
        occurrenceBySemantic[semantic] = occurrence
        val key = "$semantic\u001F#$occurrence"
        var salt = 0
        var base: String
        while (true) {
            val input = if (salt == 0) key else "$key\u001F$salt"
            base = sha256Hex(input).take(ICS_UID_HASH_HEX_LENGTH)
            if (usedBases.putIfAbsent(base, key) == null) break
            salt += 1
        }
        base
    }
}

private const val HEX_LOWER_DIGITS = "0123456789abcdef"

internal fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    val hex = CharArray(digest.size * 2)
    var out = 0
    for (byte in digest) {
        val value = byte.toInt() and 0xFF
        hex[out++] = HEX_LOWER_DIGITS[value ushr 4]
        hex[out++] = HEX_LOWER_DIGITS[value and 0x0F]
    }
    return String(hex)
}

object IcsExporter {

    private val UTC_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai")
    private val TIME_HH_MM_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

    private data class IcsExamEvent(
        val exam: ExamItem,
        val startUtc: String,
        val endUtc: String,
        val startDisplay: String,
        val endDisplay: String
    )

    private data class IcsTaskEvent(
        val task: TodoTaskItem,
        val dueDate: LocalDate,
        val nextDate: LocalDate,
        val dueTime: java.time.LocalTime?
    )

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
            putExtra(Intent.EXTRA_SUBJECT, "海屿空间日历 (.ics)")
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

        // UID 跨同步稳定：按语义字段哈希，不依赖每次同步都重新生成的随机 course.id（S3）；
        // D6：UID 语义键不读取 totalWeeks，仅按课程自身周次计算；事件范围仍由下方 safeTotalWeeks 决定展开哪些周。
        val uidBases = buildStableIcsCourseUidBases(snapshot.courses, startMonday)
        snapshot.courses.forEachIndexed { courseIndex, course ->
            // 星期越界（非 1..7）的脏课程不生成事件，避免把日期推到本周之外。
            if (course.dayOfWeek !in IMPORT_MIN_DAY_OF_WEEK..IMPORT_MAX_DAY_OF_WEEK) return@forEachIndexed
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
                    sb.append("UID:${uidBases[courseIndex]}-w${week}@${ICS_UID_DOMAIN}\r\n")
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

        // 考试与未完成 DDL 排在课程之后，课程 VEVENT 的字节、顺序、UID 与 VALARM 完全保持不变。
        // 先筛出真正可渲染的条目再编 UID 序号，脏数据逐项跳过且不影响后续条目/整个导出。
        val examEvents = snapshot.exams.mapNotNull(::prepareExamEvent)
        val examUidBases = buildUniqueUidBases(examEvents.map { examUidSemanticKey(it.exam) })
        examEvents.forEachIndexed { index, event ->
            val exam = event.exam
            val displayName = exam.courseName.trim().ifBlank { "未命名考试" }
            val displayType = exam.examType.trim().ifBlank { "考试" }
            val location = exam.location.trim()
            val seat = exam.seatNumber.trim()
            val campusLabel = exam.campus.trim()
            val descParts = buildList {
                add("考试类型：$displayType")
                if (seat.isNotEmpty()) add("座位号：$seat")
                add("开考时间：${event.startDisplay}")
                add("结束时间：${event.endDisplay}")
                add("地点：${location.ifEmpty { "待定" }}")
                if (campusLabel.isNotEmpty()) add("校区：$campusLabel")
            }
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:${examUidBases[index]}-exam@${ICS_UID_DOMAIN}\r\n")
            sb.append("DTSTAMP:${nowStamp}\r\n")
            sb.append("DTSTART:${event.startUtc}\r\n")
            sb.append("DTEND:${event.endUtc}\r\n")
            sb.append("SUMMARY:${escapeIcs("考试｜$displayName")}\r\n")
            if (location.isNotEmpty()) {
                sb.append("LOCATION:${escapeIcs(location)}\r\n")
            }
            // 考试沿用 App 内既有提醒，不在日历中新增 VALARM，避免双响。
            sb.append("DESCRIPTION:${escapeIcs(descParts.joinToString("\n"))}\r\n")
            sb.append("END:VEVENT\r\n")
        }

        val taskEvents = snapshot.tasks.mapNotNull(::prepareTaskEvent)
        val taskUidBases = buildUniqueUidBases(taskEvents.map(::taskUidSemanticKey))
        taskEvents.forEachIndexed { index, event ->
            val task = event.task
            val title = task.title.trim().ifBlank { "未命名待办" }
            val courseName = task.courseName.trim()
            val descParts = buildList {
                add("截止日期：${event.dueDate}")
                add("截止时间：${event.dueTime?.format(TIME_HH_MM_FORMAT) ?: "全天"}")
                if (courseName.isNotEmpty()) add("所属课程：$courseName")
                if (task.note.isNotBlank()) add("备注：${task.note}")
            }
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:${taskUidBases[index]}-task@${ICS_UID_DOMAIN}\r\n")
            sb.append("DTSTAMP:${nowStamp}\r\n")
            sb.append("DTSTART;VALUE=DATE:${event.dueDate.format(DateTimeFormatter.BASIC_ISO_DATE)}\r\n")
            sb.append("DTEND;VALUE=DATE:${event.nextDate.format(DateTimeFormatter.BASIC_ISO_DATE)}\r\n")
            sb.append("SUMMARY:${escapeIcs("截止｜$title")}\r\n")
            sb.append("DESCRIPTION:${escapeIcs(descParts.joinToString("\n"))}\r\n")
            sb.append("TRANSP:TRANSPARENT\r\n")
            // DDL 的提醒继续由 App 内 DDL 2.0 负责；日历事件只作可见快照，不新增 VALARM。
            sb.append("END:VEVENT\r\n")
        }

        if (sb.indexOf("BEGIN:VEVENT") < 0) return ""
        sb.append("END:VCALENDAR\r\n")
        return foldIcsContent(sb.toString())
    }

    private fun prepareExamEvent(exam: ExamItem): IcsExamEvent? {
        if (exam.isCountdownOnlyExam()) return null
        val parsed = GdouTimeRules.parseExamTimeWindow(exam.examTimeRaw) ?: return null
        return try {
            val date = parsed.first
            val startTime = parsed.second
            val endTime = parsed.third
            // 跨零点结束：复用 GdouTimeRules.examEndDate 单一真值源（保持输出逐字节兼容）。
            val endDate = GdouTimeRules.examEndDate(date, startTime, endTime)
            val startUtc = LocalDateTime.of(date, startTime)
                .atZone(SHANGHAI_ZONE)
                .withZoneSameInstant(ZoneOffset.UTC)
                .format(UTC_FORMAT)
            val endUtc = LocalDateTime.of(endDate, endTime)
                .atZone(SHANGHAI_ZONE)
                .withZoneSameInstant(ZoneOffset.UTC)
                .format(UTC_FORMAT)
            IcsExamEvent(
                exam = exam,
                startUtc = startUtc,
                endUtc = endUtc,
                startDisplay = "${date.format(DateTimeFormatter.ISO_LOCAL_DATE)} ${startTime.format(TIME_HH_MM_FORMAT)}",
                endDisplay = "${endDate.format(DateTimeFormatter.ISO_LOCAL_DATE)} ${endTime.format(TIME_HH_MM_FORMAT)}"
            )
        } catch (_: Exception) {
            // 极端日期导致算术/时区换算越界时仅跳过这一项。
            null
        }
    }

    private fun prepareTaskEvent(task: TodoTaskItem): IcsTaskEvent? {
        if (task.isDone) return null
        val dueDate = parseTaskDueDate(task.dueDate) ?: return null
        val dueTime = if (task.dueTime.isBlank()) null else parseTaskDueTime(task.dueTime) ?: return null
        val nextDate = try {
            dueDate.plusDays(1)
        } catch (_: Exception) {
            return null
        }
        return IcsTaskEvent(task = task, dueDate = dueDate, nextDate = nextDate, dueTime = dueTime)
    }

    /**
     * 考试 UID 的语义输入：只含跨同步稳定的归属与身份字段。
     * 地点/座号/开考时间/时长/校区均可编辑而不改变 UID；id 每次同步都会重生成，绝不参与。
     */
    private fun examUidSemanticKey(exam: ExamItem): String = semanticUidKey(
        "v1",
        "exam",
        exam.academicYear.trim(),
        exam.semester.trim(),
        exam.examType.trim(),
        exam.courseName.trim()
    )

    /** DDL 优先按持久 task.id 识别；空 id 的旧/脏数据用可见字段确定性兜底，不依赖备注。 */
    private fun taskUidSemanticKey(event: IcsTaskEvent): String {
        val id = event.task.id.trim()
        return if (id.isNotEmpty()) {
            semanticUidKey("v1", "task", "id", id)
        } else {
            semanticUidKey(
                "v1",
                "task",
                "fallback",
                event.task.title.trim(),
                event.task.courseName.trim(),
                event.dueDate.toString(),
                event.dueTime?.format(TIME_HH_MM_FORMAT).orEmpty()
            )
        }
    }

    private fun semanticUidKey(vararg parts: String): String =
        parts.joinToString("") { "${it.length}:$it" }

    /**
     * 对每个语义键生成 24 hex 稳定 UID；重复语义按出现序号区分（同课程 UID 的既有做法），
     * 极低概率的哈希前缀碰撞用稳定盐值重算到唯一。最终完整 UID 由调用方追加 -exam/-task 后缀。
     */
    private fun buildUniqueUidBases(semanticKeys: List<String>): List<String> {
        val occurrenceBySemantic = HashMap<String, Int>()
        val usedBases = HashSet<String>()
        return semanticKeys.map { semantic ->
            val occurrence = (occurrenceBySemantic[semantic] ?: 0) + 1
            occurrenceBySemantic[semantic] = occurrence
            val key = "$semantic\u001F#$occurrence"
            var salt = 0
            var base: String
            while (true) {
                val input = if (salt == 0) key else "$key\u001F$salt"
                base = sha256Hex(input).take(ICS_UID_HASH_HEX_LENGTH)
                if (usedBases.add(base)) break
                salt += 1
            }
            base
        }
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

    // 直接写最终结果：首行容量 maxOctets，续行含前导空格故正文容量 maxOctets-1。
    val result = StringBuilder(line.length + (line.length shr 3) + 8)
    var lineOctets = 0
    var firstPhysicalLine = true
    var index = 0

    while (index < line.length) {
        val codePoint = line.codePointAt(index)
        val charCount = Character.charCount(codePoint)
        // 与 JDK 的 UTF-8 编码等长：合法代理对 4 字节；孤立代理项编码为 1 个替换字节 '?'；
        // 其余 BMP 按值域 1/2/3 字节。不创建逐码点 String/ByteArray。
        val octets = when {
            codePoint <= 0x7F -> 1
            codePoint <= 0x7FF -> 2
            codePoint in 0xD800..0xDFFF -> 1
            codePoint <= 0xFFFF -> 3
            else -> 4
        }
        val capacity = if (firstPhysicalLine) maxOctets else maxOctets - 1
        if (lineOctets > 0 && lineOctets + octets > capacity) {
            result.append("\r\n ")
            lineOctets = 0
            firstPhysicalLine = false
        }
        // 直接追加原字符（或合法代理对的两个 char），保持原码点/孤立代理项不变。
        result.append(line, index, index + charCount)
        lineOctets += octets
        index += charCount
    }
    return result.toString()
}

private fun foldIcsContent(content: String): String {
    val withoutTrailingCrlf = content.removeSuffix("\r\n")
    return withoutTrailingCrlf.split("\r\n").joinToString("\r\n") { foldIcsLine(it) } + "\r\n"
}
