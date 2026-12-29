package io.github.rex25415.haiyu.schedule.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.NoticeSeen
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import io.github.rex25415.haiyu.schedule.ui.theme.pressScale

private val ToolboxCardShape = RoundedCornerShape(16.dp)
private val ToolboxTileShape = RoundedCornerShape(14.dp)

/**
 * Coastal Editorial toolbox entry spec. Every entry is a numbered index row
 * or a paper tile with a serif title; there are no per-index tints, no mint
 * icon squares and no decorative badges. Only real counts carry a small tag.
 */
private data class ToolboxTileSpec(
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
    val badge: String? = null
)

/**
 * Schedule toolbox bottom sheet, laid out like the contents page of the
 * Coastal Editorial issue: tide mark + overline + serif masthead, a deep-pine
 * agenda lead card, hairline-ruled index rows with serif folio numbers, and
 * paper tiles with serif short titles. All entries, their order, counts and
 * callbacks are unchanged; 1.0× keeps four tile columns and ≥1.2× drops to two.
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
    onOpenTermWorkload: (() -> Unit)? = null,
    onOpenPracticeCourses: () -> Unit,
    onCopyWeekText: () -> Unit,
    onDismiss: () -> Unit,
    onExportTimetableCsv: (() -> Unit)? = null,
    onShareApp: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val coroutineScope = rememberCoroutineScope()
    val repo = remember(appContext) { AppRepository.getInstance(appContext) }
    val currentSnapshot by repo.state.collectAsStateWithLifecycle()
    // 组合期不读盘：先取内存预热结果；若冷启动预热未完成，再在 IO 线程异步补齐磁盘缓存。
    var cachedFeed by remember(context) { mutableStateOf(CampusOfficialService.peekMemoryFeed()) }
    LaunchedEffect(context) {
        if (cachedFeed == null) {
            cachedFeed = CampusOfficialService.loadCachedFeedOffMain(context)
        }
    }
    val unseenNoticeCount = remember(cachedFeed, currentSnapshot.settings.lastSeenNoticeKeys) {
        NoticeSeen.newNoticeCount(cachedFeed, currentSnapshot.settings.lastSeenNoticeKeys)
    }
    var isExportingCsv by remember { mutableStateOf(false) }
    val exportTimetableCsv: () -> Unit = {
        if (onExportTimetableCsv != null) {
            onDismiss()
            onExportTimetableCsv.invoke()
        } else if (!isExportingCsv) {
            // CB-01：回退分支未接入宿主 scope 时，必须等 IO 导出完成再关闭 Sheet，
            // 否则同帧 onDismiss() 会销毁 Sheet 并立即取消 rememberCoroutineScope()。
            isExportingCsv = true
            val snapshotCopy = repo.state.value
            coroutineScope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) {
                        CsvExporter.exportTimetableCsvAndShare(appContext, snapshotCopy)
                    }
                    Toast.makeText(
                        appContext,
                        if (ok) "已生成课表 CSV，请选择保存或发送" else "导出课表 CSV 失败，请稍后重试",
                        Toast.LENGTH_SHORT
                    ).show()
                } finally {
                    isExportingCsv = false
                    onDismiss()
                }
            }
        }
    }

    val queryRow = listOf(
        ToolboxTileSpec(
            title = "查空教室",
            subtitle = "实时找自习室",
            onClick = { onDismiss(); onOpenEmptyClassroom() }
        ),
        ToolboxTileSpec(
            title = "课程检索",
            subtitle = "搜课跳周学分",
            onClick = { onDismiss(); onOpenCourseSearch() }
        ),
        ToolboxTileSpec(
            title = "空课对比",
            subtitle = "约自习/搭子",
            onClick = { onDismiss(); onOpenFreeSlotMatcher() }
        ),
        ToolboxTileSpec(
            title = "校区作息",
            subtitle = "三校区错峰表",
            onClick = { onDismiss(); onOpenBellSchedule() }
        )
    )

    // 实践课入口由底部独立按钮并入本分区，沿用原回调与数量；仅存在实践课时展示。
    val organizeRow = buildList {
        add(
            ToolboxTileSpec(
                title = "手动加课",
                subtitle = "补录辅修排课",
                onClick = { onDismiss(); onOpenAddCourse() }
            )
        )
        add(
            ToolboxTileSpec(
                title = "假期调休",
                subtitle = "节假日搬整天",
                onClick = { onDismiss(); onOpenHolidayShift() }
            )
        )
        add(
            ToolboxTileSpec(
                title = "同班分享",
                subtitle = "分享码互导入",
                onClick = { onDismiss(); onOpenShareCode() }
            )
        )
        if (practiceCount > 0) {
            add(
                ToolboxTileSpec(
                    title = "实践课",
                    subtitle = "整周集中安排",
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

    // 全局连续刊物卷号（消除 5 处重复「01」），同时自动兼容实践课/负荷盘点/分享入口是否展示。
    val dynamicCount = if (onOpenTermWorkload != null) 3 else 2
    val queryStartIdx = dynamicCount + 1
    val officialIdx = queryStartIdx + queryRow.size
    val organizeStartIdx = officialIdx + 1
    val exportStartIdx = organizeStartIdx + organizeRow.size
    fun folio(number: Int): String = number.toString().padStart(2, '0')

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = EditorialSheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { EditorialDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 2.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ToolboxHeader(selectedWeek = selectedWeek, campusLabel = campusLabel)

            // 深松绿渐变封面卡：唯一使用重色的入口，serif 标题 + 潮汐线 + 箭形按钮。
            ToolboxAgendaLeadCard(onClick = { onDismiss(); onOpenAgenda() })

            // 状态感知入口：发丝线分隔的纸面索引列表，全局连续 serif 卷号。
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolboxSectionTitle("动态与存档")
                ToolboxIndexGroup {
                    ToolboxIndexRow(
                        index = folio(1),
                        title = "调课动态",
                        subtitle = if (recentChangeCount > 0) {
                            "查看调课、换教室与考试变更明细"
                        } else {
                            "同步后自动记录调课、换教室与考试安排变化"
                        },
                        badge = recentChangeCount.takeIf { it > 0 }?.let { "$it 项" },
                        onClick = { onDismiss(); onOpenSyncChangeCenter() }
                    )
                    EditorialHairline(modifier = Modifier.padding(horizontal = 15.dp))
                    ToolboxIndexRow(
                        index = folio(2),
                        title = "历史学期课表",
                        subtitle = if (archivedTimetableCount > 0) {
                            "已留存 $archivedTimetableCount 个学期"
                        } else {
                            "暂无历史学期 · 切换学期时自动留存"
                        },
                        badge = archivedTimetableCount.takeIf { it > 0 }?.let { "$it 个" },
                        onClick = { onDismiss(); onOpenTimetableArchive() }
                    )
                    if (onOpenTermWorkload != null) {
                        EditorialHairline(modifier = Modifier.padding(horizontal = 15.dp))
                        ToolboxIndexRow(
                            index = folio(3),
                            title = "本学期学业负荷与考核盘点",
                            subtitle = "总学分 · 考试课 vs 考查课清单 · 最忙周分布",
                            onClick = { onDismiss(); onOpenTermWorkload() }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolboxSectionTitle("校园常用查询")
                ToolboxTileRow(queryRow, startIndex = queryStartIdx)
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolboxSectionTitle("官方服务与公告")
                ToolboxIndexGroup {
                    ToolboxIndexRow(
                        index = folio(officialIdx),
                        title = "广海官方服务与教务公告",
                        subtitle = "教务考核/选课公告 · 官方校历 · 一网通办 · 后勤",
                        trailing = noticeTrailing,
                        onClick = { onDismiss(); onOpenCampusServices() }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolboxSectionTitle("课表打理与互传")
                ToolboxTileRow(organizeRow, startIndex = organizeStartIdx)
            }

            // 导出与复制入口收拢到同一分区，三枚出口使用同一种发丝线索引行语法。
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolboxSectionTitle("导出与分享")
                ToolboxIndexGroup {
                    ToolboxIndexRow(
                        index = folio(exportStartIdx),
                        title = "导出长图",
                        subtitle = "含期末考场图",
                        onClick = { onDismiss(); onExportWeekImage() }
                    )
                    EditorialHairline(modifier = Modifier.padding(horizontal = 15.dp))
                    ToolboxIndexRow(
                        index = folio(exportStartIdx + 1),
                        title = "复制本周课表文本",
                        subtitle = "纯文本，一键复制后可直接粘贴",
                        onClick = { onDismiss(); onCopyWeekText() }
                    )
                    EditorialHairline(modifier = Modifier.padding(horizontal = 15.dp))
                    ToolboxIndexRow(
                        index = folio(exportStartIdx + 2),
                        title = "导出课表 CSV",
                        subtitle = if (isExportingCsv) "正在生成 CSV…" else "含周次、教师与备注 · Excel / WPS 可直接打开",
                        onClick = { exportTimetableCsv() }
                    )
                    if (onShareApp != null) {
                        EditorialHairline(modifier = Modifier.padding(horizontal = 15.dp))
                        ToolboxIndexRow(
                            index = folio(exportStartIdx + 3),
                            title = "分享海屿空间给同学",
                            subtitle = "扫码直达下载页，或直接传安装包 (.apk)",
                            onClick = { onDismiss(); onShareApp() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolboxHeader(selectedWeek: Int, campusLabel: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HaiyuTideMark(
                modifier = Modifier.width(26.dp).height(10.dp),
                color = MaterialTheme.colorScheme.primary,
                alpha = 0.9f,
                strokeWidth = 1.1.dp
            )
            Spacer(modifier = Modifier.width(6.dp))
            EditorialOverline(
                text = "海屿空间 · 索引",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f))
            ) {
                Text(
                    text = "第 $selectedWeek 周 · $campusLabel",
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "课表百宝箱",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(modifier = Modifier.height(10.dp))
        EditorialHairline()
    }
}

/** 小节眉题：letterspaced overline + 延伸到行尾的发丝线，像目录的分节尺。 */
@Composable
private fun ToolboxSectionTitle(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EditorialOverline(text = text, color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(HaiyuEditorial.Hairline)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        )
    }
}

/**
 * 主入口「今日与本周议程」：深松绿渐变封面卡（暗色为 primaryContainer 夜潮深绿），
 * 小 overline + serif 标题 + 说明 + 纸感箭头与品牌潮汐线。整卡是一个可点按钮。
 */
@Composable
private fun ToolboxAgendaLeadCard(onClick: () -> Unit) {
    val isDark = MaterialTheme.colorScheme.isDarkSurfaceScheme()
    val startBg = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    val endBg = if (isDark) {
        lerp(MaterialTheme.colorScheme.primaryContainer, Color.Black, 0.18f)
    } else {
        lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.24f)
    }
    val fgColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
    val shape = RoundedCornerShape(HaiyuEditorial.CardRadius)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactionSource)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(startBg, endBg)))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = "打开今日与本周议程",
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                EditorialOverline(text = "海屿日程", color = fgColor.copy(alpha = 0.78f))
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = "今日与本周议程",
                    fontFamily = FontFamily.Serif,
                    fontSize = 20.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = fgColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "课程 · 考试 · DDL 按时间排好",
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = fgColor.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                val arrowShape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(arrowShape)
                        .background(fgColor.copy(alpha = 0.12f))
                        .border(1.dp, fgColor.copy(alpha = 0.24f), arrowShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                HaiyuTideMark(
                    modifier = Modifier.width(48.dp).height(16.dp),
                    color = fgColor,
                    alpha = 0.6f,
                    strokeWidth = 1.2.dp
                )
            }
        }
    }
}

/** 一沓纸面索引行：圆角纸卡 + 发丝描边，行与行之间由 [EditorialHairline] 分隔。 */
@Composable
private fun ToolboxIndexGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = ToolboxCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

/**
 * 全宽索引行：左侧 serif 卷号，中间 serif 标题 + 无衬线说明，尾部为真实计数标签 /
 * 未读公告徽标与细箭头。整行由 clickable 合并语义，标题与说明不会被拆散。
 */
@Composable
private fun ToolboxIndexRow(
    index: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    badge: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                role = Role.Button,
                onClickLabel = title,
                onClick = onClick
            )
            .padding(start = 15.dp, end = 11.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = index,
            fontFamily = FontFamily.Serif,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.4.sp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.86f),
            maxLines = 1,
            softWrap = false,
            // 卷号只是版式索引，读屏从标题开始即可，不额外朗读「零一」。
            modifier = Modifier
                .width(26.dp)
                .padding(top = 2.dp)
                .clearAndSetSemantics { }
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = FontFamily.Serif,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (badge != null || trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 1.dp)
            ) {
                if (badge != null) ToolboxCountTag(badge)
                if (badge != null && trailing != null) Spacer(modifier = Modifier.width(6.dp))
                if (trailing != null) trailing()
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
    }
}

/**
 * 2×2 / 4 列纸面入口：去掉薄荷图标方块，改 serif 卷号 + 大号 serif 短标题 +
 * 小号说明；行内等高（IntrinsicSize.Min + fillMaxHeight），真实计数才带小标签。
 */
@Composable
private fun ToolboxTileRow(
    items: List<ToolboxTileSpec>,
    startIndex: Int = 1
) {
    val fontScale = LocalDensity.current.fontScale
    val columns = toolboxColumnCount(fontScale)
    val rows = remember(items, fontScale) {
        toolboxGridRows(items.mapIndexed { index, spec -> index to spec }, fontScale)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                rowItems.forEach { (flatIndex, item) ->
                    val tileInteraction = remember(item.title, flatIndex) { MutableInteractionSource() }
                    Surface(
                        onClick = item.onClick,
                        interactionSource = tileInteraction,
                        shape = ToolboxTileShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            HaiyuEditorial.Hairline,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .pressScale(tileInteraction)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 9.dp, vertical = 10.dp)
                        ) {
                            // 统一顶部行最小高 20dp，确保带计数徽标（如「5 门」）的卡片标题与同行绝对齐平。
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = (startIndex + flatIndex).toString().padStart(2, '0'),
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Normal,
                                    letterSpacing = 0.3.sp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.clearAndSetSemantics { }
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                if (item.badge != null) {
                                    ToolboxCountTag(item.badge, compact = true)
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = item.title,
                                fontFamily = FontFamily.Serif,
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.subtitle,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
 * 真实计数标签：primary 8% 纸面染色 + 发丝描边的小方签，只承担数量信息，
 * 不再用图标角上的实心圆徽章；没有真实计数时调用方不绘制任何标签。
 */
@Composable
private fun ToolboxCountTag(
    text: String,
    compact: Boolean = false
) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        contentColor = MaterialTheme.colorScheme.primary,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
    ) {
        Text(
            text = text,
            fontSize = if (compact) 10.sp else 10.5.sp,
            lineHeight = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                horizontal = if (compact) 5.dp else 6.dp,
                vertical = if (compact) 1.dp else 2.dp
            )
        )
    }
}

/** Unread campus notices use the semantic error badge, not a decorative tint. */
@Composable
private fun ToolboxNoticeBadge(count: Int) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .background(MaterialTheme.colorScheme.error, RoundedCornerShape(999.dp))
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
