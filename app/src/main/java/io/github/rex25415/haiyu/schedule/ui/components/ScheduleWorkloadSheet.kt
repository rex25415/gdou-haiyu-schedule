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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialInsetPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import java.util.Locale

internal data class WorkloadCourseEntry(
    val name: String,
    val teacher: String,
    val credit: Double,
    val examMethod: String,
    val courseType: String,
    val isMajorCore: Boolean,
    val hourBreakdown: String,
    val totalHours: String,
    val enrolledCount: String,
    val totalSectionsInTerm: Int,
    val firstWeek: Int
)

internal data class TermWorkloadSummary(
    val distinctCourses: List<WorkloadCourseEntry>,
    val examCourses: List<WorkloadCourseEntry>,
    val assessmentCourses: List<WorkloadCourseEntry>,
    val otherMethodCourses: List<WorkloadCourseEntry>,
    val practiceCredits: Double,
    val totalCredits: Double,
    val coreCourseCount: Int,
    val weeklySections: List<Pair<Int, Int>>,
    val peakWeek: Int,
    val peakWeekSections: Int
)

/**
 * 纯函数计算本学期学业负荷与考核方式盘点（0 额外网络请求，全部基于已拉取的教务课表字段）：
 * - 按课程名去重汇总学分与学期总节次；
 * - 区分「考试课」（笔试/闭卷）与「考查课」（大作业/实验/论文），辅助期末复习排优先级；
 * - 计算 1..totalWeeks 每周总节次热力，定位全学期最忙周次。
 */
internal fun computeTermWorkload(
    courses: List<CourseItem>,
    practiceCourses: List<PracticeCourseItem>,
    totalWeeks: Int
): TermWorkloadSummary {
    val weeksCap = totalWeeks.coerceIn(1, 30)
    val weekBuckets = IntArray(weeksCap + 1)
    for (c in courses) {
        val span = (c.endSection - c.startSection + 1).coerceAtLeast(1)
        for (w in c.weeks) {
            if (w in 1..weeksCap) {
                weekBuckets[w] += span
            }
        }
    }

    val grouped = courses.groupBy { it.name.trim() }.filterKeys { it.isNotEmpty() }
    val distinct = grouped.map { (name, items) ->
        val first = items.first()
        val credit = items.firstNotNullOfOrNull { it.credit.trim().toDoubleOrNull()?.takeIf { v -> v > 0.0 } } ?: 0.0
        val teacher = items.map { it.teacher.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" / ")
        val examMethod = items.firstOrNull { it.examMethod.isNotBlank() }?.examMethod.orEmpty().trim()
        val courseType = items.firstOrNull { it.courseType.isNotBlank() }?.courseType.orEmpty().trim()
        val isCore = items.any { it.isMajorCore }
        val hourBreakdown = items.firstOrNull { it.hourBreakdown.isNotBlank() }?.hourBreakdown.orEmpty().trim()
        val totalHours = items.firstOrNull { it.totalHours.isNotBlank() }?.totalHours.orEmpty().trim()
        val enrolled = items.firstOrNull { it.enrolledCount.isNotBlank() }?.enrolledCount.orEmpty().trim()
        val totalSections = items.sumOf { item ->
            val span = (item.endSection - item.startSection + 1).coerceAtLeast(1)
            span * item.weeks.size
        }
        val minWeek = items.flatMap { it.weeks }.minOrNull() ?: 1
        WorkloadCourseEntry(
            name = name,
            teacher = teacher,
            credit = credit,
            examMethod = examMethod,
            courseType = courseType,
            isMajorCore = isCore,
            hourBreakdown = hourBreakdown,
            totalHours = totalHours,
            enrolledCount = enrolled,
            totalSectionsInTerm = totalSections,
            firstWeek = minWeek
        )
    }.sortedWith(compareByDescending<WorkloadCourseEntry> { it.isMajorCore }.thenByDescending { it.credit }.thenBy { it.name })

    val courseCredits = distinct.sumOf { it.credit }
    val practiceCredits = practiceCourses
        .distinctBy { it.name.trim() }
        .sumOf { it.credit.trim().toDoubleOrNull()?.takeIf { v -> v > 0.0 } ?: 0.0 }

    val examList = distinct.filter { it.examMethod.contains("考试") }
    val assessmentList = distinct.filter { it.examMethod.contains("考查") }
    val otherList = distinct.filter { !it.examMethod.contains("考试") && !it.examMethod.contains("考查") }

    val weekly = (1..weeksCap).map { w -> w to weekBuckets[w] }
    val peak = weekly.maxByOrNull { it.second } ?: (1 to 0)

    return TermWorkloadSummary(
        distinctCourses = distinct,
        examCourses = examList,
        assessmentCourses = assessmentList,
        otherMethodCourses = otherList,
        practiceCredits = practiceCredits,
        totalCredits = courseCredits + practiceCredits,
        coreCourseCount = distinct.count { it.isMajorCore },
        weeklySections = weekly,
        peakWeek = peak.first,
        peakWeekSections = peak.second
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleWorkloadBottomSheet(
    courses: List<CourseItem>,
    practiceCourses: List<PracticeCourseItem>,
    currentWeek: Int,
    totalWeeks: Int,
    academicYearLabel: String,
    onJumpToWeek: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val summary = remember(courses, practiceCourses, totalWeeks) {
        computeTermWorkload(courses, practiceCourses, totalWeeks)
    }
    var filterTab by remember { mutableIntStateOf(0) } // 0=考试课, 1=考查课, 2=全部课程

    val displayed = remember(summary, filterTab) {
        when (filterTab) {
            0 -> if (summary.examCourses.isNotEmpty()) summary.examCourses else summary.distinctCourses
            1 -> summary.assessmentCourses
            else -> summary.distinctCourses
        }
    }

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        containerColor = cs.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EditorialSheetHeader(
                overline = academicYearLabel.ifBlank { "本学期课表盘点" },
                title = "学业负荷与考核盘点"
            )

            // 1. Headline 3-column metrics ledger
            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WorkloadMetricCol(
                            label = "本学期总学分",
                            value = String.format(Locale.US, "%.1f", summary.totalCredits),
                            unit = "分",
                            modifier = Modifier.weight(1f)
                        )
                        WorkloadVerticalRule()
                        WorkloadMetricCol(
                            label = "考试课",
                            value = "${summary.examCourses.size}",
                            unit = "门",
                            modifier = Modifier.weight(1f)
                        )
                        WorkloadVerticalRule()
                        WorkloadMetricCol(
                            label = "考查课",
                            value = "${summary.assessmentCourses.size}",
                            unit = "门",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EditorialInsetPill(
                            shape = RoundedCornerShape(8.dp),
                            containerColor = cs.surfaceContainerLow,
                            contentColor = cs.onSurfaceVariant
                        ) {
                            Text(
                                text = "理论/实验 ${summary.distinctCourses.size} 门",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        if (practiceCourses.isNotEmpty()) {
                            EditorialInsetPill(
                                shape = RoundedCornerShape(8.dp),
                                containerColor = cs.surfaceContainerLow,
                                contentColor = cs.onSurfaceVariant
                            ) {
                                Text(
                                    text = "实践环节 ${practiceCourses.size} 门 (${String.format(Locale.US, "%.1f", summary.practiceCredits)}分)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (summary.coreCourseCount > 0) {
                            EditorialInsetPill(
                                shape = RoundedCornerShape(8.dp),
                                containerColor = cs.primaryContainer.copy(alpha = 0.65f),
                                contentColor = cs.onPrimaryContainer
                            ) {
                                Text(
                                    text = "专业核心课 ${summary.coreCourseCount} 门",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Weekly workload bar chart across 1..totalWeeks
            if (summary.peakWeekSections > 0) {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EditorialOverline(text = "各周课时密度分布")
                            Text(
                                text = "第 ${summary.peakWeek} 周最忙 · ${summary.peakWeekSections} 节",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = cs.primary
                            )
                        }
                        val barPrimary = cs.primary
                        val barMuted = cs.primary.copy(alpha = 0.28f)
                        val barPeak = cs.tertiary
                        val baseLine = cs.outlineVariant.copy(alpha = 0.5f)
                        val maxVal = summary.peakWeekSections.coerceAtLeast(1).toFloat()
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                        ) {
                            val count = summary.weeklySections.size.coerceAtLeast(1)
                            val slotW = size.width / count
                            val barW = (slotW * 0.62f).coerceIn(4.dp.toPx(), 18.dp.toPx())
                            val chartH = size.height - 2.dp.toPx()
                            drawLine(
                                color = baseLine,
                                start = Offset(0f, chartH),
                                end = Offset(size.width, chartH),
                                strokeWidth = 1.dp.toPx()
                            )
                            summary.weeklySections.forEachIndexed { idx, (weekNo, secCount) ->
                                val ratio = (secCount / maxVal).coerceIn(0f, 1f)
                                val h = if (secCount > 0) (chartH * ratio).coerceAtLeast(4.dp.toPx()) else 0f
                                val left = idx * slotW + (slotW - barW) / 2f
                                val color = when {
                                    weekNo == currentWeek -> barPrimary
                                    weekNo == summary.peakWeek -> barPeak
                                    else -> barMuted
                                }
                                if (h > 0f) {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(left, chartH - h),
                                        size = Size(barW, h),
                                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "第 1 周",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = cs.onSurfaceVariant
                            )
                            Text(
                                text = "当前第 $currentWeek 周（深绿） · 峰值第 ${summary.peakWeek} 周",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = cs.onSurfaceVariant
                            )
                            Text(
                                text = "第 ${summary.weeklySections.size} 周",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 3. Exam vs Assessment course inventory
            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EditorialOverline(text = "考核方式分类清单（点课程跳至首周）")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val tabs = listOf(
                            "考试课 (${summary.examCourses.size})",
                            "考查课 (${summary.assessmentCourses.size})",
                            "全部 (${summary.distinctCourses.size})"
                        )
                        tabs.forEachIndexed { idx, label ->
                            val selected = filterTab == idx
                            Box(
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                FilterChip(
                                    selected = selected,
                                    onClick = { filterTab = idx },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = cs.primary,
                                        selectedLabelColor = cs.onPrimary
                                    ),
                                    label = {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (displayed.isEmpty()) {
                        Text(
                            text = "当前分类暂无课程记录（请先从教务同步完整课表）",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    } else {
                        displayed.forEachIndexed { idx, item ->
                            if (idx > 0) EditorialHairline(color = cs.outlineVariant.copy(alpha = 0.45f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button) {
                                        onDismiss()
                                        onJumpToWeek(item.firstWeek)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (item.isMajorCore) {
                                            Surface(
                                                color = cs.primaryContainer,
                                                shape = RoundedCornerShape(5.dp)
                                            ) {
                                                Text(
                                                    text = "核心",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = cs.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    val sub = listOfNotNull(
                                        item.examMethod.takeIf { it.isNotBlank() },
                                        item.hourBreakdown.takeIf { it.isNotBlank() }
                                            ?: item.totalHours.takeIf { it.isNotBlank() }?.let { "${it}学时" },
                                        item.teacher.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    color = cs.surfaceContainerLow,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(HaiyuEditorial.Hairline, cs.outlineVariant.copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        text = if (item.credit > 0.0) "${String.format(Locale.US, "%.1f", item.credit)}分" else "${item.totalSectionsInTerm}节",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = cs.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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

@Composable
private fun WorkloadMetricCol(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
            maxLines = 1
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Serif,
                fontSize = 26.sp,
                lineHeight = 31.sp,
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                color = cs.onSurface
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
    }
}

@Composable
private fun WorkloadVerticalRule() {
    Box(
        modifier = Modifier
            .width(HaiyuEditorial.Hairline)
            .height(36.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    )
}
