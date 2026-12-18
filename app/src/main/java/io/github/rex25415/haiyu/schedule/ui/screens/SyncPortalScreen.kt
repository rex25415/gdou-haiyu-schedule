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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.ClassroomDaySchedule
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.GdouSyncScript
import io.github.rex25415.haiyu.schedule.sync.NativeCallResult
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import io.github.rex25415.haiyu.schedule.sync.SessionCheckResult
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.sync.TermOptionsPayload
import io.github.rex25415.haiyu.schedule.sync.formatSyncFreshness
import io.github.rex25415.haiyu.schedule.sync.hasSyncFreshnessRecord
import io.github.rex25415.haiyu.schedule.ui.components.EmptyClassroomPane
import io.github.rex25415.haiyu.schedule.ui.components.HaiyuSoftSegmentedTabRow
import io.github.rex25415.haiyu.schedule.ui.components.OffCampusGuideDialog
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetMode
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetRequest
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ExternalAuthTrigger(
    val nonce: Int = 0,
    val channel: SyncChannel = SyncChannel.WEBVPN,
    val resumeUrl: String = GdouSyncScript.URL_DIRECT_CAS_WEBVPN,
    val reason: String = "",
    val isMfa: Boolean = false,
    val isWebVpnDenied: Boolean = false,
    val autoQuickRefreshAfterLogin: Boolean = false
)

private enum class PortalSessionUiState {
    CHECKING,
    READY,
    NEEDS_AUTH,
    NETWORK_ERROR
}

/**
 * 全原生 Material 3「教务中心」（教务同步 & 实时查空教室）：
 * - 与「学业中心 / 设置与工作台」完全同源的顶栏大标题、SingleChoiceSegmentedButtonRow、20dp 无框洁白卡片与宽屏约束；
 * - 零常驻 WebView：未登录时为纯净专注的广海官方连接引导页；认证通过原子切入分步建连过渡态（0 帧闪现）；
 * - 已登录态围绕「刷新课表 · 检查调课」智能比对与「一键全同步」，下半区仅保留唯一不重复的「访问广海正方教务官网」直连卡片。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SyncPortalScreen(
    nativeEngine: GdouNativeSyncEngine,
    settings: AppSettings,
    hostScope: CoroutineScope,
    isSyncing: Boolean = false,
    onHostSyncBegin: () -> Int? = { null },
    onHostSyncEnd: (Int) -> Unit = {},
    onHostSyncJobStarted: (Job) -> Unit = {},
    courses: List<CourseItem> = emptyList(),
    gradesCount: Int = 0,
    examsCount: Int = 0,
    requestedMode: Int = 0,
    modeRequestNonce: Int = 0,
    autoStartSyncOnEnter: Boolean = false,
    onConsumeAutoStartSync: () -> Unit = {},
    externalAuthTrigger: ExternalAuthTrigger = ExternalAuthTrigger(),
    onConsumeExternalAuthTrigger: () -> Unit = {},
    onOpenWebSheet: (
        request: WebSheetRequest,
        onAuthCompleted: (SyncChannel) -> Unit,
        onDismissed: (wasFullBrowser: Boolean) -> Unit
    ) -> Unit,
    onLoginStateChanged: (Boolean) -> Unit,
    onUpdateChannelPrefs: (preferOffCampus: Boolean, preferDesktopUa: Boolean, preferLegacyWfw: Boolean) -> Unit,
    onToggleFavoriteBuilding: (GdouCampus, String) -> Unit = { _, _ -> },
    onToggleFavoriteClassroom: (GdouCampus, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onCoursesSynced: (List<CourseItem>, String?, Int, String, String, String, String, List<PracticeCourseItem>) -> GdouCampus?,
    onGradesSynced: (List<GradeItem>, List<LevelExamItem>) -> Unit,
    onExamsSynced: (List<ExamItem>) -> Unit,
    onGradeSkipReasonChanged: (String?) -> Unit = {},
    onShowMessage: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenCampusServices: () -> Unit = {},
    onOpenShareCode: () -> Unit = {},
    onOpenFeedback: (String?) -> Unit = {},
    onSyncFinishedJumpSchedule: () -> Unit,
    onSyncFinishedJumpAcademic: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeChannel by remember {
        mutableStateOf(
            when {
                nativeEngine.lastReadyChannel == SyncChannel.ON_CAMPUS -> SyncChannel.ON_CAMPUS
                nativeEngine.lastReadyChannel == SyncChannel.WEBVPN -> SyncChannel.WEBVPN
                NetworkChannelProbe.shouldPreferOffCampusImmediately(context) || settings.preferOffCampusChannel -> SyncChannel.WEBVPN
                else -> SyncChannel.ON_CAMPUS
            }
        )
    }
    var manualChannelSelected by remember { mutableStateOf(false) }
    var activePortalMode by rememberSaveable { mutableIntStateOf(requestedMode.coerceIn(0, 1)) }
    var appliedModeRequestNonce by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(modeRequestNonce) {
        if (modeRequestNonce > 0 && modeRequestNonce != appliedModeRequestNonce) {
            appliedModeRequestNonce = modeRequestNonce
            activePortalMode = requestedMode.coerceIn(0, 1)
        }
    }

    val initialSessionWarm = remember(activeChannel) { nativeEngine.isSessionWarm(activeChannel) }
    var sessionState by remember {
        mutableStateOf(if (initialSessionWarm) PortalSessionUiState.READY else PortalSessionUiState.CHECKING)
    }
    var isPostAuthConnecting by remember { mutableStateOf(false) }
    var sessionLatencyMs by remember {
        mutableStateOf<Long?>(if (initialSessionWarm) nativeEngine.getWarmSessionLatencyMs(activeChannel) ?: 0L else null)
    }
    var sessionStatusHint by remember {
        mutableStateOf(if (initialSessionWarm) "连接正常" else "正在连接广海教务...")
    }
    var lastAuthResumeUrl by remember { mutableStateOf(activeChannel.authStartUrl()) }
    var lastWebVpnDenied by remember { mutableStateOf(false) }

    var networkProbe by remember {
        mutableStateOf(
            NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
                ?: NetworkProbeResult(state = CampusNetworkState.PROBING, isOnWifi = false)
        )
    }
    var probeTrigger by remember { mutableIntStateOf(0) }

    var syncStatusText by remember { mutableStateOf<String?>(null) }
    var pendingSyncMode by remember { mutableStateOf("all") }
    var pendingAutoActionAfterAuth by remember { mutableStateOf<String?>(null) } // "quick" | "all" | "courses" | "exams" | "empty_room" | null
    var returnScheduleAfterQuickRefresh by remember { mutableStateOf(false) }
    var termOptionsDialog by remember { mutableStateOf<TermOptionsPayload?>(null) }
    var syncSuccessSummary by remember { mutableStateOf<String?>(null) }
    var evalInterceptBanner by remember { mutableStateOf<String?>(null) }
    var showSingleSyncMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var diagnosticDialogText by remember { mutableStateOf<String?>(null) }
    var showOffCampusGuide by rememberSaveable { mutableStateOf(false) }
    // 离线新鲜度每分钟刷新一次即可（只驱动一处“N 分钟前”文案，开销可忽略）。
    var freshnessNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            freshnessNowMs = System.currentTimeMillis()
        }
    }

    // Empty Classroom state
    var emptyClassroomResults by remember { mutableStateOf<List<EmptyClassroomItem>?>(null) }
    var emptyClassroomSummary by remember { mutableStateOf("") }
    var inspectedClassroom by remember { mutableStateOf<ClassroomDaySchedule?>(null) }
    var isInspectingRoom by remember { mutableStateOf(false) }
    var isQueryingEmptyRooms by remember { mutableStateOf(false) }
    var isScreenActive by remember { mutableStateOf(true) }

    val emptyQueryGate = remember { UiRequestGate() }
    val inspectRoomGate = remember { UiRequestGate() }
    val verifyGate = remember { UiRequestGate() }
    val channelIntentGate = remember { UiRequestGate() }
    var emptyQueryJob by remember { mutableStateOf<Job?>(null) }
    var inspectRoomJob by remember { mutableStateOf<Job?>(null) }
    var verifyJob by remember { mutableStateOf<Job?>(null) }

    val isLoggedIntoJw = sessionState == PortalSessionUiState.READY
    val hasLocalData = courses.isNotEmpty() || gradesCount > 0 || examsCount > 0
    val hasFreshnessRecord = hasSyncFreshnessRecord(settings.lastSyncEpochMs, settings.lastSyncTime)
    val freshnessLabel = formatSyncFreshness(settings.lastSyncEpochMs, settings.lastSyncTime, freshnessNowMs)

    LaunchedEffect(isLoggedIntoJw) { onLoginStateChanged(isLoggedIntoJw) }
    DisposableEffect(Unit) {
        onDispose { isScreenActive = false }
    }

    fun extractGradeSkipReason(summary: String): String? {
        return Regex("成绩跳过\\(([^)]+)\\)").find(summary)?.groupValues?.getOrNull(1)?.trim()
    }

    fun openDiagnosticDialog() {
        diagnosticDialogText = OffCampusAccessGuide.buildDiagnosticText(
            channelLabel = activeChannel.label,
            sessionStateLabel = when (sessionState) {
                PortalSessionUiState.READY -> "已连接"
                PortalSessionUiState.CHECKING -> "连接中"
                PortalSessionUiState.NETWORK_ERROR -> "未连通"
                PortalSessionUiState.NEEDS_AUTH -> "未登录"
            },
            sessionLatencyMs = sessionLatencyMs,
            probe = networkProbe,
            cellularOnly = NetworkChannelProbe.isCellularOnly(context),
            termLabel = settings.academicYearLabel,
            yearCode = settings.lastSyncYearCode,
            semesterCode = settings.lastSyncSemesterCode,
            freshness = if (hasLocalData) freshnessLabel else "尚未同步",
            cachedMenuCount = nativeEngine.getCachedMenuEndpoints(activeChannel)?.dynamicLinks?.size ?: 0,
            lastDiagnosticBrief = nativeEngine.formatLastDiagnosticBrief(),
            lastWebVpnDenied = lastWebVpnDenied,
            sessionReady = sessionState == PortalSessionUiState.READY
        )
    }

    lateinit var verifySessionNow: (
        channel: SyncChannel,
        forceReverify: Boolean,
        autoTriggerAction: Boolean,
        openAuthIfNeeded: Boolean,
        checkingHint: String
    ) -> Unit

    fun recordWebVpnDenied(isDenied: Boolean) {
        lastWebVpnDenied = isDenied
        if (isDenied) {
            onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
        }
    }

    /**
     * 长耗时同步统一跑在根级 scope 上：切 tab 不会取消任务，也不依赖本页是否仍被组合。
     * 根侧通过与 [onHostSyncBegin]/[onHostSyncEnd] 配套的 generation 维护唯一 isSyncing。
     */
    fun launchHostSync(block: suspend () -> Unit) {
        if (isSyncing) return
        val token = onHostSyncBegin() ?: return
        val job = hostScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                syncStatusText = null
                onHostSyncEnd(token)
            }
        }
        onHostSyncJobStarted(job)
        job.start()
    }

    fun openAuthSheet(
        channel: SyncChannel,
        resumeUrl: String = channel.authStartUrl(),
        isMfa: Boolean = false,
        activateWeComTab: Boolean = false,
        holdOnWebVpnLogin: Boolean = false,
        autoActionAfter: String? = null
    ) {
        activeChannel = channel
        if (autoActionAfter != null) pendingAutoActionAfterAuth = autoActionAfter
        val title = when {
            isMfa -> "统一认证二次安全验证"
            activateWeComTab -> "WebVPN 企业微信扫码"
            channel == SyncChannel.WFW_LEGACY -> "校外兼容通道登录"
            channel == SyncChannel.ON_CAMPUS -> "校园网统一身份认证"
            else -> "广海统一身份认证"
        }
        onOpenWebSheet(
            WebSheetRequest(
                mode = WebSheetMode.AUTH_ONLY,
                channel = channel,
                startUrl = resumeUrl,
                titleHint = title,
                preferDesktopUa = isMfa || activateWeComTab,
                activateWeComTab = activateWeComTab,
                holdOnWebVpnLogin = holdOnWebVpnLogin,
                preferLegacyWfw = settings.preferLegacyWfw
            ),
            { authedChannel ->
                activeChannel = authedChannel
                isPostAuthConnecting = true
                sessionState = PortalSessionUiState.CHECKING
                sessionStatusHint = "正在建立教务连接..."
                verifySessionNow(authedChannel, true, true, false, "正在建立教务连接...")
            },
            { _ ->
                pendingAutoActionAfterAuth = null
                returnScheduleAfterQuickRefresh = false
            }
        )
    }

    fun openFullBrowser(pathOrFullUrl: String, title: String) {
        val targetUrl = if (pathOrFullUrl.startsWith("https://", ignoreCase = true)) {
            pathOrFullUrl
        } else {
            val clean = GdouNativeSyncEngine.stripProxyPrefix(pathOrFullUrl)
            activeChannel.baseJwUrl() + clean
        }
        onOpenWebSheet(
            WebSheetRequest(
                mode = WebSheetMode.FULL_BROWSER,
                channel = activeChannel,
                startUrl = targetUrl,
                titleHint = title,
                // wfw proxy redirects Desktop UA to direct jw.gdou.edu.cn, so keep Mobile UA on WFW_LEGACY
                preferDesktopUa = if (activeChannel == SyncChannel.WFW_LEGACY) false else settings.preferDesktopUa,
                preferLegacyWfw = settings.preferLegacyWfw
            ),
            {},
            { wasFullBrowser ->
                if (wasFullBrowser) {
                    verifySessionNow(activeChannel, false, false, false, "正在校验教务连接...")
                }
            }
        )
    }

    fun openDynamicModuleInBrowser(keywords: List<String>, label: String) {
        val menu = nativeEngine.getCachedMenuEndpoints(activeChannel)
        val matched = menu?.dynamicLinks?.firstOrNull { entry ->
            keywords.any { kw -> entry.title.contains(kw) }
        }
        if (matched != null) {
            openFullBrowser(matched.path, label)
        } else {
            openFullBrowser("/xtgl/index_initMenu.html?jsdm=xs", "广海正方教务官网")
        }
    }

    fun runQuickRefreshInWorkbench(channel: SyncChannel = activeChannel) {
        if (isSyncing) return
        val previousCoursesSnapshot = courses
        launchHostSync {
            syncStatusText = "正在刷新课表并检查调课..."
            val outcome = nativeEngine.quickRefreshCourses(
                context = context,
                preferredChannel = channel,
                savedYear = settings.lastSyncYearCode,
                savedSem = settings.lastSyncSemesterCode,
                savedTermLabel = settings.academicYearLabel,
                preferLegacyWfw = false,
                onProgress = { msg -> syncStatusText = msg }
            )
            syncStatusText = null
            when (outcome) {
                is QuickRefreshNativeOutcome.Success -> {
                    activeChannel = outcome.channel
                    if (outcome.channel == SyncChannel.WEBVPN && (!settings.preferOffCampusChannel || settings.preferLegacyWfw)) {
                        onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                    }
                    sessionState = PortalSessionUiState.READY
                    evalInterceptBanner = null
                    val diff = GdouNativeSyncEngine.summarizeCourseRefreshDiff(
                        previousCourses = previousCoursesSnapshot,
                        nextCourses = outcome.courses,
                        practiceCount = outcome.practiceCourses.size
                    )
                    val detected = onCoursesSynced(
                        outcome.courses,
                        outcome.startDate,
                        outcome.totalWeeks,
                        outcome.termLabel,
                        outcome.yearCode,
                        outcome.semesterCode,
                        outcome.detectedCampusId,
                        outcome.practiceCourses
                    )
                    val campusChanged = detected != null && detected != settings.campus
                    onShowMessage(
                        if (campusChanged) "${diff.message} · 已切换「${detected!!.label}」作息"
                        else diff.message
                    )
                    if (returnScheduleAfterQuickRefresh) {
                        returnScheduleAfterQuickRefresh = false
                        // 用户已切离教务页时不要跨页强行把人拽回课表，结果已通过 toast 说明。
                        if (isScreenActive) onSyncFinishedJumpSchedule()
                    }
                }
                is QuickRefreshNativeOutcome.NeedsLogin -> {
                    activeChannel = outcome.channel
                    sessionState = PortalSessionUiState.NEEDS_AUTH
                    recordWebVpnDenied(outcome.isWebVpnDenied)
                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(outcome.isWebVpnDenied, outcome.resumeUrl)
                    sessionStatusHint = OffCampusAccessGuide.deniedReason(outcome.reason, outcome.isWebVpnDenied)
                    if (isScreenActive && !outcome.isWebVpnDenied) {
                        openAuthSheet(
                            channel = outcome.channel,
                            resumeUrl = outcome.resumeUrl,
                            isMfa = outcome.isMfa,
                            autoActionAfter = "quick"
                        )
                    } else {
                        returnScheduleAfterQuickRefresh = false
                        onShowMessage(
                            if (outcome.isWebVpnDenied) OffCampusAccessGuide.DENIED_SHORT_REASON else outcome.reason
                        )
                    }
                }
                is QuickRefreshNativeOutcome.Error -> {
                    returnScheduleAfterQuickRefresh = false
                    if (outcome.isEvalIntercept) evalInterceptBanner = outcome.message
                    onShowMessage(outcome.message)
                }
            }
        }
    }

    fun startSyncFlow(mode: String) {
        if (isSyncing) return
        pendingSyncMode = mode
        launchHostSync syncBlock@{
            if (mode == "grades") {
                syncStatusText = "正在同步历史成绩与绩点..."
                val res = nativeEngine.syncModules(activeChannel, "grades", "", "", "") { syncStatusText = it }
                syncStatusText = null
                if (res.authExpired != null) {
                    val expired = res.authExpired
                    sessionState = PortalSessionUiState.NEEDS_AUTH
                    recordWebVpnDenied(expired.isWebVpnDenied)
                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(expired.isWebVpnDenied, expired.resumeUrl)
                    sessionStatusHint = OffCampusAccessGuide.deniedReason(
                        "登录状态已过期，请重新验证后继续同步", expired.isWebVpnDenied
                    )
                    if (isScreenActive && !expired.isWebVpnDenied) {
                        openAuthSheet(activeChannel, expired.resumeUrl, isMfa = expired.isMfa)
                    } else {
                        onShowMessage(
                            if (expired.isWebVpnDenied) OffCampusAccessGuide.DENIED_SHORT_REASON
                            else "登录状态已过期，请回教务页重新验证后重试"
                        )
                    }
                    return@syncBlock
                }
                if (res.evalInterceptMessage != null) evalInterceptBanner = res.evalInterceptMessage
                val gOk = res.gradesResult as? NativeCallResult.Success
                if (gOk != null) {
                    onGradesSynced(gOk.data.grades, gOk.data.levelExams)
                    extractGradeSkipReason(res.summaryText)?.let { onGradeSkipReasonChanged(it) }
                    syncSuccessSummary = res.summaryText
                    if (!isScreenActive) onShowMessage("成绩同步完成")
                } else {
                    onShowMessage(res.errorText ?: "成绩同步失败")
                }
                return@syncBlock
            }

            syncStatusText = "正在读取学年学期..."
            when (val opts = nativeEngine.fetchAcademicOptions(activeChannel)) {
                is NativeCallResult.Success -> {
                    syncStatusText = null
                    sessionState = PortalSessionUiState.READY
                    if (isScreenActive) {
                        termOptionsDialog = opts.data
                    } else {
                        onShowMessage("已读取学年学期；请切回教务页重新发起指定学期同步")
                    }
                }
                is NativeCallResult.AuthExpired -> {
                    syncStatusText = null
                    sessionState = PortalSessionUiState.NEEDS_AUTH
                    recordWebVpnDenied(opts.isWebVpnDenied)
                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(opts.isWebVpnDenied, opts.resumeUrl)
                    sessionStatusHint = OffCampusAccessGuide.deniedReason(opts.message, opts.isWebVpnDenied)
                    if (isScreenActive && !opts.isWebVpnDenied) {
                        openAuthSheet(activeChannel, opts.resumeUrl, isMfa = opts.isMfa, autoActionAfter = mode)
                    } else {
                        onShowMessage(
                            if (opts.isWebVpnDenied) OffCampusAccessGuide.DENIED_SHORT_REASON
                            else "登录状态已过期，请回教务页重新验证后重试"
                        )
                    }
                }
                is NativeCallResult.EvalIntercept -> {
                    syncStatusText = null
                    evalInterceptBanner = opts.message
                    onShowMessage(opts.message)
                }
                is NativeCallResult.Failure -> {
                    syncStatusText = null
                    if (opts.isNetworkError && activeChannel == SyncChannel.ON_CAMPUS) {
                        probeTrigger++
                    }
                    onShowMessage(opts.message)
                }
            }
        }
    }

    verifySessionNow = { channel, forceReverify, autoTriggerAction, openAuthIfNeeded, checkingHint ->
        // 最新一次校验才可回写状态；旧请求在 await 返回后会被直接丢弃。
        val verifyToken = verifyGate.next()
        verifyJob?.cancel()
        verifyJob = scope.launch {
            try {
                val warmHit = !forceReverify && nativeEngine.isSessionWarm(channel)
                if (!warmHit) {
                    sessionState = PortalSessionUiState.CHECKING
                    sessionStatusHint = checkingHint
                }
                val result = nativeEngine.establishOrVerifySession(channel, forceReverify = forceReverify)
                if (!verifyGate.isCurrent(verifyToken)) return@launch
                isPostAuthConnecting = false
                when (result) {
                    is SessionCheckResult.Ready -> {
                        activeChannel = result.channel
                        if (result.channel == SyncChannel.WEBVPN && (!settings.preferOffCampusChannel || settings.preferLegacyWfw)) {
                            onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                        }
                        sessionState = PortalSessionUiState.READY
                        sessionLatencyMs = result.latencyMs
                        lastWebVpnDenied = false
                        sessionStatusHint = "连接正常"
                        if (autoTriggerAction) {
                            val pending = pendingAutoActionAfterAuth
                            pendingAutoActionAfterAuth = null
                            when (pending) {
                                "quick" -> runQuickRefreshInWorkbench(result.channel)
                                "empty_room" -> activePortalMode = 1
                                "all", "courses", "exams" -> startSyncFlow(pending)
                                else -> startSyncFlow("all")
                            }
                        } else {
                            // Silently warm academic year/semester picker in background -> 0ms instant open on tap!
                            scope.launch { nativeEngine.prefetchAcademicOptionsQuietly(result.channel) }
                        }
                    }
                    is SessionCheckResult.NeedsAuth -> {
                        activeChannel = result.channel
                        sessionState = PortalSessionUiState.NEEDS_AUTH
                        lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(result.isWebVpnDenied, result.resumeUrl)
                        recordWebVpnDenied(result.isWebVpnDenied)
                        sessionStatusHint = OffCampusAccessGuide.deniedReason(result.reason, result.isWebVpnDenied)
                        // 注意：WebVPN「未在本地用户库注册」(isWebVpnDenied) 不再自动重开认证弹层——
                        // 那是账号权限问题，重复登录不会变好；保留 NEEDS_AUTH + lastWebVpnDenied，直接展示
                        // 更准确的资格说明与「了解校外访问资格」入口。MFA / 企业微信扫码换票仍继续认证流程。
                        val shouldContinueAuthFlow = (openAuthIfNeeded && !result.isWebVpnDenied) || (
                            autoTriggerAction && (
                                result.isMfa ||
                                    (result.channel == SyncChannel.WEBVPN &&
                                        nativeEngine.hasWebVpnTicketCookie() &&
                                        !nativeEngine.hasDirectCasTgc())
                                )
                            )
                        if (shouldContinueAuthFlow) {
                            openAuthSheet(
                                channel = result.channel,
                                resumeUrl = result.resumeUrl,
                                isMfa = result.isMfa,
                                autoActionAfter = pendingAutoActionAfterAuth ?: "all"
                            )
                        } else {
                            returnScheduleAfterQuickRefresh = false
                        }
                    }
                    is SessionCheckResult.NetworkError -> {
                        sessionState = PortalSessionUiState.NETWORK_ERROR
                        sessionStatusHint = result.message
                        returnScheduleAfterQuickRefresh = false
                        if (channel == SyncChannel.ON_CAMPUS) {
                            probeTrigger++
                        }
                    }
                }
            } finally {
                if (verifyGate.isCurrent(verifyToken)) {
                    isPostAuthConnecting = false
                    verifyJob = null
                }
            }
        }
    }

    // Handle external login request once (e.g., home screen quick-refresh detected expired session)
    LaunchedEffect(externalAuthTrigger.nonce) {
        if (externalAuthTrigger.nonce > 0) {
            val trig = externalAuthTrigger
            onConsumeExternalAuthTrigger()
            activeChannel = trig.channel
            lastWebVpnDenied = trig.isWebVpnDenied
            lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(trig.isWebVpnDenied, trig.resumeUrl)
            returnScheduleAfterQuickRefresh = trig.autoQuickRefreshAfterLogin
            sessionState = PortalSessionUiState.NEEDS_AUTH
            if (trig.reason.isNotBlank()) {
                sessionStatusHint = OffCampusAccessGuide.deniedReason(trig.reason, trig.isWebVpnDenied)
            }
            if (trig.isWebVpnDenied) {
                // 被 WebVPN 拒绝不是密码问题：不再自动弹认证页催重试，直接留在教务页展示
                // lastWebVpnDenied 告警 + 「了解校外访问资格」入口。
                activePortalMode = 0
                returnScheduleAfterQuickRefresh = false
                onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
            } else {
                openAuthSheet(
                    channel = trig.channel,
                    resumeUrl = trig.resumeUrl,
                    isMfa = trig.isMfa,
                    autoActionAfter = if (trig.autoQuickRefreshAfterLogin) "quick" else null
                )
            }
        }
    }

    // Initial lightweight pure-HTTP session check (0ms instant when cookies empty!)
    LaunchedEffect(Unit) {
        if (externalAuthTrigger.nonce == 0) {
            if (autoStartSyncOnEnter) {
                onConsumeAutoStartSync()
                pendingAutoActionAfterAuth = "all"
                verifySessionNow(activeChannel, false, true, true, "正在连接广海教务...")
            } else {
                verifySessionNow(activeChannel, false, false, false, "正在连接广海教务...")
            }
        }
    }

    // Lightweight background network probe (invalidates instantly when Wi-Fi / Cellular / VPN changes)
    LaunchedEffect(probeTrigger) {
        val probeIntent = channelIntentGate.current()
        val probe = NetworkChannelProbe.probeCached(
            context = context,
            maxAgeMs = 45_000L,
            forceRefresh = probeTrigger > 0
        )
        networkProbe = probe
        // 用户在探测期间手动选过通道时，旧的自动降级/恢复结果不得再改通道与发起校验。
        if (!channelIntentGate.isCurrent(probeIntent)) return@LaunchedEffect
        if (sessionState != PortalSessionUiState.READY) {
            if (NetworkChannelProbe.shouldAutoFallbackToOffCampus(activeChannel.isOffCampus, probe.state)) {
                activeChannel = SyncChannel.WEBVPN
                lastAuthResumeUrl = SyncChannel.WEBVPN.authStartUrl()
                onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                verifySessionNow(SyncChannel.WEBVPN, true, false, false, "正在连接校外通道...")
            } else if (
                probe.state == CampusNetworkState.ON_CAMPUS_DIRECT_READY &&
                activeChannel.isOffCampus &&
                !manualChannelSelected &&
                !lastWebVpnDenied
            ) {
                activeChannel = SyncChannel.ON_CAMPUS
                lastAuthResumeUrl = SyncChannel.ON_CAMPUS.authStartUrl()
                onUpdateChannelPrefs(false, settings.preferDesktopUa, false)
                verifySessionNow(SyncChannel.ON_CAMPUS, true, false, false, "正在连接校园网教务...")
            }
        }
    }

    fun switchChannel(target: SyncChannel, persistChoice: Boolean = true) {
        val intentToken = channelIntentGate.next()
        if (target == SyncChannel.ON_CAMPUS) {
            scope.launch {
                val probe = NetworkChannelProbe.probeCached(context, forceRefresh = true)
                networkProbe = probe
                if (!channelIntentGate.isCurrent(intentToken)) return@launch
                when (probe.state) {
                    CampusNetworkState.OFF_CAMPUS_ONLY -> {
                        manualChannelSelected = false
                        activeChannel = SyncChannel.WEBVPN
                        if (persistChoice) {
                            onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                        }
                        onShowMessage("当前未接入校园网（仍为校外网络），已为你保留「校外 WebVPN」通道")
                    }
                    CampusNetworkState.OFFLINE_OR_BLOCKED, CampusNetworkState.PROBING -> {
                        onShowMessage("当前暂未连通校园网，请检查 Wi-Fi 或网络状态")
                    }
                    CampusNetworkState.ON_CAMPUS_DIRECT_READY -> {
                        manualChannelSelected = true
                        activeChannel = SyncChannel.ON_CAMPUS
                        lastWebVpnDenied = false
                        evalInterceptBanner = null
                        lastAuthResumeUrl = SyncChannel.ON_CAMPUS.authStartUrl()
                        if (persistChoice) {
                            onUpdateChannelPrefs(false, settings.preferDesktopUa, false)
                        }
                        verifySessionNow(SyncChannel.ON_CAMPUS, true, false, false, "正在切换至校园网直连...")
                    }
                }
            }
            return
        }
        manualChannelSelected = true
        activeChannel = SyncChannel.WEBVPN
        lastWebVpnDenied = false
        evalInterceptBanner = null
        lastAuthResumeUrl = SyncChannel.WEBVPN.authStartUrl()
        if (persistChoice) {
            onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
        }
        verifySessionNow(SyncChannel.WEBVPN, true, false, false, "正在切换至${SyncChannel.WEBVPN.label}...")
    }

    fun togglePrimaryChannel() {
        val target = if (activeChannel == SyncChannel.ON_CAMPUS) {
            SyncChannel.WEBVPN
        } else {
            SyncChannel.ON_CAMPUS
        }
        switchChannel(target)
    }

    val shortChannelLabel = if (activeChannel == SyncChannel.ON_CAMPUS) "校园网直连" else "校外 WebVPN"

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
            // Unified Top Header matching AcademicScreen & SettingsScreen DNA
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "教务中心",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val (badgeBg, badgeFg, badgeLabel) = when (sessionState) {
                                PortalSessionUiState.READY -> Triple(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                    MaterialTheme.colorScheme.onPrimaryContainer,
                                    "已连接"
                                )
                                PortalSessionUiState.CHECKING -> Triple(
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                    MaterialTheme.colorScheme.onSurfaceVariant,
                                    "连接中"
                                )
                                PortalSessionUiState.NETWORK_ERROR -> Triple(
                                    MaterialTheme.colorScheme.errorContainer,
                                    MaterialTheme.colorScheme.onErrorContainer,
                                    "未连通"
                                )
                                PortalSessionUiState.NEEDS_AUTH -> Triple(
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                    MaterialTheme.colorScheme.onSurfaceVariant,
                                    "未登录"
                                )
                            }
                            Surface(
                                color = badgeBg,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
                                )
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "更多选项",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (activeChannel == SyncChannel.ON_CAMPUS) "切换至校外网络 (WebVPN)"
                                            else "切换至校园网直连"
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        togglePrimaryChannel()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("重新检测连接") },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        manualChannelSelected = false
                                        probeTrigger++
                                        verifySessionNow(activeChannel, true, false, false, "正在重新校验连接...")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("网络与引擎诊断") },
                                    leadingIcon = { Icon(Icons.Rounded.BugReport, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        openDiagnosticDialog()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("校外访问资格自查") },
                                    leadingIcon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showOffCampusGuide = true
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (isLoggedIntoJw) "退出当前教务账号" else "清除登录缓存",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DeleteSweep,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        nativeEngine.clearAllCookiesAndCache()
                                        try { android.webkit.WebStorage.getInstance().deleteAllData() } catch (_: Throwable) {}
                                        sessionState = PortalSessionUiState.NEEDS_AUTH
                                        lastWebVpnDenied = false
                                        evalInterceptBanner = null
                                        pendingAutoActionAfterAuth = null
                                        returnScheduleAfterQuickRefresh = false
                                        manualChannelSelected = false
                                        lastAuthResumeUrl = activeChannel.authStartUrl()
                                        sessionStatusHint = "已清除登录缓存，请重新认证"
                                        onShowMessage("已清除教务会话与登录缓存")
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    HaiyuSoftSegmentedTabRow(
                        options = listOf("教务同步", "查空教室"),
                        selectedIndex = activePortalMode,
                        onSelect = { activePortalMode = it }
                    )
                }
            }

            if (activePortalMode == 1) {
                // 100% Native HTTP Empty Classroom Finder (ZERO WebView!)
                EmptyClassroomPane(
                    settings = settings,
                    courses = courses,
                    isLoggedIntoJw = isLoggedIntoJw,
                    isQuerying = isQueryingEmptyRooms,
                    results = emptyClassroomResults,
                    summary = emptyClassroomSummary,
                    inspectedSchedule = inspectedClassroom,
                    isInspectingRoom = isInspectingRoom,
                    onGoToWebLogin = {
                        activePortalMode = 0
                        openAuthSheet(activeChannel, autoActionAfter = "empty_room")
                    },
                    onExecuteQuery = { campusKeyword, weekNumber, dayOfWeek, startSection, endSection, buildingKeyword ->
                        // 新的筛选/点击总是使上一笔查询失效并取消它，旧响应不可覆盖新条件的结果。
                        val queryToken = emptyQueryGate.next()
                        emptyQueryJob?.cancel()
                        isQueryingEmptyRooms = true
                        emptyQueryJob = scope.launch {
                            try {
                                when (
                                    val res = nativeEngine.queryEmptyClassrooms(
                                        channel = activeChannel,
                                        campusKeyword = campusKeyword,
                                        weekNumber = weekNumber,
                                        dayOfWeek = dayOfWeek,
                                        startSection = startSection,
                                        endSection = endSection,
                                        buildingKeyword = buildingKeyword,
                                        fallbackAcademicYear = settings.lastSyncYearCode,
                                        fallbackSemesterCode = settings.lastSyncSemesterCode
                                    )
                                ) {
                                    is NativeCallResult.Success -> if (emptyQueryGate.isCurrent(queryToken)) {
                                        emptyClassroomResults = res.data.rooms
                                        emptyClassroomSummary = res.data.summary
                                    }
                                    is NativeCallResult.AuthExpired -> if (emptyQueryGate.isCurrent(queryToken)) {
                                        sessionState = PortalSessionUiState.NEEDS_AUTH
                                        recordWebVpnDenied(res.isWebVpnDenied)
                                        if (res.isWebVpnDenied) {
                                            // 被拒 ≠ 密码错：切回教务同步页展示资格说明与自查入口，不自动重开认证。
                                            activePortalMode = 0
                                            onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
                                        } else {
                                            onShowMessage(res.message)
                                            openAuthSheet(activeChannel, res.resumeUrl, isMfa = res.isMfa, autoActionAfter = "empty_room")
                                        }
                                    }
                                    is NativeCallResult.EvalIntercept -> if (emptyQueryGate.isCurrent(queryToken)) {
                                        evalInterceptBanner = res.message
                                        onShowMessage(res.message)
                                    }
                                    is NativeCallResult.Failure -> if (emptyQueryGate.isCurrent(queryToken)) {
                                        onShowMessage(res.message)
                                    }
                                }
                            } finally {
                                if (emptyQueryGate.isCurrent(queryToken)) {
                                    isQueryingEmptyRooms = false
                                    emptyQueryJob = null
                                }
                            }
                        }
                    },
                    onInspectRoomDay = { campus, weekNumber, dayOfWeek, buildingName, roomName, seats, roomType ->
                        val inspectToken = inspectRoomGate.next()
                        inspectRoomJob?.cancel()
                        isInspectingRoom = true
                        inspectedClassroom = ClassroomDaySchedule(
                            campus = campus,
                            building = buildingName,
                            roomName = roomName,
                            weekNumber = weekNumber,
                            dayOfWeek = dayOfWeek,
                            seats = seats,
                            roomType = roomType,
                            slots = emptyList()
                        )
                        inspectRoomJob = scope.launch {
                            try {
                                when (
                                    val res = nativeEngine.inspectRoomDaySchedule(
                                        channel = activeChannel,
                                        campusKeyword = campus.label.removeSuffix("校区"),
                                        weekNumber = weekNumber,
                                        dayOfWeek = dayOfWeek,
                                        buildingName = buildingName,
                                        roomName = roomName,
                                        fallbackAcademicYear = settings.lastSyncYearCode,
                                        fallbackSemesterCode = settings.lastSyncSemesterCode
                                    )
                                ) {
                                    is NativeCallResult.Success -> if (inspectRoomGate.isCurrent(inspectToken)) {
                                        inspectedClassroom = ClassroomDaySchedule(
                                            campus = campus,
                                            building = res.data.building.ifBlank { buildingName },
                                            roomName = res.data.roomName.ifBlank { roomName },
                                            weekNumber = res.data.weekNumber,
                                            dayOfWeek = res.data.dayOfWeek,
                                            seats = res.data.seats.ifBlank { seats },
                                            roomType = res.data.roomType.ifBlank { roomType },
                                            slots = res.data.slots
                                        )
                                    }
                                    is NativeCallResult.AuthExpired -> if (inspectRoomGate.isCurrent(inspectToken)) {
                                        inspectedClassroom = null
                                        sessionState = PortalSessionUiState.NEEDS_AUTH
                                        recordWebVpnDenied(res.isWebVpnDenied)
                                        if (res.isWebVpnDenied) {
                                            activePortalMode = 0
                                            onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
                                        } else {
                                            onShowMessage(res.message)
                                            openAuthSheet(activeChannel, res.resumeUrl, isMfa = res.isMfa, autoActionAfter = "empty_room")
                                        }
                                    }
                                    is NativeCallResult.EvalIntercept -> if (inspectRoomGate.isCurrent(inspectToken)) {
                                        inspectedClassroom = null
                                        onShowMessage(res.message)
                                    }
                                    is NativeCallResult.Failure -> if (inspectRoomGate.isCurrent(inspectToken)) {
                                        inspectedClassroom = null
                                        onShowMessage(res.message)
                                    }
                                }
                            } finally {
                                if (inspectRoomGate.isCurrent(inspectToken)) {
                                    isInspectingRoom = false
                                    inspectRoomJob = null
                                }
                            }
                        }
                    },
                    onDismissInspectedRoom = {
                        inspectRoomGate.invalidate()
                        inspectRoomJob?.cancel()
                        inspectRoomJob = null
                        isInspectingRoom = false
                        inspectedClassroom = null
                    },
                    onToggleFavoriteBuilding = onToggleFavoriteBuilding,
                    onToggleFavoriteClassroom = onToggleFavoriteClassroom,
                    onOpenOriginalWeb = {
                        openFullBrowser("/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default", "正方空教室查询页")
                    },
                    onShowMessage = onShowMessage
                )
            } else {
                // Mode 0: Clean, Organic Native Sync Hub (ZERO WebView until requested!)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Contextual Eval / Academic-Notice Intercept Banner (only shown when actually blocked!)
                    if (evalInterceptBanner != null) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "教务要求先完成教学评价或确认学业通知，才可同步完整数据",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        evalInterceptBanner = null
                                        openDynamicModuleInBrowser(listOf("评价", "评教", "问卷"), "教学评价")
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("去处理", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "关闭",
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { evalInterceptBanner = null }
                                )
                            }
                        }
                    }

                    // Contextual Campus-Wi-Fi faster-route tip (only when on off-campus channel while campus Wi-Fi is ready)
                    if (networkProbe.state == CampusNetworkState.ON_CAMPUS_DIRECT_READY && activeChannel.isOffCampus) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    switchChannel(SyncChannel.ON_CAMPUS)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "已检测到校园网，点此切换「校园网直连」更快",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else if (networkProbe.state == CampusNetworkState.OFFLINE_OR_BLOCKED) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { probeTrigger++ }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (activeChannel.isOffCampus) {
                                        "暂未连通学校 WebVPN：请检查流量 / Wi-Fi 后重测；校外使用无需连接校园网"
                                    } else {
                                        "暂未连通学校服务器，请检查 Wi-Fi 或先完成校园网认证（点此重测）"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Offline freshness strip: 本机已有同步数据时始终可见（含未登录 / 校外无权限态），
                    // 让用户明确“不用反复重试登录，旧数据也能离线看”；时间每 60s 由 freshnessNowMs 驱动刷新。
                    if (hasLocalData) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (hasFreshnessRecord) {
                                            "离线可用 · 上次同步 $freshnessLabel"
                                        } else {
                                            "离线可用 · 上次同步时间未知"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = "数据已保存在本机，断网也能查看课表、成绩与考试。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    when (sessionState) {
                        // ===== STATE 1: UNAUTHENTICATED / NETWORK ERROR (Pure focused welcome card!) =====
                        PortalSessionUiState.NEEDS_AUTH, PortalSessionUiState.NETWORK_ERROR -> {
                            Spacer(modifier = Modifier.height(6.dp))
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                                    MaterialTheme.colorScheme.errorContainer
                                                } else {
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                                Icons.Rounded.WifiOff
                                            } else {
                                                Icons.Rounded.School
                                            },
                                            contentDescription = null,
                                            tint = if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                                "暂未连通学校网络"
                                            } else {
                                                "连接广海教务"
                                            },
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "同步本学期课表与调课变动、成绩绩点与考场安排",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }

                                    // Clear 2-mode segmented switch (Off-campus WebVPN vs Campus Direct) + plain-language explainer
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        SegmentedButton(
                                            selected = activeChannel != SyncChannel.ON_CAMPUS,
                                            onClick = {
                                                if (activeChannel == SyncChannel.ON_CAMPUS && !isSyncing) {
                                                    switchChannel(SyncChannel.WEBVPN)
                                                }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                            icon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Public,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        ) {
                                            Text(
                                                text = "校外 WebVPN",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        SegmentedButton(
                                            selected = activeChannel == SyncChannel.ON_CAMPUS,
                                            onClick = {
                                                if (activeChannel != SyncChannel.ON_CAMPUS && !isSyncing) {
                                                    switchChannel(SyncChannel.ON_CAMPUS)
                                                }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                            icon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.School,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        ) {
                                            Text(
                                                text = "校园网直连",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = if (activeChannel == SyncChannel.ON_CAMPUS) {
                                                    "校园网直连 · 校内宿舍/教学区推荐"
                                                } else {
                                                    "什么是校外 WebVPN？（看账号是否开通校园网 / VPN 权限）"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = if (activeChannel == SyncChannel.ON_CAMPUS) {
                                                    "直连校内正方教务服务器，不经校外网关，响应最快；同步一次后数据会保存在本机，断网也能查看。"
                                                } else {
                                                    "学校官方 WebVPN 网关：统一身份认证账号与校内相同，区别是账号是否开通校园网 / VPN 校外访问权限。已开通校园网的教职工和同学在校外可直接用统一认证或企业微信扫码登录；未开通校园网的同学可在「海大校园网」公众号 →「VPN服务」自助开通，或回校连一次校园网用「校园网直连」同步后离线查看，也可导入同班分享码。"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                lineHeight = 18.sp
                                            )
                                            TextButton(
                                                onClick = { showOffCampusGuide = true },
                                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                                                modifier = Modifier.align(Alignment.Start)
                                            ) {
                                                Text(
                                                    text = "了解校外访问资格 · 自查是否已开通校园网 / VPN 权限 ›",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }

                                    if (lastWebVpnDenied) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = OffCampusAccessGuide.deniedNotice(hasLocalData),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    lineHeight = 18.sp
                                                )
                                                FilledTonalButton(
                                                    onClick = onOpenShareCode,
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(40.dp)
                                                ) {
                                                    Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("免登录 · 导入同班课表分享码", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    OutlinedButton(
                                                        onClick = { switchChannel(SyncChannel.ON_CAMPUS) },
                                                        shape = RoundedCornerShape(10.dp),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(38.dp)
                                                    ) {
                                                        Text("切校园网直连", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            openAuthSheet(
                                                                channel = SyncChannel.WEBVPN,
                                                                resumeUrl = "https://webvpn.gdou.edu.cn/login",
                                                                activateWeComTab = true,
                                                                holdOnWebVpnLogin = true,
                                                                autoActionAfter = "all"
                                                            )
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(38.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text("试企微扫码", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                    }
                                                }
                                                TextButton(
                                                    onClick = { showOffCampusGuide = true },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                                ) {
                                                    Text(
                                                        text = "了解校外访问资格（是否已开通校园网 / VPN 权限）›",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    } else if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = sessionStatusHint,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                OutlinedButton(
                                                    onClick = {
                                                        onOpenFeedback("${activeChannel.label}：${sessionStatusHint.take(80)}")
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier.height(34.dp)
                                                ) {
                                                    Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text("反馈此异常（自动带脱敏诊断）", fontSize = 11.5.sp, maxLines = 1)
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(2.dp))

                                    // Single prominent primary login CTA
                                    Button(
                                        onClick = {
                                            val targetCh = if (activeChannel == SyncChannel.ON_CAMPUS) SyncChannel.ON_CAMPUS else SyncChannel.WEBVPN
                                            openAuthSheet(
                                                channel = targetCh,
                                                resumeUrl = lastAuthResumeUrl.ifBlank { targetCh.authStartUrl() },
                                                autoActionAfter = "all"
                                            )
                                        },
                                        enabled = !isSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (activeChannel == SyncChannel.ON_CAMPUS) "进入校园网统一身份认证" else "进入广海统一身份认证",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "支持学号密码或手机验证码 · 仅广海官网认证，不存密码",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    TextButton(
                                        onClick = { openDiagnosticDialog() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = "连不上？查看网络诊断",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "·",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                    TextButton(
                                        onClick = { onOpenFeedback(nativeEngine.formatLastDiagnosticBrief()) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = "反馈同步问题",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        // ===== STATE 2: CHECKING / POST-AUTH SEAMLESS TRANSITION (0-frame login button flicker!) =====
                        PortalSessionUiState.CHECKING -> {
                            Spacer(modifier = Modifier.height(6.dp))
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (isPostAuthConnecting) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "广海统一身份认证已通过",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Text(
                                                text = "正在建立教务连接并读取本学期...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    } else {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(26.dp),
                                            strokeWidth = 2.5.dp
                                        )
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = sessionStatusHint.ifBlank { "正在连接广海教务..." },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = shortChannelLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // ===== STATE 3: CONNECTED (Clean 2-Card Organic Hub: Sync Center + Single Official Website Entry!) =====
                        PortalSessionUiState.READY -> {
                            // Card 1: Core Sync Center (borderless 20dp surfaceContainerLowest matching SettingsCard!)
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // Lightweight channel pill + last sync timestamp
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable(enabled = !isSyncing) { togglePrimaryChannel() }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                                Text(
                                                    text = shortChannelLabel,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Icon(
                                                    imageVector = Icons.Rounded.SwapHoriz,
                                                    contentDescription = "切换通道",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }

                                        Text(
                                            text = if (hasFreshnessRecord) {
                                                "上次同步 $freshnessLabel"
                                            } else {
                                                "尚未同步"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // Current Semester Local Data Overview Strip (tapping jumps straight to target Tab/SubTab!)
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = settings.academicYearLabel.ifBlank { "当前学期数据" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                SyncOverviewMetricTile(
                                                    label = "课表",
                                                    value = "${courses.size} 条",
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { onSyncFinishedJumpSchedule() }
                                                )
                                                SyncOverviewMetricTile(
                                                    label = "成绩",
                                                    value = "${gradesCount} 门",
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { onSyncFinishedJumpAcademic(1) }
                                                )
                                                SyncOverviewMetricTile(
                                                    label = "考试",
                                                    value = "${examsCount} 场",
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { onSyncFinishedJumpAcademic(2) }
                                                )
                                            }
                                        }
                                    }

                                    // Smart Primary Action: Quick Refresh (with调课 diff!) once courses exist; Full Sync for brand-new users!
                                    if (courses.isNotEmpty()) {
                                        Button(
                                            onClick = { runQuickRefreshInWorkbench(activeChannel) },
                                            enabled = !isSyncing,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("刷新课表 · 检查调课", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FilledTonalButton(
                                                onClick = { startSyncFlow("all") },
                                                enabled = !isSyncing,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1.25f)
                                                    .height(42.dp)
                                            ) {
                                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text("一键全同步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }

                                            SingleSyncDropdownButton(
                                                expanded = showSingleSyncMenu,
                                                enabled = !isSyncing,
                                                modifier = Modifier.weight(0.9f),
                                                onToggle = { showSingleSyncMenu = it },
                                                onSelectMode = { mode ->
                                                    showSingleSyncMenu = false
                                                    startSyncFlow(mode)
                                                }
                                            )
                                        }
                                    } else {
                                        Button(
                                            onClick = { startSyncFlow("all") },
                                            enabled = !isSyncing,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("一键同步（课表 · 成绩 · 考试）", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FilledTonalButton(
                                                onClick = { runQuickRefreshInWorkbench(activeChannel) },
                                                enabled = !isSyncing,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1.2f)
                                                    .height(42.dp)
                                            ) {
                                                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(17.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("刷新课表", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }

                                            SingleSyncDropdownButton(
                                                expanded = showSingleSyncMenu,
                                                enabled = !isSyncing,
                                                modifier = Modifier.weight(0.95f),
                                                onToggle = { showSingleSyncMenu = it },
                                                onSelectMode = { mode ->
                                                    showSingleSyncMenu = false
                                                    startSyncFlow(mode)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // Card 2: THE ONLY Official Website Direct Entry (matches SettingsScreen WorkbenchDirectoryRow DNA!)
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        openFullBrowser("/xtgl/index_initMenu.html?jsdm=xs", "广海正方教务官网")
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Public,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "访问广海正方教务官网",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "教学评价、自主选课、培养方案等官网事务",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "仅在广海官方页面认证，本地不保存学号与密码",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }

        // Floating Sync Progress Pill (sync mode only — EmptyClassroomPane renders its own inline spinner!)
        // 任务由根级 scope 托管：切回教务页时局部进度文案可能已丢失，但 isSyncing 仍为 true，
        // 这里用兜底文案保证重新进入时仍能看到“正在同步”的明确反馈。
        if (isSyncing && activePortalMode == 0) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.inversePrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = syncStatusText ?: "正在同步，请稍候...",
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    // Diagnostic Dialog
    diagnosticDialogText?.let { info ->
        AlertDialog(
            onDismissRequest = { diagnosticDialogText = null },
            title = { Text("教务引擎诊断信息") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(info, style = MaterialTheme.typography.bodySmall)
                    TextButton(
                        onClick = {
                            diagnosticDialogText = null
                            showOffCampusGuide = true
                        },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = "被 WebVPN 拒绝 / 看不懂？点此「校外访问资格自查」›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        diagnosticDialogText = null
                        onOpenFeedback(nativeEngine.formatLastDiagnosticBrief() ?: "${activeChannel.label} / $sessionState")
                    }
                ) { Text("去反馈问题") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("haiyu_jw_diag", info))
                            onShowMessage("已复制脱敏诊断信息")
                        }
                    ) { Text("复制文本") }
                    TextButton(onClick = { diagnosticDialogText = null }) { Text("关闭") }
                }
            }
        )
    }

    // Off-Campus Access Qualification Guide Dialog（校外访问资格自查；全部文案来自 OffCampusAccessGuide）
    if (showOffCampusGuide) {
        OffCampusGuideDialog(
            hasLocalData = hasLocalData,
            networkStatus = OffCampusAccessGuide.networkStatusLabel(
                networkProbe.state,
                networkProbe.isOnWifi,
                NetworkChannelProbe.isCellularOnly(context)
            ),
            onDismiss = { showOffCampusGuide = false },
            onCopyPhone = {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(
                    android.content.ClipData.newPlainText("haiyu_webvpn_phone", OffCampusAccessGuide.SERVICE_PHONE)
                )
                onShowMessage("已复制服务电话 ${OffCampusAccessGuide.SERVICE_PHONE}（App 不会自动拨号）")
            },
            onOpenWebVpn = {
                showOffCampusGuide = false
                lastAuthResumeUrl = OffCampusAccessGuide.WEBVPN_CAS_LOGIN_URL
                if (sessionState == PortalSessionUiState.READY) {
                    // 已连接时不要把 activeChannel 直接切到 WEBVPN 却不校验（取消登录会留下假的“已连接”）。
                    // 走现有通道切换+强制校验；若 WebVPN 会话不可用，会落到未登录态并给出登录入口。
                    switchChannel(SyncChannel.WEBVPN)
                } else {
                    manualChannelSelected = true
                    openAuthSheet(
                        channel = SyncChannel.WEBVPN,
                        resumeUrl = OffCampusAccessGuide.WEBVPN_CAS_LOGIN_URL,
                        autoActionAfter = "all"
                    )
                }
            },
            onOpenWebVpnInBrowser = {
                val opened = AppUpdateManager.openUrlInBrowser(context, OffCampusAccessGuide.WEBVPN_CAS_LOGIN_URL)
                if (!opened) {
                    onShowMessage("未能打开系统浏览器，请手动访问 webvpn.gdou.edu.cn")
                }
            },
            onOpenShareCode = {
                showOffCampusGuide = false
                onOpenShareCode()
            },
            primaryActionLabel = if (sessionState == PortalSessionUiState.READY) "切换到校外 WebVPN" else "去 WebVPN 登录"
        )
    }

    // Term Picker Dialog
    val termOpts = termOptionsDialog
    if (termOpts != null) {
        var yearIdx by remember(termOpts) {
            mutableIntStateOf(termOpts.defaultYearIndex.coerceIn(0, (termOpts.yearOptions.size - 1).coerceAtLeast(0)))
        }
        var semIdx by remember(termOpts) {
            mutableIntStateOf(termOpts.defaultSemesterIndex.coerceIn(0, (termOpts.semesterOptions.size - 1).coerceAtLeast(0)))
        }
        AlertDialog(
            onDismissRequest = { termOptionsDialog = null },
            title = { Text("确认同步的学年与学期") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (termOpts.isFallback) {
                        Text(
                            text = "已自动推测当前学年学期，请核对：",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text("选择学年", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val maxRelevantYear = java.time.LocalDate.now().year
                        termOpts.yearOptions.forEachIndexed { idx, opt ->
                            val startYear = opt.value.toIntOrNull()
                            val isFarFuture = startYear != null && startYear > maxRelevantYear && idx != yearIdx
                            if (!isFarFuture) {
                                val selected = yearIdx == idx
                                FilterChip(
                                    selected = selected,
                                    onClick = { yearIdx = idx },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    label = { Text(opt.text, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) }
                                )
                            }
                        }
                    }
                    Text("选择学期", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        termOpts.semesterOptions.forEachIndexed { idx, opt ->
                            val selected = semIdx == idx
                            FilterChip(
                                selected = selected,
                                onClick = { semIdx = idx },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                } else null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                label = { Text(opt.text, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val yOpt = termOpts.yearOptions.getOrNull(yearIdx)
                        val sOpt = termOpts.semesterOptions.getOrNull(semIdx)
                        termOptionsDialog = null
                        if (yOpt != null && sOpt != null) {
                            val label = "${yOpt.text} ${sOpt.text}"
                            launchHostSync syncBlock@{
                                syncStatusText = "正在同步 $label 数据..."
                                val outcome = nativeEngine.syncModules(
                                    channel = activeChannel,
                                    mode = pendingSyncMode,
                                    academicYear = yOpt.value,
                                    semesterCode = sOpt.value,
                                    termLabel = label,
                                    onProgress = { msg -> syncStatusText = msg }
                                )
                                syncStatusText = null

                                // 引擎即使带回部分成功分页，只要登录态已过期，也必须先走续期提示，
                                // 不能把半套数据当成功展示或静默丢弃登录提示。
                                val expired = outcome.authExpired
                                if (expired != null) {
                                    sessionState = PortalSessionUiState.NEEDS_AUTH
                                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(expired.isWebVpnDenied, expired.resumeUrl)
                                    sessionStatusHint = if (expired.isWebVpnDenied) {
                                        OffCampusAccessGuide.DENIED_REASON
                                    } else {
                                        "登录状态已过期，请重新验证后继续同步"
                                    }
                                    recordWebVpnDenied(expired.isWebVpnDenied)
                                    if (isScreenActive && !expired.isWebVpnDenied) {
                                        openAuthSheet(
                                            channel = activeChannel,
                                            resumeUrl = expired.resumeUrl,
                                            isMfa = expired.isMfa,
                                            autoActionAfter = pendingSyncMode
                                        )
                                    } else {
                                        onShowMessage(
                                            if (expired.isWebVpnDenied) OffCampusAccessGuide.DENIED_SHORT_REASON
                                            else "登录状态已过期，请回教务页重新验证后重试"
                                        )
                                    }
                                    return@syncBlock
                                }

                                (outcome.coursesResult as? NativeCallResult.Success)?.data?.let { c ->
                                    onCoursesSynced(
                                        c.courses,
                                        c.startDate,
                                        c.totalWeeks,
                                        label,
                                        yOpt.value,
                                        sOpt.value,
                                        c.detectedCampusId,
                                        c.practiceCourses
                                    )
                                }
                                (outcome.gradesResult as? NativeCallResult.Success)?.data?.let { g ->
                                    onGradesSynced(g.grades, g.levelExams)
                                }
                                (outcome.examsResult as? NativeCallResult.Success)?.data?.let { ex ->
                                    onExamsSynced(ex)
                                }
                                if (outcome.evalInterceptMessage != null) {
                                    evalInterceptBanner = outcome.evalInterceptMessage
                                }
                                if (outcome.summaryText.isNotBlank()) {
                                    extractGradeSkipReason(outcome.summaryText)?.let { onGradeSkipReasonChanged(it) }
                                    syncSuccessSummary = outcome.summaryText
                                    if (!isScreenActive) onShowMessage("同步完成，数据已离线保存")
                                } else {
                                    onShowMessage(outcome.errorText ?: "同步未获取到有效数据")
                                }
                            }
                        }
                    }
                ) { Text("开始同步") }
            },
            dismissButton = {
                TextButton(onClick = { termOptionsDialog = null }) { Text("取消") }
            }
        )
    }

    // Sync Completion Summary Dialog (ONLY AlertDialog, ZERO overlapping Snackbar!)
    if (syncSuccessSummary != null) {
        val rawBody = syncSuccessSummary!!.removePrefix("同步完成：").trim()
        val bulletLines = rawBody.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
        val confirmLabel = when (pendingSyncMode) {
            "grades" -> "查看成绩"
            "exams" -> "查看考试"
            else -> "查看课表"
        }
        AlertDialog(
            onDismissRequest = { syncSuccessSummary = null },
            title = { Text("数据已离线保存") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    bulletLines.forEach { line ->
                        val isSkipped = line.contains("跳过") || line.contains("未获取")
                        Text(
                            text = (if (isSkipped) "• " else "✓ ") + line,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSkipped) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "已自动应用「${settings.campus.label}」作息规则并刷新桌面小组件。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        syncSuccessSummary = null
                        when (pendingSyncMode) {
                            "grades" -> onSyncFinishedJumpAcademic(1)
                            "exams" -> onSyncFinishedJumpAcademic(2)
                            else -> onSyncFinishedJumpSchedule()
                        }
                    }
                ) { Text(confirmLabel) }
            },
            dismissButton = {
                TextButton(onClick = { syncSuccessSummary = null }) { Text("留在此页") }
            }
        )
    }
}

@Composable
private fun SyncOverviewMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

/**
 * 单调递增的请求代次（纯 Kotlin，便于 JVM 单测）：
 * 只有持有最新 token 的协程可以回写状态；[invalidate] 用于关闭弹层/退出时使在途响应作废。
 */
internal class UiRequestGate {
    private var generation = 0

    fun current(): Int = generation

    fun next(): Int {
        generation += 1
        return generation
    }

    fun isCurrent(token: Int): Boolean = token == generation

    fun invalidate() {
        generation += 1
    }
}

@Composable
private fun SingleSyncDropdownButton(
    expanded: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (Boolean) -> Unit,
    onSelectMode: (String) -> Unit
) {
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { onToggle(true) },
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
        ) {
            Text("单项", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Spacer(modifier = Modifier.width(2.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onToggle(false) }
        ) {
            DropdownMenuItem(
                text = { Text("指定学期同步课表") },
                leadingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
                onClick = { onSelectMode("courses") }
            )
            DropdownMenuItem(
                text = { Text("仅同步成绩与 GPA") },
                leadingIcon = { Icon(Icons.Rounded.Assessment, contentDescription = null) },
                onClick = { onSelectMode("grades") }
            )
            DropdownMenuItem(
                text = { Text("仅同步考试时间与考场") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.EventNote, contentDescription = null) },
                onClick = { onSelectMode("exams") }
            )
        }
    }
}
