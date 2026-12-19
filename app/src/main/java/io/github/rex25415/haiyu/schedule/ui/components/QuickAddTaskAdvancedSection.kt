package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.normalizeTaskPriority
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.model.taskPriorityLabel
import io.github.rex25415.haiyu.schedule.model.taskReminderSummary
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 课程候选折叠时默认展示的课程数；超过该数量时提供「展开全部 + 关键词筛选」。 */
internal const val COURSE_COLLAPSED_LIMIT = 6

/** 已同步课程候选：去首尾空白、去空行、按原顺序去重（不截断，全部保留）。 */
internal fun quickTaskCourseChoices(availableCourses: List<String>): List<String> =
    availableCourses.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** 课程关键词筛选：忽略大小写，空关键词返回全部。 */
internal fun quickTaskFilterCourses(courseChoices: List<String>, keyword: String): List<String> {
    val cleanKeyword = keyword.trim()
    if (cleanKeyword.isEmpty()) return courseChoices
    return courseChoices.filter { it.contains(cleanKeyword, ignoreCase = true) }
}

/**
 * 当前实际展示的课程 chips：
 * - 展开后或总数 ≤ [COURSE_COLLAPSED_LIMIT]：展示筛选后的全部候选；
 * - 折叠且超过上限：只展示前 6 门，并把已选课程置顶保留（即使它在第 7 门之后），不静默丢掉选中项。
 */
internal fun quickTaskVisibleCourses(
    courseChoices: List<String>,
    coursesExpanded: Boolean,
    courseFilter: String,
    selectedCourseName: String
): List<String> {
    val filtered = quickTaskFilterCourses(courseChoices, courseFilter)
    if (coursesExpanded || courseChoices.size <= COURSE_COLLAPSED_LIMIT) return filtered
    val base = courseChoices.take(COURSE_COLLAPSED_LIMIT)
    val selected = selectedCourseName.trim()
    return if (selected.isNotEmpty() && selected in courseChoices) {
        listOf(selected) + base.filter { it != selected }
    } else {
        base
    }
}

/** 快速日期快捷项：文案 + 相对今天偏移的自然日数。 */
internal data class QuickTaskDatePreset(val label: String, val offsetDays: Long)

/** 快捷日期预设（「其他日期…」「不设日期」由弹窗单独渲染，因为它们不是固定偏移）。 */
internal val QUICK_TASK_DATE_PRESETS: List<QuickTaskDatePreset> = listOf(
    QuickTaskDatePreset("今天", 0),
    QuickTaskDatePreset("明天", 1),
    QuickTaskDatePreset("3天后", 3),
    QuickTaskDatePreset("下周", 7)
)

/** 主表单上一行可点选的截止时间快捷项；空串表示不设具体时刻。 */
internal val QUICK_TASK_TIME_CHOICES: List<Pair<String, String>> = listOf(
    "不设时间" to "",
    "23:59" to "23:59",
    "12:00" to "12:00",
    "20:00" to "20:00"
)

private val QUICK_TASK_TIME_VALUES: Set<String> =
    QUICK_TASK_TIME_CHOICES.map { it.second }.filter { it.isNotEmpty() }.toSet()

private val QUICK_TASK_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun quickTaskDateChoices(
    today: LocalDate,
    formatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
): List<Pair<String, String>> = QUICK_TASK_DATE_PRESETS.map { it.label to today.plusDays(it.offsetDays).format(formatter) }

internal fun defaultQuickTaskDueDate(
    today: LocalDate,
    formatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
): String = today.plusDays(1).format(formatter)

/**
 * 初始截止日期：新建默认明天（today+1）；显式传入的 initialDueDate 优先；编辑已有任务时原样回填，
 * 空串代表「不设日期」必须保留，不能被明天覆盖。
 */
internal fun initialQuickTaskDueDate(
    existingDueDate: String?,
    initialDueDate: String,
    today: LocalDate
): String = when {
    existingDueDate != null -> existingDueDate
    initialDueDate.isNotBlank() -> initialDueDate
    else -> defaultQuickTaskDueDate(today)
}

/** 提醒初始值语义与原弹窗一致：>=0 为提前分钟数，-2 为不提醒，其余负数回落到旧默认（-1）。 */
internal fun normalizeInitialTaskReminder(raw: Int): Int = when {
    raw >= 0 -> raw
    raw == TodoTaskItem.REMINDER_NONE -> TodoTaskItem.REMINDER_NONE
    else -> TodoTaskItem.REMINDER_LEGACY_DEFAULT
}

/**
 * 「更多选项」折叠区里的高级字段快照。
 * 只描述已选值（不含可识别个人的课程名 / 备注全文），用于决定编辑时初始展开与折叠态摘要。
 */
internal data class QuickTaskAdvancedState(
    val courseName: String = "",
    val priority: Int = TodoTaskItem.PRIORITY_NORMAL,
    val reminderMinutesBefore: Int = TodoTaskItem.REMINDER_LEGACY_DEFAULT,
    val note: String = "",
    val dueTime: String = "",
    val dueDate: String = "",
    val isPresetDate: Boolean = true,
    val dateFormatInvalid: Boolean = false,
    val timeFormatInvalid: Boolean = false
)

/** 快速表单里可聚焦的输入框；键盘弹出 / 收起时用于把当前输入框滚回视野。 */
internal enum class QuickTaskInputField { TITLE, COURSE, COURSE_FILTER, DATE, TIME, NOTE }

internal fun weekdayLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

/** 快捷实时说明使用的紧凑日期文案：同年省略年份，跨年补全年份。 */
internal fun quickTaskDateLabel(date: LocalDate, today: LocalDate): String {
    val dateText = if (date.year == today.year) {
        "${date.monthValue}月${date.dayOfMonth}日"
    } else {
        "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
    }
    return "$dateText（${weekdayLabel(date.dayOfWeek)}）"
}

/**
 * 折叠态「更多选项」同行显示的紧凑摘要片段（不含标题本身）。
 * 仅列出非默认高级值：已选课程 / 自定义日期 / 自定义时间 / 重要或紧急 / 提醒策略 / 有备注；错误优先提示。
 */
internal fun quickTaskAdvancedSummary(state: QuickTaskAdvancedState): List<String> {
    val parts = mutableListOf<String>()
    if (state.courseName.isNotBlank()) parts += "已选课程"
    if (state.dateFormatInvalid) {
        parts += "日期格式有误"
    } else if (state.dueDate.trim().isNotEmpty() && !state.isPresetDate) {
        parts += "自定义日期"
    }
    if (state.timeFormatInvalid) {
        parts += "时间格式有误"
    } else {
        val cleanTime = state.dueTime.trim()
        if (cleanTime.isNotEmpty() && cleanTime !in QUICK_TASK_TIME_VALUES) {
            parts += "自定义时间 $cleanTime"
        }
    }
    if (normalizeTaskPriority(state.priority) != TodoTaskItem.PRIORITY_NORMAL) {
        parts += taskPriorityLabel(state.priority)
    }
    taskReminderSummary(state.reminderMinutesBefore)?.let { parts += it }
    if (state.note.isNotBlank()) parts += "有备注"
    return parts
}

/**
 * 编辑已有任务时是否需要自动展开「更多选项」：
 * 只要存在课程 / 非普通优先级 / 非默认提醒 / 备注 / 任意时间 / 非快捷日期（含格式错误）就展开。
 * 空 dueDate（不设日期）本身就是快捷项，不因此展开。
 */
internal fun quickTaskShouldAutoExpandForEdit(state: QuickTaskAdvancedState): Boolean =
    state.courseName.isNotBlank() ||
        normalizeTaskPriority(state.priority) != TodoTaskItem.PRIORITY_NORMAL ||
        state.reminderMinutesBefore != TodoTaskItem.REMINDER_LEGACY_DEFAULT ||
        state.note.isNotBlank() ||
        state.dueTime.isNotBlank() ||
        state.dateFormatInvalid ||
        state.timeFormatInvalid ||
        (state.dueDate.trim().isNotEmpty() && !state.isPresetDate)

/** 弹窗实例首次进入时的展开状态：默认折叠；编辑已有任务且带非默认高级值才自动展开。 */
internal fun initialQuickTaskAdvancedExpanded(
    isEditing: Boolean,
    state: QuickTaskAdvancedState
): Boolean = isEditing && quickTaskShouldAutoExpandForEdit(state)

/** 保存时按原优先级校验的出错字段：任务内容 > 日期格式 > 时间格式。 */
internal enum class QuickTaskInvalidField { NONE, TITLE, DATE, TIME }

internal fun quickTaskInvalidField(title: String, dueDate: String, dueTime: String): QuickTaskInvalidField {
    val cleanDate = dueDate.trim()
    val cleanTime = dueTime.trim()
    return when {
        title.trim().isEmpty() -> QuickTaskInvalidField.TITLE
        cleanDate.isNotEmpty() && parseTaskDueDate(cleanDate) == null -> QuickTaskInvalidField.DATE
        cleanTime.isNotEmpty() && parseTaskDueTime(cleanTime) == null -> QuickTaskInvalidField.TIME
        else -> QuickTaskInvalidField.NONE
    }
}

/** 主表单「已选 日期/时间」实时说明（压缩为一行文案 + 是否需要红字提示）。 */
internal data class QuickTaskLiveSummary(val text: String, val isError: Boolean)

internal fun quickTaskLiveSummary(today: LocalDate, dueDate: String, dueTime: String): QuickTaskLiveSummary {
    val cleanDate = dueDate.trim()
    val cleanTime = dueTime.trim()
    val parsedDate = parseTaskDueDate(cleanDate)
    val parsedTime = parseTaskDueTime(cleanTime)
    val dateInvalid = cleanDate.isNotEmpty() && parsedDate == null
    val timeInvalid = cleanTime.isNotEmpty() && parsedTime == null

    val dateText = when {
        dateInvalid -> "日期格式应为 YYYY-MM-DD，例如 2026-12-20"
        parsedDate != null -> "已选 ${quickTaskDateLabel(parsedDate, today)}"
        else -> "不设截止日期（保存后显示「无期限」）"
    }
    val timeText = when {
        timeInvalid -> "时间格式应为 HH:mm（24 小时制）"
        parsedTime != null -> "${parsedTime.format(QUICK_TASK_TIME_FORMATTER)} 截止"
        else -> "不设具体时刻"
    }
    return QuickTaskLiveSummary(text = "$dateText · $timeText", isError = dateInvalid || timeInvalid)
}

/**
 * 折叠态「更多选项」行式入口：整行可点（≥48dp），带 Button role、展开状态与点击动作说明。
 * v6 Coastal Editorial：不再用填充大卡 + 描边框，改为发丝线上的一行 ink 文字入口
 * （展开箭头 + SemiBold「更多选项」+ 安静的摘要）；错误时整行转 error 色、不铺糖果底。
 * 摘要与标题在同一行内自然换行，不横向滚动、不截断高级值信息。
 */
@Composable
internal fun QuickTaskMoreOptionsRow(
    expanded: Boolean,
    summary: List<String>,
    hasError: Boolean,
    onToggle: () -> Unit
) {
    val shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    val titleColor = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val summaryColor = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    val toggleLabel = if (expanded) "收起更多选项" else "展开更多选项"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = toggleLabel, onClick = onToggle)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = titleColor,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    )
                ) {
                    append("更多选项")
                }
                if (summary.isNotEmpty()) {
                    append(" · ")
                    withStyle(SpanStyle(color = summaryColor, fontWeight = FontWeight.Medium)) {
                        append(summary.joinToString(" · "))
                    }
                }
            },
            style = MaterialTheme.typography.labelLarge,
            color = titleColor,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 「更多选项」展开区：完整保留原弹窗的低频字段与校验。
 * 所属课程（全部课程去重 chips、默认前 6 门、展开全部 N 门、展开后筛选、选中置顶）、
 * 精确日期 / 时间输入、优先级、提前提醒（含说明）、备注。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun QuickAddTaskAdvancedSection(
    courseName: String,
    onCourseNameChange: (String) -> Unit,
    availableCourses: List<String>,
    coursesExpanded: Boolean,
    onCoursesExpandedChange: (Boolean) -> Unit,
    courseFilter: String,
    onCourseFilterChange: (String) -> Unit,
    dueDate: String,
    onDueDateChange: (String) -> Unit,
    dueTime: String,
    onDueTimeChange: (String) -> Unit,
    priority: Int,
    onPriorityChange: (Int) -> Unit,
    reminderMinutesBefore: Int,
    reminderChoices: List<Pair<String, Int>>,
    onReminderChange: (Int) -> Unit,
    note: String,
    onNoteChange: (String) -> Unit,
    dateFormatInvalid: Boolean,
    dueTimeFormatInvalid: Boolean,
    dateSupportingText: String,
    timeSupportingText: String,
    reminderHint: String?,
    dateBringIntoView: BringIntoViewRequester,
    timeBringIntoView: BringIntoViewRequester,
    courseBringIntoView: BringIntoViewRequester,
    courseFilterBringIntoView: BringIntoViewRequester,
    noteBringIntoView: BringIntoViewRequester,
    onFieldFocusChanged: (QuickTaskInputField, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    // 保留全部已同步课程候选（不再 take(12) / take(10) 静默截断），用 FlowRow 自动换行承载；
    // 课程很多时默认折叠为前几门，可「展开全部 + 关键词筛选」，任何一门都可到达。
    val courseChoices = remember(availableCourses) { quickTaskCourseChoices(availableCourses) }
    val selectedCourseName = courseName.trim()
    val filteredCourseChoices = remember(courseChoices, courseFilter) {
        quickTaskFilterCourses(courseChoices, courseFilter)
    }
    val visibleCourseChoices = quickTaskVisibleCourses(
        courseChoices = courseChoices,
        coursesExpanded = coursesExpanded,
        courseFilter = courseFilter,
        selectedCourseName = selectedCourseName
    )
    val priorityChoices = listOf(
        TodoTaskItem.PRIORITY_NORMAL to "普通",
        TodoTaskItem.PRIORITY_IMPORTANT to "重要",
        TodoTaskItem.PRIORITY_URGENT to "紧急"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f))

        // 所属课程（可选）：可直接输入；已同步课程候选展示完整名称，多课时可展开全部 + 关键词筛选。
        OutlinedTextField(
            value = courseName,
            onValueChange = onCourseNameChange,
            label = { Text("所属课程（可选）") },
            placeholder = { Text("如：大学物理IIx2") },
            singleLine = true,
            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
            colors = quickTaskFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(courseBringIntoView)
                .onFocusChanged { onFieldFocusChanged(QuickTaskInputField.COURSE, it.isFocused) }
        )
        if (courseChoices.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (coursesExpanded && courseFilter.isNotBlank()) {
                        "已同步课程：匹配 ${filteredCourseChoices.size} / ${courseChoices.size} 门"
                    } else {
                        "点选已同步课程（${courseChoices.size} 门，再点取消）"
                    },
                    style = HaiyuEditorial.Meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                if (coursesExpanded && courseChoices.size > COURSE_COLLAPSED_LIMIT) {
                    OutlinedTextField(
                        value = courseFilter,
                        onValueChange = onCourseFilterChange,
                        label = { Text("筛选课程") },
                        placeholder = { Text("输入关键词，如：英语") },
                        singleLine = true,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        colors = quickTaskFieldColors(),
                        trailingIcon = if (courseFilter.isNotEmpty()) {
                            {
                                IconButton(onClick = { onCourseFilterChange("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "清空课程筛选",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(courseFilterBringIntoView)
                            .onFocusChanged { onFieldFocusChanged(QuickTaskInputField.COURSE_FILTER, it.isFocused) }
                    )
                }
                if (visibleCourseChoices.isEmpty()) {
                    Text(
                        text = "没有匹配的已同步课程，可直接在上方课程框输入完整名称。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)
                    )
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        visibleCourseChoices.forEach { cName ->
                            val selected = selectedCourseName == cName
                            TaskOptionChip(
                                label = cName,
                                selected = selected,
                                onClick = { onCourseNameChange(if (selected) "" else cName) },
                                maxLines = 3
                            )
                        }
                    }
                }
                if (courseChoices.size > COURSE_COLLAPSED_LIMIT) {
                    TextButton(
                        onClick = {
                            val nextExpanded = !coursesExpanded
                            onCoursesExpandedChange(nextExpanded)
                            if (!nextExpanded) onCourseFilterChange("")
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = if (coursesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = if (coursesExpanded) "收起课程" else "展开全部 ${courseChoices.size} 门课程",
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // 精确日期 / 时间：保留原 YYYY-MM-DD / HH:mm 输入、错误红字与 supporting text；同组两字段收紧间距。
        TaskSectionLabel("精确日期与时间")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = dueDate,
                onValueChange = onDueDateChange,
                label = { Text("截止日期") },
                placeholder = { Text("YYYY-MM-DD") },
                singleLine = true,
                isError = dateFormatInvalid,
                supportingText = { Text(dateSupportingText) },
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                colors = quickTaskFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(dateBringIntoView)
                    .onFocusChanged { onFieldFocusChanged(QuickTaskInputField.DATE, it.isFocused) }
            )
            OutlinedTextField(
                value = dueTime,
                onValueChange = onDueTimeChange,
                label = { Text("截止时间（可选）") },
                placeholder = { Text("HH:mm") },
                singleLine = true,
                isError = dueTimeFormatInvalid,
                supportingText = { Text(timeSupportingText) },
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                colors = quickTaskFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(timeBringIntoView)
                    .onFocusChanged { onFieldFocusChanged(QuickTaskInputField.TIME, it.isFocused) }
            )
        }

        TaskSectionLabel("优先级")
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            priorityChoices.forEach { (value, label) ->
                TaskOptionChip(
                    label = label,
                    selected = normalizeTaskPriority(priority) == value,
                    onClick = { onPriorityChange(value) }
                )
            }
        }

        TaskSectionLabel("提前提醒")
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                reminderChoices.forEach { (label, value) ->
                    TaskOptionChip(
                        label = label,
                        selected = reminderMinutesBefore == value,
                        onClick = { onReminderChange(value) }
                    )
                }
            }
            reminderHint?.let { TaskInfoHint(it) }
        }

        EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f))
        OutlinedTextField(
            value = note,
            onValueChange = onNoteChange,
            label = { Text("备注（选填）") },
            placeholder = { Text("如：学习通提交 / 交给学委") },
            maxLines = 3,
            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
            colors = quickTaskFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(noteBringIntoView)
                .onFocusChanged { onFieldFocusChanged(QuickTaskInputField.NOTE, it.isFocused) }
        )
    }
}
