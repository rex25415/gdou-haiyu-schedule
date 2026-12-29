package io.github.rex25415.haiyu.schedule.widget

import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.OccurrenceState
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.reminder.isCountdownOnlyExam
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 四款桌面小组件中 Today（4×2 今日课表）与 Countdown（4×2 考试与 DDL）的纯渲染模型：
 * 不引用任何 Android/RemoteViews 类型，时刻由调用方注入（只取一次 now），可 JVM 直接单测。
 *
 * 与旧版内联实现的唯一行为差异（本轮有意修复）：
 * - 考试/倒数项不再“开考即消失”：以 `parseExamEndDateTime` 的结束时间为界，进行中保留并显示
 *   「进行中」角标（倒计时里排在最前；Today 页脚由「今日开考」改为「进行中」），结束后才移除。
 * - 所有日期/周次/状态判定共用同一个注入的 `now`，避免跨零点时头部日期与课程状态取到两个时刻。
 * 其余文案、排序、空态与截断规则保持 v3.9.2 原样。
 */

/** 考试/倒数项在某一时刻的阶段；时间文本无法解析时返回 null（该行跳过，保持旧行为）。 */
internal enum class WidgetExamPhase {
    UPCOMING,
    IN_PROGRESS,
    ENDED
}

/**
 * 计算考试阶段：start <= now <= end 为进行中（边界含 end 当刻）；now > end 才算结束；
 * now < start 为待考。无法解析 start/end 时返回 null。
 */
internal fun examPhase(raw: String, now: LocalDateTime): WidgetExamPhase? {
    val start = GdouTimeRules.parseExamStartDateTime(raw) ?: return null
    val end = GdouTimeRules.parseExamEndDateTime(raw) ?: return null
    return when {
        now.isAfter(end) -> WidgetExamPhase.ENDED
        now.isBefore(start) -> WidgetExamPhase.UPCOMING
        else -> WidgetExamPhase.IN_PROGRESS
    }
}

// ---------------------------------------------------------------- Countdown（考试与 DDL 倒计时）

internal data class WidgetCountdownRow(
    val badgeText: String,
    val titleText: String,
    val subText: String
)

internal data class WidgetCountdownModel(
    val totalCount: Int,
    val rows: List<WidgetCountdownRow>,
    /** 当前是否为「示例课表」；true 时头部徽标只显示「示例」，避免桌面把示例 DDL/考试当真实倒计时。 */
    val isDemo: Boolean = false
) {
    /** 头部徽标「共 N 项」——N 是全部已排序行数（含未显示的）；示例态固定「示例」。 */
    val totalLabel: String get() = if (isDemo) DEMO_WIDGET_BADGE else "共 $totalCount 项"

    /** 组件只展示前 3 行。 */
    val visibleRows: List<WidgetCountdownRow> get() = rows.take(COUNTDOWN_VISIBLE_ROWS)
}

private const val COUNTDOWN_VISIBLE_ROWS = 3

/** 示例态统一桌面徽标：只占 2 个字，1.3× 大字号下也不会被挤到完全看不见。 */
internal const val DEMO_WIDGET_BADGE = "示例"

/** 示例态用「示例」替换原有头部/状态徽标；真实数据原样返回。 */
private fun demoAwareBadge(isDemo: Boolean, normal: String): String =
    if (isDemo) DEMO_WIDGET_BADGE else normal

/**
 * 倒计时票根紧迫度判定：供桌面小组件切换黄铜/琥珀紧迫色与松墨常规色。
 * 进行中、今日考/交、明日考/交或已逾期一律视为紧迫；其余（如剩 N 天 / 倒数日今天/明天）保持安静松墨。
 */
internal fun isUrgentCountdownBadge(badgeText: String): Boolean =
    badgeText == "进行中" ||
        badgeText == "今日考" ||
        badgeText == "明天考" ||
        badgeText == "今天交" ||
        badgeText == "明天交" ||
        badgeText.startsWith("逾期")

private data class SortableCountdownRow(
    val isPinned: Boolean,
    val isInProgress: Boolean,
    val sortDays: Long,
    val row: WidgetCountdownRow
)

/**
 * 构建倒计时模型：近期考试（不含已结束；进行中保留）+ 未完成且带截止日的 DDL。
 * 放假/纪念日倒数日（`isCountdownOnlyExam()`）仍作为倒数行展示、参与既有排序与总数，
 * 但角标使用「今天/明天/剩N天」的倒数语义，不套用「今日考/明天考/进行中」等考试文案。
 * 排序：置顶最前 → 进行中的考试紧随其后（即便存在负数的逾期 DDL，正在进行的考试也排最前）→
 * 其余按 sortDays 升序（逾期 DDL 为负数、在非进行中项中靠前，是既有口径，本轮不改）。
 */
internal fun buildCountdownWidgetModel(
    snapshot: AppDataSnapshot,
    now: LocalDateTime
): WidgetCountdownModel {
    val today = now.toLocalDate()
    val items = mutableListOf<SortableCountdownRow>()

    // 1. 近期考试 / 置顶倒数日
    snapshot.exams.forEach { ex ->
        val phase = examPhase(ex.examTimeRaw, now) ?: return@forEach
        if (phase == WidgetExamPhase.ENDED) return@forEach
        val start = GdouTimeRules.parseExamStartDateTime(ex.examTimeRaw) ?: return@forEach
        val days = ChronoUnit.DAYS.between(today, start.toLocalDate())
        val isCountdown = ex.isCountdownOnlyExam()
        val badge = when {
            isCountdown -> when {
                phase == WidgetExamPhase.IN_PROGRESS || days <= 0L -> "今天"
                days == 1L -> "明天"
                else -> "剩${days}天"
            }
            phase == WidgetExamPhase.IN_PROGRESS -> "进行中"
            days <= 0L -> "今日考"
            days == 1L -> "明天考"
            else -> "剩${days}天"
        }
        val sub = buildString {
            append(ex.examTimeRaw.ifBlank { start.toLocalDate().toString() })
            if (ex.location.isNotBlank()) append(" · ${ex.location}")
            if (ex.seatNumber.isNotBlank()) append(" ${ex.seatNumber}座")
        }
        val typeTag = when {
            ex.isPinned -> "置顶"
            isCountdown -> "倒数"
            else -> "考试"
        }
        items.add(
            SortableCountdownRow(
                isPinned = ex.isPinned,
                isInProgress = phase == WidgetExamPhase.IN_PROGRESS,
                sortDays = if (phase == WidgetExamPhase.IN_PROGRESS) 0L else days,
                row = WidgetCountdownRow(
                    badgeText = badge,
                    titleText = "$typeTag｜${ex.courseName}",
                    subText = sub
                )
            )
        )
    }

    // 2. 待办 DDL（未完成且有截止日）
    snapshot.tasks.filter { !it.isDone && it.dueDate.isNotBlank() }.forEach { t ->
        val due = try {
            LocalDate.parse(t.dueDate.trim())
        } catch (_: Exception) {
            null
        } ?: return@forEach
        val days = ChronoUnit.DAYS.between(today, due)
        val badge = when {
            days < 0L -> "逾期${-days}天"
            days == 0L -> "今天交"
            days == 1L -> "明天交"
            else -> "剩${days}天"
        }
        val sub = buildString {
            if (t.courseName.isNotBlank()) append("${t.courseName} · ")
            append("截止 ${t.dueDate}")
        }
        items.add(
            SortableCountdownRow(
                isPinned = false,
                isInProgress = false,
                sortDays = days,
                row = WidgetCountdownRow(
                    badgeText = badge,
                    titleText = "DDL｜${t.title}",
                    subText = sub
                )
            )
        )
    }

    // 置顶最前 → 进行中的考试紧随其后（即便存在负数的逾期 DDL，正在进行的考试也应排最前）
    // → 其余按 sortDays 升序（逾期负数为既有口径，本轮不改；同值保持输入顺序）。
    val sorted = items.sortedWith(
        compareByDescending<SortableCountdownRow> { it.isPinned }
            .thenByDescending { it.isInProgress }
            .thenBy { it.sortDays }
    )
    return WidgetCountdownModel(
        totalCount = sorted.size,
        rows = sorted.map { it.row },
        isDemo = snapshot.settings.demoDataActive
    )
}

// ---------------------------------------------------------------- Today（4×2 今日课表）

internal data class WidgetTodayRow(
    val startTime: String,
    val endTime: String,
    val titleText: String,
    val subText: String
)

internal data class WidgetTodayModel(
    val headerTitle: String,
    val weekBadge: String,
    /** 非 null 时显示空态文案（此时 rows 必为空）。 */
    val emptyText: String?,
    /** 完整待渲染行（可能多于 4 行，组件只展示前 4 行并在 footerText 提示剩余）。 */
    val rows: List<WidgetTodayRow>,
    /** 底部提示条：更多课程 / 近期考试 / null=隐藏。 */
    val footerText: String?
) {
    val visibleRows: List<WidgetTodayRow> get() = rows.take(TODAY_VISIBLE_ROWS)
}

private const val TODAY_VISIBLE_ROWS = 4
/** Today 页脚「近期考试」只提示 14 天内（含进行中）的最近一场。 */
private const val TODAY_NEXT_EXAM_WINDOW_DAYS = 14L

/**
 * 构建今日课表模型：
 * - 未同步（courses 为空）→「待同步」空态；
 * - 开学前/学期结束 → 假期空态；
 * - 学期中：今日未结束课程（按状态带 ●/✓ 前缀）→ 今日无剩余则「明日预告」→ 今明皆无则空态；
 * - 行数 > 4 时 footer 显示「还有 N 节课」；1–4 行时 footer 显示 14 天内最近一场考试（进行中→「进行中」）。
 */
internal fun buildTodayWidgetModel(
    snapshot: AppDataSnapshot,
    now: LocalDateTime
): WidgetTodayModel {
    val settings = snapshot.settings
    val isDemo = settings.demoDataActive
    val today = now.toLocalDate()
    val weekInfo = GdouTimeRules.calculateTermWeekInfo(
        startDateStr = settings.semesterStartDate,
        totalWeeks = settings.totalWeeks,
        today = today
    )
    val dowLabel = GdouTimeRules.dayOfWeekLabel(today.dayOfWeek.value)
    val dateFmt = DateTimeFormatter.ofPattern("M/d")
    val dateStr = today.format(dateFmt)
    val baseHeader = "海屿空间 · $dateStr $dowLabel"

    if (snapshot.courses.isEmpty()) {
        return WidgetTodayModel(
            headerTitle = baseHeader,
            weekBadge = demoAwareBadge(isDemo, "待同步"),
            emptyText = "尚未同步课表，点此进入教务一键导入~",
            rows = emptyList(),
            footerText = null
        )
    }

    if (weekInfo.phase != TermWeekPhase.IN_TERM) {
        val badge = if (weekInfo.phase == TermWeekPhase.BEFORE_TERM) "未开学" else "假期中"
        val msg = if (weekInfo.phase == TermWeekPhase.BEFORE_TERM) {
            "距离开学还有 ${weekInfo.daysUntilStart} 天，提前规划好新学期吧~"
        } else {
            "本学期已结束，祝你在假期里轻松充电~"
        }
        return WidgetTodayModel(
            headerTitle = baseHeader,
            weekBadge = demoAwareBadge(isDemo, badge),
            emptyText = msg,
            rows = emptyList(),
            footerText = null
        )
    }

    val pinnedSet = settings.pinnedConflictKeys.toSet()
    val todayCourses = GdouTimeRules.getTodayCoursesWithStatus(
        courses = snapshot.courses,
        startDateStr = settings.semesterStartDate,
        totalWeeks = settings.totalWeeks,
        campus = settings.campus,
        now = now,
        pinnedKeys = pinnedSet
    )
    val remainingToday = todayCourses.filter { it.state != OccurrenceState.FINISHED }
    val tomorrow = today.plusDays(1)
    val tomorrowCourses = if (remainingToday.isEmpty()) {
        GdouTimeRules.getCoursesForDate(
            courses = snapshot.courses,
            startDateStr = settings.semesterStartDate,
            totalWeeks = settings.totalWeeks,
            campus = settings.campus,
            date = tomorrow,
            pinnedKeys = pinnedSet
        )
    } else {
        emptyList()
    }

    val headerTitle: String
    val weekBadge: String
    val rows: List<WidgetTodayRow>

    when {
        remainingToday.isNotEmpty() -> {
            headerTitle = baseHeader
            weekBadge = demoAwareBadge(isDemo, "第${weekInfo.rawWeek}周")
            val src = if (todayCourses.size > TODAY_VISIBLE_ROWS) remainingToday else todayCourses
            rows = src.map { item ->
                val prefix = when (item.state) {
                    OccurrenceState.ONGOING -> "● "
                    OccurrenceState.FINISHED -> "✓ "
                    OccurrenceState.UPCOMING -> ""
                }
                WidgetTodayRow(
                    startTime = item.time.startTime,
                    endTime = item.time.endTime,
                    titleText = "$prefix${item.course.name}",
                    subText = todayRowSubText(item.course.location, item.course.teacher, item.time.isSpecialStaggered)
                )
            }
        }
        tomorrowCourses.isNotEmpty() -> {
            val tmrDate = tomorrow.format(dateFmt)
            val tmrDow = GdouTimeRules.dayOfWeekLabel(tomorrow.dayOfWeek.value)
            headerTitle = "明日预告 · $tmrDate $tmrDow"
            weekBadge = demoAwareBadge(isDemo, "明日早课")
            rows = tomorrowCourses.map { item ->
                WidgetTodayRow(
                    startTime = item.time.startTime,
                    endTime = item.time.endTime,
                    titleText = item.course.name,
                    subText = todayRowSubText(item.course.location, item.course.teacher, item.time.isSpecialStaggered)
                )
            }
        }
        else -> {
            headerTitle = baseHeader
            weekBadge = demoAwareBadge(isDemo, "第${weekInfo.rawWeek}周")
            rows = emptyList()
        }
    }

    if (rows.isEmpty()) {
        val emptyText = if (todayCourses.isEmpty()) {
            "今天与明天都没有课，在${settings.campus.label}好好放松一下~"
        } else {
            "今日 ${todayCourses.size} 节课已全部上完，明天也无课~"
        }
        return WidgetTodayModel(
            headerTitle = headerTitle,
            weekBadge = weekBadge,
            emptyText = emptyText,
            rows = emptyList(),
            footerText = null
        )
    }

    val footerText = if (rows.size > TODAY_VISIBLE_ROWS) {
        "还有 ${rows.size - TODAY_VISIBLE_ROWS} 节课，点击查看全部 →"
    } else {
        nextExamFooter(snapshot = snapshot, today = today, now = now)
    }
    return WidgetTodayModel(
        headerTitle = headerTitle,
        weekBadge = weekBadge,
        emptyText = null,
        rows = rows,
        footerText = footerText
    )
}

private fun todayRowSubText(location: String, teacher: String, staggered: Boolean): String = buildString {
    append(location.ifBlank { "地点待定" })
    if (teacher.isNotBlank()) append(" · ${teacher}")
    if (staggered) append(" 错峰")
}

/**
 * Today 页脚「近期考试」：取最近一场未结束的真实考试（含进行中，按开始时间取最早；跳过已结束与倒数日），
 * 进行中标「进行中」，待考当天标「今日开考」，1–14 天标「剩N天」，超过 14 天或没有则返回 null。
 */
private fun nextExamFooter(
    snapshot: AppDataSnapshot,
    today: LocalDate,
    now: LocalDateTime
): String? {
    val next = snapshot.exams.mapNotNull { ex ->
        // 放假/纪念日倒数日不是考试：既不进页脚，也不能挤掉更远的真实考试。
        if (ex.isCountdownOnlyExam()) return@mapNotNull null
        val phase = examPhase(ex.examTimeRaw, now) ?: return@mapNotNull null
        if (phase == WidgetExamPhase.ENDED) return@mapNotNull null
        val start = GdouTimeRules.parseExamStartDateTime(ex.examTimeRaw) ?: return@mapNotNull null
        Triple(ex, start, phase)
    }.minByOrNull { it.second } ?: return null

    val exam = next.first
    val start = next.second
    val phase = next.third
    val daysLeft = ChronoUnit.DAYS.between(today, start.toLocalDate())
    if (daysLeft > TODAY_NEXT_EXAM_WINDOW_DAYS) return null
    val tag = when {
        phase == WidgetExamPhase.IN_PROGRESS -> "进行中"
        daysLeft <= 0L -> "今日开考"
        else -> "剩${daysLeft}天"
    }
    return "近期考试：${exam.courseName}（$tag）"
}

// ---------------------------------------------------------------- 小组件定时刷新

/**
 * 下一次小组件定时刷新时刻（纯函数，供 [io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler.scheduleMidnightWidgetRefresh] 使用）：
 * 在以下候选中取最早且严格晚于 `now` 的时刻，全部不晚于次日 00:05 兜底：
 * - 今日课程（仅学期中）每节的 `startTime` 与 `endTime + 1min`；
 * - 今日真实考试（跳过放假/纪念日倒数日）的 `start` 与 `end + 1min`。
 * 已结束的考试/课程候选因不晚于 `now` 自动忽略；明日考试与跨零点的结束候选不纳入今日窗口，
 * 由次日 00:05 兜底刷新。解析失败的课程/考试项跳过，不抛异常。
 */
internal fun nextWidgetRefreshAt(snapshot: AppDataSnapshot, now: LocalDateTime): LocalDateTime {
    val today = now.toLocalDate()
    val nextMidnight = today.plusDays(1).atTime(0, 5)
    var nextTransition: LocalDateTime = nextMidnight

    val settings = snapshot.settings
    try {
        val todayCourses = GdouTimeRules.getTodayCoursesWithStatus(
            courses = snapshot.courses,
            startDateStr = settings.semesterStartDate,
            totalWeeks = settings.totalWeeks,
            campus = settings.campus,
            now = now,
            pinnedKeys = settings.pinnedConflictKeys.toSet()
        )
        for (occ in todayCourses) {
            val st = LocalDateTime.of(today, GdouTimeRules.parseLocalTime(occ.time.startTime))
            val et = LocalDateTime.of(today, GdouTimeRules.parseLocalTime(occ.time.endTime)).plusMinutes(1)
            if (st.isAfter(now) && st.isBefore(nextTransition)) nextTransition = st
            if (et.isAfter(now) && et.isBefore(nextTransition)) nextTransition = et
        }
    } catch (_: Exception) {
    }

    for (ex in snapshot.exams) {
        if (ex.isCountdownOnlyExam()) continue
        val start = GdouTimeRules.parseExamStartDateTime(ex.examTimeRaw) ?: continue
        val endTrigger = GdouTimeRules.parseExamEndDateTime(ex.examTimeRaw)?.plusMinutes(1) ?: continue
        if (start.toLocalDate() == today && start.isAfter(now) && start.isBefore(nextTransition)) {
            nextTransition = start
        }
        if (endTrigger.toLocalDate() == today && endTrigger.isAfter(now) && endTrigger.isBefore(nextTransition)) {
            nextTransition = endTrigger
        }
    }
    return nextTransition
}
