package io.github.rex25415.haiyu.schedule.ui.components

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlarmOn
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.normalizeTaskPriority
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 广海三校区标准 & 错峰作息速查表
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BellScheduleReferenceDialog(
    initialCampus: GdouCampus,
    onDismiss: () -> Unit
) {
    var selectedCampus by remember { mutableStateOf(initialCampus) }
    val slots = remember(selectedCampus) { GdouTimeRules.slotsForCampus(selectedCampus) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("广海作息时间速查表") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GdouCampus.entries.forEach { campus ->
                        val selected = selectedCampus == campus
                        FilterChip(
                            selected = selected,
                            onClick = { selectedCampus = campus },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            label = {
                                Text(
                                    campus.label.removeSuffix("校区"),
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 2,
                                    softWrap = true,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "${selectedCampus.label}错峰提示",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = selectedCampus.shortDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Table header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("节次", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.width(42.dp))
                    Text("常规（共${slots.size}节）", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("错峰（可下滑）", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider()

                slots.forEach { slot ->
                    val staggeredNote = when (selectedCampus) {
                        GdouCampus.HAIBIN, GdouCampus.HUGUANG -> when (slot.number) {
                            3 -> "3-4连 10:05起"
                            4 -> "至 11:35"
                            7 -> "7-8连 16:25起"
                            8 -> "至 17:50"
                            else -> "同常规"
                        }
                        GdouCampus.YANGJIANG -> when (slot.number) {
                            3 -> "非慎思 10:10起"
                            4 -> "至 11:40"
                            else -> "同常规"
                        }
                    }
                    val isStaggered = staggeredNote != "同常规"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "第${slot.number}节",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.width(48.dp)
                        )
                        Text(
                            text = "${slot.startTime} - ${slot.endTime}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = if (isStaggered) MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = staggeredNote,
                                fontSize = 11.sp,
                                fontWeight = if (isStaggered) FontWeight.Bold else FontWeight.Normal,
                                color = if (isStaggered) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.padding(horizontal = if (isStaggered) 6.dp else 0.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (slot.number == 4 || slot.number == 8) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("知道了") }
        }
    )
}

/**
 * 同班/室友课表分享码互传弹窗（一键复制 / 粘贴导入，纯离线无账号隐私）
 */
@Composable
fun ScheduleShareCodeDialog(
    shareCode: String?,
    onCopyCode: (String) -> Unit,
    onImportCode: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var pasteInput by remember { mutableStateOf("") }
    var includeDownloadHint by remember { mutableStateOf(true) }
    var pendingOverwriteCode by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("同班课表互传（分享码）") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("发给室友 / 同班同学", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "仅导出课表本身（课程名、任课教师、教室、节次、周次、学分等）与校区作息；" +
                                "课堂笔记、考勤/加分次数、自定义时间不会导出，也不含学号密码等账号隐私。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { includeDownloadHint = !includeDownloadHint }
                                .padding(vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = includeDownloadHint,
                                onCheckedChange = { includeDownloadHint = it },
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "复制时附带下载页提示（方便未装同学安装）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = {
                                shareCode?.let { raw ->
                                    onCopyCode(AppUpdateManager.wrapShareCodeForClassmate(raw, includeDownloadHint))
                                }
                            },
                            enabled = !shareCode.isNullOrBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (shareCode.isNullOrBlank()) "暂无课程可分享" else "复制我的课表分享码")
                        }
                    }
                }

                HorizontalDivider()

                Text("导入同学发来的分享码", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = pasteInput,
                    onValueChange = { pasteInput = it },
                    placeholder = { Text("粘贴分享码（支持旧版互导）") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            val clipText = clipboard.getText()?.text.orEmpty()
                            if (clipText.isNotBlank()) pasteInput = clipText
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("粘贴剪贴板", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            if (pasteInput.isNotBlank()) {
                                pendingOverwriteCode = pasteInput.trim()
                            }
                        },
                        enabled = pasteInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("导入课表", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )

    val codeToImport = pendingOverwriteCode
    if (codeToImport != null) {
        AlertDialog(
            onDismissRequest = { pendingOverwriteCode = null },
            title = { Text("覆盖当前课表并导入？") },
            text = {
                Text(
                    "导入会用对方的课表替换本机全部课程，并改用对方的校区与学期设置；" +
                "本机已有的单周调课/调休记录也会被清除。成绩、考试、作业不受影响。" +
                    "确认后会自动保存操作前快照，可在「设置 → 桌面小组件与数据备份」撤销上一次批量覆盖。"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingOverwriteCode = null
                        onImportCode(codeToImport)
                        onDismiss()
                    }
                ) { Text("覆盖并导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingOverwriteCode = null }) { Text("取消") }
            }
        )
    }
}

/**
 * 快捷记录或编辑作业 / 实验报告 DDL 弹窗（支持可视化日历选截止日期与课程关联）。
 *
 * 课程候选、快捷日期、截止时间、优先级、提前提醒等选项全部使用可换行的 [FlowRow]：
 * 在常见宽度与放大字号下会自动换行并完整露出，不再依赖横向滚动而把 chip 拦腰裁切。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun QuickAddTaskDialog(
    initialCourseName: String = "",
    availableCourses: List<String> = emptyList(),
    existingTask: TodoTaskItem? = null,
    initialTitle: String = "",
    initialDueDate: String = "",
    initialNote: String = "",
    dialogTitleOverride: String? = null,
    onDismiss: () -> Unit,
    onSave: (TodoTaskItem) -> Unit,
    initialDueTime: String = "",
    initialPriority: Int = TodoTaskItem.PRIORITY_NORMAL,
    initialReminderMinutesBefore: Int = TodoTaskItem.REMINDER_LEGACY_DEFAULT
) {
    val today = remember { LocalDate.now() }
    val fmt = remember { DateTimeFormatter.ISO_LOCAL_DATE }
    var title by remember(existingTask, initialTitle) {
        mutableStateOf(existingTask?.title ?: initialTitle)
    }
    var courseName by remember(initialCourseName, existingTask) {
        mutableStateOf(existingTask?.courseName ?: initialCourseName)
    }
    // 新任务默认「明天」(today+1)，落在快捷日期预设上并自动高亮；编辑已有任务时原样回填（空串 = 无期限也保留）。
    var dueDate by remember(existingTask, initialDueDate) {
        mutableStateOf(
            if (existingTask != null) existingTask.dueDate
            else initialDueDate.ifBlank { today.plusDays(1).format(fmt) }
        )
    }
    var note by remember(existingTask, initialNote) {
        mutableStateOf(existingTask?.note ?: initialNote)
    }
    var dueTime by remember(existingTask, initialDueTime) {
        mutableStateOf(existingTask?.dueTime ?: initialDueTime)
    }
    var priority by remember(existingTask, initialPriority) {
        mutableStateOf(normalizeTaskPriority(existingTask?.priority ?: initialPriority))
    }
    var reminderMinutesBefore by remember(existingTask, initialReminderMinutesBefore) {
        val raw = existingTask?.reminderMinutesBefore ?: initialReminderMinutesBefore
        mutableStateOf(
            when {
                raw >= 0 -> raw
                raw == TodoTaskItem.REMINDER_NONE -> TodoTaskItem.REMINDER_NONE
                else -> TodoTaskItem.REMINDER_LEGACY_DEFAULT
            }
        )
    }
    var titleError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var coursesExpanded by remember { mutableStateOf(false) }
    var courseFilter by remember { mutableStateOf("") }

    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val titleBringIntoView = remember { BringIntoViewRequester() }
    val dateBringIntoView = remember { BringIntoViewRequester() }
    val timeBringIntoView = remember { BringIntoViewRequester() }

    val quickDates = remember(today) {
        listOf(
            "今天" to today.format(fmt),
            "明天" to today.plusDays(1).format(fmt),
            "3天后" to today.plusDays(3).format(fmt),
            "下周" to today.plusDays(7).format(fmt)
        )
    }
    // 保留全部已同步课程候选（不再 take(12) / take(10) 静默截断），用 FlowRow 自动换行承载；
    // 课程很多时默认折叠为前几门，可「展开全部 + 关键词筛选」，任何一门都可到达。
    val courseChoices = remember(availableCourses) {
        availableCourses.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    val selectedCourseName = courseName.trim()
    val filteredCourseChoices = remember(courseChoices, courseFilter) {
        val keyword = courseFilter.trim()
        if (keyword.isEmpty()) courseChoices
        else courseChoices.filter { it.contains(keyword, ignoreCase = true) }
    }
    val visibleCourseChoices = if (coursesExpanded || courseChoices.size <= COURSE_COLLAPSED_LIMIT) {
        filteredCourseChoices
    } else {
        val base = courseChoices.take(COURSE_COLLAPSED_LIMIT)
        if (selectedCourseName.isNotEmpty() && selectedCourseName in courseChoices && selectedCourseName !in base) {
            base + selectedCourseName
        } else {
            base
        }
    }
    val parsedDueDate = remember(dueDate) { parseTaskDueDate(dueDate) }
    val parsedDueTime = remember(dueTime) { parseTaskDueTime(dueTime) }
    val dateFormatInvalid = dueDate.trim().isNotEmpty() && parsedDueDate == null
    val dueTimeFormatInvalid = dueTime.trim().isNotEmpty() && parsedDueTime == null
    val reminderNeedsTimeFallback = reminderMinutesBefore >= 0 && parsedDueTime == null
    val isPresetDate = quickDates.any { it.second == dueDate.trim() }
    val isCustomDate = dueDate.trim().isNotEmpty() && !isPresetDate
    val priorityChoices = listOf(
        TodoTaskItem.PRIORITY_NORMAL to "普通",
        TodoTaskItem.PRIORITY_IMPORTANT to "重要",
        TodoTaskItem.PRIORITY_URGENT to "紧急"
    )
    val reminderChoices = buildList {
        add("默认提醒" to TodoTaskItem.REMINDER_LEGACY_DEFAULT)
        add("不提醒" to TodoTaskItem.REMINDER_NONE)
        add("提前1小时" to 60)
        add("提前1天" to 1440)
        if (reminderMinutesBefore >= 0 && reminderMinutesBefore != 60 && reminderMinutesBefore != 1440) {
            val customLabel = if (reminderMinutesBefore == 0) "截止时提醒" else "提前${reminderMinutesBefore}分钟"
            add(customLabel to reminderMinutesBefore)
        }
    }
    val reminderHint: String? = when {
        reminderMinutesBefore == TodoTaskItem.REMINDER_NONE -> null
        parsedDueDate == null -> "未设有效截止日期，不会发送提醒；先设好截止日期。"
        reminderNeedsTimeFallback -> "未设置有效截止时间，将按当天 09:00 计算提醒时间。"
        reminderMinutesBefore == TodoTaskItem.REMINDER_LEGACY_DEFAULT ->
            "默认提醒：截止前晚 20:00 与当天 09:00；已过时点不补发。"
        else -> null
    }
    val titleSupportingText = titleError ?: "必填，写清作业 / 实验名称"
    val dateSupportingText = when {
        dateFormatInvalid -> "日期格式应为 YYYY-MM-DD，例如 2026-12-20"
        parsedDueDate != null ->
            "已选 ${parsedDueDate.year}年${parsedDueDate.monthValue}月${parsedDueDate.dayOfMonth}日（${weekdayLabel(parsedDueDate.dayOfWeek)}）"
        else -> "留空 = 不设截止日期（保存后显示「无期限」）"
    }
    val timeSupportingText = when {
        dueTimeFormatInvalid -> "时间格式应为 HH:mm，例如 23:59（24 小时制）"
        parsedDueTime != null -> "当天 ${parsedDueTime.format(TASK_TIME_PREVIEW_FORMATTER)} 截止"
        else -> "留空 = 不设具体时刻"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = dialogTitleOverride ?: if (existingTask == null) "记一条作业 / 实验 DDL" else "编辑作业 / 实验 DDL",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 任务内容（必填）：短标签 + 短 placeholder + supporting text，避免长文案撑高输入框。
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        if (titleError != null && it.isNotBlank()) titleError = null
                    },
                    label = { RequiredFieldLabel("任务内容") },
                    placeholder = { Text("如：第3章实验报告") },
                    singleLine = true,
                    isError = titleError != null,
                    supportingText = { Text(titleSupportingText) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(titleBringIntoView)
                )

                // 所属课程（可选）：可直接输入；已同步课程候选展示完整名称，多课时可展开全部 + 关键词筛选。
                OutlinedTextField(
                    value = courseName,
                    onValueChange = { courseName = it },
                    label = { Text("所属课程（可选）") },
                    placeholder = { Text("如：大学物理IIx2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (courseChoices.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (coursesExpanded && courseFilter.isNotBlank()) {
                                "已同步课程：匹配 ${filteredCourseChoices.size} / ${courseChoices.size} 门"
                            } else {
                                "点选已同步课程（${courseChoices.size} 门，再点取消）"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                        if (coursesExpanded && courseChoices.size > COURSE_COLLAPSED_LIMIT) {
                            OutlinedTextField(
                                value = courseFilter,
                                onValueChange = { courseFilter = it },
                                label = { Text("筛选课程") },
                                placeholder = { Text("输入关键词，如：英语") },
                                singleLine = true,
                                trailingIcon = if (courseFilter.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { courseFilter = "" }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "清空课程筛选",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                } else null,
                                modifier = Modifier.fillMaxWidth()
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
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                visibleCourseChoices.forEach { cName ->
                                    val selected = selectedCourseName == cName
                                    TaskOptionChip(
                                        label = cName,
                                        selected = selected,
                                        onClick = { courseName = if (selected) "" else cName },
                                        maxLines = 3
                                    )
                                }
                            }
                        }
                        if (courseChoices.size > COURSE_COLLAPSED_LIMIT) {
                            TextButton(
                                onClick = {
                                    coursesExpanded = !coursesExpanded
                                    if (!coursesExpanded) courseFilter = ""
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                // 截止日期：一组快捷 chips（「其他日期…」直接打开日历、「不设日期」= 无期限）+ 可手输字段（带格式校验与日期预览）。
                TaskSectionLabel("截止日期")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    quickDates.forEach { (label, dateStr) ->
                        TaskOptionChip(
                            label = label,
                            selected = dueDate.trim() == dateStr,
                            onClick = { dueDate = dateStr }
                        )
                    }
                    TaskOptionChip(
                        label = if (isCustomDate && parsedDueDate != null) {
                            "${parsedDueDate.monthValue}月${parsedDueDate.dayOfMonth}日"
                        } else {
                            "其他日期…"
                        },
                        selected = isCustomDate,
                        onClick = { showDatePicker = true }
                    )
                    TaskOptionChip(
                        label = "不设日期",
                        selected = dueDate.trim().isEmpty(),
                        onClick = { dueDate = "" }
                    )
                }
                OutlinedTextField(
                    value = dueDate,
                    onValueChange = { dueDate = it },
                    label = { Text("截止日期") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    isError = dateFormatInvalid,
                    supportingText = { Text(dateSupportingText) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(dateBringIntoView)
                )

                // 截止时间：快捷时刻 + 手动输入 HH:mm（可选）
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf(
                        "不设时间" to "",
                        "23:59" to "23:59",
                        "12:00" to "12:00",
                        "20:00" to "20:00"
                    ).forEach { (label, value) ->
                        TaskOptionChip(
                            label = label,
                            selected = dueTime.trim() == value,
                            onClick = { dueTime = value }
                        )
                    }
                }
                OutlinedTextField(
                    value = dueTime,
                    onValueChange = { dueTime = it },
                    label = { Text("截止时间（可选）") },
                    placeholder = { Text("HH:mm") },
                    singleLine = true,
                    isError = dueTimeFormatInvalid,
                    supportingText = { Text(timeSupportingText) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(timeBringIntoView)
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                TaskSectionLabel("优先级")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    priorityChoices.forEach { (value, label) ->
                        TaskOptionChip(
                            label = label,
                            selected = normalizeTaskPriority(priority) == value,
                            onClick = { priority = value }
                        )
                    }
                }

                TaskSectionLabel("提前提醒")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    reminderChoices.forEach { (label, value) ->
                        TaskOptionChip(
                            label = label,
                            selected = reminderMinutesBefore == value,
                            onClick = { reminderMinutesBefore = value }
                        )
                    }
                }
                reminderHint?.let { TaskInfoHint(it) }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    placeholder = { Text("如：学习通提交 / 交给学委") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = title.trim()
                    val cleanDate = dueDate.trim()
                    val cleanTime = dueTime.trim()
                    val newTitleError = if (trimmed.isEmpty()) "请填写任务内容" else null
                    titleError = newTitleError
                    val invalidField = when {
                        newTitleError != null -> 0
                        cleanDate.isNotEmpty() && parseTaskDueDate(cleanDate) == null -> 1
                        cleanTime.isNotEmpty() && parseTaskDueTime(cleanTime) == null -> 2
                        else -> -1
                    }
                    if (invalidField >= 0) {
                        // 校验不通过时自动滚回第一个出错位置并显示错误提示，避免“点了保存没反应”。
                        scope.launch {
                            when (invalidField) {
                                0 -> titleBringIntoView.bringIntoView()
                                1 -> dateBringIntoView.bringIntoView()
                                else -> timeBringIntoView.bringIntoView()
                            }
                        }
                        return@Button
                    }
                    val saved = if (existingTask != null) {
                        existingTask.copy(
                            title = trimmed,
                            courseName = courseName.trim(),
                            dueDate = cleanDate,
                            note = note.trim(),
                            isDemo = false,
                            dueTime = cleanTime,
                            priority = normalizeTaskPriority(priority),
                            reminderMinutesBefore = reminderMinutesBefore
                        )
                    } else {
                        TodoTaskItem(
                            title = trimmed,
                            courseName = courseName.trim(),
                            dueDate = cleanDate,
                            note = note.trim(),
                            dueTime = cleanTime,
                            priority = normalizeTaskPriority(priority),
                            reminderMinutesBefore = reminderMinutesBefore
                        )
                    }
                    onSave(saved)
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("保存 DDL") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("取消") }
        }
    )

    if (showDatePicker) {
        val initDate = parseTaskDueDate(dueDate) ?: today.plusDays(1)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        state.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            dueDate = picked.format(fmt)
                        }
                        showDatePicker = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

private val TASK_TIME_PREVIEW_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 课程候选折叠时默认展示的课程数；超过该数量时提供「展开全部 + 关键词筛选」。 */
private const val COURSE_COLLAPSED_LIMIT = 6

private fun weekdayLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

/** 带红色星号的必填字段标签。 */
@Composable
private fun RequiredFieldLabel(text: String) {
    Text(
        buildAnnotatedString {
            append(text)
            append(" ")
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.error)) { append("*") }
        }
    )
}

/** 表单分组标题（用于 chip 组，比输入框标签更轻）。 */
@Composable
private fun TaskSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
    )
}

/** 轻量提示条：说明默认提醒 / 缺少截止时间时的兜底提醒规则。 */
@Composable
private fun TaskInfoHint(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun TaskOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    maxLines: Int = 2
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
        ),
        label = {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = maxLines,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

/**
 * 全机型 / 国产 ROM（小米、OPPO、vivo、华为鸿蒙4、荣耀、三星）课前提醒与桌面小组件保活指南
 */
@Composable
fun OemKeepAliveGuideDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val canExactAlarm = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.canScheduleExactAlarms() ?: true
        } else {
            true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("多品牌手机提醒与小组件保活指南") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = if (canExactAlarm) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (canExactAlarm) "精准闹钟权限：已开启（支持准点课前提醒）"
                            else "精准闹钟权限：暂未授权（可能导致提醒延迟数分钟）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (canExactAlarm) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onErrorContainer
                        )
                        if (!canExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Spacer(modifier = Modifier.height(8.dp))
                            FilledTonalButton(
                                onClick = {
                                    try {
                                        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.AlarmOn, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("去开启精准闹钟权限", fontSize = 12.sp)
                            }
                        }
                    }
                }

                Text(
                    text = "国产手机系统默认会限制后台自启动和省电策略，如遇到课前提醒没响或桌面小组件未自动刷新，建议按机型开启「允许自启动」并设为「无限制省电」：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val tips = listOf(
                    "小米 / 红米 (HyperOS)" to "应用信息 → 省电策略选「无限制」+ 开启「自启动」",
                    "OPPO / 一加 / 真我 (ColorOS)" to "应用信息 → 耗电管理 → 允许「完全后台行为」与「自启动」",
                    "vivo / iQOO (OriginOS)" to "应用信息 → 电池 → 后台耗电管理选「允许后台高耗电」",
                    "华为 (鸿蒙4) / 荣耀 (MagicOS)" to "应用启动管理 → 关掉「自动管理」，勾选「允许自启动/后台活动」",
                    "三星 (One UI)" to "应用信息 → 电池 → 选「不受限制」"
                )
                tips.forEach { (brand, step) ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(brand, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                OutlinedButton(
                    onClick = {
                        try {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.SettingsApplications, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("直达本应用系统权限 / 电池页", fontSize = 12.5.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("知道了") }
        }
    )
}
