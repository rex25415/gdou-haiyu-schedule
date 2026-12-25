package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialInsetPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class PreparedExamItem(
    val exam: ExamItem,
    val startDateTime: LocalDateTime?,
    val endDateTime: LocalDateTime? = null
)

internal fun sortAcademicExams(exams: List<ExamItem>, now: LocalDateTime): List<PreparedExamItem> {
    return exams.map { ex ->
        val window = GdouTimeRules.parseExamTimeWindow(ex.examTimeRaw)
        PreparedExamItem(
            exam = ex,
            startDateTime = window?.let { LocalDateTime.of(it.first, it.second) },
            endDateTime = window?.let { LocalDateTime.of(it.first, it.third) }
        )
    }.sortedWith(
        compareBy<PreparedExamItem> {
            val dt = it.startDateTime
            when {
                dt == null -> 1
                it.endDateTime?.isBefore(now) == true -> 2
                else -> 0
            }
        }.thenByDescending {
            it.exam.isPinned
        }.thenBy {
            it.startDateTime?.toString() ?: "9999"
        }
    )
}

/**
 * EA-20：考试时间人性化格式化——含星期几，便于备考周一眼扫清哪天开考、是否撞周末。
 * 若日期解析失败则优雅回退至清理括号后的原始文案。
 */
internal fun formatExamScheduleDisplay(
    examTimeRaw: String,
    startDateTime: LocalDateTime?,
    endDateTime: LocalDateTime?
): String {
    if (startDateTime != null) {
        val dow = GdouTimeRules.dayOfWeekLabel(startDateTime.dayOfWeek.value)
        return if (endDateTime != null) {
            String.format(
                Locale.US,
                "%02d月%02d日 %s · %02d:%02d–%02d:%02d",
                startDateTime.monthValue,
                startDateTime.dayOfMonth,
                dow,
                startDateTime.hour,
                startDateTime.minute,
                endDateTime.hour,
                endDateTime.minute
            )
        } else {
            String.format(
                Locale.US,
                "%02d月%02d日 %s · %02d:%02d",
                startDateTime.monthValue,
                startDateTime.dayOfMonth,
                dow,
                startDateTime.hour,
                startDateTime.minute
            )
        }
    }
    return examTimeRaw
        .ifBlank { "时间未公布" }
        .replace("(", " ")
        .replace("（", " ")
        .replace(")", "")
        .replace("）", "")
        .trim()
}

private fun examWeekNumberFor(
    dt: LocalDateTime?,
    semesterStartDate: String,
    totalWeeks: Int
): Int? {
    if (dt == null || semesterStartDate.isBlank()) return null
    val info = GdouTimeRules.calculateTermWeekInfo(semesterStartDate, totalWeeks, dt.toLocalDate())
    return if (info.phase == TermWeekPhase.IN_TERM) info.clampedWeek else null
}

/**
 * v6 Coastal Editorial 2.0 考试页「登机牌票据 + 四档紧迫度 + 周次章节感」：
 * - 汇总卡进度条左右对称 16dp，并右对齐「已完成 X / Y 场」；
 * - 待考卡重构为左侧 50dp 倒计时票根 + 细腻虚线撕口 + 舒展三行信息 + 无框行内周次链接；
 * - 置顶 / 更多保持 48dp 触控；已结束考试默认折叠为「已结束 N 场」。
 */
@Composable
internal fun AcademicExamsPane(
    exams: List<ExamItem>,
    now: LocalDateTime,
    semesterStartDate: String = "",
    totalWeeks: Int = 20,
    onJumpToSync: () -> Unit,
    onEditExam: (ExamItem) -> Unit,
    onDeleteExam: (String) -> Unit,
    onToggleExamPin: (String) -> Unit,
    onCopyExamsText: () -> Unit,
    onJumpToExamWeek: ((Int) -> Unit)? = null
) {
    if (exams.isEmpty()) {
        EmptyAcademicHint(
            title = "暂无考试或校园倒数日",
            desc = "前往「教务」页点击「一键全同步」可自动获取学校公布的考试时间与座位号，或点右上角「+ 加倒计时」添加四六级、体测、放假倒计时。",
            onJumpToSync = onJumpToSync
        )
        return
    }

    val today = now.toLocalDate()
    val sortedExams = remember(exams, now) { sortAcademicExams(exams, now) }
    val sectionPlan = remember(sortedExams, now) { planExamSections(sortedExams, now) }
    val pastCount = sectionPlan.past.size
    val upcomingExams = sectionPlan.upcoming
    val upcomingWeekCounts = remember(upcomingExams, semesterStartDate, totalWeeks) {
        upcomingExams.mapNotNull { examWeekNumberFor(it.startDateTime, semesterStartDate, totalWeeks) }
            .groupingBy { it }
            .eachCount()
    }
    // 展开「已结束 N 场」后旋屏 / 进程重建时保持展开状态（默认仍是折叠）；仅保存 Boolean，无需额外 key。
    var pastExpanded by rememberSaveable { mutableStateOf(false) }
    val nearestDaysLeft = remember(upcomingExams, today) {
        upcomingExams.mapNotNull { it.startDateTime?.toLocalDate() }
            .minOrNull()
            ?.let { ChronoUnit.DAYS.between(today, it) }
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = HaiyuEditorial.PageHorizontal,
            end = HaiyuEditorial.PageHorizontal,
            top = 6.dp,
            bottom = 84.dp
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "exams_summary") {
            // EA-19：文字与进度条严格左右对称 padding(horizontal = 16.dp)，复制清单仅补偿 offset 对齐视觉右缘。
            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EditorialOverline(
                            text = "考试 · 待考汇总",
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onCopyExamsText,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .offset(x = 8.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("复制清单", fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Text(
                        text = when {
                            upcomingExams.isEmpty() -> "本学期 ${sortedExams.size} 项考试已全部结束"
                            nearestDaysLeft == 0L -> "待考 ${upcomingExams.size} 场 · 今天有考试，加油！"
                            nearestDaysLeft == 1L -> "待考 ${upcomingExams.size} 场 · 明天开考，稳住！"
                            nearestDaysLeft != null -> "待考 ${upcomingExams.size} 场 · 最近 $nearestDaysLeft 天后开考"
                            else -> "待考 ${upcomingExams.size} 场 · 共 ${sortedExams.size} 项"
                        },
                        style = HaiyuEditorial.SectionTitle.copy(fontSize = 19.sp, lineHeight = 25.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = if (pastCount > 0) {
                            "点图钉可置顶到桌面组件 · 点周次可直达课表"
                        } else {
                            "点图钉可置顶到桌面倒计时首行 · 点周次可直达课表"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (sortedExams.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "已完成 $pastCount / ${sortedExams.size} 场",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (pastCount.toFloat() / sortedExams.size.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            gapSize = 0.dp,
                            drawStopIndicator = {}
                        )
                    }
                }
            }
        }

        itemsIndexed(upcomingExams, key = { _, it -> "upcoming_${it.exam.id}" }) { index, prepared ->
            val currentWeek = examWeekNumberFor(prepared.startDateTime, semesterStartDate, totalWeeks)
            val previousWeek = if (index > 0) {
                examWeekNumberFor(upcomingExams[index - 1].startDateTime, semesterStartDate, totalWeeks)
            } else {
                null
            }
            // EA-17：跨周时轻插极简周次眉题，赋予时间轴章节感。
            val showWeekHeader = currentWeek != null && currentWeek != previousWeek && upcomingWeekCounts.size > 1
            if (showWeekHeader) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = if (index == 0) 2.dp else 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EditorialOverline(
                        text = "第 $currentWeek 周 · ${upcomingWeekCounts[currentWeek] ?: 1} 场",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    )
                    EditorialHairline(
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                }
            }
            AcademicExamCard(
                prepared = prepared,
                today = today,
                now = now,
                semesterStartDate = semesterStartDate,
                totalWeeks = totalWeeks,
                onEditExam = onEditExam,
                onDeleteExam = onDeleteExam,
                onToggleExamPin = onToggleExamPin,
                onJumpToExamWeek = onJumpToExamWeek
            )
        }

        if (sectionPlan.past.isNotEmpty()) {
            item(key = "exams_past_toggle") {
                PastExamsFoldRow(
                    pastCount = pastCount,
                    upcomingCount = upcomingExams.size,
                    expanded = pastExpanded,
                    onToggle = { pastExpanded = !pastExpanded }
                )
            }
            if (pastExpanded) {
                items(sectionPlan.past, key = { "past_${it.exam.id}" }) { prepared ->
                    AcademicExamCard(
                        prepared = prepared,
                        today = today,
                        now = now,
                        semesterStartDate = semesterStartDate,
                        totalWeeks = totalWeeks,
                        onEditExam = onEditExam,
                        onDeleteExam = onDeleteExam,
                        onToggleExamPin = onToggleExamPin,
                        onJumpToExamWeek = onJumpToExamWeek
                    )
                }
            }
        }
    }
}

/** 单张登机牌/杂志日程票据考试卡（待考与展开后的历史考试共用）：四档紧迫度 + 虚线撕口票根 + 座位高亮微签。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AcademicExamCard(
    prepared: PreparedExamItem,
    today: LocalDate,
    now: LocalDateTime,
    semesterStartDate: String,
    totalWeeks: Int,
    onEditExam: (ExamItem) -> Unit,
    onDeleteExam: (String) -> Unit,
    onToggleExamPin: (String) -> Unit,
    onJumpToExamWeek: ((Int) -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.isDarkSurfaceScheme()
    val semantic = haiyuSemanticColors(isDark)
    val exam = prepared.exam
    val dt = prepared.startDateTime
    val daysLeft = remember(dt, today) {
        dt?.let { ChronoUnit.DAYS.between(today, it.toLocalDate()) }
    }
    val endDt = prepared.endDateTime
    val isPast = endDt != null && endDt.isBefore(now)
    val isOngoing = dt != null && endDt != null && !dt.isAfter(now) && !isPast
    val isUrgent = !isPast && (isOngoing || (daysLeft != null && daysLeft <= 3L))
    val isNear = !isPast && !isUrgent && daysLeft != null && daysLeft in 4L..7L
    val examWeekNumber = remember(dt, semesterStartDate, totalWeeks) {
        examWeekNumberFor(dt, semesterStartDate, totalWeeks)
    }
    var actionsMenuExpanded by remember(exam.id) { mutableStateOf(false) }

    val cardBg = when {
        isPast -> cs.surfaceContainerLow
        isUrgent -> cs.errorContainer.copy(alpha = 0.14f)
        else -> cs.surfaceContainerLowest
    }
    val accentStripColor: Color? = when {
        isUrgent -> cs.error
        isNear -> semantic.examAccent
        else -> null
    }
    val accentStripWidth = if (isUrgent) 3.dp else 2.dp
    val cardBorderColor = when {
        isPast -> cs.outlineVariant.copy(alpha = 0.45f)
        isUrgent -> cs.error.copy(alpha = 0.28f)
        isNear -> semantic.examAccent.copy(alpha = 0.28f)
        else -> cs.outlineVariant.copy(alpha = 0.65f)
    }
    val prettyTime = remember(exam.examTimeRaw, dt, endDt) {
        formatExamScheduleDisplay(exam.examTimeRaw, dt, endDt)
    }
    val notchColor = cs.background
    val perfColor = cs.outlineVariant.copy(alpha = 0.68f)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(HaiyuEditorial.Hairline, cardBorderColor),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .alpha(if (isPast) 0.68f else 1f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (accentStripColor != null) {
                Box(
                    modifier = Modifier
                        .width(accentStripWidth)
                        .fillMaxHeight()
                        .background(accentStripColor)
                )
            }
            // 左侧 50dp 倒计时票根
            ExamCountdownBadge(
                daysLeft = daysLeft,
                isPast = isPast,
                isOngoing = isOngoing,
                isNear = isNear,
                nearAccent = semantic.examAccent,
                modifier = Modifier
                    .width(50.dp)
                    .padding(horizontal = 4.dp, vertical = 10.dp)
            )
            // 细腻虚线撕口 + 上下暖纸半圆缺口
            Canvas(
                modifier = Modifier
                    .width(10.dp)
                    .fillMaxHeight()
            ) {
                val cx = size.width / 2f
                val notchRadius = 4.dp.toPx()
                drawCircle(color = notchColor, radius = notchRadius, center = Offset(cx, 0f))
                drawCircle(color = notchColor, radius = notchRadius, center = Offset(cx, size.height))
                drawLine(
                    color = perfColor,
                    start = Offset(cx, notchRadius + 2.dp.toPx()),
                    end = Offset(cx, (size.height - notchRadius - 2.dp.toPx()).coerceAtLeast(notchRadius + 2.dp.toPx())),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                )
            }

            // 中间主信息（三行舒展左对齐，不被方框顶偏）
            val hasLocation = exam.location.isNotBlank() || exam.seatNumber.isNotBlank()
            val weekJumpTarget = examWeekNumber?.takeIf { onJumpToExamWeek != null && !isPast }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp, end = 2.dp, top = 10.dp, bottom = if (weekJumpTarget != null) 2.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = exam.courseName,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Serif,
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (exam.isPinned) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = cs.primary,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "置顶",
                                fontSize = 9.5.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                color = cs.onPrimary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Event,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = if (isUrgent) cs.error else if (isNear) semantic.examAccent else cs.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = prettyTime,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = cs.onSurfaceVariant
                    )
                }
                if (hasLocation) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.LocationOn,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = cs.primary
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = exam.location.ifBlank { "考场待定" },
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (exam.seatNumber.isNotBlank()) {
                            // EA-22：座位号高亮微签（primary + Bold + tnum）
                            EditorialInsetPill(
                                shape = RoundedCornerShape(6.dp),
                                containerColor = cs.primaryContainer.copy(alpha = 0.6f),
                                contentColor = cs.primary
                            ) {
                                Text(
                                    text = "${exam.seatNumber}号座",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = cs.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
                if (isUrgent) {
                    Text(
                        text = "考前确认：携带证件与文具 · 提前 15 分钟到场",
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        color = cs.error.copy(alpha = 0.88f),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (weekJumpTarget != null) {
                    // EA-18：降级为轻巧无外框行内链接，保持 >=48dp 触控高度。
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClickLabel = "跳到第${weekJumpTarget}周课表") {
                                onJumpToExamWeek?.invoke(weekJumpTarget)
                            }
                            .padding(end = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "第${weekJumpTarget}周课表 →",
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // 右侧操作栏：置顶与更多均保持显式 48dp IconButton，垂直居中对齐。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 2.dp)
            ) {
                if (!isPast) {
                    IconButton(
                        onClick = { onToggleExamPin(exam.id) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = if (exam.isPinned) "取消置顶这场考试" else "置顶这场考试到桌面小组件首行",
                            tint = if (exam.isPinned) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { actionsMenuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "更多操作",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = actionsMenuExpanded,
                        onDismissRequest = { actionsMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("编辑这场考试", fontSize = 13.sp) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                actionsMenuExpanded = false
                                onEditExam(exam)
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "删除这场考试",
                                    fontSize = 13.sp,
                                    color = cs.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = cs.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                actionsMenuExpanded = false
                                onDeleteExam(exam.id)
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * 登机牌票根倒计时（四档编辑体紧迫度 + tnum serif 28sp 大数字）：
 * 今天/明天人性化文案；<=3 天 error；4–7 天 examAccent 琥珀；>7 天 primary 宁静墨色。
 */
@Composable
private fun ExamCountdownBadge(
    daysLeft: Long?,
    isPast: Boolean,
    isOngoing: Boolean,
    isNear: Boolean,
    nearAccent: Color,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        when {
            isOngoing -> Text(
                text = "进行中",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = cs.error,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center
            )
            isPast -> Text(
                text = "已结束",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center
            )
            daysLeft == null -> Text(
                text = "待定",
                fontFamily = FontFamily.Serif,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = cs.primary,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center
            )
            daysLeft == 0L -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "今天",
                    fontFamily = FontFamily.Serif,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.error,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "加油!",
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = cs.error,
                    maxLines = 1,
                    softWrap = false
                )
            }
            daysLeft == 1L -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "明天",
                    fontFamily = FontFamily.Serif,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.error,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "冲刺",
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = cs.error,
                    maxLines = 1,
                    softWrap = false
                )
            }
            else -> {
                val inkColor = when {
                    daysLeft <= 3L -> cs.error
                    isNear -> nearAccent
                    else -> cs.primary
                }
                val subColor = when {
                    daysLeft <= 3L -> cs.error
                    isNear -> nearAccent.copy(alpha = 0.88f)
                    else -> cs.onSurfaceVariant
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$daysLeft",
                        fontFamily = FontFamily.Serif,
                        fontSize = 28.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Normal,
                        style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                        color = inkColor,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "天后",
                        fontSize = 9.5.sp,
                        lineHeight = 12.sp,
                        color = subColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/** 已结束考试的折叠 / 展开行：两张发丝线之间的一行 serif 目录条目，48dp 触控，stateDescription 标明折叠状态。 */
@Composable
private fun PastExamsFoldRow(
    pastCount: Int,
    upcomingCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 0.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
            .clickable(
                role = Role.Button,
                onClickLabel = examPastFoldActionLabel(expanded)
            ) { onToggle() }
            .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
    ) {
        EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = examPastFoldTitle(pastCount),
                    style = HaiyuEditorial.SectionTitle.copy(fontSize = 17.sp, lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = examPastFoldSubtitle(upcomingCount, expanded),
                    style = MaterialTheme.typography.labelSmall,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (expanded) "收起" else "展开",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddExamDialog(
    defaultLocation: String,
    existingExam: ExamItem? = null,
    onDismiss: () -> Unit,
    onSave: (ExamItem) -> Unit
) {
    var name by remember(existingExam) { mutableStateOf(existingExam?.courseName.orEmpty()) }
    var examType by remember(existingExam) { mutableStateOf(existingExam?.examType ?: "期末考试") }
    var timeRaw by remember(existingExam) {
        mutableStateOf(existingExam?.examTimeRaw?.ifBlank { "${LocalDate.now().plusDays(7)}(09:00-11:00)" } ?: "${LocalDate.now().plusDays(7)}(09:00-11:00)")
    }
    var location by remember(existingExam, defaultLocation) {
        mutableStateOf(existingExam?.location ?: defaultLocation)
    }
    var seat by remember(existingExam) { mutableStateOf(existingExam?.seatNumber.orEmpty()) }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existingExam == null) "添加考试 / 校园倒数日" else "编辑考试与倒数日") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (existingExam == null) {
                    // 倒计时预设改为自适应换行：大字号 / 窄屏时整枚换行，6 个预设始终完整可见。
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                    ) {
                        listOf(
                            Triple("英语四级", "考证倒计时", defaultLocation),
                            Triple("英语六级", "考证倒计时", defaultLocation),
                            Triple("放假倒计时", "放假倒数日", ""),
                            Triple("体能测试", "体测倒计时", "田径场"),
                            Triple("计算机二级", "考证倒计时", defaultLocation),
                            Triple("考研初试", "考试倒计时", "")
                        ).forEach { (presetName, presetType, presetLoc) ->
                            val sel = name == presetName
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(8.dp),
                                border = if (sel) null else BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .selectable(selected = sel, role = Role.RadioButton) {
                                        name = presetName
                                        examType = presetType
                                        location = presetLoc
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                ) {
                                    if (sel) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = presetName,
                                        fontSize = 12.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（如 英语四级 / 放假倒计时）*") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("日期与时段", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { showDatePicker = true }) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("从日历选日期", fontSize = 12.sp)
                    }
                }
                OutlinedTextField(
                    value = timeRaw,
                    onValueChange = { timeRaw = it },
                    label = { Text("时间（YYYY-MM-DD(HH:MM-HH:MM)）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("地点 / 考场（放假等倒数日可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = seat,
                    onValueChange = { seat = it },
                    label = { Text("座位号（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        val saved = if (existingExam != null) {
                            existingExam.copy(
                                courseName = trimmed,
                                examTimeRaw = timeRaw.trim(),
                                location = location.trim(),
                                seatNumber = seat.trim(),
                                examType = examType,
                                isDemo = false
                            )
                        } else {
                            ExamItem(
                                courseName = trimmed,
                                examTimeRaw = timeRaw.trim(),
                                location = location.trim(),
                                seatNumber = seat.trim(),
                                examType = examType,
                                isManual = true
                            )
                        }
                        onSave(saved)
                    }
                }
            ) { Text(if (existingExam == null) "添加" else "保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showDatePicker) {
        val initDate = GdouTimeRules.parseExamStartDateTime(timeRaw)?.toLocalDate() ?: LocalDate.now().plusDays(7)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        state.selectedDateMillis?.let { ms ->
                            val pickedDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            timeRaw = GdouTimeRules.replaceExamDateKeepingTime(timeRaw, pickedDate)
                        }
                        showDatePicker = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}
