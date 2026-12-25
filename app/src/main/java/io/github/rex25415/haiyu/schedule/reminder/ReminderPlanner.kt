package io.github.rex25415.haiyu.schedule.reminder

import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

internal data class DdlReminderBatch(
    val triggerAt: LocalDateTime,
    val tasks: List<TodoTaskItem>
)

internal data class ExamReminderBatch(
    val triggerAt: LocalDateTime,
    val exams: List<ExamItem>
)

internal data class ClassReminderBatch(
    val triggerAt: LocalDateTime,
    val courses: List<ResolvedScheduledCourse>
)

/** 正常学期最多 30 周；这里给纯函数留出更宽的防御性上限，避免异常数据导致无限扫描。 */
private const val MAX_CLASS_REMINDER_SCAN_WEEKS = 60

/**
 * 「放假倒数日 / 倒数日」是纪念日，不是考试：不能套用「即将开考」+ 准考证文具提醒。
 */
internal fun ExamItem.isCountdownOnlyExam(): Boolean {
    val type = examType.trim()
    return type.contains("放假") || type.contains("倒数日") || type.contains("纪念日")
}

/**
 * 在学期有效范围内找出最近一次上课提醒（同刻多门课合为一批）。
 *
 * 不能只扫固定的未来若干天：学期初前几周无课、后半学期短课程等场景会让“找下一节”
 * 返回空，并让基于“本次闹钟触发后再重排下一次”的提醒链条永久停摆。这里按自然日
 * 扫到学期结束，同时仍用 [TermWeekPhase.IN_TERM] 排除开学前与学期结束后的日期。
 */
internal fun planNextClassReminder(
    courses: List<CourseItem>,
    semesterStartDate: String,
    totalWeeks: Int,
    campus: GdouCampus,
    reminderMinutesBefore: Int,
    now: LocalDateTime,
    pinnedKeys: Set<String> = emptySet()
): ClassReminderBatch? {
    if (courses.isEmpty()) return null

    val safeTotalWeeks = totalWeeks.coerceIn(1, MAX_CLASS_REMINDER_SCAN_WEEKS)
    val termStart = GdouTimeRules.parseLocalDate(semesterStartDate).with(DayOfWeek.MONDAY)
    val termEnd = termStart.plusWeeks(safeTotalWeeks.toLong()).minusDays(1)
    var date = if (now.toLocalDate().isAfter(termStart)) now.toLocalDate() else termStart
    if (date.isAfter(termEnd)) return null

    val minutesBefore = reminderMinutesBefore.coerceIn(5, 60)
    while (!date.isAfter(termEnd)) {
        // B-13：复用外提的 termStart 直接算周次，避免循环内重复解析 semesterStartDate。
        val daysBetween = ChronoUnit.DAYS.between(termStart, date)
        val weekNum = (daysBetween / 7L).toInt() + 1
        if (daysBetween >= 0L && weekNum in 1..safeTotalWeeks) {
            val dow = date.dayOfWeek.value
            val active = courses.filter { it.dayOfWeek == dow && weekNum in it.weeks }
            var earliestTrigger: LocalDateTime? = null
            var earliestCourses = emptyList<ResolvedScheduledCourse>()

            GdouTimeRules.groupOverlappingCourses(active, pinnedKeys).flatMap { it.courses }.forEach { course ->
                val resolved = GdouTimeRules.resolveCourseTime(course, campus)
                val startTime = GdouTimeRules.parseLocalTime(resolved.startTime)
                val triggerAt = LocalDateTime.of(date, startTime).minusMinutes(minutesBefore.toLong())
                if (!triggerAt.isAfter(now)) return@forEach
                val scheduled = ResolvedScheduledCourse(course, resolved)
                when {
                    earliestTrigger == null || triggerAt.isBefore(earliestTrigger) -> {
                        earliestTrigger = triggerAt
                        earliestCourses = listOf(scheduled)
                    }
                    triggerAt == earliestTrigger -> earliestCourses = earliestCourses + scheduled
                }
            }
            if (earliestTrigger != null) return ClassReminderBatch(earliestTrigger, earliestCourses)
        }
        date = date.plusDays(1)
    }
    return null
}

/**
 * 选出下一组同一触发时刻的待办 DDL，而不是只留最早那一条。
 *
 * 提醒策略：
 * - `reminderMinutesBefore == -2`：不提醒；
 * - `>= 0`：以 `dueDate + dueTime` 为截止时刻，提前 N 分钟触发；dueTime 为空/非法时按当天 09:00 计算；
 *   触发时刻必须晚于 now（已逾期或提醒点已过都不再排）；
 * - 其余负值（含旧默认 -1）：沿用旧版“前晚 20:00 / 当天 09:00”。旧任务（dueTime 为空）行为完全不变；
 *   若新任务带有效 dueTime，则只保留早于截止时刻的旧默认触发点，避免截止后补发提醒。
 */
internal fun planNextDdlReminder(tasks: List<TodoTaskItem>, now: LocalDateTime): DdlReminderBatch? {
    val candidates = tasks.asSequence()
        .filterNot { it.isDone }
        .mapNotNull { task ->
            val trigger = resolveDdlReminderTrigger(task, now) ?: return@mapNotNull null
            trigger to task
        }
        .toList()
    val earliest = candidates.minOfOrNull { it.first } ?: return null
    return DdlReminderBatch(
        triggerAt = earliest,
        tasks = candidates.filter { it.first == earliest }.map { it.second }
    )
}

/**
 * 单个待办的下一次提醒时刻；不合格（已完成、日期非法、不提醒、已逾期、提醒点已过）返回 null。
 * 纯函数，供 [planNextDdlReminder] 与单测共用。
 */
internal fun resolveDdlReminderTrigger(task: TodoTaskItem, now: LocalDateTime): LocalDateTime? {
    if (task.isDone) return null
    val dueDate = parseTaskDueDate(task.dueDate) ?: return null
    val dueTime = parseTaskDueTime(task.dueTime)
    val reminderMinutes = task.reminderMinutesBefore
    if (reminderMinutes == TodoTaskItem.REMINDER_NONE) return null

    if (reminderMinutes >= 0) {
        // 选了自定义提前量但没有有效 dueTime 时，统一按当天 09:00 作为兜底截止时刻。
        val effectiveDueAt = LocalDateTime.of(dueDate, dueTime ?: LocalTime.of(9, 0))
        val triggerAt = try {
            effectiveDueAt.minusMinutes(reminderMinutes.toLong())
        } catch (_: Exception) {
            return null
        }
        return triggerAt.takeIf { it.isAfter(now) }
    }

    val eve = LocalDateTime.of(dueDate.minusDays(1), LocalTime.of(20, 0))
    val morning = LocalDateTime.of(dueDate, LocalTime.of(9, 0))
    if (dueTime != null) {
        val dueAt = LocalDateTime.of(dueDate, dueTime)
        if (!dueAt.isAfter(now)) return null
        return when {
            eve.isAfter(now) && eve.isBefore(dueAt) -> eve
            morning.isAfter(now) && morning.isBefore(dueAt) -> morning
            else -> null
        }
    }
    return when {
        eve.isAfter(now) -> eve
        morning.isAfter(now) -> morning
        else -> null
    }
}

/**
 * 选出下一组同一触发时刻（开考前 60 分钟）的考试，并过滤倒数日。
 */
internal fun planNextExamReminder(exams: List<ExamItem>, now: LocalDateTime): ExamReminderBatch? {
    val candidates = exams.asSequence()
        .filterNot { it.isCountdownOnlyExam() }
        .mapNotNull { exam ->
            val start = GdouTimeRules.parseExamStartDateTime(exam.examTimeRaw) ?: return@mapNotNull null
            val trigger = start.minusMinutes(60)
            if (!trigger.isAfter(now)) return@mapNotNull null
            trigger to exam
        }
        .toList()
    val earliest = candidates.minOfOrNull { it.first } ?: return null
    return ExamReminderBatch(
        triggerAt = earliest,
        exams = candidates.filter { it.first == earliest }.map { it.second }
    )
}
