package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime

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
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowDateTime = LocalDateTime.now()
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
        pinnedKeys
    ) {
        buildScheduleHeroState(
            termWeekInfo = termWeekInfo,
            todayStatuses = todayStatuses,
            tomorrowCourses = tomorrowCourses,
            todayDayOfWeek = today.dayOfWeek.value,
            tomorrowDayOfWeek = today.plusDays(1).dayOfWeek.value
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
 * 首页今日/明日预告卡（薄荷青渐变，Material3 语义色，浅/暗自适应）。
 *
 * 与旧版实现相比的行为等价点：
 * - 数据来源、重叠组选择、点击回调（冲突 -> onConflictClick(day, courses)；单课 -> onCourseClick(course)）不变；
 * - 紧凑模式（短屏 / 设置开启）与折叠开关逻辑由调用方控制，这里只负责呈现与点击；
 * - 整卡点击与右上折叠按钮仍为嵌套点击，折叠按钮的命中区从 21dp 扩大到 36/40dp。
 *
 * 体验改进：
 * - 徽章只说「今日无课 / 今日已结课」，右侧时间统一写「明日 周X HH:mm」，不再把“明日”说两遍；
 * - 文本层级：状态胶囊 10.5sp / 课名 15.5sp Bold / 时间 13sp Bold / 地点 11.5sp，字距与行高更稳；
 * - 状态胶囊改用半透明深色底，白字/浅字对比更高；冲突徽章底色加深，白字对比 >= 4.5:1；
 * - 折叠按钮补齐 role=Button、contentDescription 与更大的点按区域；冲突徽章读作「N 门课时间冲突」。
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
    val startBg = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    val endBg = if (isDark) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.tertiary
    val fgColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else Color.White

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
        Modifier.clickable(
            role = Role.Button,
            onClickLabel = if (state.isConflictClick) "查看时间冲突" else "查看课程详情",
            onClick = handleCardClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = if (isCompactHeight) 2.dp else 3.dp)
            .clip(RoundedCornerShape(if (isCompactHeight) 12.dp else 15.dp))
            .background(Brush.horizontalGradient(listOf(startBg, endBg)))
            .then(clickModifier)
            .padding(
                horizontal = 14.dp,
                vertical = if (isCompactHeight) 3.dp else 8.dp
            )
    ) {
        when (state.kind) {
            ScheduleHeroKind.IDLE -> HeroIdleRow(state = state, fgColor = fgColor)
            ScheduleHeroKind.ACTIVE, ScheduleHeroKind.TOMORROW_FIRST -> {
                if (isCompactHeight) {
                    HeroCompactRow(
                        state = state,
                        fgColor = fgColor,
                        onToggleBannerCollapse = onToggleBannerCollapse
                    )
                } else {
                    HeroExpandedRow(
                        state = state,
                        fgColor = fgColor,
                        onToggleBannerCollapse = onToggleBannerCollapse
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroIdleRow(
    state: ScheduleHeroState,
    fgColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = state.title,
            color = fgColor,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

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
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = state.timeText,
            color = fgColor.copy(alpha = 0.94f),
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
        if (onToggleBannerCollapse != null) {
            Spacer(modifier = Modifier.width(4.dp))
            HeroCollapseButton(
                collapsed = true,
                fgColor = fgColor,
                onClick = onToggleBannerCollapse
            )
        }
    }
}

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
                    Surface(
                        color = Color(0xFFC23A12),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "时间冲突×${state.conflictCount}",
                            color = Color.White,
                            fontSize = 9.5.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clearAndSetSemantics {
                                    contentDescription = "${state.conflictCount} 门课时间冲突"
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (state.isStaggered) {
                    Surface(
                        color = Color(0xFFFFD580),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "错峰",
                            color = Color(0xFF4A2500),
                            fontSize = 9.5.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = state.title,
                color = fgColor,
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.widthIn(max = 118.dp)
        ) {
            Text(
                text = state.timeText,
                color = fgColor,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Bold,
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
            Spacer(modifier = Modifier.width(4.dp))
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
        color = Color.Black.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            color = fgColor,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

/**
 * 预告卡收起/展开按钮：视觉圆 24dp，命中区域 36dp（紧凑条）/ 40dp（展开卡），
 * 解决旧版 21dp 小圆点“想收起却点开课程详情”的误触问题。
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
            .size(if (collapsed) 36.dp else 40.dp)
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
                .size(24.dp)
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
