package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CourseTermScope
import io.github.rex25415.haiyu.schedule.data.applyCourseWeekMoves
import io.github.rex25415.haiyu.schedule.data.planDeleteCourse
import io.github.rex25415.haiyu.schedule.data.resolveSyncedLevelExams
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课程变更纯函数单测：`planDeleteCourse`（F7 删除单周调课副本还原源周 + 既有删除语义）与
 * `resolveSyncedLevelExams`（O1 等级考空列表语义）。
 */
class CourseMutationPlansTest {

    private val scopeA = CourseTermScope(
        yearCode = "2025-2026",
        semesterCode = "1",
        startDate = "2025-09-01"
    )
    private val scopeB = CourseTermScope(
        yearCode = "2025-2026",
        semesterCode = "2",
        startDate = "2026-02-23"
    )

    private fun baselineCourse(
        id: String = "src",
        name: String = "海洋科学导论",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = (1..16).toList()
    ) = CourseItem(
        id = id,
        name = name,
        teacher = "张老师",
        location = "钟海楼0203",
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks
    )

    private fun singleWeekMove(
        id: String = "m5",
        sourceName: String = "海洋科学导论",
        sourceDay: Int = 1,
        sourceStart: Int = 1,
        sourceEnd: Int = 2,
        sourceWeek: Int = 5,
        targetWeek: Int = sourceWeek,
        targetDay: Int = 3,
        targetStart: Int = 7,
        targetEnd: Int = 8,
        targetLocation: String = "实验楼301",
        scope: CourseTermScope = scopeA
    ) = CourseWeekMove(
        id = id,
        sourceName = sourceName,
        sourceDayOfWeek = sourceDay,
        sourceStartSection = sourceStart,
        sourceEndSection = sourceEnd,
        sourceWeek = sourceWeek,
        targetWeek = targetWeek,
        targetDayOfWeek = targetDay,
        targetStartSection = targetStart,
        targetEndSection = targetEnd,
        targetLocation = targetLocation,
        noteSuffix = "第${sourceWeek}周临时调课",
        scopeYearCode = scope.yearCode,
        scopeSemesterCode = scope.semesterCode,
        scopeSemesterStartDate = scope.startDate
    )

    private fun manualCopy(
        id: String,
        moveId: String,
        weeks: List<Int> = listOf(5),
        name: String = "海洋科学导论",
        day: Int = 3,
        start: Int = 7,
        end: Int = 8
    ) = CourseItem(
        id = id,
        name = name,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks,
        isManual = true,
        rescheduleMoveId = moveId
    )

    // ==================== F7：删除单周调课副本 ====================

    @Test
    fun deletingRescheduledCopyRestoresSourceWeekAndRemovesMoveAndCopy() {
        val baseline = baselineCourse()
        val move = singleWeekMove()
        val applied = applyCourseWeekMoves(listOf(baseline), listOf(move))
        val copy = applied.generatedCourses.single()
        val courses = applied.syncedCourses + applied.generatedCourses
        assertEquals((1..16).filter { it != 5 }, applied.syncedCourses.single().weeks)

        val plan = planDeleteCourse(
            courses = courses,
            moves = applied.activeMoves + applied.inactiveMoves,
            courseId = copy.id,
            scope = scopeA
        )

        assertEquals(5, plan.restoredSourceWeek)
        assertTrue(plan.moves.isEmpty())
        val restored = plan.courses.single()
        assertEquals("src", restored.id)
        assertEquals((1..16).toList(), restored.weeks)
        assertFalse(restored.isManual)
        assertEquals(1, restored.dayOfWeek)
        assertEquals(1, restored.startSection)
        assertEquals(2, restored.endSection)
        assertEquals("钟海楼0203", restored.location)

        // 还原后重新应用剩余 moves：源周次回到基线，不再生成任何副本（同一周只出现 1 份）。
        val rebuilt = applyCourseWeekMoves(plan.courses.filter { !it.isManual }, plan.moves)
        assertEquals((1..16).toList(), rebuilt.syncedCourses.single().weeks)
        assertTrue(rebuilt.generatedCourses.isEmpty())
        assertTrue(rebuilt.activeMoves.isEmpty())
    }

    @Test
    fun deletingCopyRestoresOnlyNonManualBaselineAndLeavesManualLookalikeUntouched() {
        val baseline = baselineCourse()
        val manualLookalike = baselineCourse(id = "manual-lookalike", weeks = listOf(1, 2)).copy(isManual = true)
        val move = singleWeekMove()
        val applied = applyCourseWeekMoves(listOf(baseline), listOf(move))
        val copy = applied.generatedCourses.single()
        val courses = applied.syncedCourses + applied.generatedCourses + manualLookalike

        val plan = planDeleteCourse(courses, applied.activeMoves, copy.id, scopeA)

        assertEquals(5, plan.restoredSourceWeek)
        val restoredBaseline = plan.courses.single { it.id == "src" }
        assertEquals((1..16).toList(), restoredBaseline.weeks)
        val untouchedManual = plan.courses.single { it.id == "manual-lookalike" }
        assertEquals(listOf(1, 2), untouchedManual.weeks)
        assertTrue(plan.moves.isEmpty())
    }

    @Test
    fun deletingCopyWhenSourceWeekAlreadyPresentDoesNotDuplicateOrReorderWeeks() {
        val baseline = baselineCourse(weeks = listOf(10, 3, 5, 1))
        val copy = manualCopy(id = "copy", moveId = "m5")
        val move = singleWeekMove(id = "m5", sourceWeek = 5)

        val plan = planDeleteCourse(listOf(baseline, copy), listOf(move), copy.id, scopeA)

        val restored = plan.courses.single()
        assertEquals("src", restored.id)
        assertEquals(listOf(10, 3, 5, 1), restored.weeks)
        assertNull(plan.restoredSourceWeek)
        assertTrue(plan.moves.isEmpty())
    }

    @Test
    fun restoringSourceWeekSortsAndDeduplicatesWeeks() {
        val baseline = baselineCourse(weeks = listOf(8, 2, 6, 2))
        val copy = manualCopy(id = "copy", moveId = "m5")
        val move = singleWeekMove(id = "m5", sourceWeek = 5)

        val plan = planDeleteCourse(listOf(baseline, copy), listOf(move), copy.id, scopeA)

        assertEquals(listOf(2, 5, 6, 8), plan.courses.single().weeks)
        assertEquals(5, plan.restoredSourceWeek)
        assertTrue(plan.moves.isEmpty())
    }

    @Test
    fun deletingOneCopyAmongMultipleMovesRestoresOnlyItsWeekAndKeepsOtherMove() {
        val baseline = baselineCourse()
        val m5 = singleWeekMove(id = "m5", sourceWeek = 5)
        val m6 = singleWeekMove(id = "m6", sourceWeek = 6, targetDay = 4, targetStart = 3, targetEnd = 4, targetLocation = "广学楼102")
        val applied = applyCourseWeekMoves(listOf(baseline), listOf(m5, m6))
        assertEquals((1..16).filter { it != 5 && it != 6 }, applied.syncedCourses.single().weeks)
        val copy5 = applied.generatedCourses.single { it.rescheduleMoveId == "m5" }
        val copy6 = applied.generatedCourses.single { it.rescheduleMoveId == "m6" }
        val courses = applied.syncedCourses + applied.generatedCourses

        val plan = planDeleteCourse(courses, applied.activeMoves + applied.inactiveMoves, copy5.id, scopeA)

        assertEquals(5, plan.restoredSourceWeek)
        assertEquals(listOf(m6), plan.moves)
        val restoredBaseline = plan.courses.single { !it.isManual }
        assertEquals((1..16).filter { it != 6 }, restoredBaseline.weeks)
        assertTrue(plan.courses.none { it.id == copy5.id })
        assertTrue(plan.courses.any { it.id == copy6.id })
        assertTrue(plan.courses.none { it.rescheduleMoveId == "m5" })

        // 下一次全量同步（教务重新给出完整 1-16 周基线）只套用剩余 m6：
        // 第 5 周留在基线且仅 1 份；第 6 周仍由 m6 生成唯一副本，不会再冒出 m5 的副本。
        val rebuilt = applyCourseWeekMoves(listOf(baselineCourse()), plan.moves)
        assertEquals((1..16).filter { it != 6 }, rebuilt.syncedCourses.single().weeks)
        assertEquals(1, rebuilt.generatedCourses.size)
        assertEquals(listOf(6), rebuilt.generatedCourses.single().weeks)
        assertEquals("m6", rebuilt.generatedCourses.single().rescheduleMoveId)
        assertEquals(1, (rebuilt.syncedCourses + rebuilt.generatedCourses).count { 5 in it.weeks })
        assertEquals(1, (rebuilt.syncedCourses + rebuilt.generatedCourses).count { 6 in it.weeks })
    }

    @Test
    fun deletingCopyRemovesAllDuplicateCopiesLinkedToSameMove() {
        val baseline = baselineCourse(weeks = (1..16).filter { it != 5 })
        val copyA = manualCopy(id = "copyA", moveId = "m5")
        val copyB = manualCopy(id = "copyB", moveId = "m5")
        val move = singleWeekMove(id = "m5", sourceWeek = 5)

        val plan = planDeleteCourse(listOf(baseline, copyA, copyB), listOf(move), copyA.id, scopeA)

        assertEquals(listOf("src"), plan.courses.map { it.id })
        assertEquals((1..16).toList(), plan.courses.single().weeks)
        assertTrue(plan.moves.isEmpty())
        assertEquals(5, plan.restoredSourceWeek)
    }

    // ==================== 既有删除语义保持 ====================

    @Test
    fun deletingBaselineCourseStillRemovesItsMovesAndOrphanCopies() {
        val baselineC = baselineCourse()
        val m5 = singleWeekMove(id = "m5", sourceWeek = 5)
        val appliedC = applyCourseWeekMoves(listOf(baselineC), listOf(m5))
        val copyC = appliedC.generatedCourses.single()

        val baselineD = baselineCourse(id = "d1", name = "大学英语", day = 2, start = 3, end = 4)
        val mD = singleWeekMove(id = "md", sourceName = "大学英语", sourceDay = 2, sourceStart = 3, sourceEnd = 4, sourceWeek = 3)
        val appliedD = applyCourseWeekMoves(listOf(baselineD), listOf(mD))
        val copyD = appliedD.generatedCourses.single()

        val handCourse = CourseItem(
            id = "hand1",
            name = "社团活动",
            dayOfWeek = 5,
            startSection = 9,
            endSection = 10,
            weeks = listOf(1, 2, 3),
            isManual = true
        )
        val courses = appliedC.syncedCourses + appliedC.generatedCourses +
            appliedD.syncedCourses + appliedD.generatedCourses + handCourse
        val moves = appliedC.activeMoves + appliedD.activeMoves

        val plan = planDeleteCourse(courses, moves, "src", scopeA)

        assertNull(plan.restoredSourceWeek)
        assertEquals(listOf(mD), plan.moves)
        assertEquals(setOf("d1", copyD.id, "hand1"), plan.courses.map { it.id }.toSet())
        assertTrue(plan.courses.none { it.id == copyC.id })
        // 另一门课的基线周次与其副本不受影响。
        assertFalse(3 in plan.courses.single { it.id == "d1" }.weeks)
        assertTrue(plan.courses.any { it.id == copyD.id })
    }

    @Test
    fun deletingBaselineCourseLeavesOtherTermMovesAndCopiesUntouched() {
        val baseline = baselineCourse()
        val currentMove = singleWeekMove(id = "mA", sourceWeek = 5, scope = scopeA)
        val otherTermMove = singleWeekMove(id = "mB", sourceWeek = 6, scope = scopeB)
        val applied = applyCourseWeekMoves(listOf(baseline), listOf(currentMove))
        val copyA = applied.generatedCourses.single()
        // 人为放入一份指向其它学期 move 的副本，验证删除当前学期基线课不会误清它。
        val copyB = manualCopy(id = "copyB", moveId = "mB", weeks = listOf(6))
        val courses = applied.syncedCourses + applied.generatedCourses + copyB
        val moves = applied.activeMoves + otherTermMove

        val plan = planDeleteCourse(courses, moves, "src", scopeA)

        assertEquals(listOf(otherTermMove), plan.moves)
        assertEquals(setOf(copyB.id), plan.courses.map { it.id }.toSet())
        assertTrue(plan.courses.none { it.id == copyA.id })
        assertNull(plan.restoredSourceWeek)
    }

    @Test
    fun deletingCurrentTermCopyLeavesOtherTermMoveUntouched() {
        val baseline = baselineCourse(weeks = (1..16).filter { it != 5 })
        val currentMove = singleWeekMove(id = "mA", sourceWeek = 5, scope = scopeA)
        val otherTermMove = singleWeekMove(id = "mB", sourceWeek = 6, scope = scopeB)
        val copyA = manualCopy(id = "copyA", moveId = "mA")

        val plan = planDeleteCourse(
            courses = listOf(baseline, copyA),
            moves = listOf(currentMove, otherTermMove),
            courseId = copyA.id,
            scope = scopeA
        )

        assertEquals(listOf(otherTermMove), plan.moves)
        assertEquals((1..16).toList(), plan.courses.single().weeks)
        assertEquals(5, plan.restoredSourceWeek)
    }

    @Test
    fun deletingCopyWithDanglingMoveIdOnlyRemovesItself() {
        val baseline = baselineCourse(weeks = listOf(1, 2, 3, 4))
        val hand = CourseItem(
            id = "hand1",
            name = "社团活动",
            dayOfWeek = 5,
            startSection = 9,
            endSection = 10,
            weeks = listOf(1, 2),
            isManual = true
        )
        val orphanCopy = manualCopy(id = "orphan", moveId = "missing-move", weeks = listOf(5))
        val unrelatedMove = singleWeekMove(id = "unrelated", sourceWeek = 7)

        val plan = planDeleteCourse(
            courses = listOf(baseline, hand, orphanCopy),
            moves = listOf(unrelatedMove),
            courseId = orphanCopy.id,
            scope = scopeA
        )

        assertEquals(listOf("src", "hand1"), plan.courses.map { it.id })
        assertEquals(listOf(1, 2, 3, 4), plan.courses.first().weeks)
        assertEquals(listOf(unrelatedMove), plan.moves)
        assertNull(plan.restoredSourceWeek)
    }

    @Test
    fun deletingManualCourseOnlyRemovesItself() {
        val baseline = baselineCourse()
        val hand = CourseItem(
            id = "hand1",
            name = "社团活动",
            dayOfWeek = 5,
            startSection = 9,
            endSection = 10,
            weeks = listOf(1, 2),
            isManual = true
        )
        val move = singleWeekMove()

        val plan = planDeleteCourse(listOf(baseline, hand), listOf(move), "hand1", scopeA)

        assertEquals(listOf("src"), plan.courses.map { it.id })
        assertEquals(listOf(move), plan.moves)
        assertNull(plan.restoredSourceWeek)
    }

    @Test
    fun deletingUnknownCourseLeavesStateUntouched() {
        val baseline = baselineCourse()
        val hand = CourseItem(
            id = "hand1",
            name = "社团活动",
            dayOfWeek = 5,
            startSection = 9,
            endSection = 10,
            weeks = listOf(1, 2),
            isManual = true
        )
        val move = singleWeekMove()
        val courses = listOf(baseline, hand)
        val moves = listOf(move)

        val plan = planDeleteCourse(courses, moves, "does-not-exist", scopeA)

        assertEquals(courses, plan.courses)
        assertEquals(moves, plan.moves)
        assertNull(plan.restoredSourceWeek)
    }

    // ==================== O1：等级考空列表语义 ====================

    private val oldLevelExams = listOf(LevelExamItem(id = "lv1", examName = "大学英语四级", score = "425", examDate = "2025-12-14"))

    @Test
    fun authoritativeEmptyLevelExamsClearsLocalLevelExams() {
        val resolved = resolveSyncedLevelExams(current = oldLevelExams, incoming = emptyList(), authoritative = true)
        assertTrue(resolved.isEmpty())
    }

    @Test
    fun nonAuthoritativeEmptyLevelExamsKeepsLocalLevelExams() {
        val resolved = resolveSyncedLevelExams(current = oldLevelExams, incoming = emptyList(), authoritative = false)
        assertEquals(oldLevelExams, resolved)
    }

    @Test
    fun nonEmptyLevelExamsReplaceLocalRegardlessOfAuthoritativeFlag() {
        val fresh = listOf(LevelExamItem(id = "lv2", examName = "大学英语六级", score = "500", examDate = "2026-06-13"))
        assertEquals(fresh, resolveSyncedLevelExams(oldLevelExams, fresh, authoritative = false))
        assertEquals(fresh, resolveSyncedLevelExams(oldLevelExams, fresh, authoritative = true))
        assertEquals(fresh, resolveSyncedLevelExams(emptyList(), fresh, authoritative = false))
    }
}
