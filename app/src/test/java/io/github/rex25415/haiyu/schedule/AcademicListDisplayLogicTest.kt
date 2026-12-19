package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.ui.components.GRADES_PRIVACY_HIDE_LABEL
import io.github.rex25415.haiyu.schedule.ui.components.GRADES_PRIVACY_ONCE_TEXT
import io.github.rex25415.haiyu.schedule.ui.components.GpaCalcMode
import io.github.rex25415.haiyu.schedule.ui.components.SupersededGradeInfo
import io.github.rex25415.haiyu.schedule.ui.components.compactGradeDedupHint
import io.github.rex25415.haiyu.schedule.ui.components.deduplicateEffectiveGrades
import io.github.rex25415.haiyu.schedule.ui.components.examPastFoldActionLabel
import io.github.rex25415.haiyu.schedule.ui.components.examPastFoldSubtitle
import io.github.rex25415.haiyu.schedule.ui.components.examPastFoldTitle
import io.github.rex25415.haiyu.schedule.ui.components.gpaDedupDetailLines
import io.github.rex25415.haiyu.schedule.ui.components.gpaDedupStripText
import io.github.rex25415.haiyu.schedule.ui.components.gpaDedupSummaryText
import io.github.rex25415.haiyu.schedule.ui.components.gradeDedupFullExplanation
import io.github.rex25415.haiyu.schedule.ui.components.gradeInlineExtras
import io.github.rex25415.haiyu.schedule.ui.components.gradeMetaLine
import io.github.rex25415.haiyu.schedule.ui.components.planExamSections
import io.github.rex25415.haiyu.schedule.ui.components.sortAcademicExams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * v5 成绩 / 考试页「扫读减重」的纯展示逻辑单测：
 * - 成绩卡短去重标签保留关键提示，完整原文在详情弹窗仍可达；
 * - 成绩卡 meta / 分项 / 备注的紧凑展示不丢字段；
 * - GPA 去重说明三种口径原文不变、单行摘要与详情弹窗文案正确；
 * - 考试分区（待考 / 已结束折叠）沿用原「已结束」判定，折叠行文案与无障碍操作标签正确；
 * - 隐私条关键文案常量不变。
 */
class AcademicListDisplayLogicTest {

    private fun grade(
        id: String,
        name: String = "课程$id",
        score: String = "80",
        gradePoint: Double = 3.0,
        credit: Double = 3.0,
        courseType: String = "必修",
        examNature: String = "正常考试",
        teacher: String = "",
        breakdown: String = "",
        userMemo: String = "",
        academicYear: String = "2025-2026",
        semester: String = "第一学期"
    ) = GradeItem(
        id = id,
        academicYear = academicYear,
        semester = semester,
        courseName = name,
        score = score,
        gradePoint = gradePoint,
        credit = credit,
        courseType = courseType,
        examNature = examNature,
        teacher = teacher,
        breakdown = breakdown,
        userMemo = userMemo
    )

    // -----------------------------------------------------------------------
    // 成绩卡：短去重标签 + 详情完整说明
    // -----------------------------------------------------------------------

    @Test
    fun compactGradeDedupHint_keepsHintAndFullExplanationKeepsOriginalWording() {
        val passedBest = grade(id = "best", score = "78", gradePoint = 2.8, examNature = "补考")
        val passedInfo = SupersededGradeInfo(bestAttempt = passedBest, isBestPassed = true)
        assertEquals("已去重 · 按补考替代", compactGradeDedupHint(passedInfo))
        assertEquals(
            "✓ 已由补考(78分)通过替代 · 不重复计入总学分",
            gradeDedupFullExplanation(passedInfo)
        )

        val failedBest = grade(id = "fail", score = "45", gradePoint = 0.0, examNature = "补考")
        val failedInfo = SupersededGradeInfo(bestAttempt = failedBest, isBestPassed = false)
        assertEquals("已去重 · 仅计最高分", compactGradeDedupHint(failedInfo))
        assertEquals(
            "同课多次考试记录 · 已按最高分(45分)单次计入总学分",
            gradeDedupFullExplanation(failedInfo)
        )
    }

    @Test
    fun gradeMetaLine_andInlineExtras_keepAllOriginalFields() {
        val full = grade(
            id = "full",
            courseType = "必修",
            credit = 3.0,
            teacher = "王老师",
            breakdown = "平时30% 期末70%",
            userMemo = "带计算器"
        )
        assertEquals("必修 · 3.0学分 · 王老师", gradeMetaLine(full))
        assertEquals("分项：平时30% 期末70% · 备忘：带计算器", gradeInlineExtras(full))

        val sparse = grade(
            id = "sparse",
            credit = 0.0,
            courseType = "无",
            teacher = "无"
        )
        assertEquals("", gradeMetaLine(sparse))
        assertEquals("", gradeInlineExtras(sparse))
    }

    // -----------------------------------------------------------------------
    // GPA 去重说明：原口径原文 / 单行摘要 / 弹窗详情
    // -----------------------------------------------------------------------

    private fun dedupSample() = listOf(
        grade(id = "a1", name = "同一门课", score = "45", gradePoint = 0.0, credit = 3.0, examNature = "正常考试"),
        grade(id = "a2", name = "同一门课", score = "78", gradePoint = 2.8, credit = 3.0, examNature = "补考")
    )

    @Test
    fun gpaDedupSummaryText_keepsOriginalWordingForAllThreeModes() {
        val dedup = deduplicateEffectiveGrades(dedupSample())
        assertEquals(1, dedup.duplicateCourseCount)
        assertEquals(
            "✓ 已自动合并 1 门补考/重修重复记录（剔除重复分母 3.00 学分）",
            gpaDedupSummaryText(GpaCalcMode.EFFECTIVE_BEST, dedup)
        )
        assertEquals(
            "✓ 仅统计已及格通过课程（共通过 1 门 · 获 3.0 学分）",
            gpaDedupSummaryText(GpaCalcMode.PASSED_ONLY, dedup)
        )
        assertEquals(
            "提示：原始全计包含 1 门初修与补考重复记录（多计 3.00 学分）",
            gpaDedupSummaryText(GpaCalcMode.RAW_ALL, dedup)
        )
    }

    @Test
    fun gpaDedupStripText_showsOriginalSummaryOnlyForAllTermsWithDuplicates() {
        val dedup = deduplicateEffectiveGrades(dedupSample())
        assertEquals(
            gpaDedupSummaryText(GpaCalcMode.EFFECTIVE_BEST, dedup),
            gpaDedupStripText(GpaCalcMode.EFFECTIVE_BEST, dedup, "全部学期")
        )
        // 按学期筛选时不再把「全部学期」去重说明铺在单行摘要条里，改为口径摘要 + 可点详情。
        assertEquals(
            "口径 · 有效去重 · 去重与统计说明",
            gpaDedupStripText(GpaCalcMode.EFFECTIVE_BEST, dedup, "2025-2026 第一学期")
        )
        // 没有重复记录时，条上仍保留可发现的口径摘要入口。
        val noDup = deduplicateEffectiveGrades(listOf(grade(id = "only")))
        assertEquals(0, noDup.duplicateCourseCount)
        assertEquals(
            "口径 · 原始全计 · 去重与统计说明",
            gpaDedupStripText(GpaCalcMode.RAW_ALL, noDup, "全部学期")
        )
    }

    @Test
    fun gpaDedupDetailLines_alwaysReachableAndCarryModeHintAndSummary() {
        val dedup = deduplicateEffectiveGrades(dedupSample())

        val effectiveAll = gpaDedupDetailLines(GpaCalcMode.EFFECTIVE_BEST, dedup, "全部学期")
        assertTrue(effectiveAll.contains(GpaCalcMode.EFFECTIVE_BEST.shortHint))
        assertTrue(effectiveAll.any { it.contains("已自动合并 1 门补考/重修重复记录") })
        assertTrue(effectiveAll.any { it.contains("已获 3.0 学分") })
        assertFalse(effectiveAll.any { it.startsWith("当前按「") })

        val passedTerm = gpaDedupDetailLines(GpaCalcMode.PASSED_ONLY, dedup, "2025-2026 第一学期")
        assertTrue(passedTerm.first().startsWith("当前按「2025-2026 第一学期」筛选统计"))
        assertTrue(passedTerm.contains(GpaCalcMode.PASSED_ONLY.shortHint))
        assertTrue(passedTerm.any { it.contains("已通过 1 门") })

        val rawAll = gpaDedupDetailLines(GpaCalcMode.RAW_ALL, dedup, "全部学期")
        assertTrue(rawAll.contains(GpaCalcMode.RAW_ALL.shortHint))
        assertTrue(rawAll.any { it.contains("多计 3.00 学分") })

        val noDup = deduplicateEffectiveGrades(listOf(grade(id = "only")))
        val effectiveNoDup = gpaDedupDetailLines(GpaCalcMode.EFFECTIVE_BEST, noDup, "全部学期")
        assertTrue(effectiveNoDup.any { it.contains("当前没有补考/重修重复记录") })
        val rawNoDup = gpaDedupDetailLines(GpaCalcMode.RAW_ALL, noDup, "全部学期")
        assertTrue(rawNoDup.any { it.contains("原始记录与有效记录一致") })
    }

    // -----------------------------------------------------------------------
    // 考试分区：待考 / 已结束折叠
    // -----------------------------------------------------------------------

    @Test
    fun planExamSections_keepsOriginalOrderingAndPastDetectionRules() {
        val now = LocalDateTime.of(2026, 6, 15, 10, 0)
        val exams = listOf(
            ExamItem(id = "past", courseName = "已考完", examTimeRaw = "2026-06-10(09:00-11:00)"),
            ExamItem(id = "undated", courseName = "待定科目", examTimeRaw = "待定"),
            ExamItem(id = "ongoing", courseName = "正在进行", examTimeRaw = "2026-06-15(09:00-11:00)"),
            ExamItem(id = "later", courseName = "较晚科目", examTimeRaw = "2026-06-25(09:00-11:00)", isPinned = false),
            ExamItem(id = "pinnedLater", courseName = "置顶科目", examTimeRaw = "2026-06-28(09:00-11:00)", isPinned = true),
            ExamItem(id = "finishedToday", courseName = "上午已考完", examTimeRaw = "2026-06-15(08:00-09:30)")
        )
        val sorted = sortAcademicExams(exams, now)
        val plan = planExamSections(sorted, now)

        assertEquals(
            listOf("pinnedLater", "ongoing", "later", "undated"),
            plan.upcoming.map { it.exam.id }
        )
        // 已结束分组同样保留原排序（结束时间较早的在前）。
        assertEquals(listOf("past", "finishedToday"), plan.past.map { it.exam.id })
        assertEquals(sorted.size, plan.upcoming.size + plan.past.size)
        assertEquals(sorted.map { it.exam.id }.toSet(), (plan.upcoming + plan.past).map { it.exam.id }.toSet())
        // 原排序仍是「待考在前、已结束在后」，折叠只是展示层行为，不改变回调可见的排序。
        assertEquals(
            listOf("pinnedLater", "ongoing", "later", "undated", "past", "finishedToday"),
            sorted.map { it.exam.id }
        )
    }

    @Test
    fun planExamSections_allPastBoundaryStillProducesCollapsedHistoryGroup() {
        val now = LocalDateTime.of(2026, 6, 15, 10, 0)
        val exams = listOf(
            ExamItem(id = "p1", courseName = "历史一", examTimeRaw = "2026-06-10(09:00-11:00)"),
            ExamItem(id = "p2", courseName = "历史二", examTimeRaw = "2026-06-12(09:00-11:00)")
        )
        val plan = planExamSections(sortAcademicExams(exams, now), now)
        assertTrue(plan.upcoming.isEmpty())
        assertEquals(listOf("p1", "p2"), plan.past.map { it.exam.id })
    }

    @Test
    fun pastFoldLabels_andActionLabels_reflectStateAndEmptyUpcomingBoundary() {
        assertEquals("已结束 2 场", examPastFoldTitle(2))
        assertEquals("点此展开查看历史考试与操作", examPastFoldSubtitle(upcomingCount = 5, expanded = false))
        assertEquals("已展开 · 点此收起历史考试", examPastFoldSubtitle(upcomingCount = 5, expanded = true))
        assertEquals("本学期考试已全部结束 · 点此展开查看", examPastFoldSubtitle(upcomingCount = 0, expanded = false))
        assertEquals("展开已结束考试", examPastFoldActionLabel(expanded = false))
        assertEquals("折叠已结束考试", examPastFoldActionLabel(expanded = true))
    }

    // -----------------------------------------------------------------------
    // 隐私条关键文案常量
    // -----------------------------------------------------------------------

    @Test
    fun privacyRevealedBarTexts_arePreserved() {
        assertEquals("隐私遮罩已开启 · 成绩仅本次可见", GRADES_PRIVACY_ONCE_TEXT)
        assertTrue(GRADES_PRIVACY_ONCE_TEXT.contains("仅本次可见"))
        assertEquals("重新隐藏", GRADES_PRIVACY_HIDE_LABEL)
    }
}
