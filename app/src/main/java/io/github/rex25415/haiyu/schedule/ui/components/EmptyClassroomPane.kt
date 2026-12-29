package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.ClassroomDaySchedule
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.DarkModeOption
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialAnimatedNumber
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialInsetPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTheme
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private data class EmptySlotPreset(
    val startSection: Int,
    val endSection: Int,
    val label: String
)

private enum class RoomSizeFilter(val label: String) {
    ALL("不限座"),
    SMALL("小室 ≤60座"),
    LARGE("大室 ≥100座")
}

// ---- Shared empty-classroom chip design tokens (v6 Coastal Editorial) ------------------------
// One paper-tag grammar for the whole pane: 36dp visual height (48dp touch box), 10dp SmallRadius,
// 12sp label. Selected = solid deep primary + onPrimary + Check (an “ink stamp”); unselected =
// surfaceContainerLowest paper + 1dp outlineVariant hairline; ACTION tone = paper + secondary
// hairline. Only the single main CTA stays solid primary and never competes with another solid fill.
private val EmptyChipShape = RoundedCornerShape(10.dp)
private val EmptyChipVisualHeight = 36.dp
private val EmptyChipTouchHeight = 48.dp
private val EmptyTabularStyle = TextStyle(fontFeatureSettings = "tnum")

private enum class EmptyChipTone {
    /** Filter chip: unselected = paper + hairline, selected = solid primary + Check. */
    NEUTRAL,

    /** Paper action chip (favourite classroom shortcut / same-floor suggestion); never a selected state. */
    ACTION
}

private fun seatBadgeText(seats: String): String? =
    seats.trim().takeIf { it.isNotBlank() && it != "0" }?.let { "${it}座" }

/**
 * Single source of truth for every filter chip in the empty-classroom pane.
 *
 * - [selected] == null renders an action chip (favourites, sibling suggestions) without toggle semantics.
 * - Every toggle uses one selected grammar: solid primary fill + onPrimary leading Check + bold text,
 *   so selection survives monochrome / colour-vision differences.
 * - Labels never set `softWrap = false` / `maxLines = 1`, so at large font scales FlowRow can wrap the
 *   chip (and even its label) instead of cutting glyphs in half.
 */
@Composable
private fun EmptyChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    badge: String? = null,
    tone: EmptyChipTone = EmptyChipTone.NEUTRAL,
    leadingIcon: ImageVector? = null,
    leadingIconDescription: String? = null,
    leadingIconTint: Color? = null,
    dimmed: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val isSelected = selected == true
    val containerColor = when {
        isSelected -> cs.primary
        dimmed -> cs.surfaceContainerLowest.copy(alpha = 0.55f)
        else -> cs.surfaceContainerLowest
    }
    val contentColor = when {
        isSelected -> cs.onPrimary
        dimmed -> cs.onSurfaceVariant
        else -> cs.onSurface
    }
    val borderColor = when {
        isSelected -> cs.primary
        tone == EmptyChipTone.ACTION -> cs.secondary.copy(alpha = 0.45f)
        dimmed -> cs.outlineVariant.copy(alpha = 0.55f)
        else -> cs.outlineVariant.copy(alpha = 0.85f)
    }
    val badgeContainer = when {
        isSelected -> cs.onPrimary.copy(alpha = 0.16f)
        tone == EmptyChipTone.ACTION -> cs.secondary.copy(alpha = 0.14f)
        dimmed -> cs.onSurfaceVariant.copy(alpha = 0.10f)
        else -> cs.primary.copy(alpha = 0.10f)
    }
    val badgeContent = when {
        isSelected -> cs.onPrimary
        tone == EmptyChipTone.ACTION -> cs.onSurface
        dimmed -> cs.onSurfaceVariant
        else -> cs.primary
    }
    val interaction = if (selected != null) {
        Modifier.selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = EmptyChipTouchHeight)
            .clip(EmptyChipShape)
            .then(interaction),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = EmptyChipShape,
            border = BorderStroke(HaiyuEditorial.Hairline, borderColor),
            modifier = Modifier.heightIn(min = EmptyChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isSelected -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    leadingIcon != null -> {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = leadingIconDescription,
                            tint = leadingIconTint ?: contentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }
                Text(
                    text = label,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = when {
                        isSelected -> FontWeight.Bold
                        tone == EmptyChipTone.ACTION -> FontWeight.SemiBold
                        else -> FontWeight.Medium
                    },
                    textAlign = TextAlign.Center
                )
                if (badge != null) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Surface(
                        color = badgeContainer,
                        contentColor = badgeContent,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = badge,
                            style = EmptyTabularStyle,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 10dp 纸标签 quick control（「此刻」等）放在 serif masthead 右侧。它沿用 [EmptyChip] 的 48dp 触控框，
 * 所以在大字号下折行时仍保持舒适的点击目标；视觉是纸面 + 发丝线 + primary 文字，不再是 999dp 胶囊。
 */
@Composable
private fun EmptyHeaderPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentColor: Color = MaterialTheme.colorScheme.primary
) {
    val shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = EmptyChipTouchHeight)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = shape,
            border = BorderStroke(
                HaiyuEditorial.Hairline,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f)
            ),
            modifier = Modifier.heightIn(min = 36.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = text,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                if (trailingIcon != null) {
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Filter summary / sheet opener：v6 editorial toolbar —— 上下各一条发丝线，中间是整行可点的纸面摘要行
 * （「当前筛选」overline + 摘要 + 「修改筛选 ›」），不再是一张带圆角的色块。它仍然是一个真按钮
 * （≥48dp 触控），保留 TalkBack 的 “打开筛选面板” 动作；在加载 / 失败 / 有结果各态常驻，
 * 打开 Sheet 永不遮住结果列表与计数。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyFilterSummaryRow(
    primarySummary: String,
    secondarySummary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        EditorialHairline(color = cs.outlineVariant.copy(alpha = 0.55f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "打开筛选面板",
                        onClick = onClick
                    )
                    .padding(horizontal = 2.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // EA-07：两行语义化摘要，消除折行后末尾残留悬空点号 `·`。
                        Text(
                            text = primarySummary,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.Medium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = secondarySummary,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "修改筛选",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.width(1.dp))
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (trailingAction != null) {
                Spacer(modifier = Modifier.width(6.dp))
                trailingAction()
            }
        }
        EditorialHairline(color = cs.outlineVariant.copy(alpha = 0.55f))
    }
}

/**
 * A single classroom tile inside a building card. The 48dp touch box is centred around the 36dp
 * visual tag. v6：房号用 serif（编辑体“桌号”层级），座数退为右侧弱化的 sans 小数字 + 3 点容量微层次；
 * 默认字号下最小宽 96dp 以保持整齐账本对齐，1.3×+ 放大字号回落自由 FlowRow。
 */
@Composable
private fun EmptyRoomCell(
    roomName: String,
    seatsBadge: String?,
    seatCount: Int?,
    isFavorite: Boolean,
    isSameFloor: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isLargeFont = LocalDensity.current.fontScale >= 1.3f
    val shape = EmptyChipShape
    val containerColor = when {
        isFavorite -> cs.primaryContainer.copy(alpha = 0.55f)
        isSameFloor -> cs.secondaryContainer.copy(alpha = 0.40f)
        else -> cs.surfaceContainerLow
    }
    val borderColor = if (isFavorite || isSameFloor) {
        cs.primary.copy(alpha = 0.72f)
    } else {
        cs.outlineVariant.copy(alpha = 0.75f)
    }
    val capacityLevel = when {
        seatCount == null || seatCount <= 0 -> 0
        seatCount <= 60 -> 1
        seatCount < 100 -> 2
        else -> 3
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = EmptyChipTouchHeight)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = containerColor,
            contentColor = cs.onSurface,
            shape = shape,
            border = BorderStroke(HaiyuEditorial.Hairline, borderColor),
            modifier = Modifier
                .then(if (!isLargeFont) Modifier.widthIn(min = 96.dp) else Modifier)
                .heightIn(min = EmptyChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = "常去教室",
                        tint = cs.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                } else if (isSameFloor) {
                    Icon(
                        imageVector = Icons.Rounded.NearMe,
                        contentDescription = "课表同楼层",
                        tint = cs.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = roomName,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                if (!seatsBadge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(5.dp))
                    if (capacityLevel > 0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(3) { dotIdx ->
                                Box(
                                    modifier = Modifier
                                        .size(3.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (dotIdx < capacityLevel) {
                                                cs.primary.copy(alpha = 0.25f + capacityLevel * 0.13f)
                                            } else {
                                                cs.outlineVariant.copy(alpha = 0.42f)
                                            }
                                        )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    Text(
                        text = seatsBadge,
                        style = EmptyTabularStyle,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = if (capacityLevel == 3) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (capacityLevel == 3) cs.onSurface else cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * Shared "quiet moment" card for the error / empty / no-match states: paper + hairline [EditorialCard]，
 * 顶部一枚克制的 [HaiyuTideMark] 代替色块图标，serif 标题 → 说明 → actions 的同一阅读顺序。
 */
@Composable
private fun EmptyStateCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    EditorialCard(
        shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HaiyuTideMark(
                modifier = Modifier
                    .width(52.dp)
                    .height(18.dp),
                color = MaterialTheme.colorScheme.primary,
                alpha = 0.5f
            )
            Text(
                text = title,
                style = HaiyuEditorial.SectionTitle.copy(fontSize = 19.sp, lineHeight = 26.sp),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
            content()
        }
    }
}

/**
 * Warm-paper breathing skeleton shown under the loading card while the first query is in flight;
 * respects [LocalReducedMotion] so reduced-motion users see calm static blocks.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyLoadingSkeleton() {
    val cs = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val pulseFraction = if (reduced) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "emptySkeletonPulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "emptySkeletonAlpha"
        )
        value
    }
    val blockColor = lerp(cs.surfaceContainerLow, cs.surfaceContainerHigh.copy(alpha = 0.72f), pulseFraction)
    val headerColor = lerp(cs.surfaceContainerHigh.copy(alpha = 0.85f), cs.surfaceContainerLow, pulseFraction * 0.5f)
    EditorialCard(
        shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(headerColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .width(84.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(headerColor)
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(blockColor)
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(78.dp, 86.dp, 72.dp, 92.dp, 80.dp, 96.dp, 84.dp, 90.dp).forEach { w ->
                    Box(
                        modifier = Modifier
                            .width(w)
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(blockColor)
                    )
                }
            }
        }
    }
}

private fun inferSmartSlotPair(campus: GdouCampus, now: LocalTime): Pair<Int, Int> {
    val slots = GdouTimeRules.slotsForCampus(campus, 10)
    val pairs = listOf(1 to 2, 3 to 4, 5 to 6, 7 to 8, 9 to 10)
    for ((s1, s2) in pairs) {
        val endSlot = slots.firstOrNull { it.number == s2 } ?: continue
        val et = GdouTimeRules.parseLocalTime(endSlot.endTime)
        if (!now.isAfter(et)) return s1 to s2
    }
    return 1 to 2
}

private val SPECIALIZED_ROOM_NAME_RE =
    Regex("实验室|实训|机房|语音|画室|琴房|多功能厅|咖啡|活动中心")
private val SPECIALIZED_ROOM_TYPE_RE =
    Regex("语音室|计算机房|多功能计算机房|设计教室|画室|绘图教室|艺术类|声乐|键盘|琴房|舞蹈|实验剧场")
private val SPECIALIZED_BUILDING_RE =
    Regex("工程训练中心|轮机实验楼|水产科技楼|第二实验综合楼|智能制造")
private val DIGIT_CHUNK_RE = Regex("\\d+")

/**
 * GDOU Zhengfang tags standard non-multimedia classrooms under cdlbmc="实验室" even in main teaching buildings
 * (such as 广学楼105, 钟海楼01003, 海滨教学楼103, 海滨实验楼308, 阳江博学楼A101).
 * We distinguish true general self-study classrooms from specialized labs/computer rooms/art studios.
 */
internal fun isPrimeSelfStudyClassroom(room: EmptyClassroomItem): Boolean {
    if (SPECIALIZED_ROOM_NAME_RE.containsMatchIn(room.roomName)) return false
    if (SPECIALIZED_ROOM_TYPE_RE.containsMatchIn(room.roomType)) return false
    if (SPECIALIZED_BUILDING_RE.containsMatchIn(room.building)) return false
    return true
}

internal fun naturalRoomSortKey(roomName: String): String {
    return DIGIT_CHUNK_RE.replace(roomName.trim()) { m ->
        m.value.padStart(6, '0')
    }
}

private fun presetBuildingsForCampus(campus: GdouCampus): List<Pair<String, String>> {
    return when (campus) {
        GdouCampus.HUGUANG -> listOf(
            "" to "全部楼栋",
            "广学" to "广学楼",
            "明德" to "明德楼",
            "钟海" to "钟海楼",
            "博文" to "博文楼",
            "兴教" to "兴教楼",
            "兴农" to "兴农楼",
            "兴海" to "兴海楼",
            "望海" to "望海楼",
            "图海" to "图海楼",
            "艺海" to "艺海楼",
            "海科" to "海科楼"
        )
        GdouCampus.HAIBIN -> listOf(
            "" to "全部楼栋",
            "教学" to "教学楼",
            "实验" to "实验楼",
            "电教" to "电教楼",
            "济海" to "济海楼"
        )
        GdouCampus.YANGJIANG -> listOf(
            "" to "全部楼栋",
            "慎思" to "慎思楼",
            "厚为" to "厚为楼",
            "博学" to "博学楼",
            "明辨" to "明辨楼",
            "海纳" to "海纳楼",
            "海科" to "海科楼一",
            "海行" to "海行楼",
            "济航" to "济航楼"
        )
    }
}

private fun buildingPriorityIndex(campus: GdouCampus, buildingName: String): Int {
    val priorities = when (campus) {
        GdouCampus.HUGUANG -> listOf("广学楼", "明德楼", "钟海楼", "博文楼", "兴教楼", "兴农楼", "兴海楼", "望海楼", "图海楼", "艺海楼", "海科楼")
        GdouCampus.HAIBIN -> listOf("教学楼", "实验楼", "电教楼", "济海楼")
        GdouCampus.YANGJIANG -> listOf("慎思楼", "厚为楼", "博学楼", "明辨楼", "海纳楼", "海科楼一", "海行楼", "济航楼")
    }
    val idx = priorities.indexOfFirst { buildingName.contains(it.removeSuffix("楼")) }
    return if (idx >= 0) idx else 99
}

private fun parseFavoriteBuildingSet(favorites: List<String>, campus: GdouCampus): Set<String> {
    val prefix = "${campus.id}|"
    return favorites.mapNotNull { entry ->
        if (entry.startsWith(prefix)) entry.removePrefix(prefix).trim().takeIf { it.isNotEmpty() } else null
    }.toSet()
}

private fun parseFavoriteClassrooms(favorites: List<String>, campus: GdouCampus): List<EmptyClassroomItem> {
    val prefix = "${campus.id}|"
    return favorites.mapNotNull { entry ->
        if (!entry.startsWith(prefix)) return@mapNotNull null
        val parts = entry.removePrefix(prefix).split("|")
        val b = parts.getOrNull(0).orEmpty().trim()
        val r = parts.getOrNull(1).orEmpty().trim()
        if (r.isEmpty()) return@mapNotNull null
        EmptyClassroomItem(
            roomName = r,
            building = b,
            seats = parts.getOrNull(2).orEmpty().trim(),
            roomType = parts.getOrNull(3).orEmpty().trim(),
            campus = campus.label
        )
    }
}

private fun isRoomFavorited(favorites: List<String>, campus: GdouCampus, building: String, roomName: String): Boolean {
    val prefix = "${campus.id}|${building.trim()}|${roomName.trim()}|"
    val legacy = "${campus.id}|${building.trim()}|${roomName.trim()}"
    return favorites.any { it.startsWith(prefix) || it == legacy }
}

private fun floorBucket(floor: Int?): Int? {
    if (floor == null || floor <= 0) return null
    return if (floor >= 5) 5 else floor
}

private fun floorLabel(bucket: Int): String = if (bucket >= 5) "5楼+" else "${bucket}楼"

/**
 * Full-height, intent-driven native empty-classroom self-study finder living cleanly inside the Sync portal tab,
 * supporting continuous block intersection ("上午连空/下午连空"), local schedule-context proximity sorting,
 * floor filtering, favorite buildings/rooms, and full-day 5-block classroom timeline inspection.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EmptyClassroomPane(
    settings: AppSettings,
    courses: List<CourseItem> = emptyList(),
    isLoggedIntoJw: Boolean,
    isQuerying: Boolean,
    results: List<EmptyClassroomItem>?,
    summary: String,
    inspectedSchedule: ClassroomDaySchedule? = null,
    isInspectingRoom: Boolean = false,
    onGoToWebLogin: () -> Unit,
    onExecuteQuery: (
        campusKeyword: String,
        weekNumber: Int,
        dayOfWeek: Int,
        startSection: Int,
        endSection: Int,
        buildingKeyword: String
    ) -> Unit,
    onInspectRoomDay: (
        campus: GdouCampus,
        weekNumber: Int,
        dayOfWeek: Int,
        buildingName: String,
        roomName: String,
        seats: String,
        roomType: String
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onDismissInspectedRoom: () -> Unit = {},
    onToggleFavoriteBuilding: (GdouCampus, String) -> Unit = { _, _ -> },
    onToggleFavoriteClassroom: (GdouCampus, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onOpenOriginalWeb: () -> Unit,
    onShowMessage: (String) -> Unit,
    /**
     * Optional persistent error text for the most recent empty-classroom query (null = no error).
     * Failures in SyncPortalScreen currently reach the pane only through the one-shot onShowMessage;
     * wiring that failure branch into this parameter gives the pane the exact reason (remember to
     * clear it when a new query starts and on success, without touching the queryToken gate).
     * When omitted, the pane still renders a persistent "no result / retry" state after a failed
     * first query, just without the raw cause.
     */
    queryError: String? = null,
    /**
     * F4：重新认证成功后，由父级递增该代次以续作一次「同一查询条件」的空教室查询（默认 0 = 无续查）。
     * 仅当已登录、当前没有查询在途时触发；仍走既有 triggerFullCampusQuery → onExecuteQuery → UiRequestGate，单飞不变。
     */
    retryNonce: Int = 0,
    /** U-14（V-22）：嵌入教务中心时设为 false，避免「教务中心」+「空教室查询」双眉标双大标题叠放。 */
    showHeader: Boolean = true,
    /** P-01（Top 2）：外部传入的一次性预填查询请求（先于默认首查消费）。 */
    launchRequest: EmptyRoomLaunchRequest? = null,
    onLaunchRequestConsumed: (Int) -> Unit = {}
) {
    // 顺手 2：默认日期 / 周次 / 校区随真实日期对齐。today 在 ON_RESUME 时刷新（跨天、跨周从后台回来即生效）；
    // actualWeek 的计算以 today + 学期起点 + 总周数为键，不再只算一次。
    val lifecycleOwner = LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val newDay = LocalDate.now()
                if (newDay != today) today = newDay
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val defaults = remember(settings.campus, settings.semesterStartDate, settings.totalWeeks, today) {
        emptyRoomDefaultsFor(
            campus = settings.campus,
            semesterStartDate = settings.semesterStartDate,
            totalWeeks = settings.totalWeeks,
            today = today
        )
    }
    val actualWeek = defaults.week
    val initialSlot = remember(settings.campus) {
        inferSmartSlotPair(settings.campus, LocalTime.now())
    }
    val todayDow = defaults.dayOfWeek
    val focusManager = LocalFocusManager.current

    var queryCampus by remember { mutableStateOf(defaults.campus) }
    var queryWeek by remember { mutableIntStateOf(defaults.week) }
    var queryDay by remember { mutableIntStateOf(defaults.dayOfWeek) }
    var queryStartSec by remember { mutableIntStateOf(initialSlot.first) }
    var queryEndSec by remember { mutableIntStateOf(initialSlot.second) }
    // 默认值变化（跨天 / 跨周 / 设置里换校区 / 改学期起点）后，只让「用户没手动改过」的维度跟随新默认；
    // 用户手动选过的校区、周次、星期保持不动，不被覆盖。
    var lastEmptyRoomDefaults by remember { mutableStateOf(defaults) }
    LaunchedEffect(defaults) {
        val previousDefaults = lastEmptyRoomDefaults
        lastEmptyRoomDefaults = defaults
        if (previousDefaults != defaults) {
            val aligned = realignEmptyRoomDefaults(
                selected = EmptyRoomDefaultSelection(
                    campus = queryCampus,
                    week = queryWeek,
                    dayOfWeek = queryDay
                ),
                previousDefaults = previousDefaults,
                newDefaults = defaults
            )
            queryCampus = aligned.campus
            queryWeek = aligned.week
            queryDay = aligned.dayOfWeek
        }
    }
    var queryBuilding by remember { mutableStateOf("") }
    var onlySelfStudy by remember { mutableStateOf(true) }
    var sizeFilter by remember { mutableStateOf(RoomSizeFilter.ALL) }
    var floorFilter by remember { mutableStateOf<Int?>(null) }
    var roomFilterQuery by remember { mutableStateOf("") }
    var expandedExtraBuildings by remember(results) { mutableStateOf(setOf<String>()) }
    var collapsedPinnedBuildings by remember(results) { mutableStateOf(setOf<String>()) }
    var showAllBuildings by remember(results, queryCampus) { mutableStateOf(false) }
    var hasAutoQueriedOnEntry by remember { mutableStateOf(false) }
    // P-01 / CB-03：分别追踪已预填 ID 与已查询消费 ID；未登录态仅预填而不消费，
    // 切去登录再返回重建面板后仍能自动预填并查询。
    var lastAppliedLaunchRequestId by remember { mutableIntStateOf(0) }
    var lastConsumedLaunchRequestId by remember { mutableIntStateOf(0) }
    // F4：已处理过的续查代次，保证同一个 retryNonce 只触发一次续查。
    var lastHandledRetryNonce by remember { mutableIntStateOf(0) }
    // 全部筛选组（校区/周次/星期/节次/楼栋/类别/座数/楼层）收进独立的底部 Sheet；
    // 主页面始终只保留“摘要行 + 查看/刷新/原网页”与结果列表，展开筛选不再把计数和首栋楼挤出首屏。
    // 打开/关闭 Sheet 只影响呈现层，筛选值与查询语义全部仍由本文件的同一份状态驱动。
    // Sheet 开关用 rememberSaveable：旋屏/配置变更后保持打开（交给下面的 sheetState 一并恢复），
    // 而不是无声关闭；筛选值本身仍沿用既有 remember 行为。
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    val filterSheetScope = rememberCoroutineScope()
    val filterSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 退场动画进行中：忽略重复点击 / 重复 dismiss，避免并发 hide 或提前拆掉 Sheet。
    var isClosingFilterSheet by remember { mutableStateOf(false) }

    /**
     * 统一的 Sheet 关闭入口：先走 `sheetState.hide()` 的退场动画，再置 `showFilterSheet = false`
     * 移除 ModalBottomSheet；不猜动画时长，用 try/finally 保证 hide() 正常完成、被取消或异常时都能收尾。
     * 关闭过程中按钮 disabled 且重复调用直接返回；筛选值与查询状态一概不动。
     */
    fun closeFilterSheet() {
        if (!showFilterSheet || isClosingFilterSheet) return
        isClosingFilterSheet = true
        filterSheetScope.launch {
            try {
                filterSheetState.hide()
            } finally {
                showFilterSheet = false
                isClosingFilterSheet = false
            }
        }
    }

    val slotPresets = remember {
        listOf(
            EmptySlotPreset(1, 2, "1-2节"),
            EmptySlotPreset(3, 4, "3-4节"),
            EmptySlotPreset(5, 6, "5-6节"),
            EmptySlotPreset(7, 8, "7-8节"),
            EmptySlotPreset(9, 10, "9-10节"),
            EmptySlotPreset(1, 4, "上午连空(1-4)"),
            EmptySlotPreset(5, 8, "下午连空(5-8)")
        )
    }

    val favBuildings = remember(settings.favoriteBuildings, queryCampus) {
        parseFavoriteBuildingSet(settings.favoriteBuildings, queryCampus)
    }
    val favRooms = remember(settings.favoriteClassrooms, queryCampus) {
        parseFavoriteClassrooms(settings.favoriteClassrooms, queryCampus)
    }

    val pinnedKeys = remember(settings.pinnedConflictKeys) { settings.pinnedConflictKeys.toSet() }
    val courseContext = remember(
        courses,
        settings.semesterStartDate,
        settings.totalWeeks,
        queryCampus,
        queryWeek,
        queryDay,
        queryStartSec,
        pinnedKeys
    ) {
        GdouTimeRules.inferCourseLocationContext(
            courses = courses,
            startDateStr = settings.semesterStartDate,
            totalWeeks = settings.totalWeeks,
            targetCampus = queryCampus,
            targetWeek = queryWeek,
            targetDay = queryDay,
            queryStartSection = queryStartSec,
            now = LocalDateTime.now(),
            pinnedKeys = pinnedKeys
        )
    }

    fun triggerFullCampusQuery(
        targetCampus: GdouCampus = queryCampus,
        weekNum: Int = queryWeek,
        dayNum: Int = queryDay,
        s1: Int = queryStartSec,
        s2: Int = queryEndSec
    ) {
        if (!isLoggedIntoJw) {
            onShowMessage("请先在「教务中心」完成登录后查询全校空教室（校外 WebVPN 通常需校园网 / VPN 权限）")
            onGoToWebLogin()
        } else {
            onExecuteQuery(
                targetCampus.label.removeSuffix("校区"),
                weekNum,
                dayNum,
                s1,
                s2,
                ""
            )
        }
    }

    // P-01 / CB-03：外部共同空课/课程详情一键跳转请求优先于默认首查生效。
    LaunchedEffect(launchRequest?.requestId, isLoggedIntoJw) {
        val req = launchRequest ?: return@LaunchedEffect
        when (
            planEmptyRoomLaunchAction(
                launchRequest = req,
                lastAppliedRequestId = lastAppliedLaunchRequestId,
                lastConsumedRequestId = lastConsumedLaunchRequestId,
                isLoggedIntoJw = isLoggedIntoJw
            )
        ) {
            EmptyRoomLaunchAction.NONE -> Unit
            EmptyRoomLaunchAction.PREFILL_ONLY -> {
                lastAppliedLaunchRequestId = req.requestId
                queryCampus = req.campus
                queryWeek = req.weekNumber.coerceIn(1, settings.totalWeeks.coerceAtLeast(1))
                queryDay = req.dayOfWeek.coerceIn(1, 7)
                queryStartSec = req.startSection.coerceIn(1, 12)
                queryEndSec = req.endSection.coerceIn(queryStartSec, 12)
                queryBuilding = req.buildingKeyword
                floorFilter = null
                sizeFilter = RoomSizeFilter.ALL
                roomFilterQuery = ""
            }
            EmptyRoomLaunchAction.PREFILL_AND_QUERY_CONSUME -> {
                lastAppliedLaunchRequestId = req.requestId
                lastConsumedLaunchRequestId = req.requestId
                queryCampus = req.campus
                queryWeek = req.weekNumber.coerceIn(1, settings.totalWeeks.coerceAtLeast(1))
                queryDay = req.dayOfWeek.coerceIn(1, 7)
                queryStartSec = req.startSection.coerceIn(1, 12)
                queryEndSec = req.endSection.coerceIn(queryStartSec, 12)
                queryBuilding = req.buildingKeyword
                floorFilter = null
                sizeFilter = RoomSizeFilter.ALL
                roomFilterQuery = ""
                hasAutoQueriedOnEntry = true
                onLaunchRequestConsumed(req.requestId)
                triggerFullCampusQuery(
                    targetCampus = req.campus,
                    weekNum = queryWeek,
                    dayNum = queryDay,
                    s1 = queryStartSec,
                    s2 = queryEndSec
                )
            }
            EmptyRoomLaunchAction.QUERY_AND_CONSUME_ONLY -> {
                lastConsumedLaunchRequestId = req.requestId
                hasAutoQueriedOnEntry = true
                onLaunchRequestConsumed(req.requestId)
                triggerFullCampusQuery(
                    targetCampus = queryCampus,
                    weekNum = queryWeek,
                    dayNum = queryDay,
                    s1 = queryStartSec,
                    s2 = queryEndSec
                )
            }
        }
    }

    // Automatically run initial query on entry when already logged in;
    // F4：或续作重新认证成功后的同条件查询（retryNonce 递增，且仍遵守单飞/在途互斥）。
    LaunchedEffect(isLoggedIntoJw, retryNonce, isQuerying) {
        if (!shouldAutoRunEmptyRoomQuery(
                isLoggedIntoJw = isLoggedIntoJw,
                isQuerying = isQuerying,
                autoQueriedOnEntry = hasAutoQueriedOnceOrSet(hasAutoQueriedOnEntry),
                hasResults = results != null,
                retryNonce = retryNonce,
                lastHandledRetryNonce = lastHandledRetryNonce
            )
        ) return@LaunchedEffect
        if (retryNonce > 0 && retryNonce != lastHandledRetryNonce) {
            lastHandledRetryNonce = retryNonce
        }
        hasAutoQueriedOnEntry = true
        triggerFullCampusQuery()
    }
    // 会话失效（查询返回 AuthExpired）时立即收起筛选 Sheet，避免与登录弹层叠加；
    // 这是纯呈现层联动，不改变父级 sessionState / queryToken 的既有流转。
    LaunchedEffect(isLoggedIntoJw) {
        if (!isLoggedIntoJw) {
            showFilterSheet = false
            isClosingFilterSheet = false
        }
    }

    val buildingChoices = remember(queryCampus, favBuildings, courseContext) {
        val raw = presetBuildingsForCampus(queryCampus)
        val allChip = raw.first()
        val rest = raw.drop(1).sortedWith(
            compareByDescending<Pair<String, String>> { (_, label) -> label in favBuildings }
                .thenByDescending { (_, label) -> courseContext?.building == label }
        )
        listOf(allChip) + rest
    }

    val primeStudyCount = remember(results) {
        results?.count { isPrimeSelfStudyClassroom(it) } ?: 0
    }
    val totalVenueCount = results?.size ?: 0

    val categoryFilteredRooms = remember(results, onlySelfStudy) {
        val raw = results ?: return@remember null
        if (!onlySelfStudy) raw else raw.filter { isPrimeSelfStudyClassroom(it) }
    }

    val sizeFilteredRooms = remember(categoryFilteredRooms, sizeFilter) {
        val base = categoryFilteredRooms ?: return@remember null
        when (sizeFilter) {
            RoomSizeFilter.ALL -> base
            RoomSizeFilter.SMALL -> base.filter { r ->
                val seats = r.seats.toIntOrNull()
                seats != null && seats in 1..60
            }
            RoomSizeFilter.LARGE -> base.filter { r ->
                val seats = r.seats.toIntOrNull()
                seats != null && seats >= 100
            }
        }
    }

    val buildingCounts = remember(sizeFilteredRooms, buildingChoices) {
        val list = sizeFilteredRooms ?: return@remember emptyMap<String, Int>()
        buildingChoices.associate { (kw, _) ->
            val cnt = if (kw.isEmpty()) list.size else list.count {
                it.building.contains(kw, ignoreCase = true) || it.roomName.contains(kw, ignoreCase = true)
            }
            kw to cnt
        }
    }

    val buildingOnlyRooms = remember(sizeFilteredRooms, queryBuilding) {
        val base = sizeFilteredRooms ?: return@remember null
        val bKw = queryBuilding.trim()
        if (bKw.isEmpty()) base else base.filter {
            it.building.contains(bKw, ignoreCase = true) || it.roomName.contains(bKw, ignoreCase = true)
        }
    }

    val availableFloorBuckets = remember(buildingOnlyRooms, queryBuilding) {
        if (queryBuilding.isBlank() || buildingOnlyRooms.isNullOrEmpty()) {
            emptyList()
        } else {
            buildingOnlyRooms.mapNotNull { r ->
                floorBucket(GdouTimeRules.extractRoomFloor(r.roomName, r.building))
            }.distinct().sorted()
        }
    }

    val filteredRooms = remember(buildingOnlyRooms, floorFilter, roomFilterQuery) {
        val base = buildingOnlyRooms ?: return@remember null
        val byFloor = if (floorFilter == null) base else base.filter { r ->
            floorBucket(GdouTimeRules.extractRoomFloor(r.roomName, r.building)) == floorFilter
        }
        val q = roomFilterQuery.trim()
        if (q.isEmpty()) byFloor else byFloor.filter {
            it.roomName.contains(q, ignoreCase = true) ||
                it.building.contains(q, ignoreCase = true) ||
                it.roomType.contains(q, ignoreCase = true)
        }
    }

    val groupedRooms = remember(filteredRooms, queryCampus, favBuildings, courseContext) {
        val contextBuilding = courseContext?.building
        filteredRooms
            ?.groupBy { it.building.ifBlank { "综合教学区" } }
            ?.entries
            ?.sortedWith(
                compareByDescending<Map.Entry<String, List<EmptyClassroomItem>>> { it.key in favBuildings }
                    .thenByDescending { contextBuilding != null && it.key == contextBuilding }
                    .thenBy { buildingPriorityIndex(queryCampus, it.key) }
                    .thenByDescending { it.value.size }
            )
            ?.map { (bName, list) ->
                bName to list.sortedWith(
                    compareByDescending<EmptyClassroomItem> {
                        isRoomFavorited(settings.favoriteClassrooms, queryCampus, bName, it.roomName)
                    }.thenBy { naturalRoomSortKey(it.roomName) }
                )
            }
            .orEmpty()
    }

    // Same-floor siblings when a searched room is currently occupied
    val occupiedSearchSiblings = remember(roomFilterQuery, filteredRooms, sizeFilteredRooms, queryBuilding) {
        val q = roomFilterQuery.trim()
        if (q.isEmpty() || !filteredRooms.isNullOrEmpty()) return@remember null
        val inferredFloor = GdouTimeRules.extractRoomFloor(q, queryBuilding)
        val pool = buildingOnlyRooms ?: sizeFilteredRooms ?: return@remember null
        val sameFloor = if (inferredFloor != null) {
            pool.filter { GdouTimeRules.extractRoomFloor(it.roomName, it.building) == inferredFloor }
        } else {
            emptyList()
        }
        inferredFloor to sameFloor.sortedBy { naturalRoomSortKey(it.roomName) }.take(6)
    }

    // Current query time span badge label
    val currentSlotClockLabel = remember(queryCampus, queryStartSec, queryEndSec, queryBuilding) {
        val sampleLoc = if (queryBuilding.isNotBlank()) "${queryBuilding}楼" else ""
        val resolved = GdouTimeRules.resolveCourseTime(
            CourseItem(
                name = "",
                location = sampleLoc,
                dayOfWeek = queryDay,
                startSection = queryStartSec,
                endSection = queryEndSec,
                weeks = listOf(queryWeek)
            ),
            queryCampus
        )
        "${resolved.startTime}-${resolved.endTime}"
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!isLoggedIntoJw) {
            item {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HaiyuEditorial.CardRadius))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "去登录教务",
                            onClick = onGoToWebLogin
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "尚未登录广海教务会话",
                                    style = HaiyuEditorial.SectionTitle.copy(fontSize = 17.sp, lineHeight = 23.sp),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "点此切回「教务登录与同步」完成一次登录后，即可跨校区实时查询湖光、海滨、阳江全楼栋空教室。" +
                                        "校外 WebVPN 通常需账号已开通校园网 / VPN 权限，不是密码问题；" +
                                        "未开通也能在教务页免登录导入同班分享码，或回校连校园网用「校园网直连」。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Coastal Editorial masthead + editorial toolbar：serif 刊名（眉题潮汐线 +「此刻」纸标签）、
        // 细线摘要行与实心主 CTA 不再塞进同一张大圆角色块卡；首屏先给出页面标题与当前查询条件。
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                    // 日期/校区胶囊不再出现在顶部：全部筛选收进底部 Sheet，主页面只保留
                    // “空教室查询 + 此刻”标题行与下面这条摘要行（摘要行同时是 Sheet 的唯一入口）。
                    val summaryBuildingLabel = buildingChoices.firstOrNull { it.first == queryBuilding }?.second ?: queryBuilding
                    val summarySlotLabel = slotPresets.firstOrNull {
                        it.startSection == queryStartSec && it.endSection == queryEndSec
                    }?.label ?: "${queryStartSec}-${queryEndSec}节"
                    // 保持纯函数 emptyRoomFilterSummary(...) 与既有顺序契约；摘要行 UI 按两行语义呈现，避免折行悬空点号。
                    val summaryCampusShort = queryCampus.label.removeSuffix("校区")
                    val summaryDayLabel = GdouTimeRules.dayOfWeekLabel(queryDay)
                    val summaryFloorText = floorFilter?.let { floorLabel(it) }
                    val summaryPrimaryLine = "$summaryCampusShort · 第${queryWeek}周 $summaryDayLabel · $summarySlotLabel"
                    val summaryBuildingWithFloor = if (summaryFloorText != null) {
                        "$summaryBuildingLabel $summaryFloorText"
                    } else {
                        summaryBuildingLabel
                    }
                    val summarySecondaryLine = "$summaryBuildingWithFloor · ${if (onlySelfStudy) "仅自习教室" else "自习+专业室"} · ${sizeFilter.label}"
                    // Keep helper referenced for exact parity with filter sheet summary contract.
                    val filterSummary = emptyRoomFilterSummary(
                        campusLabel = summaryCampusShort,
                        weekNumber = queryWeek,
                        dayLabel = summaryDayLabel,
                        slotLabel = summarySlotLabel,
                        buildingLabel = summaryBuildingLabel,
                        floorLabel = summaryFloorText,
                        onlySelfStudy = onlySelfStudy,
                        sizeLabel = sizeFilter.label
                    )

                    val alignNowAction: @Composable () -> Unit = {
                        EmptyHeaderPill(
                            text = "此刻",
                            leadingIcon = Icons.Rounded.AccessTime,
                            onClick = {
                                // 「此刻」始终按真实当前时刻重算（即使前台跨天尚未触发 ON_RESUME），并同步 today 状态。
                                val nowDate = LocalDate.now()
                                val nowSlot = inferSmartSlotPair(queryCampus, LocalTime.now())
                                val nowDay = nowDate.dayOfWeek.value
                                val nowWeek = GdouTimeRules.calculateCurrentWeek(
                                    settings.semesterStartDate,
                                    settings.totalWeeks,
                                    nowDate
                                )
                                if (nowDate != today) today = nowDate
                                queryWeek = nowWeek
                                queryDay = nowDay
                                queryStartSec = nowSlot.first
                                queryEndSec = nowSlot.second
                                onShowMessage("已对齐第${nowWeek}周 · ${GdouTimeRules.dayOfWeekLabel(nowDay)} ${nowSlot.first}-${nowSlot.second}节")
                                if (showFilterSheet) closeFilterSheet()
                                if (isLoggedIntoJw) {
                                    triggerFullCampusQuery(queryCampus, nowWeek, nowDay, nowSlot.first, nowSlot.second)
                                }
                            }
                        )
                    }

                    if (showHeader) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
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
                                        text = "海屿空间 · 校园",
                                        style = HaiyuEditorial.Wordmark,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "空教室查询",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.semantics { heading() }
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            alignNowAction()
                        }
                    }

                    // 摘要行常驻（加载 / 失败 / 有结果）：两行语义化摘要消除折行悬空 `·`。
                    EmptyFilterSummaryRow(
                        primarySummary = summaryPrimaryLine,
                        secondarySummary = summarySecondaryLine,
                        trailingAction = if (showHeader) null else alignNowAction,
                        onClick = {
                            // 先收起键盘再弹 Sheet，避免搜索框焦点让 IME 留在 Sheet 下方挤压面板。
                            focusManager.clearFocus()
                            showFilterSheet = true
                        },
                        modifier = Modifier.semantics { contentDescription = "当前筛选：$filterSummary" }
                    )

                    // EA-06：首次查询期间（results == null && isQuerying），主按钮退回安静暖纸描边 + 纯文案
                    // 「正在查询…」，只保留下方状态卡里唯一一处进度转圈，彻底消除双 spinner 竞争。
                    val hasResultSnapshot = results != null
                    val cs = MaterialTheme.colorScheme
                    val isInitialQuerying = !hasResultSnapshot && isQuerying
                    val queryCtaColors = when {
                        isInitialQuerying -> ButtonDefaults.buttonColors(
                            containerColor = cs.surfaceContainerHigh,
                            contentColor = cs.onSurfaceVariant,
                            disabledContainerColor = cs.surfaceContainerHigh,
                            disabledContentColor = cs.onSurfaceVariant
                        )
                        hasResultSnapshot -> ButtonDefaults.buttonColors(
                            containerColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                            disabledContainerColor = cs.primaryContainer.copy(alpha = 0.72f),
                            disabledContentColor = cs.onPrimaryContainer
                        )
                        else -> ButtonDefaults.buttonColors()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                triggerFullCampusQuery()
                            },
                            enabled = !isQuerying,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            border = if (isInitialQuerying) {
                                BorderStroke(HaiyuEditorial.Hairline, cs.outlineVariant.copy(alpha = 0.72f))
                            } else {
                                null
                            },
                            colors = queryCtaColors,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = when {
                                    isInitialQuerying -> "正在查询…"
                                    isQuerying -> "正在刷新…"
                                    results == null -> "立即查询空闲教室"
                                    else -> "刷新当前时段空教室"
                                },
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenOriginalWeb,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = cs.onSurfaceVariant
                            ),
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                cs.outlineVariant.copy(alpha = 0.65f)
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("原网页", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
            }
        }

        // Favourite classrooms quick pick (shows whenever the current campus has bookmarked rooms).
        if (favRooms.isNotEmpty() && isLoggedIntoJw) {
            item {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "常去教室",
                                style = HaiyuEditorial.SectionTitle.copy(fontSize = 16.sp, lineHeight = 22.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "点按查看今日空课表",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.Top
                        ) {
                            favRooms.forEach { fav ->
                                val favBadge = listOf(
                                    fav.building.removeSuffix("楼").takeIf { it.isNotBlank() },
                                    seatBadgeText(fav.seats)
                                ).filterNotNull().joinToString(" · ").ifBlank { null }
                                EmptyChip(
                                    label = fav.roomName,
                                    badge = favBadge,
                                    selected = null,
                                    tone = EmptyChipTone.ACTION,
                                    onClick = {
                                        onInspectRoomDay(
                                            queryCampus,
                                            queryWeek,
                                            queryDay,
                                            fav.building,
                                            fav.roomName,
                                            fav.seats,
                                            fav.roomType
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Persistent pre-result states. The pane auto-queries once on entry for a logged-in user, so:
        //   isQuerying (or the auto-query has not fired yet) -> loading card + skeleton
        //   auto-query already fired, no results, not querying   -> persistent inline error card + retry
        // `hasAutoQueriedOnEntry` is local UI state only; it never touches the parent's queryToken gate.
        if (results == null && isLoggedIntoJw) {
            item {
                if (isQuerying || !hasAutoQueriedOnEntry) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        EditorialCard(
                            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "正在查询「${queryCampus.label}」空教室…",
                                        style = HaiyuEditorial.SectionTitle.copy(fontSize = 17.sp, lineHeight = 23.sp),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = "正在从教务处拉取 第${queryWeek}周 ${GdouTimeRules.dayOfWeekLabel(queryDay)} ${queryStartSec}-${queryEndSec}节（$currentSlotClockLabel）的空闲教室，通常只需几秒。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                        EmptyLoadingSkeleton()
                        EmptyLoadingSkeleton()
                    }
                } else {
                    val failureReason = queryError?.trim().orEmpty()
                    EmptyStateCard(
                        title = "没查到空教室",
                        message = if (failureReason.isNotEmpty()) {
                            "本次查询没有成功：$failureReason\n可点下方重试；若仍失败，请到「教务同步」确认登录状态。"
                        } else {
                            "首次查询没有返回结果，可能是网络波动、教务会话过期或接口暂时繁忙。\n可点下方重试；若仍失败，请到「教务同步」确认登录状态。"
                        }
                    ) {
                        Button(
                            onClick = { triggerFullCampusQuery() },
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("重试查询", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onGoToWebLogin,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Text("重新登录教务", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (filteredRooms != null) {
            val refreshError = queryError?.trim().orEmpty()
            // Refreshing indicator: old results stay on screen while the new query is in flight; a
            // slim indeterminate bar + wording makes clear the visible list is the previous snapshot.
            if (isQuerying) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        border = BorderStroke(
                            HaiyuEditorial.Hairline,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "正在刷新当前时段，下方暂为上一次查询结果",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            // Persistent refresh-failure banner: only possible when the caller wires `queryError`.
            // Old results stay visible; retry reuses the same onExecuteQuery path (queryToken intact).
            if (!isQuerying && refreshError.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "刷新失败，下方为上一次查询结果",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = refreshError,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(onClick = { triggerFullCampusQuery() }) {
                                Text(
                                    text = "重试",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            // Course-Flow Nearby Strip (zero location permission, purely from the user's own timetable).
            if (courseContext != null) {
                val contextBuildingKey = courseContext.building.removeSuffix("楼")
                val sameBuildingCount = sizeFilteredRooms?.count {
                    it.building.contains(contextBuildingKey, ignoreCase = true) ||
                        it.roomName.contains(contextBuildingKey, ignoreCase = true)
                } ?: 0
                if (sameBuildingCount > 0) {
                    item {
                        EditorialCard(
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Icon(
                                        imageVector = Icons.Rounded.NearMe,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = courseContext.hintText,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "本时段该楼 $sameBuildingCount 间空闲 · 点下方直达",
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            queryBuilding = contextBuildingKey
                                            floorFilter = null
                                        },
                                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(
                                            text = "看${courseContext.building}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    val cFloor = floorBucket(courseContext.floor)
                                    if (cFloor != null) {
                                        OutlinedButton(
                                            onClick = {
                                                queryBuilding = contextBuildingKey
                                                floorFilter = cFloor
                                            },
                                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(
                                                text = floorLabel(cFloor),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The collapsed summary row above already spells out campus / week / slot / building /
                    // category / size, so the result header only adds what is NOT in that summary:
                    // the live search needle (also visible in the search field) and the resulting 栋数.
                    val resultMeta = buildList {
                        if (roomFilterQuery.isNotBlank()) add("搜索「${roomFilterQuery.trim()}」")
                        add("${groupedRooms.size} 栋楼")
                    }.joinToString(" · ")

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "查询结果",
                            style = HaiyuEditorial.Overline,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccessTime,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = currentSlotClockLabel,
                                    style = EmptyTabularStyle,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            EditorialAnimatedNumber(
                                text = "${filteredRooms.size}",
                                style = HaiyuEditorial.DisplayNumber.copy(
                                    fontSize = 38.sp,
                                    lineHeight = 44.sp,
                                    letterSpacing = (-0.6).sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Normal,
                                fontSize = 38.sp
                            )
                            Text(
                                text = "间空教室",
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 7.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = resultMeta,
                            style = MaterialTheme.typography.labelSmall,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (filteredRooms.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "点教室看时间轴或收藏 · 星标常去 · 箭头同楼层 · 点数容量",
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            )
                        }
                    }

                    if (totalVenueCount > 0) {
                        // 类别 / 座数 / 楼层的筛选控件已全部移入底部筛选 Sheet；搜索框常驻结果头部，
                        // 继续按房号/楼栋/类型即时过滤当前结果，不触发新的教务查询。
                        OutlinedTextField(
                            value = roomFilterQuery,
                            onValueChange = { roomFilterQuery = it },
                            placeholder = {
                                Text(
                                    text = "按房号/楼栋/类型筛选，如 505",
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = if (roomFilterQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { roomFilterQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "清空搜索",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                cursorColor = MaterialTheme.colorScheme.primary,
                                focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (filteredRooms.isEmpty()) {
                item {
                    val queryText = roomFilterQuery.trim()
                    val hasRoomSearch = queryText.isNotEmpty()
                    val venueIsEmpty = totalVenueCount == 0
                    val title = when {
                        hasRoomSearch && venueIsEmpty -> "「$queryText」当前时段暂无空闲"
                        hasRoomSearch -> "当前筛选下没有「$queryText」这间空教室"
                        venueIsEmpty -> "该时段未查询到空闲教室"
                        else -> "当前筛选条件下暂无空教室"
                    }
                    val message = when {
                        venueIsEmpty && hasRoomSearch -> "该时段全校都没有空闲教室，可能正处于上课高峰。可换一个节次、星期或校区再刷新。"
                        venueIsEmpty -> "可能正处于上课高峰，这个时段整片校区都没有空教室。可以切换到相邻节次，或换一天再刷新。"
                        hasRoomSearch -> "可能这间教室此刻刚好有课。可反查它今天 1-10 节的空闲时间轴，或清除搜索查看其他空教室。"
                        else -> "没有同时满足当前类别、座数、楼栋、楼层与搜索条件的空教室，可以点下方按钮放宽，或点上方「修改筛选」调整。"
                    }
                    EmptyStateCard(
                        title = title,
                        message = message
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (hasRoomSearch && isLoggedIntoJw) {
                                Button(
                                    onClick = {
                                        onInspectRoomDay(
                                            queryCampus,
                                            queryWeek,
                                            queryDay,
                                            queryBuilding.takeIf { it.isNotBlank() }?.let { kw ->
                                                buildingChoices.firstOrNull { it.first == kw }?.second ?: kw
                                            }.orEmpty(),
                                            queryText,
                                            "",
                                            ""
                                        )
                                    },
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("查「$queryText」今日全天哪几节空", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!venueIsEmpty && onlySelfStudy) {
                                OutlinedButton(
                                    onClick = { onlySelfStudy = false },
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                ) {
                                    Text("切到「自习+专业室」($totalVenueCount 间)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!venueIsEmpty && sizeFilter != RoomSizeFilter.ALL) {
                                OutlinedButton(
                                    onClick = { sizeFilter = RoomSizeFilter.ALL },
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                ) {
                                    Text("不限座", fontSize = 12.sp)
                                }
                            }
                            if (!venueIsEmpty && floorFilter != null) {
                                OutlinedButton(
                                    onClick = { floorFilter = null },
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                ) {
                                    Text("全部楼层", fontSize = 12.sp)
                                }
                            }
                            if (!venueIsEmpty && queryBuilding.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        queryBuilding = ""
                                        floorFilter = null
                                    },
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                ) {
                                    Text("全部楼栋", fontSize = 12.sp)
                                }
                            }
                            if (hasRoomSearch) {
                                OutlinedButton(
                                    onClick = { roomFilterQuery = "" },
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                                ) {
                                    Text("清除搜索", fontSize = 12.sp)
                                }
                            }
                        }
                        val siblingFloor = occupiedSearchSiblings?.first
                        val siblings = occupiedSearchSiblings?.second.orEmpty()
                        if (siblingFloor != null && siblings.isNotEmpty()) {
                            EditorialHairline(modifier = Modifier.padding(vertical = 2.dp))
                            Text(
                                text = "同 ${floorLabel(siblingFloor)} 空房平替推荐",
                                style = HaiyuEditorial.SectionTitle.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.Top
                            ) {
                                siblings.forEach { sib ->
                                    EmptyChip(
                                        label = sib.roomName,
                                        badge = seatBadgeText(sib.seats),
                                        selected = null,
                                        tone = EmptyChipTone.ACTION,
                                        onClick = {
                                            onInspectRoomDay(
                                                queryCampus,
                                                queryWeek,
                                                queryDay,
                                                sib.building,
                                                sib.roomName,
                                                sib.seats,
                                                sib.roomType
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val useSmartCollapse = queryBuilding.isBlank() &&
                    roomFilterQuery.isBlank() &&
                    !showAllBuildings &&
                    groupedRooms.size > 6

                groupedRooms.forEachIndexed { idx, (buildingName, rooms) ->
                    val isFavBuilding = buildingName in favBuildings
                    val isCourseBuilding = courseContext?.building == buildingName
                    val defaultExpanded = !useSmartCollapse || isFavBuilding || isCourseBuilding || idx < 4
                    val isExpanded = if (defaultExpanded) {
                        buildingName !in collapsedPinnedBuildings
                    } else {
                        buildingName in expandedExtraBuildings
                    }
                    val targetFloor = if (isCourseBuilding) floorBucket(courseContext?.floor) else null

                    item(key = "building_$buildingName") {
                        EditorialCard(
                            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = if (isExpanded) "收起教室列表" else "展开教室列表"
                                        ) {
                                            if (defaultExpanded) {
                                                collapsedPinnedBuildings = if (buildingName in collapsedPinnedBuildings) {
                                                    collapsedPinnedBuildings - buildingName
                                                } else {
                                                    collapsedPinnedBuildings + buildingName
                                                }
                                            } else {
                                                expandedExtraBuildings = if (buildingName in expandedExtraBuildings) {
                                                    expandedExtraBuildings - buildingName
                                                } else {
                                                    expandedExtraBuildings + buildingName
                                                }
                                            }
                                        },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                // 触控修正：楼栋收藏星原 44dp 命中盒改为 48dp（图标仍 20dp）；
                                                // 外层楼栋行本身已 heightIn(min = 48.dp)，行高不变。
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable(role = Role.Button) {
                                                    onToggleFavoriteBuilding(queryCampus, buildingName)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isFavBuilding) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = if (isFavBuilding) "取消置顶常去楼栋" else "置顶常去楼栋",
                                                tint = if (isFavBuilding) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text(
                                            text = buildingName,
                                            style = HaiyuEditorial.SectionTitle.copy(fontSize = 18.sp, lineHeight = 24.sp),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isCourseBuilding) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(
                                                    HaiyuEditorial.Hairline,
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                                                )
                                            ) {
                                                Text(
                                                    text = "课表同楼",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.secondary,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = buildAnnotatedString {
                                                withStyle(
                                                    SpanStyle(
                                                        fontFamily = FontFamily.Serif,
                                                        fontSize = 21.sp,
                                                        fontWeight = FontWeight.Normal,
                                                        fontFeatureSettings = "tnum"
                                                    )
                                                ) {
                                                    append("${rooms.size}")
                                                }
                                                withStyle(
                                                    SpanStyle(
                                                        fontFamily = FontFamily.SansSerif,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                ) {
                                                    append(" 间")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontSize = 21.sp,
                                                lineHeight = 24.sp
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (isExpanded) "收起教室列表" else "展开教室列表",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (isExpanded) {
                                    val priorityRooms = rooms.filter { room ->
                                        val isFav = isRoomFavorited(settings.favoriteClassrooms, queryCampus, buildingName, room.roomName)
                                        val isSame = targetFloor != null &&
                                            floorBucket(GdouTimeRules.extractRoomFloor(room.roomName, buildingName)) == targetFloor
                                        isFav || isSame
                                    }
                                    val otherRooms = if (priorityRooms.isNotEmpty() && priorityRooms.size < rooms.size) {
                                        rooms.filterNot { it in priorityRooms }
                                    } else {
                                        emptyList()
                                    }
                                    if (otherRooms.isNotEmpty()) {
                                        Text(
                                            text = "常去 / 同楼层",
                                            style = HaiyuEditorial.Overline.copy(letterSpacing = 0.8.sp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                            modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.Top,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            priorityRooms.forEach { room ->
                                                val shortRoomName = room.roomName
                                                    .removePrefix(buildingName)
                                                    .removePrefix(buildingName.removeSuffix("楼"))
                                                    .trimStart('-', '—', ' ')
                                                    .ifBlank { room.roomName }
                                                val isFavRoom = isRoomFavorited(settings.favoriteClassrooms, queryCampus, buildingName, room.roomName)
                                                val isSameFloorAsClass = targetFloor != null &&
                                                    floorBucket(GdouTimeRules.extractRoomFloor(room.roomName, buildingName)) == targetFloor
                                                EmptyRoomCell(
                                                    roomName = shortRoomName,
                                                    seatsBadge = seatBadgeText(room.seats),
                                                    seatCount = room.seats.trim().toIntOrNull(),
                                                    isFavorite = isFavRoom,
                                                    isSameFloor = isSameFloorAsClass,
                                                    onClick = {
                                                        onInspectRoomDay(
                                                            queryCampus,
                                                            queryWeek,
                                                            queryDay,
                                                            buildingName,
                                                            room.roomName,
                                                            room.seats,
                                                            room.roomType
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                        Text(
                                            text = "其他教室",
                                            style = HaiyuEditorial.Overline.copy(letterSpacing = 0.8.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                                            modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                                        )
                                    }
                                    val mainRooms = if (otherRooms.isNotEmpty()) otherRooms else rooms
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.Top,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        mainRooms.forEach { room ->
                                            val shortRoomName = room.roomName
                                                .removePrefix(buildingName)
                                                .removePrefix(buildingName.removeSuffix("楼"))
                                                .trimStart('-', '—', ' ')
                                                .ifBlank { room.roomName }
                                            val isFavRoom = isRoomFavorited(settings.favoriteClassrooms, queryCampus, buildingName, room.roomName)
                                            val isSameFloorAsClass = targetFloor != null &&
                                                floorBucket(GdouTimeRules.extractRoomFloor(room.roomName, buildingName)) == targetFloor
                                            EmptyRoomCell(
                                                roomName = shortRoomName,
                                                seatsBadge = seatBadgeText(room.seats),
                                                seatCount = room.seats.trim().toIntOrNull(),
                                                isFavorite = isFavRoom,
                                                isSameFloor = isSameFloorAsClass,
                                                onClick = {
                                                    onInspectRoomDay(
                                                        queryCampus,
                                                        queryWeek,
                                                        queryDay,
                                                        buildingName,
                                                        room.roomName,
                                                        room.seats,
                                                        room.roomType
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (useSmartCollapse) {
                    item {
                        OutlinedButton(
                            onClick = { showAllBuildings = true },
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("一键展开全部 ${groupedRooms.size} 栋楼教室列表", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    // ===== 筛选底部 Sheet（方案 A）=============================================================
    // 全部筛选组（校区/周次/星期/节次/楼栋/类别/座数/楼层）与主页面共用本函数顶部同一份状态，
    // 不存在第二份筛选状态源。语义与原内联展开完全一致：
    // - 切换校区 / 周次 / 星期 / 节次：立即触发原有 triggerFullCampusQuery()（仅登录态）；
    // - 楼栋 / 类别 / 座数 / 楼层：只做本地即时过滤，不额外请求教务；
    // - 底部粘性 CTA 只负责收起 Sheet，回到始终可见的结果计数与首组楼栋（不重置筛选）。
    if (showFilterSheet) {
        val sheetCs = MaterialTheme.colorScheme
        val isNonDefaultFilter = queryCampus != defaults.campus ||
            queryWeek != defaults.week ||
            queryDay != defaults.dayOfWeek ||
            queryStartSec != initialSlot.first ||
            queryEndSec != initialSlot.second ||
            queryBuilding.isNotBlank() ||
            !onlySelfStudy ||
            sizeFilter != RoomSizeFilter.ALL ||
            floorFilter != null
        val otherBuildingCount = remember(sizeFilteredRooms, buildingChoices) {
            val presetKeywords = buildingChoices.drop(1).map { it.first }
            sizeFilteredRooms?.count { r ->
                presetKeywords.none { kw ->
                    r.building.contains(kw, ignoreCase = true) || r.roomName.contains(kw, ignoreCase = true)
                }
            } ?: 0
        }
        ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
            onDismissRequest = { closeFilterSheet() },
            sheetState = filterSheetState,
            shape = EditorialSheetShape,
            dragHandle = { EditorialDragHandle() },
            containerColor = sheetCs.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
                    .navigationBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // EA-09：统一 EditorialSheetHeader；右侧偏离默认时展示「重置筛选」，否则展示当前间数。
                    EditorialSheetHeader(
                        overline = "空教室筛选",
                        title = "筛选空教室",
                        trailing = {
                            if (isNonDefaultFilter) {
                                TextButton(
                                    onClick = {
                                        val needRequery = queryCampus != defaults.campus ||
                                            queryWeek != defaults.week ||
                                            queryDay != defaults.dayOfWeek ||
                                            queryStartSec != initialSlot.first ||
                                            queryEndSec != initialSlot.second
                                        queryCampus = defaults.campus
                                        queryWeek = defaults.week
                                        queryDay = defaults.dayOfWeek
                                        queryStartSec = initialSlot.first
                                        queryEndSec = initialSlot.second
                                        queryBuilding = ""
                                        onlySelfStudy = true
                                        sizeFilter = RoomSizeFilter.ALL
                                        floorFilter = null
                                        if (needRequery && isLoggedIntoJw) {
                                            triggerFullCampusQuery(
                                                targetCampus = defaults.campus,
                                                weekNum = defaults.week,
                                                dayNum = defaults.dayOfWeek,
                                                s1 = initialSlot.first,
                                                s2 = initialSlot.second
                                            )
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        text = "重置筛选",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = sheetCs.primary
                                    )
                                }
                            } else {
                                EditorialInsetPill(
                                    containerColor = sheetCs.surfaceContainerLow,
                                    contentColor = sheetCs.onSurfaceVariant
                                ) {
                                    Text(
                                        text = if (filteredRooms != null) "当前 ${filteredRooms.size} 间" else "待查询",
                                        style = EmptyTabularStyle,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    )
                    Text(
                        text = when {
                            isQuerying -> "正在从教务系统拉取该时段的空教室，请稍候… 切换校区/周次/星期/节次会重新查询，其余筛选即时生效。"
                            results == null -> "切换校区/周次/星期/节次会重新查询，其余筛选即时生效；选好节次与楼栋后点下方「立即查询」即可查看空教室。"
                            else -> "切换校区/周次/星期/节次会重新查询；楼栋、类别、座数、楼层即时生效。楼栋旁数字为当前空房数。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = sheetCs.onSurfaceVariant,
                        lineHeight = 16.sp
                    )

                    // ---- 校区 / 周次 / 星期 ----
                    EmptyFilterSectionLabel(text = "校区与日期")
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().selectableGroup()
                    ) {
                        GdouCampus.entries.forEach { cp ->
                            val sel = queryCampus == cp
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                shape = EmptyChipShape,
                                border = BorderStroke(
                                    HaiyuEditorial.Hairline,
                                    if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = EmptyChipTouchHeight)
                                    .clip(EmptyChipShape)
                                    .selectable(selected = sel, role = Role.RadioButton) {
                                        val changed = queryCampus != cp
                                        queryCampus = cp
                                        queryBuilding = ""
                                        floorFilter = null
                                        if (changed && isLoggedIntoJw) {
                                            triggerFullCampusQuery(targetCampus = cp)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (sel) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = cp.label.removeSuffix("校区"),
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // 周次步进器独立成行：1.3x 字号下不再与三个校区胶囊挤同一行，避免硬裁。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "周次",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = EmptyChipShape,
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                            ),
                            modifier = Modifier.heightIn(min = EmptyChipTouchHeight)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 48.dp)
                                        .heightIn(min = 48.dp)
                                        .clip(EmptyChipShape)
                                        .semantics { contentDescription = "上一周" }
                                        .clickable(
                                            enabled = queryWeek > 1,
                                            role = Role.Button,
                                            onClickLabel = "上一周"
                                        ) {
                                            if (queryWeek > 1) {
                                                val nextW = queryWeek - 1
                                                queryWeek = nextW
                                                if (isLoggedIntoJw) {
                                                    triggerFullCampusQuery(weekNum = nextW)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "−",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (queryWeek > 1) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        },
                                        modifier = Modifier.clearAndSetSemantics {}
                                    )
                                }
                                Text(
                                    text = "第${queryWeek}周",
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 48.dp)
                                        .heightIn(min = 48.dp)
                                        .clip(EmptyChipShape)
                                        .semantics { contentDescription = "下一周" }
                                        .clickable(
                                            enabled = queryWeek < settings.totalWeeks,
                                            role = Role.Button,
                                            onClickLabel = "下一周"
                                        ) {
                                            if (queryWeek < settings.totalWeeks) {
                                                val nextW = queryWeek + 1
                                                queryWeek = nextW
                                                if (isLoggedIntoJw) {
                                                    triggerFullCampusQuery(weekNum = nextW)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (queryWeek < settings.totalWeeks) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        },
                                        modifier = Modifier.clearAndSetSemantics {}
                                    )
                                }
                            }
                        }
                        Text(
                            text = "共 ${settings.totalWeeks} 周",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // 星期 Mon..Sun
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().selectableGroup()
                    ) {
                        for (d in 1..7) {
                            val sel = queryDay == d
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                shape = EmptyChipShape,
                                border = BorderStroke(
                                    HaiyuEditorial.Hairline,
                                    if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = EmptyChipTouchHeight)
                                    .clip(EmptyChipShape)
                                    .selectable(selected = sel, role = Role.RadioButton) {
                                        val changed = queryDay != d
                                        queryDay = d
                                        if (changed && isLoggedIntoJw) {
                                            triggerFullCampusQuery(dayNum = d)
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 42.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = GdouTimeRules.dayOfWeekLabel(d).removePrefix("周"),
                                        fontSize = 12.5.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center
                                    )
                                    if (sel) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(bottom = 5.dp)
                                                .size(width = 12.dp, height = 2.dp)
                                                .clip(RoundedCornerShape(1.dp))
                                                .background(MaterialTheme.colorScheme.onPrimary)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ---- 节次（含上午连空 1-4 / 下午连空 5-8）----
                    EmptyFilterSectionLabel(text = "上课时段")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        slotPresets.forEach { preset ->
                            val sel = queryStartSec == preset.startSection && queryEndSec == preset.endSection
                            EmptyChip(
                                label = preset.label,
                                selected = sel,
                                onClick = {
                                    val changed = queryStartSec != preset.startSection || queryEndSec != preset.endSection
                                    queryStartSec = preset.startSection
                                    queryEndSec = preset.endSection
                                    if (changed && isLoggedIntoJw) {
                                        triggerFullCampusQuery(s1 = preset.startSection, s2 = preset.endSection)
                                    }
                                }
                            )
                        }
                    }

                    // ---- 楼栋（数字=当前类别/座数下空房数）----
                    EmptyFilterSectionLabel(text = "楼栋")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        buildingChoices.forEach { (kw, label) ->
                            val sel = queryBuilding == kw
                            val count = buildingCounts[kw]
                            val isFav = label in favBuildings
                            val isCourseMatch = courseContext?.building == label
                            val hasZero = results != null && kw.isNotEmpty() && count == 0
                            val contextIcon = when {
                                isFav -> Icons.Rounded.Star
                                isCourseMatch -> Icons.Rounded.NearMe
                                else -> null
                            }
                            EmptyChip(
                                label = label,
                                badge = if (results != null) count?.toString() else null,
                                selected = sel,
                                leadingIcon = contextIcon,
                                leadingIconDescription = when {
                                    isFav -> "常去楼栋"
                                    isCourseMatch -> "课表同楼"
                                    else -> null
                                },
                                leadingIconTint = if (contextIcon != null) MaterialTheme.colorScheme.primary else null,
                                dimmed = hasZero && !sel,
                                onClick = {
                                    if (hasZero && onlySelfStudy) {
                                        onlySelfStudy = false
                                        onShowMessage("该楼栋在当前条件下暂无普通自习教室，已自动切到「自习+专业室」查看全部场地")
                                    }
                                    queryBuilding = kw
                                    floorFilter = null
                                }
                            )
                        }
                    }
                    val hasZeroBuildingUnderSelfStudy = results != null && onlySelfStudy && buildingChoices.any { (kw, _) ->
                        kw.isNotEmpty() && buildingCounts[kw] == 0
                    }
                    if (hasZeroBuildingUnderSelfStudy) {
                        Text(
                            text = "灰显的 0 间楼栋点击后会自动切到「自习+专业室」查看。",
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                    if (results != null && otherBuildingCount > 0) {
                        Text(
                            text = "另有 $otherBuildingCount 间归入其他场地（已计入「全部楼栋」）。",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }

                    // ---- 类别 / 座数 / 楼层（沿用原条件：有结果时才出现）----
                    if (totalVenueCount > 0) {
                        EmptyFilterSectionLabel(text = "教室类别")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.Top
                        ) {
                            EmptyChip(
                                label = "仅自习教室",
                                badge = primeStudyCount.toString(),
                                selected = onlySelfStudy,
                                onClick = { onlySelfStudy = true }
                            )
                            EmptyChip(
                                label = "自习+专业室",
                                badge = totalVenueCount.toString(),
                                selected = !onlySelfStudy,
                                onClick = { onlySelfStudy = false }
                            )
                        }

                        EmptyFilterSectionLabel(text = "座数")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.Top
                        ) {
                            RoomSizeFilter.entries.forEach { sf ->
                                EmptyChip(
                                    label = sf.label,
                                    selected = sizeFilter == sf,
                                    onClick = { sizeFilter = sf }
                                )
                            }
                        }
                        val categoryNote = if (onlySelfStudy) {
                            "当前仅统计普通自习教室（不含专业室/实验室）。"
                        } else {
                            "当前含专业室等全部场地：共 $totalVenueCount 间，其中普通自习教室 $primeStudyCount 间。"
                        }
                        val seatNote = when (sizeFilter) {
                            RoomSizeFilter.ALL -> ""
                            RoomSizeFilter.SMALL -> "「小室 ≤60座」只含已标注座数且不超过 60 的教室；未标注或 61-99 座的教室请选「不限座」查看。"
                            RoomSizeFilter.LARGE -> "「大室 ≥100座」只含已标注座数且不少于 100 的教室；未标注或 61-99 座的教室请选「不限座」查看。"
                        }
                        Text(
                            text = categoryNote + seatNote,
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )

                        // Dynamic floor strip (appears only when a single building has >=2 floors).
                        if (availableFloorBuckets.size >= 2) {
                            EmptyFilterSectionLabel(text = "楼层")
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.Top
                            ) {
                                (listOf<Int?>(null) + availableFloorBuckets).forEach { fl ->
                                    EmptyChip(
                                        label = if (fl == null) "全部楼层" else floorLabel(fl),
                                        selected = floorFilter == fl,
                                        onClick = { floorFilter = fl }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                }
                    // EA-08：滚动区域底缘 18dp 渐隐遮罩，提示下方可继续滚动且不阻挡点击。
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(18.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, sheetCs.background)
                                )
                            )
                    )
                }

                // 粘性底部操作区：始终可见；只收起 Sheet，不再有“整屏都是筛选、看不到结果”的状态。
                // v6：纸底 + 顶部发丝线（不再用带阴影浮起的另一块卡片），主 CTA 深松绿 solid。
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EditorialHairline()
                        if (isQuerying) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = if (results == null) {
                                        "正在查询该时段的空教室…"
                                    } else {
                                        "正在刷新，当前计数暂为上一次结果"
                                    },
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = { closeFilterSheet() },
                            enabled = !isClosingFilterSheet,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = emptyRoomSheetCtaLabel(filteredRooms?.size),
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }

    if (inspectedSchedule != null) {
        ClassroomDayTimelineSheet(
            schedule = inspectedSchedule,
            isLoading = isInspectingRoom,
            isFavorite = isRoomFavorited(
                settings.favoriteClassrooms,
                inspectedSchedule.campus,
                inspectedSchedule.building,
                inspectedSchedule.roomName
            ),
            onToggleFavorite = {
                onToggleFavoriteClassroom(
                    inspectedSchedule.campus,
                    inspectedSchedule.building,
                    inspectedSchedule.roomName,
                    inspectedSchedule.seats,
                    inspectedSchedule.roomType
                )
            },
            onRetry = {
                onInspectRoomDay(
                    inspectedSchedule.campus,
                    inspectedSchedule.weekNumber,
                    inspectedSchedule.dayOfWeek,
                    inspectedSchedule.building,
                    inspectedSchedule.roomName,
                    inspectedSchedule.seats,
                    inspectedSchedule.roomType
                )
            },
            onDismiss = onDismissInspectedRoom
        )
    }
}

private fun hasAutoQueriedOnceOrSet(flag: Boolean): Boolean = flag

/**
 * F4：空教室自动查询/续查判定（纯函数，JVM 可测）。
 * - 重新认证成功（retryNonce 递增且尚未处理）时只续查一次，即便此前自动首查已消费；
 * - 普通进入仅在已登录、结果为空且尚未自动查过时首查；
 * - 未登录或任何查询在途时都不触发，避免并发两次查询。
 */
internal fun shouldAutoRunEmptyRoomQuery(
    isLoggedIntoJw: Boolean,
    isQuerying: Boolean,
    autoQueriedOnEntry: Boolean,
    hasResults: Boolean,
    retryNonce: Int,
    lastHandledRetryNonce: Int
): Boolean {
    if (!isLoggedIntoJw || isQuerying) return false
    if (retryNonce > 0 && retryNonce != lastHandledRetryNonce) return true
    return !hasResults && !autoQueriedOnEntry
}

/**
 * F4：只把「尚未被任何查询承接」的续查请求（非 0）传给面板；已承接的传 0。
 * 这样重登后续查只发生一次，面板切走再回来（remember 重建）也不会重复发起。
 */
internal fun pendingEmptyRoomRetryNonce(requestedNonce: Int, consumedNonce: Int): Int =
    if (requestedNonce > consumedNonce) requestedNonce else 0

// ---- Compose previews (no Robolectric in this module) ----------------------------------------
// These previews are compile-checked with the production composable. They intentionally use the
// 411dp width of the 1080px test device, plus a 1.3x font-scale variant to exercise the wrapping
// paths. They are inert at runtime; `ui-tooling` (debugImplementation) is not declared in
// app/build.gradle.kts, so studio rendering needs Android Studio's bundled tooling.
private val PreviewEmptyClassrooms: List<EmptyClassroomItem> = listOf(
    EmptyClassroomItem(roomName = "101", building = "教学楼", roomType = "普通教室", seats = "111", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "103", building = "教学楼", roomType = "普通教室", seats = "40", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "104", building = "教学楼", roomType = "普通教室", seats = "40", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "203-1", building = "教学楼", roomType = "普通教室", seats = "40", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "A101", building = "实验楼", roomType = "普通教室", seats = "60", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "A203", building = "实验楼", roomType = "普通教室", seats = "120", campus = "海滨校区")
)

@Preview(showBackground = true, widthDp = 411, heightDp = 892, fontScale = 1.0f, name = "查空教室 · 已加载 411dp")
@Composable
private fun EmptyClassroomPaneLoadedPreview() {
    HaiyuTheme(palette = AppThemePalette.HAIYU_MINT, darkModeOption = DarkModeOption.LIGHT) {
        EmptyClassroomPane(
            settings = AppSettings(
                campus = GdouCampus.HAIBIN,
                favoriteClassrooms = listOf("haibin|教学楼|101|111|普通教室")
            ),
            isLoggedIntoJw = true,
            isQuerying = false,
            results = PreviewEmptyClassrooms,
            summary = "",
            onGoToWebLogin = {},
            onExecuteQuery = { _, _, _, _, _, _ -> },
            onOpenOriginalWeb = {},
            onShowMessage = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 411, heightDp = 892, fontScale = 1.3f, name = "查空教室 · 放大字号 1.3x")
@Composable
private fun EmptyClassroomPaneLargeFontPreview() {
    HaiyuTheme(palette = AppThemePalette.HAIYU_MINT, darkModeOption = DarkModeOption.LIGHT) {
        EmptyClassroomPane(
            settings = AppSettings(campus = GdouCampus.HAIBIN),
            isLoggedIntoJw = true,
            isQuerying = false,
            results = PreviewEmptyClassrooms,
            summary = "",
            onGoToWebLogin = {},
            onExecuteQuery = { _, _, _, _, _, _ -> },
            onOpenOriginalWeb = {},
            onShowMessage = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 411, heightDp = 892, fontScale = 1.0f, name = "查空教室 · 首次加载")
@Composable
private fun EmptyClassroomPaneLoadingPreview() {
    HaiyuTheme(palette = AppThemePalette.HAIYU_MINT, darkModeOption = DarkModeOption.LIGHT) {
        EmptyClassroomPane(
            settings = AppSettings(campus = GdouCampus.HAIBIN),
            isLoggedIntoJw = true,
            isQuerying = true,
            results = null,
            summary = "",
            onGoToWebLogin = {},
            onExecuteQuery = { _, _, _, _, _, _ -> },
            onOpenOriginalWeb = {},
            onShowMessage = {}
        )
    }
}
