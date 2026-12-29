package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.widget.WidgetExamPhase
import io.github.rex25415.haiyu.schedule.widget.buildCountdownWidgetModel
import io.github.rex25415.haiyu.schedule.widget.buildTodayWidgetModel
import io.github.rex25415.haiyu.schedule.widget.examPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * WP-B C3：Today / Countdown 的纯渲染模型（全部合成数据）。
 * 重点锁住：考试进行中保留到结束时间、角标「进行中」、Today 页脚「今日开考→进行中→结束移除」、
 * 跨零点边界、空态/未同步/开学前后/>4 节截断，以及倒计时排序与 DDL 既有口径不回退。
 */
class WidgetRenderModelsTest {

    private val baseSettings = AppSettings(
        campus = GdouCampus.HAIBIN,
        semesterStartDate = "2026-08-31",
        totalWeeks = 20
    )

    private fun course(
        name: String = "电路原理",
        teacher: String = "陈老师",
        location: String = "实验楼401",
        day: Int = 1,
        start: Int = 3,
        end: Int = 4,
        weeks: List<Int> = (1..16).toList()
    ) = CourseItem(
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks
    )

    private fun exam(
        name: String = "哨兵考试",
        raw: String = "2026-09-07(09:00-11:00)",
        location: String = "考场A",
        seat: String = "1",
        type: String = "期末考试",
        pinned: Boolean = false
    ) = ExamItem(
        courseName = name,
        examTimeRaw = raw,
        location = location,
        seatNumber = seat,
        examType = type,
        isPinned = pinned
    )

    private fun task(
        title: String = "作业",
        course: String = "电路原理",
        due: String = "2026-09-07",
        done: Boolean = false
    ) = TodoTaskItem(title = title, courseName = course, dueDate = due, isDone = done)

    private fun snapshot(
        courses: List<CourseItem> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        tasks: List<TodoTaskItem> = emptyList(),
        settings: AppSettings = baseSettings
    ) = AppDataSnapshot(courses = courses, exams = exams, tasks = tasks, settings = settings)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int = 0): LocalDateTime =
        LocalDateTime.of(y, m, d, h, min, s)

    // ------------------------------------------------------------ examPhase

    @Test
    fun examPhase_usesBothStartAndEndBoundaries() {
        val raw = "2026-09-07(09:00-11:00)"
        assertEquals(WidgetExamPhase.UPCOMING, examPhase(raw, at(2026, 9, 7, 8, 59, 59)))
        assertEquals(WidgetExamPhase.IN_PROGRESS, examPhase(raw, at(2026, 9, 7, 9, 0)))
        assertEquals(WidgetExamPhase.IN_PROGRESS, examPhase(raw, at(2026, 9, 7, 10, 30)))
        // 结束当刻仍算进行中，过 1 秒才算结束
        assertEquals(WidgetExamPhase.IN_PROGRESS, examPhase(raw, at(2026, 9, 7, 11, 0)))
        assertEquals(WidgetExamPhase.ENDED, examPhase(raw, at(2026, 9, 7, 11, 0, 1)))
        assertEquals(WidgetExamPhase.ENDED, examPhase(raw, at(2026, 9, 8, 0, 0)))
        assertNull(examPhase("", at(2026, 9, 7, 10, 0)))
        assertNull(examPhase("时间待定", at(2026, 9, 7, 10, 0)))
    }

    // ------------------------------------------------------------ Countdown

    @Test
    fun countdown_keepsInProgressExamUntilEnd_thenRemovesIt() {
        val snap = snapshot(
            exams = listOf(exam(name = "数据结构", raw = "2026-09-07(09:00-11:00)", location = "教101", seat = "18"))
        )

        val before = buildCountdownWidgetModel(snap, at(2026, 9, 7, 8, 30))
        assertEquals("共 1 项", before.totalLabel)
        val beforeRow = before.rows.single()
        assertEquals("今日考", beforeRow.badgeText)
        assertEquals("考试｜数据结构", beforeRow.titleText)
        assertTrue(beforeRow.subText.contains("教101") && beforeRow.subText.contains("18座"))

        // 开考后不再消失：进行中角标，标题/地点/座位仍在
        val during = buildCountdownWidgetModel(snap, at(2026, 9, 7, 9, 0, 1))
        assertEquals("共 1 项", during.totalLabel)
        val duringRow = during.rows.single()
        assertEquals("进行中", duringRow.badgeText)
        assertEquals("考试｜数据结构", duringRow.titleText)
        assertTrue(duringRow.subText.contains("教101") && duringRow.subText.contains("18座"))

        // 结束当刻（11:00:00）仍保留，1 秒后移除且计数归零
        assertEquals("进行中", buildCountdownWidgetModel(snap, at(2026, 9, 7, 11, 0)).rows.single().badgeText)
        val after = buildCountdownWidgetModel(snap, at(2026, 9, 7, 11, 0, 1))
        assertEquals("共 0 项", after.totalLabel)
        assertTrue(after.rows.isEmpty())
        assertTrue(after.visibleRows.isEmpty())
    }

    @Test
    fun countdown_crossesMidnightForExamStatus() {
        val tomorrowExam = snapshot(exams = listOf(exam(name = "大学物理", raw = "2026-09-08(14:00-16:00)")))
        assertEquals("明天考", buildCountdownWidgetModel(tomorrowExam, at(2026, 9, 7, 10, 0)).rows.single().badgeText)
        assertEquals("进行中", buildCountdownWidgetModel(tomorrowExam, at(2026, 9, 8, 14, 30)).rows.single().badgeText)
        assertTrue(buildCountdownWidgetModel(tomorrowExam, at(2026, 9, 8, 16, 0, 1)).rows.isEmpty())

        // 23:59 结束的晚场：当日 23:59 仍进行中，次日 00:00 已结束
        val lateExam = snapshot(exams = listOf(exam(name = "晚场考试", raw = "2026-09-07(22:00-23:59)")))
        assertEquals("进行中", buildCountdownWidgetModel(lateExam, at(2026, 9, 7, 23, 59)).rows.single().badgeText)
        assertTrue(buildCountdownWidgetModel(lateExam, at(2026, 9, 8, 0, 0)).rows.isEmpty())
    }

    @Test
    fun countdown_sortsPinnedThenInProgressThenDays_andCountsAllRows() {
        val snap = snapshot(
            exams = listOf(
                exam(name = "后天考试", raw = "2026-09-09(09:00-11:00)"),
                exam(name = "进行中考试", raw = "2026-09-07(09:00-11:00)"),
                exam(name = "今天晚些", raw = "2026-09-07(16:00-18:00)"),
                exam(name = "置顶倒数", raw = "2026-09-12(09:00-11:00)", type = "放假", pinned = true)
            ),
            tasks = listOf(
                task(title = "昨天截止", due = "2026-09-06"),
                task(title = "今天交的", due = "2026-09-07"),
                task(title = "明天交的", due = "2026-09-08")
            )
        )
        val model = buildCountdownWidgetModel(snap, at(2026, 9, 7, 10, 0))
        assertEquals(7, model.totalCount)
        assertEquals("共 7 项", model.totalLabel)
        assertEquals("只展示前 3 行", 3, model.visibleRows.size)

        val titles = model.rows.map { it.titleText }
        val badges = model.rows.map { it.badgeText }
        // 置顶最前；进行中考试紧随其后（即使存在逾期的负数 DDL，正在进行中的考试也排最前）
        assertEquals("置顶｜置顶倒数", titles[0])
        assertEquals("考试｜进行中考试", titles[1])
        assertEquals("进行中", badges[1])
        // 其余按既有 sortDays 口径：逾期(-1) → 今天(0) → 明天(1) → 后天(2)，同值保持输入顺序
        assertEquals("DDL｜昨天截止", titles[2])
        assertEquals("逾期1天", badges[2])
        assertEquals("考试｜今天晚些", titles[3])
        assertEquals("今日考", badges[3])
        assertEquals("DDL｜今天交的", titles[4])
        assertEquals("今天交", badges[4])
        assertEquals("DDL｜明天交的", titles[5])
        assertEquals("明天交", badges[5])
        assertEquals("考试｜后天考试", titles[6])
        assertEquals("剩2天", badges[6])
    }

    @Test
    fun countdown_countdownOnlyItemsUseCountdownBadges_notExamWording() {
        val snap = snapshot(
            exams = listOf(
                exam(name = "今天倒数", raw = "2026-09-07(09:00-11:00)", type = "放假倒数日"),
                exam(name = "明天倒数", raw = "2026-09-08(09:00-11:00)", type = "纪念日"),
                exam(name = "五天后倒数", raw = "2026-09-12(09:00-11:00)", type = "倒数日")
            )
        )
        val before = buildCountdownWidgetModel(snap, at(2026, 9, 7, 8, 0))
        assertEquals(3, before.totalCount)
        assertEquals("共 3 项", before.totalLabel)
        assertEquals(listOf("今天", "明天", "剩5天"), before.rows.map { it.badgeText })
        assertEquals(
            listOf("倒数｜今天倒数", "倒数｜明天倒数", "倒数｜五天后倒数"),
            before.rows.map { it.titleText }
        )
        before.rows.forEach { row ->
            assertFalse("倒数日角标不得出现考试语义：${row.badgeText}", row.badgeText.contains("考"))
        }

        // 进行中的倒数日（同一天内 09:00-11:00）仍用倒数语义，不能显示「进行中」。
        val during = buildCountdownWidgetModel(snap, at(2026, 9, 7, 10, 0))
        assertEquals("今天", during.rows.first { it.titleText == "倒数｜今天倒数" }.badgeText)
        assertEquals("明天", during.rows.first { it.titleText == "倒数｜明天倒数" }.badgeText)
        assertTrue(during.rows.none { it.badgeText.contains("考") || it.badgeText == "进行中" })
        // 倒数日的排序/置顶/总数口径不变：仍按既有 sortDays 参与排序与计数。
        assertEquals(3, during.totalCount)
        assertEquals(listOf("倒数｜今天倒数", "倒数｜明天倒数", "倒数｜五天后倒数"), during.rows.map { it.titleText })
    }

    @Test
    fun countdown_realExamBadgesRemainUnchanged() {
        val snap = snapshot(
            exams = listOf(
                exam(name = "今天考试", raw = "2026-09-07(09:00-11:00)"),
                exam(name = "明天考试", raw = "2026-09-08(09:00-11:00)"),
                exam(name = "后天考试", raw = "2026-09-09(09:00-11:00)")
            )
        )
        val before = buildCountdownWidgetModel(snap, at(2026, 9, 7, 8, 0))
        assertEquals(listOf("今日考", "明天考", "剩2天"), before.rows.map { it.badgeText })
        assertEquals(
            listOf("考试｜今天考试", "考试｜明天考试", "考试｜后天考试"),
            before.rows.map { it.titleText }
        )
        val during = buildCountdownWidgetModel(snap, at(2026, 9, 7, 10, 0))
        assertEquals("进行中", during.rows.first { it.titleText == "考试｜今天考试" }.badgeText)
        assertEquals("明天考", during.rows.first { it.titleText == "考试｜明天考试" }.badgeText)
    }

    @Test
    fun countdown_skipsUnparseableBlankDoneAndKeepsDdlBadges() {
        val snap = snapshot(
            exams = listOf(exam(raw = ""), exam(raw = "待定")),
            tasks = listOf(
                task(title = "无截止", due = ""),
                task(title = "坏日期", due = "not-a-date"),
                task(title = "已完成", due = "2026-09-07", done = true),
                task(title = "有效DDL", due = "2026-09-07")
            )
        )
        val model = buildCountdownWidgetModel(snap, at(2026, 9, 7, 10, 0))
        assertEquals(1, model.totalCount)
        val row = model.rows.single()
        assertEquals("DDL｜有效DDL", row.titleText)
        assertEquals("今天交", row.badgeText)
        assertTrue(row.subText.contains("电路原理") && row.subText.contains("截止 2026-09-07"))

        // 空快照：计数 0、无行
        val empty = buildCountdownWidgetModel(snapshot(), at(2026, 9, 7, 10, 0))
        assertEquals("共 0 项", empty.totalLabel)
        assertTrue(empty.rows.isEmpty())
    }

    @Test
    fun countdown_urgencyClassifierMatchesExamAndDdlTiers() {
        listOf("进行中", "今日考", "明天考", "今天交", "明天交", "逾期1天", "逾期12天").forEach { badge ->
            assertTrue("expected urgent for $badge", io.github.rex25415.haiyu.schedule.widget.isUrgentCountdownBadge(badge))
        }
        listOf("今天", "明天", "剩2天", "剩14天", "示例").forEach { badge ->
            assertFalse("expected calm for $badge", io.github.rex25415.haiyu.schedule.widget.isUrgentCountdownBadge(badge))
        }
    }

    // ------------------------------------------------------------ Today

    @Test
    fun today_unsyncedAndTermPhaseEmptyStates() {
        val empty = buildTodayWidgetModel(snapshot(), at(2026, 9, 7, 9, 0))
        assertEquals("海屿空间 · 9/7 周一", empty.headerTitle)
        assertEquals("待同步", empty.weekBadge)
        assertTrue(empty.emptyText!!.contains("尚未同步课表"))
        assertTrue(empty.rows.isEmpty())
        assertNull(empty.footerText)

        val c = course()
        val before = buildTodayWidgetModel(snapshot(courses = listOf(c)), at(2026, 8, 29, 10, 0))
        assertEquals("海屿空间 · 8/29 周六", before.headerTitle)
        assertEquals("未开学", before.weekBadge)
        assertTrue(before.emptyText!!.contains("距离开学还有 2 天"))
        assertNull(before.footerText)

        val after = buildTodayWidgetModel(snapshot(courses = listOf(c)), at(2027, 2, 1, 10, 0))
        assertEquals("假期中", after.weekBadge)
        assertTrue(after.emptyText!!.contains("本学期已结束"))
    }

    @Test
    fun today_statusPrefixes_tomorrowPreview_andNoClassEmpty() {
        val c = course()
        val snap = snapshot(courses = listOf(c))

        val beforeClass = buildTodayWidgetModel(snap, at(2026, 9, 7, 9, 0))
        assertEquals("海屿空间 · 9/7 周一", beforeClass.headerTitle)
        assertEquals("第2周", beforeClass.weekBadge)
        assertNull(beforeClass.emptyText)
        val row = beforeClass.rows.single()
        assertEquals("10:05", row.startTime)
        assertEquals("11:35", row.endTime)
        assertEquals("电路原理", row.titleText)
        assertTrue(row.subText.contains("实验楼401"))
        assertTrue(row.subText.contains("陈老师"))
        assertTrue(row.subText.contains("错峰"))
        assertNull(beforeClass.footerText)

        // 上课中 → ● 前缀
        assertEquals("● 电路原理", buildTodayWidgetModel(snap, at(2026, 9, 7, 10, 20)).rows.single().titleText)

        // 下课后且明天无课 → 已上完空态
        val afterClass = buildTodayWidgetModel(snap, at(2026, 9, 7, 12, 0))
        assertTrue(afterClass.rows.isEmpty())
        assertEquals("今日 1 节课已全部上完，明天也无课~", afterClass.emptyText)

        // 周一晚 → 明日预告（周二课）
        val tue = course(name = "大学物理", day = 2, start = 1, end = 2, location = "教学楼305", teacher = "")
        val preview = buildTodayWidgetModel(snapshot(courses = listOf(c, tue)), at(2026, 9, 7, 21, 0))
        assertEquals("明日预告 · 9/8 周二", preview.headerTitle)
        assertEquals("明日早课", preview.weekBadge)
        assertEquals("大学物理", preview.rows.single().titleText)
        assertTrue(preview.rows.single().subText.startsWith("教学楼305"))
        assertNull(preview.footerText)

        // 今天与明天都无课（唯一课程在周三）
        val wed = course(name = "周三课", day = 3, start = 1, end = 2)
        val none = buildTodayWidgetModel(snapshot(courses = listOf(wed)), at(2026, 9, 7, 21, 30))
        assertEquals("海屿空间 · 9/7 周一", none.headerTitle)
        assertEquals("第2周", none.weekBadge)
        assertEquals("今天与明天都没有课，在海滨校区好好放松一下~", none.emptyText)
    }

    @Test
    fun today_moreThanFourCourses_showsFourAndRemainingFooter() {
        val five = (1..5).map { i ->
            course(
                name = "课程$i",
                teacher = "",
                location = "教室$i",
                day = 1,
                start = (i - 1) * 2 + 1,
                end = i * 2
            )
        }
        val model = buildTodayWidgetModel(snapshot(courses = five), at(2026, 9, 7, 7, 0))
        assertEquals(5, model.rows.size)
        assertEquals(4, model.visibleRows.size)
        assertEquals("还有 1 节课，点击查看全部 →", model.footerText)
        assertTrue(model.rows.none { it.titleText.startsWith("✓") })

        // 全部上完且明天无课
        val done = buildTodayWidgetModel(snapshot(courses = five), at(2026, 9, 7, 23, 0))
        assertTrue(done.rows.isEmpty())
        assertEquals("今日 5 节课已全部上完，明天也无课~", done.emptyText)
    }

    @Test
    fun today_footerShowsExamToday_thenInProgress_untilEnd() {
        val snap = snapshot(
            courses = listOf(course()), // 10:05-11:35，保证 rows 非空（页脚只在 1–4 行时出现）
            exams = listOf(exam(name = "高等数学", raw = "2026-09-07(09:00-11:00)"))
        )
        assertEquals("近期考试：高等数学（今日开考）", buildTodayWidgetModel(snap, at(2026, 9, 7, 8, 30)).footerText)
        assertEquals("近期考试：高等数学（进行中）", buildTodayWidgetModel(snap, at(2026, 9, 7, 9, 30)).footerText)
        // 结束当刻 11:00:00 仍为进行中；11:00:01 之后移除（无其它考试 → 页脚隐藏）
        assertEquals("近期考试：高等数学（进行中）", buildTodayWidgetModel(snap, at(2026, 9, 7, 11, 0)).footerText)
        assertNull(buildTodayWidgetModel(snap, at(2026, 9, 7, 11, 0, 1)).footerText)
    }

    @Test
    fun today_footer14DayWindow_skipsEndedAndPicksNext() {
        val c = course()
        val in14 = exam(name = "十四天后", raw = "2026-09-21(09:00-11:00)")
        assertEquals(
            "近期考试：十四天后（剩14天）",
            buildTodayWidgetModel(snapshot(courses = listOf(c), exams = listOf(in14)), at(2026, 9, 7, 9, 0)).footerText
        )
        val in15 = exam(name = "十五天后", raw = "2026-09-22(09:00-11:00)")
        assertNull(buildTodayWidgetModel(snapshot(courses = listOf(c), exams = listOf(in15)), at(2026, 9, 7, 9, 0)).footerText)

        // 已结束的考试不再占据“最近一场”，页脚切到下一场
        val ended = exam(name = "已结束", raw = "2026-09-07(06:00-08:00)")
        val next = exam(name = "下一场", raw = "2026-09-10(09:00-11:00)")
        assertEquals(
            "近期考试：下一场（剩3天）",
            buildTodayWidgetModel(snapshot(courses = listOf(c), exams = listOf(ended, next)), at(2026, 9, 7, 9, 0)).footerText
        )
    }

    @Test
    fun today_footerSkipsCountdownOnlyExams_andPicksRealExamEvenIfFarther() {
        val c = course()
        val countdownNear = exam(name = "放假倒计时", raw = "2026-09-08(09:00-11:00)", type = "放假倒数日")
        val countdownToday = exam(name = "纪念日倒数", raw = "2026-09-07(09:00-11:00)", type = "纪念日")
        val real = exam(name = "概率论考试", raw = "2026-09-10(09:00-11:00)")

        // 倒数日比真实考试更近：页脚跳过倒数日，落到真实考试。
        assertEquals(
            "近期考试：概率论考试（剩3天）",
            buildTodayWidgetModel(
                snapshot(courses = listOf(c), exams = listOf(countdownNear, countdownToday, real)),
                at(2026, 9, 7, 9, 0)
            ).footerText
        )
        // 只有倒数日：页脚隐藏。
        assertNull(
            buildTodayWidgetModel(
                snapshot(courses = listOf(c), exams = listOf(countdownNear, countdownToday)),
                at(2026, 9, 7, 9, 0)
            ).footerText
        )
        // 倒数日进行中也不能占页脚；真实考试在 14 天窗外时页脚仍为 null。
        val realOutsideWindow = exam(name = "远处考试", raw = "2026-09-22(09:00-11:00)")
        assertNull(
            buildTodayWidgetModel(
                snapshot(courses = listOf(c), exams = listOf(countdownToday, realOutsideWindow)),
                at(2026, 9, 7, 10, 0)
            ).footerText
        )
    }

    @Test
    fun crossDayBoundary_updatesTodayHeader_wrapTomorrowPreview_andDdlBadge() {
        val mon = course(name = "周一课", day = 1)
        val tue = course(name = "周二课", day = 2, start = 1, end = 2)
        val snap = snapshot(
            courses = listOf(mon, tue),
            tasks = listOf(task(title = "今晚截止", course = "", due = "2026-09-07"))
        )

        val beforeMidnight = at(2026, 9, 7, 23, 59)
        // 周一 23:59：今日仅剩已结束的周一课 → 显示明日预告
        assertEquals("明日预告 · 9/8 周二", buildTodayWidgetModel(snap, beforeMidnight).headerTitle)
        assertEquals("今天交", buildCountdownWidgetModel(snap, beforeMidnight).rows.single().badgeText)

        val afterMidnight = at(2026, 9, 8, 0, 1)
        val todayAfter = buildTodayWidgetModel(snap, afterMidnight)
        assertEquals("海屿空间 · 9/8 周二", todayAfter.headerTitle)
        assertEquals("第2周", todayAfter.weekBadge)
        assertEquals("周二课", todayAfter.rows.single().titleText)
        // 跨零点后 DDL 从“今天交”变成“逾期1天”
        val countdownAfter = buildCountdownWidgetModel(snap, afterMidnight)
        assertEquals("逾期1天", countdownAfter.rows.single().badgeText)
    }
}
