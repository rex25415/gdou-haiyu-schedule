package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.ui.components.QUICK_TASK_TIME_CHOICES
import io.github.rex25415.haiyu.schedule.ui.components.QuickTaskAdvancedState
import io.github.rex25415.haiyu.schedule.ui.components.QuickTaskInvalidField
import io.github.rex25415.haiyu.schedule.ui.components.defaultQuickTaskDueDate
import io.github.rex25415.haiyu.schedule.ui.components.initialQuickTaskAdvancedExpanded
import io.github.rex25415.haiyu.schedule.ui.components.initialQuickTaskDueDate
import io.github.rex25415.haiyu.schedule.ui.components.normalizeInitialTaskReminder
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskAdvancedSummary
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskDateChoices
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskDateLabel
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskCourseChoices
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskFilterCourses
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskInvalidField
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskLiveSummary
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskShouldAutoExpandForEdit
import io.github.rex25415.haiyu.schedule.ui.components.quickTaskVisibleCourses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class QuickAddTaskFormTest {

    private val today = LocalDate.of(2026, 12, 19)
    private val tomorrow = "2026-12-20"

    private val defaultState = QuickTaskAdvancedState(
        dueDate = tomorrow,
        isPresetDate = true
    )

    // ---- 默认日期 / 快捷项映射 ----

    @Test
    fun newTaskDefaultsToTomorrowAndKeepsInitialDueDateOverride() {
        assertEquals("2026-12-20", defaultQuickTaskDueDate(today))
        assertEquals("2026-12-20", initialQuickTaskDueDate(null, "", today))
        assertEquals("2026-12-20", initialQuickTaskDueDate(null, "   ", today))
        assertEquals("2026-12-25", initialQuickTaskDueDate(null, "2026-12-25", today))
        // 跨月 / 跨年沿用 today+1
        assertEquals("2027-01-01", defaultQuickTaskDueDate(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun editingKeepsExistingDueDateIncludingEmptyNoDueDate() {
        assertEquals("2026-11-30", initialQuickTaskDueDate("2026-11-30", "", today))
        // 编辑 dueDate 为空表示「不设日期」，不能被默认明天覆盖
        assertEquals("", initialQuickTaskDueDate("", "", today))
        // 编辑时即使调用方给了 initialDueDate，也以 existingTask 为准
        assertEquals("", initialQuickTaskDueDate("", "2026-12-25", today))
    }

    @Test
    fun quickDateChoicesKeepLabelsAndOriginalOffsets() {
        assertEquals(
            listOf(
                "今天" to "2026-12-19",
                "明天" to "2026-12-20",
                "3天后" to "2026-12-22",
                "下周" to "2026-12-26"
            ),
            quickTaskDateChoices(today)
        )
        // 默认明天落在快捷项里，因此默认高亮「明天」
        assertTrue(quickTaskDateChoices(today).any { it.first == "明天" && it.second == tomorrow })
    }

    @Test
    fun quickTimeChoicesKeepOriginalFormatsAndEmptyValue() {
        assertEquals(
            listOf(
                "不设时间" to "",
                "23:59" to "23:59",
                "12:00" to "12:00",
                "20:00" to "20:00"
            ),
            QUICK_TASK_TIME_CHOICES
        )
    }

    // ---- 「更多选项」折叠摘要 ----

    @Test
    fun collapsedSummaryIsEmptyForQuickDefaults() {
        assertTrue(quickTaskAdvancedSummary(defaultState).isEmpty())
        // 空日期（不设日期）也是主表单快捷项
        assertTrue(
            quickTaskAdvancedSummary(
                QuickTaskAdvancedState(dueDate = "", isPresetDate = false)
            ).isEmpty()
        )
        // 快捷时间不是「自定义时间」，主表单已高亮对应 chip
        assertTrue(quickTaskAdvancedSummary(defaultState.copy(dueTime = "23:59")).isEmpty())
        // 普通优先级 / 默认提醒 / 空白备注不产生摘要
        assertTrue(
            quickTaskAdvancedSummary(
                defaultState.copy(
                    priority = TodoTaskItem.PRIORITY_NORMAL,
                    reminderMinutesBefore = TodoTaskItem.REMINDER_LEGACY_DEFAULT,
                    note = "   ",
                    courseName = "  "
                )
            ).isEmpty()
        )
    }

    @Test
    fun collapsedSummaryListsAllNonDefaultAdvancedValues() {
        val summary = quickTaskAdvancedSummary(
            QuickTaskAdvancedState(
                courseName = "示例课程",
                priority = TodoTaskItem.PRIORITY_IMPORTANT,
                reminderMinutesBefore = 60,
                note = "示例备注",
                dueTime = "18:30",
                dueDate = "2026-12-25",
                isPresetDate = false
            )
        )
        assertEquals(
            listOf("已选课程", "自定义日期", "自定义时间 18:30", "重要", "提前1小时", "有备注"),
            summary
        )
        // 摘要只显示通用标签，不回显课程名 / 备注全文
        val joined = summary.joinToString(" · ")
        assertFalse(joined.contains("示例课程"))
        assertFalse(joined.contains("示例备注"))
    }

    @Test
    fun collapsedSummaryCoversUrgentReminderNoneAndCustomReminder() {
        assertEquals(
            listOf("紧急", "不提醒"),
            quickTaskAdvancedSummary(
                defaultState.copy(
                    priority = TodoTaskItem.PRIORITY_URGENT,
                    reminderMinutesBefore = TodoTaskItem.REMINDER_NONE
                )
            )
        )
        assertEquals(
            listOf("提前30分钟"),
            quickTaskAdvancedSummary(defaultState.copy(reminderMinutesBefore = 30))
        )
        assertEquals(
            listOf("提前1天"),
            quickTaskAdvancedSummary(defaultState.copy(reminderMinutesBefore = 1440))
        )
        assertEquals(
            listOf("截止时提醒"),
            quickTaskAdvancedSummary(defaultState.copy(reminderMinutesBefore = 0))
        )
    }

    @Test
    fun collapsedSummaryFlagsAdvancedFormatErrors() {
        val summary = quickTaskAdvancedSummary(
            QuickTaskAdvancedState(
                dueDate = "2026/12/25",
                isPresetDate = false,
                dateFormatInvalid = true,
                dueTime = "25:00",
                timeFormatInvalid = true,
                reminderMinutesBefore = 60
            )
        )
        assertEquals(listOf("日期格式有误", "时间格式有误", "提前1小时"), summary)
    }

    // ---- 默认折叠 / 编辑自动展开 ----

    @Test
    fun newTaskStartsCollapsedEvenWithPrefilledAdvancedValues() {
        val prefilled = QuickTaskAdvancedState(
            courseName = "示例课程",
            priority = TodoTaskItem.PRIORITY_URGENT,
            reminderMinutesBefore = 1440,
            note = "示例备注",
            dueTime = "23:59"
        )
        assertFalse(initialQuickTaskAdvancedExpanded(false, defaultState))
        assertFalse(initialQuickTaskAdvancedExpanded(false, prefilled))
        assertTrue(initialQuickTaskAdvancedExpanded(true, prefilled))
    }

    @Test
    fun editingSimpleTaskKeepsMoreOptionsCollapsed() {
        assertFalse(initialQuickTaskAdvancedExpanded(true, defaultState))
        // 不设日期也是快捷项，编辑后仍保持折叠
        assertFalse(
            initialQuickTaskAdvancedExpanded(
                true,
                QuickTaskAdvancedState(dueDate = "", isPresetDate = false)
            )
        )
    }

    @Test
    fun editingTaskWithAnyAdvancedValueOrTimeOrCustomDateAutoExpands() {
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(courseName = "示例课程")))
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(priority = TodoTaskItem.PRIORITY_IMPORTANT)))
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(priority = TodoTaskItem.PRIORITY_URGENT)))
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(reminderMinutesBefore = TodoTaskItem.REMINDER_NONE)))
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(reminderMinutesBefore = 60)))
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(note = "示例备注")))
        // 编辑时只要「有时间」（含快捷时刻）就自动展开
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(dueTime = "23:59")))
        assertTrue(quickTaskShouldAutoExpandForEdit(defaultState.copy(dueTime = "18:30")))
        // 日期不匹配快捷预设
        assertTrue(
            quickTaskShouldAutoExpandForEdit(
                defaultState.copy(dueDate = "2026-12-25", isPresetDate = false)
            )
        )
        // 格式错误同样自动展开
        assertTrue(
            quickTaskShouldAutoExpandForEdit(
                defaultState.copy(dueTime = "oops", timeFormatInvalid = true)
            )
        )
        assertTrue(
            quickTaskShouldAutoExpandForEdit(
                defaultState.copy(dueDate = "bad", isPresetDate = false, dateFormatInvalid = true)
            )
        )
    }

    // ---- 保存校验与错误定位 ----

    @Test
    fun invalidFieldFollowsTitleThenDateThenTimePrecedence() {
        assertEquals(QuickTaskInvalidField.TITLE, quickTaskInvalidField("  ", "bad", "bad"))
        assertEquals(QuickTaskInvalidField.DATE, quickTaskInvalidField("实验报告", "bad", "bad"))
        assertEquals(QuickTaskInvalidField.TIME, quickTaskInvalidField("实验报告", "2026-12-20", "bad"))
        assertEquals(QuickTaskInvalidField.NONE, quickTaskInvalidField("实验报告", "", ""))
        assertEquals(QuickTaskInvalidField.NONE, quickTaskInvalidField("实验报告", " 2026-12-20 ", " 23:59 "))
        assertEquals(QuickTaskInvalidField.NONE, quickTaskInvalidField("实验报告", "", "23:59"))
    }

    @Test
    fun invalidFieldRejectsImpossibleDateAndOutOfRangeTime() {
        assertEquals(QuickTaskInvalidField.DATE, quickTaskInvalidField("实验报告", "2026-02-30", ""))
        assertEquals(QuickTaskInvalidField.TIME, quickTaskInvalidField("实验报告", "2026-12-20", "24:00"))
        assertEquals(QuickTaskInvalidField.TIME, quickTaskInvalidField("实验报告", "2026-12-20", "23:60"))
        // D2：合法的单数字小时（H:mm，如 9:30）与旧数据/各模块统一接受，保存后规范为 09:30；
        // 越界的小时/分钟（24:00、23:60）仍然拒绝。
        assertEquals(QuickTaskInvalidField.NONE, quickTaskInvalidField("实验报告", "2026-12-20", "9:30"))
    }

    // ---- 主表单实时「已选 日期 / 时间」说明 ----

    @Test
    fun liveSummaryShowsSelectedDateAndTimeOrNoTime() {
        val withTime = quickTaskLiveSummary(today, "2026-12-20", "23:59")
        assertFalse(withTime.isError)
        assertEquals("已选 12月20日（周日） · 23:59 截止", withTime.text)

        val noTime = quickTaskLiveSummary(today, "2026-12-20", "")
        assertFalse(noTime.isError)
        assertEquals("已选 12月20日（周日） · 不设具体时刻", noTime.text)

        val noDate = quickTaskLiveSummary(today, "", "")
        assertFalse(noDate.isError)
        assertEquals("不设截止日期（保存后显示「无期限」） · 不设具体时刻", noDate.text)

        val noDateWithTime = quickTaskLiveSummary(today, "", "20:00")
        assertFalse(noDateWithTime.isError)
        assertEquals("不设截止日期（保存后显示「无期限」） · 20:00 截止", noDateWithTime.text)
    }

    @Test
    fun liveSummaryUsesYearForOtherYearAndWeekday() {
        val summary = quickTaskLiveSummary(today, "2027-01-01", "12:00")
        assertFalse(summary.isError)
        assertEquals("已选 2027年1月1日（周五） · 12:00 截止", summary.text)
        assertEquals("12月20日（周日）", quickTaskDateLabel(LocalDate.of(2026, 12, 20), today))
        assertEquals("2027年1月1日（周五）", quickTaskDateLabel(LocalDate.of(2027, 1, 1), today))
    }

    @Test
    fun liveSummaryFlagsInvalidDateOrTimeFormats() {
        val badDate = quickTaskLiveSummary(today, "2026/12/20", "")
        assertTrue(badDate.isError)
        assertTrue(badDate.text.contains("日期格式应为 YYYY-MM-DD"))

        val badTime = quickTaskLiveSummary(today, "2026-12-20", "25:00")
        assertTrue(badTime.isError)
        assertTrue(badTime.text.contains("时间格式应为 HH:mm（24 小时制）"))
        assertTrue(badTime.text.startsWith("已选 12月20日（周日）"))

        val both = quickTaskLiveSummary(today, "bad", "bad")
        assertTrue(both.isError)
        assertTrue(both.text.contains("日期格式应为 YYYY-MM-DD"))
        assertTrue(both.text.contains("时间格式应为 HH:mm（24 小时制）"))
    }

    // ---- 提醒初始值语义 ----

    @Test
    fun initialReminderNormalizationPreservesSemantics() {
        assertEquals(
            TodoTaskItem.REMINDER_LEGACY_DEFAULT,
            normalizeInitialTaskReminder(TodoTaskItem.REMINDER_LEGACY_DEFAULT)
        )
        assertEquals(
            TodoTaskItem.REMINDER_NONE,
            normalizeInitialTaskReminder(TodoTaskItem.REMINDER_NONE)
        )
        assertEquals(0, normalizeInitialTaskReminder(0))
        assertEquals(30, normalizeInitialTaskReminder(30))
        assertEquals(1440, normalizeInitialTaskReminder(1440))
        assertEquals(
            TodoTaskItem.REMINDER_LEGACY_DEFAULT,
            normalizeInitialTaskReminder(-99)
        )
    }

    // ---- 全部课程：去重 / 默认前 6 / 展开全部 / 筛选 / 选中置顶 ----

    private val twelveCourses = (1..12).map { "示例课程$it" }

    @Test
    fun courseChoicesTrimDropBlanksAndDedupeWithoutTruncating() {
        val raw = listOf(" 示例课程1 ", "", "   ", "示例课程2", "示例课程1", "示例课程3") +
            (4..12).map { "示例课程$it" }
        val choices = quickTaskCourseChoices(raw)
        assertEquals(12, choices.size)
        assertEquals("示例课程1", choices.first())
        assertEquals("示例课程12", choices.last())
    }

    @Test
    fun collapsedCoursesShowFirstSixAndExpandedShowsAll() {
        val choices = quickTaskCourseChoices(twelveCourses)
        val collapsed = quickTaskVisibleCourses(choices, coursesExpanded = false, courseFilter = "", selectedCourseName = "")
        assertEquals((1..6).map { "示例课程$it" }, collapsed)
        // take(10) 不得回来：展开后是全部 12 门
        val expanded = quickTaskVisibleCourses(choices, coursesExpanded = true, courseFilter = "", selectedCourseName = "")
        assertEquals(12, expanded.size)
        assertEquals((1..12).map { "示例课程$it" }, expanded)
    }

    @Test
    fun collapsedCoursesPinSelectedCourseEvenWhenOutsideFirstSix() {
        val choices = quickTaskCourseChoices(twelveCourses)
        // 选中的第 10 门在折叠态必须可见，并置顶
        val pinnedOutside = quickTaskVisibleCourses(choices, coursesExpanded = false, courseFilter = "", selectedCourseName = "示例课程10")
        assertEquals("示例课程10", pinnedOutside.first())
        assertEquals(7, pinnedOutside.size)
        assertEquals(setOf("示例课程10") + (1..6).map { "示例课程$it" }, pinnedOutside.toSet())
        // 选中的在前 6 门内时置顶且不重复
        val pinnedInside = quickTaskVisibleCourses(choices, coursesExpanded = false, courseFilter = "", selectedCourseName = "示例课程3")
        assertEquals("示例课程3", pinnedInside.first())
        assertEquals(6, pinnedInside.size)
        assertEquals(pinnedInside.size, pinnedInside.distinct().size)
    }

    @Test
    fun expandedCourseFilterMatchesKeywordAndKeepsAllWhenBlank() {
        val choices = quickTaskCourseChoices(twelveCourses)
        val filtered = quickTaskVisibleCourses(choices, coursesExpanded = true, courseFilter = " 课程1", selectedCourseName = "")
        // 示例课程1、示例课程10、示例课程11、示例课程12
        assertEquals(listOf("示例课程1", "示例课程10", "示例课程11", "示例课程12"), filtered)
        assertEquals(choices, quickTaskFilterCourses(choices, "   "))
        assertTrue(quickTaskFilterCourses(choices, "不存在").isEmpty())
    }
}
