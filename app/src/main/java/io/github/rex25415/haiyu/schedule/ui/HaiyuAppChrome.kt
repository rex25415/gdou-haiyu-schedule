package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

/**
 * HaiyuApp 的「外壳」UI：底部导航、Snackbar 宿主、全屏 Ephemeral Auth / 浏览器覆盖层。
 *
 * 全部是无状态展示（状态、可见性、回调时序仍由 HaiyuApp 决定），
 * 仅把原先内联在 giant composable 里的结构搬到独立文件，视觉与行为保持逐字一致。
 */

/** 底部导航中「设置」项的索引（角标只挂在它上面，与原实现保持一致）。 */
private const val SETTINGS_TAB_INDEX = 3

/** 底部导航栏：选中态、设置角标（有可用更新或旧版安装）与原实现一致。 */
@Composable
internal fun HaiyuBottomNavigation(
    tabs: List<NavTab>,
    currentTab: Int,
    isDark: Boolean,
    hasSettingsBadge: Boolean,
    onSelectTab: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.88f else 0.78f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.navigationBars.union(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                    )
                )
                .heightIn(min = 64.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val selected = currentTab == idx
                val showUpdateBadge = idx == SETTINGS_TAB_INDEX && hasSettingsBadge
                val content = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                // Coastal Editorial 底栏：暖纸底 + 发丝线；选中项用墨色/主色 + 一小段潮汐短线，
                // 不使用默认 M3 的填充药丸。仍由 selectable(role=Tab) 提供单一可访问节点；
                // 图标不再重复朗读，名称只来自 label；角标通过 stateDescription 并入节点。
                Column(
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelectTab(idx) }
                        )
                        .semantics(mergeDescendants = true) {
                            if (showUpdateBadge) {
                                stateDescription = if (selected) "已选中，有更新或提示" else "未选中，有更新或提示"
                            }
                        }
                        .padding(top = 6.dp, bottom = 4.dp)
                ) {
                    if (showUpdateBadge) {
                        BadgedBox(badge = {
                            Badge(containerColor = MaterialTheme.colorScheme.tertiary)
                        }) {
                            Icon(tab.icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
                        }
                    } else {
                        Icon(tab.icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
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
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(if (selected) 16.dp else 0.dp)
                            .height(2.dp)
                            .background(
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = CircleShape
                            )
                    )
                }
            }
        }
    }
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
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Snackbar(
            snackbarData = data,
            shape = RoundedCornerShape(14.dp),
            containerColor = if (isDark) Color(0xFF1F2D2B) else MaterialTheme.colorScheme.inverseSurface,
            contentColor = if (isDark) Color(0xFFE2EEEC) else MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = if (isDark) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.inversePrimary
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
