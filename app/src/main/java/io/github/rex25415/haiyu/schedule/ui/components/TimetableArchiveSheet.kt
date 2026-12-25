package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.MAX_ARCHIVED_TIMETABLES
import io.github.rex25415.haiyu.schedule.data.archiveTermDisplayLabel
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 「历史学期课表」只读档案中心：
 * - 列表按保存时间倒序展示每次真实切学期前自动留存的旧课表（最多 [MAX_ARCHIVED_TIMETABLES] 个学期）；
 * - 点击进入只读详情：按星期分组看课程（时间/周次/教室/教师），以及实践环节与考试摘要；
 * - 不提供任何“覆盖当前学期”按钮，避免误操作；当前学期仍以教务同步结果为准。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableArchiveSheet(
    archives: List<ArchivedTimetable>,
    onDismiss: () -> Unit
) {
    val sortedArchives = remember(archives) { archives.sortedByDescending { it.savedAtMs } }
    var selectedArchiveId by remember { mutableStateOf<String?>(null) }
    val selectedArchive = selectedArchiveId?.let { id -> sortedArchives.firstOrNull { it.id == id } }

    ModalBottomSheet(
        // 详情态下系统返回 / 点遮罩 / 下滑只回到档案列表，不直接关掉整个「历史学期课表」Sheet；
        // 列表态才交给调用方关闭。
        onDismissRequest = {
            if (selectedArchiveId != null) {
                selectedArchiveId = null
            } else {
                onDismiss()
            }
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        if (selectedArchive != null) {
            ArchiveDetailContent(
                archive = selectedArchive,
                onBack = { selectedArchiveId = null }
            )
        } else {
            ArchiveListContent(
                archives = sortedArchives,
                onSelect = { selectedArchiveId = it.id }
            )
        }
    }
}

@Composable
private fun ArchiveListContent(
    archives: List<ArchivedTimetable>,
    onSelect: (ArchivedTimetable) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "历史学期课表",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (archives.isEmpty()) {
                        "切换学期时自动留存，只读回看"
                    } else {
                        "已自动留存 ${archives.size} 个学期 · 最新在前"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        if (archives.isEmpty()) {
            ArchiveEmptyState()
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(
                    items = archives,
                    key = { _, archive -> "${archive.id}-${archive.savedAtMs}" },
                    contentType = { _, _ -> "archive_card" }
                ) { index, archive ->
                    ArchiveCard(archive = archive, isLatest = index == 0, onSelect = onSelect)
                }
                item(key = "archive_list_footer", contentType = "archive_footer") {
                    Text(
                        text = "仅保留最近 $MAX_ARCHIVED_TIMETABLES 个学期 · 切换学期并成功同步新学期课表时自动留存，" +
                            "档案为只读快照，不会覆盖当前学期",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveEmptyState() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                shape = CircleShape,
                modifier = Modifier.size(54.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "还没有历史学期课表",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "切换学期并成功同步新学期课表时，会先把当前学期课表自动留存在这里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "之后在新学期继续同步，旧学期课表仍可随时回来只读查看，不会被新学期覆盖；" +
                    "首次同步、示例课表和纯手工旧数据不会生成档案。最多保留最近 $MAX_ARCHIVED_TIMETABLES 个学期。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ArchiveCard(
    archive: ArchivedTimetable,
    isLatest: Boolean,
    onSelect: (ArchivedTimetable) -> Unit
) {
    Surface(
        onClick = { onSelect(archive) },
        shape = RoundedCornerShape(16.dp),
        color = if (isLatest) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.32f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isLatest) 1.2.dp else 0.7.dp,
            color = if (isLatest) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = archive.archiveTermDisplayLabel(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isLatest) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondary,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "最近",
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "保存于 ${formatArchiveSavedTime(archive.savedAtMs)} · ${archive.campus.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "课程 ${archive.courses.size} 门 · 实践 ${archive.practiceCourses.size} 项 · 考试 ${archive.exams.size} 场",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "查看只读课表详情",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ArchiveDetailContent(
    archive: ArchivedTimetable,
    onBack: () -> Unit
) {
    val sortedCourses = remember(archive) {
        archive.courses.sortedWith(
            compareBy<CourseItem> { it.dayOfWeek }
                .thenBy { it.startSection }
                .thenBy { it.endSection }
                .thenBy { it.name }
        )
    }
    val coursesByDay = remember(sortedCourses) { sortedCourses.groupBy { it.dayOfWeek }.toSortedMap() }
    val sortedExams = remember(archive) {
        archive.exams.sortedWith(compareBy<ExamItem> { it.examTimeRaw }.thenBy { it.courseName })
    }
    val hasAnyContent = archive.courses.isNotEmpty() || archive.practiceCourses.isNotEmpty() || archive.exams.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 返回键触控区 ≥48dp（仅外盒从 38dp 补到 48dp，箭头图标仍为 22dp，视觉不变）。
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回历史学期列表",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(2.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = archive.archiveTermDisplayLabel(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    append("保存于 ").append(formatArchiveSavedTime(archive.savedAtMs))
                    append(" · ").append(archive.campus.label)
                    if (archive.lastSyncTime.isNotBlank()) append(" · 上次同步 ").append(archive.lastSyncTime)
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "只读档案 · 课程 ${archive.courses.size} 门 · 实践 ${archive.practiceCourses.size} 项 · 考试 ${archive.exams.size} 场",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "不影响当前学期",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (!hasAnyContent) {
            Text(
                text = "该档案没有可展示的课表内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 18.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 580.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (coursesByDay.isNotEmpty()) {
                    item(key = "section_courses", contentType = "section_header") {
                        ArchiveSectionHeader("课程安排", "按星期分组 · 共 ${sortedCourses.size} 门")
                    }
                    coursesByDay.forEach { (day, dayCourses) ->
                        item(key = "day_$day", contentType = "day_header") {
                            Text(
                                text = GdouTimeRules.dayOfWeekLabel(day),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 2.dp, start = 2.dp)
                            )
                        }
                        items(
                            items = dayCourses,
                            key = { course -> "course_${course.id}" },
                            contentType = { "course_row" }
                        ) { course -> ArchiveCourseRow(course) }
                    }
                }
                if (archive.practiceCourses.isNotEmpty()) {
                    item(key = "section_practice", contentType = "section_header") {
                        ArchiveSectionHeader("实践环节", "共 ${archive.practiceCourses.size} 项")
                    }
                    items(
                        items = archive.practiceCourses,
                        key = { practice -> "practice_${practice.id}" },
                        contentType = { "practice_row" }
                    ) { practice -> ArchivePracticeRow(practice) }
                }
                if (sortedExams.isNotEmpty()) {
                    item(key = "section_exams", contentType = "section_header") {
                        ArchiveSectionHeader("考试安排", "共 ${sortedExams.size} 场")
                    }
                    items(
                        items = sortedExams,
                        key = { exam -> "exam_${exam.id}" },
                        contentType = { "exam_row" }
                    ) { exam -> ArchiveExamRow(exam) }
                }
                item(key = "archive_detail_footer", contentType = "footer") {
                    Text(
                        text = "历史档案为只读快照：课程已包含当时的单周调课/调休结果，不会随之后的新学期同步而改变，也无法直接覆盖当前学期。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveSectionHeader(title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ArchiveCourseRow(course: CourseItem) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = course.name.trim().ifBlank { "未命名课程" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${GdouTimeRules.dayOfWeekLabel(course.dayOfWeek)} 第${course.startSection}-${course.endSection}节 · " +
                    GdouTimeRules.formatWeeksCompact(course.weeks),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "教室：${course.location.trim().ifBlank { "待定" }} · 教师：${course.teacher.trim().ifBlank { "待定" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArchivePracticeRow(practice: PracticeCourseItem) {
    val weeksText = when {
        practice.weeksText.isNotBlank() -> practice.weeksText.trim()
        practice.weeks.isNotEmpty() -> GdouTimeRules.formatWeeksCompact(practice.weeks)
        else -> "周次待定"
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = practice.name.trim().ifBlank { "未命名实践课" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val meta = buildString {
                append("周次：").append(weeksText)
                if (practice.teacher.isNotBlank()) append(" · 教师：").append(practice.teacher.trim())
                if (practice.credit.isNotBlank()) append(" · 学分：").append(practice.credit.trim())
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArchiveExamRow(exam: ExamItem) {
    val seat = if (exam.seatNumber.isNotBlank()) " · ${exam.seatNumber.trim()}号座" else ""
    val type = if (exam.examType.isNotBlank()) " · ${exam.examType.trim()}" else ""
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = exam.courseName.trim().ifBlank { "未知考试" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${exam.examTimeRaw.trim().ifBlank { "时间待定" }} · " +
                    "${exam.location.trim().ifBlank { "地点待定" }}$seat$type",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val ARCHIVE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun formatArchiveSavedTime(epochMs: Long): String {
    if (epochMs <= 0L) return "时间未知"
    return try {
        Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(ARCHIVE_TIME_FORMATTER)
    } catch (_: Exception) {
        "时间未知"
    }
}
