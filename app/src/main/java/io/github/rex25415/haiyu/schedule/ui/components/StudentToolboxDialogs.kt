package io.github.rex25415.haiyu.schedule.ui.components

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlarmOn
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.normalizeTaskPriority
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 广海三校区标准 & 错峰作息速查表
 */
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GdouCampus.entries.forEach { campus ->
                        val selected = selectedCampus == campus
                        FilterChip(
                            selected = selected,
                            onClick = { selectedCampus = campus },
                            modifier = Modifier.weight(1f),
                            leadingIcon = if (selected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            label = {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        campus.label.removeSuffix("校区"),
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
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
 * 快捷记录或编辑作业 / 实验报告 DDL 弹窗（支持可视化日历选截止日期与课程关联）
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var dueDate by remember(existingTask, initialDueDate) {
        mutableStateOf(
            existingTask?.dueDate?.ifBlank { today.plusDays(2).format(fmt) }
                ?: initialDueDate.ifBlank { today.plusDays(2).format(fmt) }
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
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    val quickDates = remember(today) {
        listOf(
            "今天" to today.format(fmt),
            "明天" to today.plusDays(1).format(fmt),
            "3天后" to today.plusDays(3).format(fmt),
            "下周" to today.plusDays(7).format(fmt)
        )
    }
    val dueTimeFormatInvalid = dueTime.trim().isNotEmpty() && parseTaskDueTime(dueTime) == null
    val reminderNeedsTimeFallback = reminderMinutesBefore >= 0 && parseTaskDueTime(dueTime) == null
    val priorityChoices = listOf(
        TodoTaskItem.PRIORITY_NORMAL to "普通",
        TodoTaskItem.PRIORITY_IMPORTANT to "重要",
        TodoTaskItem.PRIORITY_URGENT to "紧急"
    )
    val reminderChoices = buildList {
        add("默认" to TodoTaskItem.REMINDER_LEGACY_DEFAULT)
        add("不提醒" to TodoTaskItem.REMINDER_NONE)
        add("提前1小时" to 60)
        add("提前1天" to 1440)
        if (reminderMinutesBefore >= 0 && reminderMinutesBefore != 60 && reminderMinutesBefore != 1440) {
            val customLabel = if (reminderMinutesBefore == 0) "截止时提醒" else "提前${reminderMinutesBefore}分钟"
            add(customLabel to reminderMinutesBefore)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                dialogTitleOverride ?: if (existingTask == null) "记一条作业 / 实验 DDL" else "编辑作业 / 实验 DDL"
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; errorMsg = null },
                    label = { Text("任务内容（实验报告 / 习题）*") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = courseName,
                    onValueChange = { courseName = it },
                    label = { Text("所属课程（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableCourses.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableCourses.take(12).forEach { cName ->
                            val selected = courseName == cName
                            FilterChip(
                                selected = selected,
                                onClick = { courseName = if (selected) "" else cName },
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
                                        cName.take(10),
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("截止日期", style = MaterialTheme.typography.labelMedium)
                    TextButton(
                        onClick = { showDatePicker = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("从日历选", fontSize = 12.sp)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickDates.forEach { (label, dateStr) ->
                        val selected = dueDate == dateStr
                        FilterChip(
                            selected = selected,
                            onClick = { dueDate = dateStr },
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
                                    label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = dueDate,
                    onValueChange = { dueDate = it; errorMsg = null },
                    label = { Text("截止日期 (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dueTime,
                    onValueChange = { dueTime = it; errorMsg = null },
                    label = { Text("截止时间（可选 HH:mm，例如 23:59）") },
                    singleLine = true,
                    isError = dueTimeFormatInvalid,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            onClick = {
                                dueTime = value
                                errorMsg = null
                            }
                        )
                    }
                }
                if (dueTimeFormatInvalid) {
                    Text(
                        text = "截止时间格式应为 HH:mm（24 小时制，例如 23:59）",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp
                    )
                }
                Text("优先级", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    priorityChoices.forEach { (value, label) ->
                        TaskOptionChip(
                            label = label,
                            selected = normalizeTaskPriority(priority) == value,
                            onClick = { priority = value }
                        )
                    }
                }
                Text("提前提醒", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    reminderChoices.forEach { (label, value) ->
                        TaskOptionChip(
                            label = label,
                            selected = reminderMinutesBefore == value,
                            onClick = { reminderMinutesBefore = value }
                        )
                    }
                }
                if (reminderNeedsTimeFallback) {
                    Text(
                        text = "提示：未设置有效截止时间，将按当天 09:00 计算提醒时间。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（学习通 / 交学委，选填）") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = title.trim()
                    val cleanDate = dueDate.trim()
                    val cleanTime = dueTime.trim()
                    errorMsg = when {
                        trimmed.isEmpty() -> "请先填写作业/任务内容"
                        cleanDate.isNotEmpty() && parseTaskDueDate(cleanDate) == null ->
                            "截止日期格式应为 YYYY-MM-DD，例如 2026-12-20"
                        cleanTime.isNotEmpty() && parseTaskDueTime(cleanTime) == null ->
                            "截止时间格式应为 HH:mm（24 小时制，例如 23:59）"
                        else -> null
                    }
                    if (errorMsg == null) {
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
                    }
                }
            ) { Text("保存 DDL") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showDatePicker) {
        val initDate = try {
            LocalDate.parse(dueDate.trim())
        } catch (_: Exception) {
            today.plusDays(2)
        }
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

@Composable
private fun TaskOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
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
                label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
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
