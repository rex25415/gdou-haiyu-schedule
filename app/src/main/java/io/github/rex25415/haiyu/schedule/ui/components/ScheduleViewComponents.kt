package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.data.CourseOccurrenceStatus
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.OccurrenceState
import io.github.rex25415.haiyu.schedule.data.ResolvedCourseTime
import io.github.rex25415.haiyu.schedule.data.ResolvedExamGridBlock
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.screens.isLargeFontScale
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.coursePaletteFor
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.theme.pressScale
import java.time.LocalDate

@Composable
fun DetailInfoRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmptyScheduleOnboarding(
    selectedCampus: GdouCampus,
    onSelectCampus: (GdouCampus) -> Unit,
    onJumpToSync: () -> Unit,
    onLoadDemoData: () -> Unit,
    onManualAdd: () -> Unit,
    onOpenShareCode: () -> Unit = {}
) {
    val context = LocalContext.current
    var detectedProbe by remember { mutableStateOf<CampusNetworkState?>(null) }
    val initialCellularOnly = remember { NetworkChannelProbe.isCellularOnly(context) }
    LaunchedEffect(Unit) {
        detectedProbe = NetworkChannelProbe.probeCached(context).state
    }
    val onboardingNetHint = when (detectedProbe) {
        CampusNetworkState.ON_CAMPUS_DIRECT_READY -> "已接入校园网 · 将直接连接校内教务极速同步"
        CampusNetworkState.OFF_CAMPUS_ONLY -> "已识别校外网络 · 走官方 WebVPN（需有校园网权限；未开可用分享码）"
        CampusNetworkState.OFFLINE_OR_BLOCKED -> "暂未连通学校网络 · 请检查流量/校园网或用分享码导入"
        CampusNetworkState.PROBING, null -> if (initialCellularOnly) {
            "当前为移动网络 · 走官方 WebVPN（未开校园网可用分享码导入）"
        } else {
            "自动识别校园网直连与校外 WebVPN；未开校园网可用同班分享码"
        }
    }
    val isLargeFont = isLargeFontScale(LocalDensity.current.fontScale)
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val hairline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f)

    // Coastal Editorial 欢迎封面：眉题 + 潮汐水印 + serif 大标题，让空课表第一眼像一页学业手册的创刊号，
    // 而不是一张等待填写的表单。整页纵向滚动，1.3× 大字号下所有入口按原顺序完整可达。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HaiyuEditorial.PageHorizontal)
            .padding(top = 8.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 540.dp).fillMaxWidth()) {
            // —— Cover masthead ——
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorialOverline(
                    text = "海屿空间 · 学业手册",
                    color = primary,
                    modifier = Modifier.weight(1f)
                )
                HaiyuTideMark(
                    modifier = Modifier.width(96.dp).height(33.dp),
                    color = primary,
                    alpha = 0.55f,
                    strokeWidth = 1.6.dp
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "欢迎使用海屿空间",
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { heading() },
                fontFamily = FontFamily.Serif,
                fontSize = if (isLargeFont) 27.sp else 30.sp,
                lineHeight = if (isLargeFont) 35.sp else 38.sp,
                fontWeight = FontWeight.SemiBold,
                color = onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "广东海洋大学全校区纯净开源学业与课表空间：支持校园网直连与校外官方 WebVPN 一键同步正方课表、成绩与考场，也可直接导入同班分享码；精准识别分楼错峰作息，零广告离线秒开。",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 20.sp),
                color = onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(18.dp))
            EditorialHairline()
            Spacer(modifier = Modifier.height(18.dp))

            // —— 01 校区 ——
            OnboardingStepLabel(index = "01", text = "选择你的所在校区（自动匹配错峰作息）")
            Spacer(modifier = Modifier.height(10.dp))
            // 校区选择自适应换行：窄屏 / 放大字号时整枚纸面 FilterChip 换行，三个校区始终完整可见。
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
            ) {
                GdouCampus.entries.forEach { campus ->
                    val selected = selectedCampus == campus
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectCampus(campus) },
                        // 触控修正：首屏引导的校区选择是高频主操作，原 40dp 高改为 ≥48dp 命中（视觉 chip 随之高 8dp）。
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        border = BorderStroke(
                            HaiyuEditorial.Hairline,
                            if (selected) primary else hairline
                        ),
                        leadingIcon = if (selected) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            labelColor = onSurface,
                            selectedContainerColor = primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        label = {
                            Text(
                                campus.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))

            // —— 02 入口 ——
            OnboardingStepLabel(index = "02", text = "连接教务，或直接导入同班课表")
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onJumpToSync,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "连接广海教务 · 一键同步课表",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            // 网络提示：安静的小号说明，前置一个主色圆点代替旧版整行 primary 文案。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(primary.copy(alpha = 0.85f))
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = onboardingNetHint,
                    style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                    color = onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedButton(
                onClick = onOpenShareCode,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                border = BorderStroke(HaiyuEditorial.Hairline, hairline),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = primary),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "免登录 · 导入同班课表分享码",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onLoadDemoData,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                    border = BorderStroke(HaiyuEditorial.Hairline, hairline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onSurface),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text("先看示例", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onManualAdd,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                    border = BorderStroke(HaiyuEditorial.Hairline, hairline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onSurface),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text("手动加课", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            EditorialHairline()
            Spacer(modifier = Modifier.height(12.dp))
            EditorialOverline(
                text = "零广告 · 离线可用 · 开源",
                color = onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

/** 欢迎封面的步骤小标：serif 序号 + sans 步骤说明，替代旧卡片里居中的彩色小标题。 */
@Composable
private fun OnboardingStepLabel(
    index: String,
    text: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = index,
            fontFamily = FontFamily.Serif,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun AttendanceCounterPill(
    label: String,
    count: Int,
    isWarn: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (isWarn) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 触控修正：加减键命中盒由 40 补到 48dp 后单侧多占 8dp，水平内边距 8→6dp 让 393dp 屏仍是
                // 「文案列 + 两枚 48dp 键」同一行不溢出；视觉圆仍为 40dp。
                .padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = if (isWarn) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    // 360dp 窄屏 / 大字号下剩余宽度不足时允许折成 2 行，避免为了塞进 48dp 按钮而把标签裁掉。
                    maxLines = 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${count} 次",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isWarn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
            // 两枚 48×48dp 命中盒相邻摆放（0dp 间距）；内层 40dp 视觉圆居中，所以视觉间距仍为 8dp（4+4）。
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = count > 0, role = Role.Button, onClick = onDecrement)
                        .semantics {
                            contentDescription = "$label 减一"
                            stateDescription = "当前 $count 次"
                        }
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(
                                        alpha = if (count > 0) 0.45f else 0.78f
                                    ),
                                    shape = CircleShape
                                )
                        ) {
                            Text(
                                text = "−",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                modifier = Modifier.clearAndSetSemantics { }
                            )
                        }
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onIncrement)
                        .semantics {
                            contentDescription = "$label 加一"
                            stateDescription = "当前 $count 次"
                        }
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "+",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.clearAndSetSemantics { }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 日课时间线左侧时间栏宽度（起止时间 + 节次）；1.3× 下 14sp serif 时间仍可单行完整展示。 */
private val DayTimeGutterWidth = 52.dp

/**
 * Round 12 日视图“今天”尾部收束：
 * - 只要正在看今天（isViewingToday）且明日有课（tomorrowCourseCount > 0）就展示既有明日预告卡，
 *   不再要求“今天所有课程都已结束”。上课前/课间也能在列表尾部看到明日预告，填补大片空白；
 * - 查看非今天（跨周/其他星期）或明日无课（含假期/数据为空）时不展示，保持原行为。
 */
internal fun shouldShowTodayTomorrowPreview(
    isViewingToday: Boolean,
    tomorrowCourseCount: Int
): Boolean = isViewingToday && tomorrowCourseCount > 0

internal fun computeDayOccurrenceState(
    isViewingToday: Boolean,
    nowMinuteOfDay: Int,
    startTime: String,
    endTime: String
): OccurrenceState? {
    if (!isViewingToday || nowMinuteOfDay < 0) return null
    val startMin = GdouTimeRules.parseLocalTime(startTime).let { it.hour * 60 + it.minute }
    val endMin = GdouTimeRules.parseLocalTime(endTime).let { it.hour * 60 + it.minute }
    return when {
        nowMinuteOfDay in startMin..endMin -> OccurrenceState.ONGOING
        nowMinuteOfDay > endMin -> OccurrenceState.FINISHED
        else -> OccurrenceState.UPCOMING
    }
}

private val STRICT_HH_MM_REGEX = Regex("""^(\d{1,2}):(\d{2})$""")

internal fun formatExamDurationLabel(
    startTime: String,
    endTime: String,
    fallback: String = "考试"
): String {
    val startMatch = STRICT_HH_MM_REGEX.matchEntire(startTime.trim()) ?: return fallback
    val endMatch = STRICT_HH_MM_REGEX.matchEntire(endTime.trim()) ?: return fallback
    val sh = startMatch.groupValues[1].toIntOrNull() ?: return fallback
    val sm = startMatch.groupValues[2].toIntOrNull() ?: return fallback
    val eh = endMatch.groupValues[1].toIntOrNull() ?: return fallback
    val em = endMatch.groupValues[2].toIntOrNull() ?: return fallback
    if (sh !in 0..23 || sm !in 0..59 || eh !in 0..23 || em !in 0..59) return fallback
    val minutes = (eh * 60 + em) - (sh * 60 + sm)
    return if (minutes > 0) "${minutes}分钟" else fallback
}

/** 日视图“给周X加一节临时课”文字按钮的最小命中高度对齐全应用 48dp。 */
internal const val DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP = 48

@Composable
fun DayTimelineScheduleView(
    courses: List<CourseItem>,
    weekExams: List<ResolvedExamGridBlock>,
    today: LocalDate,
    nowMinuteOfDay: Int = -1,
    tomorrowCourses: List<ResolvedScheduledCourse> = emptyList(),
    selectedWeek: Int,
    selectedDay: Int,
    onSelectDay: (Int) -> Unit,
    startDateStr: String,
    campus: GdouCampus,
    isDark: Boolean,
    onCourseClick: (CourseItem) -> Unit,
    onExamClick: (ResolvedExamGridBlock) -> Unit,
    onJumpToTomorrow: (() -> Unit)? = null,
    onQuickAddCourse: ((Int) -> Unit)? = null,
    onOpenAgenda: (() -> Unit)? = null,
    onOpenEmptyClassroom: (() -> Unit)? = null
) {
    val semantic = haiyuSemanticColors(isDark)
    val weekDates = remember(startDateStr, selectedWeek) {
        GdouTimeRules.getWeekDates(startDateStr, selectedWeek)
    }
    val selectedDate = weekDates[(selectedDay - 1).coerceIn(0, 6)]
    val isViewingToday = selectedDate == today && nowMinuteOfDay >= 0
    val dayExams = remember(weekExams, selectedDay) {
        weekExams.filter { it.dayOfWeek == selectedDay }.sortedBy { it.startTime }
    }
    val dayCourses = remember(courses, selectedWeek, selectedDay, campus) {
        courses
            .filter { it.dayOfWeek == selectedDay && selectedWeek in it.weeks }
            .map { it to GdouTimeRules.resolveCourseTime(it, campus) }
            .sortedWith(
                compareBy<Pair<CourseItem, ResolvedCourseTime>> { it.second.startTime }
                    .thenBy { it.first.startSection }
                    .thenBy { it.first.endSection }
                    .thenBy { it.first.name }
            )
    }
    val conflictingIds = remember(courses, selectedWeek) {
        GdouTimeRules.findConflictingCourseIds(courses, selectedWeek)
    }
    val firstUpcomingCourseId = remember(dayCourses, isViewingToday, nowMinuteOfDay) {
        if (!isViewingToday) null
        else dayCourses.firstOrNull { (_, r) ->
            val st = GdouTimeRules.parseLocalTime(r.startTime)
            nowMinuteOfDay < st.hour * 60 + st.minute
        }?.first?.id
    }
    val showTomorrowPreview = shouldShowTodayTomorrowPreview(
        isViewingToday = isViewingToday,
        tomorrowCourseCount = tomorrowCourses.size
    )
    val isLargeFont = isLargeFontScale(LocalDensity.current.fontScale)
    val pageHorizontal = HaiyuEditorial.PageHorizontal
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = Modifier.fillMaxSize()) {
        // —— 日课页 masthead：serif 大日期 + 「今日」小印章，与首页 serif 周号共用同一套刊物语法 ——
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = pageHorizontal, end = pageHorizontal, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                EditorialOverline(text = "第 $selectedWeek 周 · 本日行程", color = primary)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 · ${GdouTimeRules.dayOfWeekLabel(selectedDay)}",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = if (isLargeFont) 21.sp else 24.sp,
                        lineHeight = if (isLargeFont) 27.sp else 31.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selectedDate == today) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = primary.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HaiyuEditorial.Hairline, primary.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "今日",
                        color = primary,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        // —— Editorial day strip：纸面 + 发丝线承载 7 天；选中日是深松绿「印章」，今日未选中用主色细线 + 主色文字。
        // 其余日期不再铺整块米色卡，只在纸面条上排 serif 数字，降低日期条的视觉重量。 ——
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
            border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = pageHorizontal)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 5.dp, vertical = 6.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (d in 1..7) {
                    val date = weekDates[d - 1]
                    val isSelected = d == selectedDay
                    val isToday = date == today
                    val count = remember(courses, selectedWeek, d) {
                        courses.count { it.dayOfWeek == d && selectedWeek in it.weeks }
                    }
                    val hasExam = remember(weekExams, d) {
                        weekExams.any { it.dayOfWeek == d }
                    }
                    // 选中日 = 深松绿印章（暗色用 primaryContainer 保证对比）；今日未选中 = 纸面 + 主色细描边与主色日期。
                    val selectedDayBg = if (isDark) MaterialTheme.colorScheme.primaryContainer else primary
                    val selectedDayFg = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
                    val dayLabelColor = when {
                        isSelected -> selectedDayFg
                        isToday -> primary
                        else -> onSurfaceVariant
                    }
                    val dayNumberColor = when {
                        isSelected -> selectedDayFg
                        isToday -> primary
                        else -> onSurface
                    }
                    val dotColor = when {
                        hasExam -> semantic.examAccent
                        count == 0 -> Color.Transparent
                        isSelected -> selectedDayFg
                        else -> primary
                    }
                    val tabShape = RoundedCornerShape(12.dp)
                    Surface(
                        shape = tabShape,
                        color = when {
                            isSelected -> selectedDayBg
                            isToday -> primary.copy(alpha = 0.07f)
                            else -> Color.Transparent
                        },
                        contentColor = onSurface,
                        border = if (isToday && !isSelected) {
                            BorderStroke(HaiyuEditorial.Hairline, primary.copy(alpha = if (isDark) 0.7f else 0.45f))
                        } else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 62.dp)
                            .clip(tabShape)
                            .selectable(selected = isSelected, role = Role.Tab) { onSelectDay(d) }
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp)
                        ) {
                            Text(
                                text = GdouTimeRules.dayOfWeekLabel(d).removePrefix("周"),
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                                color = dayLabelColor,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${date.dayOfMonth}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 16.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = dayNumberColor,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            if (hasExam && isSelected) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (count > 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(4.5.dp)
                                                .clip(CircleShape)
                                                .background(selectedDayFg)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .border(0.8.dp, selectedDayFg.copy(alpha = 0.85f), CircleShape)
                                            .background(semantic.examAccent)
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (dayCourses.isEmpty() && dayExams.isEmpty()) {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = pageHorizontal,
                    end = pageHorizontal,
                    top = 10.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                item(key = "empty_day_card") {
                    DayViewEmptyState(
                        selectedDay = selectedDay,
                        onQuickAddCourse = onQuickAddCourse
                    )
                }
                if (showTomorrowPreview) {
                    item(key = "tomorrow_preview_empty") {
                        DayViewTomorrowPreviewCard(
                            tomorrowCourses = tomorrowCourses,
                            tomorrowDayOfWeek = today.plusDays(1).dayOfWeek.value,
                            onJumpToTomorrow = onJumpToTomorrow
                        )
                    }
                }
            }
        } else {
            val timelineEntries = remember(dayExams, dayCourses) {
                buildList<Pair<Int, Any>> {
                    dayExams.forEach { ex ->
                        val t = GdouTimeRules.parseLocalTime(ex.startTime)
                        add((t.hour * 60 + t.minute) * 2 to ex)
                    }
                    dayCourses.forEach { pair ->
                        val t = GdouTimeRules.parseLocalTime(pair.second.startTime)
                        add(((t.hour * 60 + t.minute) * 2 + 1) to pair)
                    }
                }.sortedBy { it.first }
            }
            LazyColumn(
                contentPadding = PaddingValues(
                    start = pageHorizontal,
                    end = pageHorizontal,
                    top = 8.dp,
                    bottom = 20.dp
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                itemsIndexed(
                    items = timelineEntries,
                    key = { _, item ->
                        val entry = item.second
                        when (entry) {
                            is ResolvedExamGridBlock -> "exam_${entry.exam.id}_${entry.startTime}"
                            is Pair<*, *> -> "course_${(entry.first as CourseItem).id}"
                            else -> entry.hashCode()
                        }
                    }
                ) { index, (_, entry) ->
                    val isFirst = index == 0
                    val isLast = index == timelineEntries.lastIndex
                    when (entry) {
                        is ResolvedExamGridBlock -> {
                            val examPhase = remember(entry.startTime, entry.endTime, isViewingToday, nowMinuteOfDay) {
                                computeDayOccurrenceState(
                                    isViewingToday = isViewingToday,
                                    nowMinuteOfDay = nowMinuteOfDay,
                                    startTime = entry.startTime,
                                    endTime = entry.endTime
                                )
                            }
                            DayViewExamEntry(
                                examBlock = entry,
                                livePhase = examPhase,
                                isDark = isDark,
                                isFirst = isFirst,
                                isLast = isLast,
                                onClick = { onExamClick(entry) }
                            )
                        }
                        is Pair<*, *> -> {
                            val course = entry.first as CourseItem
                            val resolved = entry.second as ResolvedCourseTime
                            val accent = coursePaletteFor(course.colorIndex, isDark).accent
                            val livePhase = remember(resolved.startTime, resolved.endTime, isViewingToday, nowMinuteOfDay) {
                                computeDayOccurrenceState(
                                    isViewingToday = isViewingToday,
                                    nowMinuteOfDay = nowMinuteOfDay,
                                    startTime = resolved.startTime,
                                    endTime = resolved.endTime
                                )
                            }
                            val isNextUpcoming = livePhase == OccurrenceState.UPCOMING && course.id == firstUpcomingCourseId
                            DayViewCourseEntry(
                                course = course,
                                resolved = resolved,
                                accent = accent,
                                livePhase = livePhase,
                                isNextUpcoming = isNextUpcoming,
                                isConflicting = course.id in conflictingIds,
                                isFirst = isFirst,
                                isLast = isLast,
                                onClick = { onCourseClick(course) }
                            )
                        }
                    }
                }

                if (showTomorrowPreview) {
                    item(key = "tomorrow_preview_done") {
                        DayViewTomorrowPreviewCard(
                            tomorrowCourses = tomorrowCourses,
                            tomorrowDayOfWeek = today.plusDays(1).dayOfWeek.value,
                            onJumpToTomorrow = onJumpToTomorrow,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                } else {
                    item(key = "day_closing_summary") {
                        val allFinishedToday = isViewingToday &&
                            timelineEntries.all { (_, entry) ->
                                val phase = when (entry) {
                                    is ResolvedExamGridBlock -> computeDayOccurrenceState(true, nowMinuteOfDay, entry.startTime, entry.endTime)
                                    is Pair<*, *> -> {
                                        val r = entry.second as ResolvedCourseTime
                                        computeDayOccurrenceState(true, nowMinuteOfDay, r.startTime, r.endTime)
                                    }
                                    else -> null
                                }
                                phase == OccurrenceState.FINISHED
                            }
                        val nextLaterHint = remember(courses, weekExams, selectedWeek, selectedDay, campus) {
                            var found: String? = null
                            for (d in (selectedDay + 1)..7) {
                                val nextExam = weekExams
                                    .filter { it.dayOfWeek == d }
                                    .minByOrNull { it.startTime }
                                val nextCourse = courses
                                    .filter { it.dayOfWeek == d && selectedWeek in it.weeks }
                                    .map { it to GdouTimeRules.resolveCourseTime(it, campus) }
                                    .minByOrNull { it.second.startTime }
                                when {
                                    nextExam != null && (nextCourse == null || nextExam.startTime <= nextCourse.second.startTime) -> {
                                        found = "本周下一项：${GdouTimeRules.dayOfWeekLabel(d)} ${nextExam.startTime} 考试"
                                        break
                                    }
                                    nextCourse != null -> {
                                        found = "本周下一节课：${GdouTimeRules.dayOfWeekLabel(d)} ${nextCourse.second.startTime}"
                                        break
                                    }
                                }
                            }
                            found
                        }
                        DayViewClosingSummaryCard(
                            allFinishedToday = allFinishedToday,
                            itemCount = timelineEntries.size,
                            selectedWeek = selectedWeek,
                            selectedDay = selectedDay,
                            nextHint = nextLaterHint,
                            onOpenAgenda = onOpenAgenda,
                            onOpenEmptyClassroom = onOpenEmptyClassroom,
                            onQuickAddCourse = onQuickAddCourse,
                            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
                        )
                    }
                }

                if (showTomorrowPreview && onQuickAddCourse != null) {
                    item(key = "day_quick_add_btn") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            // Round 12：临时加课是低频次级动作，放在明日预告之后并降级为安静文字按钮；
                            // 仍保持 48dp 最小命中与动态星期文案、原回调/读屏语义不变。
                            TextButton(
                                onClick = { onQuickAddCourse(selectedDay) },
                                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                colors = ButtonDefaults.textButtonColors(contentColor = primary),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "给${GdouTimeRules.dayOfWeekLabel(selectedDay)}加一节临时课",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 日课页里的一条课程：左侧 serif 起止时间 + 节次，细发丝时间线与课程色圆点，右侧纸面卡片
 * （细描边、课程色左书签线、serif 课名、地点/教师小号 meta）。课程色只用于书签线与时间线圆点，
 * 文字全部使用主题墨色/语义角色，保证 12 套课程色与深浅主题下都可读。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayViewCourseEntry(
    course: CourseItem,
    resolved: ResolvedCourseTime,
    accent: Color,
    livePhase: OccurrenceState?,
    isNextUpcoming: Boolean,
    isConflicting: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit
) {
    val isOngoing = livePhase == OccurrenceState.ONGOING
    val isFinished = livePhase == OccurrenceState.FINISHED
    val showBadges = isOngoing || isFinished || isNextUpcoming || isConflicting || resolved.isSpecialStaggered
    val railColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
    val cardShape = RoundedCornerShape(14.dp)
    val interactionSource = remember(course.id) { MutableInteractionSource() }
    val cardBg = if (isFinished) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .drawBehind {
                val railX = (DayTimeGutterWidth + 6.dp).toPx()
                val dotY = 10.dp.toPx()
                if (!(isFirst && isLast)) {
                    drawLine(
                        color = railColor,
                        start = Offset(railX, if (isFirst) dotY else 0f),
                        end = Offset(railX, if (isLast) dotY else size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                drawCircle(
                    color = if (isFinished) accent.copy(alpha = 0.55f) else accent,
                    radius = 3.5.dp.toPx(),
                    center = Offset(railX, dotY)
                )
            }
            .padding(bottom = if (isLast) 4.dp else 12.dp)
    ) {
        DayTimeColumn(
            startTime = resolved.startTime,
            endTime = resolved.endTime,
            periodLabel = "${course.startSection}-${course.endSection}节",
            startColor = if (isFinished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.width(12.dp))
        // 课程色书签线贴合卡片左侧（2.5dp 统一宽度，3dp 紧隙）。
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(if (isFinished) accent.copy(alpha = 0.45f) else accent)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Surface(
            shape = cardShape,
            color = cardBg,
            border = BorderStroke(
                if (isOngoing) 1.5.dp else HaiyuEditorial.Hairline,
                when {
                    isOngoing -> accent
                    isFinished -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
                }
            ),
            tonalElevation = 0.dp,
            modifier = Modifier
                .weight(1f)
                .pressScale(interactionSource)
                .clip(cardShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = "查看课程详情",
                    onClick = onClick
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 12.dp)
            ) {
                if (showBadges) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 5.dp)
                    ) {
                        if (isOngoing) {
                            DayStatusTag(
                                text = "上课中",
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                borderColor = MaterialTheme.colorScheme.primary
                            )
                        } else if (isFinished) {
                            DayStatusTag(
                                text = "已结课",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (isNextUpcoming) {
                            DayStatusTag(
                                text = "下一节",
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                contentColor = MaterialTheme.colorScheme.primary,
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
                            )
                        }
                        if (isConflicting) {
                            DayStatusTag(
                                text = "时段冲突",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                            )
                        }
                        if (resolved.isSpecialStaggered) {
                            DayStatusTag(
                                text = "错峰",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
                Text(
                    text = course.name,
                    fontFamily = FontFamily.Serif,
                    fontSize = 16.5.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(course.location.ifBlank { "地点待定" })
                        if (course.teacher.isNotBlank()) append(" · ${course.teacher}")
                    },
                    style = HaiyuEditorial.Meta.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 日课页里的一场考试：接入实时状态（考试中/已结束/未开考）并使用语义赭陶色与暖染纸面。 */
@Composable
private fun DayViewExamEntry(
    examBlock: ResolvedExamGridBlock,
    livePhase: OccurrenceState?,
    isDark: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit
) {
    val ex = examBlock.exam
    val semantic = haiyuSemanticColors(isDark)
    val isOngoing = livePhase == OccurrenceState.ONGOING
    val isFinished = livePhase == OccurrenceState.FINISHED
    val examAccent = semantic.examAccent
    val railColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
    val cardShape = RoundedCornerShape(14.dp)
    val interactionSource = remember(ex.id, examBlock.startTime) { MutableInteractionSource() }
    val durationLabel = remember(examBlock.startTime, examBlock.endTime, ex.examType) {
        formatExamDurationLabel(
            startTime = examBlock.startTime,
            endTime = examBlock.endTime,
            fallback = ex.examType.ifBlank { "考试" }.take(4)
        )
    }
    val cardBg = when {
        isOngoing -> semantic.examContainer.copy(alpha = if (isDark) 0.55f else 0.48f)
        isFinished -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> semantic.examContainer.copy(alpha = if (isDark) 0.34f else 0.28f)
    }
    val cardBorder = when {
        isOngoing -> BorderStroke(1.5.dp, examAccent)
        isFinished -> BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        else -> BorderStroke(HaiyuEditorial.Hairline, examAccent.copy(alpha = 0.52f))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .drawBehind {
                val railX = (DayTimeGutterWidth + 6.dp).toPx()
                val dotY = 10.dp.toPx()
                if (!(isFirst && isLast)) {
                    drawLine(
                        color = railColor,
                        start = Offset(railX, if (isFirst) dotY else 0f),
                        end = Offset(railX, if (isLast) dotY else size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                drawCircle(
                    color = if (isFinished) examAccent.copy(alpha = 0.5f) else examAccent,
                    radius = 3.5.dp.toPx(),
                    center = Offset(railX, dotY)
                )
            }
            .padding(bottom = if (isLast) 4.dp else 12.dp)
    ) {
        DayTimeColumn(
            startTime = examBlock.startTime,
            endTime = examBlock.endTime,
            periodLabel = durationLabel,
            startColor = if (isFinished) MaterialTheme.colorScheme.onSurfaceVariant else examAccent
        )
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(if (isFinished) examAccent.copy(alpha = 0.42f) else examAccent)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Surface(
            shape = cardShape,
            color = cardBg,
            border = cardBorder,
            tonalElevation = 0.dp,
            modifier = Modifier
                .weight(1f)
                .pressScale(interactionSource)
                .clip(cardShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = "查看考试详情",
                    onClick = onClick
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        isOngoing -> DayStatusTag(
                            text = "考试中",
                            containerColor = examAccent,
                            contentColor = semantic.examOnAccent,
                            borderColor = examAccent
                        )
                        isFinished -> {
                            DayStatusTag(
                                text = "考试",
                                containerColor = semantic.examContainer.copy(alpha = 0.65f),
                                contentColor = semantic.examOnContainer,
                                borderColor = examAccent.copy(alpha = 0.25f)
                            )
                            DayStatusTag(
                                text = "已结束",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> DayStatusTag(
                            text = "考试",
                            containerColor = semantic.examContainer,
                            contentColor = semantic.examOnContainer,
                            borderColor = examAccent.copy(alpha = 0.40f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = ex.courseName,
                    fontFamily = FontFamily.Serif,
                    fontSize = 16.5.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isFinished) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(ex.location.ifBlank { "考场待定" })
                        if (ex.seatNumber.isNotBlank()) append(" · ${ex.seatNumber}号座")
                    },
                    style = HaiyuEditorial.Meta.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 日课底部杂志收尾摘要卡：把空旷余白变成克制的“今日完结 / 快捷入口”刊尾。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayViewClosingSummaryCard(
    allFinishedToday: Boolean,
    itemCount: Int,
    selectedWeek: Int,
    selectedDay: Int,
    nextHint: String?,
    onOpenAgenda: (() -> Unit)?,
    onOpenEmptyClassroom: (() -> Unit)?,
    onQuickAddCourse: ((Int) -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        ),
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HaiyuTideMark(
                    modifier = Modifier.width(28.dp).height(10.dp),
                    color = MaterialTheme.colorScheme.primary,
                    alpha = 0.45f,
                    strokeWidth = 1.2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (allFinishedToday) "今日安排已全部结束" else "第 $selectedWeek 周 · 当日共 $itemCount 项安排",
                    fontFamily = FontFamily.Serif,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = nextHint ?: "本周后续暂无其他排课，留点时间复盘或自习吧",
                style = HaiyuEditorial.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onOpenAgenda != null || onOpenEmptyClassroom != null || onQuickAddCourse != null) {
                Spacer(modifier = Modifier.height(8.dp))
                EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (onOpenAgenda != null) {
                        TextButton(
                            onClick = onOpenAgenda,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP.dp)
                        ) {
                            Text("本周议程", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onOpenEmptyClassroom != null) {
                        TextButton(
                            onClick = onOpenEmptyClassroom,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP.dp)
                        ) {
                            Text("查空教室", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onQuickAddCourse != null) {
                        TextButton(
                            onClick = { onQuickAddCourse(selectedDay) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "给${GdouTimeRules.dayOfWeekLabel(selectedDay)}加临时课",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 时间线左侧的 serif 起止时间与节次（tabular 数字对齐），供课程与考试两条 entry 共用。 */
@Composable
private fun DayTimeColumn(
    startTime: String,
    endTime: String,
    periodLabel: String,
    startColor: Color
) {
    Column(modifier = Modifier.width(DayTimeGutterWidth)) {
        Text(
            text = startTime,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = FontFamily.Serif,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = startColor,
            maxLines = 1,
            softWrap = false
        )
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = endTime,
            style = HaiyuEditorial.Meta.copy(fontSize = 10.5.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        if (periodLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = periodLabel,
                style = HaiyuEditorial.Meta.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/** 10dp 纸感语义小标（与首页 QuietStatusPill 同语法）：圆角 5dp + 1dp 细线，不用 999dp 胶囊。 */
@Composable
private fun DayStatusTag(
    text: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color = containerColor.copy(alpha = 0.32f)
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(5.dp),
        border = BorderStroke(HaiyuEditorial.Hairline, borderColor)
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
        )
    }
}

/**
 * 空日提示：不再是一张大块米色圆角卡，而是留白中的一页小 editorial —— 潮汐水印、serif 标题、
 * 一句轻说明、一道短细线；仅保留一个深松绿主 CTA（添加临时课程 / 日程）。
 */
@Composable
private fun DayViewEmptyState(
    selectedDay: Int,
    onQuickAddCourse: ((Int) -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HaiyuTideMark(
            modifier = Modifier.width(108.dp).height(38.dp),
            color = MaterialTheme.colorScheme.primary,
            alpha = 0.36f,
            strokeWidth = 1.6.dp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "${GdouTimeRules.dayOfWeekLabel(selectedDay)}没有排课与考试",
            modifier = Modifier.semantics { heading() },
            fontFamily = FontFamily.Serif,
            fontSize = 22.sp,
            lineHeight = 29.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "好好充电、泡图书馆或放松一下吧 ~",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(HaiyuEditorial.Hairline)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        if (onQuickAddCourse != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { onQuickAddCourse(selectedDay) },
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "添加临时课程 / 日程",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 明日预告：暖纸面 + 1dp 发丝线 + serif 标题/时间/课名。每条课程改为「时间列 + (serif 课名 / 地点 meta)」
 * 两行结构，1.3× 下不再和地点抢同一行；整卡仍是单一可点节点（onClickLabel「查看明日课表」），
 * 右上「查看明日 →」只做视觉提示（纸感小标，非胶囊）。
 */
@Composable
private fun DayViewTomorrowPreviewCard(
    tomorrowCourses: List<ResolvedScheduledCourse>,
    tomorrowDayOfWeek: Int,
    onJumpToTomorrow: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = shape,
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
        ),
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onJumpToTomorrow != null) {
                    Modifier
                        .clip(shape)
                        .clickable(role = Role.Button, onClickLabel = "查看明日课表", onClick = onJumpToTomorrow)
                } else Modifier
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "明日预告 · ${GdouTimeRules.dayOfWeekLabel(tomorrowDayOfWeek)}（共 ${tomorrowCourses.size} 节）",
                    fontFamily = FontFamily.Serif,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onJumpToTomorrow != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HaiyuEditorial.Hairline, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "查看明日",
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            Spacer(modifier = Modifier.height(4.dp))
            tomorrowCourses.take(3).forEachIndexed { index, item ->
                if (index > 0) {
                    EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.time.startTime,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.width(50.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.course.name,
                            fontFamily = FontFamily.Serif,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.course.location.ifBlank { "地点待定" },
                            style = HaiyuEditorial.Meta.copy(fontSize = 11.sp, lineHeight = 15.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (tomorrowCourses.size > 3) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "还有 ${tomorrowCourses.size - 3} 节课，点卡片查看明日完整日程",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
