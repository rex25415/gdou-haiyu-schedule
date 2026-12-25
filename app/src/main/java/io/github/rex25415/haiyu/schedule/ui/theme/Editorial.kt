package io.github.rex25415.haiyu.schedule.ui.theme

import android.annotation.SuppressLint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * v6 Coastal Editorial（海岸编辑）设计系统的共享 token 与基础组件。
 *
 * 这里的所有命名都是跨 pod 的稳定契约（`HaiyuEditorial`、`HaiyuTideMark`、
 * `EditorialOverline`、`EditorialPageTitleBlock`、`EditorialCard`、`EditorialHairline`），
 * 设置 / 学业 / 教务 / 空教室等页面统一从这里取间距、字号和细线卡片语法。
 * 颜色一律来自 [MaterialTheme.colorScheme]，不写死品牌色，因此六套调色板与深浅模式
 * 自动生效；唯一硬编码的只有版面尺度（dp/sp）。
 */
object HaiyuEditorial {
    /** 页面左右留白。 */
    val PageHorizontal: Dp = 20.dp

    /** 页头起始顶部内边距（状态栏 inset 由外层 Scaffold 处理）。 */
    val PageTop: Dp = 6.dp

    /** 主要区块之间的纵向呼吸。 */
    val SectionGap: Dp = 20.dp

    /** 编辑感细线卡片圆角（与 [HaiyuShapes] 的 large 对齐）。 */
    val CardRadius: Dp = 18.dp

    /** 小控件圆角（与 [HaiyuShapes] 的 small 对齐）。 */
    val SmallRadius: Dp = 10.dp

    /** 胶囊 / 药丸的完全圆角。 */
    val PillRadius: Dp = 999.dp

    /** 细线、分隔线、描边的标准厚度。 */
    val Hairline: Dp = 1.dp

    /** 卡片内容的默认内边距。 */
    val CardPadding: Dp = 18.dp

    /** 小号全大写/字距拉开的眉题（editorial overline）。 */
    val Overline: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.5.sp,
        lineHeight = 14.sp
    )

    /** 品牌字标：小号、宽字距、克制的全大写标签。 */
    val Wordmark: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.2.sp,
        lineHeight = 15.sp
    )

    /** 大数字（GPA / 周数 / 倒计时 / 课时）的 serif 展示体。 */
    val DisplayNumber: TextStyle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 46.sp,
        lineHeight = 50.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.8).sp
    )

    /** 卡片组 / 小节标题：serif，比页面主标题低一档。 */
    val SectionTitle: TextStyle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    )

    /** 卡片内标题：sans SemiBold，保证长中文标题紧凑清晰。 */
    val CardTitle: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp
    )

    /** 辅助元信息：时间、地点、周次、状态说明。 */
    val Meta: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )
}

/**
 * 品牌签名：三条轻柔叠层的潮汐弧线 + 一枚小圆点（像海面地平线上升起的日/月）。
 * 纯装饰，不设置任何语义；调用方在需要时于外层提供文字说明。不使用动画。
 *
 * 弧线按 64 × 22 dp 的版面绘制后随 [modifier] 尺寸等比缩放；stroke 保持 [strokeWidth]
 * 的物理粗细（dp 换算为 px），所以放大不会变粗。
 *
 * 默认 modifier 直接给出 64 × 22 dp 的落位尺寸是跨 pod 的稳定契约，调用方传入自定义
 * modifier 即可覆盖，因此这里显式抑制 lint 的 ModifierParameter 建议。
 */
@SuppressLint("ModifierParameter")
@Composable
fun HaiyuTideMark(
    modifier: Modifier = Modifier.size(64.dp, 22.dp),
    color: Color = MaterialTheme.colorScheme.primary,
    alpha: Float = 0.85f,
    strokeWidth: Dp = 1.4.dp
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 64f
        val sy = size.height / 22f
        val tint = color.copy(alpha = alpha)
        val stroke = Stroke(
            width = strokeWidth.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )

        // 上层：较长的潮线，从左下轻抬后回落。
        val upperTide = Path().apply {
            moveTo(5f * sx, 10.5f * sy)
            cubicTo(14f * sx, 4.0f * sy, 24f * sx, 4.0f * sy, 33f * sx, 9.2f * sy)
            cubicTo(41f * sx, 13.8f * sy, 50f * sx, 13.8f * sy, 58f * sx, 8.2f * sy)
        }
        // 中层：错峰的一层涌浪。
        val middleTide = Path().apply {
            moveTo(9f * sx, 15.5f * sy)
            cubicTo(18f * sx, 10.0f * sy, 28f * sx, 10.5f * sy, 36f * sx, 14.2f * sy)
            cubicTo(43f * sx, 17.2f * sy, 50f * sx, 17.2f * sy, 55f * sx, 14.4f * sy)
        }
        // 下层：最短最轻的一道余波。
        val lowerTide = Path().apply {
            moveTo(18f * sx, 19.4f * sy)
            cubicTo(25f * sx, 16.2f * sy, 32f * sx, 16.5f * sy, 38f * sx, 18.5f * sy)
            cubicTo(41f * sx, 19.5f * sy, 45f * sx, 19.6f * sy, 48f * sx, 18.6f * sy)
        }

        drawPath(upperTide, tint, style = stroke)
        drawPath(middleTide, tint, style = stroke)
        drawPath(lowerTide, tint, style = stroke)
        drawCircle(
            color = tint,
            radius = 1.8f * minOf(sx, sy),
            center = Offset(51.5f * sx, 5.5f * sy)
        )
    }
}

/** 眉题文本：保持 [HaiyuEditorial.Overline] 的字距，单行省略。 */
@Composable
fun EditorialOverline(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary
) {
    Text(
        text = text,
        modifier = modifier,
        style = HaiyuEditorial.Overline,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * 设置 / 学业 / 教务 / 空教室等页面共用的页头标题块：
 * 上方 [EditorialOverline] 眉题，下方 serif [MaterialTheme.typography.headlineMedium]。
 * 不内置右侧 actions——需要按钮或切换控件的页面自行用 Row 把本组件与 actions 并排。
 */
@Composable
fun EditorialPageTitleBlock(
    overline: String,
    title: String,
    modifier: Modifier = Modifier,
    titleColor: Color = MaterialTheme.colorScheme.onBackground
) {
    Column(modifier = modifier) {
        EditorialOverline(text = overline)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            color = titleColor
        )
    }
}

/**
 * Coastal Editorial 细线卡片：Surface + Box，默认暖纸最亮层容器 + 1dp outlineVariant
 * 细描边 + 零 tonalElevation。用于替代旧的大圆角纯色卡；内容内边距由调用方通过
 * `Modifier.padding(HaiyuEditorial.CardPadding)` 或自身的 Column padding 控制。
 * Surface 保留 Material3 的 contentColor 传播与可访问性语义（不吞掉子节点语义）。
 */
@Composable
fun EditorialCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke? = BorderStroke(
        HaiyuEditorial.Hairline,
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
    ),
    tonalElevation: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = border,
        tonalElevation = tonalElevation
    ) {
        Box(content = content)
    }
}

/** 1dp 编辑感分隔线：默认用 65% outlineVariant，比整块色带更安静。 */
@Composable
fun EditorialHairline(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = HaiyuEditorial.Hairline,
        color = color
    )
}

/** 弹窗统一大圆角形状。 */
val EditorialDialogShape: Shape = RoundedCornerShape(22.dp)

/** BottomSheet 统一顶部圆角形状。 */
val EditorialSheetShape: Shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** 精致 BottomSheet 拖拽手柄（36 × 3.5dp）。 */
@Composable
fun EditorialDragHandle(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.36f)
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 3.5.dp)
                .background(color = color, shape = CircleShape)
        )
    }
}

/**
 * 无框色调层次卡片：默认 `border = null` + `surfaceContainerLowest`，
 * 用暖纸/夜潮亮度差完成分层，消除线框套线框噪音。
 */
@Composable
fun EditorialTonalCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke? = null,
    tonalElevation: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit
) {
    EditorialCard(
        modifier = modifier,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        border = border,
        tonalElevation = tonalElevation,
        content = content
    )
}

/** 无框柔和胶囊：默认 `surfaceContainerLow`，适合嵌套在卡片内的状态标签、微徽标与辅助信息。 */
@Composable
fun EditorialInsetPill(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(HaiyuEditorial.PillRadius),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = null,
        tonalElevation = 0.dp
    ) {
        Box(content = content)
    }
}

/** 统一的 BottomSheet 页头：潮汐微标 + overline + serif 标题，右侧可选 trailing 操作区。 */
@Composable
fun EditorialSheetHeader(
    overline: String,
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HaiyuTideMark(
                    modifier = Modifier.size(width = 24.dp, height = 9.dp),
                    alpha = 0.65f,
                    strokeWidth = 1.2.dp
                )
                EditorialOverline(text = overline)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (trailing != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = trailing
            )
        }
    }
}

/** 极轻居中刊尾注：潮汐微标 @0.26 + 单行 Meta 信息，用于锚定长页/空态底部留白。 */
@Composable
fun EditorialColophon(
    modifier: Modifier = Modifier,
    versionName: String? = null,
    text: String = "海屿空间 · Coastal Editorial"
) {
    val label = if (!versionName.isNullOrBlank()) {
        "$text · v${versionName.removePrefix("v").removePrefix("V")}"
    } else {
        text
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HaiyuTideMark(
            modifier = Modifier.size(width = 40.dp, height = 14.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            alpha = 0.26f,
            strokeWidth = 1.2.dp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = HaiyuEditorial.Meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 全站统一滑动软分段控件（供教务 / 学业 / 设置复用）：
 * - 轨道严格对齐 V5ThemeA11yTest：`lerp(background, surfaceContainerHigh, 0.72f)`，无外描边；
 * - 唯一浮起滑块（浅色 `surfaceContainerLowest` + 微阴影；暗色 `primaryContainer`）
 *   通过 `graphicsLayer { translationX = ... }` 弹簧横滑，零 relayout；
 * - 切换不同项时触发轻触觉 `TextHandleMove`，每项保持 `>=48dp`、`selectableGroup()` 与 `Role.Tab`。
 */
@Composable
fun EditorialSlidingTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tabTestTags: List<String> = emptyList()
) {
    if (tabs.isEmpty()) return

    val safeSelected = selectedIndex.coerceIn(0, tabs.lastIndex)
    val colorScheme = MaterialTheme.colorScheme
    val darkSurface = colorScheme.isDarkSurfaceScheme()
    val reduced = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val trackColor = lerp(colorScheme.background, colorScheme.surfaceContainerHigh, 0.72f)
    val selectedPillColor = if (darkSurface) {
        colorScheme.primaryContainer
    } else {
        colorScheme.surfaceContainerLowest
    }
    val selectedTextColor = if (darkSurface) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.primary
    }

    val trackShape = RoundedCornerShape(14.dp)
    val pillShape = RoundedCornerShape(11.dp)
    val gap = 3.dp
    val animIndex by animateFloatAsState(
        targetValue = safeSelected.toFloat(),
        animationSpec = HaiyuMotion.indicatorSpring(reduced),
        visibilityThreshold = 0.002f,
        label = "editorialSlidingTabIndex"
    )

    Surface(
        color = trackColor,
        shape = trackShape,
        border = null,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 3.dp)
        ) {
            val count = tabs.size
            val totalGap = gap * (count - 1)
            val pillWidth = ((maxWidth - totalGap) / count).coerceAtLeast(0.dp)
            val stepPx = with(density) { (pillWidth + gap).toPx() }

            // 唯一一枚浮起滑块，仅在 Draw/Layer 阶段平移。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(vertical = 4.dp)
            ) {
                Surface(
                    color = selectedPillColor,
                    shadowElevation = if (darkSurface) 0.dp else 1.dp,
                    shape = pillShape,
                    modifier = Modifier
                        .width(pillWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            translationX = animIndex * stepPx
                        }
                ) {}
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, label ->
                    val selected = idx == safeSelected
                    val textColor by animateColorAsState(
                        targetValue = if (selected) selectedTextColor else colorScheme.onSurfaceVariant,
                        animationSpec = if (reduced) {
                            snap()
                        } else {
                            tween(durationMillis = 140, easing = HaiyuMotion.TideEaseOut)
                        },
                        label = "editorialSlidingTabText_$idx"
                    )
                    val tag = tabTestTags.getOrNull(idx)?.takeIf { it.isNotEmpty() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                            .clip(pillShape)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = {
                                    if (idx != safeSelected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelect(idx)
                                }
                            )
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
