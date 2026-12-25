package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.MAX_SYNC_HISTORY_CHANGES
import io.github.rex25415.haiyu.schedule.data.MAX_SYNC_HISTORY_EVENTS
import io.github.rex25415.haiyu.schedule.data.SyncChangeKinds
import io.github.rex25415.haiyu.schedule.data.SyncEventKinds
import io.github.rex25415.haiyu.schedule.data.syncChangeKindLabel
import io.github.rex25415.haiyu.schedule.model.SyncHistoryChange
import io.github.rex25415.haiyu.schedule.model.SyncHistoryEvent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 「调课动态」变更中心：按时间倒序列出每次同步发现并持久化的课表/考试变化明细。
 * 没有任何记录时给出空态说明；最新一条事件（首屏第一条）用强调色 + “最新”标签突出。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncChangeCenterDialog(
    events: List<SyncHistoryEvent>,
    onDismiss: () -> Unit
) {
    val sortedEvents = remember(events) { events.sortedByDescending { it.epochMs } }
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
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "调课动态",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (sortedEvents.isEmpty()) {
                            "同步后自动记录调课、教室与考试变化"
                        } else {
                            "最近 ${sortedEvents.size} 条有变化的同步记录 · 最新在前"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            if (sortedEvents.isEmpty()) {
                SyncChangeEmptyState()
            } else {
                val totalChanges = remember(sortedEvents) { sortedEvents.sumOf { it.changes.size } }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = sortedEvents,
                        key = { _, event -> "${event.id}-${event.epochMs}" },
                        contentType = { _, _ -> "sync_event" }
                    ) { index, event ->
                        SyncHistoryEventCard(event = event, isLatest = index == 0)
                    }
                    item(key = "sync_history_footer", contentType = "sync_footer") {
                        Text(
                            text = "共 $totalChanges 条变更明细 · 仅保留最近 $MAX_SYNC_HISTORY_EVENTS 条有变化的同步记录" +
                                "（最多 $MAX_SYNC_HISTORY_CHANGES 条明细）",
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
private fun SyncChangeEmptyState() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                shape = CircleShape,
                modifier = Modifier.size(54.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "还没有调课动态",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "每次成功同步教务后，系统会自动对比上一次的课表与考场：调课、换教室、周次或教师变动、" +
                    "增删课程、考试时间/地点/座位变化都会记在这里，不再只是一闪而过的提示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "首次同步、加载示例课表或切换到新学期时，不会把整张课表误记成大量变更。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SyncHistoryEventCard(
    event: SyncHistoryEvent,
    isLatest: Boolean
) {
    val accent: Color = when (event.kind) {
        SyncEventKinds.EXAM -> MaterialTheme.colorScheme.tertiary
        SyncEventKinds.TERM -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    val accentContainer: Color = when (event.kind) {
        SyncEventKinds.EXAM -> MaterialTheme.colorScheme.tertiaryContainer
        SyncEventKinds.TERM -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isLatest) accentContainer.copy(alpha = 0.30f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isLatest) 1.2.dp else 0.7.dp,
            color = if (isLatest) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    color = accentContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = eventIcon(event.kind),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = eventKindLabel(event.kind),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                        if (isLatest) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Surface(color = accent, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    text = "最新",
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = formatSyncEventTime(event.epochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = event.summary.ifBlank { "发现 ${event.changes.size} 项变化" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (event.termLabel.isNotBlank()) {
                        Text(
                            text = event.termLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            event.changes.forEachIndexed { index, change ->
                if (index > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        modifier = Modifier.padding(vertical = 5.dp)
                    )
                }
                SyncHistoryChangeRow(change)
            }
            if (event.truncated) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "明细较多，仅保留部分条目（摘要为真实总数）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SyncHistoryChangeRow(change: SyncHistoryChange) {
    val tint = changeKindColor(change.kind)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(7.dp)
                .background(tint, CircleShape)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = change.title.ifBlank { syncChangeKindLabel(change.kind) },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = syncChangeKindLabel(change.kind),
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (change.detail.isNotBlank()) {
                Text(
                    text = change.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun changeKindColor(kind: String): Color = when (kind) {
    SyncChangeKinds.COURSE_ADDED, SyncChangeKinds.EXAM_ADDED, SyncChangeKinds.COURSE_LOCATION, SyncChangeKinds.EXAM_LOCATION ->
        MaterialTheme.colorScheme.primary
    SyncChangeKinds.COURSE_REMOVED, SyncChangeKinds.EXAM_REMOVED -> MaterialTheme.colorScheme.error
    SyncChangeKinds.COURSE_TIME, SyncChangeKinds.EXAM_TIME, SyncChangeKinds.EXAM_SEAT -> MaterialTheme.colorScheme.tertiary
    SyncChangeKinds.COURSE_WEEKS, SyncChangeKinds.COURSE_TEACHER, SyncChangeKinds.TERM_SYNCED ->
        MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun eventIcon(kind: String): ImageVector = when (kind) {
    SyncEventKinds.EXAM -> Icons.AutoMirrored.Rounded.EventNote
    SyncEventKinds.TERM -> Icons.Rounded.SwapHoriz
    else -> Icons.Rounded.Campaign
}

private fun eventKindLabel(kind: String): String = when (kind) {
    SyncEventKinds.EXAM -> "考试安排"
    SyncEventKinds.TERM -> "学期切换"
    else -> "课表变化"
}

private val SYNC_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 事件时间展示：今天 HH:mm / 昨天 HH:mm / M月d日 HH:mm / yyyy年M月d日 HH:mm。 */
private fun formatSyncEventTime(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (epochMs <= 0L) return ""
    return try {
        val zone = ZoneId.systemDefault()
        val time = Instant.ofEpochMilli(epochMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val date = time.toLocalDate()
        val hm = time.format(SYNC_TIME_FORMATTER)
        when {
            date == today -> "今天 $hm"
            date == today.minusDays(1) -> "昨天 $hm"
            date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日 $hm"
            else -> "${date.year}年${date.monthValue}月${date.dayOfMonth}日 $hm"
        }
    } catch (_: Exception) {
        ""
    }
}
