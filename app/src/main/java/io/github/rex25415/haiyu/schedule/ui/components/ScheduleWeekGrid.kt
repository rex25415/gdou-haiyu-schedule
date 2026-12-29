package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.CourseOverlapCluster
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedCourseTime
import io.github.rex25415.haiyu.schedule.data.ResolvedExamGridBlock
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GridRowDensity
import io.github.rex25415.haiyu.schedule.ui.theme.CourseCardPalette
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.coursePaletteFor
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.theme.pressScale
import io.github.rex25415.haiyu.schedule.ui.screens.weekGridContentFontScale
import java.time.LocalDate

private data class WeekDayCellData(
    val outWeekCourses: List<CourseItem>,
    val activeClusters: List<CourseOverlapCluster>
)

/**
 * Round 12 周网格时间栏规格：只收敛浅色可读性，不改行高/列数/结构。
 *
 * - 结束时间原为 `onSurfaceVariant.copy(alpha = 0.62f)`（Mint Light 纸底合成后约 2.76:1，低于小字 4.5:1）；
 *   现统一 0.90f（纸底约 5.01:1，深色更高），与起始时间只保留一档透明度差。
 * - 时间字号 8.5→9.5sp（紧凑行 8→9sp），行高 10→11.5sp（紧凑 9→10.5sp）；时间列仍 36dp 起，
 *   等宽 `HH:mm` 约 31dp 不换行，1.15× 封顶下仍在公式扩宽后的列宽内。
 * - 大课间“午/晚”8.5→9.5sp、alpha 0.68→0.85f（纸底/课间带合成后 ≥4.7:1）。
 */
internal val WEEK_GRID_CONFLICT_COLOR: Color = haiyuSemanticColors(isDark = false).conflictAccent

internal const val WEEK_GRID_TIME_END_ALPHA = 0.90f
internal const val WEEK_GRID_BREAK_LABEL_ALPHA = 0.85f
internal const val WEEK_GRID_BREAK_LABEL_FONT_SIZE_SP = 9.5f
internal const val WEEK_GRID_BREAK_LABEL_LINE_HEIGHT_SP = 10.5f

internal data class WeekGridTimeRailSpec(
    val timeFontSizeSp: Float,
    val endTimeFontSizeSp: Float,
    val timeLineHeightSp: Float,
    val endTimeAlpha: Float
)

internal fun weekGridTimeRailSpec(isTightRow: Boolean): WeekGridTimeRailSpec =
    if (isTightRow) {
        WeekGridTimeRailSpec(
            timeFontSizeSp = 9f,
            endTimeFontSizeSp = 8.2f,
            timeLineHeightSp = 10.5f,
            endTimeAlpha = WEEK_GRID_TIME_END_ALPHA
        )
    } else {
        WeekGridTimeRailSpec(
            timeFontSizeSp = 9.5f,
            endTimeFontSizeSp = 8.7f,
            timeLineHeightSp = 11.5f,
            endTimeAlpha = WEEK_GRID_TIME_END_ALPHA
        )
    }

/**
 * 结束时间仅在时间栏高度足够容纳「节号 + 起始 + 结束」三行时显示，避免紧凑行/放大字号下溢出。
 * 紧凑行（isTightRow）随局部 fontScale 放大阈值（原固定 37dp 在大字号紧凑行可能不够）；
 * 非紧凑行固定 37dp。7 列 1.0×/1.15× 仅影响是否显示末行，不影响任何时间文本是否换行。
 */
internal fun shouldShowWeekGridEndTime(
    rowHeightDp: Float,
    isTightRow: Boolean,
    fontScale: Float
): Boolean {
    val requiredDp = if (isTightRow) 37f * fontScale.coerceAtLeast(1f) else 37f
    return rowHeightDp >= requiredDp
}

/**
 * 考试卡顶部徽标的两个原子片段：`考试` 与完整开始时间（如 `10:10`）。
 * 拆成独立片段交给 FlowRow：宽度足够时同一行紧凑显示（1.0× 默认），放不下时时间整体换到第二行，
 * 绝不把 `10:10` 从中间硬裁成 `10:1`。每个片段自身 `softWrap = false, maxLines = 1` 并带
 * `TextOverflow.Ellipsis`，极端窄宽下也只会出现省略号，不会无提示丢字。
 */
internal const val WEEK_GRID_EXAM_BADGE_LABEL = "考试"

internal fun weekGridExamBadgeParts(startTime: String): List<String> =
    listOf(WEEK_GRID_EXAM_BADGE_LABEL, startTime)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekGridExamBadge(
    startTime: String,
    accent: Color,
    onAccent: Color,
    fgColor: Color
) {
    val parts = weekGridExamBadgeParts(startTime)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Surface(
            color = accent,
            shape = RoundedCornerShape(4.dp)
        ) {
            Text(
                text = parts.first(),
                fontSize = 8.sp,
                lineHeight = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
                color = onAccent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
            )
        }
        parts.drop(1).forEach { part ->
            Text(
                text = part,
                fontSize = 8.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun WeekGridScheduleView(
    coursesByDay: Map<Int, List<CourseItem>>,
    hasAnyWeekendCourse: Boolean,
    maxGridSection: Int,
    weekExams: List<ResolvedExamGridBlock>,
    resolvedTimeMap: Map<String, ResolvedCourseTime>,
    pinnedKeys: Set<String>,
    selectedWeek: Int,
    today: LocalDate,
    activeSectionNumber: Int?,
    nowMinuteOfDay: Int = -1,
    startDateStr: String,
    campus: GdouCampus,
    rowDensity: GridRowDensity,
    showWeekend: Boolean,
    showNonCurrentWeek: Boolean,
    isDark: Boolean,
    backgroundBitmap: ImageBitmap?,
    cardAlpha: Float,
    onCourseClick: (CourseItem) -> Unit,
    onExamClick: (ResolvedExamGridBlock) -> Unit,
    onConflictClusterClick: (day: Int, overlappedCourses: List<CourseItem>) -> Unit,
    onEmptyCellClick: (day: Int, section: Int) -> Unit,
    onDayHeaderClick: ((day: Int) -> Unit)? = null
) {
    val semantic = haiyuSemanticColors(isDark)
    val dayCount = if (showWeekend || hasAnyWeekendCourse) 7 else 5
    val slots = remember(campus, maxGridSection) { GdouTimeRules.slotsForCampus(campus, maxGridSection) }
    val slotRanges = remember(slots) {
        slots.map { slot ->
            val st = GdouTimeRules.parseLocalTime(slot.startTime)
            val et = GdouTimeRules.parseLocalTime(slot.endTime)
            Triple(slot.number, st.hour * 60 + st.minute, et.hour * 60 + et.minute)
        }
    }
    val weekDates = remember(startDateStr, selectedWeek) {
        GdouTimeRules.getWeekDates(startDateStr, selectedWeek)
    }
    val weekContainsToday = remember(weekDates, today) { weekDates.any { it == today } }
    val resolvedActiveSection = if (weekContainsToday) activeSectionNumber else null

    // v5 大字号适配：周网格内容字号由局部 Density 封顶 1.15×（见 weekGridContentFontScale）。
    // 7 等分列宽不再被 1.3× / 2.0× 撑爆到「2 行即…」；dp 尺寸、点击、冲突回调与 1.0× 视觉均不变。
    // 大字号默认进入日视图；只有用户手动切回周视图时才会走到这里，上方另有「切到日视图」提示。
    val outerDensity = LocalDensity.current
    val fontScale = weekGridContentFontScale(outerDensity.fontScale).coerceIn(1f, 1.45f)
    val baseTimeW = if (dayCount == 7) 36f else 42f
    val timeColumnWidth = (baseTimeW * (1f + (fontScale - 1f) * 0.65f)).dp
    val breakGap = (rowDensity.breakGapDp * (1f + (fontScale - 1f) * 0.35f)).dp
    val totalBreaks = (if (slots.size > 4) 1 else 0) + (if (slots.size > 8) 1 else 0)

    val baseTextStyle = LocalTextStyle.current
    val tightTextStyle = remember(baseTextStyle) {
        baseTextStyle.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
    }
    // 行时间用等宽数字（tabular figures），让 08:10 / 09:00 在同一列上下对齐。
    val tabularTimeStyle = remember(tightTextStyle) {
        tightTextStyle.copy(fontFeatureSettings = "tnum")
    }

    // Precompute week placement across all 7 days once per week/toggle instead of 7 separate scans
    val weekColumnsData = remember(coursesByDay, dayCount, selectedWeek, showNonCurrentWeek, pinnedKeys) {
        (1..dayCount).map { day ->
            val allDay = coursesByDay[day].orEmpty()
            val inWeek = allDay.filter { selectedWeek in it.weeks }
            val activeClusters = GdouTimeRules.groupOverlappingCourses(inWeek, pinnedKeys)
            val outWeek = if (showNonCurrentWeek) {
                val placed = mutableListOf<CourseItem>()
                val candidates = allDay
                    .filter { selectedWeek !in it.weeks }
                    .sortedBy { c -> c.weeks.minOfOrNull { kotlin.math.abs(it - selectedWeek) } ?: 99 }
                for (candidate in candidates) {
                    val hitsInWeek = inWeek.any { active ->
                        active.startSection <= candidate.endSection && candidate.startSection <= active.endSection
                    }
                    val hitsOutWeek = placed.any { prev ->
                        prev.startSection <= candidate.endSection && candidate.startSection <= prev.endSection
                    }
                    if (!hitsInWeek && !hitsOutWeek) placed.add(candidate)
                }
                placed
            } else {
                emptyList()
            }
            WeekDayCellData(outWeekCourses = outWeek, activeClusters = activeClusters)
        }
    }
    val examsByDay = remember(weekExams) { weekExams.groupBy { it.dayOfWeek } }

    CompositionLocalProvider(
        LocalDensity provides Density(density = outerDensity.density, fontScale = fontScale)
    ) {
            Column(modifier = Modifier.fillMaxSize()) {
        // Coastal Editorial 日期头：左侧月份 overline + 短刻线，星期小号 letterspaced，
        // 日期数字用 serif；今天用深松绿实心小圆承托（暗色自动跟随 primary / onPrimary）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(top = 1.dp, bottom = 3.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(timeColumnWidth),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                EditorialOverline(
                    text = "${weekDates.first().monthValue}月",
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(HaiyuEditorial.Hairline)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                )
            }
            for (day in 1..dayCount) {
                val date = weekDates[day - 1]
                val isToday = date == today
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (onDayHeaderClick != null) {
                                Modifier.clickable(
                                    role = Role.Button,
                                    onClickLabel = "查看${GdouTimeRules.dayOfWeekLabel(day)}日课",
                                    onClick = { onDayHeaderClick(day) }
                                )
                            } else Modifier
                        )
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = GdouTimeRules.dayOfWeekLabel(day),
                        fontSize = if (dayCount == 7) 10.sp else 10.5.sp,
                        // 明确行高：否则会继承正文的 24sp 行高，白白把周网格表头撑高约 11dp。
                        lineHeight = 12.sp,
                        letterSpacing = if (dayCount == 7) 0.6.sp else 1.sp,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    val dateCircleSize = (23f * fontScale).dp
                    Box(
                        modifier = Modifier
                            .size(dateCircleSize)
                            .clip(CircleShape)
                            .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${date.dayOfMonth}",
                            fontFamily = FontFamily.Serif,
                            fontSize = if (dayCount == 7) 14.sp else 15.sp,
                            lineHeight = 17.sp,
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Scrollable Grid Body
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewportHeightDp = maxHeight.value
            val colWidth = ((maxWidth - timeColumnWidth - 3.dp) / dayCount).coerceAtLeast(0.dp)
            val canSideBySide = colWidth >= 96.dp
            val rowHeight = if (rowDensity == GridRowDensity.COMPACT && viewportHeightDp > 200f) {
                val availableForSlots = viewportHeightDp - breakGap.value * totalBreaks - 4f
                (availableForSlots / slots.size.coerceAtLeast(1)).coerceIn(33f, 48f).dp
            } else {
                (rowDensity.baseRowDp * (1f + (fontScale - 1f) * 0.45f)).dp
            }
            val totalGridHeight = rowHeight * slots.size + breakGap * totalBreaks
            val isTightRow = rowHeight < 46.dp
            val timeRailSpec = weekGridTimeRailSpec(isTightRow)

            fun yOffsetForSection(section: Int): Dp {
                val breaksBefore = (if (section > 4) 1 else 0) + (if (section > 8) 1 else 0)
                return rowHeight * (section - 1) + breakGap * breaksBefore
            }

            fun heightForSpan(startSection: Int, endSection: Int): Dp {
                val top = yOffsetForSection(startSection)
                val bottom = yOffsetForSection(endSection) + rowHeight
                return bottom - top
            }

            // Compute exact Y offset for today's live time indicator line (only during school hours)
            val nowLineYDp: Dp? = remember(weekContainsToday, nowMinuteOfDay, slotRanges, rowHeight, breakGap) {
                if (!weekContainsToday || nowMinuteOfDay < 0 || slotRanges.isEmpty()) return@remember null
                val firstStart = slotRanges.first().second
                val lastEnd = slotRanges.last().third
                if (nowMinuteOfDay < firstStart - 15 || nowMinuteOfDay > lastEnd + 15) return@remember null
                val clamped = nowMinuteOfDay.coerceIn(firstStart, lastEnd)
                for (i in slotRanges.indices) {
                    val (num, st, et) = slotRanges[i]
                    if (clamped in st..et) {
                        val frac = ((clamped - st).toFloat() / (et - st).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        return@remember yOffsetForSection(num) + rowHeight * frac
                    }
                    if (i < slotRanges.lastIndex) {
                        val (nextNum, nextSt, _) = slotRanges[i + 1]
                        if (clamped in et..nextSt) {
                            val prevBottom = yOffsetForSection(num) + rowHeight
                            val nextTop = yOffsetForSection(nextNum)
                            val frac = ((clamped - et).toFloat() / (nextSt - et).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                            return@remember prevBottom + (nextTop - prevBottom) * frac
                        }
                    }
                }
                null
            }
            // 细线网格：横向课节线与纵向日列线都用 outlineVariant 的低透明发丝线。
            val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.22f else 0.30f)
            val columnLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.14f else 0.17f)
            val breakBandColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = if (isDark) 0.55f else 0.5f)
            val nowIndicatorColor = MaterialTheme.colorScheme.primary

            if (backgroundBitmap != null) {
                Image(
                    bitmap = backgroundBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (isDark) Color.Black.copy(alpha = 0.42f)
                            else Color.White.copy(alpha = 0.28f)
                        )
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(end = 3.dp, bottom = if (rowDensity == GridRowDensity.COMPACT) 12.dp else 32.dp)
            ) {
                Column(modifier = Modifier.width(timeColumnWidth)) {
                    slots.forEach { slot ->
                        val isCurrentSlot = resolvedActiveSection == slot.number
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (isCurrentSlot) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.22f else 0.14f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "${slot.number}",
                                        fontFamily = FontFamily.Serif,
                                        fontSize = if (isTightRow) 11.5.sp else 12.sp,
                                        lineHeight = if (isTightRow) 12.5.sp else 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = "${slot.number}",
                                    fontFamily = FontFamily.Serif,
                                    fontSize = if (isTightRow) 11.5.sp else 12.5.sp,
                                    lineHeight = if (isTightRow) 12.5.sp else 14.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
                                )
                            }
                            Spacer(modifier = Modifier.height(if (isTightRow) 0.5.dp else 1.5.dp))
                            Text(
                                text = slot.startTime,
                                fontSize = timeRailSpec.timeFontSizeSp.sp,
                                lineHeight = timeRailSpec.timeLineHeightSp.sp,
                                style = tabularTimeStyle,
                                maxLines = 1,
                                softWrap = false,
                                fontWeight = if (isCurrentSlot) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isCurrentSlot) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (shouldShowWeekGridEndTime(rowHeight.value, isTightRow, fontScale)) {
                                Text(
                                    text = slot.endTime,
                                    fontSize = timeRailSpec.endTimeFontSizeSp.sp,
                                    lineHeight = timeRailSpec.timeLineHeightSp.sp,
                                    style = tabularTimeStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                    fontWeight = FontWeight.Normal,
                                    color = if (isCurrentSlot) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = timeRailSpec.endTimeAlpha)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = timeRailSpec.endTimeAlpha)
                                    }
                                )
                            }
                        }
                        if (slot.number == 4 || slot.number == 8) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(breakGap)
                                    .background(breakBandColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (slot.number == 4) "午" else "晚",
                                    fontSize = WEEK_GRID_BREAK_LABEL_FONT_SIZE_SP.sp,
                                    lineHeight = WEEK_GRID_BREAK_LABEL_LINE_HEIGHT_SP.sp,
                                    letterSpacing = 0.4.sp,
                                    style = tightTextStyle,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = WEEK_GRID_BREAK_LABEL_ALPHA),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                for (dayIdx in 0 until dayCount) {
                    val day = dayIdx + 1
                    val isTodayCol = weekDates[dayIdx] == today
                    val dayData = weekColumnsData[dayIdx]
                    val outWeekCourses = dayData.outWeekCourses
                    val activeClusters = dayData.activeClusters

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(totalGridHeight)
                            .then(
                                if (isTodayCol && backgroundBitmap == null) {
                                    Modifier.background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.09f else 0.058f)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .drawBehind {
                                // Single canvas pass replaces ~84 HorizontalDivider composables per week page!
                                val strokePx = 0.5.dp.toPx()
                                val rowPx = rowHeight.toPx()
                                val gapPx = breakGap.toPx()
                                if (isTodayCol) {
                                    drawLine(
                                        color = nowIndicatorColor.copy(alpha = if (isDark) 0.55f else 0.35f),
                                        start = Offset(0f, 1.dp.toPx()),
                                        end = Offset(size.width, 1.dp.toPx()),
                                        strokeWidth = 1.6.dp.toPx()
                                    )
                                }
                                var y = 0f
                                for (slot in slots) {
                                    y += rowPx
                                    drawLine(
                                        color = gridLineColor,
                                        start = Offset(0f, y - strokePx * 0.5f),
                                        end = Offset(size.width, y - strokePx * 0.5f),
                                        strokeWidth = strokePx
                                    )
                                    if (slot.number == 4 || slot.number == 8) {
                                        drawRect(
                                            color = breakBandColor,
                                            topLeft = Offset(0f, y),
                                            size = Size(size.width, gapPx)
                                        )
                                        y += gapPx
                                    }
                                }
                                // 日列之间的纵向发丝线，让整个周表像一页排好栏线的周历。
                                drawLine(
                                    color = columnLineColor,
                                    start = Offset(0.6f, 0f),
                                    end = Offset(0.6f, size.height),
                                    strokeWidth = strokePx
                                )
                                // 当前时间贯穿线画在课块层之下（drawBehind），避免 1.3× 大字号下横穿房号文字。
                                if (nowLineYDp != null) {
                                    val lineY = nowLineYDp.toPx().coerceIn(2f, size.height - 2f)
                                    if (isTodayCol) {
                                        drawLine(
                                            color = nowIndicatorColor.copy(alpha = 0.88f),
                                            start = Offset(0f, lineY),
                                            end = Offset(size.width, lineY),
                                            strokeWidth = 1.8.dp.toPx()
                                        )
                                    } else {
                                        drawLine(
                                            color = nowIndicatorColor.copy(alpha = if (isDark) 0.22f else 0.18f),
                                            start = Offset(0f, lineY),
                                            end = Offset(size.width, lineY),
                                            strokeWidth = 1.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                                        )
                                    }
                                }
                            }
                            .then(
                                if (isTodayCol && nowLineYDp != null) {
                                    Modifier.drawWithContent {
                                        drawContent()
                                        // 左缘 3.2dp 圆点 + 淡光环锚定当前时刻（不侵入课块文字区域），满课列也能迅速定位。
                                        val lineY = nowLineYDp.toPx().coerceIn(3f, size.height - 3f)
                                        val dotRadius = 3.2.dp.toPx()
                                        drawCircle(
                                            color = nowIndicatorColor.copy(alpha = 0.22f),
                                            radius = dotRadius * 1.9f,
                                            center = Offset(dotRadius, lineY)
                                        )
                                        drawCircle(
                                            color = nowIndicatorColor,
                                            radius = dotRadius,
                                            center = Offset(dotRadius, lineY)
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
                    ) {

                        Column(modifier = Modifier.fillMaxSize()) {
                            slots.forEach { slot ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(rowHeight)
                                        .clickable(
                                            onClickLabel = "在${GdouTimeRules.dayOfWeekLabel(day)}第 ${slot.number} 节添加课程"
                                        ) { onEmptyCellClick(day, slot.number) }
                                )
                                if (slot.number == 4 || slot.number == 8) {
                                    Spacer(modifier = Modifier.height(breakGap))
                                }
                            }
                        }

                        val cardHorizMargin = if (dayCount == 5) 1.5.dp else 0.8.dp
                        outWeekCourses.forEach { course ->
                            val clampedStart = course.startSection.coerceIn(1, slots.size)
                            val clampedEnd = course.endSection.coerceIn(clampedStart, slots.size)
                            val span = (clampedEnd - clampedStart + 1)
                            val topOffset = yOffsetForSection(clampedStart)
                            val blockHeight = heightForSpan(clampedStart, clampedEnd)
                            // Quiet Mint preview: only a hollow dashed outline + the course title.
                            // No palette / resolved-time lookups are needed for a title-only ghost card.
                            val previewMaxLines = if (span <= 1 && rowHeight < 44.dp) 1 else 2
                            WeekGridOutOfWeekCourseCard(
                                courseName = course.name,
                                dayCount = dayCount,
                                rowDensity = rowDensity,
                                maxTitleLines = previewMaxLines,
                                tightTextStyle = tightTextStyle,
                                hasBackgroundImage = backgroundBitmap != null,
                                cardAlpha = cardAlpha,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(blockHeight)
                                    .offset(y = topOffset)
                                    .padding(horizontal = cardHorizMargin, vertical = 1.5.dp),
                                onClick = { onCourseClick(course) }
                            )
                        }

                        activeClusters.forEach { cluster ->
                            if (!cluster.hasConflict) {
                                val course = cluster.courses.first()
                                val clampedStart = course.startSection.coerceIn(1, slots.size)
                                val clampedEnd = course.endSection.coerceIn(clampedStart, slots.size)
                                val span = (clampedEnd - clampedStart + 1)
                                val topOffset = yOffsetForSection(clampedStart)
                                val blockHeight = heightForSpan(clampedStart, clampedEnd)
                                val resolved = resolvedTimeMap[course.id] ?: GdouTimeRules.resolveCourseTime(course, campus)
                                val palette = coursePaletteFor(course.colorIndex, isDark)
                                WeekGridCourseCard(
                                    course = course,
                                    resolved = resolved,
                                    palette = palette,
                                    isDark = isDark,
                                    conflictCount = 0,
                                    showInlineConflictTag = false,
                                    dayCount = dayCount,
                                    span = span,
                                    rowDensity = rowDensity,
                                    fontScale = fontScale,
                                    cardAlpha = cardAlpha,
                                    tightTextStyle = tightTextStyle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(blockHeight)
                                        .offset(y = topOffset)
                                        .padding(horizontal = cardHorizMargin, vertical = 1.5.dp),
                                    onClick = { onCourseClick(course) }
                                )
                            } else if (canSideBySide) {
                                val count = cluster.courses.size.coerceAtMost(3)
                                val subW = colWidth / count
                                cluster.courses.take(count).forEachIndexed { idx, course ->
                                    val clampedStart = course.startSection.coerceIn(1, slots.size)
                                    val clampedEnd = course.endSection.coerceIn(clampedStart, slots.size)
                                    val span = (clampedEnd - clampedStart + 1)
                                    val topOffset = yOffsetForSection(clampedStart)
                                    val blockHeight = heightForSpan(clampedStart, clampedEnd)
                                    val resolved = resolvedTimeMap[course.id] ?: GdouTimeRules.resolveCourseTime(course, campus)
                                    val palette = coursePaletteFor(course.colorIndex, isDark)
                                    WeekGridCourseCard(
                                        course = course,
                                        resolved = resolved,
                                        palette = palette,
                                        isDark = isDark,
                                        conflictCount = if (idx == count - 1 && cluster.courses.size > count) cluster.courses.size else 0,
                                        showInlineConflictTag = true,
                                        dayCount = 7,
                                        span = span,
                                        rowDensity = rowDensity,
                                        fontScale = fontScale,
                                        cardAlpha = cardAlpha,
                                        tightTextStyle = tightTextStyle,
                                        modifier = Modifier
                                            .width(subW)
                                            .height(blockHeight)
                                            .offset(x = subW * idx, y = topOffset)
                                            .padding(1.dp),
                                        onClick = { onConflictClusterClick(day, cluster.courses) }
                                    )
                                }
                            } else {
                                val primary = cluster.courses.first()
                                val secondary = cluster.courses[1]
                                val clampedStart = cluster.minStartSection.coerceIn(1, slots.size)
                                val clampedEnd = cluster.maxEndSection.coerceIn(clampedStart, slots.size)
                                val span = (clampedEnd - clampedStart + 1)
                                val topOffset = yOffsetForSection(clampedStart)
                                val blockHeight = heightForSpan(clampedStart, clampedEnd)
                                val primaryResolved = resolvedTimeMap[primary.id] ?: GdouTimeRules.resolveCourseTime(primary, campus)
                                val primaryPalette = coursePaletteFor(primary.colorIndex, isDark)
                                val secondaryPalette = coursePaletteFor(secondary.colorIndex, isDark)

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(blockHeight)
                                        .offset(y = topOffset)
                                        .padding(1.2.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = secondaryPalette.container.copy(alpha = cardAlpha),
                                        border = BorderStroke(1.dp, haiyuSemanticColors(isDark).conflictAccent.copy(alpha = 0.72f)),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 3.5.dp, top = 3.5.dp)
                                    ) {}
                                    WeekGridCourseCard(
                                        course = primary,
                                        resolved = primaryResolved,
                                        palette = primaryPalette,
                                        isDark = isDark,
                                        conflictCount = cluster.courses.size,
                                        showInlineConflictTag = false,
                                        dayCount = dayCount,
                                        span = span,
                                        rowDensity = rowDensity,
                                        fontScale = fontScale,
                                        cardAlpha = cardAlpha,
                                        tightTextStyle = tightTextStyle,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(end = 3.dp, bottom = 3.dp),
                                        onClick = { onConflictClusterClick(day, cluster.courses) }
                                    )
                                }
                            }
                        }

                        examsByDay[day].orEmpty().forEach { exBlock ->
                            val clampedStart = exBlock.startSection.coerceIn(1, slots.size)
                            val clampedEnd = exBlock.endSection.coerceIn(clampedStart, slots.size)
                            val topOffset = yOffsetForSection(clampedStart)
                            val blockHeight = heightForSpan(clampedStart, clampedEnd)
                            val examBg = semantic.examContainer.copy(alpha = cardAlpha)
                            val examFg = semantic.examOnContainer
                            val examAccent = semantic.examAccent
                            val examOnAccent = semantic.examOnAccent
                            val examInteraction = remember(exBlock.exam.id, exBlock.startTime) { MutableInteractionSource() }
                            val examA11y = buildString {
                                append("考试，").append(exBlock.exam.courseName)
                                append("，").append(exBlock.startTime).append(" 开始")
                                append("，").append(exBlock.exam.location.ifBlank { "考场待定" })
                                if (exBlock.exam.seatNumber.isNotBlank()) {
                                    append("，座位 ").append(exBlock.exam.seatNumber)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = examBg,
                                border = BorderStroke(1.dp, examAccent.copy(alpha = if (isDark) 0.65f else 0.52f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(blockHeight)
                                    .offset(y = topOffset)
                                    .padding(horizontal = cardHorizMargin, vertical = 1.5.dp)
                                    .pressScale(examInteraction)
                                    .clickable(
                                        interactionSource = examInteraction,
                                        indication = LocalIndication.current,
                                        onClickLabel = "查看考试详情",
                                        onClick = { onExamClick(exBlock) }
                                    )
                                    .semantics { contentDescription = examA11y }
                            ) {
                                val examVerticalPad = when (rowDensity) {
                                    GridRowDensity.COMPACT -> 3.dp
                                    GridRowDensity.STANDARD -> 5.dp
                                    GridRowDensity.COMFORTABLE -> 6.dp
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .drawBehind {
                                            val barW = 2.2.dp.toPx()
                                            val barLeft = if (dayCount == 5) 3.dp.toPx() else 1.8.dp.toPx()
                                            val inset = (size.height * 0.14f).coerceAtMost(5.dp.toPx())
                                            drawRoundRect(
                                                color = examAccent,
                                                topLeft = Offset(barLeft, inset),
                                                size = Size(barW, (size.height - inset * 2f).coerceAtLeast(barW)),
                                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                                            )
                                        }
                                        .padding(
                                            start = if (dayCount == 5) 6.5.dp else 5.2.dp,
                                            end = if (dayCount == 5) 5.dp else 3.2.dp,
                                            top = examVerticalPad,
                                            bottom = examVerticalPad
                                        ),
                                    verticalArrangement = Arrangement.Top
                                ) {
                                    // Round 12/14：语义实底「考试」签 + 完整开始时间，放不下时整体换行绝不硬裁。
                                    WeekGridExamBadge(
                                        startTime = exBlock.startTime,
                                        accent = examAccent,
                                        onAccent = examOnAccent,
                                        fgColor = examFg
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = exBlock.exam.courseName,
                                        fontFamily = FontFamily.Serif,
                                        fontSize = when (rowDensity) {
                                            GridRowDensity.COMPACT -> if (dayCount == 5) 10.5.sp else 9.5.sp
                                            GridRowDensity.STANDARD -> if (dayCount == 5) 11.sp else 10.sp
                                            GridRowDensity.COMFORTABLE -> if (dayCount == 5) 12.5.sp else 11.5.sp
                                        },
                                        lineHeight = when (rowDensity) {
                                            GridRowDensity.COMPACT -> 11.sp
                                            GridRowDensity.STANDARD -> 12.sp
                                            GridRowDensity.COMFORTABLE -> 14.sp
                                        },
                                        style = tightTextStyle,
                                        fontWeight = FontWeight.SemiBold,
                                        color = examFg,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val roomSeat = buildString {
                                        append(exBlock.exam.location.ifBlank { "考场待定" })
                                        if (exBlock.exam.seatNumber.isNotBlank()) append("·${exBlock.exam.seatNumber}座")
                                    }
                                    Spacer(modifier = Modifier.height(if (rowDensity == GridRowDensity.COMPACT) 1.dp else 2.dp))
                                    Text(
                                        text = roomSeat,
                                        fontSize = when (rowDensity) {
                                            GridRowDensity.COMPACT -> 7.8.sp
                                            GridRowDensity.STANDARD -> 8.2.sp
                                            GridRowDensity.COMFORTABLE -> 9.2.sp
                                        },
                                        lineHeight = when (rowDensity) {
                                            GridRowDensity.COMPACT -> 9.sp
                                            GridRowDensity.STANDARD -> 9.5.sp
                                            GridRowDensity.COMFORTABLE -> 11.sp
                                        },
                                        style = tightTextStyle,
                                        fontWeight = FontWeight.Medium,
                                        color = examFg.copy(alpha = 0.82f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun WeekGridCourseCard(
    course: CourseItem,
    resolved: ResolvedCourseTime,
    palette: CourseCardPalette,
    isDark: Boolean,
    conflictCount: Int,
    showInlineConflictTag: Boolean,
    dayCount: Int,
    span: Int,
    rowDensity: GridRowDensity = GridRowDensity.STANDARD,
    fontScale: Float,
    cardAlpha: Float,
    tightTextStyle: TextStyle,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val isConflict = conflictCount > 1 || showInlineConflictTag
    // P2-1：整卡给出合并读屏名称（课名 / 地点 / 节次 / 冲突或错峰含义），点击动作明确为查看详情/冲突。
    // 角标（重×N / 冲突 / 错峰 / 时间）只是视觉强化，不再单独朗读机器记号。
    val cardA11y = buildString {
        append(course.name)
        if (course.location.isNotBlank()) append("，").append(course.location)
        append("，第 ").append(course.startSection).append("-").append(course.endSection).append(" 节")
        when {
            conflictCount > 1 -> append("，").append(conflictCount).append(" 门课时间冲突")
            showInlineConflictTag -> append("，与其他课程时间冲突")
        }
        if (resolved.isSpecialStaggered) append("，错峰 ").append(resolved.startTime).append(" 上课")
    }
    val cardClickLabel = if (isConflict) "查看时间冲突" else "查看课程详情"
    val verticalCardPad = when (rowDensity) {
        GridRowDensity.COMPACT -> 3.dp
        GridRowDensity.STANDARD -> 5.dp
        GridRowDensity.COMFORTABLE -> 6.dp
    }
    val titleFontSize = when (rowDensity) {
        GridRowDensity.COMPACT -> if (dayCount == 5) 10.8.sp else 9.8.sp
        GridRowDensity.STANDARD -> if (dayCount == 5) 11.5.sp else 10.5.sp
        GridRowDensity.COMFORTABLE -> if (dayCount == 5) 13.sp else 12.sp
    }
    val semantic = haiyuSemanticColors(isDark)
    val conflictColor = semantic.conflictAccent
    val cardInteraction = remember(course.id) { MutableInteractionSource() }
    val titleLineHeight = when (rowDensity) {
        // serif 课程名留略宽行距，提升 7 列窄宽可读性。
        GridRowDensity.COMPACT -> if (dayCount == 5) 13.sp else 12.2.sp
        GridRowDensity.STANDARD -> if (dayCount == 5) 14.4.sp else 13.5.sp
        GridRowDensity.COMFORTABLE -> if (dayCount == 5) 16.5.sp else 15.5.sp
    }
    val locFontSize = when (rowDensity) {
        GridRowDensity.COMPACT -> if (dayCount == 5) 8.8.sp else 8.2.sp
        GridRowDensity.STANDARD -> if (dayCount == 5) 9.5.sp else 8.8.sp
        GridRowDensity.COMFORTABLE -> if (dayCount == 5) 10.5.sp else 9.8.sp
    }
    val locLineHeight = when (rowDensity) {
        GridRowDensity.COMPACT -> 9.6.sp
        GridRowDensity.STANDARD -> 10.5.sp
        GridRowDensity.COMFORTABLE -> 12.sp
    }
    val bgColor = palette.container.copy(alpha = cardAlpha)
    val textColor = palette.onContainer
    val borderStroke = if (isConflict) {
        BorderStroke(1.2.dp, conflictColor)
    } else {
        BorderStroke(0.8.dp, palette.accent.copy(alpha = if (isDark) 0.28f else 0.18f))
    }

    val showLeftAccentBar = !isConflict
    val accentBarColor = palette.accent.copy(alpha = if (isDark) 0.86f else 0.74f)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = borderStroke,
        modifier = modifier
            .pressScale(cardInteraction)
            .clickable(
                interactionSource = cardInteraction,
                indication = LocalIndication.current,
                onClickLabel = cardClickLabel,
                onClick = onClick
            )
            .semantics { contentDescription = cardA11y }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (showLeftAccentBar) {
                        Modifier.drawBehind {
                            // 书签式强调条：细、两端圆头、上下留白，不做贯穿整卡的粗色带。
                            val barW = if (dayCount == 5) 2.2.dp.toPx() else 2.dp.toPx()
                            val barLeft = if (dayCount == 5) 3.dp.toPx() else 1.8.dp.toPx()
                            val inset = (size.height * 0.14f).coerceAtMost(5.dp.toPx())
                            drawRoundRect(
                                color = accentBarColor,
                                topLeft = Offset(barLeft, inset),
                                size = Size(barW, (size.height - inset * 2f).coerceAtLeast(barW)),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    } else {
                        Modifier
                    }
                )
                .padding(
                    start = if (showLeftAccentBar) (if (dayCount == 5) 6.5.dp else 5.2.dp) else (if (dayCount == 5) 5.dp else 3.2.dp),
                    end = if (dayCount == 5) 5.dp else 3.2.dp,
                    top = verticalCardPad,
                    bottom = verticalCardPad
                ),
            verticalArrangement = Arrangement.Top
        ) {
            if (conflictCount > 1) {
                Surface(
                    color = conflictColor,
                    shape = RoundedCornerShape(5.dp)
                ) {
                    val badgeLabel = when {
                        resolved.isSpecialStaggered && fontScale <= 1.15f && dayCount == 5 -> "重×$conflictCount · ${resolved.startTime}"
                        fontScale <= 1.15f -> "重×$conflictCount"
                        else -> "×$conflictCount"
                    }
                    Text(
                        text = badgeLabel,
                        fontSize = 8.sp,
                        lineHeight = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = semantic.conflictOnAccent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                    )
                }
                if (resolved.isSpecialStaggered && (dayCount == 7 || fontScale > 1.15f)) {
                    Spacer(modifier = Modifier.height(if (rowDensity == GridRowDensity.COMPACT) 1.dp else 2.dp))
                    Surface(
                        color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.14f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = resolved.startTime,
                            fontSize = 7.5.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 0.8.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(if (rowDensity == GridRowDensity.COMPACT) 1.dp else 2.dp))
            } else if (showInlineConflictTag) {
                Surface(
                    color = conflictColor,
                    shape = RoundedCornerShape(5.dp)
                ) {
                    Text(
                        text = if (resolved.isSpecialStaggered) "冲突 · ${resolved.startTime}" else "冲突",
                        fontSize = 7.5.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = semantic.conflictOnAccent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
            } else if (resolved.isSpecialStaggered) {
                // 错峰降级为轻纸签，不抢考试徽标视线。
                Surface(
                    color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.14f),
                    shape = RoundedCornerShape(5.dp)
                ) {
                    Text(
                        text = if (dayCount == 5 && fontScale <= 1.15f) "错峰${resolved.startTime}" else resolved.startTime,
                        fontSize = 7.5.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.onContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
            }

            Text(
                text = course.name,
                fontFamily = FontFamily.Serif,
                fontSize = titleFontSize,
                lineHeight = titleLineHeight,
                letterSpacing = 0.sp,
                style = tightTextStyle,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = when {
                    span <= 1 -> 1
                    span >= 3 -> 5
                    else -> 4
                },
                overflow = TextOverflow.Ellipsis,
                modifier = if (course.location.isNotBlank() && span >= 2) {
                    Modifier.weight(1f, fill = false)
                } else {
                    Modifier
                }
            )

            if (course.location.isNotBlank()) {
                Spacer(modifier = Modifier.height(if (rowDensity == GridRowDensity.COMPACT) 1.dp else 2.dp))
                Text(
                    text = course.location,
                    fontSize = locFontSize,
                    lineHeight = locLineHeight,
                    letterSpacing = if (dayCount == 7) (-0.2).sp else 0.sp,
                    style = tightTextStyle,
                    fontWeight = FontWeight.Medium,
                    color = textColor.copy(alpha = 0.78f),
                    maxLines = when {
                        span <= 1 -> 1
                        rowDensity == GridRowDensity.COMPACT && span <= 2 -> 1
                        else -> 2
                    },
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Quiet Mint preview for a course that is scheduled in another week.
 *
 * Compared with [WeekGridCourseCard] it draws only a very light, neutral dashed outline and a
 * single solid-colour course title: no tinted container, no repeated "非本周" tag and no classroom.
 * The hollow dashed silhouette keeps "this cell has an other-week course" recognisable without
 * competing with the filled, accent-coloured current-week cards, while the title stays readable
 * in both light and dark themes. The click target and click behaviour are intentionally identical
 * to the regular card; accessibility gets the removed "非本周" context back via semantics.
 */
@Composable
private fun WeekGridOutOfWeekCourseCard(
    courseName: String,
    dayCount: Int,
    rowDensity: GridRowDensity,
    maxTitleLines: Int,
    tightTextStyle: TextStyle,
    hasBackgroundImage: Boolean,
    cardAlpha: Float,
    modifier: Modifier,
    onClick: () -> Unit
) {
    // Quiet previews follow the baseline card type scale, except 7-day STANDARD: its title stays
    // 11sp for legibility while the current-week 7-day STANDARD card keeps the baseline 10.5sp /
    // 8.8sp (enlarging it regressed real-device wrapping: 4-char names and rooms wrapped earlier).
    // The hierarchy comes from fill / accent / weight, not from shrinking preview text.
    val titleFontSize = when (rowDensity) {
        GridRowDensity.COMPACT -> if (dayCount == 5) 10.8.sp else 9.8.sp
        GridRowDensity.STANDARD -> if (dayCount == 5) 11.5.sp else 11.sp
        GridRowDensity.COMFORTABLE -> if (dayCount == 5) 13.sp else 12.sp
    }
    val titleLineHeight = when (rowDensity) {
        GridRowDensity.COMPACT -> if (dayCount == 5) 12.5.sp else 11.3.sp
        GridRowDensity.STANDARD -> if (dayCount == 5) 14.sp else 13.sp
        GridRowDensity.COMFORTABLE -> if (dayCount == 5) 16.sp else 14.5.sp
    }
    val verticalPad = when (rowDensity) {
        GridRowDensity.COMPACT -> 3.dp
        GridRowDensity.STANDARD -> 5.dp
        GridRowDensity.COMFORTABLE -> 6.dp
    }
    // Neutral dashed outline: ~2.0:1 (Mint light) / ~2.5:1 (Mint dark) against the grid surface.
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    // Plain timetable surface -> no fill at all. Over a user background image we keep a translucent
    // surface veil (scaled by the user's card-alpha setting) so the muted title stays legible.
    val cardColor = if (hasBackgroundImage) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.55f * cardAlpha.coerceIn(0f, 1f))
    } else {
        Color.Transparent
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cardColor,
        modifier = modifier
            .drawWithContent {
                drawContent()
                val strokePx = 0.9.dp.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = outlineColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    style = Stroke(
                        width = strokePx,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                    )
                )
            }
            .clickable(onClickLabel = "查看课程详情", onClick = onClick)
    ) {
        Text(
            text = courseName,
            fontFamily = FontFamily.Serif,
            fontSize = titleFontSize,
            lineHeight = titleLineHeight,
            letterSpacing = if (dayCount == 7) (-0.25).sp else 0.sp,
            style = tightTextStyle,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxTitleLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (dayCount == 5) 5.dp else 2.2.dp,
                    end = if (dayCount == 5) 5.dp else 2.2.dp,
                    top = verticalPad,
                    bottom = verticalPad
                )
                .clearAndSetSemantics { contentDescription = "非本周 · $courseName" }
        )
    }
}
