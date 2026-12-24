package io.github.rex25415.haiyu.schedule.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TASK_DUE_TIME_REGEX = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")
private val TASK_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val TASK_QUERY_SPLIT_REGEX = Regex("\\s+")

internal enum class TaskListFilter(val label: String) {
    ALL("全部"),
    PENDING("未完成"),
    COMPLETED("已完成"),
    HIGH_PRIORITY("重要/紧急"),
    OVERDUE("逾期")
}

/**
 * 解析 24 小时制截止时间：接受 `HH:mm` 与旧数据/导入里可能出现的 `H:mm`（时 0..23、分 00..59 两位）。
 * 全应用唯一口径：任务列表/逾期/排序/格式化、DDL 提醒、7 天议程与每日简报都复用本函数。
 * 空串、24:00、23:60、9:60、9:5、7:0 等非法值返回 null。
 */
internal fun parseTaskDueTime(raw: String): LocalTime? {
    val text = raw.trim()
    val match = TASK_DUE_TIME_REGEX.matchEntire(text) ?: return null
    return LocalTime.of(match.groupValues[1].toInt(), match.groupValues[2].toInt())
}

internal fun parseTaskDueDate(raw: String): LocalDate? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return try {
        LocalDate.parse(text)
    } catch (_: Exception) {
        null
    }
}

internal fun normalizeTaskPriority(priority: Int): Int =
    priority.coerceIn(TodoTaskItem.PRIORITY_NORMAL, TodoTaskItem.PRIORITY_URGENT)

internal fun taskPriorityLabel(priority: Int): String = when (normalizeTaskPriority(priority)) {
    TodoTaskItem.PRIORITY_URGENT -> "紧急"
    TodoTaskItem.PRIORITY_IMPORTANT -> "重要"
    else -> "普通"
}

/** 卡片上展示的提醒摘要；旧默认(-1)不额外占一行，返回 null。 */
internal fun taskReminderSummary(minutesBefore: Int): String? = when {
    minutesBefore == TodoTaskItem.REMINDER_NONE -> "不提醒"
    minutesBefore < 0 -> null
    minutesBefore == 0 -> "截止时提醒"
    minutesBefore == 60 -> "提前1小时"
    minutesBefore == 1440 -> "提前1天"
    else -> "提前${minutesBefore}分钟"
}

/**
 * 是否已逾期：有合法 dueTime 时按精确截止时刻比较；无有效时间时沿用旧规则按自然日比较。
 * 已完成任务不计入逾期。
 */
internal fun isTaskOverdue(task: TodoTaskItem, now: LocalDateTime): Boolean {
    if (task.isDone) return false
    val dueDate = parseTaskDueDate(task.dueDate) ?: return false
    val dueTime = parseTaskDueTime(task.dueTime)
    return if (dueTime != null) {
        LocalDateTime.of(dueDate, dueTime).isBefore(now)
    } else {
        dueDate.isBefore(now.toLocalDate())
    }
}

internal fun taskMatchesQuery(task: TodoTaskItem, query: String): Boolean {
    val tokens = query.trim().lowercase(Locale.ROOT).split(TASK_QUERY_SPLIT_REGEX).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return true
    val haystack = listOf(task.title, task.courseName, task.note)
        .joinToString("\n")
        .lowercase(Locale.ROOT)
    return tokens.all { it in haystack }
}

internal fun filterAndSortTasks(
    tasks: List<TodoTaskItem>,
    query: String,
    filter: TaskListFilter,
    now: LocalDateTime
): List<TodoTaskItem> {
    return tasks.asSequence()
        .filter { task ->
            val filterMatch = when (filter) {
                TaskListFilter.ALL -> true
                TaskListFilter.PENDING -> !task.isDone
                TaskListFilter.COMPLETED -> task.isDone
                TaskListFilter.HIGH_PRIORITY ->
                    normalizeTaskPriority(task.priority) >= TodoTaskItem.PRIORITY_IMPORTANT
                TaskListFilter.OVERDUE -> isTaskOverdue(task, now)
            }
            filterMatch && taskMatchesQuery(task, query)
        }
        .sortedWith(
            compareBy<TodoTaskItem> { it.isDone }
                .thenBy { parseTaskDueDate(it.dueDate)?.toString() ?: "9999-12-31" }
                .thenBy { parseTaskDueTime(it.dueTime)?.format(TASK_TIME_FORMATTER) ?: "99:99" }
                .thenByDescending { normalizeTaskPriority(it.priority) }
                .thenBy { it.title }
        )
        .toList()
}

/** 卡片日期文案：今天/明天/昨天 + 可选 HH:mm；跨年日期带年份。 */
internal fun formatTaskDueDateTime(task: TodoTaskItem, now: LocalDateTime): String {
    val rawDate = task.dueDate.trim()
    if (rawDate.isEmpty()) return ""
    val date = parseTaskDueDate(rawDate) ?: return rawDate
    val today = now.toLocalDate()
    val dateLabel = when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> if (date.year == today.year) {
            "${date.monthValue}月${date.dayOfMonth}日"
        } else {
            "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
        }
    }
    val time = parseTaskDueTime(task.dueTime)
    return if (time != null) "$dateLabel ${time.format(TASK_TIME_FORMATTER)}" else dateLabel
}

/** 延后一天：保留 id/标题/课程/备注/优先级/提醒等所有字段，只把合法日期 +1；无有效日期返回 null。 */
internal fun postponeTaskOneDay(task: TodoTaskItem): TodoTaskItem? {
    val dueDate = parseTaskDueDate(task.dueDate) ?: return null
    return task.copy(dueDate = dueDate.plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE))
}
