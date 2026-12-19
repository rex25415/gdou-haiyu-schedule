package io.github.rex25415.haiyu.schedule.ui.screens

import io.github.rex25415.haiyu.schedule.data.CourseOccurrenceStatus
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.OccurrenceState
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.CourseItem

/**
 * 课表首页 / 周选择 / 预告区的纯展示逻辑。
 *
 * 这里只做「已有数据 -> 文案 / 可点击目标」的决策，不读写系统时间、不持有状态，
 * 便于在 JVM 单测里覆盖边界（周一、跨周、空周、假期、超长标题等）。
 * 真正的排课 / 当前节次 / 冲突判断仍全部复用 [GdouTimeRules] 与现有数据层。
 */

// ---------------------------------------------------------------------------
// 顶部学期进度
// ---------------------------------------------------------------------------

internal fun termProgressFraction(
    phase: TermWeekPhase,
    currentWeek: Int,
    totalWeeks: Int
): Float {
    val safeTotal = totalWeeks.coerceAtLeast(1)
    return when (phase) {
        TermWeekPhase.BEFORE_TERM -> 0f
        TermWeekPhase.AFTER_TERM -> 1f
        TermWeekPhase.IN_TERM -> (currentWeek.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    }
}

internal fun termProgressLabel(
    phase: TermWeekPhase,
    progressFraction: Float,
    remainingWeeks: Int,
    daysUntilStart: Long
): String {
    val percent = (progressFraction.coerceIn(0f, 1f) * 100f).toInt()
    return when (phase) {
        TermWeekPhase.BEFORE_TERM -> "尚未开学 · 距第 1 周还有 $daysUntilStart 天"
        TermWeekPhase.AFTER_TERM -> "本学期已结课 · 假期愉快"
        TermWeekPhase.IN_TERM -> "本学期进度 $percent% · 距结课还有 ${remainingWeeks.coerceAtLeast(0)} 周"
    }
}

/**
 * 顶部副标题：标题已经大字显示「第 X 周」，副标题不再重复同一周次。
 * - 当前周：学年 · 共 Y 周（进度总量只说一次）；
 * - 预览其他周：当前第 Y 周 · 预览中，右侧胶囊「回本周」不再重复写具体周次。
 */
internal fun headerTermSubtitle(
    selectedWeek: Int,
    actualCurrentWeek: Int,
    totalWeeks: Int,
    academicYearLabel: String
): String {
    val safeTotal = totalWeeks.coerceAtLeast(1)
    return if (selectedWeek == actualCurrentWeek) {
        "$academicYearLabel · 共 $safeTotal 周"
    } else {
        "当前第 $actualCurrentWeek 周 · 预览中"
    }
}

// ---------------------------------------------------------------------------
// 快速切换周弹窗
// ---------------------------------------------------------------------------

internal fun weekCellSubLabel(
    isNow: Boolean,
    weekExamCount: Int,
    weekCourseCount: Int
): String {
    val hasExam = weekExamCount > 0
    return when {
        isNow && hasExam -> "本周·${weekExamCount}考"
        isNow -> "本周"
        hasExam && weekCourseCount > 0 -> "${weekCourseCount}门·${weekExamCount}考"
        hasExam -> "${weekExamCount}场考"
        weekCourseCount > 0 -> "${weekCourseCount}门"
        else -> "无课"
    }
}

internal fun weekCellContentDescription(
    week: Int,
    isSelected: Boolean,
    isNow: Boolean,
    weekExamCount: Int,
    weekCourseCount: Int
): String = buildString {
    append("第 $week 周")
    if (isNow) append("，本周")
    if (isSelected) append("，已选中")
    if (weekCourseCount > 0) {
        append("，$weekCourseCount 门课")
    } else if (weekExamCount == 0) {
        append("，无课")
    }
    if (weekExamCount > 0) append("，$weekExamCount 场考试")
}

// ---------------------------------------------------------------------------
// 首页状态胶囊（调课动态 / 整周实践 / 考试 / 时间冲突 / DDL）
// ---------------------------------------------------------------------------

/**
 * 整周实践入口不再把课程名硬截成 5 个字。入口只负责「有几项」，
 * 完整课程名在实践列表弹窗与无障碍描述里可发现，因此任何字号/长度都不会出现残缺省略号。
 */
internal fun practiceChipLabel(count: Int): String =
    "整周实践 · ${count.coerceAtLeast(0)} 项"

internal fun practiceChipContentDescription(names: List<String>): String {
    if (names.isEmpty()) return "整周实践，点击查看实践课程列表"
    val joined = names.joinToString("、")
    return "整周实践 ${names.size} 项：$joined，点击查看实践课程列表"
}

internal fun conflictChipLabel(count: Int): String =
    "${count.coerceAtLeast(0)} 处时间冲突"

internal fun formatDueTag(daysLeft: Long): String = when {
    daysLeft < 0L -> "逾期${-daysLeft}天"
    daysLeft == 0L -> "今天截止"
    daysLeft == 1L -> "明天截止"
    else -> "${daysLeft}天后"
}

internal fun shortenTaskTitle(raw: String, maxChars: Int = 10): String {
    val trimmed = raw.trim()
    if (maxChars <= 1) return trimmed.take(maxChars.coerceAtLeast(0))
    return if (trimmed.length > maxChars) {
        trimmed.take(maxChars - 1).trimEnd('（', '(', '【', '[', ' ', '·') + "…"
    } else {
        trimmed
    }
}

internal fun ddlChipLabel(title: String, daysLeft: Long, extraCount: Int): String = buildString {
    append("DDL ${shortenTaskTitle(title)} · ${formatDueTag(daysLeft)}")
    if (extraCount > 0) append(" +$extraCount")
}

internal fun ddlChipContentDescription(
    title: String,
    daysLeft: Long,
    totalUrgentCount: Int
): String = buildString {
    append("待办截止提醒：${title.trim().ifBlank { "未命名待办" }}，${formatDueTag(daysLeft)}")
    if (totalUrgentCount > 1) append("，另有 ${totalUrgentCount - 1} 项即将截止")
    append("。点击查看待办")
}

// ---------------------------------------------------------------------------
// 考试倒计时文案
// ---------------------------------------------------------------------------

internal fun examBadgeLabel(daysLeft: Long): String = when {
    daysLeft < 0L -> "已考完"
    daysLeft == 0L -> "今天"
    daysLeft == 1L -> "明天"
    else -> "${daysLeft}天后"
}

internal fun examCountdownLabel(daysLeft: Long): String = when {
    daysLeft < 0L -> "已考完"
    daysLeft == 0L -> "就在今天 · 加油！"
    daysLeft == 1L -> "明天开考 · 记得带证"
    else -> "距开考还有 $daysLeft 天"
}

/** 课程详情里的教学班号：去掉教务返回的「(2024-2025-1)-」前缀，仅用于展示。 */
internal fun compactClassGroupLabel(raw: String): String = raw
    .replace(Regex("""^[（(]\d{4}-\d{4}-\d[)）]-?"""), "")
    .trim()
    .ifBlank { raw }

// ---------------------------------------------------------------------------
// 今日首节 Hero 卡
// ---------------------------------------------------------------------------

internal enum class ScheduleHeroKind {
    /** 今天有正在上的课或今天稍后还有课。 */
    ACTIVE,

    /** 今天没有剩余课程，展示明天首节。 */
    TOMORROW_FIRST,

    /** 今明都没有课（或处于开学前 / 结课后）。 */
    IDLE
}

internal data class ScheduleHeroState(
    val kind: ScheduleHeroKind,
    val badge: String,
    val title: String,
    val timeText: String,
    val locationText: String,
    val conflictCount: Int = 0,
    val isStaggered: Boolean = false,
    val isOngoing: Boolean = false,
    val clickDayOfWeek: Int = 0,
    val clickCourses: List<CourseItem> = emptyList(),
    val accessibilityLabel: String = ""
) {
    val clickable: Boolean
        get() = kind != ScheduleHeroKind.IDLE && clickCourses.isNotEmpty()
    val isConflictClick: Boolean
        get() = conflictCount > 1
}

internal fun formatMinutesCompact(minutes: Long): String {
    val safe = minutes.coerceAtLeast(0L)
    val hours = safe / 60
    val rest = safe % 60
    return if (hours > 0) "${hours}h${rest}m" else "${rest}m"
}

/**
 * 与旧横幅完全一致的选课规则（正在上课优先 -> 下一节所在重叠组 -> 明天首节所在重叠组），
 * 只把文案与可点击目标抽成纯数据：
 * - 今天仍有课（进行中 / 稍后）：显示今天这一节；
 * - 今天已结课或今天无课，且学期进行中、明天有课：显示「明日首节」；
 * - 周一显示的是「明天（周二）」的课；周日显示的是「明天（下周一）」的课（由调用方按日期算出）；
 * - 开学前 / 结课后 / 今明都无课：展示引导文案，卡片不可点击。
 */
internal fun buildScheduleHeroState(
    termWeekInfo: TermWeekInfo,
    todayStatuses: List<CourseOccurrenceStatus>,
    tomorrowCourses: List<ResolvedScheduledCourse>,
    todayDayOfWeek: Int,
    tomorrowDayOfWeek: Int
): ScheduleHeroState {
    val ongoingList = todayStatuses.filter { it.state == OccurrenceState.ONGOING }
    val activeGroup = if (ongoingList.isNotEmpty()) {
        ongoingList
    } else {
        val nextUpcoming = todayStatuses.firstOrNull { it.state == OccurrenceState.UPCOMING }
        if (nextUpcoming != null) {
            todayStatuses.filter {
                it.state == OccurrenceState.UPCOMING &&
                    it.course.startSection <= nextUpcoming.course.endSection &&
                    nextUpcoming.course.startSection <= it.course.endSection
            }
        } else {
            emptyList()
        }
    }
    val active = activeGroup.firstOrNull()
    if (active != null) {
        val ongoing = active.state == OccurrenceState.ONGOING
        val duration = formatMinutesCompact(active.minutesDelta)
        val badge = if (ongoing) "上课中 · 剩 $duration" else "下一节 · ${duration}后"
        val hasConflict = activeGroup.size > 1
        val title = if (hasConflict) {
            "${active.course.name} 等 ${activeGroup.size} 门课"
        } else {
            active.course.name
        }
        val spokenTitle = if (hasConflict) {
            "${active.course.name} 等 ${activeGroup.size} 门课时间冲突"
        } else {
            active.course.name
        }
        val timeText = "${active.time.startTime}-${active.time.endTime}"
        val locationText = active.course.location.ifBlank { "地点待定" }
        val action = if (hasConflict) "点击处理时间冲突" else "点击查看课程详情"
        return ScheduleHeroState(
            kind = ScheduleHeroKind.ACTIVE,
            badge = badge,
            title = title,
            timeText = timeText,
            locationText = locationText,
            conflictCount = activeGroup.size,
            isStaggered = active.time.isSpecialStaggered,
            isOngoing = ongoing,
            clickDayOfWeek = todayDayOfWeek,
            clickCourses = activeGroup.map { it.course },
            accessibilityLabel = "$badge，$spokenTitle，$timeText，$locationText。$action"
        )
    }

    val tomorrowFirstGroup = if (termWeekInfo.phase == TermWeekPhase.IN_TERM && tomorrowCourses.isNotEmpty()) {
        val first = tomorrowCourses.first()
        tomorrowCourses.filter {
            it.course.startSection <= first.course.endSection &&
                first.course.startSection <= it.course.endSection
        }
    } else {
        emptyList()
    }
    val tomorrowFirst = tomorrowFirstGroup.firstOrNull()
    if (tomorrowFirst != null) {
        val hasConflict = tomorrowFirstGroup.size > 1
        // 徽章只说今天的状态，右侧时间统一写「明日 周X HH:mm」，避免「明日」说两遍。
        val badge = if (todayStatuses.isEmpty()) "今日无课" else "今日已结课"
        val dayLabel = GdouTimeRules.dayOfWeekLabel(tomorrowDayOfWeek)
        val timeText = "明日 $dayLabel ${tomorrowFirst.time.startTime}"
        val title = if (hasConflict) {
            "${tomorrowFirst.course.name} 等 ${tomorrowFirstGroup.size} 门课"
        } else {
            tomorrowFirst.course.name
        }
        val spokenTitle = if (hasConflict) {
            "${tomorrowFirst.course.name} 等 ${tomorrowFirstGroup.size} 门课时间冲突"
        } else {
            tomorrowFirst.course.name
        }
        val locationText = if (hasConflict) {
            "点此查看冲突详情"
        } else {
            tomorrowFirst.course.location.ifBlank { "地点待定" }
        }
        val action = if (hasConflict) "点击处理时间冲突" else "点击查看课程详情"
        return ScheduleHeroState(
            kind = ScheduleHeroKind.TOMORROW_FIRST,
            badge = badge,
            title = title,
            timeText = timeText,
            locationText = locationText,
            conflictCount = tomorrowFirstGroup.size,
            isStaggered = tomorrowFirst.time.isSpecialStaggered,
            isOngoing = false,
            clickDayOfWeek = tomorrowDayOfWeek,
            clickCourses = tomorrowFirstGroup.map { it.course },
            accessibilityLabel = "$badge，$timeText，$spokenTitle，$locationText。$action"
        )
    }

    val idleText = when (termWeekInfo.phase) {
        TermWeekPhase.BEFORE_TERM -> "距离开学还有 ${termWeekInfo.daysUntilStart} 天，提前熟悉新学期课表吧"
        TermWeekPhase.AFTER_TERM -> "本学期已结束 · 假期愉快，好好休息充电~"
        TermWeekPhase.IN_TERM -> if (todayStatuses.isEmpty()) {
            "今天与明天都没有课，好好享受校园时光"
        } else {
            "今日 ${todayStatuses.size} 节课已全部上完，明天也没有课"
        }
    }
    return ScheduleHeroState(
        kind = ScheduleHeroKind.IDLE,
        badge = "",
        title = idleText,
        timeText = "",
        locationText = "",
        accessibilityLabel = idleText
    )
}
