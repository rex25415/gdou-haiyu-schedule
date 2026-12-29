package io.github.rex25415.haiyu.schedule.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.NotificationPermissionAction
import io.github.rex25415.haiyu.schedule.NotificationPermissionOutcome
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AutoBackupDiff
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.ExportRetention
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.PreparedFullBackup
import io.github.rex25415.haiyu.schedule.data.autoBackupLocalDayKey
import io.github.rex25415.haiyu.schedule.data.decryptBackup
import io.github.rex25415.haiyu.schedule.data.isEncryptedBackup
import io.github.rex25415.haiyu.schedule.data.readBackupText
import io.github.rex25415.haiyu.schedule.data.shouldCheckDailyBackupOnResume
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.GdouSyncEndpoints
import io.github.rex25415.haiyu.schedule.sync.NativeCallResult
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.sync.PortalChannelSelection
import io.github.rex25415.haiyu.schedule.sync.SharedPreferencesSyncWarmEndpointStore
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.ui.components.AppUpdateDialog
import io.github.rex25415.haiyu.schedule.ui.components.AutoBackupSheet
import io.github.rex25415.haiyu.schedule.ui.components.EmptyRoomLaunchRequest
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleShareCodeDialog
import io.github.rex25415.haiyu.schedule.ui.components.ShareAppDialog
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetMode
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetRequest
import io.github.rex25415.haiyu.schedule.ui.components.courseDetailToEmptyRoomRequest
import io.github.rex25415.haiyu.schedule.ui.components.jointFreeSlotToEmptyRoomRequest
import io.github.rex25415.haiyu.schedule.ui.screens.AcademicScreen
import io.github.rex25415.haiyu.schedule.ui.screens.ExternalAuthTrigger
import io.github.rex25415.haiyu.schedule.ui.screens.ScheduleScreen
import io.github.rex25415.haiyu.schedule.ui.screens.SettingsScreen
import io.github.rex25415.haiyu.schedule.ui.screens.SyncPortalScreen
import io.github.rex25415.haiyu.schedule.ui.screens.UiRequestGate
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import io.github.rex25415.haiyu.schedule.ui.theme.ProvideHaiyuMotion
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.LegacyPackageDetector
import io.github.rex25415.haiyu.schedule.update.UpdateCheckResult
import io.github.rex25415.haiyu.schedule.update.shouldPresentUpdate
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 纯计算壁纸解码降采样率（2 的幂次），避免大图 OOM（K-11）。 */
internal fun computeWallpaperSampleSize(width: Int, height: Int, maxDim: Int = 1440): Int {
    if (width <= 0 || height <= 0 || maxDim <= 0) return 1
    var sampleSize = 1
    while ((width / sampleSize) > maxDim || (height / sampleSize) > maxDim) {
        sampleSize *= 2
    }
    return sampleSize
}

@Composable
fun HaiyuApp(
    onRequestNotificationPermission: (NotificationPermissionAction) -> Unit,
    onSystemBarThemeChanged: (Boolean) -> Unit = {},
    isDark: Boolean = isSystemInDarkTheme(),
    isAppLocked: Boolean = false,
    shortcutRequest: AppShortcut? = null,
    onShortcutConsumed: () -> Unit = {},
    notificationPermissionOutcome: NotificationPermissionOutcome? = null,
    onNotificationPermissionOutcomeConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val repo = remember { AppRepository.getInstance(context) }
    val nativeEngine = remember {
        GdouNativeSyncEngine(
            warmEndpointStore = SharedPreferencesSyncWarmEndpointStore(context.applicationContext)
        )
    }
    val snapshot by repo.state.collectAsStateWithLifecycle()
    val safetySnapshotInfo by repo.safetySnapshotInfo.collectAsStateWithLifecycle()
    val autoBackupInfo by repo.autoBackupInfo.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tabSaveableStateHolder = rememberSaveableStateHolder()
    // 合并高频的“刷新小组件 + 重排提醒”请求：设置开关/滑块连发只执行最后一次真实副作用。
    val effectsSignal = remember {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    LaunchedEffect(Unit) {
        effectsSignal.collectLatest {
            delay(250)
            val appCtx = context.applicationContext
            withContext(Dispatchers.Default) {
                WidgetScheduleHelper.refreshAllWidgets(appCtx)
                ClassReminderScheduler.rescheduleNextReminder(appCtx)
            }
        }
    }

    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    // 每次重新进入「学业」Tab 都自增，供 AcademicScreen 复位“本次显示”状态（连快速切回也不漏）。
    var academicVisitNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(currentTab) {
        if (currentTab == 2) academicVisitNonce++
    }
    var isJwLoggedIn by remember { mutableStateOf(false) }
    var isJwSyncing by remember { mutableStateOf(false) }
    val syncRequestGate = remember { UiRequestGate() }
    var activeSyncJob by remember { mutableStateOf<Job?>(null) }
    var externalAuthTrigger by remember { mutableStateOf(ExternalAuthTrigger()) }
    var academicRequestedSubTab by rememberSaveable { mutableIntStateOf(-1) }
    var academicSubTabNonce by rememberSaveable { mutableIntStateOf(0) }
    // 桌面「记 DDL」快捷方式：切到作业页后额外请求一次「直接打开新建弹窗」，消费后归零避免重进页面时重开。
    var academicOpenAddTaskNonce by rememberSaveable { mutableIntStateOf(0) }
    var scheduleRequestedWeek by rememberSaveable { mutableIntStateOf(-1) }
    var scheduleWeekNonce by rememberSaveable { mutableIntStateOf(0) }
    // P-08：每日简报通知深链打开「今日议程」弹层；待 Coordinator 合并后透传至 ScheduleScreen 消费。
    var scheduleOpenAgendaNonce by rememberSaveable { mutableIntStateOf(0) }
    var syncRequestedMode by rememberSaveable { mutableIntStateOf(0) }
    var syncModeNonce by rememberSaveable { mutableIntStateOf(0) }
    var pendingEmptyRoomRequest by remember { mutableStateOf<EmptyRoomLaunchRequest?>(null) }
    var emptyRoomRequestSeq by rememberSaveable { mutableIntStateOf(0) }
    var pendingAutoSyncOnEnter by rememberSaveable { mutableStateOf(false) }
    var activeWebSheetSession by remember { mutableStateOf<ActiveWebSheetSession?>(null) }
    // 网页层是否已明确落在 WebVPN 拒绝页；关闭弹窗时随事件交给父页，避免「关掉就失忆」。
    var activeWebSheetDenied by remember { mutableStateOf(false) }
    var lastGradeSkipReason by rememberSaveable { mutableStateOf<String?>(null) }
    // 同步结果摘要提升到根层：长同步跑在根 scope，切走「教务」Tab 后该页组合会被销毁；
    // 结果暂存在这里，非活跃时用完整摘要 toast 提示，回到教务页仍能弹出同一套结果对话框（含成绩变化与跳转）。
    var pendingSyncCompletion by remember { mutableStateOf<SyncCompletionResult?>(null) }

    // In-App GitHub Releases Updater state
    var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusSummary by remember { mutableStateOf<String?>(null) }
    var showCampusServicesSheet by remember { mutableStateOf(false) }
    var showGlobalShareCodeDialog by remember { mutableStateOf(false) }
    var showGlobalShareAppDialog by remember { mutableStateOf(false) }
    var showGlobalFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackSyncContext by remember { mutableStateOf<String?>(null) }
    var pendingNoticeForTask by remember { mutableStateOf<CampusNoticeItem?>(null) }
    var pendingBackupRestore by remember { mutableStateOf<PendingBackupRestore?>(null) }
    var showUndoSafetyConfirm by remember { mutableStateOf(false) }
    var showAutoBackupSheet by remember { mutableStateOf(false) }
    var pendingAutoBackupRestore by remember { mutableStateOf<PendingAutoBackupRestore?>(null) }
    var showEncryptedExportDialog by remember { mutableStateOf(false) }
    var isEncryptingBackup by remember { mutableStateOf(false) }
    var encryptedExportError by remember { mutableStateOf<String?>(null) }
    var pendingEncryptedImport by remember { mutableStateOf<PendingEncryptedImport?>(null) }
    var isDecryptingImport by remember { mutableStateOf(false) }
    var encryptedImportError by remember { mutableStateOf<String?>(null) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    // Zero-permission legacy package (cn.gdou.haiyu.schedule <= v2.7.0) detection off the UI thread!
    val lifecycleOwner = LocalLifecycleOwner.current
    var legacyInstall by remember { mutableStateOf<io.github.rex25415.haiyu.schedule.update.LegacyInstallInfo?>(null) }
    var showLegacyDialog by remember { mutableStateOf(false) }
    var lastLegacyCheckElapsedMs by remember { mutableStateOf(0L) }
    // 数据时光机每日自动备份的本地日节流（D4）：初始即「今天」，冷启由首次 LaunchedEffect 负责；
    // 常驻后台再回前台时，只有跨过本地午夜后的第一次 ON_RESUME 才会补触发一次。
    var dailyBackupCheckedDay by remember { mutableStateOf(autoBackupLocalDayKey()) }
    // 每日自动备份在 IO 线程尝试留存一份当前状态；失败静默（repo 内记录日志），不阻塞首帧，
    // 不新增提醒/网络/权限/后台轮询。
    suspend fun runDailyAutoBackupCheck() {
        withContext(Dispatchers.IO) {
            try {
                repo.ensureDailyAutoBackupIfNeeded()
            } catch (_: Exception) {
                // 自动备份失败不影响正常使用
            }
        }
    }
    LaunchedEffect(Unit) {
        lastLegacyCheckElapsedMs = SystemClock.elapsedRealtime()
        val detected = withContext(Dispatchers.IO) { LegacyPackageDetector.detectLegacyInstall(context) }
        legacyInstall = detected
        if (detected != null && !snapshot.settings.legacyCleanupDismissed) {
            showLegacyDialog = true
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (nowElapsed - lastLegacyCheckElapsedMs >= 60_000L) {
                    lastLegacyCheckElapsedMs = nowElapsed
                    scope.launch {
                        val detected = withContext(Dispatchers.IO) { LegacyPackageDetector.detectLegacyInstall(context) }
                        legacyInstall = detected
                        if (detected == null) showLegacyDialog = false
                    }
                }
                // D4：App 常驻后台再切回前台时不会重建根组合，LaunchedEffect(Unit) 不会重跑；
                // 按本地日节流补一次每日自动备份检查（跨午夜后的首次 resume 触发，同日多次不重复扫描）。
                val todayKey = autoBackupLocalDayKey()
                if (shouldCheckDailyBackupOnResume(dailyBackupCheckedDay, todayKey)) {
                    dailyBackupCheckedDay = todayKey
                    scope.launch { runDailyAutoBackupCheck() }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val tabs = remember {
        listOf(
            NavTab("课表", Icons.Rounded.CalendarMonth),
            NavTab("教务", Icons.Rounded.CloudSync),
            NavTab("学业", Icons.Rounded.School),
            NavTab("设置", Icons.Rounded.Settings)
        )
    }

    val showToastRemembered: (String) -> Unit = remember(scope, snackbarHostState) {
        { msg: String ->
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(msg)
            }
        }
    }
    fun showToast(msg: String) = showToastRemembered(msg)

    // 本地落盘失败时不再完全静默：存储空间不足等情况下及时告知用户“刚才的修改可能未保存”。
    LaunchedEffect(repo) {
        repo.persistError.collect { message ->
            if (!message.isNullOrBlank()) {
                showToast(message)
                // 有界退避重试耗尽后仍保留着待写快照：给用户几秒清理存储空间的时间，再自动补写一次。
                //（PersistQueue 同一错误文案不会重复回调，因此不会形成无限重试循环；成功后会清空 persistError。）
                delay(5_000L)
                repo.retryPersistNow()
            }
        }
    }

    fun checkForUpdates(manual: Boolean) {
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        if (manual) updateStatusSummary = "正在连接 GitHub Releases 检查最新版本..."
        scope.launch {
            val result = AppUpdateManager.checkLatestRelease(
                currentVersion = BuildConfig.VERSION_NAME,
                includePrerelease = snapshot.settings.receiveBetaUpdates
            )
            isCheckingUpdate = false
            val nowMs = System.currentTimeMillis()
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val release = result.release
                    // 读取最新设置：「忽略此版本」后下次自动检查不应再点亮红点/大卡/弹窗；手动检查始终展示。
                    val present = shouldPresentUpdate(
                        release = release,
                        ignoredVersion = repo.state.value.settings.ignoredUpdateVersion,
                        manual = manual
                    )
                    availableUpdate = if (present) release else null
                    updateStatusSummary = if (present) "发现新版本 v${release.versionName}" else null
                    repo.updateSettings { it.copy(lastUpdateCheckEpochMs = nowMs) }
                    if (present) {
                        showUpdateDialog = true
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    availableUpdate = null
                    updateStatusSummary = "当前已是最新版本（v${BuildConfig.VERSION_NAME}）"
                    repo.updateSettings { it.copy(lastUpdateCheckEpochMs = nowMs) }
                    if (manual) {
                        showToast("当前 v${BuildConfig.VERSION_NAME} 已是最新版本")
                    }
                }
                is UpdateCheckResult.Error -> {
                    updateStatusSummary = if (manual) result.message else null
                    if (manual) {
                        showToast(result.message)
                    }
                }
            }
        }
    }

    // Cold-start housekeeping: clean old update APKs + silent 12h auto-check
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            AppUpdateManager.cleanupCachedApks(context, BuildConfig.VERSION_NAME)
            // 保守清理 cache/exports 里本应用生成的旧导出（保留最近 12 份 / 24 小时内），
            // 避免明文全量备份等敏感导出长期滞留。
            ExportRetention.cleanupDirectory(File(context.cacheDir, "exports"))
            // 预热教务公告缓存，后续面板首次打开时 loadCachedFeed 直接命中内存，不再主线程读盘解码。
            CampusOfficialService.prewarmCache(context)
            // 强停/OEM 清理会清掉已排闹钟；每次冷启动幂等补排，避免提醒就这样永久失效
            ClassReminderScheduler.rescheduleNextReminder(context)
        }
        val st = snapshot.settings
        val due = System.currentTimeMillis() - st.lastUpdateCheckEpochMs >= AppUpdateManager.AUTO_CHECK_INTERVAL_MS
        if (st.autoCheckUpdates && due) {
            checkForUpdates(manual = false)
        }
    }

    // 数据时光机：冷启首次进入组合后在 IO 线程尝试留存一份当前状态；失败静默（repo 内记录日志），
    // 不阻塞首帧，不新增提醒/网络/权限。常驻后台跨日后的补查由上面的 ON_RESUME 观察者按本地日节流触发（D4）。
    LaunchedEffect(Unit) {
        dailyBackupCheckedDay = autoBackupLocalDayKey()
        runDailyAutoBackupCheck()
    }

    val syncWidgetsAndRemindersRemembered: () -> Unit = remember(effectsSignal) {
        { effectsSignal.tryEmit(Unit) }
    }
    fun syncWidgetsAndReminders() {
        syncWidgetsAndRemindersRemembered()
    }

    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentIsJwSyncing by rememberUpdatedState(isJwSyncing)
    val currentActiveSyncJob by rememberUpdatedState(activeSyncJob)
    val currentExternalAuthTrigger by rememberUpdatedState(externalAuthTrigger)
    val currentOnRequestNotificationPermission by rememberUpdatedState(onRequestNotificationPermission)

    val syncController = remember(context, repo, nativeEngine, scope, syncRequestGate) {
        HaiyuSyncController(
            context = context,
            repo = repo,
            nativeEngine = nativeEngine,
            scope = scope,
            syncRequestGate = syncRequestGate,
            snapshotProvider = { currentSnapshot },
            isSyncingProvider = { currentIsJwSyncing },
            onSyncingChange = { isJwSyncing = it },
            activeJobProvider = { currentActiveSyncJob },
            onActiveJobChange = { activeSyncJob = it },
            externalAuthTriggerProvider = { currentExternalAuthTrigger },
            onExternalAuthTriggerChange = { externalAuthTrigger = it },
            onSyncRequestedModeChange = { syncRequestedMode = it },
            onSyncModeNonceIncrement = { syncModeNonce++ },
            onTabChange = { currentTab = it },
            onLoginStateChange = { isJwLoggedIn = it },
            onRefreshEffects = syncWidgetsAndRemindersRemembered,
            showToast = showToastRemembered
        )
    }

    // Root-owned sync lease: survives tab switches, is single-flight and generation-safe.
    fun beginHostSync(): Int? = syncController.beginHostSync()
    fun endHostSync(token: Int) = syncController.endHostSync(token)
    fun cancelHostSync() = syncController.cancelHostSync()
    // Zero-WebView Native Background Quick Refresh 逻辑在 HaiyuSyncController 中，UI 无卡顿、不额外占内存。
    fun triggerQuickRefreshSchedule() = syncController.triggerQuickRefreshSchedule()

    val ui = remember(context, clipboard, repo, nativeEngine, scope, syncController) {
        HaiyuAppActions(
            context = context,
            clipboard = clipboard,
            repo = repo,
            nativeEngine = nativeEngine,
            scope = scope,
            showToast = showToastRemembered,
            refreshEffects = syncWidgetsAndRemindersRemembered,
            requestNotificationPermission = { action -> currentOnRequestNotificationPermission(action) },
            cancelHostSync = { syncController.cancelHostSync() },
            snapshotProvider = { currentSnapshot }
        )
    }

    // D12-3 / K-03 / CA-05：权限弹窗期间若重建/回收，Ready 且解锁后在此一次性消费恢复出来的动作结果。
    LaunchedEffect(notificationPermissionOutcome, isAppLocked) {
        if (isAppLocked) return@LaunchedEffect
        val outcome = notificationPermissionOutcome ?: return@LaunchedEffect
        ui.dispatchNotificationPermissionOutcome(outcome)
        onNotificationPermissionOutcomeConsumed()
    }

    fun importShareCode(raw: String, jumpToSchedule: Boolean = false) {
        // 解析分享码 + 写安全快照 + 全量自动快照扫描原先都在点击回调（主线程）里做；
        // 这里把重活放到 IO。关键并发约束（IR-01）：
        // 1) 进入 IO 之前就取消在途同步，并一直持有 bulkAcademicOpInFlight 直到收尾；
        // 2) beginHostSync() 在该标记持有期间拒绝启动任何新同步；
        // 这样导入提交后不会有旧的同步结果反手覆盖刚导入的课表（包括 scope 被取消、主线程收尾未执行的情况）。
        // 闸门占用/释放与 UNDISPATCHED 调度统一走 launchBulkAcademicOp（与三类恢复动作共用）；
        // 已被占用时保持原有的静默返回。
        launchBulkAcademicOp(scope = scope, cancelHostSync = { cancelHostSync() }) {
            val result = withContext(Dispatchers.IO) { repo.importScheduleShareCode(raw) }
            result.onSuccess { count ->
                syncWidgetsAndReminders()
                if (jumpToSchedule) currentTab = 0
                showToast("导入成功：已导入 $count 条课程并同步校历")
            }.onFailure { err ->
                showToast(err.message ?: "分享码导入失败")
            }
        }
    }

    // Custom schedule wallpaper decoded off the UI thread (<=1440px ARGB_8888 for clean gradients)
    var scheduleBgBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isImportingWallpaper by remember { mutableStateOf(false) }
    var wallpaperStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    LaunchedEffect(snapshot.settings.scheduleBgFileName) {
        val fileName = snapshot.settings.scheduleBgFileName
        scheduleBgBitmap = if (fileName.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                val file = repo.getScheduleBackgroundFile(fileName)
                if (file != null) {
                    try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        val sample = computeWallpaperSampleSize(bounds.outWidth, bounds.outHeight, maxDim = 1440)
                        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
            }
        }
    }

    fun exportEncryptedBackupAsync(password: String) {
        if (isEncryptingBackup) return
        isEncryptingBackup = true
        encryptedExportError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    if (repo.exportEncryptedBackupAndShare(context, password)) {
                        Result.success(Unit)
                    } else {
                        Result.failure(IllegalStateException("加密导出未完成"))
                    }
                } catch (e: Exception) {
                    Result.failure(IllegalArgumentException(e.message ?: "加密导出失败"))
                }
            }
            isEncryptingBackup = false
            result.onSuccess {
                showEncryptedExportDialog = false
                encryptedExportError = null
                showToast("已生成密码加密的全量备份（.hyenc），导入时输入同一密码即可恢复")
            }.onFailure { err ->
                encryptedExportError = err.message ?: "加密导出失败"
            }
        }
    }

    fun inspectBackupPayload(rawJson: String, displayName: String?) {
        scope.launch {
            val inspection = withContext(Dispatchers.IO) { repo.prepareFullBackupJson(rawJson) }
            inspection.onSuccess { prepared ->
                if (!prepared.summary.isRecoverable) {
                    showToast("备份文件中没有可恢复的数据")
                } else {
                    pendingBackupRestore = PendingBackupRestore(prepared, displayName)
                }
            }.onFailure { err ->
                showToast(err.message ?: "备份文件格式无效")
            }
        }
    }

    fun confirmEncryptedImport(password: String) {
        val pending = pendingEncryptedImport ?: return
        if (isDecryptingImport) return
        isDecryptingImport = true
        encryptedImportError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                decryptBackup(pending.raw, password)
            }
            isDecryptingImport = false
            result.onSuccess { plainJson ->
                pendingEncryptedImport = null
                encryptedImportError = null
                inspectBackupPayload(plainJson, pending.displayName)
            }.onFailure { err ->
                encryptedImportError = err.message ?: "密码错误或加密备份已损坏"
            }
        }
    }

    fun importFullBackupUri(uri: Uri) {
        val displayName = runCatching {
            uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringAfterLast(':')
                ?.let(Uri::decode)
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        scope.launch {
            val readResult: Result<String> = withContext(Dispatchers.IO) {
                try {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: return@withContext Result.failure<String>(IllegalArgumentException("无法读取所选备份文件"))
                    input.use { stream ->
                        // 边读边计数：明文按校验层同一 UTF-8 字节上限截断，加密信封放宽到 Base64 膨胀后的最坏大小；
                        // 上限/文案统一在 data/ImportValidation.kt 的 readBackupText 内（S2），不整份读入超大文件。
                        readBackupText(stream)
                    }
                } catch (e: Exception) {
                    Result.failure<String>(IllegalArgumentException("读取备份失败：${e.message ?: "未知错误"}"))
                }
            }
            readResult.onSuccess { raw ->
                if (isEncryptedBackup(raw)) {
                    encryptedImportError = null
                    pendingEncryptedImport = PendingEncryptedImport(raw, displayName)
                } else {
                    inspectBackupPayload(raw, displayName)
                }
            }.onFailure { err ->
                showToast(err.message ?: "读取备份失败")
            }
        }
    }

    fun applyFullBackupRestore(prepared: PreparedFullBackup, allowSettingsOnlyOverwrite: Boolean = false) {
        // 全量备份恢复会整体替换课表/成绩/考试等本地数据：与其它批量操作共用单飞闸门（IR-01/D5）。
        // 进入 IO 前先占闸门并取消在途同步；占位期间 beginHostSync() 拒绝新同步；
        // 结束（含异常/取消）在 launchBulkAcademicOp 的 finally 释放，避免恢复 IO 窗口内新开的同步反手覆盖恢复结果。
        val started = launchBulkAcademicOp(scope = scope, cancelHostSync = { cancelHostSync() }) {
            val result = withContext(Dispatchers.IO) {
                try {
                    repo.importPreparedFullBackup(
                        prepared,
                        allowSettingsOnlyOverwrite = allowSettingsOnlyOverwrite
                    )
                } catch (e: Exception) {
                    Result.failure(IllegalArgumentException("备份恢复失败：${e.message ?: "未知错误"}"))
                }
            }
            result.onSuccess { summary ->
                syncWidgetsAndReminders()
                showToast(summary)
            }.onFailure { err ->
                showToast(err.message ?: "备份恢复失败")
            }
        }
        if (!started) {
            showToast(BULK_ACADEMIC_OP_BUSY_TOAST)
            return
        }
    }

    fun applyUndoSafetySnapshot() {
        // 撤销快照会整体覆盖本地学业数据：与全量备份恢复/时光机恢复共用同一单飞闸门（IR-01/D5）。
        val started = launchBulkAcademicOp(scope = scope, cancelHostSync = { cancelHostSync() }) {
            val result = withContext(Dispatchers.IO) {
                repo.restoreSafetySnapshot()
            }
            result.onSuccess { summary ->
                syncWidgetsAndReminders()
                showToast(summary)
            }.onFailure { err ->
                showToast(err.message ?: "撤销失败，自动快照可能已被清理")
            }
        }
        if (!started) {
            showToast(BULK_ACADEMIC_OP_BUSY_TOAST)
            return
        }
    }

    fun requestAutoBackupRestore(info: AutoBackupInfo) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    repo.inspectAutoBackupDiff(info.id)
                } catch (e: Exception) {
                    Result.failure<AutoBackupDiff>(IllegalArgumentException("读取自动快照失败：${e.message ?: "未知错误"}"))
                }
            }
            result.onSuccess { diff ->
                pendingAutoBackupRestore = PendingAutoBackupRestore(info, diff)
                // 先收起列表 sheet 再弹确认框，避免两个 Dialog 窗口叠放顺序不确定；取消时自动回到列表
                showAutoBackupSheet = false
            }.onFailure { err ->
                showToast(err.message ?: "自动快照已损坏或已被淘汰")
            }
        }
    }

    fun applyRestoreAutoBackup(info: AutoBackupInfo) {
        // 数据时光机恢复：与全量备份恢复/撤销快照共用同一单飞闸门（IR-01/D5），
        // 恢复前的强制另存与 12 份裁剪（保护目标快照）仍在 repo 锁内完成。
        val started = launchBulkAcademicOp(scope = scope, cancelHostSync = { cancelHostSync() }) {
            val result = withContext(Dispatchers.IO) {
                try {
                    repo.restoreAutoBackup(info.id)
                } catch (e: Exception) {
                    Result.failure<String>(IllegalArgumentException("恢复自动快照失败：${e.message ?: "未知错误"}"))
                }
            }
            result.onSuccess { summary ->
                syncWidgetsAndReminders()
                showToast(summary)
            }.onFailure { err ->
                showToast(err.message ?: "恢复自动快照失败")
            }
        }
        if (!started) {
            showToast(BULK_ACADEMIC_OP_BUSY_TOAST)
            return
        }
    }

    fun deleteAutoBackup(info: AutoBackupInfo) {
        scope.launch {
            val deleted = withContext(Dispatchers.IO) {
                try {
                    repo.deleteAutoBackup(info.id)
                } catch (_: Exception) {
                    false
                }
            }
            showToast(if (deleted) "已删除这份自动快照" else "删除失败：快照可能已被移除")
        }
    }

    fun createAutoBackupNow() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    repo.createManualAutoBackup()
                } catch (e: Exception) {
                    Result.failure<AutoBackupInfo>(IllegalArgumentException("立即备份失败：${e.message ?: "未知错误"}"))
                }
            }
            // 收起 sheet 后再提示，避免 snackbar 被 ModalBottomSheet 窗口挡住；列表与「数据时光机 · N 份」同步刷新
            showAutoBackupSheet = false
            result.onSuccess { showToast("已保存一份自动快照") }
                .onFailure { err -> showToast(err.message ?: "当前没有可备份的课表/成绩等数据") }
        }
    }

    fun pickWallpaperUri(uri: Uri) {
        scope.launch {
            isImportingWallpaper = true
            wallpaperStatus = null
            val result = withContext(Dispatchers.IO) {
                repo.saveScheduleBackgroundFromUri(uri)
            }
            isImportingWallpaper = false
            result.onSuccess {
                val msg = "已应用自定义课表壁纸，可拖动下方滑块微调卡片透明度"
                wallpaperStatus = true to msg
                showToast(msg)
            }.onFailure { err ->
                val msg = err.message ?: "设置壁纸失败，请换一张图片或尝试「从系统文件选图」"
                wallpaperStatus = false to msg
                showToast(msg)
            }
        }
    }

    // 桌面长按快捷方式：只做导航 / 触发一次现有入口，不新增任何直接数据写入或网络逻辑。
    // 放到 HaiyuTheme 之前，确保主题/Content 重建不会重复消费；消费后立即通知 Activity 清空。
    // 锁定期间只保留待处理请求，不执行快捷动作的副作用（刷新写入/会话校验/自动查询/拉起认证）；
    // 解锁后 isAppLocked 变 false，同一 effect 再运行并消费。
    LaunchedEffect(shortcutRequest, isAppLocked) {
        if (shortcutRequest == null || isAppLocked) return@LaunchedEffect
        when (shortcutRequest) {
            AppShortcut.ADD_DDL -> {
                academicRequestedSubTab = 0
                academicSubTabNonce++
                academicOpenAddTaskNonce++
                currentTab = 2
            }
            AppShortcut.EMPTY_CLASSROOM -> {
                syncRequestedMode = 1
                syncModeNonce++
                currentTab = 1
            }
            AppShortcut.REFRESH_SCHEDULE -> {
                currentTab = 0
                triggerQuickRefreshSchedule()
            }
            AppShortcut.OPEN_AGENDA -> {
                currentTab = 0
                scheduleOpenAgendaNonce++
            }
            AppShortcut.OPEN_DDL_LIST -> {
                academicRequestedSubTab = 0
                academicSubTabNonce++
                currentTab = 2
            }
            AppShortcut.OPEN_EXAMS -> {
                academicRequestedSubTab = 2
                academicSubTabNonce++
                currentTab = 2
            }
            AppShortcut.OPEN_TODAY_SCHEDULE -> {
                scheduleRequestedWeek = GdouTimeRules.calculateCurrentWeek(
                    snapshot.settings.semesterStartDate,
                    snapshot.settings.totalWeeks
                )
                scheduleWeekNonce++
                currentTab = 0
            }
        }
        onShortcutConsumed()
    }

    // 主题由 MainActivity.HaiyuReadyContent 单层包裹（K-12），此处直接消费传入的 isDark。
    LaunchedEffect(isDark) {
        onSystemBarThemeChanged(isDark)
    }

    // Smooth Predictive-Back friendly navigation: Back from Sync/Academic/Settings returns to Schedule
    BackHandler(enabled = currentTab != 0 && activeWebSheetSession == null) {
        currentTab = 0
    }

    ProvideHaiyuMotion {
        val reducedMotion = LocalReducedMotion.current
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                        if (activeWebSheetSession == null) {
                            HaiyuSnackbarHost(hostState = snackbarHostState, isDark = isDark)
                        }
                    },
                    bottomBar = {
                        HaiyuBottomNavigation(
                            tabs = tabs,
                            currentTab = currentTab,
                            isDark = isDark,
                            hasSettingsBadge = availableUpdate != null || legacyInstall != null,
                            onSelectTab = { currentTab = it }
                        )
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                    ) {
                        Crossfade(
                            targetState = currentTab,
                            animationSpec = if (reducedMotion) {
                                snap()
                            } else {
                                tween(
                                    durationMillis = 130,
                                    easing = HaiyuMotion.TideEaseOut
                                )
                            },
                            label = "mainTabTransition"
                        ) { tab ->
                            tabSaveableStateHolder.SaveableStateProvider(key = tab) {
                                when (tab) {
                                1 -> SyncPortalScreen(
                                    nativeEngine = nativeEngine,
                                    settings = snapshot.settings,
                                    courses = snapshot.courses,
                                    gradesCount = snapshot.grades.size,
                                    examsCount = snapshot.exams.size,
                                    hostScope = scope,
                                    isSyncing = isJwSyncing,
                                    onHostSyncBegin = { beginHostSync() },
                                    onHostSyncEnd = { token -> endHostSync(token) },
                                    onHostSyncJobStarted = { job -> activeSyncJob = job },
                                    requestedMode = syncRequestedMode,
                                    modeRequestNonce = syncModeNonce,
                                    autoStartSyncOnEnter = pendingAutoSyncOnEnter,
                                    onConsumeAutoStartSync = { pendingAutoSyncOnEnter = false },
                                    externalAuthTrigger = externalAuthTrigger,
                                    onConsumeExternalAuthTrigger = { externalAuthTrigger = ExternalAuthTrigger() },
                                    // F1：探针自动降级/自动恢复改道时只关闭此前自动打开的弹层，不调用 onDismissed（避免误记拒绝）。
                                    onCancelAuthSheet = {
                                        activeWebSheetSession = null
                                        activeWebSheetDenied = false
                                    },
                                    onOpenWebSheet = { req, onAuthDone, onDismissed ->
                                        activeWebSheetDenied = false
                                        activeWebSheetSession = ActiveWebSheetSession(
                                            request = req,
                                            onAuthCompleted = onAuthDone,
                                            onDismissed = onDismissed
                                        )
                                    },
                                    onLoginStateChanged = { isJwLoggedIn = it },
                                    onUpdateChannelPrefs = { offCampus, desktopUa, legacyWfw ->
                                        ui.updateSyncChannelPrefs(offCampus, desktopUa, legacyWfw)
                                    },
                                    onToggleFavoriteBuilding = { campus, building ->
                                        ui.toggleFavoriteBuilding(campus, building)
                                    },
                                    onToggleFavoriteClassroom = { campus, building, room, seats, type ->
                                        ui.toggleFavoriteClassroom(campus, building, room, seats, type)
                                    },
                                    onCoursesSynced = { courses, startDate, totalWeeks, termLabel, yearCode, semCode, detectedCampusId, practiceCourses ->
                                        ui.replaceSyncedCourses(courses, startDate, totalWeeks, termLabel, yearCode, semCode, detectedCampusId, practiceCourses)
                                    },
                                    onGradesSynced = { grades, levelExams, levelExamsAuthoritative ->
                                        lastGradeSkipReason = null
                                        val digest = ui.replaceSyncedGrades(grades, levelExams, levelExamsAuthoritative)
                                        digest
                                    },
                                    onExamsSynced = { exams -> ui.replaceSyncedExams(exams) },
                                    onGradeSkipReasonChanged = { reason -> lastGradeSkipReason = reason },
                                    pendingSyncCompletion = pendingSyncCompletion,
                                    onPendingSyncCompletionChanged = { pendingSyncCompletion = it },
                                    onCancelHostSync = { cancelHostSync() },
                                    onShowMessage = { msg ->
                                        extractGradeSkipReason(msg)?.let { lastGradeSkipReason = it }
                                        showToast(msg)
                                    },
                                    onOpenCampusServices = { showCampusServicesSheet = true },
                                    onOpenShareCode = { showGlobalShareCodeDialog = true },
                                    onOpenShareApp = { showGlobalShareAppDialog = true },
                                    onOpenFeedback = { extraBrief ->
                                        feedbackSyncContext = ui.feedbackContext(extraBrief)
                                        showGlobalFeedbackDialog = true
                                    },
                                    onSyncFinishedJumpSchedule = { currentTab = 0 },
                                    onSyncFinishedJumpAcademic = { subTab ->
                                        academicRequestedSubTab = subTab
                                        academicSubTabNonce++
                                        currentTab = 2
                                    },
                                    emptyRoomLaunchRequest = pendingEmptyRoomRequest,
                                    onConsumeEmptyRoomLaunchRequest = { consumedId ->
                                        if (pendingEmptyRoomRequest?.requestId == consumedId) {
                                            pendingEmptyRoomRequest = null
                                        }
                                    }
                                )

                                0 -> ScheduleScreen(
                                    snapshot = snapshot,
                                    isDark = isDark,
                                    backgroundBitmap = scheduleBgBitmap,
                                    isRefreshingSchedule = isJwSyncing,
                                    requestedWeek = scheduleRequestedWeek,
                                    weekRequestNonce = scheduleWeekNonce,
                                    onConsumeWeekRequest = { scheduleRequestedWeek = -1 },
                                    onQuickRefreshSchedule = { triggerQuickRefreshSchedule() },
                                    onJumpToSync = {
                                        if (snapshot.courses.isEmpty()) {
                                            pendingAutoSyncOnEnter = true
                                        }
                                        syncRequestedMode = 0
                                        syncModeNonce++
                                        currentTab = 1
                                    },
                                    onJumpToTasks = {
                                        academicRequestedSubTab = 0
                                        academicSubTabNonce++
                                        currentTab = 2
                                    },
                                    onSelectCampus = { campus -> ui.selectCampus(campus) },
                                    onLoadDemoData = { ui.loadScheduleDemoData() },
                                    onExitDemoData = { ui.exitDemoData() },
                                    onToggleShowNonCurrentWeek = { ui.toggleShowNonCurrentWeek() },
                                    onSaveCourse = { course -> ui.saveCourse(course) },
                                    onDeleteCourse = { id -> ui.deleteCourse(id) },
                                    onRescheduleSingleWeek = { courseId, weekNum, newDay, newStart, newEnd, newLoc ->
                                        ui.rescheduleSingleWeek(courseId, weekNum, newDay, newStart, newEnd, newLoc)
                                    },
                                    onTogglePinConflictCourse = { target, peers ->
                                        ui.togglePinConflictCourse(target, peers)
                                    },
                                    onUpdateCourseNote = { courseId, note -> ui.updateCourseNote(courseId, note) },
                                    onUpdateCourseAttendance = { courseId, absDelta, bonusDelta ->
                                        ui.updateCourseAttendance(courseId, absDelta, bonusDelta)
                                    },
                                    onAddTask = { task -> ui.addScheduleTask(task) },
                                    onToggleTaskDone = { id -> ui.toggleTaskDone(id) },
                                    onExportWeekImage = { weekNum -> ui.exportScheduleImage(weekNum) },
                                    onCopyWeekScheduleText = { weekNum -> ui.copyWeekScheduleText(weekNum) },
                                    onGetShareCode = { repo.exportScheduleShareCode() },
                                    onCopyShareCode = { ui.copyShareCode(it) },
                                    onImportShareCode = { importShareCode(it) },
                                    onParsePartnerShareCode = { raw -> repo.parseScheduleShareCode(raw) },
                                    onSavePartnerProfile = { name, code -> ui.savePartnerProfile(name, code) },
                                    onShowMessage = { showToast(it) },
                                    onApplyHolidayShift = { sw, sd, tw, td, move ->
                                        ui.applyHolidayShift(sw, sd, tw, td, move)
                                    },
                                    onOpenEmptyClassroom = {
                                        syncRequestedMode = 1
                                        syncModeNonce++
                                        currentTab = 1
                                    },
                                    onOpenEmptyRoom = { week, day, blockIndex ->
                                        val nextId = emptyRoomRequestSeq + 1
                                        emptyRoomRequestSeq = nextId
                                        val req = jointFreeSlotToEmptyRoomRequest(
                                            campus = snapshot.settings.campus,
                                            week = week,
                                            dayOfWeek = day,
                                            blockIndex = blockIndex,
                                            totalWeeks = snapshot.settings.totalWeeks,
                                            requestId = nextId
                                        )
                                        if (req != null) {
                                            pendingEmptyRoomRequest = req
                                            syncRequestedMode = 1
                                            syncModeNonce++
                                            currentTab = 1
                                        } else {
                                            showToast("未能识别该空课时段，已为你打开空教室查询")
                                            syncRequestedMode = 1
                                            syncModeNonce++
                                            currentTab = 1
                                        }
                                    },
                                    onFindEmptyRoomForCourse = { course, week ->
                                        val nextId = emptyRoomRequestSeq + 1
                                        emptyRoomRequestSeq = nextId
                                        val req = courseDetailToEmptyRoomRequest(
                                            campus = snapshot.settings.campus,
                                            location = course.location,
                                            week = week,
                                            dayOfWeek = course.dayOfWeek,
                                            courseStartSection = course.startSection,
                                            courseEndSection = course.endSection,
                                            totalWeeks = snapshot.settings.totalWeeks,
                                            requestId = nextId
                                        )
                                        if (req != null) {
                                            pendingEmptyRoomRequest = req
                                            syncRequestedMode = 1
                                            syncModeNonce++
                                            currentTab = 1
                                        } else {
                                            showToast("暂未识别该课程教学楼，已为你打开空教室查询")
                                            syncRequestedMode = 1
                                            syncModeNonce++
                                            currentTab = 1
                                        }
                                    },
                                    onShareApp = { showGlobalShareAppDialog = true },
                                    openAgendaNonce = scheduleOpenAgendaNonce,
                                    onConsumeOpenAgendaNonce = { scheduleOpenAgendaNonce = 0 },
                                    onExportTimetableCsv = { ui.exportTimetableCsvAsync() },
                                    onToggleCompactBanner = { ui.toggleCompactBanner() },
                                    onCopyCourseInfo = { summary -> ui.copyCourseInfo(summary) },
                                    onDismissScheduleTips = { ui.dismissScheduleTips() },
                                    onOpenCampusServices = { showCampusServicesSheet = true }
                                )

                                2 -> AcademicScreen(
                                    snapshot = snapshot,
                                    isDark = isDark,
                                    isTabActive = currentTab == 2,
                                    visitNonce = academicVisitNonce,
                                    requestedSubTab = academicRequestedSubTab,
                                    subTabRequestNonce = academicSubTabNonce,
                                    openAddTaskRequestNonce = academicOpenAddTaskNonce,
                                    onOpenAddTaskRequestConsumed = { academicOpenAddTaskNonce = 0 },
                                    lastGradeSkipReason = lastGradeSkipReason,
                                    onSubTabChanged = { sub -> academicRequestedSubTab = sub },
                                    onJumpToSync = {
                                        syncRequestedMode = 0
                                        syncModeNonce++
                                        currentTab = 1
                                    },
                                    onAddTask = { task -> ui.addAcademicTask(task) },
                                    onToggleTaskDone = { id -> ui.toggleTaskDone(id) },
                                    onDeleteTask = { id -> ui.deleteTask(id) },
                                    onClearCompletedTasks = { ui.clearCompletedTasks() },
                                    onAddGrade = { g -> ui.addGrade(g) },
                                    onUpdateGrade = { g -> ui.updateGrade(g) },
                                    onUpdateCreditTargets = { targets -> ui.updateCreditTargets(targets) },
                                    onDeleteGrade = { id -> ui.deleteGrade(id) },
                                    onAddExam = { ex -> ui.addExam(ex) },
                                    onDeleteExam = { id -> ui.deleteExam(id) },
                                    onToggleExamPin = { id -> ui.toggleExamPin(id) },
                                    onCopyExamsText = { ui.copyExamsText() },
                                    onExportGradesCsv = { ui.exportGradesCsvAsync() },
                                    onFetchGradeBreakdown = { grade ->
                                        val snap = currentSnapshot
                                        val freshProbe = NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
                                        val channel = PortalChannelSelection.resolveInitialChannel(
                                            lastReadyChannel = nativeEngine.lastReadyChannel,
                                            preferOffCampusChannel = snap.settings.preferOffCampusChannel,
                                            freshProbeState = freshProbe?.state,
                                            cellularOnly = NetworkChannelProbe.isCellularOnly(context),
                                            manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
                                        )
                                        when (val res = nativeEngine.fetchGradeScoreBreakdown(channel, grade)) {
                                            is NativeCallResult.Success -> {
                                                repo.updateGradeBreakdown(grade.id, res.data.formattedSummary)
                                                Result.success(res.data.formattedSummary)
                                            }
                                            is NativeCallResult.AuthExpired ->
                                                Result.failure(IllegalStateException("教务登录态已过期，请先前往「教务」页登录后再查分项明细"))
                                            is NativeCallResult.EvalIntercept ->
                                                Result.failure(IllegalStateException(res.message))
                                            is NativeCallResult.Failure ->
                                                Result.failure(IllegalStateException(res.message))
                                        }
                                    },
                                    onSyncOfficialCreditAudit = {
                                        val snap = currentSnapshot
                                        val freshProbe = NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
                                        val channel = PortalChannelSelection.resolveInitialChannel(
                                            lastReadyChannel = nativeEngine.lastReadyChannel,
                                            preferOffCampusChannel = snap.settings.preferOffCampusChannel,
                                            freshProbeState = freshProbe?.state,
                                            cellularOnly = NetworkChannelProbe.isCellularOnly(context),
                                            manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
                                        )
                                        when (val res = nativeEngine.fetchOfficialAcademicAudit(channel)) {
                                            is NativeCallResult.Success -> {
                                                repo.updateOfficialCreditAudit(res.data)
                                                Result.success("已同步官方培养方案（共 ${res.data.modules.size} 个学分模块）")
                                            }
                                            is NativeCallResult.AuthExpired ->
                                                Result.failure(IllegalStateException("教务登录态已过期，请先前往「教务」页登录后再同步"))
                                            is NativeCallResult.EvalIntercept ->
                                                Result.failure(IllegalStateException(res.message))
                                            is NativeCallResult.Failure ->
                                                Result.failure(IllegalStateException(res.message))
                                        }
                                    },
                                    onJumpToExamWeek = { targetWeek ->
                                        scheduleRequestedWeek = targetWeek
                                        scheduleWeekNonce++
                                        currentTab = 0
                                        showToast("已切回课表并定位至第 $targetWeek 周")
                                    }
                                )

                                3 -> SettingsScreen(
                                    snapshot = snapshot,
                                    availableUpdate = availableUpdate,
                                    legacyInstall = legacyInstall,
                                    isCheckingUpdate = isCheckingUpdate,
                                    updateStatusSummary = updateStatusSummary,
                                    onCheckForUpdates = { checkForUpdates(manual = true) },
                                    onOpenUpdateDialog = {
                                        if (availableUpdate != null) showUpdateDialog = true
                                        else checkForUpdates(manual = true)
                                    },
                                    onLaunchLegacyApp = { ui.launchLegacyAppOrToast() },
                                    onOpenLegacyUninstall = { ui.openLegacyUninstallOrToast() },
                                    onOpenGitHubRepo = { ui.openGitHubRepoOrToast() },
                                    onOpenFeedback = {
                                        feedbackSyncContext = ui.settingsFeedbackContext()
                                        showGlobalFeedbackDialog = true
                                    },
                                    onShareApkFile = { ui.shareInstalledApkOrToast() },
                                    onSystemShareApp = { ui.systemShareApp() },
                                    onCopyShareAppText = { ui.copyShareAppText() },
                                    onCopyDownloadPageLink = { ui.copyDownloadPageLink() },
                                    onCopyDirectApkLink = { url -> ui.copyDirectApkLink(url) },
                                    onUpdateSettings = { transform ->
                                        repo.updateSettings(transform)
                                        syncWidgetsAndReminders()
                                    },
                                    isImportingWallpaper = isImportingWallpaper,
                                    wallpaperStatus = wallpaperStatus,
                                    onClearWallpaperStatus = { wallpaperStatus = null },
                                    onPickWallpaperUri = { uri -> pickWallpaperUri(uri) },
                                    onClearWallpaper = {
                                        repo.clearScheduleBackground()
                                        val msg = "已恢复默认清新课表背景"
                                        wallpaperStatus = true to msg
                                        showToast(msg)
                                    },
                                    onToggleReminder = { enabled -> ui.setReminderEnabled(enabled) },
                                    onToggleDailyBriefing = { enabled -> ui.setDailyBriefingEnabled(enabled) },
                                    onTestNotification = { ui.sendTestNotification() },
                                    onRefreshWidget = { ui.refreshWidgetsNow() },
                                    onExportWeekImage = { ui.exportCurrentWeekImage() },
                                    onExportIcs = { ui.exportIcsAsync() },
                                    onExportFullBackup = { ui.exportFullBackupAsync() },
                                    onExportEncryptedBackup = {
                                        encryptedExportError = null
                                        showEncryptedExportDialog = true
                                    },
                                    onImportFullBackupUri = { uri -> importFullBackupUri(uri) },
                                    onGetShareCode = { repo.exportScheduleShareCode() },
                                    onCopyShareCode = { ui.copyShareCode(it) },
                                    onImportShareCode = { importShareCode(it) },
                                    onLoadDemoData = { ui.loadDemoData() },
                                    // 退出登录属于不可撤销的会话操作：先弹二次确认，确认后才清理（取消无副作用）。
                                    onLogoutJwSession = { showLogoutConfirm = true },
                                    onClearAllData = { ui.clearAllAcademicData() },
                                    onOpenCampusServices = { showCampusServicesSheet = true },
                                    safetySnapshotSummary = safetySnapshotInfo?.let { info ->
                                        "${info.reason} · ${info.summaryText}"
                                    },
                                    onUndoLastBulkAction = { showUndoSafetyConfirm = true },
                                    autoBackupCount = autoBackupInfo.size,
                                    onOpenAutoBackup = { showAutoBackupSheet = true }
                                )
                            }
                        }
                    }
                    // DS-12：底部安全区 10dp 非拦截触摸渐隐羽化带，柔化滚动内容底缘裁切。
                    HaiyuBottomEdgeFade(
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }

            // Full-screen top-level Ephemeral Auth / Original Browser overlay (covers bottom NavigationBar completely;
            // opaque backdrop stays full-bleed behind IME so underlying screens can NEVER bleed through!)
            activeWebSheetSession?.let { session ->
                HaiyuActiveWebSheetOverlay(
                    session = session,
                    snackbarHostState = snackbarHostState,
                    isDark = isDark,
                    onAuthCompleted = { channel ->
                        activeWebSheetSession = null
                        activeWebSheetDenied = false
                        session.onAuthCompleted(channel)
                    },
                    onSwitchRequest = { nextReq ->
                        activeWebSheetDenied = false
                        activeWebSheetSession = session.copy(request = nextReq)
                    },
                    onOpenShareCode = {
                        activeWebSheetSession = null
                        showGlobalShareCodeDialog = true
                    },
                    onGradesScraped = { grades, levels ->
                        lastGradeSkipReason = null
                        // DOM 抓取只代表抓到了成绩表，不代表等级考已完整确认：固定传 false 保留旧等级考。
                        ui.replaceSyncedGrades(grades, levels, levelExamsAuthoritative = false)?.let { showToast(it) }
                    },
                    onExamsScraped = { exams -> ui.replaceSyncedExams(exams) },
                    onShowMessage = { showToast(it) },
                    onWebVpnDenied = { activeWebSheetDenied = it },
                    onDismissSession = { wasFullBrowser ->
                        val denied = activeWebSheetDenied
                        activeWebSheetSession = null
                        activeWebSheetDenied = false
                        session.onDismissed(wasFullBrowser, denied)
                    }
                )
            }
        }

        if (showCampusServicesSheet) {
            HaiyuCampusServicesDialog(
                totalWeeks = snapshot.settings.totalWeeks,
                semesterStartDate = snapshot.settings.semesterStartDate,
                academicYearLabel = snapshot.settings.academicYearLabel,
                onOpenWebSyncPortal = {
                    syncRequestedMode = 0
                    syncModeNonce++
                    currentTab = 1
                },
                onAddNoticeAsTask = { pendingNoticeForTask = it },
                onShowMessage = { showToast(it) },
                onDismiss = { showCampusServicesSheet = false },
                onOpenClassTimetableWeb = {
                    showCampusServicesSheet = false
                    val snap = currentSnapshot
                    val freshProbe = NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
                    val channel = PortalChannelSelection.resolveInitialChannel(
                        lastReadyChannel = nativeEngine.lastReadyChannel,
                        preferOffCampusChannel = snap.settings.preferOffCampusChannel,
                        freshProbeState = freshProbe?.state,
                        cellularOnly = NetworkChannelProbe.isCellularOnly(context),
                        manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
                    )
                    val targetUrl = channel.baseJwUrl() + GdouSyncEndpoints.CLASS_TIMETABLE_WEB
                    activeWebSheetDenied = false
                    activeWebSheetSession = ActiveWebSheetSession(
                        request = WebSheetRequest(
                            mode = WebSheetMode.FULL_BROWSER,
                            channel = channel,
                            startUrl = targetUrl,
                            titleHint = "全校班级课表查询",
                            preferDesktopUa = channel != SyncChannel.WFW_LEGACY
                        ),
                        onAuthCompleted = {},
                        onDismissed = { _, _ -> }
                    )
                },
                onFetchPortalMessages = {
                    val snap = currentSnapshot
                    val freshProbe = NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
                    val channel = PortalChannelSelection.resolveInitialChannel(
                        lastReadyChannel = nativeEngine.lastReadyChannel,
                        preferOffCampusChannel = snap.settings.preferOffCampusChannel,
                        freshProbeState = freshProbe?.state,
                        cellularOnly = NetworkChannelProbe.isCellularOnly(context),
                        manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
                    )
                    when (val res = nativeEngine.fetchPortalMessages(channel)) {
                        is NativeCallResult.Success -> Result.success(res.data)
                        is NativeCallResult.AuthExpired ->
                            Result.failure(IllegalStateException("教务登录态已过期，请先前往「教务」页登录后查看站内消息"))
                        is NativeCallResult.EvalIntercept ->
                            Result.failure(IllegalStateException(res.message))
                        is NativeCallResult.Failure ->
                            Result.failure(IllegalStateException(res.message))
                    }
                }
            )
        }

        if (showGlobalShareCodeDialog) {
            ScheduleShareCodeDialog(
                shareCode = repo.exportScheduleShareCode(),
                onCopyCode = { ui.copyShareCode(it) },
                onImportCode = { importShareCode(it, jumpToSchedule = true) },
                onPreviewCode = { raw -> repo.parseScheduleShareCode(raw) },
                // 与 importScheduleShareCode -> applyScheduleShareBundle 覆盖的课程列表一致（repo.state 当前快照）。
                currentCourseCount = snapshot.courses.size,
                currentTermLabel = snapshot.settings.academicYearLabel,
                currentCampus = snapshot.settings.campus,
                currentStartDate = snapshot.settings.semesterStartDate,
                onDismiss = { showGlobalShareCodeDialog = false }
            )
        }

        if (showGlobalFeedbackDialog) {
            HaiyuGlobalFeedbackDialog(
                settings = snapshot.settings,
                syncContext = feedbackSyncContext,
                onShowMessage = { showToast(it) },
                onDismiss = { showGlobalFeedbackDialog = false }
            )
        }

        if (showGlobalShareAppDialog) {
            val targetVer = availableUpdate?.versionName ?: BuildConfig.VERSION_NAME
            val directMirrorUrl = remember(targetVer, availableUpdate) {
                AppUpdateManager.buildMirrorApkUrl(targetVer, availableUpdate?.apkDownloadUrl)
            }
            val sizeBadge = remember(availableUpdate) {
                val bytes = availableUpdate?.apkSizeBytes ?: 0L
                val formatted = if (bytes > 0L) AppUpdateManager.formatBytes(bytes) else "约 2.4 MB"
                "相机直扫 · $formatted"
            }
            ShareAppDialog(
                targetVersionName = targetVer,
                directMirrorApkUrl = directMirrorUrl,
                apkSizeBadgeText = sizeBadge,
                onShareApkFile = {
                    showGlobalShareAppDialog = false
                    ui.shareInstalledApkOrToast()
                },
                onSystemShare = {
                    showGlobalShareAppDialog = false
                    ui.systemShareApp()
                },
                onCopyShareText = { ui.copyShareAppText() },
                onCopyDownloadPageUrl = { ui.copyDownloadPageLink() },
                onCopyDirectApkUrl = { ui.copyDirectApkLink(directMirrorUrl) },
                onDismiss = { showGlobalShareAppDialog = false }
            )
        }

        if (showEncryptedExportDialog) {
            HaiyuEncryptedExportDialog(
                errorMessage = encryptedExportError,
                isWorking = isEncryptingBackup,
                onDismiss = { if (!isEncryptingBackup) { showEncryptedExportDialog = false; encryptedExportError = null } },
                onConfirm = { password -> exportEncryptedBackupAsync(password) }
            )
        }

        pendingEncryptedImport?.let { pending ->
            HaiyuEncryptedImportDialog(
                displayName = pending.displayName,
                errorMessage = encryptedImportError,
                isWorking = isDecryptingImport,
                onDismiss = { if (!isDecryptingImport) { pendingEncryptedImport = null; encryptedImportError = null } },
                onConfirm = { password -> confirmEncryptedImport(password) }
            )
        }

        pendingBackupRestore?.let { pending ->
            HaiyuFullBackupRestoreDialog(
                pending = pending,
                localSummary = snapshot.backupContentSummary(),
                onDismiss = { pendingBackupRestore = null },
                onConfirm = {
                    pendingBackupRestore = null
                    // 单飞闸门占用 + cancelHostSync 均在 applyFullBackupRestore 内原子完成（D5）。
                    applyFullBackupRestore(pending.prepared, allowSettingsOnlyOverwrite = pending.summary.isSettingsOnly)
                }
            )
        }

        if (showUndoSafetyConfirm) {
            val safetyInfo = safetySnapshotInfo
            HaiyuUndoSafetyDialog(
                safetyInfo = safetyInfo,
                onDismiss = { showUndoSafetyConfirm = false },
                onConfirm = {
                    showUndoSafetyConfirm = false
                    if (safetyInfo != null) {
                        // 单飞闸门占用 + cancelHostSync 在 applyUndoSafetySnapshot 内完成（D5）。
                        applyUndoSafetySnapshot()
                    }
                }
            )
        }

        pendingAutoBackupRestore?.let { pending ->
            HaiyuAutoBackupRestoreDialog(
                pending = pending,
                onDismiss = {
                    pendingAutoBackupRestore = null
                    showAutoBackupSheet = true
                },
                onConfirm = {
                    pendingAutoBackupRestore = null
                    showAutoBackupSheet = false
                    // 单飞闸门占用 + cancelHostSync 在 applyRestoreAutoBackup 内完成（D5）。
                    applyRestoreAutoBackup(pending.info)
                }
            )
        }

        if (showAutoBackupSheet) {
            AutoBackupSheet(
                backups = autoBackupInfo,
                onCreateBackup = { createAutoBackupNow() },
                onRequestRestore = { info -> requestAutoBackupRestore(info) },
                onDeleteBackup = { info -> deleteAutoBackup(info) },
                onDismiss = { showAutoBackupSheet = false }
            )
        }

        pendingNoticeForTask?.let { notice ->
            HaiyuNoticeTaskDialog(
                notice = notice,
                courses = snapshot.courses,
                onDismiss = { pendingNoticeForTask = null },
                onSave = { task ->
                    repo.upsertTask(task)
                    syncWidgetsAndReminders()
                    pendingNoticeForTask = null
                    showToast("已加入「学业 → 作业 DDL」")
                }
            )
        }

        val pendingRelease = availableUpdate
        if (showUpdateDialog && pendingRelease != null) {
            AppUpdateDialog(
                release = pendingRelease,
                onDismiss = { showUpdateDialog = false },
                onIgnoreVersion = { ver ->
                    ui.ignoreUpdateVersion(ver)
                    // 「忽略此版本」后当次会话同步熄灭设置红点/更新大卡/关于页状态，避免刚忽略又催更。
                    availableUpdate = null
                    updateStatusSummary = null
                },
                onShowMessage = { showToast(it) },
                onShareApp = { showGlobalShareAppDialog = true },
                onOpenFeedback = {
                    feedbackSyncContext = ui.settingsFeedbackContext()
                    showGlobalFeedbackDialog = true
                }
            )
        }

        if (showLogoutConfirm) {
            HaiyuLogoutConfirmDialog(
                onDismiss = { showLogoutConfirm = false },
                onConfirm = {
                    showLogoutConfirm = false
                    cancelHostSync()
                    ui.clearJwBrowserSessionAsync()
                    isJwLoggedIn = false
                    pendingSyncCompletion = null
                    showToast("已退出教务账号并清除登录缓存，本地课表与成绩不受影响")
                }
            )
        }

        val activeLegacy = legacyInstall
        if (showLegacyDialog && activeLegacy != null) {
            val markLegacyHandled = {
                showLegacyDialog = false
                repo.updateSettings { it.copy(legacyCleanupDismissed = true) }
            }
            HaiyuLegacyInstallDialog(
                legacy = activeLegacy,
                hasMigrated = snapshot.courses.isNotEmpty(),
                onDismissed = markLegacyHandled,
                onOpenUninstall = { ui.openLegacyUninstallOrToast() },
                onOpenLegacyApp = { LegacyPackageDetector.launchLegacyApp(context) }
            )
        }
    }
}
