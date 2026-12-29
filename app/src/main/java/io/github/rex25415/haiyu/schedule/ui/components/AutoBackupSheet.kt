package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_MAX_COUNT
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun formatAutoBackupTime(savedAtMs: Long): String {
    return try {
        if (savedAtMs <= 0L) return "时间未知"
        Instant.ofEpochMilli(savedAtMs).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    } catch (_: Exception) {
        "时间未知"
    }
}

/**
 * 「数据时光机」：多版本自动快照杂志风垂直时间线。
 * - 按保存时间倒序展示时间、原因、内容摘要；左侧 `1dp outlineVariant` 竖线 +
 *   空心 `primary` 每日圆环 / 实心 `tertiary` 关键回滚点；
 * - 删除前在本 sheet 内二次确认；顶部可「立即备份」；仅本机，提示不是全量备份替代。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoBackupSheet(
    backups: List<AutoBackupInfo>,
    onCreateBackup: () -> Unit = {},
    onRequestRestore: (AutoBackupInfo) -> Unit = {},
    onDeleteBackup: (AutoBackupInfo) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sorted = remember(backups) { backups.sortedByDescending { it.savedAtMs } }
    var pendingDelete by remember { mutableStateOf<AutoBackupInfo?>(null) }

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EditorialSheetHeader(
                overline = "海屿空间 · 快照",
                title = "数据时光机",
                trailing = {
                    FilledTonalButton(
                        onClick = onCreateBackup,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("立即备份", fontSize = 12.sp, maxLines = 1)
                    }
                }
            )
            Text(
                text = "自动留存最近 $AUTO_BACKUP_MAX_COUNT 份；每日首次打开与批量覆盖前保存；仅本机，不是全量备份替代。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (sorted.isEmpty()) {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "还没有自动快照",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "加载示例课表、清空数据、导入同班分享码或恢复全量备份前，会自动保存操作前的状态；每日首次打开应用也会留存一份。\n换机或卸载前请另行「导出全量备份」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    itemsIndexed(sorted, key = { _, info -> info.id }) { index, info ->
                        AutoBackupTimelineRow(
                            info = info,
                            isFirst = index == 0,
                            isLast = index == sorted.lastIndex,
                            onRestore = { onRequestRestore(info) },
                            onDelete = { pendingDelete = info }
                        )
                    }
                }
                Text(
                    text = "共 ${sorted.size} 份 · 最多保留 $AUTO_BACKUP_MAX_COUNT 份（正在恢复的目标快照除外）· 仅保存在本机",
                    style = HaiyuEditorial.Meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = {
                Text(
                    "删除这份自动快照？",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            },
            text = {
                Text(
                    "「${target.reason.ifBlank { "自动快照" }}」· ${formatAutoBackupTime(target.savedAtMs)}\n" +
                        "删除后无法再恢复这份快照，但不影响当前课表、成绩等本机数据。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDeleteBackup(target)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun AutoBackupTimelineRow(
    info: AutoBackupInfo,
    isFirst: Boolean,
    isLast: Boolean,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val lineColor = colorScheme.outlineVariant.copy(alpha = 0.72f)
    // 整卡不再可点：恢复动作只由下方显式按钮承担（读屏每行 2 个动作：删除 / 查看差异并恢复）。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        // 左侧垂直时间线轨道：每日快照为空心 primary 圆环，非每日关键回滚点为实心 tertiary 圆点。
        Box(
            modifier = Modifier
                .width(20.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(19.dp)
                        .background(if (isFirst) colorScheme.surfaceContainerLowest.copy(alpha = 0f) else lineColor)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .weight(1f)
                        .background(if (isLast) colorScheme.surfaceContainerLowest.copy(alpha = 0f) else lineColor)
                )
            }
            Box(
                modifier = Modifier
                    .padding(top = 19.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .then(
                        if (info.isDaily) {
                            Modifier
                                .background(colorScheme.surfaceContainerLowest)
                                .border(2.dp, colorScheme.primary, CircleShape)
                        } else {
                            Modifier.background(colorScheme.tertiary)
                        }
                    )
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        EditorialCard(
            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
            border = BorderStroke(
                HaiyuEditorial.Hairline,
                if (info.isDaily) {
                    colorScheme.outlineVariant.copy(alpha = 0.75f)
                } else {
                    colorScheme.tertiary.copy(alpha = 0.40f)
                }
            ),
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 2.dp else 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = info.reason.ifBlank { "自动快照" },
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = if (info.isDaily) {
                            colorScheme.primaryContainer.copy(alpha = 0.78f)
                        } else {
                            colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (info.isDaily) "每日" else "回滚点",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (info.isDaily) {
                                colorScheme.onPrimaryContainer
                            } else {
                                colorScheme.onTertiaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                        )
                    }
                }
                Text(
                    text = formatAutoBackupTime(info.savedAtMs),
                    style = HaiyuEditorial.Meta,
                    color = colorScheme.primary.copy(alpha = 0.85f)
                )
                Text(
                    text = info.summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = onDelete,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = null,
                            tint = colorScheme.error,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("删除", color = colorScheme.error, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onRestore,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("查看差异并恢复", fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
