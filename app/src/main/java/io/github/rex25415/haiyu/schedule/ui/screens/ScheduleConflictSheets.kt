package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.CourseOverlapCluster
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedCourseTime
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import androidx.compose.foundation.layout.statusBarsPadding
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.coursePaletteFor
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleConflictPickerSheet(
    conflictWeek: Int,
    conflictDay: Int,
    overlappedCourses: List<CourseItem>,
    resolvedTimeMap: Map<String, ResolvedCourseTime>,
    pinnedKeys: Set<String>,
    campus: GdouCampus,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onOpenCourse: (CourseItem) -> Unit,
    onTogglePin: (CourseItem) -> Unit,
    onRequestSingleWeekShift: (CourseItem, Int) -> Unit
) {
    val semantic = haiyuSemanticColors(isDark)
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = semantic.conflictAccent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${GdouTimeRules.dayOfWeekLabel(conflictDay)} 时段重叠（共 ${overlappedCourses.size} 门课）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "第 $conflictWeek 周该时间段存在多门课程时间冲突，点击任意一门可查看详情、编辑或「仅调第${conflictWeek}周」错开：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            overlappedCourses.forEach { c ->
                val resolved = resolvedTimeMap[c.id] ?: GdouTimeRules.resolveCourseTime(c, campus)
                val palette = coursePaletteFor(c.colorIndex, isDark)
                val isPinned = GdouTimeRules.courseConflictKey(c) in pinnedKeys
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = palette.container),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clickable {
                            onOpenCourse(c)
                        }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isPinned) "★ ${c.name}" else c.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.onContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = palette.accent,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "第${c.startSection}-${c.endSection}节 ${resolved.startTime}-${resolved.endTime}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) semantic.darkBadgeInk else Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = buildString {
                                append(c.location.ifBlank { "地点待定" })
                                if (c.teacher.isNotBlank()) append(" · ${c.teacher}")
                                append(" · ${GdouTimeRules.formatWeeksCompact(c.weeks)}")
                                if (resolved.isSpecialStaggered) append(" · 错峰")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onContainer.copy(alpha = 0.85f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    onTogglePin(c)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(if (isPinned) "取消置顶" else "置顶显示", fontSize = 11.5.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    onOpenCourse(c)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("查看详情", fontSize = 11.5.sp) }
                            FilledTonalButton(
                                onClick = {
                                    onRequestSingleWeekShift(c, conflictWeek)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("仅调第${conflictWeek}周", fontSize = 11.5.sp) }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleAllConflictsSheet(
    selectedWeek: Int,
    conflictClusters: List<Pair<Int, CourseOverlapCluster>>,
    campus: GdouCampus,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onOpenCourse: (CourseItem) -> Unit,
    onCompare: (Int, List<CourseItem>) -> Unit
) {
    val semantic = haiyuSemanticColors(isDark)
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            Text(
                text = "第 $selectedWeek 周时间冲突一览（共 ${conflictClusters.size} 处）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "点击任意课程可直接查看详情、编辑或「仅调本周」错开：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            conflictClusters.forEach { (day, cluster) ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${GdouTimeRules.dayOfWeekLabel(day)} 第${cluster.minStartSection}-${cluster.maxEndSection}节（${cluster.courses.size} 门课重叠）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = semantic.conflictAccent
                            )
                            TextButton(
                                onClick = {
                                    onCompare(day, cluster.courses)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("对比处理", fontSize = 11.5.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        cluster.courses.forEach { c ->
                            val r = GdouTimeRules.resolveCourseTime(c, campus)
                            val pal = coursePaletteFor(c.colorIndex, isDark)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onOpenCourse(c)
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(pal.accent)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = c.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${r.startTime}-${r.endTime} · ${c.location.ifBlank { "地点待定" }}" +
                                                if (r.isSpecialStaggered) " · 错峰" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
