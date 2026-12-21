package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.detectGradeChanges
import io.github.rex25415.haiyu.schedule.model.GradeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeSyncDigestTest {

    private fun grade(
        name: String = "海洋科学导论",
        year: String = "2026-2027",
        semester: String = "第一学期",
        score: String = "85",
        point: Double = 3.5,
        nature: String = "正常考试",
        teacher: String = "张老师",
        breakdown: String = "",
        memo: String = "",
        simulated: Boolean = false,
        demo: Boolean = false
    ) = GradeItem(
        academicYear = year,
        semester = semester,
        courseName = name,
        score = score,
        gradePoint = point,
        credit = 3.0,
        examNature = nature,
        teacher = teacher,
        breakdown = breakdown,
        userMemo = memo,
        isSimulated = simulated,
        isDemo = demo
    )

    @Test
    fun firstSyncIsBaselineAndReportsNothing() {
        val digest = detectGradeChanges(emptyList(), listOf(grade(name = "高等数学"), grade(name = "大学物理")))

        assertTrue(digest.isEmpty)
        assertNull(digest.summaryLine())
    }

    @Test
    fun firstSyncOfANewTermIsBaselineButAKnownTermStillReportsAdditions() {
        val previous = listOf(grade(name = "高等数学", year = "2025-2026", semester = "第一学期"))
        val incoming = listOf(
            grade(name = "高等数学", year = "2025-2026", semester = "第一学期"),
            grade(name = "大学物理", year = "2025-2026", semester = "第二学期"),
            grade(name = "线性代数", year = "2025-2026", semester = "第二学期")
        )

        val digest = detectGradeChanges(previous, incoming)
        assertTrue("新学期的首次同步应作为基线，不报新增", digest.isEmpty)

        val withNewCourseInKnownTerm = incoming + grade(name = "概率论", year = "2025-2026", semester = "第一学期")
        val second = detectGradeChanges(previous, withNewCourseInKnownTerm)
        assertEquals(listOf("概率论"), second.added)
        assertTrue(second.changed.isEmpty())
    }

    @Test
    fun addedCoursesAreReportedAndSortedByName() {
        val previous = listOf(grade(name = "高等数学"))
        val incoming = listOf(
            grade(name = "高等数学"),
            grade(name = "大学物理"),
            grade(name = "线性代数")
        )

        val digest = detectGradeChanges(previous, incoming)
        assertEquals(listOf("大学物理", "线性代数"), digest.added)
        assertTrue(digest.changed.isEmpty())

        val line = digest.summaryLine()
        assertNotNull(line)
        assertTrue(line!!.startsWith("成绩有更新：新增 2 门"))
        assertTrue(line.contains("大学物理"))
        assertTrue(line.contains("线性代数"))
    }

    @Test
    fun correctedScoreIsReportedWithOldAndNewValues() {
        val previous = listOf(grade(name = "线性代数", score = "78", point = 2.7))
        val incoming = listOf(grade(name = "线性代数", score = "85", point = 3.5))

        val digest = detectGradeChanges(previous, incoming)
        assertTrue(digest.added.isEmpty())
        assertEquals(1, digest.changed.size)
        assertEquals("线性代数", digest.changed.single().courseName)
        assertEquals("78", digest.changed.single().oldScore)
        assertEquals("85", digest.changed.single().newScore)
        assertFalse(digest.changed.single().isGradePoint)

        val line = digest.summaryLine()!!
        assertTrue(line.contains("更正 1 门"))
        assertTrue(line.contains("线性代数 78→85"))
    }

    @Test
    fun nonScoreFieldChangesAloneAreNotReported() {
        val previous = listOf(grade(name = "线性代数", score = "85", breakdown = "平时:90 · 期末:82", memo = "旧备注", teacher = "张老师"))
        val incoming = listOf(grade(name = "线性代数", score = "85", breakdown = "平时:95 · 期末:82", memo = "新备注", teacher = "李老师"))

        val digest = detectGradeChanges(previous, incoming)
        assertTrue(digest.isEmpty)
        assertNull(digest.summaryLine())
    }

    @Test
    fun simulatedAndDemoGradesAreExcludedOnBothSides() {
        val previous = listOf(grade(name = "高等数学"))
        val incoming = listOf(
            grade(name = "高等数学"),
            grade(name = "模拟课程", simulated = true),
            grade(name = "示例课程", demo = true)
        )
        assertTrue(detectGradeChanges(previous, incoming).isEmpty)

        // previous 里只有模拟/示例成绩时没有真实基线：首次真实同步仍是基线，不报新增。
        val fakeOnly = listOf(grade(name = "高等数学", simulated = true), grade(name = "大学物理", demo = true))
        val baseline = detectGradeChanges(fakeOnly, listOf(grade(name = "高等数学"), grade(name = "大学物理")))
        assertTrue(baseline.isEmpty)

        // 模拟成绩的「更正」同样不报。
        val simulatedChange = listOf(grade(name = "高等数学", score = "60", simulated = true))
        val changed = detectGradeChanges(simulatedChange, listOf(grade(name = "高等数学", score = "90", simulated = true)))
        assertTrue(changed.isEmpty)
    }

    @Test
    fun removalsAreNeverReported() {
        val previous = listOf(grade(name = "高等数学"), grade(name = "大学物理"))
        val incoming = listOf(grade(name = "高等数学"))

        val digest = detectGradeChanges(previous, incoming)
        assertTrue(digest.isEmpty)
    }

    @Test
    fun reorderAndDuplicateRowsDoNotCreateFalseCorrections() {
        val previous = listOf(
            grade(name = "高等数学", score = "85"),
            grade(name = "高等数学", score = "78")
        )
        val reordered = listOf(
            grade(name = "高等数学", score = "78"),
            grade(name = "高等数学", score = "85")
        )
        assertTrue(detectGradeChanges(previous, reordered).isEmpty)

        // 同组多行里只更正一行：按排序后的分数比较，结果与顺序无关。
        val corrected = listOf(
            grade(name = "高等数学", score = "85"),
            grade(name = "高等数学", score = "90")
        )
        val digest = detectGradeChanges(previous, corrected)
        assertEquals(1, digest.changed.size)
        assertEquals("78/85", digest.changed.single().oldScore)
        assertEquals("85/90", digest.changed.single().newScore)

        val reversed = detectGradeChanges(reordered, reversedListOf(grade(name = "高等数学", score = "85"), grade(name = "高等数学", score = "90")))
        assertEquals(digest.changed, reversed.changed)
    }

    private fun <T> reversedListOf(vararg items: T): List<T> = items.toList().reversed()

    @Test
    fun gradePointOnlyChangeIsReportedAsGradePoint() {
        val previous = listOf(grade(name = "体育", score = "85", point = 2.7))
        val incoming = listOf(grade(name = "体育", score = "85", point = 3.3))

        val digest = detectGradeChanges(previous, incoming)
        val change = digest.changed.single()
        assertEquals("2.7", change.oldScore)
        assertEquals("3.3", change.newScore)
        assertTrue(change.isGradePoint)

        val line = digest.summaryLine()!!
        assertTrue(line.contains("体育 2.7→3.3 绩点"))
    }

    @Test
    fun retakeAndNormalAttemptAreDistinguishedByExamNature() {
        val previous = listOf(
            grade(name = "高等数学", nature = "正常考试", score = "58", point = 1.0),
            grade(name = "高等数学", nature = "补考", score = "72", point = 2.2)
        )
        val incoming = listOf(
            grade(name = "高等数学", nature = "正常考试", score = "58", point = 1.0),
            grade(name = "高等数学", nature = "补考", score = "76", point = 2.6)
        )

        val digest = detectGradeChanges(previous, incoming)
        assertEquals(1, digest.changed.size)
        assertEquals("72", digest.changed.single().oldScore)
        assertEquals("76", digest.changed.single().newScore)
    }

    @Test
    fun summaryListsAtMostThreePerKindAndKeepsRealTotal() {
        val previous = listOf(grade(name = "课程00"))
        val incoming = (0..4).map { grade(name = "新增课程$it") } +
            previous +
            (0..3).map { grade(name = "更正课程$it", score = "90", point = 4.0) }
        val previousWithChanged = previous + (0..3).map { grade(name = "更正课程$it", score = "60", point = 1.0) }

        val digest = detectGradeChanges(previousWithChanged, incoming)
        assertEquals(5, digest.added.size)
        assertEquals(4, digest.changed.size)

        val line = digest.summaryLine()!!
        assertTrue(line.startsWith("成绩有更新："))
        assertTrue(line.contains("新增 5 门"))
        assertTrue(line.contains("等 5 门"))
        assertTrue(line.contains("更正 4 门"))
        assertTrue(line.contains("等 4 门"))
        assertTrue("摘要应控制在一行内：${line.length}", line.length <= 70)
    }

    @Test
    fun longNamesAreTrimmedToKeepSummaryShort() {
        val previous = listOf(
            grade(name = "高等数学（理工类）".repeat(2), score = "60"),
            grade(name = "大学物理实验（含设计性实验）".repeat(2), score = "60")
        )
        val incoming = listOf(
            grade(name = "高等数学（理工类）".repeat(2), score = "90", point = 4.0),
            grade(name = "大学物理实验（含设计性实验）".repeat(2), score = "90", point = 4.0),
            grade(name = "线性代数与空间解析几何（荣誉课程）".repeat(2)),
            grade(name = "概率论与数理统计".repeat(3))
        )

        val line = detectGradeChanges(previous, incoming).summaryLine()!!
        assertTrue(line.length <= 70)
        assertTrue(line.startsWith("成绩有更新："))
    }

    @Test
    fun courseNamesWithDialogSeparatorOrNewlinesAreSanitized() {
        val previous = listOf(grade(name = "正常课程"))
        val incoming = listOf(
            grade(name = "正常课程"),
            grade(name = "A · B\n课程")
        )

        val line = detectGradeChanges(previous, incoming).summaryLine()!!
        assertFalse("摘要不能含结果弹窗的行分隔符", line.contains(" · "))
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("A"))
        assertTrue(line.contains("课程"))
    }

    @Test
    fun combinedAddedAndChangedSummaryIsASingleLineWithoutDialogSeparator() {
        val previous = listOf(grade(name = "高等数学", score = "78", point = 2.7))
        val incoming = listOf(
            grade(name = "高等数学", score = "85", point = 3.5),
            grade(name = "大学物理"),
            grade(name = "线性代数"),
            grade(name = "概率论")
        )

        val line = detectGradeChanges(previous, incoming).summaryLine()!!
        assertTrue(line.startsWith("成绩有更新："))
        assertTrue(line.contains("新增 3 门"))
        assertTrue(line.contains("更正 1 门"))
        assertFalse(line.contains(" · "))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun crossTermRemovalDoesNotAffectTheOtherTerm() {
        val previous = listOf(
            grade(name = "高等数学", year = "2025-2026", semester = "第一学期", score = "80"),
            grade(name = "大学物理", year = "2025-2026", semester = "第二学期", score = "70")
        )
        val incoming = listOf(
            grade(name = "高等数学", year = "2025-2026", semester = "第一学期", score = "88"),
            grade(name = "大学物理", year = "2025-2026", semester = "第二学期", score = "70")
        )

        val digest = detectGradeChanges(previous, incoming)
        assertEquals(1, digest.changed.size)
        assertEquals("高等数学", digest.changed.single().courseName)
    }
}
