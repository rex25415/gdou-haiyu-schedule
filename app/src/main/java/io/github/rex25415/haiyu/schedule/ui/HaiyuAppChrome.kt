package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.ui.components.EphemeralGdouWebSheet
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetMode
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetRequest
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion

/**
 * HaiyuApp 的「外壳」UI：底部导航、Snackbar 宿主、全屏 Ephemeral Auth / 浏览器覆盖层。
 *
 * 全部是无状态展示（状态、可见性、回调时序仍由 HaiyuApp 决定），
 * 仅把原先内联在 giant composable 里的结构搬到独立文件，视觉与行为保持逐字一致。
 */

/** 底部导航中「设置」项的索引（角标只挂在它上面，与原实现保持一致）。 */
private const val SETTINGS_TAB_INDEX = 3

/** 底部导航栏：柔化顶线 + 单一潮汐指示短线弹簧横滑 + 图标微缩放 + 轻触觉反馈。 */
@Composable
internal fun HaiyuBottomNavigation(
    tabs: List<NavTab>,
    currentTab: Int,
    isDark: Boolean,
    hasSettingsBadge: Boolean,
    onSelectTab: (Int) -> Unit,
    unselectedIcons: List<ImageVector> = emptyList()
) {
    if (tabs.isEmpty()) return

    val reduced = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val safeTab = currentTab.coerceIn(0, tabs.lastIndex)
    val animTab by animateFloatAsState(
        targetValue = safeTab.toFloat(),
        animationSpec = HaiyuMotion.indicatorSpring(reduced),
        visibilityThreshold = 0.002f,
        label = "bottomNavIndicator"
    )
    val indicatorWidth = 18.dp
    val indicatorHeight = 2.5.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.45f else 0.55f)
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.navigationBars.union(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                    )
                )
        ) {
            val slotWidth = maxWidth / tabs.size
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val centerOffsetPx = with(density) { ((slotWidth - indicatorWidth) / 2).toPx() }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val selected = safeTab == idx
                    val showUpdateBadge = idx == SETTINGS_TAB_INDEX && hasSettingsBadge
                    val content = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val tabIcon = if (selected) tab.icon else (unselectedIcons.getOrNull(idx) ?: tab.icon)
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected && !reduced) 1.06f else 1.0f,
                        animationSpec = HaiyuMotion.pressSpring(reduced),
                        label = "navIconScale_$idx"
                    )
                    // 仍由 selectable(role=Tab) 提供单一可访问节点；角标通过 stateDescription 并入节点。
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = {
                                    if (idx != safeTab) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelectTab(idx)
                                }
                            )
                            .semantics(mergeDescendants = true) {
                                if (showUpdateBadge) {
                                    stateDescription = if (selected) "已选中，有更新或提示" else "未选中，有更新或提示"
                                }
                            }
                            .padding(top = 6.dp, bottom = 4.dp)
                    ) {
                        val iconModifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            }
                        if (showUpdateBadge) {
                            BadgedBox(badge = {
                                Badge(containerColor = MaterialTheme.colorScheme.tertiary)
                            }) {
                                Icon(tabIcon, contentDescription = null, tint = content, modifier = iconModifier)
                            }
                        } else {
                            Icon(tabIcon, contentDescription = null, tint = content, modifier = iconModifier)
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            color = content,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // 为底部单一滑动潮汐短线预留固定槽位，避免文字与指示条重叠。
                        Spacer(modifier = Modifier.height(6.5.dp))
                    }
                }
            }

            // 单一潮汐指示短线：仅在 graphicsLayer 内横滑，零 relayout。
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 4.dp)
                    .width(indicatorWidth)
                    .height(indicatorHeight)
                    .graphicsLayer {
                        translationX = animTab * slotWidthPx + centerOffsetPx
                    }
                    .background(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape
                    )
            )
        }
    }
}

/**
 * 底部安全区 10dp 渐隐羽化带：叠在滚动内容底部、紧贴底栏顶缘上方，
 * 透明→background 线性过渡，不拦截任何触摸事件。
 */
@Composable
internal fun HaiyuBottomEdgeFade(modifier: Modifier = Modifier) {
    val bgColor = MaterialTheme.colorScheme.background
    val brush = remember(bgColor) {
        Brush.verticalGradient(
            colors = listOf(Color.Transparent, bgColor)
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .graphicsLayer { }
            .background(brush = brush)
    )
}

/**
 * root 唯一的 Snackbar 宿主（Scaffold 内与全屏 Web 覆盖层底部共用同一套深色/浅色样式）。
 * [modifier] 由调用方决定：Scaffold 内用默认值；覆盖层用底部对齐 + ime/navigationBars 避让。
 */
@Composable
internal fun HaiyuSnackbarHost(
    hostState: SnackbarHostState,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val darkBorder = if (isDark) {
        BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f))
    } else {
        null
    }
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier
                .padding(12.dp)
                .then(
                    if (darkBorder != null) {
                        Modifier.border(darkBorder, shape)
                    } else {
                        Modifier
                    }
                ),
            shape = shape,
            containerColor = if (isDark) colorScheme.surfaceContainerHighest else colorScheme.inverseSurface,
            contentColor = if (isDark) colorScheme.onSurface else colorScheme.inverseOnSurface,
            actionColor = if (isDark) colorScheme.primary else colorScheme.inversePrimary
        )
    }
}

/**
 * 全屏顶层 Ephemeral Auth / 原始浏览器覆盖层（盖住底部导航；不透明背景铺满到 IME 之后，
 * 保证下层页面绝不透出）。仍是 [BoxScope] 扩展，保持原先 `Modifier.align(...)` 的定位。
 *
 * 会话对象由 root 持有；本函数只负责按 request 分组渲染与把事件转回 root。
 */
@Composable
internal fun BoxScope.HaiyuActiveWebSheetOverlay(
    session: ActiveWebSheetSession,
    snackbarHostState: SnackbarHostState,
    isDark: Boolean,
    onAuthCompleted: (SyncChannel) -> Unit,
    onSwitchRequest: (WebSheetRequest) -> Unit,
    onOpenShareCode: () -> Unit,
    onGradesScraped: (List<GradeItem>, List<LevelExamItem>) -> Unit,
    onExamsScraped: (List<ExamItem>) -> Unit,
    onShowMessage: (String) -> Unit,
    onWebVpnDenied: (Boolean) -> Unit,
    onDismissSession: (Boolean) -> Unit
) {
    key(session.request) {
        EphemeralGdouWebSheet(
            request = session.request,
            onAuthCompleted = onAuthCompleted,
            onSwitchRequest = onSwitchRequest,
            onOpenShareCode = onOpenShareCode,
            onDomGradesScraped = onGradesScraped,
            onDomExamsScraped = onExamsScraped,
            onShowMessage = onShowMessage,
            onDismiss = { onDismissSession(session.request.mode == WebSheetMode.FULL_BROWSER) },
            onWebVpnDenied = onWebVpnDenied
        )
    }
    HaiyuSnackbarHost(
        hostState = snackbarHostState,
        isDark = isDark,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(bottom = 12.dp)
    )
}
