package io.github.rex25415.haiyu.schedule.ui.components

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ShareCodePreview
import io.github.rex25415.haiyu.schedule.data.buildShareCodePreview
import io.github.rex25415.haiyu.schedule.data.normalizeShareCodePreviewError
import io.github.rex25415.haiyu.schedule.data.shouldStartShareCodePreview
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.normalizeTaskPriority
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.parseTaskDueTime
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/** 预检成功后暂存的待确认分享码：raw 交给原导入流程，bundle / preview 仅用于确认面板展示。 */
private data class PendingShareCodeImport(
    val raw: String,
    val bundle: ScheduleShareBundle? = null,
    val preview: ShareCodePreview? = null
)

/**
 * 同班/室友课表分享码互传弹窗（一键复制 / 粘贴导入，纯离线无账号隐私）
 *
 * 导入前预检：宿主提供 [onPreviewCode] 时，点「导入课表」先在后台解析 / 规范化分享码并展示聚合预览，
 * 用户确认后才调用 [onImportCode] 走原有解析 / 校验 / 安全快照 / 落盘流程；[onPreviewCode] 为空时
 * 保留旧的直接确认行为。预检只读、不写数据，也不把分享码原文写入日志。
 */
@Composable
fun ScheduleShareCodeDialog(
    shareCode: String?,
    onCopyCode: (String) -> Unit,
    onImportCode: (String) -> Unit,
    onDismiss: () -> Unit,
    onPreviewCode: ((String) -> Result<ScheduleShareBundle>)? = null,
    currentCourseCount: Int = 0,
    currentTermLabel: String = "",
    currentCampus: GdouCampus = GdouCampus.HUGUANG,
    currentStartDate: String = ""
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var pasteInput by remember { mutableStateOf("") }
    var includeDownloadHint by remember { mutableStateOf(true) }
    var pendingImport by remember { mutableStateOf<PendingShareCodeImport?>(null) }
    var isPreviewing by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }
    // 请求 token：输入变化或再次发起预检时自增；旧的后台解析结果回来时因 token 不匹配被丢弃。
    var previewRequestToken by remember { mutableIntStateOf(0) }

    // 输入一变化：旧错误 / 旧待确认预览立即失效，在途请求的结果也不再允许弹出确认。
    fun onInputChanged(newText: String) {
        if (newText == pasteInput) return
        pasteInput = newText
        previewRequestToken += 1
        isPreviewing = false
        previewError = null
        pendingImport = null
    }

    fun startShareCodePreview(raw: String) {
        val parse = onPreviewCode ?: return
        if (!shouldStartShareCodePreview(raw, isPreviewing)) return
        val requestToken = previewRequestToken + 1
        previewRequestToken = requestToken
        isPreviewing = true
        previewError = null
        pendingImport = null
        scope.launch {
            // 解析 / 规范化放到后台线程，避免长分享码阻塞主线程；实现抛异常也按失败结果内联展示。
            val result: Result<ScheduleShareBundle> = withContext(Dispatchers.Default) {
                try {
                    parse(raw)
                } catch (error: Exception) {
                    Result.failure(error)
                }
            }
            // 已过期（输入变化 / 新请求 / 弹窗已关闭）：不触碰任何状态。
            if (previewRequestToken != requestToken) return@launch
            isPreviewing = false
            result.onSuccess { bundle ->
                pendingImport = PendingShareCodeImport(
                    raw = raw,
                    bundle = bundle,
                    preview = buildShareCodePreview(
                        bundle = bundle,
                        currentCourseCount = currentCourseCount,
                        currentTermLabel = currentTermLabel,
                        currentCampus = currentCampus,
                        currentStartDate = currentStartDate
                    )
                )
            }.onFailure { error ->
                previewError = normalizeShareCodePreviewError(error)
            }
        }
    }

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
                    onValueChange = { onInputChanged(it) },
                    placeholder = { Text("粘贴分享码（支持旧版互导）") },
                    isError = previewError != null,
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                previewError?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            val clipText = clipboard.getText()?.text.orEmpty()
                            if (clipText.isNotBlank()) onInputChanged(clipText)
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
                            val raw = pasteInput.trim()
                            if (raw.isNotEmpty()) {
                                if (onPreviewCode == null) {
                                    // 兼容旧调用 / 旧测试：没有预检回调时保持直接确认行为。
                                    pendingImport = PendingShareCodeImport(raw = raw)
                                } else {
                                    startShareCodePreview(raw)
                                }
                            }
                        },
                        enabled = pasteInput.isNotBlank() && !isPreviewing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (isPreviewing) "校验中…" else "导入课表", fontSize = 12.sp)
                    }
                }
                if (isPreviewing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "正在校验分享码…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )

    val pending = pendingImport
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("覆盖当前课表并导入？") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pending.preview?.let { preview ->
                        ShareCodePreviewCard(preview)
                    }
                    Text(
                        "导入会用对方的课表替换本机全部课程，并改用对方的校区与学期设置；" +
                        "本机已有的单周调课/调休记录也会被清除。成绩、考试、作业不受影响。" +
                        "确认后会自动保存操作前快照，可在「设置 → 外观、备份与关于 → 桌面小组件与数据备份」撤销上一次批量覆盖。"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingImport = null
                        onImportCode(pending.raw)
                        onDismiss()
                    }
                ) { Text("覆盖并导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("取消") }
            }
        )
    }
}

/** 导入确认面板顶部的聚合预检卡：纸面底 + 发丝线描边，只展示聚合摘要与提醒，不含课程明细。 */
@Composable
private fun ShareCodePreviewCard(preview: ShareCodePreview) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
        border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "导入前预检",
                style = HaiyuEditorial.Overline,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = preview.summaryLine,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = preview.countLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            preview.switchReminder?.let { reminder ->
                Text(
                    text = reminder,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            preview.startDateReminder?.let { reminder ->
                Text(
                    text = reminder,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            preview.termFallbackNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 快捷记录或编辑作业 / 实验报告 DDL 弹窗（支持可视化日历选截止日期与课程关联）。
 *
 * v5 快速模式：主表单默认一屏只显示任务内容、截止日期快捷、可选时间快捷、「更多选项」与取消 / 保存；
 * 所属课程、精确日期时间、优先级、提前提醒、备注收进「更多选项」折叠区（展开后原控件与校验完整保留）。
 * 折叠时若已有非默认高级值，会在「更多选项」同行显示紧凑摘要，且保存时照常落盘；编辑带非默认高级值的任务自动展开。
 * 所有 chip 使用可换行的 [FlowRow]，不依赖横向滚动，触控热区 ≥48dp。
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
        mutableStateOf(initialQuickTaskDueDate(existingTask?.dueDate, initialDueDate, today))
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
        mutableStateOf(normalizeInitialTaskReminder(existingTask?.reminderMinutesBefore ?: initialReminderMinutesBefore))
    }
    var titleError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var coursesExpanded by remember { mutableStateOf(false) }
    var courseFilter by remember { mutableStateOf("") }

    val scrollState = rememberScrollState()
    val titleBringIntoView = remember { BringIntoViewRequester() }
    val dateBringIntoView = remember { BringIntoViewRequester() }
    val timeBringIntoView = remember { BringIntoViewRequester() }
    val courseBringIntoView = remember { BringIntoViewRequester() }
    val courseFilterBringIntoView = remember { BringIntoViewRequester() }
    val noteBringIntoView = remember { BringIntoViewRequester() }
    var pendingScrollTarget by remember { mutableStateOf<QuickTaskScrollTarget?>(null) }
    var focusedField by remember { mutableStateOf<QuickTaskInputField?>(null) }
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)

    val quickDateChoices = remember(today, fmt) { quickTaskDateChoices(today, fmt) }
    val parsedDueDate = remember(dueDate) { parseTaskDueDate(dueDate) }
    val parsedDueTime = remember(dueTime) { parseTaskDueTime(dueTime) }
    val dateFormatInvalid = dueDate.trim().isNotEmpty() && parsedDueDate == null
    val dueTimeFormatInvalid = dueTime.trim().isNotEmpty() && parsedDueTime == null
    val reminderNeedsTimeFallback = reminderMinutesBefore >= 0 && parsedDueTime == null
    val isPresetDate = quickDateChoices.any { it.second == dueDate.trim() }
    val isCustomDate = dueDate.trim().isNotEmpty() && !isPresetDate

    val advancedState = QuickTaskAdvancedState(
        courseName = courseName,
        priority = priority,
        reminderMinutesBefore = reminderMinutesBefore,
        note = note,
        dueTime = dueTime,
        dueDate = dueDate,
        isPresetDate = isPresetDate,
        dateFormatInvalid = dateFormatInvalid,
        timeFormatInvalid = dueTimeFormatInvalid
    )
    val advancedSummary = quickTaskAdvancedSummary(advancedState)
    val advancedHasError = dateFormatInvalid || dueTimeFormatInvalid

    // 展开状态按弹窗实例重置：关闭再打开回到默认折叠；编辑带非默认高级值时首次自动展开。
    var advancedExpanded by rememberSaveable(
        existingTask,
        initialCourseName,
        initialDueDate,
        initialDueTime,
        initialPriority,
        initialReminderMinutesBefore,
        initialNote
    ) {
        mutableStateOf(initialQuickTaskAdvancedExpanded(existingTask != null, advancedState))
    }

    // 高级字段（日期 / 时间格式）有错时自动展开「更多选项」并把错误滚入视野（折叠态不能藏错）。
    LaunchedEffect(advancedExpanded, dateFormatInvalid, dueTimeFormatInvalid) {
        if (!advancedExpanded) {
            when {
                dateFormatInvalid -> {
                    advancedExpanded = true
                    pendingScrollTarget = QuickTaskScrollTarget.DATE
                }
                dueTimeFormatInvalid -> {
                    advancedExpanded = true
                    pendingScrollTarget = QuickTaskScrollTarget.TIME
                }
            }
        }
    }

    // 保存校验失败后滚动到出错字段；高级字段刚展开时需等布局完成后再滚动。
    LaunchedEffect(advancedExpanded, pendingScrollTarget) {
        val target = pendingScrollTarget ?: return@LaunchedEffect
        if (target != QuickTaskScrollTarget.TITLE && !advancedExpanded) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        when (target) {
            QuickTaskScrollTarget.TITLE -> titleBringIntoView.bringIntoView()
            QuickTaskScrollTarget.DATE -> dateBringIntoView.bringIntoView()
            QuickTaskScrollTarget.TIME -> timeBringIntoView.bringIntoView()
        }
        pendingScrollTarget = null
    }

    // IME 键盘弹出 / 收起、以及课程 / 筛选 / 备注等字段获得焦点时，把当前输入框滚回视野，
    // 避免键盘遮住输入框；校验失败时优先让错误定位特效接管。
    LaunchedEffect(imeBottom, focusedField) {
        val field = focusedField ?: return@LaunchedEffect
        if (pendingScrollTarget != null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        // 等系统 IME 动画 / 窗口 resize 基本完成后再滚动，避免刚滚完又被键盘顶走。
        delay(140)
        if (pendingScrollTarget != null || focusedField != field) return@LaunchedEffect
        when (field) {
            QuickTaskInputField.TITLE -> titleBringIntoView.bringIntoView()
            QuickTaskInputField.COURSE -> courseBringIntoView.bringIntoView()
            QuickTaskInputField.COURSE_FILTER -> courseFilterBringIntoView.bringIntoView()
            QuickTaskInputField.DATE -> dateBringIntoView.bringIntoView()
            QuickTaskInputField.TIME -> timeBringIntoView.bringIntoView()
            QuickTaskInputField.NOTE -> noteBringIntoView.bringIntoView()
        }
    }

    val onFieldFocusChanged: (QuickTaskInputField, Boolean) -> Unit = { field, isFocused ->
        if (isFocused) {
            focusedField = field
        } else if (focusedField == field) {
            focusedField = null
        }
    }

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
    val liveSummary = remember(today, dueDate, dueTime) { quickTaskLiveSummary(today, dueDate, dueTime) }

    AlertDialog(
        onDismissRequest = onDismiss,
        // v6 Coastal Editorial 纸面表单：最亮暖纸底 + 0dp tonal + 18dp 圆角，不再用 M3 默认的灰色容器。
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            // 刊头：潮汐线 + 字距拉开的 wordmark 眉题，下接 serif 标题（默认单行；大字号/长标题最多三行不硬裁）。
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HaiyuTideMark(
                        modifier = Modifier
                            .width(24.dp)
                            .height(9.dp),
                        color = MaterialTheme.colorScheme.primary,
                        alpha = 0.9f,
                        strokeWidth = 1.1.dp
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "海屿空间 · 学业手账",
                        style = HaiyuEditorial.Wordmark,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = dialogTitleOverride ?: if (existingTask == null) "记一条作业 / 实验 DDL" else "编辑作业 / 实验 DDL",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 任务内容（必填）：纸面输入框 + 更重的字段标签与 16sp SemiBold 输入文字；短 placeholder + supporting text 控高。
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
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                    colors = quickTaskFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(titleBringIntoView)
                        .onFocusChanged { onFieldFocusChanged(QuickTaskInputField.TITLE, it.isFocused) }
                )

                // 截止日期快捷：今天 / 明天（默认高亮）/ 3天后 / 下周 / 其他日期…（日期选择器）/ 不设日期。
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TaskSectionLabel("截止日期")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        quickDateChoices.forEach { (label, dateStr) ->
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
                }

                // 截止时间快捷：可选、紧凑一行；精确时间输入收在「更多选项」。
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TaskSectionLabel("截止时间（可选）")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        QUICK_TASK_TIME_CHOICES.forEach { (label, value) ->
                            TaskOptionChip(
                                label = label,
                                selected = dueTime.trim() == value,
                                onClick = { dueTime = value }
                            )
                        }
                    }
                }

                // 实时「已选 日期 / 时间」editorial caption：上下发丝线夹一行小字，出错时整行转 error。
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorialHairline()
                    Text(
                        text = liveSummary.text,
                        style = HaiyuEditorial.Meta.copy(letterSpacing = 0.2.sp),
                        color = if (liveSummary.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp)
                    )
                }

                // 更多选项：低频字段折叠；改为发丝线行式入口（整行仍 ≥48dp，语义不变），
                // 折叠时同行展示非默认高级值摘要，高级值仍随保存落盘。
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    EditorialHairline()
                    QuickTaskMoreOptionsRow(
                        expanded = advancedExpanded,
                        summary = advancedSummary,
                        hasError = advancedHasError,
                        onToggle = { advancedExpanded = !advancedExpanded }
                    )
                }

                if (advancedExpanded) {
                    QuickAddTaskAdvancedSection(
                        courseName = courseName,
                        onCourseNameChange = { courseName = it },
                        availableCourses = availableCourses,
                        coursesExpanded = coursesExpanded,
                        onCoursesExpandedChange = { coursesExpanded = it },
                        courseFilter = courseFilter,
                        onCourseFilterChange = { courseFilter = it },
                        dueDate = dueDate,
                        onDueDateChange = { dueDate = it },
                        dueTime = dueTime,
                        onDueTimeChange = { dueTime = it },
                        priority = priority,
                        onPriorityChange = { priority = it },
                        reminderMinutesBefore = reminderMinutesBefore,
                        reminderChoices = reminderChoices,
                        onReminderChange = { reminderMinutesBefore = it },
                        note = note,
                        onNoteChange = { note = it },
                        dateFormatInvalid = dateFormatInvalid,
                        dueTimeFormatInvalid = dueTimeFormatInvalid,
                        dateSupportingText = dateSupportingText,
                        timeSupportingText = timeSupportingText,
                        reminderHint = reminderHint,
                        dateBringIntoView = dateBringIntoView,
                        timeBringIntoView = timeBringIntoView,
                        courseBringIntoView = courseBringIntoView,
                        courseFilterBringIntoView = courseFilterBringIntoView,
                        noteBringIntoView = noteBringIntoView,
                        onFieldFocusChanged = onFieldFocusChanged
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = title.trim()
                    val cleanDate = dueDate.trim()
                    val cleanTime = dueTime.trim()
                    titleError = if (trimmed.isEmpty()) "请填写任务内容" else null
                    when (quickTaskInvalidField(trimmed, cleanDate, cleanTime)) {
                        QuickTaskInvalidField.TITLE -> {
                            // 任务内容错误仍在顶部可见：滚回任务内容输入框。
                            pendingScrollTarget = QuickTaskScrollTarget.TITLE
                        }
                        QuickTaskInvalidField.DATE -> {
                            // 高级字段错误：自动展开更多选项并把日期错误滚入视野。
                            advancedExpanded = true
                            pendingScrollTarget = QuickTaskScrollTarget.DATE
                        }
                        QuickTaskInvalidField.TIME -> {
                            // 高级字段错误：自动展开更多选项并把时间错误滚入视野。
                            advancedExpanded = true
                            pendingScrollTarget = QuickTaskScrollTarget.TIME
                        }
                        QuickTaskInvalidField.NONE -> {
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
                },
                // 主 CTA：深松绿 solid（主题 primary/onPrimary，六套调色板自适应）+ 12dp 圆角，48dp 触控不变。
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("保存 DDL", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("取消", fontWeight = FontWeight.SemiBold) }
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
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("取消") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

/** 保存校验失败后需要滚入视野的字段（标题在快速主表单，日期 / 时间在「更多选项」展开区）。 */
private enum class QuickTaskScrollTarget { TITLE, DATE, TIME }

private val TASK_TIME_PREVIEW_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 带红色星号的必填字段标签：沿用 M3 浮动标签字号（LocalTextStyle），仅加 SemiBold + 轻微字距提升层级。 */
@Composable
private fun RequiredFieldLabel(text: String) {
    Text(
        text = buildAnnotatedString {
            append(text)
            append(" ")
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.error)) { append("*") }
        },
        style = LocalTextStyle.current.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp
        )
    )
}

/**
 * Coastal Editorial 纸面表单分节标题：字距拉开的 overline 眉题 + 右侧 1dp 发丝线。
 * 既是分组标题也是分隔（用于日期 / 时间 / 优先级 / 提醒等 chip 组），比粗黑 label 更轻、更有编辑感。
 */
@Composable
internal fun TaskSectionLabel(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = HaiyuEditorial.Overline,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(10.dp))
        EditorialHairline(modifier = Modifier.weight(1f))
    }
}

/** 轻量提示条：说明默认提醒 / 缺少截止时间时的兜底提醒规则（暖纸 + 细线，不再用糖果容器填色）。 */
@Composable
internal fun TaskInfoHint(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 纸面表单输入框配色（弹窗主表单与「更多选项」高级区共用）：
 * 暖纸内底（surfaceContainerLow）+ 1dp outlineVariant 发丝线；只有聚焦 / 错误时才切到 primary / error。
 * 全部取自 MaterialTheme.colorScheme，浅色、暗色与六套调色板自动适配。
 */
@Composable
internal fun quickTaskFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    errorTextColor = MaterialTheme.colorScheme.onSurface,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    cursorColor = MaterialTheme.colorScheme.primary,
    errorCursorColor = MaterialTheme.colorScheme.error,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.95f),
    errorBorderColor = MaterialTheme.colorScheme.error,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    errorLabelColor = MaterialTheme.colorScheme.error,
    focusedSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    errorSupportingTextColor = MaterialTheme.colorScheme.error,
    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
)

/**
 * 纸标签选项（日期 / 时间 / 优先级 / 提醒 / 课程共用）：未选 = 暖纸底 + 细线 + onSurfaceVariant；
 * 选中 = 深松绿 solid（primary/onPrimary）+ 勾号 + SemiBold；不再使用高饱和糖果填充或粗黑描边。
 * 外层仍保证 ≥48dp 触控热区（最小宽 48dp），内部视觉标签 36dp 高、10dp 圆角不变；保留 Checkbox role / selected 语义。
 */
@Composable
internal fun TaskOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    maxLines: Int = 2
) {
    val shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    // 外层保证 ≥48dp 触控热区（最小宽度同样 48dp），内部视觉芯片保持 36dp 高、圆角统一。
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(shape)
            .clickable(
                role = Role.Checkbox,
                onClickLabel = if (selected) "取消选择" else "选择",
                onClick = onClick
            )
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = shape,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            border = BorderStroke(
                width = 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f)
                }
            ),
            modifier = Modifier.heightIn(min = 36.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                Text(
                    text = label,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    maxLines = maxLines,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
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
