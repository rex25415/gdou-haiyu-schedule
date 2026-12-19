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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.GraduationCreditTargets
import io.github.rex25415.haiyu.schedule.model.TaskListFilter
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.filterAndSortTasks
import io.github.rex25415.haiyu.schedule.model.formatTaskDueDateTime
import io.github.rex25415.haiyu.schedule.model.isTaskOverdue
import io.github.rex25415.haiyu.schedule.model.normalizeTaskPriority
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.model.postponeTaskOneDay
import io.github.rex25415.haiyu.schedule.model.taskPriorityLabel
import io.github.rex25415.haiyu.schedule.model.taskReminderSummary
import io.github.rex25415.haiyu.schedule.ui.components.HaiyuSoftSegmentedTabRow
import io.github.rex25415.haiyu.schedule.ui.components.QuickAddTaskDialog
import io.github.rex25415.haiyu.schedule.ui.components.gradesTabTitle
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicScreen(
    snapshot: AppDataSnapshot,
    isDark: Boolean = false,
    visitNonce: Int = 0,
    requestedSubTab: Int = -1,
    subTabRequestNonce: Int = 0,
    lastGradeSkipReason: String? = null,
    onSubTabChanged: (Int) -> Unit = {},
    onJumpToSync: () -> Unit,
    onAddTask: (TodoTaskItem) -> Unit,
    onToggleTaskDone: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onClearCompletedTasks: () -> Unit,
    onAddGrade: (GradeItem) -> Unit,
    onUpdateGrade: (GradeItem) -> Unit = {},
    onUpdateCreditTargets: (GraduationCreditTargets) -> Unit = {},
    onDeleteGrade: (String) -> Unit,
    onAddExam: (ExamItem) -> Unit,
    onDeleteExam: (String) -> Unit,
    onToggleExamPin: (String) -> Unit = {},
    onCopyExamsText: () -> Unit = {},
    onJumpToExamWeek: (Int) -> Unit = {},
    openAddTaskRequestNonce: Int = 0,
    onOpenAddTaskRequestConsumed: () -> Unit = {}
) {
    val smartDefaultTab = remember(snapshot.tasks, snapshot.grades.size, snapshot.exams.size) {
        val pending = snapshot.tasks.count { !it.isDone }
        when {
            pending > 0 -> 0
            snapshot.grades.isNotEmpty() -> 1
            snapshot.exams.isNotEmpty() -> 2
            else -> 0
        }
    }
    var tabIndex by remember {
        mutableIntStateOf(if (requestedSubTab in 0..2) requestedSubTab else smartDefaultTab)
    } // 0 = Tasks DDL, 1 = Grades & GPA, 2 = Exams
    LaunchedEffect(subTabRequestNonce) {
        if (subTabRequestNonce > 0 && requestedSubTab in 0..2) {
            tabIndex = requestedSubTab
        }
    }
    val privacyShieldEnabled = snapshot.settings.privacyShieldGrades
    // 「本次显示」只对本次成绩页访问有效：切子 Tab、离开整个学业页（页面被移出组合）或进程重建都会恢复隐藏。
    var gradesRevealedForVisit by remember { mutableStateOf(false) }
    // 每次重新进入学业 Tab 都复位；即使 Crossfade 尚未销毁旧组合（快速切回）也不会沿用上次的显示状态。
    LaunchedEffect(visitNonce) {
        gradesRevealedForVisit = false
    }
    LaunchedEffect(tabIndex) {
        if (tabIndex != 1) gradesRevealedForVisit = false
    }
    // 设置里重新打开遮罩时立即生效；关闭遮罩则直接恢复正常展示，不需要额外操作。
    LaunchedEffect(privacyShieldEnabled) {
        if (privacyShieldEnabled) gradesRevealedForVisit = false
    }

    // Auto-refresh local date/time on ON_RESUME and every minute so exam & DDL countdowns tick over midnight automatically!
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowDateTime by remember { mutableStateOf(LocalDateTime.now()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowDateTime = LocalDateTime.now()
            }
            if (event == Lifecycle.Event.ON_STOP) {
                // 切到后台/锁屏再回来也重新隐藏，避免公共场合把成绩留在最近任务预览里。
                gradesRevealedForVisit = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowDateTime = LocalDateTime.now()
        }
    }

    var showAddTaskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TodoTaskItem?>(null) }
    var showAddGradeDialog by remember { mutableStateOf(false) }
    var showAddExamDialog by remember { mutableStateOf(false) }
    var editingExam by remember { mutableStateOf<ExamItem?>(null) }
    var pendingDeleteTask by remember { mutableStateOf<TodoTaskItem?>(null) }
    var pendingDeleteExam by remember { mutableStateOf<ExamItem?>(null) }
    var showClearCompletedConfirm by remember { mutableStateOf(false) }

    // 桌面「记 DDL」快捷方式 / 外部一次性请求：进入作业页时直接打开新建表单（消费后归零，避免重进重开）。
    LaunchedEffect(openAddTaskRequestNonce) {
        if (openAddTaskRequestNonce > 0) {
            tabIndex = 0
            editingTask = null
            showAddTaskDialog = true
            onOpenAddTaskRequestConsumed()
        }
    }

    val pendingTaskCount = remember(snapshot.tasks) { snapshot.tasks.count { !it.isDone } }
    val courseNames = remember(snapshot.courses) { snapshot.courses.map { it.name }.distinct() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
        ) {
            // Top Header with 3-Segment Switch
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "学业中心",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    when (tabIndex) {
                                        0 -> {
                                            editingTask = null
                                            showAddTaskDialog = true
                                        }
                                        1 -> showAddGradeDialog = true
                                        else -> {
                                            editingExam = null
                                            showAddExamDialog = true
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    when (tabIndex) {
                                        0 -> "记 DDL"
                                        1 -> "模拟算分"
                                        else -> "加倒计时"
                                    }
                                )
                            }
                            TextButton(onClick = onJumpToSync) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("同步")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    HaiyuSoftSegmentedTabRow(
                        options = listOf(
                            if (pendingTaskCount > 0) "作业($pendingTaskCount)" else "作业 DDL",
                            gradesTabTitle(
                                privacyShieldEnabled = privacyShieldEnabled,
                                gradesRevealed = gradesRevealedForVisit,
                                gradeCount = snapshot.grades.size
                            ),
                            "考试(${snapshot.exams.size})"
                        ),
                        selectedIndex = tabIndex,
                        onSelect = { idx ->
                            tabIndex = idx
                            onSubTabChanged(idx)
                        }
                    )
                }
            }

            when (tabIndex) {
                0 -> TasksContent(
                    tasks = snapshot.tasks,
                    now = nowDateTime,
                    onAddClick = {
                        editingTask = null
                        showAddTaskDialog = true
                    },
                    onEditTask = { task ->
                        editingTask = task
                        showAddTaskDialog = true
                    },
                    onToggleDone = onToggleTaskDone,
                    onDeleteTask = { id ->
                        pendingDeleteTask = snapshot.tasks.firstOrNull { it.id == id }
                    },
                    onPostponeTask = { task ->
                        postponeTaskOneDay(task)?.let(onAddTask)
                    },
                    onClearCompleted = { showClearCompletedConfirm = true }
                )

                1 -> io.github.rex25415.haiyu.schedule.ui.components.AcademicGradesPane(
                    grades = snapshot.grades,
                    isDark = isDark,
                    levelExams = snapshot.levelExams,
                    practiceCourses = snapshot.practiceCourses,
                    creditTargets = snapshot.settings.creditTargets,
                    lastGradeSkipReason = lastGradeSkipReason,
                    onJumpToSync = onJumpToSync,
                    onUpdateGrade = onUpdateGrade,
                    onUpdateCreditTargets = onUpdateCreditTargets,
                    onDeleteGrade = onDeleteGrade,
                    privacyShieldEnabled = privacyShieldEnabled,
                    gradesRevealed = gradesRevealedForVisit,
                    onRevealGrades = { gradesRevealedForVisit = true },
                    onHideGrades = { gradesRevealedForVisit = false }
                )

                else -> io.github.rex25415.haiyu.schedule.ui.components.AcademicExamsPane(
                    exams = snapshot.exams,
                    now = nowDateTime.withSecond(0).withNano(0),
                    semesterStartDate = snapshot.settings.semesterStartDate,
                    totalWeeks = snapshot.settings.totalWeeks,
                    onJumpToSync = onJumpToSync,
                    onEditExam = { exam ->
                        editingExam = exam
                        showAddExamDialog = true
                    },
                    onDeleteExam = { id ->
                        pendingDeleteExam = snapshot.exams.firstOrNull { it.id == id }
                    },
                    onToggleExamPin = onToggleExamPin,
                    onCopyExamsText = onCopyExamsText,
                    onJumpToExamWeek = onJumpToExamWeek
                )
            }
        }
    }

    if (showAddTaskDialog) {
        QuickAddTaskDialog(
            initialCourseName = "",
            availableCourses = courseNames,
            existingTask = editingTask,
            onDismiss = {
                showAddTaskDialog = false
                editingTask = null
            },
            onSave = { task ->
                onAddTask(task)
                showAddTaskDialog = false
                editingTask = null
            }
        )
    }

    if (showAddGradeDialog) {
        io.github.rex25415.haiyu.schedule.ui.components.AddSimulatedGradeDialog(
            onDismiss = { showAddGradeDialog = false },
            onSave = {
                onAddGrade(it)
                showAddGradeDialog = false
            }
        )
    }

    if (showAddExamDialog) {
        val defaultExamLoc = when (snapshot.settings.campus) {
            io.github.rex25415.haiyu.schedule.model.GdouCampus.HUGUANG -> "湖光校区广学楼"
            io.github.rex25415.haiyu.schedule.model.GdouCampus.HAIBIN -> "海滨校区教学楼"
            io.github.rex25415.haiyu.schedule.model.GdouCampus.YANGJIANG -> "阳江校区慎思楼"
        }
        io.github.rex25415.haiyu.schedule.ui.components.AddExamDialog(
            defaultLocation = defaultExamLoc,
            existingExam = editingExam,
            onDismiss = {
                showAddExamDialog = false
                editingExam = null
            },
            onSave = {
                onAddExam(it)
                showAddExamDialog = false
                editingExam = null
            }
        )
    }

    pendingDeleteTask?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
            title = { Text("删除这条作业 DDL？") },
            text = {
                Text("「${task.title.take(40)}」将从本机永久删除，无法恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteTask = null
                        onDeleteTask(task.id)
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTask = null }) { Text("取消") }
            }
        )
    }

    pendingDeleteExam?.let { exam ->
        AlertDialog(
            onDismissRequest = { pendingDeleteExam = null },
            title = { Text("删除这项考试 / 倒数日？") },
            text = {
                Text("「${exam.courseName.take(40)}」将从本机永久删除，无法恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteExam = null
                        onDeleteExam(exam.id)
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteExam = null }) { Text("取消") }
            }
        )
    }

    if (showClearCompletedConfirm) {
        val doneCount = snapshot.tasks.count { it.isDone }
        AlertDialog(
            onDismissRequest = { showClearCompletedConfirm = false },
            title = { Text("清理已完成的作业？") },
            text = {
                Text("将永久删除 $doneCount 条已勾选完成的记录，无法恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearCompletedConfirm = false
                        onClearCompletedTasks()
                    }
                ) { Text("清理") }
            },
            dismissButton = {
                TextButton(onClick = { showClearCompletedConfirm = false }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasksContent(
    tasks: List<TodoTaskItem>,
    now: LocalDateTime,
    onAddClick: () -> Unit,
    onEditTask: (TodoTaskItem) -> Unit,
    onToggleDone: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onPostponeTask: (TodoTaskItem) -> Unit,
    onClearCompleted: () -> Unit
) {
    if (tasks.isEmpty()) {
        // 空态可纵向滚动并保持居中：小屏 / 放大字号下按钮和文案也不会被挤出屏幕。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.AssignmentTurnedIn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                    modifier = Modifier.size(56.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "暂无待办作业与实验 DDL",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "随时记下实验报告、课后作业或 PPT 汇报截止时间，也可以直接在课表点任意课程一键添加；临近截止前会在课表顶部贴心提醒你。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 340.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onAddClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("记一条作业 DDL")
                }
            }
        }
        return
    }

    val today = now.toLocalDate()
    var taskQuery by remember { mutableStateOf("") }
    var taskFilter by remember { mutableStateOf(TaskListFilter.ALL) }
    val pendingCount = remember(tasks) { tasks.count { !it.isDone } }
    val doneCount = remember(tasks) { tasks.count { it.isDone } }
    val filteredTasks = remember(tasks, taskQuery, taskFilter, now) {
        filterAndSortTasks(tasks, taskQuery, taskFilter, now)
    }
    val hasActiveTaskFilter = taskQuery.isNotBlank() || taskFilter != TaskListFilter.ALL
    val activeFilterSummary = buildList {
        if (taskFilter != TaskListFilter.ALL) add("筛选：${taskFilter.label}")
        if (taskQuery.isNotBlank()) {
            val q = taskQuery.trim()
            add("关键词：${if (q.length > 16) q.take(16) + "…" else q}")
        }
    }.joinToString(" · ")

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier.heightIn(min = 40.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "待完成 $pendingCount 项 · 已完成 $doneCount 项",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (doneCount > 0) {
                    TextButton(
                        onClick = onClearCompleted,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("清理已完成", fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = taskQuery,
                    onValueChange = { taskQuery = it },
                    label = { Text("搜索任务") },
                    placeholder = { Text("标题 / 课程 / 备注") },
                    supportingText = { Text("支持标题、课程、备注；多个关键词用空格分隔") },
                    singleLine = true,
                    trailingIcon = if (taskQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { taskQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "清空搜索",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                // 筛选 chips 可自动换行：小屏 / 放大字号下不会再被右边缘裁切。
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    TaskListFilter.entries.forEach { option ->
                        val selected = taskFilter == option
                        FilterChip(
                            selected = selected,
                            onClick = { taskFilter = option },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            label = {
                                Text(
                                    option.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 2,
                                    softWrap = true,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }

        if (filteredTasks.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SearchOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("没有符合条件的任务", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (hasActiveTaskFilter) {
                            "当前条件：$activeFilterSummary。换个关键词或筛选条件再试试。"
                        } else {
                            "换个关键词或筛选条件再试试。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (hasActiveTaskFilter) {
                        Spacer(modifier = Modifier.height(4.dp))
                        TextButton(
                            onClick = {
                                taskQuery = ""
                                taskFilter = TaskListFilter.ALL
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("清除搜索与筛选") }
                    }
                }
            }
        } else {
            items(filteredTasks, key = { it.id }) { task ->
            val dueDateObj = remember(task.dueDate) { parseTaskDueDate(task.dueDate) }
            val daysLeft = remember(dueDateObj, today) {
                dueDateObj?.let { ChronoUnit.DAYS.between(today, it) }
            }
            val overdue = isTaskOverdue(task, now)
            val priority = normalizeTaskPriority(task.priority)
            val (badgeText, badgeBg, badgeFg) = when {
                task.isDone -> Triple("已完成", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                daysLeft == null -> Triple("无期限", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                overdue && daysLeft < 0L -> Triple("逾期${-daysLeft}天", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                overdue -> Triple("已逾期", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                daysLeft == 0L -> Triple("今天截止", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                daysLeft == 1L -> Triple("明天截止", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                daysLeft <= 3L -> Triple("剩${daysLeft}天", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                else -> Triple("剩${daysLeft}天", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (task.isDone) MaterialTheme.colorScheme.surfaceContainerLow
                    else MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (task.isDone) 0.72f else 1f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleDone(task.id) }
                        .padding(start = 6.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = task.isDone,
                        onCheckedChange = { onToggleDone(task.id) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.titleSmall,
                            textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (task.courseName.isNotBlank() || priority > 0) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (task.courseName.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Text(
                                            text = task.courseName,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                if (priority > 0) {
                                    val isUrgent = priority == TodoTaskItem.PRIORITY_URGENT
                                    val priorityContainer = if (isUrgent) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    }
                                    val priorityContent = if (isUrgent) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    }
                                    Surface(
                                        color = priorityContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Flag,
                                                contentDescription = null,
                                                tint = priorityContent,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Text(
                                                text = taskPriorityLabel(priority),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                color = priorityContent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        val dueLabel = formatTaskDueDateTime(task, now)
                        if (dueLabel.isNotBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = dueLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp,
                                fontWeight = if (overdue) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (overdue) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        val reminderLabel = taskReminderSummary(task.reminderMinutesBefore)
                        if (reminderLabel != null) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "提醒：$reminderLabel",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (task.note.isNotBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = task.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!task.isDone && dueDateObj != null) {
                            Spacer(modifier = Modifier.height(2.dp))
                            TextButton(
                                onClick = { onPostponeTask(task) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text("延后1天", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = badgeText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    IconButton(
                        onClick = { onEditTask(task) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = "编辑任务",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = { onDeleteTask(task.id) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "删除任务",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            }
        }
    }
}
