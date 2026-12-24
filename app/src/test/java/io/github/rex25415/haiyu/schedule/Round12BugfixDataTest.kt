package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.mergeSyncedCourseMetadata
import io.github.rex25415.haiyu.schedule.model.CourseItem
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 第 12 轮数据缺陷回归（D1）：同名多节课程重同步时，本地课堂笔记/考勤不得错配、覆盖或复制。
 */
class Round12BugfixDataTest {

    private val weeks = (1..16).toList()

    private fun course(
        id: String,
        name: String,
        day: Int,
        start: Int,
        end: Int,
        note: String = "",
        absence: Int = 0,
        bonus: Int = 0,
        isManual: Boolean = false
    ) = CourseItem(
        id = id,
        name = name,
        teacher = "教师",
        location = "教学楼",
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks,
        note = note,
        absenceCount = absence,
        bonusCount = bonus,
        isManual = isManual
    )

    @Test
    fun sameNameTwoSections_movedSectionDoesNotInheritSiblingsNoteOrAttendance() {
        // 同名两节：A 周一 1-2 节（笔记 A、缺勤 2、加分 1），B 周三 3-4 节（笔记 B、缺勤 1）。
        // 重同步后 A 换到周五 5-6 节，B 保持原节次。
        val prev = listOf(
            course("old-a", "高等数学A", 1, 1, 2, note = "周一笔记：带作业本", absence = 2, bonus = 1),
            course("old-b", "高等数学A", 3, 3, 4, note = "周三笔记：实验预习", absence = 1)
        )
        val synced = listOf(
            course("new-a", "高等数学A", 5, 5, 6, note = "教务备注A"),
            course("new-b", "高等数学A", 3, 3, 4, note = "教务备注B")
        )

        val merged = mergeSyncedCourseMetadata(prev, synced)

        // A 已换节次且同名候选不唯一 → 不猜：保留新同步自己的字段，既不拿 B 的笔记也不拿 A 的旧考勤。
        assertEquals("教务备注A", merged[0].note)
        assertEquals(0, merged[0].absenceCount)
        assertEquals(0, merged[0].bonusCount)
        // B 槽位命中：仍保留自己的笔记与考勤。
        assertEquals("周三笔记：实验预习", merged[1].note)
        assertEquals(1, merged[1].absenceCount)
        assertEquals(0, merged[1].bonusCount)
        // 不丢不复制：旧笔记 A 不会出现在 B 上，B 的笔记不会复制到两条。
        assertEquals(1, merged.count { it.note == "周三笔记：实验预习" })
        assertEquals(0, merged.count { it.note == "周一笔记：带作业本" })
    }

    @Test
    fun sameNameTwoSections_movedSectionWithNoLocalDataDoesNotCopySiblingsData() {
        // 另一顺序：A（无笔记/考勤）在前、B（有笔记和缺勤）在后；重同步后 A 换节次。
        // 旧实现 associateBy 只留最后一条 B，A' 会凭空拿到 B 的笔记和缺勤（复制），B' 也保留一份。
        val prev = listOf(
            course("old-a", "大学物理B", 2, 1, 2),
            course("old-b", "大学物理B", 4, 3, 4, note = "周四实验：穿实验服", absence = 2, bonus = 3)
        )
        val synced = listOf(
            course("new-a", "大学物理B", 5, 1, 2, note = ""),
            course("new-b", "大学物理B", 4, 3, 4, note = "")
        )

        val merged = mergeSyncedCourseMetadata(prev, synced)

        assertEquals("", merged[0].note)
        assertEquals(0, merged[0].absenceCount)
        assertEquals(0, merged[0].bonusCount)
        assertEquals("周四实验：穿实验服", merged[1].note)
        assertEquals(2, merged[1].absenceCount)
        assertEquals(3, merged[1].bonusCount)
        assertEquals(1, merged.count { it.note == "周四实验：穿实验服" })
        assertEquals(1, merged.count { it.absenceCount == 2 })
    }

    @Test
    fun sameNameTwoSections_bothSlotsUnchangedKeepTheirOwnNotesAndAttendance() {
        // 槽位命中分支既有行为保持不变：两节各留各的笔记与考勤。
        val prev = listOf(
            course("old-a", "结构力学", 1, 1, 2, note = "A 笔记", absence = 1, bonus = 2),
            course("old-b", "结构力学", 3, 5, 6, note = "B 笔记", absence = 3, bonus = 4)
        )
        val synced = listOf(
            course("new-a", "结构力学", 1, 1, 2, note = "教务 A"),
            course("new-b", "结构力学", 3, 5, 6, note = "教务 B")
        )

        val merged = mergeSyncedCourseMetadata(prev, synced)

        assertEquals("A 笔记", merged[0].note)
        assertEquals(1, merged[0].absenceCount)
        assertEquals(2, merged[0].bonusCount)
        assertEquals("B 笔记", merged[1].note)
        assertEquals(3, merged[1].absenceCount)
        assertEquals(4, merged[1].bonusCount)
    }

    @Test
    fun singleSameNameCandidate_stillInheritsNoteAndAttendanceWhenSectionMoves() {
        // 同名全局仅一条带笔记/考勤的候选：换节次后仍按名回退继承（既有能力保留）。
        val prev = listOf(
            course("old-a", "大学物理", 1, 1, 2, note = "带计算器", absence = 1, bonus = 2)
        )
        val synced = listOf(
            course("new-a", "大学物理", 2, 3, 4, note = "")
        )

        val merged = mergeSyncedCourseMetadata(prev, synced)

        assertEquals("带计算器", merged[0].note)
        assertEquals(1, merged[0].absenceCount)
        assertEquals(2, merged[0].bonusCount)
    }

    @Test
    fun sameNameTwoSections_ambiguousEvenWhenOnlyOneHasData_keepsFreshFields() {
        // 同名两节，但只有一条带笔记/考勤；换节次的是“有记录的那条”本身：同名不唯一仍不按名猜，
        // 新同步自带非零考勤时保留 c 自己的值；另一条不受影响。
        val prev = listOf(
            course("old-a", "概率论", 1, 1, 2, note = "A 笔记", absence = 2, bonus = 1),
            course("old-b", "概率论", 3, 3, 4, note = "", absence = 0, bonus = 0)
        )
        val synced = listOf(
            course("new-a", "概率论", 5, 5, 6, note = "教务 A", absence = 4, bonus = 5),
            course("new-b", "概率论", 3, 3, 4, note = "")
        )

        val merged = mergeSyncedCourseMetadata(prev, synced)

        assertEquals("教务 A", merged[0].note)
        assertEquals(4, merged[0].absenceCount)
        assertEquals(5, merged[0].bonusCount)
        assertEquals("", merged[1].note)
        assertEquals(0, merged[1].absenceCount)
        assertEquals(0, merged[1].bonusCount)
    }
}
