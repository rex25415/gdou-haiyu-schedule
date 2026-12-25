package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark

/**
 * 快速切换教学周：Coastal Editorial 的「教学周索引」弹窗。
 *
 * 视觉结构：潮汐线 + overline + serif 刊头 → 学期进度细线 → 纸面周号索引格。
 * - 选中周：primary 实心圆角块（深松绿/主题强调色）；本周：纸面 + primary 描边；
 *   有考试的周只用 secondary 细描边与副标签提示，不再整格铺糖果底色；
 *   普通周：暖纸 surfaceContainerLowest + 1dp 发丝线；无课周更安静。
 * - 周号用 serif 数字，副标签保留原有「本周 · N考 / N门 · M考 / 无课」语义。
 *
 * 纯逻辑与无障碍约定保持不变：5/4/3 列、250/300dp 网格高度、1.2/1.9 字号阈值来自
 * [weekPickerColumnCount] / [weekPickerGridHeightDp]；每格仍是 Role.Button，
 * 保留 onClickLabel「查看第 N 周课表」、selected 与 weekCellContentDescription，
 * 取消 / 关闭 / 回到本周的文案与回调语义不变。
 */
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
    val remainingWeeks = (totalWeeks - actualCurrentWeek).coerceAtLeast(0)
    val progressLabel = termProgressLabel(
        phase = termWeekInfo.phase,
        progressFraction = progressFraction,
        remainingWeeks = remainingWeeks,
        daysUntilStart = termWeekInfo.daysUntilStart
    )
    val colorScheme = MaterialTheme.colorScheme
    val primary = colorScheme.primary
    val onPrimary = colorScheme.onPrimary
    val onPaper = colorScheme.onSurface
    val subdued = colorScheme.onSurfaceVariant
    val paperColor = colorScheme.surfaceContainerLowest
    val hairlineColor = colorScheme.outlineVariant
    val examColor = colorScheme.secondary

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
        title = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Editorial masthead：极细潮汐线 + 字距拉开的索引 overline。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HaiyuTideMark(
                        modifier = Modifier.width(26.dp).height(10.dp),
                        color = primary,
                        alpha = 0.9f,
                        strokeWidth = 1.1.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    EditorialOverline(text = "教学周 · 索引", color = primary)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "快速切换教学周",
                    style = MaterialTheme.typography.headlineMedium,
                    color = onPaper,
                    modifier = Modifier.semantics { heading() }
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = progressLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        color = primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    // 细进度线：3dp 轨道 + primary 进度，像刊物目录上的阅读进度刻度。
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = primary,
                        trackColor = hairlineColor.copy(alpha = 0.55f)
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
                    items(
                        count = totalWeeks,
                        key = { idx -> idx + 1 },
                        contentType = { "week_cell" }
                    ) { idx ->
                        val w = idx + 1
                        val isSelected = w == selectedWeek
                        val isNow = w == actualCurrentWeek
                        val weekCourseCount = remember(snapshot.courses, w) {
                            snapshot.courses.count { w in it.weeks }
                        }
                        val weekExamCount = examCountByWeek[w] ?: 0
                        val hasExam = weekExamCount > 0
                        val subLabel = weekCellSubLabel(
                            isNow = isNow,
                            weekExamCount = weekExamCount,
                            weekCourseCount = weekCourseCount
                        )
                        val isEmptyWeek = weekCourseCount == 0 && !hasExam && !isNow && !isSelected
                        val numberColor = when {
                            isSelected -> onPrimary
                            isNow -> primary
                            isEmptyWeek -> subdued.copy(alpha = 0.88f)
                            else -> onPaper
                        }
                        val subLabelColor = when {
                            isSelected -> onPrimary.copy(alpha = 0.9f)
                            isNow -> primary
                            hasExam -> examColor
                            isEmptyWeek -> subdued.copy(alpha = 0.88f)
                            else -> subdued.copy(alpha = 0.92f)
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) primary else paperColor,
                            contentColor = if (isSelected) onPrimary else onPaper,
                            border = when {
                                isSelected -> null
                                isNow -> BorderStroke(1.2.dp, primary)
                                hasExam -> BorderStroke(1.dp, examColor.copy(alpha = 0.62f))
                                weekCourseCount > 0 -> BorderStroke(
                                    1.dp,
                                    hairlineColor.copy(alpha = if (isDark) 0.85f else 0.78f)
                                )
                                else -> BorderStroke(
                                    1.dp,
                                    hairlineColor.copy(alpha = if (isDark) 0.45f else 0.42f)
                                )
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
                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "$w",
                                    fontFamily = FontFamily.Serif,
                                    color = numberColor,
                                    fontWeight = if (isSelected || isNow || hasExam) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 17.sp,
                                    lineHeight = 20.sp,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(1.dp))
                                Text(
                                    text = subLabel,
                                    fontSize = 9.2.sp,
                                    lineHeight = 11.5.sp,
                                    fontWeight = if (hasExam && !isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    softWrap = true,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    color = subLabelColor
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
                    },
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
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
