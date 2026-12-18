package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.reminder.planNextClassReminder
import io.github.rex25415.haiyu.schedule.reminder.planNextDdlReminder
import io.github.rex25415.haiyu.schedule.reminder.planNextExamReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun nextClassReminderFindsCourseBeyondOldFourteenDayWindow() {
        val courses = listOf(
            CourseItem(
                name = "跨假期的课",
                location = "教学楼101",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = listOf(4)
            ),
            CourseItem(
                name = "同刻重课",
                location = "实验楼202",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = listOf(4)
            )
        )

        val batch = planNextClassReminder(
            courses = courses,
            semesterStartDate = "2026-08-31",
            totalWeeks = 20,
            campus = GdouCampus.HUGUANG,
            reminderMinutesBefore = 10,
            now = LocalDateTime.of(2026, 8, 31, 8, 0)
        )!!

        // 第 4 周周一距当前 21 天，旧的 0..14 天窗口会直接返回 null。
        assertEquals(LocalDateTime.of(2026, 9, 21, 8, 0), batch.triggerAt)
        assertEquals(setOf("跨假期的课", "同刻重课"), batch.courses.map { it.course.name }.toSet())
        assertTrue(java.time.Duration.between(LocalDateTime.of(2026, 8, 31, 8, 0), batch.triggerAt).toDays() > 14)
    }

    @Test
    fun nextClassReminderKeepsTermBoundarySemantics() {
        val weekOneCourse = CourseItem(
            name = "开学第一课",
            dayOfWeek = 1,
            startSection = 1,
            endSection = 2,
            weeks = listOf(1)
        )

        // 开学前一天晚上仍应能排到开学后的第一节课。
        val beforeTerm = planNextClassReminder(
            courses = listOf(weekOneCourse),
            semesterStartDate = "2026-08-31",
            totalWeeks = 3,
            campus = GdouCampus.HUGUANG,
            reminderMinutesBefore = 10,
            now = LocalDateTime.of(2026, 8, 30, 20, 0)
        )!!
        assertEquals(LocalDateTime.of(2026, 8, 31, 8, 0), beforeTerm.triggerAt)

        // 第 4 周已超出 3 周的教学周，不能把学期结束后的日期当成上课日。
        val outsideTerm = planNextClassReminder(
            courses = listOf(weekOneCourse.copy(weeks = listOf(4))),
            semesterStartDate = "2026-08-31",
            totalWeeks = 3,
            campus = GdouCampus.HUGUANG,
            reminderMinutesBefore = 10,
            now = LocalDateTime.of(2026, 8, 31, 7, 0)
        )
        assertNull(outsideTerm)
    }

    @Test
    fun farFutureDdlAndExamRemindersAreNotCutOffByClassHorizon() {
        val ddl = planNextDdlReminder(
            listOf(TodoTaskItem(title = "寒假作业", dueDate = "2027-01-10")),
            LocalDateTime.of(2026, 12, 18, 10, 0)
        )!!
        assertEquals(LocalDateTime.of(2027, 1, 9, 20, 0), ddl.triggerAt)

        val exam = planNextExamReminder(
            listOf(ExamItem(courseName = "期末考试", examTimeRaw = "2027-01-10(09:00-11:00)")),
            LocalDateTime.of(2026, 12, 18, 10, 0)
        )!!
        assertEquals(LocalDateTime.of(2027, 1, 10, 8, 0), exam.triggerAt)
        assertFalse(exam.exams.isEmpty())
    }
}
