package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.mergeSyncedCourseMetadata
import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.AgendaKind
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.TaskListFilter
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.filterAndSortTasks
import io.github.rex25415.haiyu.schedule.model.formatTaskDueDateTime
import io.github.rex25415.haiyu.schedule.model.isTaskOverdue
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.reminder.buildDailyBriefing
import io.github.rex25415.haiyu.schedule.reminder.planNextDdlReminder
import io.github.rex25415.haiyu.schedule.reminder.resolveDdlReminderTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 第 12 轮数据缺陷回归：
 * - D1：同名多节课程重同步时，本地课堂笔记/考勤不得错配、覆盖或复制；
 * - D2：待办 dueTime 的 `H:mm` 与 `HH:mm` 在议程/简报/任务列表/DDL 提醒中口径一致。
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

    // ==================== D2：dueTime 单数字小时口径统一 ====================

    private val dueDay = "2026-12-26"

    private fun dueTask(
        id: String,
        title: String,
        dueTime: String,
        reminderMinutesBefore: Int = 30
    ) = TodoTaskItem(
        id = id,
        title = title,
        courseName = "软件工程",
        dueDate = dueDay,
        dueTime = dueTime,
        reminderMinutesBefore = reminderMinutesBefore
    )

    private fun snapshotWith(tasks: List<TodoTaskItem>) = AppDataSnapshot(
        tasks = tasks,
        settings = AppSettings(
            semesterStartDate = "2026-08-31",
            academicYearLabel = "2026-2027 第一学期",
            totalWeeks = 20,
            settingsVersion = io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
        ),
        schemaVersion = io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
    )

    @Test
    fun unpaddedHourDueTime_sameEightOClockAcrossAgendaBriefingTaskListAndReminder() {
        val task = dueTask("t-1", "实验报告", "8:00")
        val snapshot = snapshotWith(listOf(task))
        val targetDay = LocalDate.of(2026, 12, 26)

        // 1) 7 天议程：08:00 定时项（不是全天项）。
        val day = AgendaBuilder.buildAgenda(snapshot, targetDay, nowMinutes = 8 * 60 + 1)
            .first { it.date == targetDay }
        val agendaTask = day.items.single { it.kind == AgendaKind.TASK }
        assertEquals("08:00", agendaTask.timeText)
        assertEquals(8 * 60, agendaTask.startMinute)
        assertFalse(agendaTask.isAllDay)

        // 2) 每日简报：规范显示两位小时 08:00（旧实现会沿用单数字 "8:00"）。
        val briefing = buildDailyBriefing(snapshot, LocalDateTime.of(2026, 12, 26, 7, 0))
        assertTrue(briefing.body, briefing.body.contains("实验报告(08:00)"))
        assertFalse(briefing.body, briefing.body.contains("(8:00)"))

        // 3) 任务列表：显示两位时间；按精确时刻判定逾期（08:01 已逾期，07:59 未逾期）。
        assertEquals("今天 08:00", formatTaskDueDateTime(task, LocalDateTime.of(2026, 12, 26, 7, 0)))
        assertFalse(isTaskOverdue(task, LocalDateTime.of(2026, 12, 26, 7, 59)))
        assertTrue(isTaskOverdue(task, LocalDateTime.of(2026, 12, 26, 8, 1)))

        // 4) DDL 提醒：提前 30 分钟 → 07:30（旧实现未识别 dueTime，按 09:00 兜底算成 08:30）。
        assertEquals(
            LocalDateTime.of(2026, 12, 26, 7, 30),
            resolveDdlReminderTrigger(task, LocalDateTime.of(2026, 12, 25, 23, 0))
        )
        val batch = planNextDdlReminder(listOf(task), LocalDateTime.of(2026, 12, 25, 23, 0))!!
        assertEquals(LocalDateTime.of(2026, 12, 26, 7, 30), batch.triggerAt)
        assertEquals(listOf("t-1"), batch.tasks.map { it.id })
    }

    @Test
    fun unpaddedHourDueTime_sortsByParsedClockTimeAndFormatsPadded() {
        val early = dueTask("t-early", "Z 任务", "8:00", reminderMinutesBefore = TodoTaskItem.REMINDER_NONE)
        val late = dueTask("t-late", "A 任务", "10:00", reminderMinutesBefore = TodoTaskItem.REMINDER_NONE)
        val now = LocalDateTime.of(2026, 12, 26, 7, 0)

        // 旧实现把 "8:00" 当无时间（排序键 99:99），会按标题把 A 任务（10:00）排在前面。
        val sorted = filterAndSortTasks(listOf(late, early), "", TaskListFilter.ALL, now)
        assertEquals(listOf("t-early", "t-late"), sorted.map { it.id })
        assertEquals("今天 08:00", formatTaskDueDateTime(sorted[0], now))
        assertEquals("09:30", parseTaskDueTime("9:30")?.toString())
    }

    @Test
    fun unpaddedHourDueTime_legacyReminderNeverFiresAfterDeadline() {
        val task = dueTask(
            "t-legacy",
            "早八作业",
            "8:00",
            reminderMinutesBefore = TodoTaskItem.REMINDER_LEGACY_DEFAULT
        )
        // 前晚 20:00 仍早于 08:00 截止：保留旧默认前晚提醒。
        assertEquals(
            LocalDateTime.of(2026, 12, 25, 20, 0),
            resolveDdlReminderTrigger(task, LocalDateTime.of(2026, 12, 25, 10, 0))
        )
        // 已过前晚 20:00：旧默认的当天 09:00 晚于 08:00 截止，不再补发（旧实现当无时间会在 09:00 误发）。
        assertNull(resolveDdlReminderTrigger(task, LocalDateTime.of(2026, 12, 25, 21, 0)))
    }
}
