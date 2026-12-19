package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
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
    Column {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.28f else 0.42f)
        )
        NavigationBar {
            tabs.forEachIndexed { idx, tab ->
                val selected = currentTab == idx
                val showUpdateBadge = idx == SETTINGS_TAB_INDEX && hasSettingsBadge
                // v5 a11y：NavigationBarItem 内部已是 selectable(selected, role = Role.Tab) 的单一合并节点
                // （图标/标签都并入该节点）。图标若再写 contentDescription = tab.label，会与 label 的
                // Text 组成两份相同文字造成重复播报；这里图标只保留视觉，名称由 label 提供。
                // 角标圆点本身无文本/描述，用 stateDescription 把“有更新”并入同一节点（保留选中态措辞）。
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(idx) },
                    icon = {
                        if (showUpdateBadge) {
                            BadgedBox(badge = { Badge() }) {
                                Icon(tab.icon, contentDescription = null)
                            }
                        } else {
                            Icon(tab.icon, contentDescription = null)
                        }
                    },
                    label = { Text(tab.label) },
                    modifier = if (showUpdateBadge) {
                        Modifier.semantics {
                            stateDescription = if (selected) "已选中，有更新或提示" else "未选中，有更新或提示"
                        }
                    } else {
                        Modifier
                    }
                )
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
            onDismiss = { onDismissSession(session.request.mode == WebSheetMode.FULL_BROWSER) }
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
