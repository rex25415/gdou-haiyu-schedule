package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.reminder.isCountdownOnlyExam
import java.time.LocalDate
import java.util.Locale

/** 议程项类型：课程、考试、待办 DDL。 */
enum class AgendaKind(val label: String) {
    COURSE("课程"),
    EXAM("考试"),
    TASK("DDL")
}

/**
 * 统一议程中的一条日程。
 *
 * - [startMinute]/[endMinute] 是当天 0 点起的分钟数；无具体时间的 DDL 为 null。
 * - [timeText] 是可直接展示的时间文案（如 "08:10-09:45" 或 "全天"）。
 * - [isAllDay] 当前等价于无具体时间的 DDL，UI 应把它排在当天末尾。
 * - [isPast] 仅在传入 [AgendaBuilder.buildAgenda] 的 nowMinutes 且日期为今天时标记，
 *   用于弱化已经结束的课程/考试；不会把当天项目从议程中删掉。
 * - [isOverdue] 为未来扩展预留；当前 7 天视图只收今天及以后到期的未完成 DDL，
 *   逾期 DDL 不进入未来视图（仍保留课表首页的逾期提醒）。
 */
data class AgendaItem(
    val id: String,
    val date: LocalDate,
    val kind: AgendaKind,
    val title: String,
    val courseName: String = "",
    val location: String = "",
    val subtitle: String = "",
    val startMinute: Int? = null,
    val endMinute: Int? = null,
    val timeText: String = "",
    val isAllDay: Boolean = false,
    val isPast: Boolean = false,
    val isOverdue: Boolean = false
)

/** 某一天的分组议程；[items] 已按时间排序，无具体时间的 DDL 在当天末尾稳定排列。 */
data class AgendaDay(
    val date: LocalDate,
    val label: String,
    val items: List<AgendaItem>
) {
    val timedItems: List<AgendaItem> get() = items.filter { !it.isAllDay }
    val allDayItems: List<AgendaItem> get() = items.filter { it.isAllDay }
    val hasItems: Boolean get() = items.isNotEmpty()
}

/**
 * 纯函数构建「今天/未来 7 天」统一议程：课程 + 考试 + 未完成 DDL。
 *
 * 课程复用 [GdouTimeRules.getCoursesForDate]，因此天然支持：
 * - 学期起止/周次/星期过滤、跨周日期；
 * - 单周调课与调休后已经落入 snapshot.courses 的 effective 副本；
 * - 校区错峰作息下的自定义时间。
 *
 * 不读系统时钟；today / nowMinutes 全部由调用方注入，便于 JVM 单测。
 */
object AgendaBuilder {
    /** 议程覆盖的自然日数量：今天 + 之后 6 天。 */
    const val WINDOW_DAYS = 7

    /** 同步过期保护阈值：超过 7 天视为陈旧。 */
    const val STALE_THRESHOLD_DAYS = 7L
    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L

    fun buildAgenda(
        snapshot: AppDataSnapshot,
        today: LocalDate,
        nowMinutes: Int? = null
    ): List<AgendaDay> {
        val settings = snapshot.settings
        val totalWeeks = settings.totalWeeks.coerceIn(1, 30)
        val pinnedKeys = settings.pinnedConflictKeys.toSet()
        val dates = (0 until WINDOW_DAYS).map { today.plusDays(it.toLong()) }

        return dates.map { date ->
            val items = mutableListOf<AgendaItem>()
            appendCourses(items, snapshot, settings.semesterStartDate, totalWeeks, pinnedKeys, date, today, nowMinutes)
            appendExams(items, snapshot.exams, date, today, nowMinutes)
            appendTasks(items, snapshot, date)
            // sortedBy 是稳定排序：同开始时间保持 append 顺序（课程 → 考试 → 全部 DDL 在末尾）；
            // 无具体时间的 DDL 统一排在当天所有定时项之后。
            AgendaDay(
                date = date,
                label = agendaDayLabel(date, today),
                items = items.sortedBy { it.startMinute ?: Int.MAX_VALUE }
            )
        }
    }

    /** 距上次同步经过的完整自然日数；未来时间/未记录返回 0，绝不出现负数。 */
    fun daysSinceSync(lastSyncEpochMs: Long, nowMs: Long): Long {
        if (lastSyncEpochMs <= 0L || nowMs <= lastSyncEpochMs) return 0L
        return (nowMs - lastSyncEpochMs) / MILLIS_PER_DAY
    }

    /**
     * 是否显示「同步陈旧」提示：
     * - 仅在学期进行中（寒暑假/未开学不打扰）；
     * - 必须已有真实课程数据；
     * - 必须有可信的 lastSyncEpochMs（旧版数据为 0 时不瞎猜）；
     * - 示例课表（`demoDataActive=true`）不是真实教务数据，不能对用户报「数据已 N 天未同步」；
     * - 距上次同步严格超过 [STALE_THRESHOLD_DAYS] 天；未来时间戳安全不提示。
     */
    fun shouldShowStaleSyncWarning(
        termPhase: TermWeekPhase,
        hasCourses: Boolean,
        lastSyncEpochMs: Long,
        nowMs: Long,
        isDemoData: Boolean = false
    ): Boolean {
        if (isDemoData) return false
        if (termPhase != TermWeekPhase.IN_TERM || !hasCourses || lastSyncEpochMs <= 0L) return false
        if (nowMs <= lastSyncEpochMs) return false
        return nowMs - lastSyncEpochMs > STALE_THRESHOLD_DAYS * MILLIS_PER_DAY
    }

    private fun appendCourses(
        out: MutableList<AgendaItem>,
        snapshot: AppDataSnapshot,
        semesterStartDate: String,
        totalWeeks: Int,
        pinnedKeys: Set<String>,
        date: LocalDate,
        today: LocalDate,
        nowMinutes: Int?
    ) {
        val scheduled = GdouTimeRules.getCoursesForDate(
            courses = snapshot.courses,
            startDateStr = semesterStartDate,
            totalWeeks = totalWeeks,
            campus = snapshot.settings.campus,
            date = date,
            pinnedKeys = pinnedKeys
        )
        for (entry in scheduled) {
            val course = entry.course
            val startMinute = GdouTimeRules.parseLocalTime(entry.time.startTime).let { it.hour * 60 + it.minute }
            val endMinute = GdouTimeRules.parseLocalTime(entry.time.endTime).let { it.hour * 60 + it.minute }
            out += AgendaItem(
                id = course.id,
                date = date,
                kind = AgendaKind.COURSE,
                title = course.name.ifBlank { "未命名课程" },
                courseName = course.name,
                location = course.location,
                subtitle = course.teacher,
                startMinute = startMinute,
                endMinute = endMinute,
                timeText = "${entry.time.startTime}-${entry.time.endTime}",
                isPast = isPastToday(date, today, nowMinutes, endMinute)
            )
        }
    }

    private fun appendExams(
        out: MutableList<AgendaItem>,
        exams: List<ExamItem>,
        date: LocalDate,
        today: LocalDate,
        nowMinutes: Int?
    ) {
        for (exam in exams) {
            if (exam.isCountdownOnlyExam()) continue
            val window = GdouTimeRules.parseExamTimeWindow(exam.examTimeRaw) ?: continue
            if (window.first != date) continue
            val startMinute = window.second.hour * 60 + window.second.minute
            val rawEndMinute = window.third.hour * 60 + window.third.minute
            // 跨零点考试结束时刻折算到当日 1440+ 分钟，避免误判已结束；展示文本仍保持 HH:mm-HH:mm。
            val endMinute = if (GdouTimeRules.examEndDate(window.first, window.second, window.third).isAfter(window.first)) {
                rawEndMinute + 24 * 60
            } else {
                rawEndMinute
            }
            val extra = buildList {
                if (exam.seatNumber.isNotBlank()) add("${exam.seatNumber.trim()}号座")
                val type = exam.examType.trim()
                if (type.isNotBlank() && type != "期末考试") add(type)
            }.joinToString(" · ")
            out += AgendaItem(
                id = exam.id,
                date = date,
                kind = AgendaKind.EXAM,
                title = exam.courseName.ifBlank { "未命名考试" },
                courseName = exam.courseName,
                location = exam.location,
                subtitle = extra,
                startMinute = startMinute,
                endMinute = endMinute,
                timeText = formatMinuteRange(startMinute, rawEndMinute),
                isPast = isPastToday(date, today, nowMinutes, endMinute)
            )
        }
    }

    private fun appendTasks(
        out: MutableList<AgendaItem>,
        snapshot: AppDataSnapshot,
        date: LocalDate
    ) {
        for (task in snapshot.tasks) {
            if (task.isDone) continue
            val dueDate = parseTaskDueDate(task.dueDate) ?: continue
            // 当前只构建「今天及未来」视图；逾期未完成 DDL 不混入，首页已有逾期提醒。
            if (dueDate != date) continue
            val extra = buildList {
                if (task.courseName.isNotBlank()) add(task.courseName.trim())
                if (task.note.isNotBlank()) add(task.note.trim())
            }.joinToString(" · ")
            val dueMinute = parseDueTimeMinutes(task.dueTime)
            out += AgendaItem(
                id = task.id,
                date = date,
                kind = AgendaKind.TASK,
                title = task.title.ifBlank { "未命名待办" },
                courseName = task.courseName,
                location = "",
                subtitle = extra,
                startMinute = dueMinute,
                endMinute = dueMinute,
                timeText = if (dueMinute != null) {
                    String.format(java.util.Locale.US, "%02d:%02d", dueMinute / 60, dueMinute % 60)
                } else "全天",
                isAllDay = dueMinute == null,
                isOverdue = false
            )
        }
    }

    private fun agendaDayLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        else -> GdouTimeRules.dayOfWeekLabel(date.dayOfWeek.value)
    }

    private fun isPastToday(
        date: LocalDate,
        today: LocalDate,
        nowMinutes: Int?,
        endMinute: Int?
    ): Boolean = date == today && nowMinutes != null && endMinute != null && endMinute <= nowMinutes

    private fun formatMinuteRange(startMinute: Int, endMinute: Int): String =
        String.format(
            Locale.US,
            "%02d:%02d-%02d:%02d",
            startMinute / 60,
            startMinute % 60,
            endMinute / 60,
            endMinute % 60
        )

    /**
     * P-09：将议程格式化为适合分享/复制的纯文本（课程 + 考试 + 未完成 DDL）。
     * - [todayOnly] 为 true 时仅输出「今天」（若列表中无今天标签则回退首日）；
     * - 无安排的日期自动跳过；目标范围内全空时返回空串。
     */
    fun formatAgendaAsText(
        days: List<AgendaDay>,
        todayOnly: Boolean = false
    ): String {
        if (days.isEmpty()) return ""
        val targetDays = if (todayOnly) {
            listOfNotNull(days.firstOrNull { it.label == "今天" } ?: days.firstOrNull())
        } else {
            days
        }
        val nonEmptyDays = targetDays.filter { it.hasItems }
        if (nonEmptyDays.isEmpty()) return ""

        val header = if (todayOnly) "【海屿空间】今日议程" else "【海屿空间】近期议程"
        return buildString {
            appendLine(header)
            nonEmptyDays.forEach { day ->
                val datePart = "${day.date.monthValue}月${day.date.dayOfMonth}日"
                val dayTitle = if (day.label.isNotBlank()) "${day.label}（$datePart）" else datePart
                appendLine(dayTitle)
                day.items.forEach { item ->
                    val timePart = item.timeText.ifBlank { if (item.isAllDay) "全天" else "" }
                    append("  • [").append(item.kind.label).append("] ")
                    if (timePart.isNotEmpty()) {
                        append(timePart).append(' ')
                    }
                    append(item.title)
                    val location = item.location.trim()
                    if (location.isNotEmpty()) {
                        append(" @ ").append(location)
                    }
                    val subtitle = item.subtitle.trim()
                    if (subtitle.isNotEmpty()) {
                        append("（").append(subtitle).append('）')
                    }
                    appendLine()
                }
            }
        }.trim()
    }

    /** 与任务列表/DDL 提醒/每日简报共用 [parseTaskDueTime] 唯一口径（`H:mm` 与 `HH:mm` 等价）。 */
    private fun parseDueTimeMinutes(raw: String): Int? =
        parseTaskDueTime(raw)?.let { it.hour * 60 + it.minute }
}
