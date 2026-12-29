package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PracticeCoursesBottomSheet(
    practiceCourses: List<PracticeCourseItem>,
    title: String = "本学期整周实践 / 实训课程",
    onDismiss: () -> Unit
) {
    val totalCredits = remember(practiceCourses) {
        practiceCourses.sumOf { it.credit.toDoubleOrNull() ?: 0.0 }
    }

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EditorialSheetHeader(
                overline = "海屿空间 · 实践",
                title = title,
                trailing = if (practiceCourses.isNotEmpty()) {
                    {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(HaiyuEditorial.PillRadius)
                        ) {
                            Text(
                                text = buildString {
                                    append("${practiceCourses.size}门")
                                    if (totalCredits > 0.0) {
                                        append(" · ${String.format(Locale.US, "%.1f", totalCredits)}学分")
                                    }
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                } else null
            )

            Text(
                text = "以下为正方教务返回的整周实践、课程设计或实习安排（不占常规具体节次）：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (practiceCourses.isEmpty()) {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "本学期暂无整周实践课程",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "同步教务后，课程设计、集中实训与实习安排会自动汇总到这里。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    practiceCourses.forEach { pc ->
                        EditorialCard(
                            shape = RoundedCornerShape(14.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = pc.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (pc.credit.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "${pc.credit}学分",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                val metaText = listOfNotNull(
                                    pc.courseType.takeIf { it.isNotBlank() },
                                    pc.weeksText.takeIf { it.isNotBlank() }?.let { "周次：$it" },
                                    pc.teacher.takeIf { it.isNotBlank() }?.let { "指导：$it" }
                                ).joinToString(" · ").ifBlank { "整周实践环节" }
                                Text(
                                    text = metaText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (pc.note.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val prettyNote = pc.note
                                        .replace("$", " · ")
                                        .replace("&", " · ")
                                        .replace("*", " · ")
                                    Text(
                                        text = prettyNote,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            FilledTonalButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
            ) {
                Text("知道了")
            }
        }
    }
}
