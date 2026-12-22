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
                start = "%02d:00".format(index + 8),
                end = "%02d:00".format(index + 9),
                location = "考场$index" + "楼".repeat(30)
            )
        }
        // 带截止时间：DDL 行每项多出 "(23:59)"，让长正文明确超过 500 字上限（刚好 500 不会截断）。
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

    // ==================== 数据陈旧提示（复用首页 shouldShowStaleSyncWarning 口径） ====================

    private val dayMs = 24L * 60L * 60L * 1000L

    private fun epochMsOf(now: LocalDateTime): Long =
        now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun staleWarningIsFirstLineAfterEightDaysAndTitleFormatIsUnchanged() {
        val now = LocalDateTime.of(2026, 8, 31, 7, 0)
        val briefing = buildDailyBriefing(
            snapshot(
                courses = listOf(course("早课")),
                lastSyncEpochMs = epochMsOf(now) - 8 * dayMs
            ),
            now
        )

        assertEquals("今日课程简报 · 第1周 · 8月31日 周一", briefing.title)
        assertEquals(
            "课表已 8 天未同步，以下安排可能已变，请打开海屿空间刷新。",
            briefing.body.lineSequence().first()
        )
        assertTrue("陈旧提示之后仍应保留原有简报正文", briefing.body.contains("今天有 1 节课"))
        assertEquals(1, Regex("未同步").findAll(briefing.body).count())
    }

    @Test
    fun staleWarningIsHiddenAtExactlySevenDaysUnknownEpochOrFutureTimestamp() {
        val now = LocalDateTime.of(2026, 8, 31, 7, 0)
        val nowMs = epochMsOf(now)
        val notStaleCases = listOf(
            "7 天整（必须严格 >7）" to (nowMs - 7 * dayMs),
            "lastSyncEpochMs=0" to 0L,
            "未来时间戳" to (nowMs + 5 * dayMs)
        )
        for ((label, lastSync) in notStaleCases) {
            val briefing = buildDailyBriefing(
                snapshot(courses = listOf(course("早课")), lastSyncEpochMs = lastSync),
                now
            )
            assertFalse("$label 不应出现陈旧提示：${briefing.body}", briefing.body.contains("未同步"))
            assertTrue("$label 仍应有正常正文", briefing.body.contains("今天有 1 节课"))
        }
    }

    @Test
    fun staleWarningIsHiddenOutsideTermOrWithoutCoursesOrForDemoData() {
        val beforeNow = LocalDateTime.of(2026, 8, 25, 7, 0)
        val beforeTerm = buildDailyBriefing(
            snapshot(
                courses = listOf(course("开学第一课")),
                lastSyncEpochMs = epochMsOf(beforeNow) - 30 * dayMs
            ),
            beforeNow
        )
        assertFalse("未开学不提示陈旧", beforeTerm.body.contains("未同步"))

        val afterNow = LocalDateTime.of(2026, 9, 21, 7, 0)
        val afterTerm = buildDailyBriefing(
            snapshot(
                courses = listOf(course("旧课程")),
                totalWeeks = 2,
                lastSyncEpochMs = epochMsOf(afterNow) - 30 * dayMs
            ),
            afterNow
        )
        assertFalse("假期中不提示陈旧", afterTerm.body.contains("未同步"))

        val now = LocalDateTime.of(2026, 8, 31, 7, 0)
        val staleAt = epochMsOf(now) - 8 * dayMs
        val noCourses = buildDailyBriefing(
            snapshot(courses = emptyList(), lastSyncEpochMs = staleAt),
            now
        )
        assertFalse("没有课程不提示陈旧", noCourses.body.contains("未同步"))

        val demo = buildDailyBriefing(
            snapshot(
                courses = listOf(course("示例课")),
                lastSyncEpochMs = staleAt,
                demoDataActive = true
            ),
            now
        )
        assertFalse("示例课表不提示真实数据陈旧", demo.body.contains("未同步"))
        assertTrue(demo.body.contains("今天有 1 节课"))
    }

    @Test
    fun longBriefingKeepsStaleWarningAtFirstLineAfterTruncation() {
        val now = LocalDateTime.of(2026, 8, 31, 7, 0)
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
                start = "%02d:00".format(index + 8),
                end = "%02d:00".format(index + 9),
                location = "考场$index" + "楼".repeat(30)
            )
        }
        // 带截止时间：DDL 行每项多出 "(23:59)"，让长正文明确超过 500 字上限（刚好 500 不会截断）。
        val tasks = (1..5).map { index -> task("作业$index" + "长".repeat(30), dueTime = "23:59") }

        val briefing = buildDailyBriefing(
            snapshot(
                courses = courses,
                exams = exams,
                tasks = tasks,
                lastSyncEpochMs = epochMsOf(now) - 8 * dayMs
            ),
            now
        )

        assertTrue("长正文应触发截断", briefing.body.endsWith("…"))
        assertTrue(
            "正文长度必须 ≤ $DAILY_BRIEFING_MAX_BODY_CHARS，实际 ${briefing.body.length}",
            briefing.body.length <= DAILY_BRIEFING_MAX_BODY_CHARS
        )
        assertEquals(
            "课表已 8 天未同步，以下安排可能已变，请打开海屿空间刷新。",
            briefing.body.lineSequence().first()
        )
        assertTrue(briefing.body.startsWith("课表已 8 天未同步"))
        assertTrue(briefing.body.contains("未同步"))
        assertTrue("截断后仍应保留课程/考试/DDL 的原摘要", briefing.body.contains("……等 7 项"))
        assertFalse("截断只应丢掉尾部内容", briefing.body.contains("未命名"))
    }

    @Test
    fun staleDaysAreCappedForVeryOldTimestampSoFirstLineStaysShort() {
        val now = LocalDateTime.of(2026, 8, 31, 7, 0)
        val briefing = buildDailyBriefing(
            snapshot(courses = listOf(course("早课")), lastSyncEpochMs = 1L),
            now
        )

        assertTrue(
            "超大天数应显示为 999+：${briefing.body.lineSequence().first()}",
            briefing.body.lineSequence().first().startsWith("课表已 999+ 天未同步，")
        )
        assertTrue(briefing.body.length <= DAILY_BRIEFING_MAX_BODY_CHARS)
    }

    @Test
    fun staleWarningFollowsCourseSyncTime_soGradesOrExamsOnlySyncDoesNotHideIt() {
        val now = LocalDateTime.of(2026, 8, 31, 7, 0)
        val nowMs = epochMsOf(now)
        val staleCoursesAt = nowMs - 8 * dayMs

        // 用户场景：课表 8 天没刷新，但刚点过「仅同步成绩」/「仅同步考试」——总 lastSyncEpochMs 变成刚刚，
        // 课表同步时刻仍是 8 天前 → 简报首行必须继续提示「课表已 8 天未同步」。
        val afterGradesOnly = buildDailyBriefing(
            snapshot(
                courses = listOf(course("早课")),
                lastSyncEpochMs = nowMs,
                lastCoursesSyncEpochMs = staleCoursesAt
            ),
            now
        )
        assertEquals(
            "课表已 8 天未同步，以下安排可能已变，请打开海屿空间刷新。",
            afterGradesOnly.body.lineSequence().first()
        )
        assertTrue(afterGradesOnly.body.contains("今天有 1 节课"))
        assertEquals(1, Regex("未同步").findAll(afterGradesOnly.body).count())

        // 旧数据升级（只有总同步时间、没有独立课表时刻）：回退到旧总时间，仍提示 8 天未同步。
        val legacy = buildDailyBriefing(
            snapshot(
                courses = listOf(course("早课")),
                lastSyncEpochMs = staleCoursesAt,
                lastCoursesSyncEpochMs = 0L
            ),
            now
        )
        assertEquals(
            "课表已 8 天未同步，以下安排可能已变，请打开海屿空间刷新。",
            legacy.body.lineSequence().first()
        )

        // 真实课表刚同步过（课表时刻=刚刚）：即使总时间字段还是旧的，也不报课表陈旧。
        val freshCourses = buildDailyBriefing(
            snapshot(
                courses = listOf(course("早课")),
                lastSyncEpochMs = staleCoursesAt,
                lastCoursesSyncEpochMs = nowMs - 2 * dayMs
            ),
            now
        )
        assertFalse(freshCourses.body.contains("未同步"))
        assertTrue(freshCourses.body.contains("今天有 1 节课"))

        // 示例态即使课表时刻陈旧也继续抑制。
        val demo = buildDailyBriefing(
            snapshot(
                courses = listOf(course("示例课")),
                lastSyncEpochMs = nowMs,
                lastCoursesSyncEpochMs = staleCoursesAt,
                demoDataActive = true
            ),
            now
        )
        assertFalse(demo.body.contains("未同步"))
    }

    private fun snapshot(
        courses: List<CourseItem> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        tasks: List<TodoTaskItem> = emptyList(),
        totalWeeks: Int = 20,
        lastSyncEpochMs: Long = 0L,
        lastCoursesSyncEpochMs: Long = 0L,
        demoDataActive: Boolean = false
    ): AppDataSnapshot = AppDataSnapshot(
        courses = courses,
        exams = exams,
        tasks = tasks,
        settings = AppSettings(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = termStart,
            totalWeeks = totalWeeks,
            lastSyncEpochMs = lastSyncEpochMs,
            lastCoursesSyncEpochMs = lastCoursesSyncEpochMs,
            demoDataActive = demoDataActive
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
        done: Boolean = false,
        dueTime: String = ""
    ): TodoTaskItem = TodoTaskItem(title = title, dueDate = due, isDone = done, dueTime = dueTime)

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
