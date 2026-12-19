package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem

/**
 * 首页状态胶囊行：调课动态 / 整周实践 / 本周考试 / 时间冲突 / 最近 DDL。
 *
 * 旧实现是单行 horizontalScroll + 固定 5 字截断，真实截图里「实践：创新创业基…」既残缺又
 * 会把后方入口滑出屏幕。现在改为可自动换行的 [FlowRow]，每个入口都用完整短标签：
 * 实践入口显示「整周实践 · N 项」，课程全名保留在无障碍描述与实践列表弹窗里。
 * 每个胶囊最小高度 32dp，字号/字重/内边距统一，保持薄荷青 Material3 语义色不变。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleStatusChipRow(
    latestSyncChangeCount: Int,
    practiceCourses: List<PracticeCourseItem>,
    selectedWeekExamCount: Int,
    conflictClusterCount: Int,
    urgentTasks: List<Pair<TodoTaskItem, Long>>,
    isDark: Boolean,
    onOpenSyncChanges: () -> Unit,
    onOpenPracticeCourses: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenConflicts: () -> Unit,
    onJumpToTasks: () -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 「调课动态」入口：最近一次同步发现的变化数量一眼可见，点开看明细
        if (latestSyncChangeCount > 0) {
            ScheduleStatusChip(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f),
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                icon = Icons.Rounded.Campaign,
                iconTint = MaterialTheme.colorScheme.tertiary,
                text = "调课动态 · $latestSyncChangeCount",
                contentDescription = "调课动态 · $latestSyncChangeCount 项变更，点击查看",
                onClick = onOpenSyncChanges
            )
        }

        if (practiceCourses.isNotEmpty()) {
            ScheduleStatusChip(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                icon = Icons.Rounded.School,
                iconTint = MaterialTheme.colorScheme.primary,
                text = practiceChipLabel(practiceCourses.size),
                contentDescription = practiceChipContentDescription(practiceCourses.map { it.name }),
                onClick = onOpenPracticeCourses
            )
        }

        if (selectedWeekExamCount > 0) {
            ScheduleStatusChip(
                containerColor = if (isDark) Color(0xFF472C10) else Color(0xFFFFF0DB),
                contentColor = if (isDark) Color(0xFFFFE1B3) else Color(0xFF92400E),
                icon = Icons.AutoMirrored.Rounded.EventNote,
                iconTint = if (isDark) Color(0xFFFFCA80) else Color(0xFFB45309),
                text = "本周 $selectedWeekExamCount 场考试",
                contentDescription = "本周 $selectedWeekExamCount 场考试，点击查看",
                onClick = onOpenExams
            )
        }

        if (conflictClusterCount > 0) {
            ScheduleStatusChip(
                containerColor = if (isDark) Color(0xFF4A2516) else Color(0xFFFFEFE2),
                contentColor = if (isDark) Color(0xFFFFD8C2) else Color(0xFF8C3200),
                icon = Icons.Rounded.WarningAmber,
                iconTint = if (isDark) Color(0xFFFFB085) else Color(0xFFC84B00),
                text = conflictChipLabel(conflictClusterCount),
                contentDescription = "本周 ${conflictChipLabel(conflictClusterCount)}，点击查看",
                onClick = onOpenConflicts
            )
        }

        if (urgentTasks.isNotEmpty()) {
            val (topTask, daysLeft) = urgentTasks.first()
            val isCritical = daysLeft <= 1L
            ScheduleStatusChip(
                containerColor = when {
                    isCritical && isDark -> Color(0xFF4E1B1A)
                    isCritical -> Color(0xFFFFE7E5)
                    else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                },
                contentColor = when {
                    isCritical && isDark -> Color(0xFFFFDAD6)
                    isCritical -> Color(0xFF93000A)
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                },
                icon = Icons.AutoMirrored.Rounded.Assignment,
                iconTint = when {
                    isCritical && isDark -> Color(0xFFFFB4AB)
                    isCritical -> Color(0xFFBA1A1A)
                    else -> MaterialTheme.colorScheme.primary
                },
                text = ddlChipLabel(
                    title = topTask.title,
                    daysLeft = daysLeft,
                    extraCount = urgentTasks.size - 1
                ),
                contentDescription = ddlChipContentDescription(
                    title = topTask.title,
                    daysLeft = daysLeft,
                    totalUrgentCount = urgentTasks.size
                ),
                onClick = onJumpToTasks
            )
        }
    }
}

@Composable
private fun ScheduleStatusChip(
    containerColor: Color,
    contentColor: Color,
    icon: ImageVector,
    iconTint: Color,
    text: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = text,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
