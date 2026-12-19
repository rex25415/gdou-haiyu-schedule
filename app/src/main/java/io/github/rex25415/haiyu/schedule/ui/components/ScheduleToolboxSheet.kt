package io.github.rex25415.haiyu.schedule.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.NoticeSeen

private val ToolboxCardShape = RoundedCornerShape(14.dp)
private val ToolboxIconShape = RoundedCornerShape(10.dp)
private val ToolboxIconSize = 40.dp

/**
 * Quiet Mint toolbox card spec. Color is intentionally not part of the spec:
 * every card shares one neutral surface, and mint is reserved for signals
 * (icon tiles and real count badges) instead of decorative per-index tints.
 */
private data class ToolboxTileSpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val badge: String? = null,
    val onClick: () -> Unit
)

/**
 * Schedule toolbox bottom sheet: the agenda entry leads, status-aware tool
 * entries follow, and campus queries / timetable care / exports use one quiet
 * neutral card grammar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleToolboxBottomSheet(
    selectedWeek: Int,
    campusLabel: String,
    practiceCount: Int,
    onOpenEmptyClassroom: () -> Unit,
    onOpenCourseSearch: () -> Unit,
    onOpenFreeSlotMatcher: () -> Unit,
    onOpenBellSchedule: () -> Unit,
    onOpenAddCourse: () -> Unit,
    onExportWeekImage: () -> Unit,
    onOpenHolidayShift: () -> Unit,
    onOpenShareCode: () -> Unit,
    onOpenCampusServices: () -> Unit = {},
    onOpenAgenda: () -> Unit = {},
    recentChangeCount: Int = 0,
    onOpenSyncChangeCenter: () -> Unit = {},
    archivedTimetableCount: Int = 0,
    onOpenTimetableArchive: () -> Unit = {},
    onOpenPracticeCourses: () -> Unit,
    onCopyWeekText: () -> Unit,
    onDismiss: () -> Unit,
    onExportTimetableCsv: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val repo = remember(context) { AppRepository.getInstance(context) }
    val currentSnapshot by repo.state.collectAsState()
    val cachedFeed = remember(context) { CampusOfficialService.loadCachedFeed(context) }
    val unseenNoticeCount = remember(cachedFeed, currentSnapshot.settings.lastSeenNoticeKeys) {
        NoticeSeen.newNoticeCount(cachedFeed, currentSnapshot.settings.lastSeenNoticeKeys)
    }
    val exportTimetableCsv: () -> Unit = {
        if (onExportTimetableCsv != null) {
            onExportTimetableCsv.invoke()
        } else {
            val ok = CsvExporter.exportTimetableCsvAndShare(context, repo.state.value)
            Toast.makeText(
                context,
                if (ok) "已生成课表 CSV，请选择保存或发送" else "导出课表 CSV 失败，请稍后重试",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val queryRow = listOf(
        ToolboxTileSpec(
            title = "查空教室",
            subtitle = "实时找自习室",
            icon = Icons.Rounded.MeetingRoom,
            onClick = { onDismiss(); onOpenEmptyClassroom() }
        ),
        ToolboxTileSpec(
            title = "课程检索",
            subtitle = "搜课跳周学分",
            icon = Icons.Rounded.Search,
            onClick = { onDismiss(); onOpenCourseSearch() }
        ),
        ToolboxTileSpec(
            title = "空课对比",
            subtitle = "约自习/搭子",
            icon = Icons.Rounded.Group,
            onClick = { onDismiss(); onOpenFreeSlotMatcher() }
        ),
        ToolboxTileSpec(
            title = "校区作息",
            subtitle = "三校区错峰表",
            icon = Icons.Rounded.Schedule,
            onClick = { onDismiss(); onOpenBellSchedule() }
        )
    )

    // 实践课入口由底部独立按钮并入本分区，沿用原回调与数量；仅存在实践课时展示。
    val organizeRow = buildList {
        add(
            ToolboxTileSpec(
                title = "手动加课",
                subtitle = "补录辅修排课",
                icon = Icons.Rounded.Add,
                onClick = { onDismiss(); onOpenAddCourse() }
            )
        )
        add(
            ToolboxTileSpec(
                title = "假期调休",
                subtitle = "节假日搬整天",
                icon = Icons.Rounded.SwapHoriz,
                onClick = { onDismiss(); onOpenHolidayShift() }
            )
        )
        add(
            ToolboxTileSpec(
                title = "同班分享",
                subtitle = "分享码互导入",
                icon = Icons.Rounded.Share,
                onClick = { onDismiss(); onOpenShareCode() }
            )
        )
        if (practiceCount > 0) {
            add(
                ToolboxTileSpec(
                    title = "实践课",
                    subtitle = "整周集中安排",
                    icon = Icons.Rounded.School,
                    badge = "$practiceCount 门",
                    onClick = { onDismiss(); onOpenPracticeCourses() }
                )
            )
        }
    }

    val noticeTrailing: (@Composable () -> Unit)? = if (unseenNoticeCount > 0) {
        { ToolboxNoticeBadge(unseenNoticeCount) }
    } else {
        null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ToolboxHeader(selectedWeek = selectedWeek, campusLabel = campusLabel)

            // 「今日与本周议程」主入口：中性白卡 + 薄荷描边/图标方略作强调
            ToolboxEntryCard(
                title = "今日与本周议程",
                subtitle = "课程 · 考试 · DDL 按时间排好",
                icon = Icons.AutoMirrored.Rounded.EventNote,
                emphasized = true,
                onClick = { onDismiss(); onOpenAgenda() }
            )

            // 「调课动态」：仅当最近一次同步确实记录了变更时才带数量徽标
            ToolboxEntryCard(
                title = "调课动态",
                subtitle = if (recentChangeCount > 0) {
                    "查看调课、换教室与考试变更明细"
                } else {
                    "同步后自动记录调课、换教室与考试安排变化"
                },
                icon = Icons.Rounded.Campaign,
                badge = recentChangeCount.takeIf { it > 0 }?.let { "$it 项" },
                onClick = { onDismiss(); onOpenSyncChangeCenter() }
            )

            // 「历史学期课表」：无档案时说明留存时机，有档案时直接报数量
            ToolboxEntryCard(
                title = "历史学期课表",
                subtitle = if (archivedTimetableCount > 0) {
                    "已留存 $archivedTimetableCount 个学期"
                } else {
                    "暂无历史学期 · 切换学期时自动留存"
                },
                icon = Icons.Rounded.History,
                badge = archivedTimetableCount.takeIf { it > 0 }?.let { "$it 个" },
                onClick = { onDismiss(); onOpenTimetableArchive() }
            )

            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToolboxSectionTitle("校园常用查询")
                ToolboxTileRow(queryRow)
            }

            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToolboxSectionTitle("官方服务与公告")
                ToolboxEntryCard(
                    title = "广海官方服务与教务公告",
                    subtitle = "教务考核/选课公告 · 官方校历 · 一网通办 · 后勤",
                    icon = Icons.Rounded.AccountBalance,
                    trailing = noticeTrailing,
                    onClick = { onDismiss(); onOpenCampusServices() }
                )
            }

            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToolboxSectionTitle("课表打理与分享")
                ToolboxTileRow(organizeRow)
            }

            // 导出与复制入口收拢到同一分区，三枚出口使用同一种卡片语法
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToolboxSectionTitle("导出与分享")
                ToolboxEntryCard(
                    title = "导出长图",
                    subtitle = "含期末考场图",
                    icon = Icons.Rounded.Image,
                    onClick = { onDismiss(); onExportWeekImage() }
                )
                ToolboxEntryCard(
                    title = "复制本周课表文本",
                    subtitle = "纯文本，一键复制后可直接粘贴",
                    icon = Icons.Rounded.ContentCopy,
                    onClick = { onDismiss(); onCopyWeekText() }
                )
                ToolboxEntryCard(
                    title = "导出课表 CSV",
                    subtitle = "含周次、教师与备注 · Excel / WPS 可直接打开",
                    icon = Icons.Rounded.FileDownload,
                    onClick = { onDismiss(); exportTimetableCsv() }
                )
            }
        }
    }
}

@Composable
private fun ToolboxHeader(selectedWeek: Int, campusLabel: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "课表百宝箱",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = CircleShape
        ) {
            Text(
                text = "第 $selectedWeek 周 · $campusLabel",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun ToolboxSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 2.dp)
    )
}

/**
 * Full-width neutral card used for the agenda lead-in, status-aware tools,
 * the official services entry and the three export exits.
 */
@Composable
private fun ToolboxEntryCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    emphasized: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    Surface(
        onClick = onClick,
        shape = ToolboxCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (emphasized) 1.dp else 0.7.dp,
            color = if (emphasized) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolboxIconSquare(icon = icon, badge = badge)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = if (emphasized) 15.sp else 14.sp,
                    lineHeight = if (emphasized) 20.sp else 19.sp,
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    fontSize = if (emphasized) 12.sp else 11.5.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (trailing != null) {
                Spacer(modifier = Modifier.width(6.dp))
                trailing()
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = if (emphasized) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ToolboxTileRow(items: List<ToolboxTileSpec>) {
    val fontScale = LocalDensity.current.fontScale
    val columns = toolboxColumnCount(fontScale)
    val rows = remember(items, fontScale) { toolboxGridRows(items, fontScale) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowItems.forEach { item ->
                    Surface(
                        onClick = item.onClick,
                        shape = ToolboxCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ToolboxIconSquare(icon = item.icon, badge = item.badge)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = item.title,
                                fontSize = 14.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.subtitle,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                // 末行不足一整行时补等宽占位，保证 1.0×/1.3×、3 或 4 个入口时列宽都与上一行对齐。
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** 大字号阈值：fontScale ≥ 1.2 时百宝箱小卡网格从 4 列降为 2 列（1.0× 保持 4 列）。 */
internal const val TOOLBOX_TWO_COLUMN_FONT_SCALE = 1.2f

internal fun toolboxColumnCount(fontScale: Float): Int =
    if (fontScale >= TOOLBOX_TWO_COLUMN_FONT_SCALE) 2 else 4

/** 把入口按列数切成行：保持原顺序、不丢入口，末行可不满。 */
internal fun <T> toolboxGridRows(items: List<T>, fontScale: Float): List<List<T>> =
    items.chunked(toolboxColumnCount(fontScale))

/**
 * The single shared icon tile grammar: a primaryContainer rounded square with
 * a primary glyph. A real count is drawn as a small solid primary badge pinched
 * to its top-end corner; cards without a real count never get a mint badge.
 */
@Composable
private fun ToolboxIconSquare(icon: ImageVector, badge: String? = null) {
    Box(modifier = Modifier.size(ToolboxIconSize)) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = ToolboxIconShape,
            modifier = Modifier.size(ToolboxIconSize)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        if (badge != null) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 8.dp, y = (-7).dp)
            ) {
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/** Unread campus notices use the semantic error pill, not a decorative tint. */
@Composable
private fun ToolboxNoticeBadge(count: Int) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = CircleShape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "有新公告 $count",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
