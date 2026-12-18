package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.AgendaKind
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AgendaBuilderTest {

    private val today = LocalDate.of(2026, 3, 5) // 周四
    private val termStart = "2026-03-02" // 周一，第 1 周

    private fun settings(
        semesterStartDate: String = termStart,
        totalWeeks: Int = 20
    ) = AppSettings(
        campus = GdouCampus.HUGUANG,
        semesterStartDate = semesterStartDate,
        totalWeeks = totalWeeks
    )

    private fun snapshot(
        courses: List<CourseItem> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        tasks: List<TodoTaskItem> = emptyList(),
        settings: AppSettings = settings()
    ) = AppDataSnapshot(
        courses = courses,
        exams = exams,
        tasks = tasks,
        settings = settings
    )

    private fun course(
        id: String,
        name: String,
        day: Int,
        weeks: List<Int>,
        start: Int = 1,
        end: Int = 2,
        location: String = "广学楼101",
        teacher: String = "张老师"
    ) = CourseItem(
        id = id,
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks
    )

    @Test
    fun emptySnapshot_returnsSevenEmptyDaysWithCorrectLabels() {
        val days = AgendaBuilder.buildAgenda(snapshot(), today)

        assertEquals(AgendaBuilder.WINDOW_DAYS, days.size)
        assertEquals(7, days.size)
        assertEquals(today, days.first().date)
        assertEquals(today.plusDays(6), days.last().date)
        assertEquals("今天", days[0].label)
        assertEquals("明天", days[1].label)
        assertEquals("周六", days[2].label)
        assertEquals("周三", days[6].label)
        assertTrue(days.all { it.items.isEmpty() })
        assertTrue(days.none { it.hasItems })
    }

    @Test
    fun course_appearsOnMatchingWeekdayAndTermWeekOnly() {
        val data = snapshot(
            courses = listOf(
                course("c1", "数据结构", day = 4, weeks = listOf(1)),
                course("c2", "下周二才上", day = 3, weeks = listOf(2))
            )
        )
        val days = AgendaBuilder.buildAgenda(data, today)

        val first = days[0].items.single()
        assertEquals(AgendaKind.COURSE, first.kind)
        assertEquals("数据结构", first.title)
        assertEquals("广学楼101", first.location)
        assertEquals("张老师", first.subtitle)
        assertEquals(today, first.date)
        assertTrue(first.startMinute != null && first.endMinute != null)
        assertTrue(first.startMinute!! < first.endMinute!!)
        assertTrue(first.timeText.contains("-"))

        // 第 2 周周三（2026-03-11）才出现的课不会误入今天；第 6 天终会出现在正确的那一天。
        assertEquals(listOf("数据结构"), days[0].items.map { it.title })
        assertEquals(LocalDate.of(2026, 3, 11), days[6].date)
        assertEquals(listOf("下周二才上"), days[6].items.map { it.title })
    }

    @Test
    fun course_rescheduledCopyAppearsAndOriginalWeekIsAbsent() {
        // 模拟单周调课/调休后的 effective 数据：原课第 1 周已剔除，新副本落在第 1 周周六。
        val original = course("src", "高等数学", day = 4, weeks = listOf(2, 3))
        val movedCopy = course("copy", "高等数学", day = 6, weeks = listOf(1), start = 3, end = 4, location = "海滨实验楼")
            .copy(isManual = true, rescheduleMoveId = "move-1")
        val days = AgendaBuilder.buildAgenda(snapshot(courses = listOf(original, movedCopy)), today)

        assertTrue(days[0].items.none { it.title == "高等数学" })
        val saturday = days[2]
        assertEquals(LocalDate.of(2026, 3, 7), saturday.date)
        val item = saturday.items.single()
        assertEquals("copy", item.id)
        assertEquals("海滨实验楼", item.location)
        assertEquals(AgendaKind.COURSE, item.kind)
    }

    @Test
    fun course_weekOutsideWindow_doesNotAppear() {
        // 第 2 周周四（2026-03-12）在 7 天窗口（截至 3/11）之外，不应出现。
        val data = snapshot(courses = listOf(course("c", "下周课", day = 4, weeks = listOf(2))))
        val days = AgendaBuilder.buildAgenda(data, today)
        assertTrue(days.all { it.items.isEmpty() })
    }

    @Test
    fun exam_appearsWithExactTimeLocationAndSeat() {
        val exam = ExamItem(
            id = "e1",
            courseName = "大学物理",
            examTimeRaw = "2026-03-05(09:00-11:00)",
            location = "广学楼201",
            seatNumber = "12",
            examType = "期末考试"
        )
        val days = AgendaBuilder.buildAgenda(snapshot(exams = listOf(exam)), today)
        val item = days[0].items.single()

        assertEquals(AgendaKind.EXAM, item.kind)
        assertEquals("大学物理", item.title)
        assertEquals("广学楼201", item.location)
        assertEquals("12号座", item.subtitle)
        assertEquals(9 * 60, item.startMinute)
        assertEquals(11 * 60, item.endMinute)
        assertEquals("09:00-11:00", item.timeText)
        assertEquals("e1", item.id)
    }

    @Test
    fun countdownOnlyExam_isFilteredButRealExamStays() {
        val data = snapshot(
            exams = listOf(
                ExamItem(
                    id = "countdown",
                    courseName = "放假倒计时",
                    examTimeRaw = "2026-03-06(00:00-00:00)",
                    examType = "放假倒数日"
                ),
                ExamItem(
                    id = "real",
                    courseName = "操作系统",
                    examTimeRaw = "2026-03-06(14:30-16:30)",
                    examType = "期末考试"
                )
            )
        )
        val days = AgendaBuilder.buildAgenda(data, today)
        assertEquals(listOf("操作系统"), days[1].items.map { it.title })
        assertTrue(days.flatMap { it.items }.none { it.id == "countdown" })
    }

    @Test
    fun task_dueTodayIsAllDayAtTheEndAndCompletedIsExcluded() {
        val data = snapshot(
            courses = listOf(course("c", "软件工程", day = 4, weeks = listOf(1))),
            tasks = listOf(
                TodoTaskItem(id = "t1", title = "交实验报告", courseName = "软件工程", dueDate = "2026-03-05", note = "学习通提交"),
                TodoTaskItem(id = "t2", title = "已完成的任务", dueDate = "2026-03-05", isDone = true)
            )
        )
        val items = AgendaBuilder.buildAgenda(data, today)[0].items
        assertEquals(listOf(AgendaKind.COURSE, AgendaKind.TASK), items.map { it.kind })
        val task = items.last()
        assertEquals("t1", task.id)
        assertTrue(task.isAllDay)
        assertEquals("全天", task.timeText)
        assertEquals(null, task.startMinute)
        assertEquals("软件工程 · 学习通提交", task.subtitle)
        assertTrue(items.none { it.id == "t2" })
    }

    @Test
    fun task_overdueAndBeyondWindowAreExcluded_futureWithinWindowIsIncluded() {
        val data = snapshot(
            tasks = listOf(
                TodoTaskItem(id = "overdue", title = "昨天就该交", dueDate = "2026-03-04"),
                TodoTaskItem(id = "out", title = "窗口外", dueDate = "2026-03-12"),
                TodoTaskItem(id = "bad", title = "坏日期", dueDate = "not-a-date"),
                TodoTaskItem(id = "future", title = "下周三交", dueDate = "2026-03-11")
            )
        )
        val days = AgendaBuilder.buildAgenda(data, today)
        val allIds = days.flatMap { it.items }.map { it.id }
        assertEquals(listOf("future"), allIds)
        assertEquals(listOf("future"), days[6].items.map { it.id })
    }

    @Test
    fun sameStartTime_stableOrderIsPreservedAcrossRepeatedBuilds() {
        val exams = listOf(
            ExamItem(id = "b", courseName = "B 课程", examTimeRaw = "2026-03-05(09:00-11:00)"),
            ExamItem(id = "a", courseName = "A 课程", examTimeRaw = "2026-03-05(09:00-11:00)")
        )
        val data = snapshot(exams = exams)
        val first = AgendaBuilder.buildAgenda(data, today)
        val second = AgendaBuilder.buildAgenda(data, today)

        assertEquals(listOf("b", "a"), first[0].items.map { it.id })
        assertEquals(first, second)
        assertEquals(9 * 60, first[0].items[0].startMinute)
        assertEquals(9 * 60, first[0].items[1].startMinute)
    }

    @Test
    fun range_includesSeventhDayAndExcludesEighthDay() {
        val data = snapshot(
            courses = listOf(
                course("c_in", "第7天课程", day = 3, weeks = listOf(2)),
                course("c_out", "第8天课程", day = 4, weeks = listOf(2))
            ),
            exams = listOf(
                ExamItem(id = "e_in", courseName = "第7天考试", examTimeRaw = "2026-03-11(09:00-11:00)"),
                ExamItem(id = "e_out", courseName = "第8天考试", examTimeRaw = "2026-03-12(09:00-11:00)")
            ),
            tasks = listOf(
                TodoTaskItem(id = "t_in", title = "第7天DDL", dueDate = "2026-03-11"),
                TodoTaskItem(id = "t_out", title = "第8天DDL", dueDate = "2026-03-12")
            )
        )
        val days = AgendaBuilder.buildAgenda(data, today)
        assertEquals(LocalDate.of(2026, 3, 11), days[6].date)
        assertEquals(setOf("c_in", "e_in", "t_in"), days[6].items.map { it.id }.toSet())
        val all = days.flatMap { it.items }.map { it.id }
        assertTrue("c_out" !in all && "e_out" !in all && "t_out" !in all)
    }

    @Test
    fun crossWeek_datesAndWeekdayFiltersFollowCalendarWeek() {
        val data = snapshot(
            courses = listOf(
                course("thu_w1", "本周四课", day = 4, weeks = listOf(1)),
                course("tue_w2", "下周二课", day = 2, weeks = listOf(2))
            )
        )
        val days = AgendaBuilder.buildAgenda(data, today)
        assertEquals(
            listOf("今天", "明天", "周六", "周日", "周一", "周二", "周三"),
            days.map { it.label }
        )
        assertEquals(listOf("本周四课"), days[0].items.map { it.title })
        // 2026-03-09 是下周一，2026-03-10 是下周二；第 2 周周二课落在窗口第 6 天。
        assertEquals(LocalDate.of(2026, 3, 10), days[5].date)
        assertEquals(listOf("下周二课"), days[5].items.map { it.title })
        assertTrue(days.drop(1).take(4).all { it.items.isEmpty() })
    }

    @Test
    fun outOfTerm_coursesHiddenButExamsAndTasksStillAppear() {
        val beforeTerm = snapshot(
            courses = listOf(course("c", "尚未开学", day = 4, weeks = listOf(1))),
            exams = listOf(ExamItem(id = "e", courseName = "补考", examTimeRaw = "2026-03-05(09:00-11:00)")),
            tasks = listOf(TodoTaskItem(id = "t", title = "今天 DDL", dueDate = "2026-03-05")),
            settings = settings(semesterStartDate = "2027-03-01")
        )
        val days = AgendaBuilder.buildAgenda(beforeTerm, today)
        assertEquals(setOf("e", "t"), days.flatMap { it.items }.map { it.id }.toSet())
        assertTrue(days.flatMap { it.items }.none { it.kind == AgendaKind.COURSE })

        val afterTerm = snapshot(
            courses = listOf(course("c2", "已结课", day = 4, weeks = listOf(1))),
            settings = settings(semesterStartDate = "2025-03-03", totalWeeks = 2)
        )
        assertTrue(AgendaBuilder.buildAgenda(afterTerm, today).all { it.items.isEmpty() })
    }

    @Test
    fun nowMinutes_marksOnlyTodayEndedTimedItemsAsPast() {
        val data = snapshot(exams = listOf(
            ExamItem(id = "early", courseName = "上午场", examTimeRaw = "2026-03-05(09:00-11:00)"),
            ExamItem(id = "late", courseName = "下午场", examTimeRaw = "2026-03-05(14:30-16:30)")
        ))
        val before = AgendaBuilder.buildAgenda(data, today, nowMinutes = 11 * 60 - 1)[0].items
        assertTrue(before.none { it.isPast })
        val atEnd = AgendaBuilder.buildAgenda(data, today, nowMinutes = 11 * 60)[0].items
        assertEquals(listOf("early"), atEnd.filter { it.isPast }.map { it.id })
        assertEquals(listOf("late"), atEnd.filterNot { it.isPast }.map { it.id })

        val nextDayData = snapshot(exams = listOf(
            ExamItem(id = "tomorrow", courseName = "明天场", examTimeRaw = "2026-03-06(09:00-11:00)")
        ))
        assertTrue(AgendaBuilder.buildAgenda(nextDayData, today, nowMinutes = 23 * 60)[1].items.none { it.isPast })
    }

    @Test
    fun invalidExamTimeAndUnknownWeekData_doNotCrashAndAreSkipped() {
        val data = snapshot(
            exams = listOf(
                ExamItem(id = "bad", courseName = "时间未公布", examTimeRaw = "待定"),
                ExamItem(id = "bad2", courseName = "非法日期", examTimeRaw = "2026-02-30(09:00-11:00)")
            )
        )
        val days = AgendaBuilder.buildAgenda(data, today)
        assertEquals(7, days.size)
        assertTrue(days.all { it.items.isEmpty() })
    }

    // ==================== 同步过期保护 ====================

    private val nowMs = 1_800_000_000_000L
    private val dayMs = 24L * 60L * 60L * 1000L

    @Test
    fun staleWarning_hiddenJustSyncedAndAtExactlySevenDays() {
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = nowMs - 6 * dayMs,
                nowMs = nowMs
            )
        )
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = nowMs - 7 * dayMs,
                nowMs = nowMs
            )
        )
        assertEquals(6L, AgendaBuilder.daysSinceSync(nowMs - 6 * dayMs, nowMs))
    }

    @Test
    fun staleWarning_shownAfterEightDaysAndReportsDays() {
        val last = nowMs - 8 * dayMs
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = last,
                nowMs = nowMs
            )
        )
        assertEquals(8L, AgendaBuilder.daysSinceSync(last, nowMs))
    }

    @Test
    fun staleWarning_hiddenOutsideTermOrWithoutRealCoursesOrUnknownEpoch() {
        val old = nowMs - 30 * dayMs
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.BEFORE_TERM, true, old, nowMs)
        )
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.AFTER_TERM, true, old, nowMs)
        )
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.IN_TERM, false, old, nowMs)
        )
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.IN_TERM, true, 0L, nowMs)
        )
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.IN_TERM, true, -123L, nowMs)
        )
    }

    @Test
    fun staleWarning_futureOrInvalidTimeIsSafe() {
        val future = nowMs + 5 * dayMs
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.IN_TERM, true, future, nowMs)
        )
        assertEquals(0L, AgendaBuilder.daysSinceSync(future, nowMs))
        assertEquals(0L, AgendaBuilder.daysSinceSync(nowMs, nowMs))
        assertEquals(0L, AgendaBuilder.daysSinceSync(0L, nowMs))
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(TermWeekPhase.IN_TERM, true, nowMs, nowMs)
        )
    }
}
