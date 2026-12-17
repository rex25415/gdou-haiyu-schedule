package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.reminder.planNextDdlReminder
import io.github.rex25415.haiyu.schedule.reminder.planNextExamReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ReminderPlannerTest {

    @Test
    fun sameDeadlineTasksAreReturnedTogetherInsteadOfOnlyTheFirst() {
        val tasks = listOf(
            TodoTaskItem(title = "实验报告", dueDate = "2026-12-20"),
            TodoTaskItem(title = "英语作文", dueDate = "2026-12-20"),
            TodoTaskItem(title = "更晚的作业", dueDate = "2026-12-22")
        )

        val batch = planNextDdlReminder(tasks, LocalDateTime.of(2026, 12, 18, 10, 0))!!

        assertEquals(LocalDateTime.of(2026, 12, 19, 20, 0), batch.triggerAt)
        assertEquals(listOf("实验报告", "英语作文"), batch.tasks.map { it.title })
    }

    @Test
    fun afterEveTriggerPassesMorningBatchStillContainsAllSameDayTasks() {
        val tasks = listOf(
            TodoTaskItem(title = "实验报告", dueDate = "2026-12-20"),
            TodoTaskItem(title = "英语作文", dueDate = "2026-12-20")
        )

        val batch = planNextDdlReminder(tasks, LocalDateTime.of(2026, 12, 19, 21, 0))!!

        assertEquals(LocalDateTime.of(2026, 12, 20, 9, 0), batch.triggerAt)
        assertEquals(2, batch.tasks.size)
    }

    @Test
    fun sameStartTimeExamsAreGroupedAndCountdownTypesAreSkipped() {
        val exams = listOf(
            ExamItem(courseName = "高数", examTimeRaw = "2026-12-20(09:00-11:00)", examType = "期末考试"),
            ExamItem(courseName = "英语", examTimeRaw = "2026-12-20(09:00-11:00)", examType = "期末考试"),
            ExamItem(courseName = "放假倒计时", examTimeRaw = "2026-12-20(09:00-11:00)", examType = "放假倒数日")
        )

        val batch = planNextExamReminder(exams, LocalDateTime.of(2026, 12, 18, 10, 0))!!

        assertEquals(LocalDateTime.of(2026, 12, 20, 8, 0), batch.triggerAt)
        assertEquals(listOf("高数", "英语"), batch.exams.map { it.courseName })
    }

    @Test
    fun onlyCountdownEntriesProduceNoExamReminder() {
        val exams = listOf(
            ExamItem(courseName = "放假倒计时", examTimeRaw = "2026-12-20(09:00-11:00)", examType = "放假倒数日")
        )

        assertNull(planNextExamReminder(exams, LocalDateTime.of(2026, 12, 18, 10, 0)))
    }
}
