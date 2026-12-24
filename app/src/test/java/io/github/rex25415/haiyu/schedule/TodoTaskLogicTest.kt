package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.TaskListFilter
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.filterAndSortTasks
import io.github.rex25415.haiyu.schedule.model.formatTaskDueDateTime
import io.github.rex25415.haiyu.schedule.model.isTaskOverdue
import io.github.rex25415.haiyu.schedule.model.normalizeTaskPriority
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.model.postponeTaskOneDay
import io.github.rex25415.haiyu.schedule.model.taskMatchesQuery
import io.github.rex25415.haiyu.schedule.model.taskPriorityLabel
import io.github.rex25415.haiyu.schedule.model.taskReminderSummary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TodoTaskLogicTest {

    private val now = LocalDateTime.of(2026, 12, 20, 10, 0)

    @Test
    fun legacyTaskJsonWithoutNewFieldsDecodesWithSafeDefaults() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val legacy = """
            {
              "id": "old-task",
              "title": "旧版作业",
              "courseName": "高等数学",
              "dueDate": "2026-12-20",
              "isDone": false,
              "note": "旧备注",
              "isDemo": false
            }
        """.trimIndent()

        val decoded = json.decodeFromString(TodoTaskItem.serializer(), legacy)
        assertEquals("", decoded.dueTime)
        assertEquals(0, decoded.priority)
        assertEquals(-1, decoded.reminderMinutesBefore)
        assertEquals("旧版作业", decoded.title)
        assertEquals("2026-12-20", decoded.dueDate)
    }

    @Test
    fun newTaskFieldsRoundTripThroughJson() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val task = TodoTaskItem(
            id = "new-task",
            title = "新作业",
            courseName = "软件工程",
            dueDate = "2026-12-20",
            dueTime = "23:59",
            priority = TodoTaskItem.PRIORITY_URGENT,
            reminderMinutesBefore = 60,
            note = "提交 PDF"
        )
        val encoded = json.encodeToString(TodoTaskItem.serializer(), task)
        val decoded = json.decodeFromString(TodoTaskItem.serializer(), encoded)

        assertEquals(task, decoded)
        assertEquals("23:59", decoded.dueTime)
        assertEquals(2, decoded.priority)
        assertEquals(60, decoded.reminderMinutesBefore)
    }

    @Test
    fun dueTimeParserAccepts24HourHHmmAndUnpaddedSingleDigitHour() {
        assertEquals("00:00", parseTaskDueTime("00:00")?.toString())
        assertEquals("23:59", parseTaskDueTime(" 23:59 ")?.toString())
        assertEquals("09:05", parseTaskDueTime("09:05")?.toString())
        // 旧数据/导入备份里可能存在的 H:mm：合法时间按分钟精确解析，调用方统一用两位格式展示。
        assertEquals("07:00", parseTaskDueTime("7:00")?.toString())
        assertEquals("08:05", parseTaskDueTime("8:05")?.toString())
        assertEquals("00:30", parseTaskDueTime("0:30")?.toString())
        assertNull(parseTaskDueTime(""))
        assertNull(parseTaskDueTime("24:00"))
        assertNull(parseTaskDueTime("23:60"))
        assertNull(parseTaskDueTime("9:60"))
        assertNull(parseTaskDueTime("9:5"))
        assertNull(parseTaskDueTime("23:59:00"))
        assertNull(parseTaskDueTime("晚上八点"))
    }

    @Test
    fun priorityAndReminderLabelsAreExplicitAndNormalized() {
        assertEquals(0, normalizeTaskPriority(-5))
        assertEquals(2, normalizeTaskPriority(9))
        assertEquals("普通", taskPriorityLabel(0))
        assertEquals("重要", taskPriorityLabel(1))
        assertEquals("紧急", taskPriorityLabel(2))

        assertNull(taskReminderSummary(-1))
        assertEquals("不提醒", taskReminderSummary(-2))
        assertEquals("截止时提醒", taskReminderSummary(0))
        assertEquals("提前1小时", taskReminderSummary(60))
        assertEquals("提前1天", taskReminderSummary(1440))
        assertEquals("提前30分钟", taskReminderSummary(30))
    }

    @Test
    fun dueDateTimeFormattingUsesTodayTomorrowAndTime() {
        assertEquals("今天 23:59", formatTaskDueDateTime(task(dueDate = "2026-12-20", dueTime = "23:59"), now))
        assertEquals("明天 12:00", formatTaskDueDateTime(task(dueDate = "2026-12-21", dueTime = "12:00"), now))
        assertEquals("昨天", formatTaskDueDateTime(task(dueDate = "2026-12-19"), now))
        assertEquals("12月25日", formatTaskDueDateTime(task(dueDate = "2026-12-25"), now))
        assertEquals("2027年1月1日 09:00", formatTaskDueDateTime(task(dueDate = "2027-01-01", dueTime = "09:00"), now))
        // 非法时间不参与展示，只保留日期文案。
        assertEquals("今天", formatTaskDueDateTime(task(dueDate = "2026-12-20", dueTime = "25:99"), now))
    }

    @Test
    fun overdueUsesExactDueTimeForTimedTasksAndDateForLegacyTasks() {
        assertFalse(isTaskOverdue(task(dueDate = "2026-12-20", dueTime = "10:00"), now))
        assertFalse(isTaskOverdue(task(dueDate = "2026-12-20", dueTime = "10:01"), now))
        assertTrue(isTaskOverdue(task(dueDate = "2026-12-20", dueTime = "09:59"), now))
        assertFalse(isTaskOverdue(task(dueDate = "2026-12-20"), now))
        assertTrue(isTaskOverdue(task(dueDate = "2026-12-19"), now))
        assertFalse(isTaskOverdue(task(dueDate = "2026-12-19", dueTime = "09:00", isDone = true), now))
    }

    @Test
    fun postponeOneDayPreservesEveryOtherFieldAndHandlesYearBoundary() {
        val original = task(
            id = "postpone-me",
            title = "年度报告",
            courseName = "软件工程",
            dueDate = "2026-12-31",
            dueTime = "23:59",
            priority = TodoTaskItem.PRIORITY_URGENT,
            reminderMinutesBefore = 1440,
            note = "保持所有字段",
            isDone = false
        )

        val postponed = postponeTaskOneDay(original)!!
        assertEquals("2027-01-01", postponed.dueDate)
        assertEquals(original.copy(dueDate = "2027-01-01"), postponed)
        assertEquals("2026-12-31", original.dueDate)
        assertNull(postponeTaskOneDay(task(dueDate = "")))
        assertNull(postponeTaskOneDay(task(dueDate = "not-a-date")))
    }

    @Test
    fun searchMatchesTitleCourseAndNoteWithAllTokensAndCaseInsensitive() {
        val lab = task(title = "Lab Report", courseName = "CS101", note = "Need 2 charts")
        val chinese = task(title = "实验报告", courseName = "数据结构", note = "带U盘")
        val reading = task(title = "Reading", courseName = "English", note = "Chapter 3")

        assertTrue(taskMatchesQuery(lab, "lab"))
        assertTrue(taskMatchesQuery(lab, "cs101"))
        assertTrue(taskMatchesQuery(lab, "CHARTS"))
        assertTrue(taskMatchesQuery(lab, "lab 2"))
        assertTrue(taskMatchesQuery(chinese, "实验 数据"))
        assertTrue(taskMatchesQuery(reading, "english chapter"))
        assertFalse(taskMatchesQuery(lab, "不存在"))
        assertTrue(taskMatchesQuery(lab, "   "))

        val all = listOf(lab, chinese, reading)
        assertEquals(listOf("Lab Report"), filterAndSortTasks(all, "cs101", TaskListFilter.ALL, now).map { it.title })
        assertTrue(filterAndSortTasks(all, "没有这个任务", TaskListFilter.ALL, now).isEmpty())
    }

    @Test
    fun filtersCoverPendingCompletedHighPriorityAndOverdue() {
        val tasks = listOf(
            task("重要已完成", dueDate = "2026-12-19", priority = 1, isDone = true),
            task("紧急未完成", dueDate = "2026-12-20", dueTime = "09:00", priority = 2),
            task("普通未完成", dueDate = "2026-12-21", priority = 0),
            task("已完成普通", dueDate = "2026-12-22", priority = 0, isDone = true),
            task("重要未完成", dueDate = "2026-12-20", dueTime = "23:00", priority = 1)
        )

        assertEquals(
            listOf("紧急未完成", "重要未完成", "普通未完成"),
            filterAndSortTasks(tasks, "", TaskListFilter.PENDING, now).map { it.title }
        )
        assertEquals(
            listOf("重要已完成", "已完成普通"),
            filterAndSortTasks(tasks, "", TaskListFilter.COMPLETED, now).map { it.title }
        )
        assertEquals(
            listOf("紧急未完成", "重要未完成", "重要已完成"),
            filterAndSortTasks(tasks, "", TaskListFilter.HIGH_PRIORITY, now).map { it.title }
        )
        assertEquals(
            listOf("紧急未完成"),
            filterAndSortTasks(tasks, "", TaskListFilter.OVERDUE, now).map { it.title }
        )
    }

    @Test
    fun sortingKeepsPendingFirstThenDueDateDueTimeAndPriority() {
        val tasks = listOf(
            task("已完成", dueDate = "2026-12-19", isDone = true),
            task("无期限", dueDate = ""),
            task("普通晚", dueDate = "2026-12-20", dueTime = "23:59", priority = 0),
            task("重要早", dueDate = "2026-12-20", dueTime = "08:30", priority = 1),
            task("紧急早", dueDate = "2026-12-20", dueTime = "08:30", priority = 2),
            task("普通早", dueDate = "2026-12-20", dueTime = "08:30", priority = 0)
        )

        val sorted = filterAndSortTasks(tasks.shuffled(), "", TaskListFilter.ALL, now)
        assertEquals(
            listOf("紧急早", "重要早", "普通早", "普通晚", "无期限", "已完成"),
            sorted.map { it.title }
        )
    }

    private fun task(
        title: String = "任务",
        id: String = title,
        courseName: String = "",
        dueDate: String = "2026-12-20",
        dueTime: String = "",
        priority: Int = TodoTaskItem.PRIORITY_NORMAL,
        reminderMinutesBefore: Int = TodoTaskItem.REMINDER_LEGACY_DEFAULT,
        isDone: Boolean = false,
        note: String = ""
    ): TodoTaskItem = TodoTaskItem(
        id = id,
        title = title,
        courseName = courseName,
        dueDate = dueDate,
        dueTime = dueTime,
        priority = priority,
        reminderMinutesBefore = reminderMinutesBefore,
        isDone = isDone,
        note = note
    )
}
