package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.widget.nextWidgetRefreshAt
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/**
 * F2：小组件下一次定时刷新时刻的纯函数策略（全部合成数据）。
 * 锁住：无课考试日 00:05→开考时刻、开考后→结束+1min、结束后→次日 00:05；
 * 今日课程与真实考试取最早候选；倒数日忽略；跨零点/明日考试走次日 00:05；
 * 非法考试文本与学期外课程不抛异常。
 */
class WidgetRefreshPolicyTest {

    private val baseSettings = AppSettings(
        campus = GdouCampus.HAIBIN,
        semesterStartDate = "2026-08-31",
        totalWeeks = 20
    )

    private fun course(
        day: Int = 1,
        start: Int = 3,
        end: Int = 4,
        weeks: List<Int> = (1..16).toList()
    ) = CourseItem(
        name = "电路原理",
        teacher = "陈老师",
        location = "实验楼401",
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks
    )

    private fun exam(
        name: String = "期末考试",
        raw: String = "2026-09-07(09:00-11:00)",
        type: String = "期末考试"
    ) = ExamItem(
        courseName = name,
        examTimeRaw = raw,
        location = "考场A",
        seatNumber = "1",
        examType = type
    )

    private fun snapshot(
        courses: List<CourseItem> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        settings: AppSettings = baseSettings
    ) = AppDataSnapshot(courses = courses, exams = exams, settings = settings)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int = 0): LocalDateTime =
        LocalDateTime.of(y, m, d, h, min, s)

    @Test
    fun noClassExamDay_refreshesAtExamStartThenEndPlusOne_minute_thenNextMidnight() {
        val snap = snapshot(exams = listOf(exam(raw = "2026-09-07(09:00-11:00)")))

        // 无课考试日 now=00:05 → 开考时刻。
        assertEquals(at(2026, 9, 7, 9, 0), nextWidgetRefreshAt(snap, at(2026, 9, 7, 0, 5)))
        assertEquals(at(2026, 9, 7, 9, 0), nextWidgetRefreshAt(snap, at(2026, 9, 7, 8, 59, 59)))
        // 开考当刻起为进行中：下一跳是结束+1min。
        assertEquals(at(2026, 9, 7, 11, 1), nextWidgetRefreshAt(snap, at(2026, 9, 7, 9, 0)))
        assertEquals(at(2026, 9, 7, 11, 1), nextWidgetRefreshAt(snap, at(2026, 9, 7, 9, 30)))
        // 结束当刻（11:00）仍为进行中，11:01 才切 ENDED。
        assertEquals(at(2026, 9, 7, 11, 1), nextWidgetRefreshAt(snap, at(2026, 9, 7, 11, 0)))
        // 已到结束+1min 或之后：次日 00:05 兜底。
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 11, 1)))
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 11, 2)))
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 23, 59)))
    }

    @Test
    fun coursesAndRealExams_takeEarliestTransition() {
        // HAIBIN 第 3-4 节 → 10:05-11:35（与 WidgetRenderModelsTest 既有断言一致）；考试 09:00-10:00。
        val snap = snapshot(
            courses = listOf(course()),
            exams = listOf(exam(raw = "2026-09-07(09:00-10:00)"))
        )
        assertEquals(at(2026, 9, 7, 9, 0), nextWidgetRefreshAt(snap, at(2026, 9, 7, 0, 5)))
        // 开考后：考试结束刷新 10:01 早于课程开始 10:05。
        assertEquals(at(2026, 9, 7, 10, 1), nextWidgetRefreshAt(snap, at(2026, 9, 7, 9, 30)))
        // 考试结束后：课程开始 10:05。
        assertEquals(at(2026, 9, 7, 10, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 10, 2)))
        // 上课中：课程结束+1min 11:36。
        assertEquals(at(2026, 9, 7, 11, 36), nextWidgetRefreshAt(snap, at(2026, 9, 7, 10, 30)))
        // 下课后：次日 00:05。
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 11, 36)))
    }

    @Test
    fun examEndBeforeCourseEnd_isPickedWhenSooner() {
        // 课程 10:05-11:35（结束刷新 11:36）vs 考试 09:00-11:00（结束刷新 11:01）。
        val snap = snapshot(
            courses = listOf(course()),
            exams = listOf(exam(raw = "2026-09-07(09:00-11:00)"))
        )
        assertEquals(at(2026, 9, 7, 9, 0), nextWidgetRefreshAt(snap, at(2026, 9, 7, 0, 5)))
        assertEquals(at(2026, 9, 7, 10, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 9, 30)))
        assertEquals(at(2026, 9, 7, 11, 1), nextWidgetRefreshAt(snap, at(2026, 9, 7, 10, 10)))
        assertEquals(at(2026, 9, 7, 11, 36), nextWidgetRefreshAt(snap, at(2026, 9, 7, 11, 5)))
    }

    @Test
    fun countdownOnlyExams_areIgnored() {
        val countdownOnly = listOf(
            exam(name = "国庆放假", raw = "2026-09-07(09:00-11:00)", type = "放假倒数日"),
            exam(name = "校庆纪念日", raw = "2026-09-07(10:00-12:00)", type = "纪念日"),
            exam(name = "假期", raw = "2026-09-07(14:00-16:00)", type = "放假")
        )
        val snap = snapshot(exams = countdownOnly)
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 0, 5)))
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(snap, at(2026, 9, 7, 9, 30)))

        // 同一天还有真实考试时，只按真实考试排刷新点。
        val realLater = exam(name = "真实考试", raw = "2026-09-07(15:00-17:00)")
        val mixed = snapshot(exams = countdownOnly + realLater)
        assertEquals(at(2026, 9, 7, 15, 0), nextWidgetRefreshAt(mixed, at(2026, 9, 7, 0, 5)))
        assertEquals(at(2026, 9, 7, 17, 1), nextWidgetRefreshAt(mixed, at(2026, 9, 7, 15, 0)))
    }

    @Test
    fun tomorrowExamAndCrossMidnightCandidates_fallBackToNextMidnight() {
        val tomorrow = exam(raw = "2026-09-08(09:00-11:00)")
        assertEquals(
            at(2026, 9, 8, 0, 5),
            nextWidgetRefreshAt(snapshot(exams = listOf(tomorrow)), at(2026, 9, 7, 23, 0))
        )
        assertEquals(
            at(2026, 9, 8, 0, 5),
            nextWidgetRefreshAt(snapshot(exams = listOf(tomorrow)), at(2026, 9, 7, 0, 5))
        )

        // 结束+1min 跨到次日 00:00 的晚场考试：不进入今日候选，走次日 00:05。
        val late = exam(raw = "2026-09-07(22:00-23:59)")
        assertEquals(
            at(2026, 9, 8, 0, 5),
            nextWidgetRefreshAt(snapshot(exams = listOf(late)), at(2026, 9, 7, 23, 30))
        )
        assertEquals(
            at(2026, 9, 8, 0, 5),
            nextWidgetRefreshAt(snapshot(exams = listOf(late)), at(2026, 9, 7, 23, 59))
        )
        // 同日结束的晚场仍可精确刷新到 23:01。
        val evening = exam(raw = "2026-09-07(21:00-23:00)")
        assertEquals(
            at(2026, 9, 7, 23, 1),
            nextWidgetRefreshAt(snapshot(exams = listOf(evening)), at(2026, 9, 7, 21, 30))
        )
    }

    @Test
    fun invalidExamDataAndOutOfTermCourses_doNotCrash() {
        val bad = snapshot(
            exams = listOf(
                exam(raw = ""),
                exam(raw = "时间待定"),
                exam(raw = "2026-13-40(09:00-11:00)")
            )
        )
        assertEquals(at(2026, 9, 8, 0, 5), nextWidgetRefreshAt(bad, at(2026, 9, 7, 0, 5)))

        // 开学前（学期自 2026-08-31 周一开始）：今日课程不参与刷新，仍走次日 00:05。
        val preTerm = snapshot(courses = listOf(course()))
        assertEquals(at(2026, 8, 30, 0, 5), nextWidgetRefreshAt(preTerm, at(2026, 8, 29, 10, 0)))
    }
}
