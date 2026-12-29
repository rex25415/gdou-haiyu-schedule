package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.ResolvedExamGridBlock
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GridRowDensity
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.effectiveCourseSyncEpochMs
import io.github.rex25415.haiyu.schedule.model.parseTaskDueDate
import io.github.rex25415.haiyu.schedule.ui.demoExitConfirmCopy
import io.github.rex25415.haiyu.schedule.ui.demoLoadConfirmCopy
import io.github.rex25415.haiyu.schedule.ui.isDemoSchedule
import io.github.rex25415.haiyu.schedule.ui.components.AgendaSheet
import io.github.rex25415.haiyu.schedule.ui.components.BellScheduleReferenceDialog
import io.github.rex25415.haiyu.schedule.ui.components.CourseEditorBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.CourseSearchBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.DayTimelineScheduleView
import io.github.rex25415.haiyu.schedule.ui.components.EmptyScheduleOnboarding
import io.github.rex25415.haiyu.schedule.ui.components.FreeSlotMatcherBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.HolidayShiftDialog
import io.github.rex25415.haiyu.schedule.ui.components.QuickAddTaskDialog
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleShareCodeDialog
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleToolboxBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleWorkloadBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.SingleWeekRescheduleDialog
import io.github.rex25415.haiyu.schedule.ui.components.StaleSyncWarningBanner
import io.github.rex25415.haiyu.schedule.ui.components.SyncChangeCenterDialog
import io.github.rex25415.haiyu.schedule.ui.components.TimetableArchiveSheet
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * F2：是否应把 Pager 当前页回写为 selectedWeekState（纯函数，JVM 可测）。
 * 仅当初始对齐已完成、处于周网格、且没有在途的「程序化跳周」时才回写：
 * 跳周动画中的 currentPage 只是中间页，绝不能被当成用户选择持久化。
 */
internal fun shouldAdoptPagerPageAsSelectedWeek(
    pagerRestoreAligned: Boolean,
    isDayViewMode: Boolean,
    hasPendingProgrammaticWeekJump: Boolean
): Boolean = pagerRestoreAligned && !isDayViewMode && !hasPendingProgrammaticWeekJump

/** 新一次 jumpToWeek 对旧程序化跳周动画的接管方式（纯函数，JVM 可测）。 */
internal enum class WeekJumpTakeover {
    /** 已在目标页且没有在途的程序化动画：只清标记。 */
    NONE,
    /** 立即落位到目标页（日视图，或旧动画在途且新目标恰为当前页：必须先接管取消旧动画）。 */
    SCROLL_TO_PAGE,
    /** 正常以 animateScrollToPage 动画跳周。 */
    ANIMATE_TO_PAGE
}

/**
 * P3（Critic A #3）：决定新一次 jumpToWeek 是只清标记、立即落位还是正常动画。
 * 关键：旧程序化动画在途时（[hasPendingProgrammaticWeekJump]），即使 [currentPage] 恰好等于
 * [targetPage]（动画刚路过该页），也不能只清标记——那会让旧动画继续跑到旧目标；必须落位接管。
 */
internal fun planWeekJumpTakeover(
    currentPage: Int,
    targetPage: Int,
    hasPendingProgrammaticWeekJump: Boolean,
    isDayViewMode: Boolean
): WeekJumpTakeover = when {
    currentPage == targetPage && !hasPendingProgrammaticWeekJump -> WeekJumpTakeover.NONE
    isDayViewMode -> WeekJumpTakeover.SCROLL_TO_PAGE
    currentPage == targetPage -> WeekJumpTakeover.SCROLL_TO_PAGE
    else -> WeekJumpTakeover.ANIMATE_TO_PAGE
}

@OptIn(ExperimentalMaterial3Api::class)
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
    onExitDemoData: () -> Unit = {},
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
    onOpenEmptyRoom: ((week: Int, day: Int, blockIndex: Int) -> Unit)? = null,
    onFindEmptyRoomForCourse: ((CourseItem, Int) -> Unit)? = null,
    onShareApp: (() -> Unit)? = null,
    openAgendaNonce: Int = 0,
    onConsumeOpenAgendaNonce: () -> Unit = {},
    onExportTimetableCsv: (() -> Unit)? = null,
    onToggleCompactBanner: () -> Unit = {},
    onOpenCampusServices: () -> Unit = {}
) {
    val settings = snapshot.settings
    // v5 Quiet Week：大字号（≥1.25×）默认进入日视图；仅作为初始值，之后完全交给用户手动切换（不静默重置）。
    val currentFontScale = LocalDensity.current.fontScale
    val isLargeFont = isLargeFontScale(currentFontScale)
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
    // 只在 RESUMED 前台运行；退后台/锁屏暂停，回前台立即校准一次再按 30s 对齐（K-17：不再重复挂 ON_RESUME）。
    LaunchedEffect(lifecycleOwner, gridTimeSlots, termWeekInfo.phase) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val now = LocalDateTime.now()
            val newDay = now.toLocalDate()
            if (newDay != today) today = newDay
            val nextSec = computeActiveSection(now)
            if (nextSec != currentInSessionSection) currentInSessionSection = nextSec
            val nextMin = computeMinuteBucket(now)
            if (nextMin != currentMinuteOfDay) currentMinuteOfDay = nextMin
            while (true) {
                delay(30_000L)
                val tick = LocalDateTime.now()
                val tickDay = tick.toLocalDate()
                if (tickDay != today) today = tickDay
                val tickSec = computeActiveSection(tick)
                if (tickSec != currentInSessionSection) currentInSessionSection = tickSec
                val tickMin = computeMinuteBucket(tick)
                if (tickMin != currentMinuteOfDay) currentMinuteOfDay = tickMin
            }
        }
    }

    // 同步过期保护：只在学期进行中、已有真实课表、且距上次成功同步课表超过 7 天时温和提示。
    // 以 currentMinuteOfDay（每 2 分钟更新）作为刷新触发，不额外轮询；课表新鲜度只看课表同步时刻
    // （effectiveCourseSyncEpochMs：旧数据回退总 lastSyncEpochMs），仅成绩/考试同步不会让提示消失，
    // 只有真实课表同步（或导入/清空/恢复等改变课表/示例态）才会。
    val courseSyncEpochMs = effectiveCourseSyncEpochMs(settings)
    val staleSyncDays = remember(
        courseSyncEpochMs,
        today,
        currentMinuteOfDay,
        termWeekInfo.phase,
        snapshot.courses.isNotEmpty(),
        settings.demoDataActive
    ) {
        val nowMs = System.currentTimeMillis()
        if (AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = termWeekInfo.phase,
                hasCourses = snapshot.courses.isNotEmpty(),
                lastSyncEpochMs = courseSyncEpochMs,
                nowMs = nowMs,
                isDemoData = settings.demoDataActive
            )
        ) {
            AgendaBuilder.daysSinceSync(courseSyncEpochMs, nowMs)
        } else {
            null
        }
    }

    val scope = rememberCoroutineScope()
    var isDayViewMode by rememberSaveable { mutableStateOf(defaultDayViewForFontScale(currentFontScale)) }
    // K-22 / U-13（V-17）：日视图按系统返回键先退回周视图，而非穿透退出 App（兼容预测性返回）。
    BackHandler(enabled = isDayViewMode) {
        isDayViewMode = false
    }
    var selectedWeekState by rememberSaveable(totalWeeks) {
        mutableIntStateOf(actualCurrentWeek.coerceIn(1, totalWeeks))
    }
    val pagerState = rememberPagerState(
        initialPage = (selectedWeekState.coerceIn(1, totalWeeks) - 1).coerceIn(0, totalWeeks - 1),
        pageCount = { totalWeeks }
    )
    var lastAlignedCurrentWeek by rememberSaveable { mutableIntStateOf(actualCurrentWeek) }
    // F2：程序化跳周（animateScrollToPage）的在场标记与代次。动画期间 pager.currentPage 只是中间页，
    // 不得写回 selectedWeekState；被打断（切日视图/切 Tab/新跳转/用户拖拽）时保留用户选中的目标周。
    var programmaticWeekTarget by remember { mutableStateOf<Int?>(null) }
    var programmaticWeekJumpToken by remember { mutableIntStateOf(0) }
    var programmaticWeekJumpJob by remember { mutableStateOf<Job?>(null) }
    val isPagerDragged by pagerState.interactionSource.collectIsDraggedAsState()

    fun jumpToWeek(targetWeek: Int) {
        val clamped = targetWeek.coerceIn(1, totalWeeks)
        selectedWeekState = clamped
        val targetPage = clamped - 1
        when (planWeekJumpTakeover(
            currentPage = pagerState.currentPage,
            targetPage = targetPage,
            hasPendingProgrammaticWeekJump = programmaticWeekTarget != null,
            isDayViewMode = isDayViewMode
        )) {
            WeekJumpTakeover.NONE -> {
                programmaticWeekJumpJob = null
                programmaticWeekTarget = null
            }
            WeekJumpTakeover.SCROLL_TO_PAGE -> {
                // 旧动画在途且新目标恰为当前已路过的页（或日视图）：token 失效 + 显式取消旧动画，
                // 再立即落位到新目标页，绝不能只清标记让旧动画继续跑到旧目标。
                val jumpToken = programmaticWeekJumpToken + 1
                programmaticWeekJumpToken = jumpToken
                programmaticWeekJumpJob?.cancel()
                programmaticWeekJumpJob = null
                if (isDayViewMode) {
                    programmaticWeekTarget = null
                    pagerState.requestScrollToPage(targetPage)
                } else {
                    programmaticWeekTarget = clamped
                    programmaticWeekJumpJob = scope.launch {
                        pagerState.scrollToPage(targetPage)
                        if (programmaticWeekJumpToken == jumpToken) programmaticWeekTarget = null
                    }
                }
            }
            WeekJumpTakeover.ANIMATE_TO_PAGE -> {
                val jumpToken = programmaticWeekJumpToken + 1
                programmaticWeekJumpToken = jumpToken
                programmaticWeekJumpJob?.cancel()
                programmaticWeekTarget = clamped
                programmaticWeekJumpJob = scope.launch {
                    pagerState.animateScrollToPage(targetPage)
                    // 只有正常落定才解除；被取消（切 Tab/切日视图/被新跳转或用户拖拽取代）时保留目标周，
                    // 让后续对齐/手势接管，绝不把中间页写回 selectedWeekState。
                    if (programmaticWeekJumpToken == jumpToken) programmaticWeekTarget = null
                }
            }
        }
    }
    // 用户开始手动拖拽：放弃程序化跳转目标，后续以用户滑到的页为准（与原有手势翻周行为一致）。
    LaunchedEffect(isPagerDragged) {
        if (isPagerDragged) {
            programmaticWeekJumpToken += 1
            programmaticWeekJumpJob?.cancel()
            programmaticWeekJumpJob = null
            programmaticWeekTarget = null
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
    LaunchedEffect(pagerState.currentPage, isDayViewMode, pagerRestoreAligned, programmaticWeekTarget) {
        if (shouldAdoptPagerPageAsSelectedWeek(
                pagerRestoreAligned = pagerRestoreAligned,
                isDayViewMode = isDayViewMode,
                hasPendingProgrammaticWeekJump = programmaticWeekTarget != null
            )
        ) {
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
    // 引导条退场：用户第一次左右滑到/跳到别的周后不再常驻首屏（只改状态，不重复写设置）。
    LaunchedEffect(pagerState.currentPage, isDayViewMode, pagerRestoreAligned) {
        if (!isDayViewMode && pagerRestoreAligned && !settings.dismissedScheduleTips &&
            pagerState.currentPage != (actualCurrentWeek - 1).coerceIn(0, totalWeeks - 1)
        ) {
            onDismissScheduleTips()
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
    // U1 日视图跨天跟随：只有原本停在「旧的今天」时才跟随新的今天；用户手动选的星期不被打扰。
    // 「上次对齐的今天」也必须 rememberSaveable：切走课表 Tab / 进程重建后恢复时，如果只看当前 today
    // 会把恢复出来的旧选中日当成「用户手动选的别天」而错过跨天对齐。保存 epochDay（Long）即可。
    var lastAlignedTodayEpochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    LaunchedEffect(today) {
        val todayEpochDay = today.toEpochDay()
        val previousEpochDay = lastAlignedTodayEpochDay
        lastAlignedTodayEpochDay = todayEpochDay
        if (previousEpochDay != todayEpochDay) {
            selectedDayOfWeek = alignedDayAfterDateChange(
                selectedDay = selectedDayOfWeek,
                previousTodayDow = LocalDate.ofEpochDay(previousEpochDay).dayOfWeek.value,
                newTodayDow = today.dayOfWeek.value
            )
        }
    }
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
    var showExitDemoConfirm by remember { mutableStateOf(false) }
    var showSyncChangeCenter by remember { mutableStateOf(false) }
    var showTimetableArchive by remember { mutableStateOf(false) }
    var showWorkloadSheet by remember { mutableStateOf(false) }
    var showAgenda by remember { mutableStateOf(false) }

    LaunchedEffect(openAgendaNonce) {
        if (openAgendaNonce > 0) {
            showAgenda = true
            // CB-02：立即消费 nonce，避免切回课表 Tab 时重复弹出议程 Sheet。
            onConsumeOpenAgendaNonce()
        }
    }

    // 引导条退场：首次打开百宝箱（原引导条 CTA 或 header 工具键）即视为用户已发现入口，持久关闭引导条。
    val openToolsAndRetireTips: () -> Unit = {
        if (!settings.dismissedScheduleTips) onDismissScheduleTips()
        showToolsMenu = true
    }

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

    val tomorrowDate = remember(today) { today.plusDays(1) }
    val todayExamCount = remember(snapshot.exams, settings.semesterStartDate, actualCurrentWeek, termWeekInfo.phase, settings.campus, settings.showExamsOnTimetable, maxGridSection, today) {
        if (!settings.showExamsOnTimetable || termWeekInfo.phase != TermWeekPhase.IN_TERM) 0
        else GdouTimeRules.resolveExamsForWeek(
            exams = snapshot.exams,
            startDateStr = settings.semesterStartDate,
            weekNumber = actualCurrentWeek,
            campus = settings.campus,
            maxSection = maxGridSection
        ).count { it.date == today }
    }
    val tomorrowExamCount = remember(snapshot.exams, settings.semesterStartDate, totalWeeks, termWeekInfo.phase, settings.campus, settings.showExamsOnTimetable, maxGridSection, tomorrowDate) {
        if (!settings.showExamsOnTimetable || termWeekInfo.phase != TermWeekPhase.IN_TERM) 0
        else {
            val tomorrowWeek = GdouTimeRules.calculateTermWeekInfo(
                settings.semesterStartDate,
                totalWeeks,
                tomorrowDate
            ).clampedWeek
            GdouTimeRules.resolveExamsForWeek(
                exams = snapshot.exams,
                startDateStr = settings.semesterStartDate,
                weekNumber = tomorrowWeek,
                campus = settings.campus,
                maxSection = maxGridSection
            ).count { it.date == tomorrowDate }
        }
    }

    val urgentTasks = remember(snapshot.tasks, today) {
        snapshot.tasks
            .filter { !it.isDone }
            .mapNotNull { task ->
                val d = parseTaskDueDate(task.dueDate)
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
        // 单层顶部头部：周次 / 校区 / 学期概览 + 四枚 44dp 工具键（已抽到 ScheduleTopHeader.kt）
        ScheduleTopHeader(
            selectedWeek = selectedWeek,
            actualCurrentWeek = actualCurrentWeek,
            totalWeeks = totalWeeks,
            academicYearLabel = settings.academicYearLabel,
            campusLabel = settings.campus.label.removeSuffix("校区"),
            isRefreshingSchedule = isRefreshingSchedule,
            isDayViewMode = isDayViewMode,
            onOpenWeekPicker = { showWeekPicker = true },
            onOpenBellSchedule = { showBellRefDialog = true },
            onJumpToCurrentWeek = { jumpToWeek(actualCurrentWeek) },
            onQuickRefresh = onQuickRefreshSchedule,
            onToggleDayView = { isDayViewMode = !isDayViewMode },
            onOpenTools = openToolsAndRetireTips
        )

        // 示例态可见出口：只认持久化示例标记（不再看用户可编辑的学期名）；即使示例课程被删到 0 也保留出口。
        // 点「退出示例」二次确认后清空示例数据并回到欢迎页。
        if (isDemoSchedule(snapshot)) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "当前为示例课表（仅供体验）",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { showExitDemoConfirm = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "退出示例",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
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
            // 大字号下用户手动切回周视图时：给出紧凑可见的「切到日视图」入口（不静默重置选择）。
            // M-2：横屏/短屏/紧凑高度下不显示提示条，把有限高度让给周网格（此时 Hero 也回退为单行紧凑条）。
            if (shouldShowLargeFontWeekViewHint(
                    isLargeFont = isLargeFont,
                    isDayViewMode = isDayViewMode,
                    isCompactBannerActive = isCompactBannerActive
                )
            ) {
                LargeFontWeekViewHint(onSwitchToDayView = { isDayViewMode = true })
            }
            if (!isDayViewMode) {
                ScheduleLiveHeroHost(
                    courses = snapshot.courses,
                    semesterStartDate = settings.semesterStartDate,
                    totalWeeks = totalWeeks,
                    campus = settings.campus,
                    pinnedKeys = pinnedKeys,
                    termWeekInfo = termWeekInfo,
                    tomorrowCourses = tomorrowCourses,
                    today = today,
                    todayExamCount = todayExamCount,
                    tomorrowExamCount = tomorrowExamCount,
                    isCompactHeight = isCompactBannerActive,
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

            // Subtle, dismissible 1-line discovery tip strip (moved to ScheduleTopHeader.kt)
            // 旧数据迁移后 dismissed=true 直接退场；新装首屏可见，首次滑周 / 开百宝箱后自动退场。
            if (shouldShowScheduleTips(
                    dismissedScheduleTips = settings.dismissedScheduleTips,
                    isCompactBannerActive = isCompactBannerActive,
                    isDayViewMode = isDayViewMode,
                    isLargeFont = isLargeFont
                )
            ) {
                ScheduleTipsStrip(
                    onOpenTools = openToolsAndRetireTips,
                    onDismiss = onDismissScheduleTips
                )
            }

            // 网格上方工具行：状态胶囊（冲突/考试/临期 DDL 优先）+ 行尾「仅本周 / 含其他周」范围胶囊。
            // 周视图始终显示（至少含范围胶囊）；日视图只展示状态入口，不显示不适用的范围胶囊。
            val hasAnyStatusChip = selectedWeekExams.isNotEmpty() || urgentTasks.isNotEmpty() ||
                weekConflictClusters.isNotEmpty() || weekPracticeCourses.isNotEmpty() ||
                latestSyncChangeCount > 0
            val showStatusChipRow = shouldShowStatusChipRow(
                isDayViewMode = isDayViewMode,
                hasAnyStatus = hasAnyStatusChip
            )
            if (showStatusChipRow) {
                ScheduleStatusChipRow(
                    latestSyncChangeCount = latestSyncChangeCount,
                    practiceCourses = weekPracticeCourses,
                    selectedWeekExamCount = selectedWeekExams.size,
                    conflictClusterCount = weekConflictClusters.size,
                    urgentTasks = urgentTasks,
                    isDark = isDark,
                    showScopeChip = shouldShowScopeChip(isDayViewMode),
                    showNonCurrentWeekCourses = settings.showNonCurrentWeekCourses,
                    onToggleShowNonCurrentWeek = onToggleShowNonCurrentWeek,
                    onOpenSyncChanges = { showSyncChangeCenter = true },
                    onOpenPracticeCourses = { showPracticeCoursesDialog = true },
                    onOpenExams = {
                        if (selectedWeekExams.size == 1) {
                            selectedExamDetail = selectedWeekExams.first()
                        } else {
                            showAllWeekExamsSheet = true
                        }
                    },
                    onOpenConflicts = { showAllWeekConflictsSheet = true },
                    onJumpToTasks = onJumpToTasks
                )
                // 纸面状态标签与周网格之间留 4dp 呼吸，避免胶囊紧贴周历表头。
                Spacer(modifier = Modifier.height(4.dp))
            }

            if (staleSyncDays != null) {
                StaleSyncWarningBanner(
                    days = staleSyncDays,
                    onRefresh = onJumpToSync
                )
            }

            val reducedMotion = LocalReducedMotion.current
            val switchSlidePx = with(LocalDensity.current) { 10.dp.roundToPx() }
            val coursesByDay = remember(snapshot.courses) {
                snapshot.courses.groupBy { it.dayOfWeek }
            }
            val hasAnyWeekendCourse = remember(snapshot.courses) {
                snapshot.courses.any { it.dayOfWeek >= 6 }
            }
            AnimatedContent(
                targetState = isDayViewMode,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val dir = if (targetState) 1 else -1
                        (fadeIn(
                            animationSpec = tween(
                                durationMillis = HaiyuMotion.DurationStandard,
                                easing = HaiyuMotion.TideEaseOut
                            )
                        ) + slideInHorizontally(
                            animationSpec = tween(
                                durationMillis = HaiyuMotion.DurationStandard,
                                easing = HaiyuMotion.TideEaseOut
                            )
                        ) { dir * switchSlidePx }) togetherWith
                            (fadeOut(
                                animationSpec = tween(
                                    durationMillis = 110,
                                    easing = HaiyuMotion.TideExit
                                )
                            ) + slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = 110,
                                    easing = HaiyuMotion.TideExit
                                )
                            ) { -dir * switchSlidePx })
                    }
                },
                label = "scheduleWeekDaySwitch"
            ) { dayMode ->
                if (dayMode) {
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
                        },
                        onOpenAgenda = { showAgenda = true },
                        onOpenEmptyClassroom = onOpenEmptyClassroom
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        // M-2：用 weight(1f)/fillMaxSize 吃掉上方块（头部/提示/Hero/胶囊）之后的全部剩余高度。
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1
                    ) { pageIdx ->
                        val pageWeek = pageIdx + 1
                        val isPageCurrentWeek = pageWeek == actualCurrentWeek && termWeekInfo.phase == TermWeekPhase.IN_TERM
                        val pageExams = if (pageWeek == selectedWeek) {
                            selectedWeekExams
                        } else {
                            remember(snapshot.exams, settings.semesterStartDate, pageWeek, settings.campus, settings.showExamsOnTimetable, maxGridSection) {
                                if (!settings.showExamsOnTimetable) emptyList()
                                else GdouTimeRules.resolveExamsForWeek(snapshot.exams, settings.semesterStartDate, pageWeek, settings.campus, maxGridSection)
                            }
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
                            },
                            onDayHeaderClick = { day ->
                                selectedDayOfWeek = day
                                if (pageWeek != selectedWeekState) {
                                    selectedWeekState = pageWeek
                                }
                                isDayViewMode = true
                            }
                        )
                    }
                }
            }
        }
    }

    // Smart Week Picker Dialog（抽到 ScheduleWeekPickerDialog.kt，含纯展示计算与语义标签）
    if (showWeekPicker) {
        ScheduleWeekPickerDialog(
            snapshot = snapshot,
            selectedWeek = selectedWeek,
            actualCurrentWeek = actualCurrentWeek,
            totalWeeks = totalWeeks,
            termWeekInfo = termWeekInfo,
            isDark = isDark,
            maxGridSection = maxGridSection,
            onSelectWeek = { week ->
                showWeekPicker = false
                jumpToWeek(week)
            },
            onDismiss = { showWeekPicker = false }
        )
    }

    // Course Detail Bottom Sheet（已抽到 ScheduleCourseDetailSheet.kt；仍以 snapshot 中最新课程为准）
    detailCourse?.let { selected ->
        val currentDetail = snapshot.courses.firstOrNull { it.id == selected.id } ?: selected
        ScheduleCourseDetailSheet(
            course = currentDetail,
            selectedWeek = selectedWeek,
            snapshot = snapshot,
            campus = settings.campus,
            isDark = isDark,
            onDismiss = { detailCourse = null },
            onCopyCourseInfo = onCopyCourseInfo,
            onUpdateCourseNote = { id, note ->
                onUpdateCourseNote(id, note)
                detailCourse = currentDetail.copy(note = note.trim())
            },
            onUpdateCourseAttendance = onUpdateCourseAttendance,
            onToggleTaskDone = onToggleTaskDone,
            onRequestSingleWeekShift = {
                singleWeekShiftTarget = currentDetail to selectedWeek
                detailCourse = null
            },
            onRequestQuickTask = {
                quickTaskPrefillCourse = currentDetail.name
                detailCourse = null
            },
            onFindEmptyRoomNearby = if (
                onFindEmptyRoomForCourse != null &&
                GdouTimeRules.extractBuildingAndFloor(currentDetail.location, settings.campus) != null
            ) {
                {
                    detailCourse = null
                    onFindEmptyRoomForCourse(currentDetail, selectedWeek)
                }
            } else null,
            onRequestDelete = {
                pendingDeleteCourse = currentDetail
                detailCourse = null
            },
            onRequestEdit = {
                editingCourse = currentDetail
                detailCourse = null
                showAddCourseSheet = true
            }
        )
    }

    // Conflict Picker / All Conflicts BottomSheets（已抽到 ScheduleConflictSheets.kt）
    conflictSheetData?.let { (conflictWeek, conflictDay, overlappedCourses) ->
        ScheduleConflictPickerSheet(
            conflictWeek = conflictWeek,
            conflictDay = conflictDay,
            overlappedCourses = overlappedCourses,
            resolvedTimeMap = resolvedTimeMap,
            pinnedKeys = pinnedKeys,
            campus = settings.campus,
            isDark = isDark,
            onDismiss = { conflictSheetData = null },
            onOpenCourse = { course ->
                conflictSheetData = null
                detailCourse = course
            },
            onTogglePin = { course ->
                onTogglePinConflictCourse(course, overlappedCourses)
                conflictSheetData = null
            },
            onRequestSingleWeekShift = { course, week ->
                conflictSheetData = null
                singleWeekShiftTarget = course to week
            }
        )
    }

    if (showAllWeekConflictsSheet && weekConflictClusters.isNotEmpty()) {
        ScheduleAllConflictsSheet(
            selectedWeek = selectedWeek,
            conflictClusters = weekConflictClusters,
            campus = settings.campus,
            isDark = isDark,
            onDismiss = { showAllWeekConflictsSheet = false },
            onOpenCourse = { course ->
                showAllWeekConflictsSheet = false
                detailCourse = course
            },
            onCompare = { day, courses ->
                showAllWeekConflictsSheet = false
                conflictSheetData = Triple(selectedWeek, day, courses)
            }
        )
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
            onOpenTermWorkload = if (snapshot.courses.isNotEmpty() || snapshot.practiceCourses.isNotEmpty()) {
                { showWorkloadSheet = true }
            } else null,
            onOpenPracticeCourses = { showPracticeCoursesDialog = true },
            onCopyWeekText = { onCopyWeekScheduleText(selectedWeek) },
            onExportTimetableCsv = onExportTimetableCsv,
            onShareApp = onShareApp,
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

    if (showWorkloadSheet) {
        ScheduleWorkloadBottomSheet(
            courses = snapshot.courses,
            practiceCourses = snapshot.practiceCourses,
            currentWeek = selectedWeek,
            totalWeeks = totalWeeks,
            academicYearLabel = settings.academicYearLabel,
            onJumpToWeek = { targetWeek -> jumpToWeek(targetWeek) },
            onDismiss = { showWorkloadSheet = false }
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
            onShowMessage = onShowMessage,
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
            selectedWeek = selectedWeek,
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
            // 预检复用空课对比已注入的解析入口；currentCourseCount 与导入覆盖的是同一份 snapshot.courses。
            onPreviewCode = onParsePartnerShareCode,
            currentCourseCount = snapshot.courses.size,
            currentTermLabel = settings.academicYearLabel,
            currentCampus = settings.campus,
            currentStartDate = snapshot.settings.semesterStartDate,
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
            onOpenEmptyRoom = onOpenEmptyRoom?.let { handler ->
                { week, day, blockIndex ->
                    showFreeSlotMatcher = false
                    handler(week, day, blockIndex)
                }
            },
            onGetShareCode = onGetShareCode,
            onCopyShareCode = onCopyShareCode,
            onDismiss = { showFreeSlotMatcher = false }
        )
    }

    if (showPracticeCoursesDialog && snapshot.practiceCourses.isNotEmpty()) {
        io.github.rex25415.haiyu.schedule.ui.components.PracticeCoursesBottomSheet(
            practiceCourses = snapshot.practiceCourses,
            onDismiss = { showPracticeCoursesDialog = false }
        )
    }

    // All Exams Sheet / Exam Detail Dialog（已抽到 ScheduleExamDialogs.kt）
    if (showAllWeekExamsSheet && selectedWeekExams.isNotEmpty()) {
        ScheduleAllWeekExamsSheet(
            selectedWeek = selectedWeek,
            weekExams = selectedWeekExams,
            today = today,
            isDark = isDark,
            onDismiss = { showAllWeekExamsSheet = false },
            onOpenExam = { exBlock ->
                showAllWeekExamsSheet = false
                selectedExamDetail = exBlock
            }
        )
    }

    selectedExamDetail?.let { exBlock ->
        ScheduleExamDetailDialog(
            exBlock = exBlock,
            today = today,
            isDark = isDark,
            onDismiss = { selectedExamDetail = null }
        )
    }

    if (showLoadDemoConfirm) {
        // 空态（无课程/成绩/考试/DDL）用非破坏性文案；一旦有真实数据，保持原来的强警示。
        val demoCopy = demoLoadConfirmCopy(snapshot)
        AlertDialog(
            onDismissRequest = { showLoadDemoConfirm = false },
            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = demoCopy.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(demoCopy.message)
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLoadDemoConfirm = false
                        onLoadDemoData()
                    },
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) { Text(demoCopy.confirmLabel) }
            },
            dismissButton = {
                TextButton(onClick = { showLoadDemoConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showExitDemoConfirm) {
        val exitCopy = demoExitConfirmCopy()
        AlertDialog(
            onDismissRequest = { showExitDemoConfirm = false },
            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = exitCopy.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = { Text(exitCopy.message) },
            confirmButton = {
                Button(
                    onClick = {
                        showExitDemoConfirm = false
                        onExitDemoData()
                    },
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) { Text(exitCopy.confirmLabel) }
            },
            dismissButton = {
                TextButton(onClick = { showExitDemoConfirm = false }) { Text("取消") }
            }
        )
    }

    pendingDeleteCourse?.let { course ->
        AlertDialog(
            onDismissRequest = { pendingDeleteCourse = null },
            shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = "删除这门课程？",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text("「${course.name.take(40)}」在本学期的所有周次与课堂笔记将从本机永久删除，无法恢复。若课程来自教务同步，重新同步课表可恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteCourse = null
                        onDeleteCourse(course.id)
                    },
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCourse = null }) { Text("取消") }
            }
        )
    }
}
