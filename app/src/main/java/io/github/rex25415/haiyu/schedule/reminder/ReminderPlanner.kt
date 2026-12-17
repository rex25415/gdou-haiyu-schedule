package io.github.rex25415.haiyu.schedule.reminder

import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

internal data class DdlReminderBatch(
    val triggerAt: LocalDateTime,
    val tasks: List<TodoTaskItem>
)

internal data class ExamReminderBatch(
    val triggerAt: LocalDateTime,
    val exams: List<ExamItem>
)

/**
 * 「放假倒数日 / 倒数日」是纪念日，不是考试：不能套用「即将开考」+ 准考证文具提醒。
 */
internal fun ExamItem.isCountdownOnlyExam(): Boolean {
    val type = examType.trim()
    return type.contains("放假") || type.contains("倒数日") || type.contains("纪念日")
}

/**
 * 选出下一组同一触发时刻的待办 DDL，而不是只留最早那一条。
 * 晚上 20:00（截止前一天）或当天 09:00（若前一天 20:00 已过）提醒。
 */
internal fun planNextDdlReminder(tasks: List<TodoTaskItem>, now: LocalDateTime): DdlReminderBatch? {
    val candidates = tasks.asSequence()
        .filter { !it.isDone && it.dueDate.isNotBlank() }
        .mapNotNull { task ->
            val due = try { LocalDate.parse(task.dueDate.trim()) } catch (_: Exception) { null }
                ?: return@mapNotNull null
            val eve = LocalDateTime.of(due.minusDays(1), LocalTime.of(20, 0))
            val morning = LocalDateTime.of(due, LocalTime.of(9, 0))
            val chosen = when {
                eve.isAfter(now) -> eve
                morning.isAfter(now) -> morning
                else -> null
            } ?: return@mapNotNull null
            chosen to task
        }
        .toList()
    val earliest = candidates.minOfOrNull { it.first } ?: return null
    return DdlReminderBatch(
        triggerAt = earliest,
        tasks = candidates.filter { it.first == earliest }.map { it.second }
    )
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

