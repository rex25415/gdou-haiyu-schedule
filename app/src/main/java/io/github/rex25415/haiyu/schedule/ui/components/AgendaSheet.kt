package io.github.rex25415.haiyu.schedule.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.AgendaDay
import io.github.rex25415.haiyu.schedule.data.AgendaItem
import io.github.rex25415.haiyu.schedule.data.AgendaKind
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import java.time.LocalDate

/**
 * 「今日与本周议程」底部弹层：按天合并展示未来 7 天的课程、考试与未完成 DDL。
 * 唯一可执行操作是 DDL 勾选完成（复用 [onToggleTaskDone]），不新增删除/编辑等危险入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaSheet(
    snapshot: AppDataSnapshot,
    today: LocalDate,
    nowMinutes: Int? = null,
    onToggleTaskDone: (String) -> Unit,
    onOpenDate: (LocalDate) -> Unit = {},
    onShowMessage: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val days = remember(snapshot, today, nowMinutes) {
        AgendaBuilder.buildAgenda(snapshot = snapshot, today = today, nowMinutes = nowMinutes)
    }
    val totalCount = remember(days) { days.sumOf { it.items.size } }
    val todayCount = days.firstOrNull()?.items?.size ?: 0
    val tomorrowCount = days.getOrNull(1)?.items?.size ?: 0
    val copyAgenda: (Boolean) -> Unit = { todayOnly ->
        val text = AgendaBuilder.formatAgendaAsText(days = days, todayOnly = todayOnly)
        if (text.isBlank()) {
            val emptyMsg = if (todayOnly) "今天暂无可复制的议程安排" else "未来 7 天暂无可复制的议程安排"
            if (onShowMessage != null) onShowMessage(emptyMsg)
            else Toast.makeText(context, emptyMsg, Toast.LENGTH_SHORT).show()
        } else {
            clipboard.setText(AnnotatedString(text))
            val okMsg = if (todayOnly) "已复制今日议程" else "已复制未来 7 天议程"
            if (onShowMessage != null) onShowMessage(okMsg)
            else Toast.makeText(context, okMsg, Toast.LENGTH_SHORT).show()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.EventNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "今日与本周议程",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "今天 $todayCount 项 · 明天 $tomorrowCount 项 · 课程 · 考试 · DDL 按时间排好",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (totalCount == 0) {
                Spacer(modifier = Modifier.height(12.dp))
                AgendaEmptyState()
            } else {
                // P-09：一键复制今日 / 7 天议程纯文本（课程 + 考试 + 未完成 DDL）。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { copyAgenda(true) },
                        enabled = todayCount > 0,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("复制今日", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                    TextButton(
                        onClick = { copyAgenda(false) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("复制 7 天", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = days,
                        key = { it.date.toString() }
                    ) { day ->
                        AgendaDaySection(
                            day = day,
                            onToggleTaskDone = onToggleTaskDone,
                            onOpenDate = onOpenDate
                        )
                    }
                    item {
                        Text(
                            text = "只展示今天起 ${AgendaBuilder.WINDOW_DAYS} 天内的课程、考试与未完成 DDL；" +
                                "点课程/考试可跳到对应教学周，DDL 点按即可完成，逾期 DDL 请在「学业 → 作业 DDL」查看。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp, bottom = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaDaySection(
    day: AgendaDay,
    onToggleTaskDone: (String) -> Unit,
    onOpenDate: (LocalDate) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = day.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (day.label == "今天") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${day.date.monthValue}月${day.date.dayOfMonth}日",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (day.items.isEmpty()) "无安排" else "${day.items.size} 项",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (day.items.isEmpty()) {
            Text(
                text = "这天没有课程、考试或待办。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            )
        } else {
            day.items.forEach { item ->
                AgendaItemCard(
                    item = item,
                    onToggleTaskDone = onToggleTaskDone,
                    onOpenDate = onOpenDate
                )
            }
        }
    }
}

private data class AgendaBadgeStyle(
    val container: Color,
    val content: Color,
    val icon: ImageVector
)

@Composable
private fun agendaBadgeStyle(kind: AgendaKind): AgendaBadgeStyle = when (kind) {
    AgendaKind.COURSE -> AgendaBadgeStyle(
        container = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
        content = MaterialTheme.colorScheme.onPrimaryContainer,
        icon = Icons.Rounded.School
    )
    AgendaKind.EXAM -> AgendaBadgeStyle(
        container = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
        content = MaterialTheme.colorScheme.onTertiaryContainer,
        icon = Icons.AutoMirrored.Rounded.EventNote
    )
    AgendaKind.TASK -> AgendaBadgeStyle(
        container = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
        content = MaterialTheme.colorScheme.onSecondaryContainer,
        icon = Icons.AutoMirrored.Rounded.Assignment
    )
}

@Composable
private fun AgendaItemCard(
    item: AgendaItem,
    onToggleTaskDone: (String) -> Unit,
    onOpenDate: (LocalDate) -> Unit
) {
    val style = agendaBadgeStyle(item.kind)
    val isTask = item.kind == AgendaKind.TASK
    val detail = buildList {
        if (item.location.isNotBlank()) {
            add(item.location.trim())
        } else if (!isTask) {
            add("地点待定")
        }
        if (item.subtitle.isNotBlank()) add(item.subtitle.trim())
    }.joinToString(" · ")
    val rowModifier = Modifier
        .fillMaxWidth()
        .then(
            if (isTask) {
                // 顺手 3：DDL 行用 toggleable 暴露复选框角色 + 切换动作，并补读屏可听的状态与操作标签；
                // 行为保持不变：点按一次即标记完成（该项随后从议程消失）。
                Modifier
                    .toggleable(
                        value = false,
                        role = Role.Checkbox,
                        onValueChange = { onToggleTaskDone(item.id) }
                    )
                    .semantics {
                        stateDescription = "未完成，点按标记完成"
                        onClick(label = "标记完成") {
                            onToggleTaskDone(item.id)
                            true
                        }
                    }
            } else {
                Modifier.clickable(role = Role.Button) { onOpenDate(item.date) }
            }
        )
        .padding(start = if (isTask) 6.dp else 12.dp, end = 12.dp, top = 9.dp, bottom = 9.dp)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isTask) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (item.isPast) 0.55f else 1f)
    ) {
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isTask) {
                Checkbox(
                    checked = false,
                    onCheckedChange = null,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = style.container,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = style.icon,
                                contentDescription = null,
                                tint = style.content,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = item.kind.label,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = style.content,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = item.timeText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (item.isPast) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                    if (item.isPast) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "已结束",
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.isOverdue) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "已逾期",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (detail.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isTask) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "点按完成",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun AgendaEmptyState() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.EventNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "未来 ${AgendaBuilder.WINDOW_DAYS} 天暂无安排",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "没有课程、考试或未完成 DDL。在课表或学业页添加后会按时间出现在这里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * 课表页的温和同步过期提示：只由 [AgendaBuilder.shouldShowStaleSyncWarning] 控制是否出现；
 * 调用方（课表页）传入的天数取「课表同步时刻」的 `daysSinceSync`（旧数据回退总同步时刻），
 * 不是任意模块同步后的总 `lastSyncEpochMs`。
 */
@Composable
internal fun StaleSyncWarningBanner(
    days: Long,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.78f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "已 ${days.coerceAtLeast(1)} 天未同步，可能错过调课或考试变动",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                onClick = onRefresh,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                // 触控修正：过期条「去刷新」原 height(32.dp) 把 TextButton 钳到 32dp，改为 ≥48dp 命中；
                // 文案 / 回调 / 过期条显隐条件不变，条高随按钮约 +16dp。
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = "去刷新",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
