package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CourseTermScope
import io.github.rex25415.haiyu.schedule.data.applyCourseWeekMoves
import io.github.rex25415.haiyu.schedule.data.belongsToTerm
import io.github.rex25415.haiyu.schedule.data.partitionCourseWeekMovesForTerm
import io.github.rex25415.haiyu.schedule.data.planHolidayShift
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseWeekMoveTest {

    private val scopeA = CourseTermScope(
        yearCode = "2025-2026",
        semesterCode = "1",
        startDate = "2025-09-01"
    )

    private fun sourceCourse() = CourseItem(
        id = "src",
        name = "海洋科学导论",
        teacher = "张老师",
        location = "钟海楼0203",
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = (1..16).toList()
    )

    private fun singleWeekMove(
        id: String = "m1",
        sourceWeek: Int = 5,
        targetDay: Int = 3,
        targetWeek: Int = sourceWeek
    ) = CourseWeekMove(
        id = id,
        sourceName = "海洋科学导论",
        sourceDayOfWeek = 1,
        sourceStartSection = 1,
        sourceEndSection = 2,
        sourceWeek = sourceWeek,
        targetWeek = targetWeek,
        targetDayOfWeek = targetDay,
        targetStartSection = 7,
        targetEndSection = 8,
        targetLocation = "实验楼301",
        noteSuffix = "第${sourceWeek}周临时调课"
    )

    @Test
    fun singleWeekMoveSurvivesAFreshSyncWithoutRevivingOriginalWeek() {
        val move = CourseWeekMove(
            id = "move-5",
            sourceName = "海洋科学导论",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 5,
            targetDayOfWeek = 3,
            targetStartSection = 7,
            targetEndSection = 8,
            targetLocation = "实验楼301",
            noteSuffix = "第5周临时调课"
        )

        // 模拟一次全新的教务同步：源课程完整 1-16 周又回来了
        val applied = applyCourseWeekMoves(listOf(sourceCourse()), listOf(move))

        assertEquals(1, applied.syncedCourses.size)
        assertFalse(5 in applied.syncedCourses.single().weeks)
        assertEquals((1..16).filter { it != 5 }, applied.syncedCourses.single().weeks)

        assertEquals(1, applied.generatedCourses.size)
        val copy = applied.generatedCourses.single()
        assertEquals(listOf(5), copy.weeks)
        assertEquals(3, copy.dayOfWeek)
        assertEquals(7, copy.startSection)
        assertEquals(8, copy.endSection)
        assertEquals("实验楼301", copy.location)
        assertTrue(copy.isManual)
        assertEquals("move-5", copy.rescheduleMoveId)
        assertTrue(copy.note.contains("第5周临时调课"))
        assertEquals(listOf(move), applied.activeMoves)

        // 关键不变量：同一周只出现一份（源里被扣掉；副本里仅一份）
        val weekFive = applied.syncedCourses + applied.generatedCourses
        assertEquals(1, weekFive.count { 5 in it.weeks })
    }

    @Test
    fun multipleMovesOnSameSourceAndRemainderWeeksStayConsistent() {
        val first = CourseWeekMove(
            id = "m1",
            sourceName = "海洋科学导论",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 5,
            targetDayOfWeek = 3,
            targetStartSection = 7,
            targetEndSection = 8,
            targetLocation = "实验楼301"
        )
        val second = CourseWeekMove(
            id = "m2",
            sourceName = "海洋科学导论",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 6,
            targetDayOfWeek = 4,
            targetStartSection = 3,
            targetEndSection = 4,
            targetLocation = "广学楼102"
        )

        val applied = applyCourseWeekMoves(listOf(sourceCourse()), listOf(first, second))
        assertEquals((1..16).filter { it != 5 && it != 6 }, applied.syncedCourses.single().weeks)
        assertEquals(setOf(5, 6), applied.generatedCourses.flatMap { it.weeks }.toSet())
        assertEquals(2, applied.activeMoves.size)
    }

    @Test
    fun moveOfOnlyWeekDropsSourceAndUnmatchedMovesAreRetainedAsInactive() {
        val onlyWeekNine = sourceCourse().copy(weeks = listOf(9))
        val move = CourseWeekMove(
            id = "m9",
            sourceName = "海洋科学导论",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 9,
            targetDayOfWeek = 2,
            targetStartSection = 3,
            targetEndSection = 4,
            targetLocation = "实验楼301"
        )

        val applied = applyCourseWeekMoves(listOf(onlyWeekNine), listOf(move))
        assertTrue(applied.syncedCourses.isEmpty())
        assertEquals(1, applied.generatedCourses.size)

        // 源课程暂时匹配不到（缺页/课名微调）：不应用，但作为 inactiveMoves 保留给上层，不再永久裁剪
        val stale = move.copy(sourceName = "已经不存在的课")
        val retained = applyCourseWeekMoves(listOf(onlyWeekNine), listOf(stale))
        assertTrue(retained.syncedCourses.isNotEmpty())
        assertTrue(retained.generatedCourses.isEmpty())
        assertTrue(retained.activeMoves.isEmpty())
        assertEquals(listOf("m9"), retained.inactiveMoves.map { it.id })

        // 源课程恢复后，保留下来的记录仍能重新生效
        val recovered = applyCourseWeekMoves(listOf(onlyWeekNine), listOf(move))
        assertEquals(listOf("m9"), recovered.activeMoves.map { it.id })
    }

    @Test
    fun emptySyncResultDoesNotDiscardMovesOrCopies() {
        val moves = listOf(singleWeekMove())
        val applied = applyCourseWeekMoves(emptyList(), moves)
        assertTrue(applied.generatedCourses.isEmpty())
        assertEquals(moves, applied.inactiveMoves)
    }

    @Test
    fun copyNameTeacherAndNoteOverridesAreReappliedAfterFreshSync() {
        val move = singleWeekMove().copy(
            targetName = "海洋科学导论(实验)",
            targetTeacher = "李老师",
            targetNote = "带实验册"
        )
        val first = applyCourseWeekMoves(listOf(sourceCourse()), listOf(move)).generatedCourses.single()
        assertEquals("海洋科学导论(实验)", first.name)
        assertEquals("李老师", first.teacher)
        assertEquals("带实验册", first.note)

        // 下一次同步（同一 move）不能把副本上的本地覆盖重掉
        val second = applyCourseWeekMoves(listOf(sourceCourse()), listOf(move.copy(id = "m1"))).generatedCourses.single()
        assertEquals("海洋科学导论(实验)", second.name)
        assertEquals("李老师", second.teacher)
        assertEquals("带实验册", second.note)
    }

    @Test
    fun explicitEmptyNoteOverrideIsNotReplacedByAutoNote() {
        val move = singleWeekMove().copy(targetNote = "")
        val copy = applyCourseWeekMoves(listOf(sourceCourse()), listOf(move)).generatedCourses.single()
        assertEquals("", copy.note)
    }

    @Test
    fun movesFromAnotherTermAreKeptAsideAndNotApplied() {
        val moveA = singleWeekMove(id = "a").copy(
            scopeYearCode = "2025-2026",
            scopeSemesterCode = "1",
            scopeSemesterStartDate = "2025-09-01"
        )
        val scopeB = CourseTermScope(yearCode = "2025-2026", semesterCode = "2", startDate = "2026-02-23")
        val (applicableB, otherB) = partitionCourseWeekMovesForTerm(listOf(moveA), scopeB)
        assertTrue(applicableB.isEmpty())
        assertEquals(listOf("a"), otherB.map { it.id })

        // 切回原学期（同代码或同起始日）仍能拿到该记录
        val (applicableA, otherA) = partitionCourseWeekMovesForTerm(listOf(moveA), scopeA)
        assertEquals(listOf("a"), applicableA.map { it.id })
        assertTrue(otherA.isEmpty())
        // 只按起始日也能匹配（分享码导入的记录没有学年/学期代码）
        val dateOnlyScope = CourseTermScope("", "", "2025-09-01")
        assertEquals(listOf("a"), partitionCourseWeekMovesForTerm(listOf(moveA), dateOnlyScope).first.map { it.id })
    }

    @Test
    fun legacyUnscopedMovesAreAdoptedIntoCurrentTerm() {
        val legacy = singleWeekMove(id = "legacy")
        val (applicable, other) = partitionCourseWeekMovesForTerm(listOf(legacy), scopeA)
        assertEquals(listOf("legacy"), applicable.map { it.id })
        assertTrue(other.isEmpty())
        assertEquals("2025-2026", applicable.single().scopeYearCode)
        assertEquals("1", applicable.single().scopeSemesterCode)
        assertEquals("2025-09-01", applicable.single().scopeSemesterStartDate)
        assertTrue(applicable.single().belongsToTerm(scopeA))
    }

    @Test
    fun holidayMoveOnBaselineCreatesOneScopedMoveAndOneCopy() {
        val plan = planHolidayShift(
            courses = listOf(sourceCourse()),
            moves = emptyList(),
            sourceWeek = 5,
            sourceDay = 1,
            targetWeek = 5,
            targetDay = 3,
            moveInsteadOfCopy = true,
            newMoveScope = scopeA
        )
        assertEquals(1, plan.matchedCount)
        val move = plan.moves.single()
        assertEquals(5, move.sourceWeek)
        assertEquals(3, move.targetDayOfWeek)
        assertEquals(5, move.targetWeek)
        assertEquals("2025-2026", move.scopeYearCode)
        assertTrue(plan.courses.none { it.id == "src" && 5 in it.weeks })
        val copy = plan.courses.single { it.rescheduleMoveId == move.id }
        assertEquals(listOf(5), copy.weeks)
        assertEquals(3, copy.dayOfWeek)
        assertTrue(copy.isManual)

        // 重新同步：第 5 周只有一份课，在新目标上
        val next = applyCourseWeekMoves(listOf(sourceCourse()), plan.moves)
        val weekFive = next.syncedCourses + next.generatedCourses
        assertEquals(1, weekFive.count { 5 in it.weeks })
        assertEquals(3, weekFive.single { 5 in it.weeks }.dayOfWeek)
    }

    @Test
    fun holidayMoveOnRescheduledCopyRetargetsItsOwnMoveInsteadOfDuplicatingAfterSync() {
        val m1 = singleWeekMove(id = "m1", sourceWeek = 5, targetDay = 3).copy(
            targetName = "海洋科学导论(调课)",
            scopeYearCode = "2025-2026",
            scopeSemesterCode = "1",
            scopeSemesterStartDate = "2025-09-01"
        )
        val first = applyCourseWeekMoves(listOf(sourceCourse()), listOf(m1))
        val coursesBefore = first.syncedCourses + first.generatedCourses

        val plan = planHolidayShift(
            courses = coursesBefore,
            moves = listOf(m1),
            sourceWeek = 5,
            sourceDay = 3,
            targetWeek = 5,
            targetDay = 7,
            moveInsteadOfCopy = true,
            newMoveScope = scopeA
        )
        assertEquals(1, plan.matchedCount)
        // 不能新增第二条 move：旧 move 被原地改写目标，避免同步后旧目标副本复活
        val retargeted = plan.moves.single()
        assertEquals("m1", retargeted.id)
        assertEquals(7, retargeted.targetDayOfWeek)
        assertEquals(5, retargeted.targetWeek)
        assertEquals("海洋科学导论(调课)", retargeted.targetName)
        assertEquals(1, plan.courses.count { 5 in it.weeks })
        assertEquals(7, plan.courses.single { 5 in it.weeks }.dayOfWeek)

        // 模拟下一次同步：第 5 周仍只有一份课、位于调休后的目标上，没有旧目标副本
        val second = applyCourseWeekMoves(listOf(sourceCourse()), plan.moves)
        val weekFive = second.syncedCourses + second.generatedCourses
        assertEquals(1, weekFive.count { 5 in it.weeks })
        val movedCopy = weekFive.single { 5 in it.weeks }
        assertEquals(7, movedCopy.dayOfWeek)
        assertEquals("m1", movedCopy.rescheduleMoveId)
        assertEquals("海洋科学导论(调课)", movedCopy.name)
        assertTrue(movedCopy.note.contains("调休自第5周周三"))
        assertTrue(second.syncedCourses.none { 5 in it.weeks })
    }

    @Test
    fun holidayShiftRejectsIdenticalSourceAndTargetSlot() {
        val courses = listOf(sourceCourse())
        val plan = planHolidayShift(
            courses = courses,
            moves = emptyList(),
            sourceWeek = 5,
            sourceDay = 1,
            targetWeek = 5,
            targetDay = 1,
            moveInsteadOfCopy = true,
            newMoveScope = scopeA
        )
        assertEquals(0, plan.matchedCount)
        assertEquals(courses, plan.courses)
        assertTrue(plan.moves.isEmpty())
    }

    @Test
    fun holidayCopyOnRescheduledCopyKeepsMoveAndAddsPermanentManualCopy() {
        val m1 = singleWeekMove(id = "m1", sourceWeek = 5, targetDay = 3).copy(
            scopeYearCode = "2025-2026",
            scopeSemesterCode = "1",
            scopeSemesterStartDate = "2025-09-01"
        )
        val first = applyCourseWeekMoves(listOf(sourceCourse()), listOf(m1))
        val plan = planHolidayShift(
            courses = first.syncedCourses + first.generatedCourses,
            moves = listOf(m1),
            sourceWeek = 5,
            sourceDay = 3,
            targetWeek = 5,
            targetDay = 7,
            moveInsteadOfCopy = false,
            newMoveScope = scopeA
        )
        assertEquals(1, plan.matchedCount)
        assertEquals(listOf("m1"), plan.moves.map { it.id })
        val weekFive = plan.courses.filter { 5 in it.weeks }
        assertEquals(2, weekFive.size)
        assertEquals(1, weekFive.count { it.dayOfWeek == 3 })
        assertEquals(1, weekFive.count { it.dayOfWeek == 7 && it.rescheduleMoveId.isBlank() && it.isManual })
    }

    @Test
    fun holidayMoveOnPlainManualCourseStripsWeekAndAddsPermanentCopy() {
        val manual = sourceCourse().copy(id = "manual", isManual = true)
        val plan = planHolidayShift(
            courses = listOf(manual),
            moves = emptyList(),
            sourceWeek = 5,
            sourceDay = 1,
            targetWeek = 6,
            targetDay = 2,
            moveInsteadOfCopy = true,
            newMoveScope = scopeA
        )
        assertEquals(1, plan.matchedCount)
        assertTrue(plan.moves.isEmpty())
        assertEquals((1..16).filter { it != 5 }, plan.courses.single { it.id == "manual" }.weeks)
        val copy = plan.courses.single { it.id != "manual" }
        assertEquals(listOf(6), copy.weeks)
        assertEquals(2, copy.dayOfWeek)
        assertEquals("", copy.rescheduleMoveId)
        assertTrue(copy.isManual)
    }

    @Test
    fun holidayMoveOnDanglingOverrideCopyFallsBackToPermanentManualCopy() {
        val dangling = sourceCourse().copy(
            id = "dangling",
            isManual = true,
            dayOfWeek = 3,
            startSection = 7,
            endSection = 8,
            weeks = listOf(5),
            rescheduleMoveId = "missing-move"
        )
        val plan = planHolidayShift(
            courses = listOf(dangling),
            moves = emptyList(),
            sourceWeek = 5,
            sourceDay = 3,
            targetWeek = 5,
            targetDay = 7,
            moveInsteadOfCopy = true,
            newMoveScope = scopeA
        )
        assertEquals(1, plan.matchedCount)
        assertTrue(plan.moves.isEmpty())
        assertEquals(1, plan.courses.size)
        assertEquals("", plan.courses.single().rescheduleMoveId)
        assertEquals(7, plan.courses.single().dayOfWeek)
    }
}
