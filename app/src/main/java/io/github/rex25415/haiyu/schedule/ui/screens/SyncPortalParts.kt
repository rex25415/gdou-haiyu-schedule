package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 教务中心「同步」页的低耦合、无状态 UI 部件（v4 视觉精修）。
 *
 * 这些 Composable 只负责展示与转发点击，不持有业务状态、不触发同步 / 登录 / 通道探测：
 * 是否同步、校验会话、切换通道、打开官网等行为仍完全由 [SyncPortalScreen] 决定。
 *
 * 信息层级约定：
 * - [SyncLocalDataStrip] 是全页唯一展示“上次同步”时间的位置；主卡不再重复时间；
 * - [SyncConnectingCard] 保持紧凑，明确正在校验登录会话，不暗示“已同步”；
 * - 通道切换、指标卡、核心操作按钮的触控高度均至少 48dp。
 */

/**
 * 顶部「本机数据已保存」条：本页唯一权威的同步时间展示位置。
 * 有本机数据时常驻在连接中 / 已连接 / 未登录 / 网络错误各态，提醒旧数据可离线查看。
 * 时间文案由外部传入（[freshnessLabel] 由 60s 刷新的新鲜度格式化结果驱动，本组件不读系统时钟）。
 */
@Composable
internal fun SyncLocalDataStrip(
    hasFreshnessRecord: Boolean,
    freshnessLabel: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (hasFreshnessRecord) {
                        "本机数据已保存 · 上次同步 $freshnessLabel"
                    } else {
                        "本机数据已保存 · 上次同步时间未知"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    lineHeight = 18.sp
                )
                Text(
                    text = "断网也能查看课表、成绩与考试。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.86f),
                    lineHeight = 16.sp
                )
            }
        }
    }
}

/**
 * 连接中 / 认证后建连的紧凑状态卡：
 * - 非认证后态：标题沿用调用方的校验提示（如“正在连接广海教务...”），副标题明确“正在校验登录会话”；
 * - 认证后态：显示“广海统一身份认证已通过”，避免再闪回登录按钮；
 * - 底部安抚条按是否存在本机数据切换文案，明确只校验会话、不暗示已同步、不改动旧数据。
 */
@Composable
internal fun SyncConnectingCard(
    sessionStatusHint: String,
    channelLabel: String,
    isPostAuthConnecting: Boolean,
    hasLocalData: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (isPostAuthConnecting) {
                            "广海统一身份认证已通过"
                        } else {
                            sessionStatusHint.ifBlank { "正在连接广海教务..." }
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isPostAuthConnecting) {
                            "正在建立教务连接并读取本学期…"
                        } else {
                            "正在校验登录会话 · $channelLabel"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = when {
                            isPostAuthConnecting && hasLocalData ->
                                "正在建立教务会话，本机已保存的数据仍可离线查看。"
                            isPostAuthConnecting ->
                                "正在建立教务会话；进入后即可同步课表、成绩与考试。"
                            hasLocalData ->
                                "只校验登录会话，本机已保存的数据仍可离线查看。"
                            else ->
                                "只校验登录会话；通过后即可同步课表、成绩与考试。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * 已连接主卡顶部的通道切换行：
 * 左侧通道 pill 放大换线图标并配 primaryContainer 圆形底，右侧给出明确的“点此切换通道 ›”提示；
 * 整行（≥ 48dp 高）都是点击热区，修正旧版只有 14dp 小图标可点、难以发现的问题。
 */
@Composable
internal fun SyncChannelSwitchRow(
    channelLabel: String,
    enabled: Boolean,
    onToggleChannel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                enabled = enabled,
                onClickLabel = "切换教务通道",
                role = Role.Button,
                onClick = onToggleChannel
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(999.dp)
        ) {
            Row(
                modifier = Modifier.padding(start = 11.dp, top = 6.dp, end = 7.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Text(
                    text = channelLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "点此切换通道",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 当前学期本机数据概览：三张指标卡（课表 / 成绩 / 考试）都可点击直达对应页面，
 * 标题行右侧给出轻量提示：有本机数据时为“点卡片可跳转查看”，避免被误认成静态统计；
 * 尚无任何本机数据时显示“尚未同步”，与顶部本机数据条的“上次同步时间未知”边界区分开。
 */
@Composable
internal fun SyncDataOverview(
    academicYearLabel: String,
    courseCount: Int,
    gradesCount: Int,
    examsCount: Int,
    hasLocalData: Boolean,
    onOpenSchedule: () -> Unit,
    onOpenGrades: () -> Unit,
    onOpenExams: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = academicYearLabel.ifBlank { "当前学期数据" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (hasLocalData) "点卡片可跳转查看" else "尚未同步",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncOverviewMetricTile(
                    label = "课表",
                    value = "$courseCount 条",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenSchedule
                )
                SyncOverviewMetricTile(
                    label = "成绩",
                    value = "$gradesCount 门",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenGrades
                )
                SyncOverviewMetricTile(
                    label = "考试",
                    value = "$examsCount 场",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenExams
                )
            }
        }
    }
}

@Composable
internal fun SyncOverviewMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "查看$label", onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 核心同步操作按钮组：有课表时主按钮为「刷新课表 · 检查调课」，否则为「一键同步（课表 · 成绩 · 考试）」；
 * 次行左侧为补充的全量/快速动作，右侧为「单项」下拉。
 * 三个按钮统一 48dp 高、14dp 圆角、同一套图标/文字间距，保证视觉层级一致且触控够大。
 */
@Composable
internal fun SyncActionButtons(
    hasCourses: Boolean,
    isSyncing: Boolean,
    singleSyncMenuExpanded: Boolean,
    onQuickRefresh: () -> Unit,
    onFullSync: () -> Unit,
    onSingleSyncMenuToggle: (Boolean) -> Unit,
    onSelectSingleSyncMode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (hasCourses) {
            Button(
                onClick = onQuickRefresh,
                enabled = !isSyncing,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("刷新课表 · 检查调课", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onFullSync,
                    enabled = !isSyncing,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("一键全同步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                SingleSyncDropdownButton(
                    expanded = singleSyncMenuExpanded,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(0.85f),
                    onToggle = onSingleSyncMenuToggle,
                    onSelectMode = onSelectSingleSyncMode
                )
            }
        } else {
            Button(
                onClick = onFullSync,
                enabled = !isSyncing,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("一键同步（课表 · 成绩 · 考试）", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onQuickRefresh,
                    enabled = !isSyncing,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("刷新课表", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                SingleSyncDropdownButton(
                    expanded = singleSyncMenuExpanded,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(0.85f),
                    onToggle = onSingleSyncMenuToggle,
                    onSelectMode = onSelectSingleSyncMode
                )
            }
        }
    }
}

@Composable
internal fun SingleSyncDropdownButton(
    expanded: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (Boolean) -> Unit,
    onSelectMode: (String) -> Unit
) {
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { onToggle(true) },
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("单项", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(modifier = Modifier.width(2.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onToggle(false) }
        ) {
            DropdownMenuItem(
                text = { Text("指定学期同步课表") },
                leadingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
                onClick = { onSelectMode("courses") }
            )
            DropdownMenuItem(
                text = { Text("仅同步成绩与 GPA") },
                leadingIcon = { Icon(Icons.Rounded.Assessment, contentDescription = null) },
                onClick = { onSelectMode("grades") }
            )
            DropdownMenuItem(
                text = { Text("仅同步考试时间与考场") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.EventNote, contentDescription = null) },
                onClick = { onSelectMode("exams") }
            )
        }
    }
}

/**
 * 「访问广海正方教务官网」唯一直达入口卡片：沿用 SettingsScreen WorkbenchDirectoryRow 的视觉 DNA
 * （38dp 薄荷图标容器 + 双行文案 + 20dp 右箭头），补充 1dp 标题/副标题间距与 8dp 尾部留白。
 */
@Composable
internal fun SyncOfficialWebsiteCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(
                onClickLabel = "打开广海正方教务官网",
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = "访问广海正方教务官网",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "教学评价、自主选课、培养方案等官网事务",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * 页面底部隐私说明（已连接态）：锁图标 + 居中的 labelSmall 文案，窄屏换行时保持行高与对齐。
 */
@Composable
internal fun SyncPrivacyFootnote(
    text: String = "仅在广海官方页面认证，本地不保存学号与密码",
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            lineHeight = 16.sp,
            textAlign = TextAlign.Center
        )
    }
}
