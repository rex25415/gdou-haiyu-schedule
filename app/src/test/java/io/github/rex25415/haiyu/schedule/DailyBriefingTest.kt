package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_MAX_BODY_CHARS
import io.github.rex25415.haiyu.schedule.reminder.buildDailyBriefing
import io.github.rex25415.haiyu.schedule.reminder.nextDailyBriefingTriggerMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class DailyBriefingTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val termStart = "2026-08-31"

    @Test
    fun nextTriggerBeforeSevenSchedulesTodayAtSeven() {
        val now = epochMs(2026, 12, 18, 6, 59, second = 59, nano = 999_000_000)
        assertEquals(
            epochMs(2026, 12, 18, 7, 0),
            nextDailyBriefingTriggerMs(now, shanghai)
        )
    }

    @Test
    fun nextTriggerExactlyAtSevenMovesToTomorrow() {
        assertEquals(
            epochMs(2026, 12, 19, 7, 0),
            nextDailyBriefingTriggerMs(epochMs(2026, 12, 18, 7, 0), shanghai)
        )
    }

    @Test
    fun nextTriggerJustAfterSevenMovesToTomorrow() {
        assertEquals(
            epochMs(2026, 12, 19, 7, 0),
            nextDailyBriefingTriggerMs(
                epochMs(2026, 12, 18, 7, 0, nano = 1_000_000),
                shanghai
            )
        )
    }

    @Test
    fun nextTriggerAtMidnightAndMonthEndRollsCorrectly() {
        assertEquals(
            epochMs(2026, 12, 18, 7, 0),
            nextDailyBriefingTriggerMs(epochMs(2026, 12, 18, 0, 0), shanghai)
        )
        assertEquals(
            epochMs(2027, 1, 1, 7, 0),
            nextDailyBriefingTriggerMs(epochMs(2026, 12, 31, 23, 0), shanghai)
        )
    }

    @Test
    fun nextTriggerCrossesYearBoundary() {
        assertEquals(
            epochMs(2026, 12, 31, 7, 0),
            nextDailyBriefingTriggerMs(epochMs(2026, 12, 31, 6, 0), shanghai)
        )
        assertEquals(
            epochMs(2027, 1, 1, 7, 0),
            nextDailyBriefingTriggerMs(epochMs(2026, 12, 31, 7, 1), shanghai)
        )
    }

    @Test
    fun nextTriggerUsesTheProvidedZone() {
        // 2026-12-17T23:30Z = 上海 12 月 18 日 07:30，已过当日 07:00，应排上海 12 月 19 日 07:00。
        val now = Instant.parse("2026-12-17T23:30:00Z").toEpochMilli()
        assertEquals(
            Instant.parse("2026-12-18T23:00:00Z").toEpochMilli(),
            nextDailyBriefingTriggerMs(now, shanghai)
        )
        assertEquals(
            Instant.parse("2026-12-18T07:00:00Z").toEpochMilli(),
            nextDailyBriefingTriggerMs(now, ZoneOffset.UTC)
        )
    }

    @Test
    fun coursesAreSortedChronologicallyWithTitleDateAndWeek() {
        val briefing = buildDailyBriefing(
            snapshot(
                courses = listOf(
                    course("下午课", start = "14:30", end = "16:05", location = "实验楼202"),
                    course("早课", start = "08:10", end = "09:45", location = "教学楼101")
                )
            ),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.title.contains("第1周"))
        assertTrue(briefing.title.contains("8月31日"))
        assertTrue(briefing.title.contains("周一"))
        assertTrue(briefing.body.contains("今天有 2 节课"))
        assertTrue(briefing.body.contains("1. 08:10-09:45 早课（教学楼101）"))
        assertTrue(briefing.body.contains("2. 14:30-16:05 下午课（实验楼202）"))
        assertTrue(briefing.body.indexOf("早课") < briefing.body.indexOf("下午课"))
    }

    @Test
    fun conflictingCoursesAreAllListed() {
        val briefing = buildDailyBriefing(
            snapshot(
                courses = listOf(
                    course("冲突课A", location = "教学楼101"),
                    course("冲突课B", location = "实验楼202")
                )
            ),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.body.contains("今天有 2 节课"))
        assertTrue(briefing.body.contains("冲突课A（教学楼101）"))
        assertTrue(briefing.body.contains("冲突课B（实验楼202）"))
    }

    @Test
    fun examsAndDdlIncludeOnlyTodayAndSkipCountdownEntries() {
        val briefing = buildDailyBriefing(
            snapshot(
                courses = listOf(course("今日课程")),
                exams = listOf(
                    exam("英语考试", "2026-08-31", "14:30", "16:30", location = "实验楼202", seat = "8"),
                    exam("高数考试", "2026-08-31", "09:00", "11:00", location = "实验楼401", seat = "12"),
                    exam("放假倒计时", "2026-08-31", "09:00", "11:00", type = "放假倒数日"),
                    exam("明天考试", "2026-09-01", "09:00", "11:00")
                ),
                tasks = listOf(
                    task("英语作文"),
                    task("实验报告"),
                    task("已完成任务", done = true),
                    task("明天作业", due = "2026-09-01")
                )
            ),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.body.contains("今日考试：共 2 场"))
        assertTrue(briefing.body.contains("1. 09:00 高数考试（实验楼401 · 12号座）"))
        assertTrue(briefing.body.contains("2. 14:30 英语考试（实验楼202 · 8号座）"))
        assertFalse(briefing.body.contains("放假倒计时"))
        assertFalse(briefing.body.contains("明天考试"))
        assertTrue(briefing.body.contains("今日截止：实验报告、英语作文"))
        assertFalse(briefing.body.contains("已完成任务"))
        assertFalse(briefing.body.contains("明天作业"))
    }

    @Test
    fun ddlDueTimeIsShownOnlyWhenValid() {
        val briefing = buildDailyBriefing(
            snapshot(
                tasks = listOf(
                    task("带时间作业").copy(dueTime = "23:59"),
                    task("坏时间作业").copy(dueTime = "25:99"),
                    task("无时间作业")
                )
            ),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.body.contains("带时间作业(23:59)"))
        assertTrue(briefing.body.contains("坏时间作业"))
        assertTrue(briefing.body.contains("无时间作业"))
        assertFalse(briefing.body.contains("坏时间作业(25:99)"))
    }

    @Test
    fun longListsAreTruncatedWithCountsAndRemainCompact() {
        val courses = (1..7).map { index ->
            course(
                name = "课程$index" + "长".repeat(30),
                location = "教室$index" + "楼".repeat(30)
            )
        }
        val exams = (1..5).map { index ->
            exam(
                courseName = "考试$index" + "长".repeat(30),
                date = "2026-08-31",
                start = "0${index + 8}:00",
                end = "0${index + 9}:00",
                location = "考场$index" + "楼".repeat(30)
            )
        }
        val tasks = (1..5).map { index -> task("作业$index" + "长".repeat(30)) }

        val briefing = buildDailyBriefing(
            snapshot(courses = courses, exams = exams, tasks = tasks),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.body.length <= DAILY_BRIEFING_MAX_BODY_CHARS)
        assertTrue(briefing.body.contains("……等 7 项"))
        assertTrue(briefing.body.contains("……等 5 项"))
        assertTrue(briefing.body.contains(" 等 5 项"))
        assertTrue(briefing.body.contains("课程1"))
        assertTrue(briefing.body.contains("考试1"))
        assertTrue(briefing.body.contains("作业1"))
        assertFalse(briefing.body.contains("课程5"))
        assertFalse(briefing.body.contains("考试4"))
        assertFalse(briefing.body.contains("作业4"))
    }

    @Test
    fun beforeTermShowsCountdownWithoutListingCourses() {
        val briefing = buildDailyBriefing(
            snapshot(courses = listOf(course("开学第一课"))),
            LocalDateTime.of(2026, 8, 25, 7, 0)
        )

        assertTrue(briefing.title.contains("未开学"))
        assertTrue(briefing.body.contains("距离开学还有 6 天，今天没有课。"))
        assertFalse(briefing.body.contains("开学第一课"))
        assertFalse(briefing.body.contains("还没有课表"))
    }

    @Test
    fun afterTermShowsVacationAndStillIncludesTodayDeadline() {
        val briefing = buildDailyBriefing(
            snapshot(
                courses = listOf(course("旧课程")),
                tasks = listOf(task("假期作业", due = "2026-09-21")),
                totalWeeks = 2
            ),
            LocalDateTime.of(2026, 9, 21, 7, 0)
        )

        assertTrue(briefing.title.contains("假期中"))
        assertTrue(briefing.body.contains("本学期已结束，今天没有课。"))
        assertTrue(briefing.body.contains("今日截止：假期作业"))
        assertFalse(briefing.body.contains("旧课程"))
    }

    @Test
    fun noSyncedDataGivesFriendlySyncHint() {
        val briefing = buildDailyBriefing(
            snapshot(courses = emptyList()),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.title.contains("第1周"))
        assertTrue(briefing.body.contains("还没有课表"))
        assertTrue(briefing.body.contains("同步"))
        assertFalse(briefing.body.isBlank())
    }

    @Test
    fun inTermDayWithoutClassesGivesFriendlyRestMessage() {
        val briefing = buildDailyBriefing(
            snapshot(courses = listOf(course("下周才上", weeks = listOf(2)))),
            LocalDateTime.of(2026, 8, 31, 7, 0)
        )

        assertTrue(briefing.body.contains("第1周"))
        assertTrue(briefing.body.contains("今天没有课"))
        assertFalse(briefing.body.contains("下周才上"))
    }

    private fun snapshot(
        courses: List<CourseItem> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        tasks: List<TodoTaskItem> = emptyList(),
        totalWeeks: Int = 20
    ): AppDataSnapshot = AppDataSnapshot(
        courses = courses,
        exams = exams,
        tasks = tasks,
        settings = AppSettings(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = termStart,
            totalWeeks = totalWeeks
        )
    )

    private fun course(
        name: String,
        start: String = "08:10",
        end: String = "09:45",
        dayOfWeek: Int = 1,
        weeks: List<Int> = listOf(1),
        location: String = "教学楼101"
    ): CourseItem = CourseItem(
        name = name,
        location = location,
        dayOfWeek = dayOfWeek,
        startSection = 1,
        endSection = 2,
        weeks = weeks,
        customStartTime = start,
        customEndTime = end,
        isManual = true
    )

    private fun exam(
        courseName: String,
        date: String,
        start: String,
        end: String,
        type: String = "期末考试",
        location: String = "实验楼401",
        seat: String = ""
    ): ExamItem = ExamItem(
        courseName = courseName,
        examTimeRaw = "$date($start-$end)",
        examType = type,
        location = location,
        seatNumber = seat
    )

    private fun task(
        title: String,
        due: String = "2026-08-31",
        done: Boolean = false
    ): TodoTaskItem = TodoTaskItem(title = title, dueDate = due, isDone = done)

    private fun epochMs(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
        nano: Int = 0
    ): Long = LocalDateTime.of(year, month, day, hour, minute, second, nano)
        .atZone(shanghai)
        .toInstant()
        .toEpochMilli()
}
