package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import io.github.rex25415.haiyu.schedule.sync.GdouSyncCourseParsing
import io.github.rex25415.haiyu.schedule.sync.GdouSyncScript
import io.github.rex25415.haiyu.schedule.sync.NativeCallResult
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.sync.PortalChannelSelection
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import io.github.rex25415.haiyu.schedule.sync.SessionCheckResult
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.sync.TermOptionsPayload
import io.github.rex25415.haiyu.schedule.sync.formatSyncFreshness
import io.github.rex25415.haiyu.schedule.sync.hasSyncFreshnessRecord
import io.github.rex25415.haiyu.schedule.ui.components.EmptyClassroomPane
import io.github.rex25415.haiyu.schedule.ui.components.EmptyRoomLaunchRequest
import io.github.rex25415.haiyu.schedule.ui.components.OffCampusGuideDialog
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetMode
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetRequest
import io.github.rex25415.haiyu.schedule.ui.components.pendingEmptyRoomRetryNonce
import io.github.rex25415.haiyu.schedule.ui.ChannelIntent
import io.github.rex25415.haiyu.schedule.ui.HaiyuLogoutConfirmDialog
import io.github.rex25415.haiyu.schedule.ui.SyncCompletionResult
import io.github.rex25415.haiyu.schedule.ui.channelWriteBackPolicy
import io.github.rex25415.haiyu.schedule.ui.syncCompletedMessage
import io.github.rex25415.haiyu.schedule.ui.syncCompletionFooter
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSlidingTabRow
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        onDismissed: (wasFullBrowser: Boolean, webVpnDenied: Boolean) -> Unit
    ) -> Unit,
    /**
     * F1：探针自动降级 / 自动恢复改走通道时，关闭此前自动打开的认证弹层。
     * 只关闭弹层本身，不调用其 onDismissed（避免把自动改道误记为 WebVPN 被拒）；默认空实现兼容预览/测试。
     */
    onCancelAuthSheet: () -> Unit = {},
    onLoginStateChanged: (Boolean) -> Unit,
    onUpdateChannelPrefs: (preferOffCampus: Boolean, preferDesktopUa: Boolean, preferLegacyWfw: Boolean) -> Unit,
    onToggleFavoriteBuilding: (GdouCampus, String) -> Unit = { _, _ -> },
    onToggleFavoriteClassroom: (GdouCampus, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onCoursesSynced: (List<CourseItem>, String?, Int, String, String, String, String, List<PracticeCourseItem>) -> GdouCampus?,
    onGradesSynced: (List<GradeItem>, List<LevelExamItem>, Boolean) -> String?,
    onExamsSynced: (List<ExamItem>) -> Unit,
    onGradeSkipReasonChanged: (String?) -> Unit = {},
    /** 根层暂存的同步结果摘要：切走教务 Tab 后完成的长同步回来仍可弹出同一套结果对话框。 */
    pendingSyncCompletion: SyncCompletionResult? = null,
    onPendingSyncCompletionChanged: (SyncCompletionResult?) -> Unit = {},
    /** 退出当前教务账号时同时取消根层在途同步（避免退出后旧同步继续收尾并提示取消/写结果）。 */
    onCancelHostSync: () -> Unit = {},
    onShowMessage: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenCampusServices: () -> Unit = {},
    onOpenShareCode: () -> Unit = {},
    onOpenShareApp: (() -> Unit)? = null,
    onOpenFeedback: (String?) -> Unit = {},
    onSyncFinishedJumpSchedule: () -> Unit,
    onSyncFinishedJumpAcademic: (Int) -> Unit = {},
    emptyRoomLaunchRequest: EmptyRoomLaunchRequest? = null,
    onConsumeEmptyRoomLaunchRequest: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // L7：首帧选路读取新鲜探针（45s 内且同网络指纹），由纯函数裁决：
    // 探针确认校园网可直连时绝不因默认 preferOffCampusChannel / 空缓存先选 WebVPN。
    val entryFreshProbe = remember {
        NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
    }
    // 手动选过通道（含切到校外 WebVPN）在同一 Tab 返回/重建后仍保留；自动降级/被拒不算手动选择。
    var manualChannelSelected by rememberSaveable { mutableStateOf(false) }
    // F1：autoStart 首帧若既无新鲜探针也未手选，先等一次真实探针再决定通道/是否校验；
    // 由下方 probe LaunchedEffect 完成后把同一结果交给初始等待方统一选路，避免重复校验。
    var initialAutoStartAwaitingProbe by remember {
        mutableStateOf(
            PortalChannelSelection.shouldAwaitProbeBeforeAutoStart(
                autoStartSyncOnEnter = autoStartSyncOnEnter,
                hasFreshProbe = entryFreshProbe != null,
                manualChannelSelected = manualChannelSelected,
                externalAuthTriggerNonce = externalAuthTrigger.nonce
            )
        )
    }
    val entryProbeGate = remember { CompletableDeferred<NetworkProbeResult>() }
    var activeChannel by remember {
        mutableStateOf(
            PortalChannelSelection.resolveInitialChannel(
                lastReadyChannel = nativeEngine.lastReadyChannel,
                preferOffCampusChannel = settings.preferOffCampusChannel,
                freshProbeState = entryFreshProbe?.state,
                cellularOnly = NetworkChannelProbe.isCellularOnly(context),
                // 手动选校外时 pref 被写为 true；手动选校园网时 pref 为 false，故两者同时成立才算手动校外。
                manualOffCampusSelected = manualChannelSelected && settings.preferOffCampusChannel
            )
        )
    }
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
            entryFreshProbe
                ?: NetworkProbeResult(state = CampusNetworkState.PROBING, isOnWifi = false)
        )
    }
    var probeTrigger by remember { mutableIntStateOf(0) }

    var syncStatusText by remember { mutableStateOf<String?>(null) }
    var pendingSyncMode by remember { mutableStateOf("all") }
    var pendingAutoActionAfterAuth by remember { mutableStateOf<String?>(null) } // "quick" | "all" | "courses" | "exams" | "empty_room" | null
    var returnScheduleAfterQuickRefresh by remember { mutableStateOf(false) }
    var termOptionsDialog by remember { mutableStateOf<TermOptionsPayload?>(null) }
    var evalInterceptBanner by remember { mutableStateOf<String?>(null) }
    var showSingleSyncMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var diagnosticDialogText by remember { mutableStateOf<String?>(null) }
    var showOffCampusGuide by rememberSaveable { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    // U4：离线新鲜度只在 RESUMED 期间每 60s 刷新（退后台 / 锁屏自动暂停，不留后台计时器），
    // 每次回到前台立即校准一次，避免回前台后最多 60s 仍显示退后台前的“刚刚 / N 分钟前”。
    val lifecycleOwner = LocalLifecycleOwner.current
    var freshnessNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            freshnessNowMs = System.currentTimeMillis()
            while (true) {
                delay(60_000L)
                freshnessNowMs = System.currentTimeMillis()
            }
        }
    }

    // Empty Classroom state
    var emptyClassroomResults by remember { mutableStateOf<List<EmptyClassroomItem>?>(null) }
    var emptyClassroomSummary by remember { mutableStateOf("") }
    // 首查/刷新失败时保留原因，提供给空教室面板做持久内联错误态；新查询开始时清空。
    var emptyClassroomQueryError by remember { mutableStateOf<String?>(null) }
    // 该错误是否来自登录态过期（AuthExpired）：重新认证成功（Ready）后必须清掉，避免继续显示「请先完成教务登录」。
    var emptyClassroomAuthExpired by remember { mutableStateOf(false) }
    // F4：重新认证成功后递增，通知空教室面板按当前相同的查询条件续查一次（仅在面板已登录且无查询在途时生效）。
    var emptyRoomRetryNonce by remember { mutableIntStateOf(0) }
    // 已被某次查询承接的续查代次：只把「尚未承接」的请求传给面板，避免面板重进时重复查询。
    var emptyRoomRetryConsumedNonce by remember { mutableIntStateOf(0) }
    var inspectedClassroom by remember { mutableStateOf<ClassroomDaySchedule?>(null) }
    var isInspectingRoom by remember { mutableStateOf(false) }
    var isQueryingEmptyRooms by remember { mutableStateOf(false) }
    var isScreenActive by remember { mutableStateOf(true) }

    val emptyQueryGate = remember { UiRequestGate() }
    val inspectRoomGate = remember { UiRequestGate() }
    val verifyGate = remember { UiRequestGate() }
    // 通道意图代次使用进程级 ChannelIntent（见 HaiyuAppSync.kt）：host scope 的长同步可跨 Tab 存活，
    // 门户组合重建（remember 重置）后，新通道意图仍必须能作废旧任务。
    var emptyQueryJob by remember { mutableStateOf<Job?>(null) }
    var inspectRoomJob by remember { mutableStateOf<Job?>(null) }
    var verifyJob by remember { mutableStateOf<Job?>(null) }

    val isLoggedIntoJw = sessionState == PortalSessionUiState.READY
    val hasLocalData = courses.isNotEmpty() || gradesCount > 0 || examsCount > 0
    val hasFreshnessRecord = hasSyncFreshnessRecord(settings.lastSyncEpochMs, settings.lastSyncTime)
    val freshnessLabel = formatSyncFreshness(settings.lastSyncEpochMs, settings.lastSyncTime, freshnessNowMs)

    LaunchedEffect(isLoggedIntoJw) { onLoginStateChanged(isLoggedIntoJw) }
    // C3：把手选状态同步到进程内共享对象，供首页快刷（HaiyuAppSync）读取；不写盘、不新增持久字段。
    LaunchedEffect(manualChannelSelected, settings.preferOffCampusChannel) {
        PortalChannelSelection.updateManualSelection(manualChannelSelected, settings.preferOffCampusChannel)
    }
    DisposableEffect(Unit) {
        onDispose { isScreenActive = false }
    }

    fun extractGradeSkipReason(summary: String): String? {
        return Regex("成绩跳过\\(([^)]+)\\)").find(summary)?.groupValues?.getOrNull(1)?.trim()
    }

    fun openDiagnosticDialog() {
        diagnosticDialogText = OffCampusAccessGuide.buildDiagnosticText(
            channelLabel = OffCampusAccessGuide.shortChannelLabel(activeChannel),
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
        // P2：目标通道变更会推进通道意图并作废在途 verify；必须先记下当时是否处于「连接中」，
        // 用户随后直接关闭认证弹层（未登录、未拒绝）时据此为保留通道补校验，避免永久停在 CHECKING。
        val wasChecking = sessionState == PortalSessionUiState.CHECKING
        val intentAdvanced = channel != activeChannel
        if (intentAdvanced) {
            // 目标通道与当前通道不同：这是一次新的通道意图，作废此前在途任务的通道写回权。
            ChannelIntent.next()
        }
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
                // F3：旧持久化 preferLegacyWfw=true 不再驱动 WebSheet（WFW 自动回退默认关闭，仅保留实验入口）。
                preferLegacyWfw = false
            ),
            { authedChannel ->
                // 认证完成确认了新通道意图：作废认证期间可能仍在途的旧任务。
                ChannelIntent.next()
                activeChannel = authedChannel
                isPostAuthConnecting = true
                sessionState = PortalSessionUiState.CHECKING
                sessionStatusHint = "正在建立教务连接..."
                verifySessionNow(authedChannel, true, true, false, "正在建立教务连接...")
            },
            { _, webVpnDenied ->
                pendingAutoActionAfterAuth = null
                returnScheduleAfterQuickRefresh = false
                // 认证弹层被关闭时保留明确的 WebVPN 拒绝结果：父页继续展示资格说明、
                // 分享码与自查入口；不要因为用户点了 X/返回就退回普通未登录页。
                if (webVpnDenied && activeChannel == SyncChannel.WEBVPN) {
                    recordWebVpnDenied(true)
                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(true, lastAuthResumeUrl)
                    sessionState = PortalSessionUiState.NEEDS_AUTH
                    sessionStatusHint = OffCampusAccessGuide.DENIED_SHORT_REASON
                    onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
                }
                // P2：本次打开曾换通道并把旧 verify 作废，而用户直接关闭认证层（未登录/未拒绝）→
                // 旧 verify 收尾被代次门控丢弃，必须为当前通道补一次非强制校验；不打开新认证层、不覆盖拒绝态。
                if (shouldRecheckAfterAuthSheetCancel(
                        webVpnDenied = webVpnDenied,
                        channelIntentAdvanced = intentAdvanced,
                        wasChecking = wasChecking,
                        sessionStateStillChecking = sessionState == PortalSessionUiState.CHECKING
                    )
                ) {
                    verifySessionNow(activeChannel, false, false, false, "正在重新校验连接...")
                }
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
                preferLegacyWfw = false
            ),
            {},
            { wasFullBrowser, _ ->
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
        val intentToken = ChannelIntent.current()
        val previousCoursesSnapshot = courses
        launchHostSync {
            if (!ChannelIntent.isCurrent(intentToken)) return@launchHostSync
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
            val writeBack = channelWriteBackPolicy(intentToken)
            when (outcome) {
                is QuickRefreshNativeOutcome.Success -> {
                    if (writeBack.applyChannelState) {
                        activeChannel = outcome.channel
                        if (outcome.channel == SyncChannel.WEBVPN && (!settings.preferOffCampusChannel || settings.preferLegacyWfw)) {
                            if (writeBack.applyPreferences) {
                                onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                            }
                        }
                        sessionState = PortalSessionUiState.READY
                        evalInterceptBanner = null
                    }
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
                    // 旧通道的「需要登录」不得覆盖用户刚选的通道，也不得用旧通道拉起认证层；交由新意图的校验收敛。
                    if (!writeBack.allowAuthSheet) {
                        returnScheduleAfterQuickRefresh = false
                        return@launchHostSync
                    }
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
                    if (writeBack.applyChannelState && outcome.isEvalIntercept) evalInterceptBanner = outcome.message
                    onShowMessage(outcome.message)
                }
            }
        }
    }

    fun startSyncFlow(mode: String) {
        if (isSyncing) return
        val intentToken = ChannelIntent.current()
        val flowChannel = activeChannel
        pendingSyncMode = mode
        launchHostSync syncBlock@{
            if (!ChannelIntent.isCurrent(intentToken)) return@syncBlock
            if (mode == "grades") {
                syncStatusText = "正在同步历史成绩与绩点..."
                val res = nativeEngine.syncModules(flowChannel, "grades", "", "", "") { syncStatusText = it }
                syncStatusText = null
                val writeBack = channelWriteBackPolicy(intentToken)
                if (res.authExpired != null) {
                    if (!writeBack.allowAuthSheet) return@syncBlock
                    val expired = res.authExpired
                    sessionState = PortalSessionUiState.NEEDS_AUTH
                    recordWebVpnDenied(expired.isWebVpnDenied)
                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(expired.isWebVpnDenied, expired.resumeUrl)
                    sessionStatusHint = OffCampusAccessGuide.deniedReason(
                        "登录状态已过期，请重新验证后继续同步", expired.isWebVpnDenied
                    )
                    if (isScreenActive && !expired.isWebVpnDenied) {
                        openAuthSheet(flowChannel, expired.resumeUrl, isMfa = expired.isMfa)
                    } else {
                        onShowMessage(
                            if (expired.isWebVpnDenied) OffCampusAccessGuide.DENIED_SHORT_REASON
                            else "登录状态已过期，请回教务页重新验证后重试"
                        )
                    }
                    return@syncBlock
                }
                // P3（Critic A #2）：旧通道意图的成绩同步不得把评教拦截横幅写进新意图的页面 UI；
                // 数据落库、结果弹窗与提示不受此门控（与学期确认/首页快刷同构）。
                if (writeBack.applyChannelState && res.evalInterceptMessage != null) {
                    evalInterceptBanner = res.evalInterceptMessage
                }
                val gOk = res.gradesResult as? NativeCallResult.Success
                if (gOk != null) {
                    val gradeDigest = onGradesSynced(
                        gOk.data.grades,
                        gOk.data.levelExams,
                        gOk.data.levelExamsAuthoritative
                    )
                    extractGradeSkipReason(res.summaryText)?.let { onGradeSkipReasonChanged(it) }
                    // 活跃：结果交给根层状态弹出完整结果对话框（含成绩变化）；非活跃：完整摘要 + 成绩变化摘要 toast。
                    syncCompletedMessage(res.summaryText, gradeDigest, isScreenActive)?.let(onShowMessage)
                    onPendingSyncCompletionChanged(
                        SyncCompletionResult(
                            summaryText = res.summaryText,
                            gradeDigest = gradeDigest,
                            mode = mode,
                            coursesApplied = false
                        )
                    )
                } else {
                    onShowMessage(res.errorText ?: "成绩同步失败")
                }
                return@syncBlock
            }

            syncStatusText = "正在读取学年学期..."
            when (val opts = nativeEngine.fetchAcademicOptions(flowChannel)) {
                is NativeCallResult.Success -> {
                    syncStatusText = null
                    if (!channelWriteBackPolicy(intentToken).applyChannelState) return@syncBlock
                    sessionState = PortalSessionUiState.READY
                    if (isScreenActive) {
                        termOptionsDialog = opts.data
                    } else {
                        onShowMessage("已读取学年学期；请切回教务页重新发起指定学期同步")
                    }
                }
                is NativeCallResult.AuthExpired -> {
                    if (!channelWriteBackPolicy(intentToken).allowAuthSheet) {
                        syncStatusText = null
                        return@syncBlock
                    }
                    syncStatusText = null
                    sessionState = PortalSessionUiState.NEEDS_AUTH
                    recordWebVpnDenied(opts.isWebVpnDenied)
                    lastAuthResumeUrl = OffCampusAccessGuide.resumeUrlFor(opts.isWebVpnDenied, opts.resumeUrl)
                    sessionStatusHint = OffCampusAccessGuide.deniedReason(opts.message, opts.isWebVpnDenied)
                    if (isScreenActive && !opts.isWebVpnDenied) {
                        openAuthSheet(flowChannel, opts.resumeUrl, isMfa = opts.isMfa, autoActionAfter = mode)
                    } else {
                        onShowMessage(
                            if (opts.isWebVpnDenied) OffCampusAccessGuide.DENIED_SHORT_REASON
                            else "登录状态已过期，请回教务页重新验证后重试"
                        )
                    }
                }
                is NativeCallResult.EvalIntercept -> {
                    syncStatusText = null
                    // 同一原则：仅仍持有当前通道意图的任务可写页面横幅；提示照常给出。
                    if (channelWriteBackPolicy(intentToken).applyChannelState) {
                        evalInterceptBanner = opts.message
                    }
                    onShowMessage(opts.message)
                }
                is NativeCallResult.Failure -> {
                    syncStatusText = null
                    // 旧意图的失败不得再触发探测/自动改道（探测 effect 的 transition 会改通道）；仅当前意图才触发。
                    if (opts.isNetworkError && flowChannel == SyncChannel.ON_CAMPUS &&
                        channelWriteBackPolicy(intentToken).applyChannelState
                    ) {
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
        // 通道意图代次：收尾时若用户已切换通道/重新探测/完成认证，旧校验不得回写通道、Session 或弹认证层。
        val verifyIntent = ChannelIntent.current()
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
                if (!channelWriteBackPolicy(verifyIntent).applyChannelState) return@launch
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
                        // Q1：空教室查询曾因登录态过期失败并引导重新认证 —— 现在已登录成功，
                        // 旧的「请先完成教务登录…」错误已失真，必须清掉，避免空态继续展示旧原因。
                        if (emptyClassroomAuthExpired) {
                            emptyClassroomQueryError = null
                            emptyClassroomAuthExpired = false
                        }
                        if (autoTriggerAction) {
                            val pending = pendingAutoActionAfterAuth
                            pendingAutoActionAfterAuth = null
                            when (pending) {
                                "quick" -> runQuickRefreshInWorkbench(result.channel)
                                "empty_room" -> {
                                    activePortalMode = 1
                                    emptyClassroomQueryError = null
                                    emptyClassroomAuthExpired = false
                                    // F4：此前因登录过期失败的空教室查询必须真正续作，而不是只清错误状态让用户看空态。
                                    emptyRoomRetryNonce++
                                }
                                "all", "courses", "exams" -> startSyncFlow(pending)
                                else -> startSyncFlow("all")
                            }
                        } else {
                            // Silently warm academic year/semester picker in background -> 0ms instant open on tap!
                            scope.launch { nativeEngine.prefetchAcademicOptionsQuietly(result.channel) }
                        }
                    }
                    is SessionCheckResult.NeedsAuth -> {
                        // CookieManager 读取属于系统/磁盘查询，不能放在主线程；
                        // 仅当后续分支确实需要判断票 Cookie 时才切到 IO 读取。
                        val hasWebVpnTicketWithoutTgc = if (
                            autoTriggerAction &&
                            result.channel == SyncChannel.WEBVPN
                        ) {
                            withContext(Dispatchers.IO) {
                                nativeEngine.hasWebVpnTicketCookie() && !nativeEngine.hasDirectCasTgc()
                            }
                        } else {
                            false
                        }
                        if (!verifyGate.isCurrent(verifyToken)) return@launch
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
                                    (result.channel == SyncChannel.WEBVPN && hasWebVpnTicketWithoutTgc)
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
            // 外部认证触发（首页快刷发现需登录）代表一次新的通道意图：作废门户内旧的在途校验/同步写回。
            ChannelIntent.next()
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
                if (initialAutoStartAwaitingProbe) {
                    // F1：未知探针 + autoStart 时先等共享的真实探针结果，再按结果重算 activeChannel / 续登地址，
                    // 避免校外 Wi-Fi 首帧先按 ON_CAMPUS 打开校园网认证层。手选 / 普通入口不走此等待。
                    val probe = entryProbeGate.await()
                    if (!manualChannelSelected) {
                        val resolved = PortalChannelSelection.resolveInitialChannel(
                            lastReadyChannel = nativeEngine.lastReadyChannel,
                            preferOffCampusChannel = settings.preferOffCampusChannel,
                            freshProbeState = probe.state,
                            cellularOnly = NetworkChannelProbe.isCellularOnly(context),
                            manualOffCampusSelected = false
                        )
                        if (resolved != activeChannel) {
                            val wasOffCampus = activeChannel.isOffCampus
                            activeChannel = resolved
                            lastAuthResumeUrl = resolved.authStartUrl()
                            if (resolved == SyncChannel.ON_CAMPUS) {
                                lastWebVpnDenied = false
                                onUpdateChannelPrefs(false, settings.preferDesktopUa, false)
                            } else if (!wasOffCampus) {
                                onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                            }
                        }
                    }
                }
                verifySessionNow(activeChannel, false, true, true, "正在连接广海教务...")
            } else {
                verifySessionNow(activeChannel, false, false, false, "正在连接广海教务...")
            }
        }
    }

    // Lightweight background network probe (invalidates instantly when Wi-Fi / Cellular / VPN changes)
    LaunchedEffect(probeTrigger) {
        val probeIntent = ChannelIntent.current()
        val probe = NetworkChannelProbe.probeCached(
            context = context,
            maxAgeMs = 45_000L,
            forceRefresh = probeTrigger > 0
        )
        // F1：把同一探针结果交给首帧 autoStart 等待方；若本轮由它统一重算通道并校验，这里不再重复改道/校验。
        entryProbeGate.complete(probe)
        if (initialAutoStartAwaitingProbe) {
            initialAutoStartAwaitingProbe = false
            if (ChannelIntent.isCurrent(probeIntent)) {
                networkProbe = probe
            }
            return@LaunchedEffect
        }
        // 用户在探测期间手动选过通道时，旧的自动降级/恢复结果不得覆盖网络探针展示或改通道与发起校验（B-10）。
        if (!ChannelIntent.isCurrent(probeIntent)) return@LaunchedEffect
        networkProbe = probe
        val transition = PortalChannelSelection.onProbeResult(
            probeState = probe.state,
            activeChannel = activeChannel,
            manualChannelSelected = manualChannelSelected,
            sessionReady = sessionState == PortalSessionUiState.READY,
            lastWebVpnDenied = lastWebVpnDenied
        )
        if (transition != null) {
            // 自动降级/自动恢复都会改变通道：声明新意图，作废此前在途任务（含首页快刷）的通道写回权。
            ChannelIntent.next()
            // C4：自动降级 / 自动恢复都不是用户手选，必须复位手选标记（并同步共享状态），
            // 否则回校园网后会被陈旧 manual=true 永久挡住自动恢复。
            manualChannelSelected = false
            PortalChannelSelection.updateManualSelection(false, settings.preferOffCampusChannel)
            // L9：自动恢复时清理拒绝状态与偏好。
            if (transition.clearWebVpnDenied) lastWebVpnDenied = false
            activeChannel = transition.nextChannel
            lastAuthResumeUrl = transition.nextChannel.authStartUrl()
            // F1：此前若已自动打开认证弹层（旧通道），自动改道时关闭它；不调用 onDismissed，避免误记 WebVPN 被拒。
            onCancelAuthSheet()
            pendingAutoActionAfterAuth = null
            onUpdateChannelPrefs(transition.nextChannel.isOffCampus, settings.preferDesktopUa, false)
            verifySessionNow(
                transition.nextChannel,
                true,
                false,
                false,
                if (transition.nextChannel == SyncChannel.ON_CAMPUS) "正在连接校园网教务..." else "正在连接校外通道..."
            )
        }
    }

    fun switchChannel(target: SyncChannel, persistChoice: Boolean = true) {
        val intentToken = ChannelIntent.next()
        if (target == SyncChannel.ON_CAMPUS) {
            scope.launch {
                val probe = NetworkChannelProbe.probeCached(context, forceRefresh = true)
                if (!ChannelIntent.isCurrent(intentToken)) return@launch
                networkProbe = probe
                when (probe.state) {
                    CampusNetworkState.OFF_CAMPUS_ONLY -> {
                        manualChannelSelected = false
                        activeChannel = SyncChannel.WEBVPN
                        if (persistChoice) {
                            onUpdateChannelPrefs(true, settings.preferDesktopUa, false)
                        }
                        onShowMessage("当前未接入校园网（仍为校外网络），已为你保留「校外 WebVPN」通道")
                        // 本次切换已作废旧代次的在途 verify；若当时正显示「连接中」，必须为保留的通道补一次校验，避免永久卡在连接中。
                        if (sessionState == PortalSessionUiState.CHECKING) {
                            verifySessionNow(SyncChannel.WEBVPN, false, false, false, "正在连接校外通道...")
                        }
                    }
                    CampusNetworkState.OFFLINE_OR_BLOCKED, CampusNetworkState.PROBING -> {
                        onShowMessage("当前暂未连通校园网，请检查 Wi-Fi 或网络状态")
                        // 同上：通道未变但旧代次的在途 verify 已失效，连接中状态必须重新校验收敛。
                        if (sessionState == PortalSessionUiState.CHECKING) {
                            verifySessionNow(activeChannel, false, false, false, "正在重新校验连接...")
                        }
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

    val shortChannelLabel = OffCampusAccessGuide.shortChannelLabel(activeChannel)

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
            // Coastal Editorial masthead：潮汐线 + 字标眉题，serif 刊名；连接状态改为 10dp 纸标签 + 小圆点。
            // 页头与页面共用纸底（无 tonal 抬升），仅在分段切换条下方留一条发丝线收口。
            Surface(
                color = MaterialTheme.colorScheme.background,
                tonalElevation = 0.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = HaiyuEditorial.PageHorizontal, end = 8.dp, top = HaiyuEditorial.PageTop + 6.dp)
                            .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                HaiyuTideMark(
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(9.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    alpha = 0.9f,
                                    strokeWidth = 1.1.dp
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "海屿空间 · 教务",
                                    style = HaiyuEditorial.Wordmark,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "教务中心",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                val badgeLabel: String
                                val statusDot: Color
                                val statusTextColor: Color
                                when (sessionState) {
                                    PortalSessionUiState.READY -> {
                                        badgeLabel = "已连接"
                                        statusDot = MaterialTheme.colorScheme.primary
                                        statusTextColor = MaterialTheme.colorScheme.primary
                                    }
                                    PortalSessionUiState.CHECKING -> {
                                        badgeLabel = "连接中"
                                        statusDot = MaterialTheme.colorScheme.onSurfaceVariant
                                        statusTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    PortalSessionUiState.NETWORK_ERROR -> {
                                        badgeLabel = "未连通"
                                        statusDot = MaterialTheme.colorScheme.error
                                        statusTextColor = MaterialTheme.colorScheme.error
                                    }
                                    PortalSessionUiState.NEEDS_AUTH -> {
                                        badgeLabel = "未登录"
                                        statusDot = MaterialTheme.colorScheme.onSurfaceVariant
                                        statusTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                    border = BorderStroke(
                                        HaiyuEditorial.Hairline,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f)
                                    ),
                                    modifier = Modifier.clearAndSetSemantics {
                                        contentDescription = "教务连接状态：$badgeLabel"
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val reducedMotion = LocalReducedMotion.current
                                        val dotAlpha = if (sessionState == PortalSessionUiState.CHECKING && !reducedMotion) {
                                            val pulseTransition = rememberInfiniteTransition(label = "portalStatusDotPulse")
                                            val animated by pulseTransition.animateFloat(
                                                initialValue = 0.35f,
                                                targetValue = 1f,
                                                animationSpec = infiniteRepeatable(
                                                    animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                                                    repeatMode = RepeatMode.Reverse
                                                ),
                                                label = "portalStatusDotAlpha"
                                            )
                                            animated
                                        } else {
                                            1f
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .alpha(dotAlpha)
                                                .clip(CircleShape)
                                                .background(statusDot)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = badgeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = statusTextColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(48.dp)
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
                                        // 手动重新探测即声明新的通道意图：作废此前在途校验/同步的通道写回权。
                                        ChannelIntent.next()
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
                                if (onOpenShareApp != null) {
                                    DropdownMenuItem(
                                        text = { Text("分享海屿空间给同学") },
                                        leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onOpenShareApp()
                                        }
                                    )
                                }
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
                                        // 先走共用二次确认；确认后才真正清理登录态，取消无副作用。
                                        showLogoutConfirm = true
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // 与学业中心共享 Wave 1 滑动分段控件 EditorialSlidingTabRow。
                    EditorialSlidingTabRow(
                        tabs = listOf("教务同步", "查空教室"),
                        selectedIndex = activePortalMode,
                        onSelect = { activePortalMode = it },
                        modifier = Modifier.padding(horizontal = HaiyuEditorial.PageHorizontal)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            val portalReducedMotion = LocalReducedMotion.current
            val portalSlidePx = with(LocalDensity.current) { 16.dp.roundToPx() }
            AnimatedContent(
                targetState = activePortalMode,
                transitionSpec = {
                    if (portalReducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val dir = if (targetState > initialState) 1 else -1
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
                        ) { dir * portalSlidePx }) togetherWith
                            (fadeOut(
                                animationSpec = tween(
                                    durationMillis = HaiyuMotion.DurationQuick,
                                    easing = HaiyuMotion.TideExit
                                )
                            ) + slideOutHorizontally(
                                animationSpec = tween(
                                    durationMillis = HaiyuMotion.DurationQuick,
                                    easing = HaiyuMotion.TideExit
                                )
                            ) { -dir * (portalSlidePx / 2) })
                    }
                },
                label = "portalModeSwitch"
            ) { mode ->
            if (mode == 1) {
                // 100% Native HTTP Empty Classroom Finder (ZERO WebView!)
                EmptyClassroomPane(
                    settings = settings,
                    courses = courses,
                    isLoggedIntoJw = isLoggedIntoJw,
                    isQuerying = isQueryingEmptyRooms,
                    results = emptyClassroomResults,
                    summary = emptyClassroomSummary,
                    queryError = emptyClassroomQueryError,
                    retryNonce = pendingEmptyRoomRetryNonce(emptyRoomRetryNonce, emptyRoomRetryConsumedNonce),
                    showHeader = false,
                    launchRequest = emptyRoomLaunchRequest,
                    onLaunchRequestConsumed = onConsumeEmptyRoomLaunchRequest,
                    inspectedSchedule = inspectedClassroom,
                    isInspectingRoom = isInspectingRoom,
                    onGoToWebLogin = {
                        activePortalMode = 0
                        // L8：被 WebVPN 拒绝后不再重开认证弹层（已有 CASTGC 只会再撞 denied），
                        // 回同步页提示并展示拒绝说明 / 分享码 / 回校直连；普通未登录沿用续登地址。
                        val resumeUrl = OffCampusAccessGuide.emptyClassroomLoginResumeUrl(
                            lastWebVpnDenied = lastWebVpnDenied,
                            currentResumeUrl = lastAuthResumeUrl.ifBlank { activeChannel.authStartUrl() }
                        )
                        if (resumeUrl == null) {
                            onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
                        } else {
                            openAuthSheet(
                                channel = activeChannel,
                                resumeUrl = resumeUrl,
                                autoActionAfter = "empty_room"
                            )
                        }
                    },
                    onExecuteQuery = { campusKeyword, weekNumber, dayOfWeek, startSection, endSection, buildingKeyword ->
                        // 新的筛选/点击总是使上一笔查询失效并取消它，旧响应不可覆盖新条件的结果。
                        val queryToken = emptyQueryGate.next()
                        // F4：本次查询承接当前尚未处理的续查请求（面板据此把 retryNonce 归零，重进不会重复查询）。
                        emptyRoomRetryConsumedNonce = emptyRoomRetryNonce
                        // 捕获发起时的通道意图与通道：旧通道的过期/拒绝不得在用户改选通道后回写或弹认证层。
                        val queryIntent = ChannelIntent.current()
                        val queryChannel = activeChannel
                        emptyQueryJob?.cancel()
                        isQueryingEmptyRooms = true
                        emptyClassroomQueryError = null
                        emptyClassroomAuthExpired = false
                        emptyQueryJob = scope.launch {
                            try {
                                when (
                                    val res = nativeEngine.queryEmptyClassrooms(
                                        channel = queryChannel,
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
                                        emptyClassroomQueryError = null
                                    }
                                    is NativeCallResult.AuthExpired -> if (
                                        emptyQueryGate.isCurrent(queryToken) && ChannelIntent.isCurrent(queryIntent)
                                    ) {
                                        emptyClassroomQueryError = res.message
                                        emptyClassroomAuthExpired = true
                                        // F4：本次查询已失败，旧结果不再属于当前条件/会话，清空避免重登前后把过期列表当新结果。
                                        emptyClassroomResults = null
                                        emptyClassroomSummary = ""
                                        sessionState = PortalSessionUiState.NEEDS_AUTH
                                        recordWebVpnDenied(res.isWebVpnDenied)
                                        if (res.isWebVpnDenied) {
                                            // 被拒 ≠ 密码错：切回教务同步页展示资格说明与自查入口，不自动重开认证。
                                            activePortalMode = 0
                                            onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
                                        } else {
                                            onShowMessage(res.message)
                                            openAuthSheet(queryChannel, res.resumeUrl, isMfa = res.isMfa, autoActionAfter = "empty_room")
                                        }
                                    }
                                    is NativeCallResult.EvalIntercept -> if (emptyQueryGate.isCurrent(queryToken)) {
                                        emptyClassroomQueryError = res.message
                                        evalInterceptBanner = res.message
                                        onShowMessage(res.message)
                                    }
                                    is NativeCallResult.Failure -> if (emptyQueryGate.isCurrent(queryToken)) {
                                        emptyClassroomQueryError = res.message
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
                        val inspectIntent = ChannelIntent.current()
                        val inspectChannel = activeChannel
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
                                        channel = inspectChannel,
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
                                    is NativeCallResult.AuthExpired -> if (
                                        inspectRoomGate.isCurrent(inspectToken) && ChannelIntent.isCurrent(inspectIntent)
                                    ) {
                                        inspectedClassroom = null
                                        sessionState = PortalSessionUiState.NEEDS_AUTH
                                        recordWebVpnDenied(res.isWebVpnDenied)
                                        if (res.isWebVpnDenied) {
                                            activePortalMode = 0
                                            onShowMessage(OffCampusAccessGuide.DENIED_SHORT_REASON)
                                        } else {
                                            onShowMessage(res.message)
                                            openAuthSheet(inspectChannel, res.resumeUrl, isMfa = res.isMfa, autoActionAfter = "empty_room")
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
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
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
                                // U3：关闭键改为 48dp 命中盒的 IconButton（视觉图标仍 18dp），与同页其他 48dp 触控一致。
                                IconButton(
                                    onClick = { evalInterceptBanner = null },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "关闭",
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Contextual Campus-Wi-Fi faster-route tip (only when on off-campus channel while campus Wi-Fi is ready)
                    if (networkProbe.state == CampusNetworkState.ON_CAMPUS_DIRECT_READY && activeChannel.isOffCampus) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                            ),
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
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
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
                                    text = OffCampusAccessGuide.offlineBannerText(
                                        isOffCampusChannel = activeChannel.isOffCampus,
                                        channelLabel = shortChannelLabel
                                    ),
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

                    // 本机数据条 = 全页唯一权威的“上次同步”时间展示：本机已有同步数据时常驻
                    // （连接中 / 已连接 / 未登录 / 网络错误均可见），主卡不再重复时间。
                    // 时间每 60s 由 freshnessNowMs 驱动刷新，这里只消费格式化结果。
                    if (hasLocalData) {
                        SyncLocalDataStrip(
                            hasFreshnessRecord = hasFreshnessRecord,
                            freshnessLabel = freshnessLabel
                        )
                    }

                    val reducedForState = LocalReducedMotion.current
                    val showAuthWelcomeCard = sessionState == PortalSessionUiState.NEEDS_AUTH ||
                        sessionState == PortalSessionUiState.NETWORK_ERROR
                    Crossfade(
                        targetState = showAuthWelcomeCard,
                        animationSpec = tween(
                            durationMillis = if (reducedForState) 0 else 220,
                            easing = HaiyuMotion.TideEaseOut
                        ),
                        label = "portalSessionStateCrossfade"
                    ) { isAuthOrError ->
                    if (isAuthOrError) {
                        // ===== STATE 1: UNAUTHENTICATED / NETWORK ERROR (Pure focused welcome card!) =====
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            EditorialCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(HaiyuEditorial.CardRadius)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    HaiyuTideMark(
                                        modifier = Modifier
                                            .width(48.dp)
                                            .height(15.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        alpha = 0.55f
                                    )
                                    EditorialOverline(
                                        text = if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                            "连接 · 网络未连通"
                                        } else {
                                            "连接 · 广海教务"
                                        },
                                        color = if (sessionState == PortalSessionUiState.NETWORK_ERROR) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )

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
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center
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
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = "校外 WebVPN",
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 16.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "需校园网权限",
                                                    fontSize = 10.sp,
                                                    lineHeight = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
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
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = "校园网直连",
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 16.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "校内直连推荐",
                                                    fontSize = 10.sp,
                                                    lineHeight = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(
                                            HaiyuEditorial.Hairline,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                        ),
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
                                                    "学校官方 WebVPN 网关，账号与校内统一认证相同；通常仅向已开通校园网 / VPN 权限的学号开放。没开通校园网：人在校内能接入校园网时，直接用「校园网直连」登录（不依赖 WebVPN 权限）；校外可导入同班分享码，或回校直连一次后离线查看，也可在公众号「海大校园网」→「VPN服务」自助开通。"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                lineHeight = 18.sp
                                            )
                                            // U1：两条免费出路不再挤在同一条不可换行 Row 里（360dp / 1.3× 会裁切、2.0× 可挤没），
                                            // 改为可换行 FlowRow，并给足 48dp 触控高度。
                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(0.dp)
                                            ) {
                                                if (activeChannel == SyncChannel.WEBVPN) {
                                                    TextButton(
                                                        onClick = onOpenShareCode,
                                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp),
                                                        modifier = Modifier.heightIn(min = 48.dp)
                                                    ) {
                                                        Text(
                                                            text = "没开校园网？导入分享码 ›",
                                                            fontSize = 11.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            softWrap = true
                                                        )
                                                    }
                                                }
                                                TextButton(
                                                    onClick = { showOffCampusGuide = true },
                                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp),
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Text(
                                                        text = "了解校外访问资格 ›",
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        softWrap = true
                                                    )
                                                }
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
                                                OutlinedButton(
                                                    onClick = onOpenShareCode,
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 40.dp)
                                                ) {
                                                    Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        "免登录 · 导入同班课表分享码",
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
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
                                                            .heightIn(min = 38.dp)
                                                    ) {
                                                        Text(
                                                            "切校园网直连",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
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
                                                            .heightIn(min = 38.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            "试企微扫码",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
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
                                                    modifier = Modifier.heightIn(min = 34.dp)
                                                ) {
                                                    Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text(
                                                        "反馈此异常（自动带脱敏诊断）",
                                                        fontSize = 11.5.sp,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Single prominent primary login CTA
                                    Button(
                                        onClick = {
                                            // L4：目标通道直接沿用当前通道（含 WFW 兼容通道），不再二元压成 WEBVPN；
                                            // 续登 URL 跟随目标通道，避免清缓存后「WEBVPN 频道 + WFW 起始页」错配。
                                            val target = PortalChannelSelection.primaryAuthTarget(activeChannel, lastAuthResumeUrl)
                                            openAuthSheet(
                                                channel = target.channel,
                                                resumeUrl = target.resumeUrl,
                                                autoActionAfter = "all"
                                            )
                                        },
                                        enabled = !isSyncing,
                                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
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
                    } else {
                        // ===== STATE 2 / 3: CHECKING 与 READY 共用同一套骨架 =====
                        // CHECKING（含认证后建连）不再空屏：顶部本机数据条之后，直接渲染与已连接态
                        // 同位置、同顺序的主卡（单行连接状态 → 只读本地概览 → 禁用行动区）与下方
                        // 禁用的官网入口、隐私脚注；进入 READY 只是原地启用并换成通道行，不发生二次跳动。
                        // 概览数字取本地 snapshot 且标注“上次保存的数据 · 只读”，绝不被解读为实时连接结果。
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            val isChecking = sessionState == PortalSessionUiState.CHECKING
                            // 主卡：18dp 纸面 + 发丝线（EditorialCard），内部改用细线分区而不是嵌套圆角色块。
                            EditorialCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(HaiyuEditorial.CardRadius)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Crossfade(
                                        targetState = isChecking,
                                        animationSpec = tween(
                                            durationMillis = if (reducedForState) 0 else 220,
                                            easing = HaiyuMotion.TideEaseOut
                                        ),
                                        label = "portalHeroHeaderCrossfade"
                                    ) { checking ->
                                        if (checking) {
                                            // 连接中：单行紧凑状态（spinner + 标题 + 子说明，polite live region），
                                            // 占据与 READY 通道行相同的位置和最小高度，保证切换时布局连续。
                                            SyncConnectingCard(
                                                sessionStatusHint = sessionStatusHint,
                                                channelLabel = shortChannelLabel,
                                                isPostAuthConnecting = isPostAuthConnecting
                                            )
                                        } else {
                                            // 唯一权威的“上次同步”时间已在上方本机数据条展示，主卡不再重复；
                                            // 这里只保留可发现、整行可点的通道切换入口。
                                            SyncChannelSwitchRow(
                                                channelLabel = shortChannelLabel,
                                                enabled = !isSyncing,
                                                onToggleChannel = { togglePrimaryChannel() },
                                                latencyMs = sessionLatencyMs
                                            )
                                        }
                                    }

                                    EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                                    // 当前学期本机数据概览：READY 时三张指标卡可点击直达课表 / 成绩 / 考试；
                                    // CHECKING 时同一份本地快照只读展示且不可点击，避免误导为实时数据。
                                    SyncDataOverview(
                                        academicYearLabel = settings.academicYearLabel,
                                        courseCount = courses.size,
                                        gradesCount = gradesCount,
                                        examsCount = examsCount,
                                        hasLocalData = hasLocalData,
                                        onOpenSchedule = onSyncFinishedJumpSchedule,
                                        onOpenGrades = { onSyncFinishedJumpAcademic(1) },
                                        onOpenExams = { onSyncFinishedJumpAcademic(2) },
                                        readOnly = isChecking
                                    )

                                    EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                                    // 核心操作：有课表时主按钮为「刷新课表 · 检查调课」，否则为「一键同步」；
                                    // 次行左为补充动作、右为「单项」下拉，三者统一 48dp 触控高度。
                                    // CHECKING 时三 CTA 全部禁用（保留位置不跳动），READY 后原地启用。
                                    SyncActionButtons(
                                        hasCourses = courses.isNotEmpty(),
                                        isSyncing = isSyncing,
                                        singleSyncMenuExpanded = !isChecking && showSingleSyncMenu,
                                        onQuickRefresh = { runQuickRefreshInWorkbench(activeChannel) },
                                        onFullSync = { startSyncFlow("all") },
                                        onSingleSyncMenuToggle = { showSingleSyncMenu = it },
                                        onSelectSingleSyncMode = { mode ->
                                            showSingleSyncMenu = false
                                            startSyncFlow(mode)
                                        },
                                        enabled = !isChecking
                                    )
                                }
                            }

                            // Card 2: THE ONLY Official Website Direct Entry (matches SettingsScreen WorkbenchDirectoryRow DNA!)
                            // CHECKING 时原位弱化且不可点（连接校验完成后启用）。
                            SyncOfficialWebsiteCard(
                                enabled = !isChecking,
                                onClick = {
                                    if (!isChecking) {
                                        openFullBrowser("/xtgl/index_initMenu.html?jsdm=xs", "广海正方教务官网")
                                    }
                                }
                            )

                            SyncPrivacyFootnote(
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
            }
        }

        // Floating Sync Progress Pill (sync mode only — EmptyClassroomPane renders its own inline spinner!)
        // 任务由根级 scope 托管：切回教务页时局部进度文案可能已丢失，但 isSyncing 仍为 true，
        // 这里用兜底文案保证重新进入时仍能看到“正在同步”的明确反馈。
        var lastVisibleSyncText by remember { mutableStateOf("正在同步，请稍候...") }
        val nonBlankSyncStatus = syncStatusText?.takeIf { it.isNotBlank() }
        if (nonBlankSyncStatus != null) {
            lastVisibleSyncText = nonBlankSyncStatus
        }
        val pillReducedMotion = LocalReducedMotion.current
        AnimatedVisibility(
            visible = isSyncing && activePortalMode == 0,
            enter = if (pillReducedMotion) EnterTransition.None else {
                fadeIn(tween(HaiyuMotion.DurationStandard, easing = HaiyuMotion.TideEaseOut)) +
                    slideInVertically(tween(HaiyuMotion.DurationStandard, easing = HaiyuMotion.TideEaseOut)) { it / 2 }
            },
            exit = if (pillReducedMotion) ExitTransition.None else {
                fadeOut(tween(HaiyuMotion.DurationQuick, easing = HaiyuMotion.TideExit)) +
                    slideOutVertically(tween(HaiyuMotion.DurationQuick, easing = HaiyuMotion.TideExit)) { it / 2 }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                tonalElevation = 6.dp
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
                        text = syncStatusText ?: lastVisibleSyncText,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
        }
    }

    // 退出当前教务账号 / 清除登录缓存：与设置「关于」共用同一个二次确认对话框。
    if (showLogoutConfirm) {
        HaiyuLogoutConfirmDialog(
            onDismiss = { showLogoutConfirm = false },
            onConfirm = {
                showLogoutConfirm = false
                // F1：退出/清除登录缓存前先作废所有在途请求并取消对应协程——
                // - 旧 verify 回来时 token 已失效（verifyGate.invalidate），不得把刚设置的 NEEDS_AUTH
                //   覆盖成 NETWORK_ERROR（引擎 epoch 仍会把底层结果改写成「会话已退出，请求已作废」，这里在 UI 层丢弃）；
                // - 在途空教室查询 / 查房结果同样作废，不得在退出后回写结果或重新弹出认证弹层；
                // - 被取消协程的 finally 因 token 失效不会再回写 loading 标记，因此这里显式复位。
                verifyGate.invalidate()
                verifyJob?.cancel()
                verifyJob = null
                // 退出登录同时取消根层在途同步（若有）：旧同步不得在退出后继续收尾写摘要/提示取消。
                onCancelHostSync()
                emptyQueryGate.invalidate()
                emptyQueryJob?.cancel()
                emptyQueryJob = null
                inspectRoomGate.invalidate()
                inspectRoomJob?.cancel()
                inspectRoomJob = null
                // 在途的通道探测/切换也不再自动发起校验或提示切换结果。
                ChannelIntent.invalidate()
                isPostAuthConnecting = false
                isQueryingEmptyRooms = false
                isInspectingRoom = false
                inspectedClassroom = null
                emptyClassroomQueryError = null
                emptyClassroomAuthExpired = false
                nativeEngine.clearAllCookiesAndCache()
                try { android.webkit.WebStorage.getInstance().deleteAllData() } catch (_: Throwable) {}
                sessionState = PortalSessionUiState.NEEDS_AUTH
                sessionLatencyMs = null
                lastWebVpnDenied = false
                evalInterceptBanner = null
                pendingAutoActionAfterAuth = null
                returnScheduleAfterQuickRefresh = false
                manualChannelSelected = false
                lastAuthResumeUrl = PortalChannelSelection.resumeUrlAfterClearingAuthCache(activeChannel)
                sessionStatusHint = "已清除登录缓存，请重新认证"
                onShowMessage("已退出教务账号并清除登录缓存，本地数据不受影响")
            }
        )
    }

    // Diagnostic Dialog
    diagnosticDialogText?.let { info ->
        AlertDialog(
            onDismissRequest = { diagnosticDialogText = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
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
                            text = "不确定有没有校外权限？点此「校外访问资格自查」›",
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
            primaryActionLabel = if (sessionState == PortalSessionUiState.READY) "切换到校外 WebVPN" else "去 WebVPN 登录",
            lastWebVpnDenied = lastWebVpnDenied
        )
    }

    // Term Picker Dialog
    val termOpts = termOptionsDialog
    if (termOpts != null) {
        val smartDefault = remember(termOpts, settings.lastSyncYearCode, settings.lastSyncSemesterCode, settings.semesterStartDate, settings.totalWeeks) {
            GdouSyncCourseParsing.resolveSmartDefaultTerm(
                termOpts = termOpts,
                savedYearCode = settings.lastSyncYearCode,
                savedSemesterCode = settings.lastSyncSemesterCode,
                semesterStartDate = settings.semesterStartDate,
                totalWeeks = settings.totalWeeks
            )
        }
        var yearIdx by remember(termOpts, smartDefault) {
            mutableIntStateOf(smartDefault.yearIndex)
        }
        var semIdx by remember(termOpts, smartDefault) {
            mutableIntStateOf(smartDefault.semesterIndex)
        }
        AlertDialog(
            onDismissRequest = { termOptionsDialog = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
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
                    } else if (smartDefault.adjustedFromServerPreFlip) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "教务已预切至「${smartDefault.serverDefaultLabel}」（可能尚未排课），已为你优先定位当前在读学期，需要时可手动切换。",
                                style = MaterialTheme.typography.labelSmall,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Text("选择学年", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                    ) {
                        val maxRelevantYear = java.time.LocalDate.now().year
                        termOpts.yearOptions.forEachIndexed { idx, opt ->
                            val startYear = opt.value.toIntOrNull()
                            val isFarFuture = startYear != null && startYear > maxRelevantYear && idx != yearIdx
                            if (!isFarFuture) {
                                val selected = yearIdx == idx
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .selectable(
                                            selected = selected,
                                            role = Role.RadioButton,
                                            onClick = { yearIdx = idx }
                                        )
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLowest
                                        },
                                        border = if (selected) null else BorderStroke(
                                            HaiyuEditorial.Hairline,
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                        )
                                    ) {
                                        Text(
                                            text = opt.text,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text("选择学期", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                    ) {
                        termOpts.semesterOptions.forEachIndexed { idx, opt ->
                            val selected = semIdx == idx
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = { semIdx = idx }
                                    )
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLowest
                                    },
                                    border = if (selected) null else BorderStroke(
                                        HaiyuEditorial.Hairline,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                    )
                                ) {
                                    Text(
                                        text = opt.text,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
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
                            // 先捕获本次同步模式：切走 Tab 后本页状态会随组合销毁，结果摘要/跳转仍须按原模式呈现。
                            val resultMode = pendingSyncMode
                            // 捕获通道意图与通道：旧通道的过期提示/结果不得覆盖用户期间改选的新通道。
                            val confirmIntent = ChannelIntent.current()
                            val syncChannel = activeChannel
                            launchHostSync syncBlock@{
                                if (!ChannelIntent.isCurrent(confirmIntent)) return@syncBlock
                                syncStatusText = "正在同步 $label 数据..."
                                val outcome = nativeEngine.syncModules(
                                    channel = syncChannel,
                                    mode = resultMode,
                                    academicYear = yOpt.value,
                                    semesterCode = sOpt.value,
                                    termLabel = label,
                                    onProgress = { msg -> syncStatusText = msg }
                                )
                                syncStatusText = null

                                // 引擎即使带回部分成功分页，只要登录态已过期，也必须先走续期提示，
                                // 不能把半套数据当成功展示或静默丢弃登录提示。
                                val expired = outcome.authExpired
                                val writeBack = channelWriteBackPolicy(confirmIntent)
                                if (expired != null) {
                                    if (!writeBack.allowAuthSheet) return@syncBlock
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
                                            channel = syncChannel,
                                            resumeUrl = expired.resumeUrl,
                                            isMfa = expired.isMfa,
                                            autoActionAfter = resultMode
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
                                var gradeDigest: String? = null
                                (outcome.gradesResult as? NativeCallResult.Success)?.data?.let { g ->
                                    gradeDigest = onGradesSynced(g.grades, g.levelExams, g.levelExamsAuthoritative)
                                }
                                (outcome.examsResult as? NativeCallResult.Success)?.data?.let { ex ->
                                    onExamsSynced(ex)
                                }
                                if (writeBack.applyChannelState && outcome.evalInterceptMessage != null) {
                                    evalInterceptBanner = outcome.evalInterceptMessage
                                }
                                if (outcome.summaryText.isNotBlank()) {
                                    extractGradeSkipReason(outcome.summaryText)?.let { onGradeSkipReasonChanged(it) }
                                    // U2：页面还在 → 根层结果状态弹出完整结果对话框（不重复 toast）；
                                    // 已切走 Tab → 根层保留结果待回到教务页再弹，同时 toast 必须带完整摘要 + 成绩变化摘要。
                                    syncCompletedMessage(outcome.summaryText, gradeDigest, isScreenActive)?.let(onShowMessage)
                                    onPendingSyncCompletionChanged(
                                        SyncCompletionResult(
                                            summaryText = outcome.summaryText,
                                            gradeDigest = gradeDigest,
                                            mode = resultMode,
                                            coursesApplied = outcome.coursesResult is NativeCallResult.Success
                                        )
                                    )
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
    // 摘要来自根层状态：切走教务 Tab 后完成的同步回来自动弹出同一套结果对话框（含成绩变化与查看成绩/考试/课表）。
    pendingSyncCompletion?.let { completion ->
        val rawBody = completion.fullSummary.removePrefix("同步完成：").trim()
        val bulletLines = rawBody.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
        val confirmLabel = when (completion.mode) {
            "grades" -> "查看成绩"
            "exams" -> "查看考试"
            else -> "查看课表"
        }
        AlertDialog(
            onDismissRequest = { onPendingSyncCompletionChanged(null) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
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
                        text = syncCompletionFooter(completion.mode, settings.campus.label, completion.coursesApplied),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onPendingSyncCompletionChanged(null)
                        when (completion.mode) {
                            "grades" -> onSyncFinishedJumpAcademic(1)
                            "exams" -> onSyncFinishedJumpAcademic(2)
                            else -> onSyncFinishedJumpSchedule()
                        }
                    }
                ) { Text(confirmLabel) }
            },
            dismissButton = {
                TextButton(onClick = { onPendingSyncCompletionChanged(null) }) { Text("留在此页") }
            }
        )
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

/**
 * P2（Critic A #1）：认证弹层被用户直接关闭（未登录、未被网关拒绝）后，是否需要为当前保留通道补一次校验。
 * 仅当：打开弹层时确实因通道变更推进了意图（作废了旧代次 verify）、当时处于 CHECKING、关闭时仍停在
 * CHECKING，且本次关闭不是 webVpnDenied 拒绝态时才补校验。认证成功走 onAuthCompleted 回调，不经过此判定。
 */
internal fun shouldRecheckAfterAuthSheetCancel(
    webVpnDenied: Boolean,
    channelIntentAdvanced: Boolean,
    wasChecking: Boolean,
    sessionStateStillChecking: Boolean
): Boolean = !webVpnDenied && channelIntentAdvanced && wasChecking && sessionStateStillChecking
