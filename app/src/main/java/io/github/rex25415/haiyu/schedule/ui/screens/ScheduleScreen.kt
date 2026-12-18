package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedExamGridBlock
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GridRowDensity
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.ui.components.AgendaSheet
import io.github.rex25415.haiyu.schedule.ui.components.AttendanceCounterPill
import io.github.rex25415.haiyu.schedule.ui.components.CourseEditorBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.CourseSearchBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.DayTimelineScheduleView
import io.github.rex25415.haiyu.schedule.ui.components.DetailInfoRow
import io.github.rex25415.haiyu.schedule.ui.components.EmptyScheduleOnboarding
import io.github.rex25415.haiyu.schedule.ui.components.HolidayShiftDialog
import io.github.rex25415.haiyu.schedule.ui.components.NextClassHeroBanner
import io.github.rex25415.haiyu.schedule.ui.components.SingleWeekRescheduleDialog
import io.github.rex25415.haiyu.schedule.ui.components.BellScheduleReferenceDialog
import io.github.rex25415.haiyu.schedule.ui.components.FreeSlotMatcherBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.QuickAddTaskDialog
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleShareCodeDialog
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleToolboxBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.StaleSyncWarningBanner
import io.github.rex25415.haiyu.schedule.ui.components.SyncChangeCenterDialog
import io.github.rex25415.haiyu.schedule.ui.components.TimetableArchiveSheet
import io.github.rex25415.haiyu.schedule.ui.theme.coursePaletteFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(
    snapshot: AppDataSnapshot,
    isDark: Boolean,
    backgroundBitmap: ImageBitmap? = null,
    isRefreshingSchedule: Boolean,
    requestedWeek: Int = -1,
    weekRequestNonce: Int = 0,
    onConsumeWeekRequest: () -> Unit = {},
    onQuickRefreshSchedule: () -> Unit,
    onJumpToSync: () -> Unit,
    onJumpToTasks: () -> Unit,
    onSelectCampus: (GdouCampus) -> Unit,
    onLoadDemoData: () -> Unit,
    onToggleShowNonCurrentWeek: () -> Unit,
    onSaveCourse: (CourseItem) -> Unit,
    onDeleteCourse: (String) -> Unit,
    onRescheduleSingleWeek: (courseId: String, weekNumber: Int, newDay: Int, newStartSection: Int, newEndSection: Int, newLocation: String) -> Unit,
    onTogglePinConflictCourse: (CourseItem, List<CourseItem>) -> Unit,
    onUpdateCourseNote: (courseId: String, note: String) -> Unit,
    onUpdateCourseAttendance: (courseId: String, absenceDelta: Int, bonusDelta: Int) -> Unit = { _, _, _ -> },
    onAddTask: (TodoTaskItem) -> Unit,
    onToggleTaskDone: (String) -> Unit,
    onExportWeekImage: (weekNumber: Int) -> Unit,
    onCopyWeekScheduleText: (weekNumber: Int) -> Unit,
    onCopyCourseInfo: (String) -> Unit = {},
    onDismissScheduleTips: () -> Unit = {},
    onGetShareCode: () -> String?,
    onCopyShareCode: (String) -> Unit,
    onImportShareCode: (String) -> Unit,
    onParsePartnerShareCode: (String) -> Result<ScheduleShareBundle>,
    onSavePartnerProfile: (name: String, code: String) -> Unit,
    onShowMessage: (String) -> Unit,
    onApplyHolidayShift: (sourceWeek: Int, sourceDay: Int, targetWeek: Int, targetDay: Int, move: Boolean) -> Unit,
    onOpenEmptyClassroom: () -> Unit = {},
    onToggleCompactBanner: () -> Unit = {},
    onOpenCampusServices: () -> Unit = {}
) {
    val settings = snapshot.settings
    // 「调课动态」角标：最近一次有变化的同步共发现多少项变更
    val latestSyncEvent = remember(snapshot.syncEvents) { snapshot.syncEvents.maxByOrNull { it.epochMs } }
    val latestSyncChangeCount = latestSyncEvent?.changes?.size ?: 0
    // Isolate day/section transitions at screen level so the 30s banner countdown never recomposes the 7-day grid!
    val lifecycleOwner = LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    val totalWeeks = settings.totalWeeks.coerceIn(1, 30)
    val termWeekInfo = remember(settings.semesterStartDate, totalWeeks, today) {
        GdouTimeRules.calculateTermWeekInfo(settings.semesterStartDate, totalWeeks, today)
    }
    val actualCurrentWeek = termWeekInfo.clampedWeek
    val maxGridSection = remember(snapshot.courses) {
        (snapshot.courses.maxOfOrNull { it.endSection } ?: 10).coerceIn(10, 12)
    }
    val gridTimeSlots = remember(settings.campus, maxGridSection) {
        GdouTimeRules.slotsForCampus(settings.campus, maxGridSection)
    }
    fun computeActiveSection(now: LocalDateTime): Int? {
        if (termWeekInfo.phase != TermWeekPhase.IN_TERM) return null
        val t = now.toLocalTime()
        return gridTimeSlots.firstOrNull { slot ->
            val st = GdouTimeRules.parseLocalTime(slot.startTime)
            val et = GdouTimeRules.parseLocalTime(slot.endTime)
            !t.isBefore(st) && !t.isAfter(et)
        }?.number
    }
    fun computeMinuteBucket(now: LocalDateTime): Int = ((now.hour * 60 + now.minute) / 2) * 2

    var currentInSessionSection by remember(gridTimeSlots, termWeekInfo.phase) {
        mutableStateOf(computeActiveSection(LocalDateTime.now()))
    }
    var currentMinuteOfDay by remember {
        mutableIntStateOf(computeMinuteBucket(LocalDateTime.now()))
    }
    DisposableEffect(lifecycleOwner, gridTimeSlots, termWeekInfo.phase) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = LocalDateTime.now()
                val newDay = now.toLocalDate()
                if (newDay != today) today = newDay
                val nextSec = computeActiveSection(now)
                if (nextSec != currentInSessionSection) currentInSessionSection = nextSec
                val nextMin = computeMinuteBucket(now)
                if (nextMin != currentMinuteOfDay) currentMinuteOfDay = nextMin
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(gridTimeSlots, termWeekInfo.phase) {
        while (true) {
            delay(30_000L)
            val now = LocalDateTime.now()
            val newDay = now.toLocalDate()
            if (newDay != today) today = newDay
            val nextSec = computeActiveSection(now)
            if (nextSec != currentInSessionSection) currentInSessionSection = nextSec
            val nextMin = computeMinuteBucket(now)
            if (nextMin != currentMinuteOfDay) currentMinuteOfDay = nextMin
        }
    }

    // 同步过期保护：只在学期进行中、已有真实课表、且距上次成功同步超过 7 天时温和提示。
    // 以 currentMinuteOfDay（每 2 分钟更新）作为刷新触发，不额外轮询；同步成功后 lastSyncEpochMs
    // 变化会让这里的提示自动消失。
    val staleSyncDays = remember(
        settings.lastSyncEpochMs,
        today,
        currentMinuteOfDay,
        termWeekInfo.phase,
        snapshot.courses.isNotEmpty()
    ) {
        val nowMs = System.currentTimeMillis()
        if (AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = termWeekInfo.phase,
                hasCourses = snapshot.courses.isNotEmpty(),
                lastSyncEpochMs = settings.lastSyncEpochMs,
                nowMs = nowMs
            )
        ) {
            AgendaBuilder.daysSinceSync(settings.lastSyncEpochMs, nowMs)
        } else {
            null
        }
    }

    val scope = rememberCoroutineScope()
    var isDayViewMode by rememberSaveable { mutableStateOf(false) }
    var selectedWeekState by rememberSaveable(totalWeeks) {
        mutableIntStateOf(actualCurrentWeek.coerceIn(1, totalWeeks))
    }
    val pagerState = rememberPagerState(
        initialPage = (selectedWeekState.coerceIn(1, totalWeeks) - 1).coerceIn(0, totalWeeks - 1),
        pageCount = { totalWeeks }
    )
    var lastAlignedCurrentWeek by rememberSaveable { mutableIntStateOf(actualCurrentWeek) }

    fun jumpToWeek(targetWeek: Int) {
        val clamped = targetWeek.coerceIn(1, totalWeeks)
        selectedWeekState = clamped
        val targetPage = clamped - 1
        if (pagerState.currentPage != targetPage) {
            if (isDayViewMode) {
                pagerState.requestScrollToPage(targetPage)
            } else {
                scope.launch { pagerState.animateScrollToPage(targetPage) }
            }
        }
    }

    var pagerRestoreAligned by remember { mutableStateOf(false) }
    // 进入页面（含切 Tab 后恢复）先把 pager 对齐到已保存的 selectedWeekState，
    // 避免 rememberPagerState 的旧页先回写 selectedWeekState 把恢复的周次覆盖掉。
    LaunchedEffect(Unit) {
        if (!isDayViewMode) {
            val targetPage = (selectedWeekState - 1).coerceIn(0, totalWeeks - 1)
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        }
        pagerRestoreAligned = true
    }
    // Keep selectedWeekState & pagerState cleanly synchronized across Week Grid <-> Day View switches
    LaunchedEffect(pagerState.currentPage, isDayViewMode, pagerRestoreAligned) {
        if (pagerRestoreAligned && !isDayViewMode) {
            selectedWeekState = (pagerState.currentPage + 1).coerceIn(1, totalWeeks)
        }
    }
    LaunchedEffect(isDayViewMode) {
        if (!isDayViewMode) {
            val targetPage = (selectedWeekState - 1).coerceIn(0, totalWeeks - 1)
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        }
    }

    // 真实当前周发生变化（跨周/改学期）时才自动跟随；切 Tab 后恢复查看中的周次不被覆盖。
    LaunchedEffect(actualCurrentWeek) {
        if (lastAlignedCurrentWeek != actualCurrentWeek) {
            lastAlignedCurrentWeek = actualCurrentWeek
            jumpToWeek(actualCurrentWeek)
        }
    }
    LaunchedEffect(weekRequestNonce) {
        if (weekRequestNonce > 0) {
            if (requestedWeek in 1..totalWeeks) jumpToWeek(requestedWeek)
            onConsumeWeekRequest()
        }
    }

    val selectedWeek = selectedWeekState.coerceIn(1, totalWeeks)
    var selectedDayOfWeek by rememberSaveable { mutableIntStateOf(today.dayOfWeek.value) }
    var showWeekPicker by remember { mutableStateOf(false) }
    var showToolsMenu by remember { mutableStateOf(false) }
    var showBellRefDialog by remember { mutableStateOf(false) }
    var showShareCodeDialog by remember { mutableStateOf(false) }
    var detailCourse by remember { mutableStateOf<CourseItem?>(null) }
    var pendingDeleteCourse by remember { mutableStateOf<CourseItem?>(null) }
    var conflictSheetData by remember { mutableStateOf<Triple<Int, Int, List<CourseItem>>?>(null) }
    var showAllWeekConflictsSheet by remember { mutableStateOf(false) }
    var singleWeekShiftTarget by remember { mutableStateOf<Pair<CourseItem, Int>?>(null) }
    var quickTaskPrefillCourse by remember { mutableStateOf<String?>(null) }
    var editingCourse by remember { mutableStateOf<CourseItem?>(null) }
    var showAddCourseSheet by remember { mutableStateOf(false) }
    var addPrefillDay by remember { mutableIntStateOf(today.dayOfWeek.value) }
    var addPrefillSection by remember { mutableIntStateOf(1) }
    var showHolidayShiftDialog by remember { mutableStateOf(false) }
    var showCourseSearchSheet by remember { mutableStateOf(false) }
    var showFreeSlotMatcher by remember { mutableStateOf(false) }
    var selectedExamDetail by remember { mutableStateOf<ResolvedExamGridBlock?>(null) }
    var showAllWeekExamsSheet by remember { mutableStateOf(false) }
    var showPracticeCoursesDialog by remember { mutableStateOf(false) }
    var showLoadDemoConfirm by remember { mutableStateOf(false) }
    var showSyncChangeCenter by remember { mutableStateOf(false) }
    var showTimetableArchive by remember { mutableStateOf(false) }
    var showAgenda by remember { mutableStateOf(false) }

    val weekPracticeCourses = remember(snapshot.practiceCourses, selectedWeek) {
        snapshot.practiceCourses.filter { it.weeks.isEmpty() || selectedWeek in it.weeks }
    }

    val pinnedKeys = remember(settings.pinnedConflictKeys) { settings.pinnedConflictKeys.toSet() }
    val resolvedTimeMap = remember(snapshot.courses, settings.campus) {
        snapshot.courses.associate { it.id to GdouTimeRules.resolveCourseTime(it, settings.campus) }
    }
    val selectedWeekExams = remember(snapshot.exams, settings.semesterStartDate, selectedWeek, settings.campus, settings.showExamsOnTimetable, maxGridSection) {
        if (!settings.showExamsOnTimetable) emptyList()
        else GdouTimeRules.resolveExamsForWeek(snapshot.exams, settings.semesterStartDate, selectedWeek, settings.campus, maxGridSection)
    }

    val weekConflictClusters = remember(snapshot.courses, selectedWeek, pinnedKeys) {
        GdouTimeRules.findConflictClustersForWeek(snapshot.courses, selectedWeek, pinnedKeys)
    }

    val tomorrowCourses = remember(snapshot.courses, settings.semesterStartDate, totalWeeks, settings.campus, today, pinnedKeys) {
        GdouTimeRules.getCoursesForDate(
            courses = snapshot.courses,
            startDateStr = settings.semesterStartDate,
            totalWeeks = totalWeeks,
            campus = settings.campus,
            date = today.plusDays(1),
            pinnedKeys = pinnedKeys
        )
    }

    val urgentTasks = remember(snapshot.tasks, today) {
        snapshot.tasks
            .filter { !it.isDone }
            .mapNotNull { task ->
                val d = try { LocalDate.parse(task.dueDate) } catch (_: Exception) { null }
                val days = d?.let { ChronoUnit.DAYS.between(today, it) }
                if (days != null && days <= 3L) task to days else null
            }
            .sortedBy { it.second }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Sleek Single-Tier Top Header Bar (reclaims ~44dp vertical space for timetable!)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showWeekPicker = true }
                                .padding(end = 2.dp)
                        ) {
                            Text(
                                text = "第 $selectedWeek 周",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "切换教学周",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showBellRefDialog = true }
                        ) {
                            Text(
                                text = settings.campus.label.removeSuffix("校区"),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (selectedWeek == actualCurrentWeek) {
                                "${settings.academicYearLabel} · $actualCurrentWeek/${totalWeeks}周"
                            } else {
                                "当前第${actualCurrentWeek}周 · 预览第${selectedWeek}周"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (selectedWeek != actualCurrentWeek) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        jumpToWeek(actualCurrentWeek)
                                    }
                            ) {
                                Text(
                                    text = "↩ 回第${actualCurrentWeek}周",
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { if (!isRefreshingSchedule) onQuickRefreshSchedule() }
                        ) {
                            if (isRefreshingSchedule) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "一键刷新课表",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(
                                    if (settings.showNonCurrentWeekCourses) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable(onClick = onToggleShowNonCurrentWeek)
                        ) {
                            Icon(
                                imageVector = if (settings.showNonCurrentWeekCourses) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "显示/隐藏非本周课程",
                                tint = if (settings.showNonCurrentWeekCourses) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isDayViewMode) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable { isDayViewMode = !isDayViewMode }
                        ) {
                            Icon(
                                imageVector = if (isDayViewMode) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                                contentDescription = "切换周/日视图",
                                tint = if (isDayViewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { showToolsMenu = true }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DashboardCustomize,
                                contentDescription = "课表百宝箱",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }

        // Empty State Onboarding OR Active Schedule Views
        if (snapshot.courses.isEmpty()) {
            EmptyScheduleOnboarding(
                selectedCampus = settings.campus,
                onSelectCampus = onSelectCampus,
                onJumpToSync = onJumpToSync,
                onLoadDemoData = { showLoadDemoConfirm = true },
                onManualAdd = {
                    editingCourse = null
                    showAddCourseSheet = true
                },
                onOpenShareCode = { showShareCodeDialog = true }
            )
        } else {
            val cfg = LocalConfiguration.current
            val isViewportShort = cfg.screenHeightDp < 600 ||
                cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                settings.gridRowDensity == GridRowDensity.COMPACT
            val isCompactBannerActive = isViewportShort || settings.compactScheduleBanner
            if (!isDayViewMode) {
                LiveNextClassBannerHost(
                    courses = snapshot.courses,
                    semesterStartDate = settings.semesterStartDate,
                    totalWeeks = totalWeeks,
                    campus = settings.campus,
                    pinnedKeys = pinnedKeys,
                    termWeekInfo = termWeekInfo,
                    tomorrowCourses = tomorrowCourses,
                    today = today,
                    isCompactHeight = isCompactBannerActive,
                    isBannerCollapsed = settings.compactScheduleBanner,
                    onToggleBannerCollapse = if (!isViewportShort) onToggleCompactBanner else null,
                    isDark = isDark,
                    onCourseClick = { detailCourse = it },
                    onConflictClick = { dayOfWeek, overlapped ->
                        val targetWeek = if (dayOfWeek == today.plusDays(1).dayOfWeek.value && dayOfWeek == 1 && today.dayOfWeek.value == 7) {
                            (actualCurrentWeek + 1).coerceAtMost(totalWeeks)
                        } else {
                            actualCurrentWeek
                        }
                        conflictSheetData = Triple(targetWeek, dayOfWeek, overlapped)
                    }
                )
            }

            // Subtle, dismissible 1-line discovery tip strip so first-time students immediately spot gestures & Toolbox!
            if (!settings.dismissedScheduleTips && !isCompactBannerActive && !isDayViewMode) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showToolsMenu = true }
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "左右滑翻周 · 点空格加课 · 点此打开百宝箱",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissScheduleTips,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭小技巧提示",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // Unified Smart Status Pill Row (compact side-by-side Exam + Practice + Conflict + DDL chips, zero vertical bloat!)
            if (selectedWeekExams.isNotEmpty() || urgentTasks.isNotEmpty() || weekConflictClusters.isNotEmpty() ||
                weekPracticeCourses.isNotEmpty() || latestSyncChangeCount > 0
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 「调课动态」入口：最近一次同步发现的变化数量一眼可见，点开看明细
                    if (latestSyncChangeCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showSyncChangeCenter = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = "打开调课动态",
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "调课动态 · $latestSyncChangeCount",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    if (weekPracticeCourses.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showPracticeCoursesDialog = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.School,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (weekPracticeCourses.size == 1) {
                                        val hasPeerPills = selectedWeekExams.isNotEmpty() || weekConflictClusters.isNotEmpty() || urgentTasks.isNotEmpty()
                                        val rawName = weekPracticeCourses.first().name
                                        val maxChars = if (hasPeerPills) 5 else 8
                                        val shortName = if (rawName.length > maxChars) rawName.take(maxChars) + "…" else rawName
                                        "实践：$shortName"
                                    } else {
                                        "实践课 ${weekPracticeCourses.size} 门"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    if (selectedWeekExams.isNotEmpty()) {
                        Surface(
                            color = if (isDark) Color(0xFF472C10) else Color(0xFFFFF0DB),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    if (selectedWeekExams.size == 1) {
                                        selectedExamDetail = selectedWeekExams.first()
                                    } else {
                                        showAllWeekExamsSheet = true
                                    }
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.EventNote,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFFFFCA80) else Color(0xFFB45309),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "本周 ${selectedWeekExams.size} 场考试",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) Color(0xFFFFE1B3) else Color(0xFF92400E),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (weekConflictClusters.isNotEmpty()) {
                        Surface(
                            color = if (isDark) Color(0xFF4A2516) else Color(0xFFFFEFE2),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showAllWeekConflictsSheet = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFFFFB085) else Color(0xFFC84B00),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "${weekConflictClusters.size}处重课冲突",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDark) Color(0xFFFFD8C2) else Color(0xFF8C3200),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (urgentTasks.isNotEmpty()) {
                        val (topTask, daysLeft) = urgentTasks.first()
                        val dueTag = when {
                            daysLeft < 0L -> "逾期${-daysLeft}天"
                            daysLeft == 0L -> "今天截止"
                            daysLeft == 1L -> "明天截止"
                            else -> "${daysLeft}天后"
                        }
                        val isCritical = daysLeft <= 1L
                        Surface(
                            color = when {
                                isCritical && isDark -> Color(0xFF4E1B1A)
                                isCritical -> Color(0xFFFFE7E5)
                                else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onJumpToTasks() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Assignment,
                                    contentDescription = null,
                                    tint = when {
                                        isCritical && isDark -> Color(0xFFFFB4AB)
                                        isCritical -> Color(0xFFBA1A1A)
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = buildString {
                                        val raw = topTask.title.trim()
                                        val shortTitle = if (raw.length > 10) {
                                            raw.take(9).trimEnd('（', '(', '【', '[', ' ', '·') + "…"
                                        } else raw
                                        append("DDL $shortTitle · $dueTag")
                                        if (urgentTasks.size > 1) append(" +${urgentTasks.size - 1}")
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = when {
                                        isCritical && isDark -> Color(0xFFFFDAD6)
                                        isCritical -> Color(0xFF93000A)
                                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            if (staleSyncDays != null) {
                StaleSyncWarningBanner(
                    days = staleSyncDays,
                    onRefresh = onJumpToSync
                )
            }

            if (isDayViewMode) {
                DayTimelineScheduleView(
                    courses = snapshot.courses,
                    weekExams = selectedWeekExams,
                    today = today,
                    nowMinuteOfDay = currentMinuteOfDay,
                    tomorrowCourses = tomorrowCourses,
                    selectedWeek = selectedWeek,
                    selectedDay = selectedDayOfWeek,
                    onSelectDay = { selectedDayOfWeek = it },
                    startDateStr = settings.semesterStartDate,
                    campus = settings.campus,
                    isDark = isDark,
                    onCourseClick = { detailCourse = it },
                    onExamClick = { selectedExamDetail = it },
                    onJumpToTomorrow = {
                        val tomorrow = today.plusDays(1)
                        val tomorrowDay = tomorrow.dayOfWeek.value
                        val tomorrowWeekInfo = GdouTimeRules.calculateTermWeekInfo(
                            settings.semesterStartDate,
                            totalWeeks,
                            tomorrow
                        )
                        selectedDayOfWeek = tomorrowDay
                        jumpToWeek(tomorrowWeekInfo.clampedWeek)
                    },
                    onQuickAddCourse = { day ->
                        addPrefillDay = day
                        addPrefillSection = 1
                        editingCourse = null
                        showAddCourseSheet = true
                    }
                )
            } else {
                val coursesByDay = remember(snapshot.courses) {
                    snapshot.courses.groupBy { it.dayOfWeek }
                }
                val hasAnyWeekendCourse = remember(snapshot.courses) {
                    snapshot.courses.any { it.dayOfWeek >= 6 }
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1
                ) { pageIdx ->
                    val pageWeek = pageIdx + 1
                    val isPageCurrentWeek = pageWeek == actualCurrentWeek && termWeekInfo.phase == TermWeekPhase.IN_TERM
                    val pageExams = remember(snapshot.exams, settings.semesterStartDate, pageWeek, settings.campus, settings.showExamsOnTimetable, maxGridSection) {
                        if (!settings.showExamsOnTimetable) emptyList()
                        else GdouTimeRules.resolveExamsForWeek(snapshot.exams, settings.semesterStartDate, pageWeek, settings.campus, maxGridSection)
                    }
                    io.github.rex25415.haiyu.schedule.ui.components.WeekGridScheduleView(
                        coursesByDay = coursesByDay,
                        hasAnyWeekendCourse = hasAnyWeekendCourse || pageExams.any { it.dayOfWeek >= 6 },
                        maxGridSection = maxGridSection,
                        weekExams = pageExams,
                        resolvedTimeMap = resolvedTimeMap,
                        pinnedKeys = pinnedKeys,
                        selectedWeek = pageWeek,
                        today = today,
                        activeSectionNumber = if (isPageCurrentWeek) currentInSessionSection else null,
                        nowMinuteOfDay = if (isPageCurrentWeek) currentMinuteOfDay else -1,
                        startDateStr = settings.semesterStartDate,
                        campus = settings.campus,
                        rowDensity = settings.gridRowDensity,
                        showWeekend = settings.showWeekend,
                        showNonCurrentWeek = settings.showNonCurrentWeekCourses,
                        isDark = isDark,
                        backgroundBitmap = backgroundBitmap,
                        cardAlpha = if (backgroundBitmap != null) settings.courseCardAlpha.coerceIn(0.6f, 1f) else 1f,
                        onCourseClick = { detailCourse = it },
                        onExamClick = { selectedExamDetail = it },
                        onConflictClusterClick = { day, overlapped ->
                            conflictSheetData = Triple(pageWeek, day, overlapped)
                        },
                        onEmptyCellClick = { day, section ->
                            addPrefillDay = day
                            addPrefillSection = section
                            editingCourse = null
                            showAddCourseSheet = true
                        }
                    )
                }
            }
        }
    }

    // Smart Week Picker Dialog (semester progress bar + per-week course density!)
    if (showWeekPicker) {
        val progressFraction = when (termWeekInfo.phase) {
            TermWeekPhase.BEFORE_TERM -> 0f
            TermWeekPhase.AFTER_TERM -> 1f
            TermWeekPhase.IN_TERM -> (actualCurrentWeek.toFloat() / totalWeeks.toFloat()).coerceIn(0f, 1f)
        }
        val progressPct = (progressFraction * 100f).toInt()
        val remainingWeeks = (totalWeeks - actualCurrentWeek).coerceAtLeast(0)
        val progressLabel = when (termWeekInfo.phase) {
            TermWeekPhase.BEFORE_TERM -> "尚未开学 · 距第 1 周还有 ${termWeekInfo.daysUntilStart} 天"
            TermWeekPhase.AFTER_TERM -> "本学期已结课 · 假期愉快"
            TermWeekPhase.IN_TERM -> "本学期进度 $progressPct% · 距结课还有 ${remainingWeeks} 周"
        }
        AlertDialog(
            onDismissRequest = { showWeekPicker = false },
            title = { Text("快速切换教学周") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = progressLabel,
                            style = MaterialTheme.typography.labelSmall,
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
                        columns = GridCells.Fixed(5),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.height(250.dp)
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
                        val subLabel = when {
                            isNow && hasExam -> "本周·${weekExamCount}考"
                            isNow -> "本周"
                            hasExam && weekCourseCount > 0 -> "${weekCourseCount}门·${weekExamCount}考"
                            hasExam -> "${weekExamCount}场考"
                            weekCourseCount > 0 -> "${weekCourseCount}门"
                            else -> "无课"
                        }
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
                                .height(50.dp)
                                .clickable {
                                    showWeekPicker = false
                                    jumpToWeek(w)
                                }
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "$w",
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                        isNow -> MaterialTheme.colorScheme.onPrimaryContainer
                                        hasExam -> examTintText
                                        weekCourseCount == 0 -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    fontWeight = if (isSelected || isNow || hasExam) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.5.sp,
                                    lineHeight = 15.sp
                                )
                                Text(
                                    text = subLabel,
                                    fontSize = 8.2.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = if (hasExam && !isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f)
                                        isNow -> MaterialTheme.colorScheme.primary
                                        hasExam -> examTintText
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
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
                            showWeekPicker = false
                            jumpToWeek(actualCurrentWeek)
                        }
                    ) { Text("回到本周") }
                } else {
                    TextButton(onClick = { showWeekPicker = false }) { Text("关闭") }
                }
            },
            dismissButton = {
                if (selectedWeek != actualCurrentWeek) {
                    TextButton(onClick = { showWeekPicker = false }) { Text("取消") }
                }
            }
        )
    }

    // Course Detail Bottom Sheet (Color-Matched Pastel Header, live-backed by snapshot!)
    val currentDetail = detailCourse?.let { d -> snapshot.courses.firstOrNull { it.id == d.id } ?: d }
    if (currentDetail != null) {
        val resolved = GdouTimeRules.resolveCourseTime(currentDetail, settings.campus)
        val detailPalette = coursePaletteFor(currentDetail.colorIndex, isDark)
        ModalBottomSheet(
            onDismissRequest = { detailCourse = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
            ) {
                Surface(
                    color = detailPalette.container,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = currentDetail.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = detailPalette.onContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (resolved.isSpecialStaggered) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = detailPalette.accent,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "错峰作息",
                                        color = if (isDark) Color(0xFF0A1614) else Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            var copiedInline by remember(currentDetail.id) { mutableStateOf(false) }
                            LaunchedEffect(copiedInline) {
                                if (copiedInline) {
                                    kotlinx.coroutines.delay(1600L)
                                    copiedInline = false
                                }
                            }
                            Surface(
                                color = if (copiedInline) detailPalette.accent else detailPalette.onContainer.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        val summary = buildString {
                                            append("《${currentDetail.name}》\n")
                                            append("${GdouTimeRules.dayOfWeekLabel(currentDetail.dayOfWeek)} 第${currentDetail.startSection}-${currentDetail.endSection}节（${resolved.startTime}-${resolved.endTime}")
                                            if (resolved.isSpecialStaggered) append(" · 错峰")
                                            append("）\n")
                                            append("地点：${currentDetail.location.ifBlank { "地点待定" }}")
                                            if (currentDetail.teacher.isNotBlank()) append(" · 教师：${currentDetail.teacher}")
                                            append("\n周次：${GdouTimeRules.formatWeeksCompact(currentDetail.weeks)}")
                                        }
                                        onCopyCourseInfo(summary)
                                        copiedInline = true
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (copiedInline) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = "复制本课信息",
                                        tint = if (copiedInline) (if (isDark) Color(0xFF0A1614) else Color.White) else detailPalette.onContainer.copy(alpha = 0.85f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (copiedInline) "已复制" else "复制",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (copiedInline) (if (isDark) Color(0xFF0A1614) else Color.White) else detailPalette.onContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${GdouTimeRules.dayOfWeekLabel(currentDetail.dayOfWeek)} 第${currentDetail.startSection}-${currentDetail.endSection}节 · ${resolved.startTime}-${resolved.endTime}" +
                                if (currentDetail.credit.isNotBlank()) " · ${currentDetail.credit}学分" else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = detailPalette.onContainer.copy(alpha = 0.85f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // If this course conflicts with another course in selectedWeek, surface a helpful callout
                val peersInConflict = remember(snapshot.courses, currentDetail, selectedWeek) {
                    if (selectedWeek !in currentDetail.weeks) emptyList()
                    else snapshot.courses.filter { other ->
                        other.id != currentDetail.id &&
                            other.dayOfWeek == currentDetail.dayOfWeek &&
                            selectedWeek in other.weeks &&
                            other.startSection <= currentDetail.endSection &&
                            currentDetail.startSection <= other.endSection
                    }
                }
                if (peersInConflict.isNotEmpty()) {
                    Surface(
                        color = if (isDark) Color(0xFF4A2516) else Color(0xFFFFEFE2),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (isDark) Color(0xFFFFB085) else Color(0xFFC84B00),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "第${selectedWeek}周与「${peersInConflict.joinToString("、") { it.name }}」时间重叠，可点下方「仅调第${selectedWeek}周」错开。",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isDark) Color(0xFFFFD8C2) else Color(0xFF8C3200)
                            )
                        }
                    }
                }

                if (resolved.isSpecialStaggered && resolved.reason != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "已自动命中错峰作息：${resolved.reason}（${resolved.startTime} - ${resolved.endTime}）",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                // Compact structured info grid (eliminates duplicated time/credit rows already shown in header card!)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1.15f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "上课地点",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = currentDetail.location.ifBlank { "未标注地点" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(0.85f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "任课教师",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = currentDetail.teacher.ifBlank { "未标注教师" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "上课周次",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = GdouTimeRules.formatWeeksCompact(currentDetail.weeks),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                val officialTags = remember(currentDetail) {
                    buildList {
                        if (currentDetail.courseType.isNotBlank()) add(currentDetail.courseType)
                        if (currentDetail.examMethod.isNotBlank()) add("考核：${currentDetail.examMethod}")
                        if (currentDetail.totalHours.isNotBlank()) add("${currentDetail.totalHours}学时")
                        if (currentDetail.classGroup.isNotBlank()) {
                            val compactGroup = currentDetail.classGroup
                                .replace(Regex("""^[（(]\d{4}-\d{4}-\d[)）]-?"""), "")
                                .trim()
                                .ifBlank { currentDetail.classGroup }
                            add("教学班：$compactGroup")
                        }
                    }
                }
                if (officialTags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 4.dp)
                    ) {
                        officialTags.forEach { tag ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = tag,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp)
                                )
                            }
                        }
                    }
                }
                val linkedTasks = remember(snapshot.tasks, currentDetail.name) {
                    snapshot.tasks.filter {
                        !it.isDone && it.courseName.trim().equals(currentDetail.name.trim(), ignoreCase = true)
                    }
                }
                if (linkedTasks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(
                                text = "本课待办 DDL（${linkedTasks.size} 项）",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            linkedTasks.forEach { t ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggleTaskDone(t.id) }
                                        .padding(vertical = 2.dp)
                                ) {
                                    Checkbox(
                                        checked = t.isDone,
                                        onCheckedChange = { onToggleTaskDone(t.id) },
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = t.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (t.dueDate.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = t.dueDate,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                // Inline Quick Course Note (for attendance rules, grading weights, open-book tips!)
                var editingInlineNote by remember(currentDetail.id) { mutableStateOf(false) }
                var noteDraft by remember(currentDetail.id, currentDetail.note) { mutableStateOf(currentDetail.note) }
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "课堂笔记 / 考核备忘",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                onClick = { editingInlineNote = !editingInlineNote },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(26.dp)
                            ) {
                                Text(
                                    text = if (editingInlineNote) "取消" else if (currentDetail.note.isBlank()) "+ 记一条" else "编辑",
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        if (editingInlineNote) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                listOf("闭卷", "开卷", "论文考核", "平时40%期末60%", "考勤严格", "学习通签到").forEach { tag ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                noteDraft = if (noteDraft.isBlank()) tag
                                                else if (noteDraft.contains(tag)) noteDraft
                                                else "$noteDraft · $tag"
                                            }
                                    ) {
                                        Text(
                                            text = "+ $tag",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = noteDraft,
                                onValueChange = { noteDraft = it },
                                placeholder = { Text("如：平时分40%、学习通签到、期末开卷带A4纸...", fontSize = 12.sp) },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Button(
                                    onClick = {
                                        onUpdateCourseNote(currentDetail.id, noteDraft)
                                        detailCourse = currentDetail.copy(note = noteDraft.trim())
                                        editingInlineNote = false
                                    },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("保存笔记", fontSize = 12.sp)
                                }
                            }
                        } else if (currentDetail.note.isNotBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = currentDetail.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        } else {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "点右上角随手记下老师考勤要求、平时分占比或考试范围",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                            )
                        }

                        // Subtle 1-row Attendance & Bonus Counter (super handy for tracking absences & participation!)
                        Spacer(modifier = Modifier.height(6.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AttendanceCounterPill(
                                label = "请假/缺勤",
                                count = currentDetail.absenceCount,
                                isWarn = currentDetail.absenceCount >= 2,
                                onDecrement = { onUpdateCourseAttendance(currentDetail.id, -1, 0) },
                                onIncrement = { onUpdateCourseAttendance(currentDetail.id, 1, 0) },
                                modifier = Modifier.weight(1f)
                            )
                            AttendanceCounterPill(
                                label = "发言/加分",
                                count = currentDetail.bonusCount,
                                isWarn = false,
                                onDecrement = { onUpdateCourseAttendance(currentDetail.id, 0, -1) },
                                onIncrement = { onUpdateCourseAttendance(currentDetail.id, 0, 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                // Student-friendly Quick Actions: Single-Week Reschedule & Homework DDL
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedWeek in currentDetail.weeks) {
                        FilledTonalButton(
                            onClick = {
                                singleWeekShiftTarget = currentDetail to selectedWeek
                                detailCourse = null
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("仅调第${selectedWeek}周", fontSize = 12.5.sp)
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            quickTaskPrefillCourse = currentDetail.name
                            detailCourse = null
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Assignment, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("记作业 DDL", fontSize = 12.5.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            pendingDeleteCourse = currentDetail
                            detailCourse = null
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("删除")
                    }
                    Button(
                        onClick = {
                            editingCourse = currentDetail
                            detailCourse = null
                            showAddCourseSheet = true
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("编辑全部周次")
                    }
                }
                Spacer(modifier = Modifier.height(22.dp))
            }
        }
    }

    // Conflict Picker BottomSheet (when tapping an overlapping course stack in Week Grid or tomorrow banner)
    conflictSheetData?.let { (conflictWeek, conflictDay, overlappedCourses) ->
        ModalBottomSheet(
            onDismissRequest = { conflictSheetData = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                        tint = if (isDark) Color(0xFFFFB085) else Color(0xFFC84B00),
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
                    text = "第 $conflictWeek 周该时间段存在多门重课，点击任意一门可查看详情、编辑或「仅调第${conflictWeek}周」错开：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                overlappedCourses.forEach { c ->
                    val resolved = resolvedTimeMap[c.id] ?: GdouTimeRules.resolveCourseTime(c, settings.campus)
                    val palette = coursePaletteFor(c.colorIndex, isDark)
                    val isPinned = GdouTimeRules.courseConflictKey(c) in pinnedKeys
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = palette.container),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clickable {
                                conflictSheetData = null
                                detailCourse = c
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
                                        color = if (isDark) Color(0xFF0A1614) else Color.White,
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
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        onTogglePinConflictCourse(c, overlappedCourses)
                                        conflictSheetData = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(if (isPinned) "取消置顶" else "置顶显示", fontSize = 11.5.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        conflictSheetData = null
                                        detailCourse = c
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text("查看详情", fontSize = 11.5.sp) }
                                FilledTonalButton(
                                    onClick = {
                                        conflictSheetData = null
                                        singleWeekShiftTarget = c to conflictWeek
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text("仅调第${conflictWeek}周", fontSize = 11.5.sp) }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // All Conflicts Summary BottomSheet for selectedWeek (individually clickable course rows!)
    if (showAllWeekConflictsSheet && weekConflictClusters.isNotEmpty()) {
        ModalBottomSheet(
            onDismissRequest = { showAllWeekConflictsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "第 $selectedWeek 周重课冲突一览（共 ${weekConflictClusters.size} 处）",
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
                weekConflictClusters.forEach { (day, cluster) ->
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
                                    color = if (isDark) Color(0xFFFFB085) else Color(0xFFC84B00)
                                )
                                TextButton(
                                    onClick = {
                                        showAllWeekConflictsSheet = false
                                        conflictSheetData = Triple(selectedWeek, day, cluster.courses)
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("对比处理", fontSize = 11.5.sp)
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            cluster.courses.forEach { c ->
                                val r = GdouTimeRules.resolveCourseTime(c, settings.campus)
                                val pal = coursePaletteFor(c.colorIndex, isDark)
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            showAllWeekConflictsSheet = false
                                            detailCourse = c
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

    if (showToolsMenu) {
        ScheduleToolboxBottomSheet(
            selectedWeek = selectedWeek,
            campusLabel = settings.campus.label,
            practiceCount = snapshot.practiceCourses.size,
            onOpenEmptyClassroom = onOpenEmptyClassroom,
            onOpenCourseSearch = { showCourseSearchSheet = true },
            onOpenFreeSlotMatcher = { showFreeSlotMatcher = true },
            onOpenBellSchedule = { showBellRefDialog = true },
            onOpenAddCourse = {
                addPrefillDay = selectedDayOfWeek
                addPrefillSection = 1
                editingCourse = null
                showAddCourseSheet = true
            },
            onExportWeekImage = { onExportWeekImage(selectedWeek) },
            onOpenHolidayShift = { showHolidayShiftDialog = true },
            onOpenShareCode = { showShareCodeDialog = true },
            onOpenCampusServices = onOpenCampusServices,
            onOpenAgenda = { showAgenda = true },
            recentChangeCount = latestSyncChangeCount,
            onOpenSyncChangeCenter = { showSyncChangeCenter = true },
            archivedTimetableCount = snapshot.archivedTimetables.size,
            onOpenTimetableArchive = { showTimetableArchive = true },
            onOpenPracticeCourses = { showPracticeCoursesDialog = true },
            onCopyWeekText = { onCopyWeekScheduleText(selectedWeek) },
            onDismiss = { showToolsMenu = false }
        )
    }

    if (showSyncChangeCenter) {
        SyncChangeCenterDialog(
            events = snapshot.syncEvents,
            onDismiss = { showSyncChangeCenter = false }
        )
    }

    if (showTimetableArchive) {
        TimetableArchiveSheet(
            archives = snapshot.archivedTimetables,
            onDismiss = { showTimetableArchive = false }
        )
    }

    if (showAgenda) {
        AgendaSheet(
            snapshot = snapshot,
            today = today,
            nowMinutes = currentMinuteOfDay,
            onToggleTaskDone = onToggleTaskDone,
            onOpenDate = { date ->
                showAgenda = false
                val targetInfo = GdouTimeRules.calculateTermWeekInfo(
                    settings.semesterStartDate,
                    totalWeeks,
                    date
                )
                if (targetInfo.phase == TermWeekPhase.IN_TERM) {
                    selectedDayOfWeek = date.dayOfWeek.value
                    jumpToWeek(targetInfo.clampedWeek)
                }
            },
            onDismiss = { showAgenda = false }
        )
    }

    // Full Semester Course Search & Credit Summary BottomSheet (with grouped/expanded toggle & 1-tap jump to week!)
    if (showCourseSearchSheet) {
        CourseSearchBottomSheet(
            courses = snapshot.courses,
            resolvedTimeMap = resolvedTimeMap,
            campus = settings.campus,
            isDark = isDark,
            onDismiss = { showCourseSearchSheet = false },
            onSelectCourse = { c ->
                showCourseSearchSheet = false
                detailCourse = c
            },
            onJumpToWeek = { targetWeek ->
                showCourseSearchSheet = false
                jumpToWeek(targetWeek)
            }
        )
    }

    // Single-Week Temporary Reschedule Dialog ("老师临时把这周这节课调走了")
    singleWeekShiftTarget?.let { (target, targetWeek) ->
        SingleWeekRescheduleDialog(
            course = target,
            weekNumber = targetWeek,
            onDismiss = { singleWeekShiftTarget = null },
            onConfirm = { newDay, newStart, newEnd, newLoc ->
                onRescheduleSingleWeek(target.id, targetWeek, newDay, newStart, newEnd, newLoc)
                singleWeekShiftTarget = null
            }
        )
    }

    // Quick Add Homework DDL Dialog from Course Detail
    quickTaskPrefillCourse?.let { courseName ->
        QuickAddTaskDialog(
            initialCourseName = courseName,
            availableCourses = remember(snapshot.courses) { snapshot.courses.map { it.name }.distinct() },
            onDismiss = { quickTaskPrefillCourse = null },
            onSave = { task ->
                onAddTask(task)
                quickTaskPrefillCourse = null
            }
        )
    }

    // Bell Schedule Reference Dialog
    if (showBellRefDialog) {
        BellScheduleReferenceDialog(
            initialCampus = settings.campus,
            onDismiss = { showBellRefDialog = false }
        )
    }

    // Share / Import Classmate Schedule Code Dialog
    if (showShareCodeDialog) {
        ScheduleShareCodeDialog(
            shareCode = onGetShareCode(),
            onCopyCode = onCopyShareCode,
            onImportCode = onImportShareCode,
            onDismiss = { showShareCodeDialog = false }
        )
    }

    // Full-Featured Keyboard-Safe Course Editor BottomSheet (never clips off screen!)
    if (showAddCourseSheet) {
        CourseEditorBottomSheet(
            initial = editingCourse,
            defaultDay = addPrefillDay,
            defaultStartSection = addPrefillSection,
            totalWeeks = totalWeeks,
            onDismiss = { showAddCourseSheet = false },
            onSave = { course ->
                onSaveCourse(course)
                showAddCourseSheet = false
            }
        )
    }

    // Scrollable Holiday Shift Dialog
    if (showHolidayShiftDialog) {
        HolidayShiftDialog(
            currentWeek = selectedWeek,
            totalWeeks = totalWeeks,
            onDismiss = { showHolidayShiftDialog = false },
            onConfirm = { sw, sd, tw, td, move ->
                onApplyHolidayShift(sw, sd, tw, td, move)
                showHolidayShiftDialog = false
            }
        )
    }

    // Offline Partner / Roommate Joint Free-Slot Matcher
    if (showFreeSlotMatcher) {
        FreeSlotMatcherBottomSheet(
            myCourses = snapshot.courses,
            initialWeek = selectedWeek,
            totalWeeks = totalWeeks,
            savedPartnerName = settings.savedPartnerName,
            savedPartnerCode = settings.savedPartnerCode,
            isDark = isDark,
            onParseShareCode = onParsePartnerShareCode,
            onSavePartnerProfile = onSavePartnerProfile,
            onShowMessage = onShowMessage,
            onDismiss = { showFreeSlotMatcher = false }
        )
    }

    if (showPracticeCoursesDialog && snapshot.practiceCourses.isNotEmpty()) {
        io.github.rex25415.haiyu.schedule.ui.components.PracticeCoursesBottomSheet(
            practiceCourses = snapshot.practiceCourses,
            onDismiss = { showPracticeCoursesDialog = false }
        )
    }

    // All Exams Sheet for the selected week when tapping the "本周 N 场考试" pill
    if (showAllWeekExamsSheet && selectedWeekExams.isNotEmpty()) {
        val sortedWeekExams = remember(selectedWeekExams) {
            selectedWeekExams.sortedWith(compareBy<ResolvedExamGridBlock> { it.date }.thenBy { it.startTime })
        }
        ModalBottomSheet(
            onDismissRequest = { showAllWeekExamsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                    sortedWeekExams.forEach { exBlock ->
                        val ex = exBlock.exam
                        val daysLeft = ChronoUnit.DAYS.between(today, exBlock.date)
                        val badgeText = when {
                            daysLeft < 0L -> "已考完"
                            daysLeft == 0L -> "今天"
                            daysLeft == 1L -> "明天"
                            else -> "${daysLeft}天后"
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isDark) Color(0xFF472C10) else Color(0xFFFFF5E6),
                            border = BorderStroke(1.dp, (if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)).copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showAllWeekExamsSheet = false
                                    selectedExamDetail = exBlock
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
                                            color = if (isDark) Color(0xFFFFE4BE) else Color(0xFF78350F),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = badgeText,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "${GdouTimeRules.dayOfWeekLabel(exBlock.dayOfWeek)} ${exBlock.date.monthValue}月${exBlock.date.dayOfMonth}日 · ${exBlock.startTime}-${exBlock.endTime}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = (if (isDark) Color(0xFFFFE4BE) else Color(0xFF78350F)).copy(alpha = 0.85f)
                                    )
                                    Text(
                                        text = buildString {
                                            append(ex.location.ifBlank { "考场待定" })
                                            if (ex.seatNumber.isNotBlank()) append(" · ${ex.seatNumber}号座")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isDark) Color(0xFFFFCA80) else Color(0xFF92400E)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFFFFCA80) else Color(0xFFB45309)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    // Exam Detail Dialog when tapping a projected exam card on the week grid
    selectedExamDetail?.let { exBlock ->
        val ex = exBlock.exam
        val daysLeft = ChronoUnit.DAYS.between(today, exBlock.date)
        val countdownLabel = when {
            daysLeft < 0L -> "已考完"
            daysLeft == 0L -> "就在今天 · 加油！"
            daysLeft == 1L -> "明天开考 · 记得带证"
            else -> "距开考还有 $daysLeft 天"
        }
        AlertDialog(
            onDismissRequest = { selectedExamDetail = null },
            title = { Text("${ex.courseName}（${ex.examType.ifBlank { "考试" }}）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = if (isDark) Color(0xFF472C10) else Color(0xFFFFF0DB),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = countdownLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFFFFCA80) else Color(0xFFB45309),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    DetailInfoRow(
                        icon = Icons.Rounded.AccessTime,
                        label = "考试时间",
                        value = ex.examTimeRaw.ifBlank { "${exBlock.date} ${exBlock.startTime}-${exBlock.endTime}" }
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
                Button(onClick = { selectedExamDetail = null }) { Text("知道了") }
            }
        )
    }

    if (showLoadDemoConfirm) {
        AlertDialog(
            onDismissRequest = { showLoadDemoConfirm = false },
            title = { Text("用示例数据覆盖当前数据？") },
            text = {
                Text(
                    "加载示例课表会替换现有的课程、成绩、考试与作业 DDL，并重置学期设置。" +
                    "建议先返回「设置 → 桌面小组件与数据备份」导出全量备份；确认后会自动保存操作前快照，" +
                        "可在「桌面小组件与数据备份」撤销上一次批量覆盖。"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLoadDemoConfirm = false
                        onLoadDemoData()
                    }
                ) { Text("仍要加载示例") }
            },
            dismissButton = {
                TextButton(onClick = { showLoadDemoConfirm = false }) { Text("取消") }
            }
        )
    }

    pendingDeleteCourse?.let { course ->
        AlertDialog(
            onDismissRequest = { pendingDeleteCourse = null },
            title = { Text("删除这门课程？") },
            text = {
                Text("「${course.name.take(40)}」在本学期的所有周次与课堂笔记将从本机永久删除，无法恢复。若课程来自教务同步，重新同步课表可恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteCourse = null
                        onDeleteCourse(course.id)
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCourse = null }) { Text("取消") }
            }
        )
    }
}

/**
 * 独立托管 30 秒倒计时刷新作用域的今日/下一节课横幅容器：
 * 将分钟级倒计时状态完全隔离在横幅自身内部，避免每 30 秒触发整个 7 天周课表网格与 HorizontalPager 重组。
 */
@Composable
private fun LiveNextClassBannerHost(
    courses: List<CourseItem>,
    semesterStartDate: String,
    totalWeeks: Int,
    campus: GdouCampus,
    pinnedKeys: Set<String>,
    termWeekInfo: TermWeekInfo,
    tomorrowCourses: List<ResolvedScheduledCourse>,
    today: LocalDate,
    isCompactHeight: Boolean,
    isBannerCollapsed: Boolean,
    onToggleBannerCollapse: (() -> Unit)?,
    isDark: Boolean,
    onCourseClick: (CourseItem) -> Unit,
    onConflictClick: (Int, List<CourseItem>) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowDateTime by remember { mutableStateOf(LocalDateTime.now()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowDateTime = LocalDateTime.now()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowDateTime = LocalDateTime.now()
        }
    }
    val todayStatuses = remember(courses, semesterStartDate, totalWeeks, campus, nowDateTime, pinnedKeys) {
        GdouTimeRules.getTodayCoursesWithStatus(
            courses = courses,
            startDateStr = semesterStartDate,
            totalWeeks = totalWeeks,
            campus = campus,
            now = nowDateTime,
            pinnedKeys = pinnedKeys
        )
    }
    NextClassHeroBanner(
        termWeekInfo = termWeekInfo,
        todayStatuses = todayStatuses,
        tomorrowCourses = tomorrowCourses,
        todayDayOfWeek = today.dayOfWeek.value,
        tomorrowDayOfWeek = today.plusDays(1).dayOfWeek.value,
        isCompactHeight = isCompactHeight,
        isBannerCollapsed = isBannerCollapsed,
        onToggleBannerCollapse = onToggleBannerCollapse,
        isDark = isDark,
        onCourseClick = onCourseClick,
        onConflictClick = onConflictClick
    )
}
