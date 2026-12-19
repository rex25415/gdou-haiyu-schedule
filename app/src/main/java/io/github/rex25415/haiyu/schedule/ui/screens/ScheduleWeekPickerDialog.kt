package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot

@Composable
internal fun ScheduleWeekPickerDialog(
    snapshot: AppDataSnapshot,
    selectedWeek: Int,
    actualCurrentWeek: Int,
    totalWeeks: Int,
    termWeekInfo: TermWeekInfo,
    isDark: Boolean,
    maxGridSection: Int,
    onSelectWeek: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val settings = snapshot.settings
    // P1-1 大字号适配：≥1.2× 时改为 4 列（≥1.9× 3 列）并允许子标签 2 行、单元格改为最小高度，
    // 19 格周号与「本周·N考 / N门·M考」不再被固定 5 列 × 54dp × 单行硬裁；1.0× 保持 5 列原样。
    val fontScale = LocalDensity.current.fontScale
    val progressFraction = termProgressFraction(termWeekInfo.phase, actualCurrentWeek, totalWeeks)
    val progressPct = (progressFraction * 100f).toInt()
    val remainingWeeks = (totalWeeks - actualCurrentWeek).coerceAtLeast(0)
    val progressLabel = termProgressLabel(
        phase = termWeekInfo.phase,
        progressFraction = progressFraction,
        remainingWeeks = remainingWeeks,
        daysUntilStart = termWeekInfo.daysUntilStart
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("快速切换教学周") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = progressLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }
                val examCountByWeek = remember(snapshot.exams, settings.semesterStartDate, totalWeeks, settings.campus, settings.showExamsOnTimetable, maxGridSection) {
                    if (!settings.showExamsOnTimetable || snapshot.exams.isEmpty()) emptyMap()
                    else (1..totalWeeks).associateWith { w ->
                        GdouTimeRules.resolveExamsForWeek(
                            exams = snapshot.exams,
                            startDateStr = settings.semesterStartDate,
                            weekNumber = w,
                            campus = settings.campus,
                            maxSection = maxGridSection
                        ).size
                    }.filterValues { it > 0 }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(weekPickerColumnCount(fontScale)),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.height(weekPickerGridHeightDp(fontScale).dp)
                ) {
                items(totalWeeks) { idx ->
                    val w = idx + 1
                    val isSelected = w == selectedWeek
                    val isNow = w == actualCurrentWeek
                    val weekCourseCount = remember(snapshot.courses, w) {
                        snapshot.courses.count { w in it.weeks }
                    }
                    val weekExamCount = examCountByWeek[w] ?: 0
                    val hasExam = weekExamCount > 0
                    val examTintBg = if (isDark) Color(0xFF472C10) else Color(0xFFFFF5E6)
                    val examTintBorder = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
                    val examTintText = if (isDark) Color(0xFFFFCA80) else Color(0xFFB45309)
                    val subLabel = weekCellSubLabel(
                        isNow = isNow,
                        weekExamCount = weekExamCount,
                        weekCourseCount = weekCourseCount
                    )
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.primary
                            isNow -> MaterialTheme.colorScheme.primaryContainer
                            hasExam -> examTintBg
                            weekCourseCount == 0 -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f)
                            else -> MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        border = when {
                            isSelected -> null
                            isNow -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                            hasExam -> BorderStroke(1.dp, examTintBorder.copy(alpha = 0.72f))
                            weekCourseCount > 0 -> BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                            else -> BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        },
                        modifier = Modifier
                            .heightIn(min = 54.dp)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "查看第 $w 周课表",
                                onClick = { onSelectWeek(w) }
                            )
                            .semantics {
                                selected = isSelected
                                contentDescription = weekCellContentDescription(
                                    week = w,
                                    isSelected = isSelected,
                                    isNow = isNow,
                                    weekExamCount = weekExamCount,
                                    weekCourseCount = weekCourseCount
                                )
                            }
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "$w",
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    isNow -> MaterialTheme.colorScheme.onPrimaryContainer
                                    hasExam -> examTintText
                                    weekCourseCount == 0 -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = if (isSelected || isNow || hasExam) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 14.5.sp,
                                lineHeight = 17.sp
                            )
                            Text(
                                text = subLabel,
                                fontSize = 9.2.sp,
                                lineHeight = 11.5.sp,
                                fontWeight = if (hasExam && !isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                softWrap = true,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f)
                                    isNow -> MaterialTheme.colorScheme.primary
                                    hasExam -> examTintText
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                }
                            )
                        }
                    }
                }
            }
            }
        },
        confirmButton = {
            if (selectedWeek != actualCurrentWeek) {
                Button(
                    onClick = {
                        onSelectWeek(actualCurrentWeek)
                    }
                ) { Text("回到本周") }
            } else {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (selectedWeek != actualCurrentWeek) {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
