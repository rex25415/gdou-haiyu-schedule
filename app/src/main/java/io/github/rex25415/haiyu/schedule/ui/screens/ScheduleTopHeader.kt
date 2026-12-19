package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 课表首页顶部单行头部：左侧周次 / 校区 / 学期进度，右侧四个高频操作。
 *
 * 视觉上保持原有单层紧凑结构（不额外占一整行），但把四个图标的可点区域从 32dp 提到 44dp
 * （胶囊外框 48dp 高），并补齐选中态 / 操作语义，方便单手点按与 TalkBack。
 * 日视图只展示所选单日，不存在「非本周灰卡」，因此眼睛按钮在日视图禁用并弱化，
 * 周日切换回来即可恢复原行为（不改 showNonCurrentWeekCourses 的设置值）。
 */
@Composable
internal fun ScheduleTopHeader(
    selectedWeek: Int,
    actualCurrentWeek: Int,
    totalWeeks: Int,
    academicYearLabel: String,
    campusLabel: String,
    isRefreshingSchedule: Boolean,
    showNonCurrentWeekCourses: Boolean,
    isDayViewMode: Boolean,
    onOpenWeekPicker: () -> Unit,
    onOpenBellSchedule: () -> Unit,
    onJumpToCurrentWeek: () -> Unit,
    onQuickRefresh: () -> Unit,
    onToggleShowNonCurrentWeek: () -> Unit,
    onToggleDayView: () -> Unit,
    onOpenTools: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "切换教学周",
                                onClick = onOpenWeekPicker
                            )
                            .padding(top = 4.dp, bottom = 4.dp, end = 2.dp)
                    ) {
                        Text(
                            text = "第 $selectedWeek 周",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "切换教学周",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "查看作息时间",
                                onClick = onOpenBellSchedule
                            )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = "查看作息时间",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = campusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = headerTermSubtitle(
                            selectedWeek = selectedWeek,
                            actualCurrentWeek = actualCurrentWeek,
                            totalWeeks = totalWeeks,
                            academicYearLabel = academicYearLabel
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (selectedWeek != actualCurrentWeek) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "回到第 $actualCurrentWeek 周",
                                    onClick = onJumpToCurrentWeek
                                )
                        ) {
                            Text(
                                text = "回本周",
                                fontSize = 10.5.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                ) {
                    HeaderActionButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "一键刷新课表",
                        tint = MaterialTheme.colorScheme.primary,
                        enabled = !isRefreshingSchedule,
                        loading = isRefreshingSchedule,
                        onClick = onQuickRefresh
                    )
                    HeaderActionButton(
                        icon = if (showNonCurrentWeekCourses) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = if (isDayViewMode) "非本周课程开关（日视图不生效）" else "显示或隐藏非本周课程",
                        enabled = !isDayViewMode,
                        tint = if (isDayViewMode) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.34f)
                        } else if (showNonCurrentWeekCourses) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        active = showNonCurrentWeekCourses && !isDayViewMode,
                        stateDescription = when {
                            isDayViewMode -> "日视图只显示所选日期，无需切换非本周课程"
                            showNonCurrentWeekCourses -> "非本周课程已显示"
                            else -> "非本周课程已隐藏"
                        },
                        onClick = onToggleShowNonCurrentWeek
                    )
                    HeaderActionButton(
                        icon = if (isDayViewMode) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                        contentDescription = "切换周/日视图",
                        tint = if (isDayViewMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        active = isDayViewMode,
                        stateDescription = if (isDayViewMode) "当前为日视图，点击切换到周视图" else "当前为周视图，点击切换到日视图",
                        onClick = onToggleDayView
                    )
                    HeaderActionButton(
                        icon = Icons.Rounded.DashboardCustomize,
                        contentDescription = "课表百宝箱",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onOpenTools
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderActionButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    active: Boolean = false,
    stateDescription: String? = null
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(
                if (active && enabled) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f)
                } else {
                    Color.Transparent
                }
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick
            )
            .semantics {
                if (stateDescription != null) {
                    this.stateDescription = stateDescription
                    selected = active
                }
            }
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(18.dp)
                    .semantics { this.contentDescription = "正在刷新课表" },
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * 首启小技巧提示条。整条可点打开百宝箱，右侧给出明确的「百宝箱」动作提示；
 * 关闭按钮独立扩大到 36dp，不再和「打开百宝箱」混在同一个点击语义里。
 * 是否展示仍完全由 settings.dismissedScheduleTips 与原调用方条件决定，不改变关闭持久化语义。
 */
@Composable
internal fun ScheduleTipsStrip(
    onOpenTools: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "打开课表百宝箱",
                        onClick = onOpenTools
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = "左右滑翻周，点空格加课。点击打开课表百宝箱"
                    }
                    .heightIn(min = 40.dp)
                    .padding(start = 10.dp, top = 7.dp, bottom = 7.dp, end = 2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "左右滑翻周 · 点空格加课",
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "百宝箱",
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "关闭小技巧提示",
                        onClick = onDismiss
                    )
                    .semantics { contentDescription = "关闭小技巧提示" }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
