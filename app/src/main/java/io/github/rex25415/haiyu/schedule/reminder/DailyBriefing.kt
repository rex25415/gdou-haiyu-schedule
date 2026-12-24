package io.github.rex25415.haiyu.schedule.reminder

import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.effectiveCourseSyncEpochMs
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

const val ACTION_DAILY_BRIEFING = "io.github.rex25415.haiyu.schedule.ACTION_DAILY_BRIEFING"
const val DAILY_BRIEFING_CHANNEL_ID = "haiyu_daily_briefing"
const val DAILY_BRIEFING_NOTIFICATION_ID = 7007

internal const val DAILY_BRIEFING_HOUR = 7
internal const val DAILY_BRIEFING_MINUTE = 0
internal const val DAILY_BRIEFING_MAX_BODY_CHARS = 500
internal const val DAILY_BRIEFING_MAX_COURSES = 4
internal const val DAILY_BRIEFING_MAX_EXAMS = 3
internal const val DAILY_BRIEFING_MAX_DDLS = 3
/** 简报陈旧提示里最多展示的天数；更大的值显示为「999+」，避免异常旧时间戳撑长正文。 */
private const val STALE_DAYS_DISPLAY_CAP = 999L

private val BRIEFING_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

data class DailyBriefing(
    val title: String,
    val body: String
)

private data class BriefingExam(
    val start: LocalTime,
    val exam: ExamItem
)

/**
 * 生成每日课程简报（默认 07:00 推送；时间由 settings.dailyBriefingMinuteOfDay 五档可调）。
 *
 * 纯 JVM 函数：只读取传入的快照与时钟，不访问 Android/系统时钟，方便单测。
 * 内容仅包含本地课表、考试与待办摘要，不包含任何账号、Cookie 或学号字段。
 */
internal fun buildDailyBriefing(
    snapshot: AppDataSnapshot,
    now: LocalDateTime
): DailyBriefing {
    val today = now.toLocalDate()
    val settings = snapshot.settings
    val weekInfo = GdouTimeRules.calculateTermWeekInfo(
        startDateStr = settings.semesterStartDate,
        totalWeeks = settings.totalWeeks,
        today = today
    )
    val dateLabel = "${today.monthValue}月${today.dayOfMonth}日 ${GdouTimeRules.dayOfWeekLabel(today.dayOfWeek.value)}"
    val title = when (weekInfo.phase) {
        TermWeekPhase.BEFORE_TERM -> "今日课程简报 · 未开学 · $dateLabel"
        TermWeekPhase.AFTER_TERM -> "今日课程简报 · 假期中 · $dateLabel"
        TermWeekPhase.IN_TERM -> "今日课程简报 · 第${weekInfo.rawWeek}周 · $dateLabel"
    }
    // 与首页「同步过期保护」复用同一口径（仅 IN_TERM、有真实课程、课表同步时刻>0、严格 >7 天、
    // 非示例、未来时间戳不报）。课表新鲜度取 effectiveCourseSyncEpochMs（旧数据回退 lastSyncEpochMs）：
    // 仅成绩/考试同步只推进总 lastSyncEpochMs，不会把陈旧课表的提示冲掉。
    // 提示放在正文第一行：正文从尾部截断到 500 字，放末尾会被截掉。
    val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val courseSyncEpochMs = effectiveCourseSyncEpochMs(settings)
    val staleSyncDays = AgendaBuilder.daysSinceSync(courseSyncEpochMs, nowMs)
    val hasStaleRealCourses = AgendaBuilder.shouldShowStaleSyncWarning(
        termPhase = weekInfo.phase,
        hasCourses = snapshot.courses.isNotEmpty(),
        lastSyncEpochMs = courseSyncEpochMs,
        nowMs = nowMs,
        isDemoData = settings.demoDataActive
    )
    val lines = mutableListOf<String>()
    if (hasStaleRealCourses) {
        lines += staleBriefingLine(staleSyncDays)
    }

    when (weekInfo.phase) {
        TermWeekPhase.BEFORE_TERM -> {
            lines += "距离开学还有 ${weekInfo.daysUntilStart} 天，今天没有课。"
        }
        TermWeekPhase.AFTER_TERM -> {
            lines += "本学期已结束，今天没有课。"
        }
        TermWeekPhase.IN_TERM -> {
            if (snapshot.courses.isEmpty()) {
                lines += "还没有课表，打开海屿空间同步一次吧。"
            } else {
                val todayCourses = GdouTimeRules.getCoursesForDate(
                    courses = snapshot.courses,
                    startDateStr = settings.semesterStartDate,
                    totalWeeks = settings.totalWeeks,
                    campus = settings.campus,
                    date = today,
                    pinnedKeys = settings.pinnedConflictKeys.toSet()
                ).sortedWith(
                    compareBy<ResolvedScheduledCourse>(
                        { GdouTimeRules.parseLocalTime(it.time.startTime) },
                        { GdouTimeRules.parseLocalTime(it.time.endTime) },
                        { it.course.name },
                        { it.course.startSection }
                    )
                )
                if (todayCourses.isEmpty()) {
                    lines += "第${weekInfo.rawWeek}周 · 今天没有课，好好休息或安排自习吧。"
                } else {
                    lines += "第${weekInfo.rawWeek}周 · 今天有 ${todayCourses.size} 节课"
                    todayCourses.take(DAILY_BRIEFING_MAX_COURSES).forEachIndexed { index, scheduled ->
                        val courseName = inlineText(scheduled.course.name.ifBlank { "未命名课程" }, 20)
                        val location = inlineText(scheduled.course.location.ifBlank { "地点待定" }, 16)
                        lines += "${index + 1}. ${scheduled.time.startTime}-${scheduled.time.endTime} $courseName（$location）"
                    }
                    if (todayCourses.size > DAILY_BRIEFING_MAX_COURSES) {
                        lines += "……等 ${todayCourses.size} 项"
                    }
                }
            }
        }
    }

    if (snapshot.courses.isEmpty() && weekInfo.phase != TermWeekPhase.IN_TERM) {
        lines += "还没有课表，打开海屿空间同步一次吧。"
    }

    val todayExams = snapshot.exams.asSequence()
        .filterNot { it.isCountdownOnlyExam() }
        .mapNotNull { exam ->
            val window = GdouTimeRules.parseExamTimeWindow(exam.examTimeRaw) ?: return@mapNotNull null
            if (window.first != today) null else BriefingExam(window.second, exam)
        }
        .sortedWith(compareBy<BriefingExam>({ it.start }, { it.exam.courseName }))
        .toList()
    if (todayExams.isNotEmpty()) {
        lines += "今日考试：共 ${todayExams.size} 场"
        todayExams.take(DAILY_BRIEFING_MAX_EXAMS).forEachIndexed { index, item ->
            val examName = inlineText(item.exam.courseName.ifBlank { "未命名考试" }, 20)
            val location = buildString {
                append(item.exam.location.ifBlank { "考场待定" })
                if (item.exam.seatNumber.isNotBlank()) append(" · ${item.exam.seatNumber}号座")
            }
            lines += "${index + 1}. ${item.start.format(BRIEFING_TIME_FORMATTER)} $examName（${inlineText(location, 18)}）"
        }
        if (todayExams.size > DAILY_BRIEFING_MAX_EXAMS) {
            lines += "……等 ${todayExams.size} 项"
        }
    }

    val todayDueTasks = snapshot.tasks.filter { task ->
        if (task.isDone) return@filter false
        val due = try {
            LocalDate.parse(task.dueDate.trim())
        } catch (_: Exception) {
            null
        }
        due == today
    }.sortedWith(compareBy({ it.title }, { it.courseName }))
    if (todayDueTasks.isNotEmpty()) {
        val names = todayDueTasks.take(DAILY_BRIEFING_MAX_DDLS).joinToString("、") { task ->
            val title = inlineText(task.title.ifBlank { "未命名作业" }, 16)
            // 与任务列表/议程/DDL 提醒同一解析口径，并规范显示为两位小时 HH:mm（如 8:00 → 08:00）。
            val dueTime = parseTaskDueTime(task.dueTime)?.format(BRIEFING_TIME_FORMATTER)
            if (dueTime != null) "$title($dueTime)" else title
        }
        val more = if (todayDueTasks.size > DAILY_BRIEFING_MAX_DDLS) " 等 ${todayDueTasks.size} 项" else ""
        lines += "今日截止：$names$more"
    }

    val rawBody = lines.joinToString("\n")
    val body = if (rawBody.length <= DAILY_BRIEFING_MAX_BODY_CHARS) {
        rawBody
    } else {
        rawBody.take(DAILY_BRIEFING_MAX_BODY_CHARS - 1).trimEnd() + "…"
    }
    return DailyBriefing(title = title, body = body)
}

/** 简报首行陈旧提示；标题保持原格式不改，避免通知折叠态被长标题挤掉日期/周次。 */
private fun staleBriefingLine(daysSinceSync: Long): String {
    val days = daysSinceSync.coerceAtLeast(0L)
    val label = if (days > STALE_DAYS_DISPLAY_CAP) {
        "$STALE_DAYS_DISPLAY_CAP+"
    } else {
        days.toString()
    }
    return "课表已 $label 天未同步，以下安排可能已变，请打开海屿空间刷新。"
}

/**
 * 计算下一次每日简报触发时刻（毫秒）。
 * 今天 07:00 严格晚于 [nowMs] 才排今天，否则排明天；使用 [zoneId] 处理跨日/跨月/跨年。
 */
internal fun nextDailyBriefingTriggerMs(
    nowMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    hour: Int = DAILY_BRIEFING_HOUR,
    minute: Int = DAILY_BRIEFING_MINUTE
): Long {
    require(hour in 0..23 && minute in 0..59) { "Invalid daily briefing time: $hour:$minute" }
    val now = Instant.ofEpochMilli(nowMs).atZone(zoneId)
    var next = now.toLocalDate().atTime(hour, minute).atZone(zoneId)
    if (!next.isAfter(now)) {
        next = now.toLocalDate().plusDays(1).atTime(hour, minute).atZone(zoneId)
    }
    return next.toInstant().toEpochMilli()
}

private fun inlineText(raw: String, maxChars: Int): String {
    val compact = raw.replace(Regex("\\s+"), " ").trim()
    if (compact.length <= maxChars) return compact
    return compact.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
}
