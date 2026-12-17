package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.mergeSyncedGrades
import io.github.rex25415.haiyu.schedule.model.GradeItem
import org.junit.Assert.assertEquals
import org.junit.Test

class GradeSyncMergeTest {

    private fun grade(
        score: String = "92",
        examNature: String = "正常考试",
        breakdown: String = "",
        userMemo: String = "",
        id: String = "g"
    ) = GradeItem(
        id = id,
        academicYear = "2026-2027",
        semester = "第一学期",
        courseName = "海洋科学导论",
        score = score,
        gradePoint = 4.2,
        credit = 3.0,
        examNature = examNature,
        teacher = "张老师",
        breakdown = breakdown,
        userMemo = userMemo
    )

    @Test
    fun resyncUpdatesServerBreakdownButNeverOverwritesUserMemo() {
        val previous = grade(breakdown = "平时:90 · 期末:88", userMemo = "实验占30%，记得带计算器")
        val fresh = grade(breakdown = "平时:95 · 期末:92")

        val merged = mergeSyncedGrades(listOf(previous), listOf(fresh)).single()

        assertEquals("平时:95 · 期末:92", merged.breakdown)
        assertEquals("实验占30%，记得带计算器", merged.userMemo)
    }

    @Test
    fun retakeAndNormalAttemptKeepTheirOwnMemos() {
        val normal = grade(id = "n", examNature = "正常考试", userMemo = "初修备注")
        val retake = grade(id = "r", examNature = "补考", userMemo = "补考备注")
        val freshNormal = grade(id = "n2", examNature = "正常考试")
        val freshRetake = grade(id = "r2", examNature = "补考")

        val merged = mergeSyncedGrades(listOf(normal, retake), listOf(freshRetake, freshNormal))
        assertEquals("补考备注", merged[0].userMemo)
        assertEquals("初修备注", merged[1].userMemo)
    }

    @Test
    fun uniqueLooseMatchKeepsMemoWhenScoreOrTeacherChanges() {
        val previous = grade(score = "92", userMemo = "我的备注")
        val fresh = grade(score = "95").copy(teacher = "李老师")

        val merged = mergeSyncedGrades(listOf(previous), listOf(fresh)).single()

        assertEquals("我的备注", merged.userMemo)
    }

    @Test
    fun ambiguousLooseMatchesDoNotBorrowAnotherRecordsMemo() {
        val oldA = grade(score = "60", userMemo = "A 的备注", id = "a")
        val oldB = grade(score = "70", userMemo = "B 的备注", id = "b")
        val fresh = grade(score = "80", id = "new")

        val merged = mergeSyncedGrades(listOf(oldA, oldB), listOf(fresh)).single()

        assertEquals("", merged.userMemo)
    }

    @Test
    fun blankFreshBreakdownBackfillsPreviousValue() {
        val previous = grade(breakdown = "平时:90", userMemo = "备注")
        val fresh = grade(breakdown = "")

        val merged = mergeSyncedGrades(listOf(previous), listOf(fresh)).single()

        assertEquals("平时:90", merged.breakdown)
        assertEquals("备注", merged.userMemo)
    }
}
