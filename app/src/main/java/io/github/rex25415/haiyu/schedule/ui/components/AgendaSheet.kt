package io.github.rex25415.haiyu.schedule.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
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
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialInsetPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import java.time.LocalDate

private val VERBOSE_EXAM_BATCH_REGEX = Regex(
    """^(?:[\[(（]?\d{4}-\d{4}(?:-\d|学年第[一二]学期)[\])）]?\s*)?(.*?)安排考试(?:[（(][^）)]*[）)])?$"""
)
private val VERBOSE_EXAM_TERM_PREFIX_REGEX = Regex(
    """^[\[(（]?\d{4}-\d{4}(?:-\d|学年第[一二]学期)[\])）]?\s*"""
)
private val VERBOSE_EXAM_CAMPUS_SUFFIX_REGEX = Regex(
    """[（(](?:多校区|单校区|湖光校区|海滨校区|阳江校区)[）)]\s*$"""
)

/**
 * 清洗议程中的考试冗长教务批次串（如 `[2026-2027-1]学院安排考试（多校区）` → `学院安排`），
 * 突出考场 / 闭卷 / 座位等核心信息。
 */
internal fun cleanExamAgendaSubtitle(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return trimmed.split("·").mapNotNull { part ->
        val p = part.trim()
        if (p.isEmpty()) return@mapNotNull null
        val match = VERBOSE_EXAM_BATCH_REGEX.matchEntire(p)
        if (match != null) {
            val owner = match.groupValues[1].trim()
            if (owner.isNotEmpty()) "${owner}安排" else "教务安排"
        } else {
            p.replace(VERBOSE_EXAM_TERM_PREFIX_REGEX, "")
                .replace(VERBOSE_EXAM_CAMPUS_SUFFIX_REGEX, "")
                .trim()
                .takeIf { it.isNotEmpty() }
        }
    }.joinToString(" · ")
}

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
        val msg = if (text.isBlank()) {
            if (todayOnly) "今天暂无可复制的议程安排" else "未来 7 天暂无可复制的议程安排"
        } else {
            clipboard.setText(AnnotatedString(text))
            if (todayOnly) "已复制今日议程" else "已复制未来 7 天议程"
        }
        // CB-04：ModalBottomSheet 未关闭时根层 Snackbar 会被弹窗遮挡，改用系统 Toast 即时反馈。
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = EditorialSheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { EditorialDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp)
        ) {
            EditorialSheetHeader(
                overline = "海屿日程 · ${AgendaBuilder.WINDOW_DAYS}日",
                title = "今日与本周议程",
                trailing = if (totalCount > 0) {
                    {
                        AgendaCopyPill(
                            label = "今日",
                            contentDesc = "复制今日议程",
                            enabled = todayCount > 0,
                            onClick = { copyAgenda(true) }
                        )
                        AgendaCopyPill(
                            label = "7天",
                            contentDesc = "复制未来 7 天议程",
                            enabled = true,
                            onClick = { copyAgenda(false) }
                        )
                    }
                } else null
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "今天 $todayCount 项 · 明天 $tomorrowCount 项 · 课程 / 考试 / DDL",
                style = HaiyuEditorial.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            EditorialHairline()
            Spacer(modifier = Modifier.height(10.dp))
            if (totalCount == 0) {
                AgendaEmptyState()
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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
private fun AgendaCopyPill(
    label: String,
    contentDesc: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDesc,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = contentDesc
            }
    ) {
        EditorialInsetPill(
            shape = shape,
            containerColor = if (enabled) {
                MaterialTheme.colorScheme.surfaceContainerLow
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.5f)
            },
            contentColor = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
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
    val railColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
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
                    fontFamily = FontFamily.Serif,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (day.items.isEmpty()) "无安排" else "${day.items.size} 项",
                style = HaiyuEditorial.Meta.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (day.items.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "无课程、考试或待办",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .drawBehind {
                        val x = 6.dp.toPx()
                        drawLine(
                            color = railColor,
                            start = Offset(x, 8.dp.toPx()),
                            end = Offset(x, size.height - 8.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .padding(start = 14.dp)
            ) {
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
}

private data class AgendaBadgeStyle(
    val container: Color,
    val content: Color,
    val icon: ImageVector
)

@Composable
private fun agendaBadgeStyle(kind: AgendaKind): AgendaBadgeStyle {
    val isDark = MaterialTheme.colorScheme.isDarkSurfaceScheme()
    val semantic = haiyuSemanticColors(isDark)
    return when (kind) {
        AgendaKind.COURSE -> AgendaBadgeStyle(
            container = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
            content = MaterialTheme.colorScheme.onPrimaryContainer,
            icon = Icons.Rounded.School
        )
        AgendaKind.EXAM -> AgendaBadgeStyle(
            container = semantic.examContainer,
            content = semantic.examOnContainer,
            icon = Icons.AutoMirrored.Rounded.EventNote
        )
        AgendaKind.TASK -> AgendaBadgeStyle(
            container = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
            content = MaterialTheme.colorScheme.onSecondaryContainer,
            icon = Icons.AutoMirrored.Rounded.Assignment
        )
    }
}

@Composable
private fun AgendaItemCard(
    item: AgendaItem,
    onToggleTaskDone: (String) -> Unit,
    onOpenDate: (LocalDate) -> Unit
) {
    val style = agendaBadgeStyle(item.kind)
    val isTask = item.kind == AgendaKind.TASK
    val cleanedSubtitle = remember(item.kind, item.subtitle) {
        if (item.kind == AgendaKind.EXAM) cleanExamAgendaSubtitle(item.subtitle)
        else item.subtitle.trim()
    }
    val detail = buildList {
        if (item.location.isNotBlank()) {
            add(item.location.trim())
        } else if (!isTask) {
            add("地点待定")
        }
        if (cleanedSubtitle.isNotBlank()) add(cleanedSubtitle)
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
        color = when {
            item.isPast -> MaterialTheme.colorScheme.surfaceContainerLow
            isTask -> MaterialTheme.colorScheme.surfaceContainerLow
            else -> MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (item.isPast) 0.40f else 0.55f)
        ),
        modifier = Modifier.fillMaxWidth()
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
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "已结束",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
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
                    color = if (item.isPast) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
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
