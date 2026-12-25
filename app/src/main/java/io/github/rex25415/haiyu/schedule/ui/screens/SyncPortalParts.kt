package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialAnimatedNumber
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.pressScale

/**
 * 教务中心「同步」页的低耦合、无状态 UI 部件（v6 Coastal Editorial）。
 *
 * 这些 Composable 只负责展示与转发点击，不持有业务状态、不触发同步 / 登录 / 通道探测：
 * 是否同步、校验会话、切换通道、打开官网等行为仍完全由 [SyncPortalScreen] 决定。
 *
 * 信息层级约定（保留 v5 语义契约，仅重排纸张/发丝线/衬线层级）：
 * - [SyncLocalDataStrip] 是全页唯一展示“上次同步”时间的位置；主卡不再重复时间；
 * - [SyncLocalDataStrip] 也是连接中态唯一一句“数据仍可离线查看”的安抚文案，连接状态不再重复；
 * - [SyncConnectingCard] 压成单行状态（spinner + 标题 + 子说明），明确正在校验登录会话，不暗示“已同步”；
 * - 通道切换、指标卡、核心操作按钮的触控高度均至少 48dp。
 */

private val EditorialTagShape = RoundedCornerShape(HaiyuEditorial.SmallRadius)

/**
 * 顶部「本机数据已保存」条：本页唯一权威的同步时间展示位置。
 * 有本机数据时常驻在连接中 / 已连接 / 未登录 / 网络错误各态，提醒旧数据可离线查看。
 * 时间文案由外部传入（[freshnessLabel] 由 60s 刷新的新鲜度格式化结果驱动，本组件不读系统时钟）。
 *
 * v6：从 secondaryContainer 大圆角块改为上下发丝线之间的编辑体题注（serif 时间行 + sans 说明）。
 */
@Composable
internal fun SyncLocalDataStrip(
    hasFreshnessRecord: Boolean,
    freshnessLabel: String,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        EditorialHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 9.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(13.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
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
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurface
                )
                Text(
                    text = "断网也能查看课表、成绩与考试。",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }
        EditorialHairline()
    }
}

/**
 * 连接中 / 认证后建连的单行紧凑状态：
 * - 非认证后态：标题沿用调用方的校验提示（如“正在连接广海教务...”），副标题明确“正在校验登录会话”；
 * - 认证后态：显示“广海统一身份认证已通过”，避免再闪回登录按钮；
 * - 只保留 spinner + 标题 + 子说明，不再嵌套第二张安抚卡；“本机数据仍可离线查看”只在
 *   [SyncLocalDataStrip] 出现一次，避免同一屏反复安抚；
 * - 标题 + 子说明合并为一个 polite live region：文案变化（切通道 / 认证通过 / 建连）时才播报，
 *   spinner 本身不进入语义节点，也不会按帧或定时 tick 反复播报。
 */
@Composable
internal fun SyncConnectingCard(
    sessionStatusHint: String,
    channelLabel: String,
    isPostAuthConnecting: Boolean,
    modifier: Modifier = Modifier
) {
    val title = if (isPostAuthConnecting) {
        "广海统一身份认证已通过"
    } else {
        sessionStatusHint.ifBlank { "正在连接广海教务..." }
    }
    val subtitle = if (isPostAuthConnecting) {
        "正在建立教务连接并读取本学期…"
    } else {
        "正在校验登录会话 · $channelLabel"
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            strokeWidth = 2.5.dp
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 已连接主卡顶部的通道切换行：
 * 左侧通道改为 10dp 纸标签（小圆点 + 换线图标，不再用 primaryContainer 圆形底），右侧给出明确的
 * “点此切换通道 ›”提示；整行（≥ 48dp 高）都是点击热区，保留原“只有图标可点难以发现”的修正。
 */
@Composable
internal fun SyncChannelSwitchRow(
    channelLabel: String,
    enabled: Boolean,
    onToggleChannel: () -> Unit,
    modifier: Modifier = Modifier,
    latencyMs: Long? = null
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(EditorialTagShape)
            .clickable(
                enabled = enabled,
                onClickLabel = "切换教务通道",
                role = Role.Button,
                onClick = onToggleChannel
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            color = cs.surfaceContainerLow,
            contentColor = cs.onSurface,
            shape = EditorialTagShape,
            border = BorderStroke(HaiyuEditorial.Hairline, cs.outlineVariant.copy(alpha = 0.72f))
        ) {
            Row(
                modifier = Modifier.padding(start = 9.dp, top = 6.dp, end = 9.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                )
                Text(
                    text = channelLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    maxLines = 1
                )
                if (latencyMs != null && latencyMs > 0L) {
                    Text(
                        text = "· ${latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "切换通道",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.primary,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 当前学期本机数据概览：课表 / 成绩 / 考试三栏账本式数字（serif 数字 + 小号单位），不再各自套一张
 * 小圆角卡。READY 态三栏可点击直达对应页面，标题行右侧给出轻量提示：有本机数据时为
 * “点卡片可跳转查看”，避免被误认成静态统计；尚无任何本机数据时显示“尚未同步”，
 * 与顶部本机数据条的“上次同步时间未知”边界区分开。
 *
 * [readOnly] 用于 CHECKING 等尚未确认实时连接的阶段：数字仍取自同一份本地快照，
 * 但标题明确标注“上次保存的数据 · 只读”（10dp 纸标签），三栏不可点击、整体弱化，
 * 避免被误认为实时数据。本组件自身不带卡片底，由外层主纸卡通过发丝线分区承载。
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
    modifier: Modifier = Modifier,
    readOnly: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val hintText = when {
        readOnly && hasLocalData -> "上次保存的数据 · 只读"
        !hasLocalData -> "尚未同步"
        else -> "点数字可查看明细"
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = academicYearLabel.ifBlank { "当前学期数据" },
                style = HaiyuEditorial.Overline.copy(letterSpacing = 0.6.sp),
                color = cs.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            if (readOnly) {
                Surface(
                    color = cs.surfaceContainerLow,
                    contentColor = cs.onSurfaceVariant,
                    shape = EditorialTagShape,
                    border = BorderStroke(HaiyuEditorial.Hairline, cs.outlineVariant.copy(alpha = 0.85f))
                ) {
                    Text(
                        text = hintText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            } else {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SyncOverviewMetricTile(
                label = "课表",
                value = "$courseCount 条",
                modifier = Modifier.weight(1f),
                enabled = !readOnly,
                isFirstColumn = true,
                onClick = onOpenSchedule
            )
            MetricColumnHairline()
            SyncOverviewMetricTile(
                label = "成绩",
                value = "$gradesCount 门",
                modifier = Modifier.weight(1f),
                enabled = !readOnly,
                isFirstColumn = false,
                onClick = onOpenGrades
            )
            MetricColumnHairline()
            SyncOverviewMetricTile(
                label = "考试",
                value = "$examsCount 场",
                modifier = Modifier.weight(1f),
                enabled = !readOnly,
                isFirstColumn = false,
                onClick = onOpenExams
            )
        }
    }
}

/** 三栏账本式数字之间的竖向发丝线，仅作装饰、不进入语义。 */
@Composable
private fun MetricColumnHairline() {
    Box(
        modifier = Modifier
            .width(HaiyuEditorial.Hairline)
            .height(42.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    )
}

@Composable
internal fun SyncOverviewMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isFirstColumn: Boolean = true,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val shape = EditorialTagShape
    val interactionSource = remember { MutableInteractionSource() }
    val interaction = if (enabled) {
        Modifier
            .pressScale(interactionSource)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "查看$label",
                onClick = onClick
            )
    } else {
        Modifier.clip(shape)
    }
    val isLargeFont = LocalDensity.current.fontScale >= 1.3f
    val numberSize = if (isLargeFont) 26.sp else 30.sp
    val numberLineHeight = if (isLargeFont) 32.sp else 36.sp
    val parts = value.trim().split(" ", limit = 2)
    val numberText = parts.first()
    val unitText = parts.getOrNull(1)
    Column(
        modifier = modifier
            .then(interaction)
            .heightIn(min = 64.dp)
            .padding(
                start = if (isFirstColumn) 2.dp else 12.dp,
                end = if (isFirstColumn) 8.dp else 6.dp,
                top = 6.dp,
                bottom = 6.dp
            ),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) {
                    cs.onSurfaceVariant
                } else {
                    cs.onSurfaceVariant.copy(alpha = 0.9f)
                },
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (enabled) {
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            EditorialAnimatedNumber(
                text = numberText,
                style = HaiyuEditorial.DisplayNumber.copy(
                    fontSize = numberSize,
                    lineHeight = numberLineHeight,
                    letterSpacing = (-0.3).sp
                ),
                color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
                fontWeight = FontWeight.Normal,
                fontSize = numberSize
            )
            if (!unitText.isNullOrBlank()) {
                Text(
                    text = unitText,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
        }
    }
}

/**
 * 核心同步操作按钮组：有课表时主按钮为「刷新课表 · 检查调课」，否则为「一键同步（课表 · 成绩 · 考试）」；
 * 次行左侧为补充的全量/快速动作，右侧为「单项」下拉。
 * v6 Coastal Editorial：主 CTA 为深松绿 solid（theme primary/onPrimary），次级动作为 outlined；
 * 三个按钮统一 10dp SmallRadius、48dp 最小高度（heightIn，随 1.3×/2.0× 文案自然长高）、
 * 文案允许折 2 行，1.0× 下仍为单行 48dp；禁用/同步中状态与回调语义保持原样。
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
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val actionsEnabled = enabled && !isSyncing
    val buttonShape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    val primaryInteraction = remember { MutableInteractionSource() }
    val secondaryInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (hasCourses) {
            Button(
                onClick = onQuickRefresh,
                enabled = actionsEnabled,
                shape = buttonShape,
                interactionSource = primaryInteraction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .pressScale(primaryInteraction)
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    "刷新课表 · 检查调课",
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    textAlign = TextAlign.Center
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onFullSync,
                    enabled = actionsEnabled,
                    shape = buttonShape,
                    interactionSource = secondaryInteraction,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .heightIn(min = 48.dp)
                        .pressScale(secondaryInteraction)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        "一键全同步",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }
                SingleSyncDropdownButton(
                    expanded = singleSyncMenuExpanded,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(0.85f),
                    onToggle = onSingleSyncMenuToggle,
                    onSelectMode = onSelectSingleSyncMode
                )
            }
        } else {
            Button(
                onClick = onFullSync,
                enabled = actionsEnabled,
                shape = buttonShape,
                interactionSource = primaryInteraction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .pressScale(primaryInteraction)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "一键同步（课表 · 成绩 · 考试）",
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    textAlign = TextAlign.Center
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onQuickRefresh,
                    enabled = actionsEnabled,
                    shape = buttonShape,
                    interactionSource = secondaryInteraction,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .heightIn(min = 48.dp)
                        .pressScale(secondaryInteraction)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "刷新课表",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }
                SingleSyncDropdownButton(
                    expanded = singleSyncMenuExpanded,
                    enabled = actionsEnabled,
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
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { onToggle(true) },
            enabled = enabled,
            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
            interactionSource = interactionSource,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = cs.surfaceContainerLowest,
                contentColor = cs.onSurfaceVariant
            ),
            border = BorderStroke(
                HaiyuEditorial.Hairline,
                cs.outlineVariant.copy(alpha = 0.65f)
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .pressScale(interactionSource)
        ) {
            Text(
                "单项",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                textAlign = TextAlign.Center
            )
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
 * 「访问广海正方教务官网」唯一直达入口卡片：v6 改为 18dp 纸面 + 发丝线（EditorialCard），
 * 左侧图标收进 10dp 描边小纸签（不再用薄荷 primaryContainer 色块），保留 20dp 右箭头、
 * 双行文案、整行 ≥48dp 点击热区与禁用时的 stateDescription。
 */
@Composable
internal fun SyncOfficialWebsiteCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(HaiyuEditorial.CardRadius)
    EditorialCard(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .clip(shape)
            .clickable(
                enabled = enabled,
                onClickLabel = "打开广海正方教务官网",
                role = Role.Button,
                onClick = onClick
            )
            .then(
                if (enabled) {
                    Modifier
                } else {
                    Modifier.semantics { stateDescription = "连接校验完成后可打开" }
                }
            ),
        shape = shape
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = cs.surfaceContainerLow,
                contentColor = cs.primary,
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                border = BorderStroke(HaiyuEditorial.Hairline, cs.outlineVariant.copy(alpha = 0.85f)),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "访问广海正方教务官网",
                    style = HaiyuEditorial.CardTitle.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    color = cs.onSurface
                )
                Text(
                    text = "教学评价、自主选课、培养方案等官网事务",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * 页面底部隐私说明（已连接态）：上方一条发丝线 + 锁图标 + 居中的 labelSmall 文案，窄屏换行时保持行高与对齐。
 */
@Composable
internal fun SyncPrivacyFootnote(
    text: String = "仅在广海官方页面认证，本地不保存学号与密码",
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(HaiyuEditorial.Hairline)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                lineHeight = 16.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
