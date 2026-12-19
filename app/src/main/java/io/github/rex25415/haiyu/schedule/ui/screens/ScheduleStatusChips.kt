package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem

/**
 * 课表首页「网格上方工具行」：状态入口 + 课程范围胶囊。
 *
 * 状态胶囊（v5 优先级，见 [orderedStatusChipKinds]）：时间冲突 → 本周考试 → 临期 DDL →
 * 整周实践 → 调课动态。每个入口都用完整短标签，自动换行，不再横向滚动或截字。
 *
 * 行尾固定一枚 [ScheduleScopeChip]（仅周视图显示）：把原来看不出含义的眼睛图标换成带文字的
 * `仅本周 ▾ / 含其他周 ▾`（默认仅本周）。它不新增一整行：无状态时它就是这一行唯一的胶囊，
 * 有状态时与状态胶囊同一行；日视图只画所选单日，范围胶囊隐藏（设置值保持不变）。
 * 所有胶囊视觉 32dp 高，可点触控由 clickable 的外扩命中区保证（实测 ≥ 42–48dp），不额外撑高首屏。
 *
 * v5.1（M-1）：范围胶囊固定在行尾后，FlowRow 的可用宽度变窄（360dp≈237dp、411dp/1.3×≈274dp）。
 * 状态胶囊文字改为最多 2 行 + 省略号（见 [STATUS_CHIP_TEXT_MAX_LINES]），长 DDL 标签的
 * 「今天截止 / 逾期 N 天 / +N」在 360dp/1.0× 与 411dp/1.3× 下换行完整显示，不再 `Clip` 硬裁。
 * 默认 393dp/1.0× 下 冲突 + 整周实践 仍是一行（合计约 244dp ≤ FlowRow 约 270dp），首屏高度不变。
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
    showScopeChip: Boolean,
    showNonCurrentWeekCourses: Boolean,
    onToggleShowNonCurrentWeek: () -> Unit,
    onOpenSyncChanges: () -> Unit,
    onOpenPracticeCourses: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenConflicts: () -> Unit,
    onJumpToTasks: () -> Unit
) {
    val orderedKinds = orderedStatusChipKinds(
        hasConflictClusters = conflictClusterCount > 0,
        hasWeekExams = selectedWeekExamCount > 0,
        hasUrgentDeadline = urgentTasks.isNotEmpty(),
        hasPracticeCourses = practiceCourses.isNotEmpty(),
        hasSyncChanges = latestSyncChangeCount > 0
    )
    if (orderedKinds.isEmpty() && !showScopeChip) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 1.dp),
        verticalAlignment = Alignment.Top
    ) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            orderedKinds.forEach { kind ->
                when (kind) {
                    ScheduleStatusChipKind.CONFLICT -> ScheduleStatusChip(
                        containerColor = if (isDark) Color(0xFF4A2516) else Color(0xFFFFEFE2),
                        contentColor = if (isDark) Color(0xFFFFD8C2) else Color(0xFF8C3200),
                        icon = Icons.Rounded.WarningAmber,
                        iconTint = if (isDark) Color(0xFFFFB085) else Color(0xFFC84B00),
                        text = conflictChipLabel(conflictClusterCount),
                        contentDescription = "本周 ${conflictChipLabel(conflictClusterCount)}，点击查看",
                        onClick = onOpenConflicts
                    )
                    ScheduleStatusChipKind.EXAMS -> ScheduleStatusChip(
                        containerColor = if (isDark) Color(0xFF472C10) else Color(0xFFFFF0DB),
                        contentColor = if (isDark) Color(0xFFFFE1B3) else Color(0xFF92400E),
                        icon = Icons.AutoMirrored.Rounded.EventNote,
                        iconTint = if (isDark) Color(0xFFFFCA80) else Color(0xFFB45309),
                        text = "本周 $selectedWeekExamCount 场考试",
                        contentDescription = "本周 $selectedWeekExamCount 场考试，点击查看",
                        onClick = onOpenExams
                    )
                    ScheduleStatusChipKind.URGENT_DEADLINE -> {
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
                    ScheduleStatusChipKind.PRACTICE_WEEK -> ScheduleStatusChip(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        icon = Icons.Rounded.School,
                        iconTint = MaterialTheme.colorScheme.primary,
                        text = practiceChipLabel(practiceCourses.size),
                        contentDescription = practiceChipContentDescription(practiceCourses.map { it.name }),
                        onClick = onOpenPracticeCourses
                    )
                    ScheduleStatusChipKind.SYNC_CHANGES -> ScheduleStatusChip(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        icon = Icons.Rounded.Campaign,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        text = "调课动态 · $latestSyncChangeCount",
                        contentDescription = "调课动态 · $latestSyncChangeCount 项变更，点击查看",
                        onClick = onOpenSyncChanges
                    )
                }
            }
        }
        if (showScopeChip) {
            Spacer(modifier = Modifier.width(6.dp))
            ScheduleScopeChip(
                showNonCurrentWeekCourses = showNonCurrentWeekCourses,
                onToggle = onToggleShowNonCurrentWeek
            )
        }
    }
}

/**
 * 课程范围胶囊：默认「仅本周」，点按切换为「含其他周」。
 *
 * 它替代了原来无文字的眼睛图标，让「首页默认只看本周 / 还能看其他周预览」一眼可知：
 * - 视觉 32dp 高（与状态胶囊同高），带图标 + 短标签 + chevron，浅色底/主色容器区分两种状态；
 * - 读屏：contentDescription「课程范围：…」+ stateDescription「仅显示本周课程；点按显示其他周预览」等
 *   + onClickLabel「显示其他周课程预览 / 仅显示本周课程」，Role.Button，保留原回调；
 * - 不是开关语义（避免 TalkBack 把「仅本周=关闭」读成矛盾状态），点按即切换。
 */
@Composable
internal fun ScheduleScopeChip(
    showNonCurrentWeekCourses: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (showNonCurrentWeekCourses) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val content = if (showNonCurrentWeekCourses) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val iconTint = if (showNonCurrentWeekCourses) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val border = if (showNonCurrentWeekCourses) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    }
    Surface(
        color = container,
        shape = RoundedCornerShape(999.dp),
        border = border,
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = scopeChipOnClickLabel(showNonCurrentWeekCourses),
                onClick = onToggle
            )
            .semantics(mergeDescendants = true) {
                contentDescription = scopeChipContentDescription(showNonCurrentWeekCourses)
                stateDescription = scopeChipStateDescription(showNonCurrentWeekCourses)
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 9.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
        ) {
            Icon(
                imageVector = if (showNonCurrentWeekCourses) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = scopeChipLabel(showNonCurrentWeekCourses),
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = content.copy(alpha = 0.78f),
                modifier = Modifier.size(14.dp)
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
                // M-1：长标签（如长标题临期 DDL）允许 2 行，防止尾部倒计时 / +N 被无提示硬裁；极窄/2.0× 时以省略号收尾。
                maxLines = STATUS_CHIP_TEXT_MAX_LINES,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
