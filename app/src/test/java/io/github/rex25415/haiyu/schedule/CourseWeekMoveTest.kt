package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.applyCourseWeekMoves
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseWeekMoveTest {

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
    fun moveOfOnlyWeekDropsSourceAndUnmatchedMovesArePruned() {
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

        val stale = move.copy(sourceName = "已经不存在的课")
        val pruned = applyCourseWeekMoves(listOf(onlyWeekNine), listOf(stale))
        assertTrue(pruned.syncedCourses.isNotEmpty())
        assertTrue(pruned.generatedCourses.isEmpty())
        assertTrue(pruned.activeMoves.isEmpty())
    }
}
