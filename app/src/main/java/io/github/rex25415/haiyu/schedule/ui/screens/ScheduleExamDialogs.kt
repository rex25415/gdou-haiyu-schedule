package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedExamGridBlock
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.components.DetailInfoRow
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal fun examCountdownBadgeColors(isDark: Boolean): Pair<Color, Color> {
    val semantic = haiyuSemanticColors(isDark)
    return semantic.examAccent to semantic.examOnAccent
}

internal fun splitExamDetailTitle(courseName: String, examType: String): Pair<String, String> {
    val trimmedName = courseName.trim().ifBlank { "考试" }
    val trimmedType = examType.trim().ifBlank { "考试" }
    // If courseName itself carries a trailing parenthetical exam-type suffix, split it cleanly to the subtitle.
    val match = EXAM_TRAILING_TYPE_REGEX.find(trimmedName)
    if (match != null) {
        val cleanTitle = trimmedName.substring(0, match.range.first).trim()
        val suffix = match.groupValues[1].trim()
        if (cleanTitle.isNotBlank() && suffix.isNotBlank()) {
            val combinedType = if (trimmedType != "考试" && !trimmedType.contains(suffix)) {
                "$trimmedType · $suffix"
            } else if (trimmedType != "考试") {
                trimmedType
            } else {
                suffix
            }
            return cleanTitle to combinedType
        }
    }
    return trimmedName to trimmedType
}

private val EXAM_TRAILING_TYPE_REGEX = Regex("""[（(]([^()（）]*(?:考试|考查|闭卷|开卷|补考|缓考|期末|期中)[^()（）]*)[)）]\s*$""")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleAllWeekExamsSheet(
    selectedWeek: Int,
    weekExams: List<ResolvedExamGridBlock>,
    today: LocalDate,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onOpenExam: (ResolvedExamGridBlock) -> Unit
) {
    val sortedWeekExams = remember(weekExams) {
        weekExams.sortedWith(compareBy<ResolvedExamGridBlock> { it.date }.thenBy { it.startTime })
    }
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
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "第 $selectedWeek 周全部考试（共 ${sortedWeekExams.size} 场）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val semantic = haiyuSemanticColors(isDark)
                sortedWeekExams.forEach { exBlock ->
                    val ex = exBlock.exam
                    val daysLeft = ChronoUnit.DAYS.between(today, exBlock.date)
                    val badgeText = examBadgeLabel(daysLeft)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = semantic.examContainer,
                        border = BorderStroke(1.dp, semantic.examAccent.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenExam(exBlock)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = ex.courseName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = semantic.examOnContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    val (badgeBg, badgeFg) = examCountdownBadgeColors(isDark)
                                    Surface(
                                        color = badgeBg,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = badgeText,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeFg,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${GdouTimeRules.dayOfWeekLabel(exBlock.dayOfWeek)} ${exBlock.date.monthValue}月${exBlock.date.dayOfMonth}日 · ${exBlock.startTime}–${exBlock.endTime}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantic.examOnContainer.copy(alpha = 0.85f)
                                )
                                Text(
                                    text = buildString {
                                        append(ex.location.ifBlank { "考场待定" })
                                        if (ex.seatNumber.isNotBlank()) append(" · ${ex.seatNumber}号座")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = semantic.examAccent
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = semantic.examAccent
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleExamDetailDialog(
    exBlock: ResolvedExamGridBlock,
    today: LocalDate,
    isDark: Boolean,
    onDismiss: () -> Unit
) {
    val ex = exBlock.exam
    val daysLeft = ChronoUnit.DAYS.between(today, exBlock.date)
    val countdownLabel = examCountdownLabel(daysLeft)
    val (displayTitle, displayExamType) = remember(ex.courseName, ex.examType) {
        splitExamDetailTitle(ex.courseName, ex.examType)
    }
    val semantic = haiyuSemanticColors(isDark)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape,
        tonalElevation = 0.dp,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = displayTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = displayExamType,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = semantic.examContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = countdownLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = semantic.examOnContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                DetailInfoRow(
                    icon = Icons.Rounded.AccessTime,
                    label = "考试时间",
                    value = ex.examTimeRaw.ifBlank { "${exBlock.date} ${exBlock.startTime}–${exBlock.endTime}" }
                )
                DetailInfoRow(
                    icon = Icons.Rounded.LocationOn,
                    label = "考场与座号",
                    value = buildString {
                        append(ex.location.ifBlank { "考场待定" })
                        if (ex.seatNumber.isNotBlank()) append(" · ${ex.seatNumber}号座")
                    }
                )
                if (ex.campus.isNotBlank()) {
                    DetailInfoRow(
                        icon = Icons.Rounded.School,
                        label = "校区",
                        value = ex.campus
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("知道了") }
        }
    )
}
