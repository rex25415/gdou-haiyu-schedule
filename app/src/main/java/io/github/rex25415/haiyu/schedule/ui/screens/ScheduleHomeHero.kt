package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime

internal fun formatHeroDisplayTime(timeText: String): String =
    timeText.replace('-', '–')

/**
 * 独立托管 30 秒倒计时刷新作用域的今日/下一节课横幅容器：
 * 将分钟级倒计时状态完全隔离在横幅自身内部，避免每 30 秒触发整个 7 天周课表网格与 HorizontalPager 重组。
 *
 * 卡片状态计算统一委托给纯函数 [buildScheduleHeroState]（见 ScheduleDisplayLogic.kt），
 * 这样「周一 / 周日跨周 / 今日进行中 / 今日已结课 / 明日首节 / 开学前 / 结课后」等边界可直接 JVM 单测。
 */
@Composable
internal fun ScheduleLiveHeroHost(
    courses: List<CourseItem>,
    semesterStartDate: String,
    totalWeeks: Int,
    campus: GdouCampus,
    pinnedKeys: Set<String>,
    termWeekInfo: TermWeekInfo,
    tomorrowCourses: List<ResolvedScheduledCourse>,
    today: LocalDate,
    todayExamCount: Int = 0,
    tomorrowExamCount: Int = 0,
    isCompactHeight: Boolean,
    onToggleBannerCollapse: (() -> Unit)?,
    isDark: Boolean,
    onCourseClick: (CourseItem) -> Unit,
    onConflictClick: (Int, List<CourseItem>) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowDateTime by remember { mutableStateOf(LocalDateTime.now()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowDateTime = LocalDateTime.now()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 只在 RESUMED 前台运行；退后台/锁屏暂停，回前台立即校准一次。
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            nowDateTime = LocalDateTime.now()
            while (true) {
                delay(30_000L)
                nowDateTime = LocalDateTime.now()
            }
        }
    }
    val todayStatuses = remember(courses, semesterStartDate, totalWeeks, campus, nowDateTime, pinnedKeys) {
        GdouTimeRules.getTodayCoursesWithStatus(
            courses = courses,
            startDateStr = semesterStartDate,
            totalWeeks = totalWeeks,
            campus = campus,
            now = nowDateTime,
            pinnedKeys = pinnedKeys
        )
    }
    val heroState = remember(
        termWeekInfo,
        todayStatuses,
        tomorrowCourses,
        today,
        pinnedKeys,
        todayExamCount,
        tomorrowExamCount
    ) {
        buildScheduleHeroState(
            termWeekInfo = termWeekInfo,
            todayStatuses = todayStatuses,
            tomorrowCourses = tomorrowCourses,
            todayDayOfWeek = today.dayOfWeek.value,
            tomorrowDayOfWeek = today.plusDays(1).dayOfWeek.value,
            todayExamCount = todayExamCount,
            tomorrowExamCount = tomorrowExamCount
        )
    }
    ScheduleNextClassHero(
        state = heroState,
        isCompactHeight = isCompactHeight,
        onToggleBannerCollapse = onToggleBannerCollapse,
        isDark = isDark,
        onCourseClick = onCourseClick,
        onConflictClick = onConflictClick
    )
}

/**
 * 首页今日/明日预告区（v5 Quiet Week 分级，薄荷青 Material3 语义色，浅/暗自适应）。
 *
 * 分级规则（见 [scheduleHeroPresentation]）：
 * - **ACTIVE**（今天上课中 / 今日后续还有课）：唯一使用完整渐变大卡的形态；
 * - **TOMORROW_FIRST**（今日无课/今日已结课，明天首节）：浅 primaryContainer 底的安静紧凑预告条，
 *   第一行「状态徽章 + 课名」，第二行「冲突/错峰徽章 + 时间 · 地点」，不再用大渐变卡抢眼；
 * - **IDLE**（今明都无课 / 开学前 / 结课后）：同一安静容器内的单行引导文案，不可点击。
 *
 * 大字号（fontScale ≥ 1.25）且非紧凑高度时改用自适应两行结构：课名最多 2 行、时间与地点可换行，
 * 彻底移除旧版 `widthIn(max = 118.dp)` + `softWrap = false` 造成的「10:1」硬裁；1.0× 仍保持紧凑。
 * 大字号 + 紧凑高度（横屏 / 短屏 / 手动收起 compactScheduleBanner）优先回退到单行紧凑条（行内字号封顶
 * 1.15×），避免约 100dp 的多行 Hero 把横屏周网格的 Pager 视口挤到几乎为 0（M-2）。
 *
 * 与旧版实现相比的行为等价点：
 * - 数据来源、重叠组选择、点击回调（冲突 -> onConflictClick(day, courses)；单课 -> onCourseClick(course)）不变；
 * - 紧凑模式（短屏 / 设置开启）与折叠开关逻辑由调用方控制，这里只负责呈现与点击；
 * - 整卡读屏名称使用 [ScheduleHeroState.accessibilityLabel]（状态 / 课名 / 时间 / 地点 / 操作），
 *   折叠按钮仍是独立可聚焦节点，不与整卡合并朗读。
 */
@Composable
private fun ScheduleNextClassHero(
    state: ScheduleHeroState,
    isCompactHeight: Boolean,
    onToggleBannerCollapse: (() -> Unit)?,
    isDark: Boolean,
    onCourseClick: (CourseItem) -> Unit,
    onConflictClick: (Int, List<CourseItem>) -> Unit
) {
    val density = LocalDensity.current
    val isLargeFont = isLargeFontScale(density.fontScale)
    val presentation = scheduleHeroPresentation(
        kind = state.kind,
        isCompactHeight = isCompactHeight,
        isLargeFont = isLargeFont
    )
    // M-2：大字号 + 紧凑高度（横屏 / 短屏 / 手动收起）回退单行紧凑条；行内字号封顶 1.15× 保持单行可读。
    val isCompactPresentation = presentation == ScheduleHeroPresentation.ACTIVE_COMPACT_GRADIENT ||
        presentation == ScheduleHeroPresentation.QUIET_STRIP_COMPACT
    val compactDensity = if (isLargeFont && isCompactPresentation) {
        Density(density = density.density, fontScale = compactHeroFontScale(density.fontScale))
    } else {
        null
    }

    val handleCardClick: () -> Unit = {
        if (state.clickable) {
            if (state.isConflictClick) {
                onConflictClick(state.clickDayOfWeek, state.clickCourses)
            } else {
                onCourseClick(state.clickCourses.first())
            }
        }
    }
    val clickModifier = if (state.clickable) {
        Modifier
            .clickable(
                role = Role.Button,
                onClickLabel = if (state.isConflictClick) "查看时间冲突" else "查看课程详情",
                onClick = handleCardClick
            )
            .semantics {
                // P1-6：父节点显式给出完整可访问名称；子文本与折叠钮不再被重复合并朗读。
                contentDescription = state.accessibilityLabel
            }
    } else {
        Modifier
    }

    if (!presentation.usesActiveGradient()) {
        // Coastal Editorial 安静条：
        // - IDLE（不可点击）采用无重描边 surfaceContainerLow 刊物注脚条，告别搜索框错觉；
        // - TOMORROW_FIRST（可点击）保留暖纸 surfaceContainerLowest + 轻发丝线以区分可交互性。
        val isIdle = state.kind == ScheduleHeroKind.IDLE
        val quietBg = if (isIdle) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
        val quietFg = MaterialTheme.colorScheme.onSurface
        val quietShape = RoundedCornerShape(
            when {
                isIdle -> 12.dp
                isCompactHeight && !isLargeFont -> 12.dp
                else -> 14.dp
            }
        )
        val quietBorderColor = if (isIdle) {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.36f else 0.40f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.65f else 0.55f)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .clip(quietShape)
                .background(quietBg)
                .border(
                    width = if (isIdle) 0.75.dp else 1.dp,
                    color = quietBorderColor,
                    shape = quietShape
                )
                .then(clickModifier)
                .padding(horizontal = 14.dp, vertical = if (isCompactHeight) 5.dp else if (isIdle) 7.dp else 8.dp)
        ) {
            val quietContent: @Composable () -> Unit = {
                if (isIdle) {
                    QuietIdleRow(state = state, fgColor = MaterialTheme.colorScheme.onSurfaceVariant, isLargeFont = isLargeFont)
                } else if (presentation == ScheduleHeroPresentation.QUIET_STRIP_COMPACT) {
                    QuietTomorrowCompactRow(
                        state = state,
                        fgColor = quietFg,
                        onToggleBannerCollapse = onToggleBannerCollapse
                    )
                } else {
                    QuietTomorrowStrip(
                        state = state,
                        fgColor = quietFg,
                        collapsed = false,
                        isLargeFont = isLargeFont,
                        onToggleBannerCollapse = onToggleBannerCollapse
                    )
                }
            }
            if (compactDensity != null) {
                CompositionLocalProvider(LocalDensity provides compactDensity) {
                    quietContent()
                }
            } else {
                quietContent()
            }
        }
        return
    }

    // ACTIVE：完整渐变卡（唯一使用渐变的大卡）。
    val startBg = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    // 同一套墨绿向深处收束（而不是绿→珊瑚的糖果渐变），更像一张印得讲究的深松绿封面。
    val endBg = if (isDark) {
        lerp(MaterialTheme.colorScheme.primaryContainer, Color.Black, 0.18f)
    } else {
        lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.24f)
    }
    val fgColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
    val isAdaptiveLargeFont = presentation == ScheduleHeroPresentation.ACTIVE_LARGE_FONT_ADAPTIVE
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(if (isCompactHeight && !isAdaptiveLargeFont) 12.dp else HaiyuEditorial.CardRadius))
            .background(Brush.horizontalGradient(listOf(startBg, endBg)))
            .then(clickModifier)
            .padding(
                horizontal = 14.dp,
                vertical = when {
                    isAdaptiveLargeFont -> 9.dp
                    isCompactHeight -> 3.dp
                    else -> 7.dp
                }
            )
    ) {
        if (!isCompactPresentation) {
            HaiyuTideMark(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, bottom = 2.dp)
                    .width(56.dp)
                    .height(16.dp),
                color = fgColor,
                alpha = 0.08f,
                strokeWidth = 1.2.dp
            )
        }
        if (compactDensity != null) {
            // 大字号 + 紧凑高度：单行渐变条（字号封顶 1.15×）。
            CompositionLocalProvider(LocalDensity provides compactDensity) {
                HeroCompactRow(
                    state = state,
                    fgColor = fgColor,
                    onToggleBannerCollapse = onToggleBannerCollapse
                )
            }
        } else {
            when (presentation) {
                ScheduleHeroPresentation.ACTIVE_COMPACT_GRADIENT -> HeroCompactRow(
                    state = state,
                    fgColor = fgColor,
                    onToggleBannerCollapse = onToggleBannerCollapse
                )
                ScheduleHeroPresentation.ACTIVE_LARGE_FONT_ADAPTIVE -> HeroAdaptiveColumn(
                    state = state,
                    fgColor = fgColor,
                    collapsed = isCompactHeight,
                    onToggleBannerCollapse = onToggleBannerCollapse
                )
                else -> HeroExpandedRow(
                    state = state,
                    fgColor = fgColor,
                    onToggleBannerCollapse = onToggleBannerCollapse
                )
            }
        }
    }
}

/** IDLE：今明都无课 / 开学前 / 结课后 —— 安静单行动态文案，可换行但不占大卡。 */
@Composable
private fun QuietIdleRow(
    state: ScheduleHeroState,
    fgColor: Color,
    isLargeFont: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = null,
            tint = fgColor.copy(alpha = 0.85f),
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = state.title,
            color = fgColor,
            fontFamily = FontFamily.SansSerif,
            fontSize = if (isLargeFont) 14.5.sp else 13.sp,
            lineHeight = if (isLargeFont) 21.sp else 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = if (isLargeFont) 3 else 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * TOMORROW_FIRST 安静预告条（默认 / 大字号）：
 * 第一行「状态徽章 + 课名（1–2 行）」；第二行「冲突/错峰徽章 + 时间 · 地点（大字可换行）」；
 * 折叠钮在右侧独立节点。1.0× 两行约 45dp，比旧渐变大卡矮约 16dp 且不再抢眼。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuietTomorrowStrip(
    state: ScheduleHeroState,
    fgColor: Color,
    collapsed: Boolean,
    isLargeFont: Boolean,
    onToggleBannerCollapse: (() -> Unit)?
) {
    val titleSize = if (isLargeFont) 18.sp else 17.sp
    val titleLineHeight = if (isLargeFont) 25.sp else 23.sp
    val metaSize = if (isLargeFont) 12.5.sp else 11.5.sp
    val metaLineHeight = if (isLargeFont) 18.sp else 14.5.sp
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                QuietStatusPill(text = state.badge, fgColor = fgColor)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = state.title,
                    color = fgColor,
                    fontFamily = FontFamily.Serif,
                    fontSize = titleSize,
                    lineHeight = titleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (collapsed) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(modifier = Modifier.height(1.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.isConflictClick) {
                    HeroConflictPill(count = state.conflictCount)
                }
                if (state.isStaggered) {
                    HeroStaggeredPill()
                }
                Text(
                    text = "${state.timeText} · ${state.locationText}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = metaSize,
                    lineHeight = metaLineHeight,
                    fontWeight = FontWeight.Medium,
                    maxLines = if (isLargeFont) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onToggleBannerCollapse != null) {
            HeroCollapseButton(
                collapsed = collapsed,
                fgColor = fgColor,
                onClick = onToggleBannerCollapse
            )
        }
    }
}

/**
 * 用户显式收起（compactScheduleBanner）或短屏时的安静极简条：
 * 单行「徽章 + 课名（1 行）+ 时间 + 折叠钮」；只在 1.0× 普通字号走这个分支，大字号始终用自适应两行。
 */
@Composable
private fun QuietTomorrowCompactRow(
    state: ScheduleHeroState,
    fgColor: Color,
    onToggleBannerCollapse: (() -> Unit)?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        QuietStatusPill(text = state.badge, fgColor = fgColor)
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = state.title,
            color = fgColor,
            fontFamily = FontFamily.Serif,
            fontSize = 15.5.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = state.timeText,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Serif,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (onToggleBannerCollapse != null) {
            HeroCollapseButton(
                collapsed = true,
                fgColor = fgColor,
                onClick = onToggleBannerCollapse
            )
        }
    }
}

/** 安静预告条的状态徽章（浅主色底 + 高对比 onPrimaryContainer 字）。 */
@Composable
private fun QuietStatusPill(
    text: String,
    fgColor: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f))
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.primary,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clearAndSetSemantics { }
                .padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

/** ACTIVE 紧凑行（1.0× + 短屏/手动收起）：单行「徽章 课名 时间 折叠钮」。 */
@Composable
private fun HeroCompactRow(
    state: ScheduleHeroState,
    fgColor: Color,
    onToggleBannerCollapse: (() -> Unit)?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        HeroStatusPill(text = state.badge, fgColor = fgColor)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = state.title,
            color = fgColor,
            fontFamily = FontFamily.Serif,
            fontSize = 15.5.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatHeroDisplayTime(state.timeText),
            color = fgColor.copy(alpha = 0.94f),
            fontFamily = FontFamily.Serif,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (onToggleBannerCollapse != null) {
            HeroCollapseButton(
                collapsed = true,
                fgColor = fgColor,
                onClick = onToggleBannerCollapse
            )
        }
    }
}

/**
 * ACTIVE 大字号自适应两行结构：
 * - 第一行：状态/冲突/错峰徽章（可自动换行）+ 课名（展开最多 2 行、收起 1 行）+ 折叠钮；
 * - 第二行：时间与地点各自作为 FlowRow 项，可自动换行；不再有 `widthIn(max = 118.dp)` 与无 overflow 的硬裁。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroAdaptiveColumn(
    state: ScheduleHeroState,
    fgColor: Color,
    collapsed: Boolean,
    onToggleBannerCollapse: (() -> Unit)?
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    HeroStatusPill(text = state.badge, fgColor = fgColor)
                    if (state.isConflictClick) {
                        HeroConflictPill(count = state.conflictCount)
                    }
                    if (state.isStaggered) {
                        HeroStaggeredPill()
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = state.title,
                    color = fgColor,
                    fontFamily = FontFamily.Serif,
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (collapsed) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onToggleBannerCollapse != null) {
                HeroCollapseButton(
                    collapsed = collapsed,
                    fgColor = fgColor,
                    onClick = onToggleBannerCollapse
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = formatHeroDisplayTime(state.timeText),
                color = fgColor,
                fontFamily = FontFamily.Serif,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = state.locationText,
                color = fgColor.copy(alpha = 0.94f),
                fontSize = 12.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** ACTIVE 展开行（1.0×，非紧凑高度）：左侧徽章与课名，右侧时间/地点，与旧版视觉保持一致。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroExpandedRow(
    state: ScheduleHeroState,
    fgColor: Color,
    onToggleBannerCollapse: (() -> Unit)?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                HeroStatusPill(text = state.badge, fgColor = fgColor)
                if (state.isConflictClick) {
                    HeroConflictPill(count = state.conflictCount)
                }
                if (state.isStaggered) {
                    HeroStaggeredPill()
                }
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = state.title,
                color = fgColor,
                fontFamily = FontFamily.Serif,
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.widthIn(max = 118.dp)
        ) {
            Text(
                text = formatHeroDisplayTime(state.timeText),
                color = fgColor,
                fontFamily = FontFamily.Serif,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = state.locationText,
                color = fgColor.copy(alpha = 0.94f),
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onToggleBannerCollapse != null) {
            HeroCollapseButton(
                collapsed = false,
                fgColor = fgColor,
                onClick = onToggleBannerCollapse
            )
        }
    }
}

@Composable
private fun HeroStatusPill(
    text: String,
    fgColor: Color
) {
    Surface(
        color = fgColor.copy(alpha = 0.12f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, fgColor.copy(alpha = 0.28f))
    ) {
        Text(
            text = text,
            color = fgColor,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clearAndSetSemantics { }
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

/**
 * 冲突角标（视觉）：「时间冲突×N」。读屏不直接朗读机器记号：
 * 整卡父节点已用 [ScheduleHeroState.accessibilityLabel] 播报「N 门课时间冲突」，这里清空子语义避免重复。
 */
@Composable
private fun HeroConflictPill(count: Int) {
    val semantic = haiyuSemanticColors(isDark = false)
    Surface(
        color = semantic.conflictAccent,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = "时间冲突×$count",
            color = semantic.conflictOnAccent,
            fontSize = 9.5.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clearAndSetSemantics { }
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/** 错峰角标（视觉）；含义已并入整卡读屏名称（「错峰 HH:mm 上课」），子节点不再重复朗读。 */
@Composable
private fun HeroStaggeredPill() {
    val semantic = haiyuSemanticColors(isDark = false)
    Surface(
        color = semantic.staggeredContainer,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = "错峰",
            color = semantic.staggeredOnContainer,
            fontSize = 9.5.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clearAndSetSemantics { }
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Round 12：命中盒 48dp 契约。基础 `Modifier.clickable` 不会自动扩展到 48dp，
 * 旧版 36/40dp 外盒（短屏/手动收起 36dp）因此小于 Material 最小触控。外层点击盒统一 48dp，
 * 内层视觉圆仍 24dp（图标 16dp）；调用处不再额外加前导 Spacer，外盒自带 12dp 视觉留白。
 */
internal const val HERO_COLLAPSE_TOUCH_TARGET_DP = 48
internal const val HERO_COLLAPSE_VISUAL_DIAMETER_DP = 24

/**
 * 预告卡收起/展开按钮：视觉圆 24dp，外层 48×48dp 真正承担 clickable / 语义。
 * 保持独立语义节点（不并入整卡读屏名称），解决旧版 21dp 小圆点“想收起却点开课程详情”的误触问题；
 * 1.0× 展开态与 1.3× 自适应用同一外盒，折叠/展开不再改变点击区域。
 */
@Composable
private fun HeroCollapseButton(
    collapsed: Boolean,
    fgColor: Color,
    onClick: () -> Unit
) {
    val label = if (collapsed) "展开预告卡片" else "收起为极简预告条"
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(HERO_COLLAPSE_TOUCH_TARGET_DP.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick
            )
            .semantics { contentDescription = label }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(HERO_COLLAPSE_VISUAL_DIAMETER_DP.dp)
                .clip(CircleShape)
                .background(fgColor.copy(alpha = 0.18f))
        ) {
            Icon(
                imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
