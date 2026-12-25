package io.github.rex25415.haiyu.schedule.ui

import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.ui.components.formatExamScheduleDisplay
import io.github.rex25415.haiyu.schedule.ui.screens.examsTabTitle
import io.github.rex25415.haiyu.schedule.ui.screens.pendingExamsCount
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/**
 * 第 14 轮 `pod-edu-acad-craft` 纯逻辑回归单测：
 * - EA-20：考试时间带星期几格式化与解析失败回退；
 * - EA-21：考试 Tab 待考场次口径（与作业 Tab 一致，全部结束时不显示数字）。
 */
class EduAcadCraftLogicTest {

    @Test
    fun formatExamScheduleDisplay_includesWeekdayAndRangeWhenParsed() {
        val start = LocalDateTime.of(2026, 6, 15, 9, 0) // Monday
        val end = LocalDateTime.of(2026, 6, 15, 11, 0)
        assertEquals(
            "06月15日 周一 · 09:00–11:00",
            formatExamScheduleDisplay("2026-06-15(09:00-11:00)", start, end)
        )
        assertEquals(
            "06月15日 周一 · 09:00",
            formatExamScheduleDisplay("2026-06-15(09:00)", start, null)
        )
    }

    @Test
    fun formatExamScheduleDisplay_fallsBackGracefullyWhenUnparseableOrBlank() {
        assertEquals(
            "时间待教务公布",
            formatExamScheduleDisplay("时间待教务公布", null, null)
        )
        assertEquals(
            "时间未公布",
            formatExamScheduleDisplay("", null, null)
        )
        assertEquals(
            "考试周 待通知",
            formatExamScheduleDisplay("考试周（待通知）", null, null)
        )
    }

    @Test
    fun pendingExamsCount_excludesOnlyFinishedExamsAndUpdatesTabTitle() {
        val now = LocalDateTime.of(2026, 6, 15, 10, 0)
        val mixed = listOf(
            ExamItem(id = "past", courseName = "已考科目A", examTimeRaw = "2026-06-10(09:00-11:00)"),
            ExamItem(id = "pastMorning", courseName = "已考科目B", examTimeRaw = "2026-06-15(08:00-09:30)"),
            ExamItem(id = "ongoing", courseName = "进行中科目", examTimeRaw = "2026-06-15(09:00-11:00)"),
            ExamItem(id = "upcoming", courseName = "待考科目", examTimeRaw = "2026-06-20(14:30-16:30)"),
            ExamItem(id = "undated", courseName = "待定科目", examTimeRaw = "待定")
        )
        val count = pendingExamsCount(mixed, now)
        assertEquals(3, count)
        assertEquals("考试(3)", examsTabTitle(count))

        val allPast = listOf(
            ExamItem(id = "p1", courseName = "历史科目A", examTimeRaw = "2026-06-10(09:00-11:00)"),
            ExamItem(id = "p2", courseName = "历史科目B", examTimeRaw = "2026-06-12(09:00-11:00)")
        )
        val pastPending = pendingExamsCount(allPast, now)
        assertEquals(0, pastPending)
        assertEquals("考试", examsTabTitle(pastPending))

        assertEquals(0, pendingExamsCount(emptyList(), now))
        assertEquals("考试", examsTabTitle(0))
    }
}
