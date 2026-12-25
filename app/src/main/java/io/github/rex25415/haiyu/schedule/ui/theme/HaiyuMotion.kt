package io.github.rex25415.haiyu.schedule.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit

/**
 * 海屿空间 Coastal Editorial 2.0 统一物理动效语言：
 * - 克制如纸页翻折与潮汐落线：无过度回弹（dampingRatio >= 0.82f），全部时长 <= 300ms；
 * - 位移/缩放/透明度走 graphicsLayer（Draw/Layer 阶段），避免触发重排保护 UI 线程；
 * - 统一感知系统 ANIMATOR_DURATION_SCALE == 0f，减弱动画时退化为 snap() / 直接渲染。
 */
object HaiyuMotion {
    // ——— 标准缓动曲线 ———
    val TideEaseOut = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
    val TideEaseInOut = CubicBezierEasing(0.42f, 0.0f, 0.24f, 1.0f)
    val TideExit = CubicBezierEasing(0.40f, 0.0f, 1.0f, 1.0f)

    // ——— 标准时长阶梯（ms） ———
    const val DurationQuick = 120
    const val DurationStandard = 180
    const val DurationMedium = 240
    const val DurationSlow = 300

    /** 指示器滑块（底栏潮汐线、滑动分段胶囊）：高阻尼微轻盈，约 210ms 落位。 */
    fun <T> indicatorSpring(reduced: Boolean = false): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(
            dampingRatio = 0.86f,
            stiffness = 460f
        )

    /** 面板展开/收起（设置手风琴、筛选折叠）：临界阻尼，无抖动。 */
    fun <T> accordionSpring(reduced: Boolean = false): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 380f
        )

    /** IntOffset 专用的无抖动展开弹簧（尊重减弱动画）。 */
    fun accordionIntOffsetSpring(reduced: Boolean = false): FiniteAnimationSpec<IntOffset> =
        if (reduced) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 380f)

    /** 按压缩放弹簧：迅速下压、干脆回弹。 */
    fun pressSpring(reduced: Boolean = false): FiniteAnimationSpec<Float> =
        if (reduced) snap() else spring(
            dampingRatio = 0.82f,
            stiffness = 700f,
            visibilityThreshold = 0.001f
        )

    /** 交叉淡入 tween。 */
    fun fadeSpec(
        durationMs: Int = DurationStandard,
        reduced: Boolean = false
    ): FiniteAnimationSpec<Float> =
        if (reduced) snap() else tween(durationMillis = durationMs, easing = TideEaseOut)

    /** 数字切换动画时长（ms）。 */
    fun numberRollDuration(reduced: Boolean = false): Int =
        if (reduced) 0 else DurationMedium
}

/** 全局减弱动画状态；默认 false，在 HaiyuApp 根部由 [ProvideHaiyuMotion] 注入。 */
val LocalReducedMotion = compositionLocalOf { false }

/**
 * 监听系统 [Settings.Global.ANIMATOR_DURATION_SCALE] 是否为 0f，通过 [DisposableEffect]
 * 注册/注销 ContentObserver，避免每帧 Binder IPC。
 */
@Composable
fun ProvideHaiyuMotion(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val appCtx = remember(context) { context.applicationContext }

    fun readReduced(): Boolean = runCatching {
        Settings.Global.getFloat(
            appCtx.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)

    var reduced by remember(appCtx) { mutableStateOf(readReduced()) }
    DisposableEffect(appCtx) {
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readReduced()
            }
        }
        runCatching { appCtx.contentResolver.registerContentObserver(uri, false, observer) }
        onDispose { runCatching { appCtx.contentResolver.unregisterContentObserver(observer) } }
    }
    CompositionLocalProvider(LocalReducedMotion provides reduced, content = content)
}

/**
 * 按压缩放修饰符：绑定既有 [InteractionSource]，仅在 graphicsLayer 内缩放，
 * 不新增 clickable / pointerInput，避免破坏无障碍单节点与触控区护栏。
 */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    targetScale: Float = 0.97f
): Modifier = composed {
    val reduced = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduced) targetScale else 1f,
        animationSpec = HaiyuMotion.pressSpring(reduced),
        label = "haiyuPressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 轻量数字翻页切换文本：强制启用 `fontFeatureSettings = "tnum"` 等宽数字防宽度晃动；
 * 减弱动画开启时直接渲染静态文本。
 */
@Composable
fun EditorialAnimatedNumber(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = HaiyuEditorial.DisplayNumber,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    maxLines: Int = 1,
    textAlign: TextAlign? = null
) {
    val reduced = LocalReducedMotion.current
    val tnumStyle = remember(style) {
        val existing = style.fontFeatureSettings
        val merged = when {
            existing.isNullOrBlank() -> "tnum"
            existing.contains("tnum") -> existing
            else -> "$existing, tnum"
        }
        style.copy(fontFeatureSettings = merged)
    }

    if (reduced) {
        Text(
            text = text,
            modifier = modifier,
            style = tnumStyle,
            color = color,
            fontWeight = fontWeight,
            fontSize = fontSize,
            maxLines = maxLines,
            softWrap = false,
            textAlign = textAlign
        )
        return
    }

    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            val slideUp = (targetState.toDoubleOrNull() ?: 0.0) >= (initialState.toDoubleOrNull() ?: 0.0)
            val enterDir = if (slideUp) 1 else -1
            val duration = HaiyuMotion.numberRollDuration(reduced)
            (slideInVertically(
                animationSpec = tween(durationMillis = duration, easing = HaiyuMotion.TideEaseOut)
            ) { fullHeight -> enterDir * (fullHeight / 3) } +
                fadeIn(
                    animationSpec = tween(
                        durationMillis = HaiyuMotion.DurationStandard,
                        easing = HaiyuMotion.TideEaseOut
                    )
                )) togetherWith
                (slideOutVertically(
                    animationSpec = tween(durationMillis = duration, easing = HaiyuMotion.TideExit)
                ) { fullHeight -> -enterDir * (fullHeight / 3) } +
                    fadeOut(
                        animationSpec = tween(
                            durationMillis = HaiyuMotion.DurationQuick,
                            easing = HaiyuMotion.TideExit
                        )
                    )) using
                SizeTransform(clip = true)
        },
        label = "editorialAnimatedNumber"
    ) { value ->
        Text(
            text = value,
            style = tnumStyle,
            color = color,
            fontWeight = fontWeight,
            fontSize = fontSize,
            maxLines = maxLines,
            softWrap = false,
            textAlign = textAlign
        )
    }
}
