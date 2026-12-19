package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.ExamItem
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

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
 * v5 考试页「扫读优先」：
 * - 待考卡压缩成紧凑三行（课程名 / 时间 / 地点+周次胶囊），倒计时从 60dp 大方块收成 46dp 圆角小徽标；
 * - 置顶 / 更多仍是 48dp 触控，编辑 / 删除二次确认由外层 AcademicScreen 承接，回调不变；
 * - 已结束考试默认折叠为「已结束 N 场」一行（48dp 触控 + 展开/折叠语义），展开后历史卡的全部操作仍可达。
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
    // 展开「已结束 N 场」后旋屏 / 进程重建时保持展开状态（默认仍是折叠）；仅保存 Boolean，无需额外 key。
    var pastExpanded by rememberSaveable { mutableStateOf(false) }
    val nearestDaysLeft = remember(upcomingExams, today) {
        upcomingExams.mapNotNull { it.startDateTime?.toLocalDate() }
            .minOrNull()
            ?.let { ChronoUnit.DAYS.between(today, it) }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "exams_summary") {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    upcomingExams.isEmpty() -> "本学期 ${sortedExams.size} 项考试已全部结束"
                                    nearestDaysLeft == 0L -> "待考 ${upcomingExams.size} 场 · 今天有考试，加油！"
                                    nearestDaysLeft != null -> "待考 ${upcomingExams.size} 场 · 最近 $nearestDaysLeft 天后开考"
                                    else -> "待考 ${upcomingExams.size} 场 · 共 ${sortedExams.size} 项"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (pastCount > 0) {
                                    "已结束 $pastCount 场 / 共 ${sortedExams.size} 场 · 点图钉可置顶到桌面组件"
                                } else {
                                    "点图钉可置顶到桌面倒计时首行 · 点周次可直达课表"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onCopyExamsText,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("复制清单", fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    if (sortedExams.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (pastCount.toFloat() / sortedExams.size.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }
            }
        }

        items(upcomingExams, key = { "upcoming_${it.exam.id}" }) { prepared ->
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

/** 单张考试卡（待考与展开后的历史考试共用）：紧凑三段式，保留全部回调与触控语义。 */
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
    val exam = prepared.exam
    val dt = prepared.startDateTime
    val daysLeft = remember(dt, today) {
        dt?.let { ChronoUnit.DAYS.between(today, it.toLocalDate()) }
    }
    val endDt = prepared.endDateTime
    val isPast = endDt != null && endDt.isBefore(now)
    val isOngoing = dt != null && endDt != null && !dt.isAfter(now) && !isPast
    val examWeekNumber = remember(dt, semesterStartDate, totalWeeks) {
        if (dt == null || semesterStartDate.isBlank()) null
        else {
            val info = GdouTimeRules.calculateTermWeekInfo(semesterStartDate, totalWeeks, dt.toLocalDate())
            if (info.phase == TermWeekPhase.IN_TERM) info.clampedWeek else null
        }
    }
    var actionsMenuExpanded by remember(exam.id) { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isPast) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isPast) 0.68f else 1f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 0.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExamCountdownBadge(
                daysLeft = daysLeft,
                isPast = isPast,
                isOngoing = isOngoing,
                modifier = Modifier.widthIn(min = 46.dp)
            )

            Spacer(modifier = Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = exam.courseName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (exam.isPinned) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "置顶",
                                fontSize = 9.5.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(1.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Event,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    val prettyTime = exam.examTimeRaw
                        .ifBlank { "时间未公布" }
                        .replace("(", " ")
                        .replace("（", " ")
                        .replace(")", "")
                        .replace("）", "")
                        .trim()
                    Text(
                        text = prettyTime,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val hasLocation = exam.location.isNotBlank() || exam.seatNumber.isNotBlank()
                val weekJumpTarget = examWeekNumber?.takeIf { onJumpToExamWeek != null && !isPast }
                if (hasLocation || weekJumpTarget != null) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // 地点 / 座位允许 2 行：1.3× 下即使被周次胶囊挤压也换行而非截断。
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (hasLocation) {
                                Icon(
                                    Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = buildString {
                                        append(exam.location.ifBlank { "考场待定" })
                                        if (exam.seatNumber.isNotBlank()) append(" · ${exam.seatNumber}号座")
                                    },
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (weekJumpTarget != null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(role = Role.Button, onClickLabel = "跳到第${weekJumpTarget}周课表") {
                                        onJumpToExamWeek?.invoke(weekJumpTarget)
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = "第${weekJumpTarget}周 →",
                                        fontSize = 11.5.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 高频操作「置顶」保留为单个 48dp 图标；低频/破坏性的编辑、删除收进「更多」菜单（原语义与回调不变）。
            if (!isPast) {
                IconButton(
                    onClick = { onToggleExamPin(exam.id) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Rounded.PushPin,
                        contentDescription = if (exam.isPinned) "取消置顶这场考试" else "置顶这场考试到桌面小组件首行",
                        tint = if (exam.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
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
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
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

/** 紧凑倒计时徽标：替代原先 60dp 宽的大方块，仍保持一眼可辨的剩余天数 / 今天 / 进行中 / 待定状态。 */
@Composable
private fun ExamCountdownBadge(
    daysLeft: Long?,
    isPast: Boolean,
    isOngoing: Boolean,
    modifier: Modifier = Modifier
) {
    val container = when {
        isPast -> MaterialTheme.colorScheme.surfaceContainerHigh
        isOngoing -> MaterialTheme.colorScheme.errorContainer
        daysLeft != null && daysLeft <= 3 -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        modifier = modifier
    ) {
        when {
            isOngoing -> Text(
                text = "进行中",
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 9.dp)
            )
            isPast -> Text(
                text = "已结束",
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 9.dp)
            )
            daysLeft == null -> Text(
                text = "待定",
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 8.dp)
            )
            daysLeft == 0L -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "今天",
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "加油!",
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 1,
                    softWrap = false
                )
            }
            else -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "$daysLeft",
                    fontSize = 18.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (daysLeft <= 3) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "天后",
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = if (daysLeft <= 3) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/** 已结束考试的折叠 / 展开行：48dp 触控，stateDescription 标明当前折叠状态。 */
@Composable
private fun PastExamsFoldRow(
    pastCount: Int,
    upcomingCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = examPastFoldActionLabel(expanded)
            ) { onToggle() }
            .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = examPastFoldTitle(pastCount),
                    style = MaterialTheme.typography.labelLarge,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = examPastFoldSubtitle(upcomingCount, expanded),
                    style = MaterialTheme.typography.labelSmall,
                    lineHeight = 14.sp,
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
                                    .heightIn(min = 40.dp)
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
