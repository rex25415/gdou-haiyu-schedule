package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.components.AttendanceCounterPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialInsetPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuDarkBadgeInk
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.coursePaletteFor
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleCourseDetailSheet(
    course: CourseItem,
    selectedWeek: Int,
    snapshot: AppDataSnapshot,
    campus: GdouCampus,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onCopyCourseInfo: (String) -> Unit,
    onUpdateCourseNote: (courseId: String, note: String) -> Unit,
    onUpdateCourseAttendance: (courseId: String, absenceDelta: Int, bonusDelta: Int) -> Unit,
    onToggleTaskDone: (String) -> Unit,
    onRequestSingleWeekShift: () -> Unit,
    onRequestQuickTask: () -> Unit,
    onFindEmptyRoomNearby: (() -> Unit)? = null,
    onRequestDelete: () -> Unit,
    onRequestEdit: () -> Unit
) {
    val currentDetail = course
    val resolved = GdouTimeRules.resolveCourseTime(currentDetail, campus)
    val detailPalette = coursePaletteFor(currentDetail.colorIndex, isDark)
    val semantic = haiyuSemanticColors(isDark)
    val hairlineBorder = BorderStroke(
        HaiyuEditorial.Hairline,
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = EditorialSheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { EditorialDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            Surface(
                color = detailPalette.container,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    HaiyuEditorial.Hairline,
                    detailPalette.accent.copy(alpha = if (isDark) 0.30f else 0.22f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = currentDetail.name,
                            fontFamily = FontFamily.Serif,
                            fontSize = 21.sp,
                            lineHeight = 27.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = detailPalette.onContainer,
                            modifier = Modifier.weight(1f)
                        )
                        var copiedInline by remember(currentDetail.id) { mutableStateOf(false) }
                        LaunchedEffect(copiedInline) {
                            if (copiedInline) {
                                kotlinx.coroutines.delay(1600L)
                                copiedInline = false
                            }
                        }
                        val copyShape = RoundedCornerShape(999.dp)
                        // 触控修正：外层 ≥48dp 可点盒承担 clickable，内层仍是原约 26dp 高的紧凑复制胶囊；
                        // 回调与复制成功态（已复制 1.6s 后复原）完全不变。
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .heightIn(min = 48.dp)
                                .clip(copyShape)
                                .clickable(role = Role.Button) {
                                    val summary = buildString {
                                        append("《${currentDetail.name}》\n")
                                        append("${GdouTimeRules.dayOfWeekLabel(currentDetail.dayOfWeek)} 第${currentDetail.startSection}-${currentDetail.endSection}节（${resolved.startTime}-${resolved.endTime}")
                                        if (resolved.isSpecialStaggered) append(" · 错峰")
                                        append("）\n")
                                        append("地点：${currentDetail.location.ifBlank { "地点待定" }}")
                                        if (currentDetail.teacher.isNotBlank()) append(" · 教师：${currentDetail.teacher}")
                                        append("\n周次：${GdouTimeRules.formatWeeksCompact(currentDetail.weeks)}")
                                    }
                                    onCopyCourseInfo(summary)
                                    copiedInline = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                color = if (copiedInline) detailPalette.accent else detailPalette.onContainer.copy(alpha = 0.08f),
                                shape = copyShape
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (copiedInline) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        tint = if (copiedInline) (if (isDark) HaiyuDarkBadgeInk else Color.White) else detailPalette.onContainer.copy(alpha = 0.85f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (copiedInline) "已复制" else "复制",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (copiedInline) (if (isDark) HaiyuDarkBadgeInk else Color.White) else detailPalette.onContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${GdouTimeRules.dayOfWeekLabel(currentDetail.dayOfWeek)} 第${currentDetail.startSection}-${currentDetail.endSection}节 · ${resolved.startTime}-${resolved.endTime}" +
                            if (currentDetail.credit.isNotBlank()) " · ${currentDetail.credit}学分" else "",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = detailPalette.onContainer.copy(alpha = 0.85f)
                    )
                    // 错峰信息合并为顶卡内单行轻提示，消除原 3 处重复。
                    if (resolved.isSpecialStaggered) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = null,
                                tint = detailPalette.accent,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (!resolved.reason.isNullOrBlank()) {
                                    "错峰作息 · ${resolved.reason}"
                                } else {
                                    "已命中错峰作息时间"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = detailPalette.onContainer.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // If this course conflicts with another course in selectedWeek, surface a helpful callout
            val peersInConflict = remember(snapshot.courses, currentDetail, selectedWeek) {
                if (selectedWeek !in currentDetail.weeks) emptyList()
                else snapshot.courses.filter { other ->
                    other.id != currentDetail.id &&
                        other.dayOfWeek == currentDetail.dayOfWeek &&
                        selectedWeek in other.weeks &&
                        other.startSection <= currentDetail.endSection &&
                        currentDetail.startSection <= other.endSection
                }
            }
            if (peersInConflict.isNotEmpty()) {
                Surface(
                    color = semantic.conflictContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HaiyuEditorial.Hairline, semantic.conflictAccent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = semantic.conflictAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "第${selectedWeek}周与「${peersInConflict.joinToString("、") { it.name }}」时间重叠，可点下方「仅调第${selectedWeek}周」错开。",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.conflictOnContainer
                        )
                    }
                }
            }

            // 暖纸发丝线信息卡，与周课表/日课表保持同一套编辑材质。
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(14.dp),
                border = hairlineBorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1.15f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "上课地点",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = currentDetail.location.ifBlank { "未标注地点" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(0.85f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "任课教师",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = currentDetail.teacher.ifBlank { "未标注教师" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "上课周次",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = GdouTimeRules.formatWeeksCompact(currentDetail.weeks),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            val officialTags = remember(currentDetail) {
                buildList {
                    if (currentDetail.isMajorCore) add("专业核心课")
                    if (currentDetail.courseType.isNotBlank()) add(currentDetail.courseType)
                    if (currentDetail.examMethod.isNotBlank()) add("考核：${currentDetail.examMethod}")
                    if (currentDetail.hourBreakdown.isNotBlank()) {
                        add(currentDetail.hourBreakdown)
                    } else if (currentDetail.totalHours.isNotBlank()) {
                        add("${currentDetail.totalHours}学时")
                    }
                    if (currentDetail.enrolledCount.isNotBlank()) add("${currentDetail.enrolledCount}人班")
                }
            }
            val classGroupMeta = remember(currentDetail.classGroup) {
                currentDetail.classGroup.takeIf { it.isNotBlank() }?.let { compactClassGroupLabel(it) }
            }
            if (officialTags.isNotEmpty() || !classGroupMeta.isNullOrBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 2.dp)
                ) {
                    officialTags.forEach { tag ->
                        EditorialInsetPill(
                            shape = RoundedCornerShape(8.dp),
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Text(
                                text = tag,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp)
                            )
                        }
                    }
                    if (!classGroupMeta.isNullOrBlank()) {
                        EditorialInsetPill(
                            shape = RoundedCornerShape(8.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ) {
                            Text(
                                text = "教学班：$classGroupMeta",
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp)
                            )
                        }
                    }
                }
            }
            val linkedTasks = remember(snapshot.tasks, currentDetail.name) {
                snapshot.tasks.filter {
                    !it.isDone && it.courseName.trim().equals(currentDetail.name.trim(), ignoreCase = true)
                }
            }
            if (linkedTasks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text(
                            text = "本课待办 DDL（${linkedTasks.size} 项）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        linkedTasks.forEach { t ->
                            // 触控修正：整行 ≥48dp 且由 Row 的 toggleable 统一处理点按（Role.Checkbox 语义），
                            // 内层 Checkbox 只负责 26dp 视觉并置 onCheckedChange = null，避免与行回调重复触发。
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(
                                        value = t.isDone,
                                        role = Role.Checkbox,
                                        onValueChange = { onToggleTaskDone(t.id) }
                                    )
                                    .padding(vertical = 2.dp)
                            ) {
                                Checkbox(
                                    checked = t.isDone,
                                    onCheckedChange = null,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = t.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (t.dueDate.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = t.dueDate,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Inline Quick Course Note (for attendance rules, grading weights, open-book tips!)
            var editingInlineNote by remember(currentDetail.id) { mutableStateOf(false) }
            var noteDraft by remember(currentDetail.id, currentDetail.note) { mutableStateOf(currentDetail.note) }
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(14.dp),
                border = hairlineBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "课堂笔记 / 考核备忘",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(
                            onClick = { editingInlineNote = !editingInlineNote },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            // 触控修正：原 height(26.dp) 把 M3 TextButton 钳到 26dp；改为 ≥48dp 命中，文案/字号不变。
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = if (editingInlineNote) "取消" else if (currentDetail.note.isBlank()) "+ 记一条" else "编辑",
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    if (editingInlineNote) {
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf("闭卷", "开卷", "论文考核", "平时40%期末60%", "考勤严格", "学习通签到").forEach { tag ->
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            noteDraft = if (noteDraft.isBlank()) tag
                                            else if (noteDraft.contains(tag)) noteDraft
                                            else "$noteDraft · $tag"
                                        }
                                ) {
                                    Text(
                                        text = "+ $tag",
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = noteDraft,
                            onValueChange = { noteDraft = it },
                            placeholder = { Text("如：平时分40%、学习通签到、期末开卷带A4纸...", fontSize = 12.sp) },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    onUpdateCourseNote(currentDetail.id, noteDraft)
                                    editingInlineNote = false
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("保存笔记", fontSize = 12.sp)
                            }
                        }
                    } else if (currentDetail.note.isNotBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = currentDetail.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "点右上角随手记下老师考勤要求、平时分占比或考试范围",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f)
                        )
                    }

                    // Subtle 1-row Attendance & Bonus Counter (super handy for tracking absences & participation!)
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AttendanceCounterPill(
                            label = "请假/缺勤",
                            count = currentDetail.absenceCount,
                            isWarn = currentDetail.absenceCount >= 2,
                            onDecrement = { onUpdateCourseAttendance(currentDetail.id, -1, 0) },
                            onIncrement = { onUpdateCourseAttendance(currentDetail.id, 1, 0) },
                            modifier = Modifier.weight(1f)
                        )
                        AttendanceCounterPill(
                            label = "发言/加分",
                            count = currentDetail.bonusCount,
                            isWarn = false,
                            onDecrement = { onUpdateCourseAttendance(currentDetail.id, 0, -1) },
                            onIncrement = { onUpdateCourseAttendance(currentDetail.id, 0, 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            // 2 层底部动作区：第 1 层轻量纸面快捷工具行，第 2 层危险删除 (0.7f) + 主编辑 CTA (1.3f)。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedWeek in currentDetail.weeks) {
                    OutlinedButton(
                        onClick = { onRequestSingleWeekShift() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = hairlineBorder,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("调本周", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
                OutlinedButton(
                    onClick = { onRequestQuickTask() },
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = hairlineBorder,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Assignment, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("记 DDL", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                if (onFindEmptyRoomNearby != null) {
                    OutlinedButton(
                        onClick = onFindEmptyRoomNearby,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = hairlineBorder,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.MeetingRoom, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("找空教室", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onRequestDelete() },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = BorderStroke(
                        HaiyuEditorial.Hairline,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.42f)
                    ),
                    modifier = Modifier.weight(0.7f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("删除", maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = { onRequestEdit() },
                    modifier = Modifier.weight(1.3f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("编辑全部周次", maxLines = 1, softWrap = false)
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}
