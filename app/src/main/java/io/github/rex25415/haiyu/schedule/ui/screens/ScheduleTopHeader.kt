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
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TextFields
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialAnimatedNumber
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark

/**
 * 课表首页顶部单行头部：左侧周次 / 校区 / 学期进度，右侧三个高频操作（刷新 / 周-日视图 / 百宝箱）。
 *
 * 视觉上保持原有单层紧凑结构（不额外占一整行），图标仍为 20dp；触控修正（第 10 轮无障碍）：
 * 原 44dp 外盒并不能靠 clickable 自动外扩，现改为显式 48×48dp 可点盒（工具条胶囊随之约
 * +12dp 宽 / +4dp 高，因左侧信息列更高，页头总高通常不变），保留选中态 / 操作语义。
 * 同一行的校区/作息胶囊与「回本周」胶囊也改为「外层 ≥48dp 可点盒 + 内层原紧凑视觉」，
 * 首屏在默认当前周约高 5dp；预览其他周出现「回本周」时该行按 48dp 撑开（约 +35dp）。
 *
 * v5 Quiet Week：原眼睛图标无文字、难以理解，已从右侧胶囊移除（保留刷新 / 周-日视图 / 百宝箱 3 键，
 * 左侧周次因此获得更多宽度，1.3× 也不挤）；「仅本周 / 含其他周」范围开关改成网格上方行尾的
 * 带标签胶囊 [ScheduleScopeChip]（见 ScheduleStatusChips.kt），日视图隐藏且不改设置值。
 */
internal fun scheduleHeaderWordmark(isDayViewMode: Boolean): String =
    if (isDayViewMode) "海屿空间 · 日课" else "海屿空间 · 周历"

@Composable
internal fun ScheduleTopHeader(
    selectedWeek: Int,
    actualCurrentWeek: Int,
    totalWeeks: Int,
    academicYearLabel: String,
    campusLabel: String,
    isRefreshingSchedule: Boolean,
    isDayViewMode: Boolean,
    onOpenWeekPicker: () -> Unit,
    onOpenBellSchedule: () -> Unit,
    onJumpToCurrentWeek: () -> Unit,
    onQuickRefresh: () -> Unit,
    onToggleDayView: () -> Unit,
    onOpenTools: () -> Unit
) {
    // 1.3× 头部宽度自保：原眼睛键已移除（3 键胶囊更窄），大字号下再把周次标题封顶在 22sp（实际仍 1.19× 放大），
    // 这样左侧「第 N 周 + 校区胶囊」不会在 393dp 1.3× 下挤到只剩省略号；普通字号保持 24sp 不变。
    val isLargeFont = isLargeFontScale(LocalDensity.current.fontScale)
    val weekTitleStyle = if (isLargeFont) {
        MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 29.sp)
    } else {
        MaterialTheme.typography.headlineLarge.copy(fontSize = 29.sp, lineHeight = 35.sp)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                // Coastal Editorial masthead：极小潮汐线 + 字距拉开的眉题，像一本校园周历的刊头。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    HaiyuTideMark(
                        modifier = Modifier.width(24.dp).height(9.dp),
                        color = MaterialTheme.colorScheme.primary,
                        alpha = 0.9f,
                        strokeWidth = 1.1.dp
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = scheduleHeaderWordmark(isDayViewMode),
                        style = HaiyuEditorial.Wordmark,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(1.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "切换教学周",
                                onClick = onOpenWeekPicker
                            )
                            .padding(top = 4.dp, bottom = 4.dp, end = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "第 $selectedWeek 周"
                                }
                        ) {
                            Text(
                                text = "第 ",
                                style = weekTitleStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                            EditorialAnimatedNumber(
                                text = "$selectedWeek",
                                style = weekTitleStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = " 周",
                                style = weekTitleStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    val campusChipShape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                    // 外层 48dp 命中盒（点按打开作息时间），内层保持原 32dp 视觉胶囊居中。
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(campusChipShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "查看作息时间",
                                onClick = onOpenBellSchedule
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = campusChipShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.heightIn(min = 32.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccessTime,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = campusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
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
                        val jumpChipShape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        // 外层 48dp 命中盒（首页唯一「回本周」入口），内层仍是原 18dp 紧凑主色胶囊。
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(jumpChipShape)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "回到第 $actualCurrentWeek 周",
                                    onClick = onJumpToCurrentWeek
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = jumpChipShape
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
            }

            Spacer(modifier = Modifier.width(6.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = Modifier.padding(horizontal = 1.dp, vertical = 0.dp)
                ) {
                    HeaderActionButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "一键刷新课表",
                        tint = MaterialTheme.colorScheme.primary,
                        enabled = !isRefreshingSchedule,
                        loading = isRefreshingSchedule,
                        onClick = onQuickRefresh
                    )
                    HeaderToolDivider()
                    HeaderActionButton(
                        icon = if (isDayViewMode) Icons.Rounded.CalendarViewWeek else Icons.AutoMirrored.Rounded.ViewList,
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
                    HeaderToolDivider()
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
private fun HeaderToolDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(16.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f))
    )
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
            // 触控修正：原 44dp 外盒改为 48×48dp（图标仍 20dp），不再有「触控自动扩到 48dp」的假象。
            .size(48.dp)
            .clip(CircleShape)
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
        if (active && enabled) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            )
        }
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(18.dp)
                    .semantics {
                        this.contentDescription = "正在刷新课表"
                        liveRegion = LiveRegionMode.Polite
                    },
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
        if (active && enabled) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // 外盒 44→48dp 后底部内边距同步 +2dp，保持指示点与图标的相对位置不变。
                    .padding(bottom = 8.dp)
                    .size(3.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
            )
        }
    }
}

/**
 * 大字号（fontScale ≥ 1.25）下用户手动切回周视图时的紧凑提示条：
 * 默认大字号会进入日视图；若用户偏要看周网格，这里给出明确可见但不占太多空间的「切到日视图」入口。
 * 仅点击该按钮才切回日视图，不会静默重置用户的周视图选择。
 */
@Composable
internal fun LargeFontWeekViewHint(
    onSwitchToDayView: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.TextFields,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "周视图在大字号下会省略课名/地点",
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "切换到日视图",
                        onClick = onSwitchToDayView
                    )
                    .semantics { contentDescription = "切换到日视图" }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "切到日视图",
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * 首启小技巧提示条（v5：紧凑单行文案 + 明确的「百宝箱」动作提示）。
 * 触控修正（第 10 轮无障碍）：原注释声称 clickable 会自动把触控扩到 48dp，实际不会；现改为显式命中区——
 * 左侧文案区 heightIn(min = 48.dp) 可点打开百宝箱，右侧关闭键独立 48×48dp 外盒（图标仍 16dp），
 * 两者是互不重叠的兄弟节点：点关闭不会误触整条，点文案区也不会误关。提示条总高约 38→50dp。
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
            .padding(horizontal = 12.dp, vertical = 1.dp)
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
                    .heightIn(min = 48.dp)
                    .padding(start = 10.dp, top = 5.dp, bottom = 5.dp, end = 2.dp)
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
                    .size(48.dp)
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
