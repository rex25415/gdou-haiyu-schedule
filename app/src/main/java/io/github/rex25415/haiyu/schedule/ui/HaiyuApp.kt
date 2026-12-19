package io.github.rex25415.haiyu.schedule.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.webkit.WebStorage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_BEFORE_RESTORE
import io.github.rex25415.haiyu.schedule.data.AutoBackupDiff
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.data.decryptBackup
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.isEncryptedBackup
import io.github.rex25415.haiyu.schedule.data.ScheduleImageExporter
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import io.github.rex25415.haiyu.schedule.sync.SharedPreferencesSyncWarmEndpointStore
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.ui.components.AppUpdateDialog
import io.github.rex25415.haiyu.schedule.ui.components.AutoBackupSheet
import io.github.rex25415.haiyu.schedule.ui.components.BackupPasswordDialog
import io.github.rex25415.haiyu.schedule.ui.components.CampusServicesBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.EphemeralGdouWebSheet
import io.github.rex25415.haiyu.schedule.ui.components.FeedbackGuideDialog
import io.github.rex25415.haiyu.schedule.ui.components.QuickAddTaskDialog
import io.github.rex25415.haiyu.schedule.ui.components.ScheduleShareCodeDialog
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetMode
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetRequest
import io.github.rex25415.haiyu.schedule.ui.components.formatAutoBackupTime
import io.github.rex25415.haiyu.schedule.ui.screens.AcademicScreen
import io.github.rex25415.haiyu.schedule.ui.screens.ExternalAuthTrigger
import io.github.rex25415.haiyu.schedule.ui.screens.ScheduleScreen
import io.github.rex25415.haiyu.schedule.ui.screens.SettingsScreen
import io.github.rex25415.haiyu.schedule.ui.screens.SyncPortalScreen
import io.github.rex25415.haiyu.schedule.ui.screens.UiRequestGate
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTheme
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.LegacyPackageDetector
import io.github.rex25415.haiyu.schedule.update.UpdateCheckResult
import io.github.rex25415.haiyu.schedule.util.CrashLog
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class NavTab(
    val label: String,
    val icon: ImageVector
)

private data class ActiveWebSheetSession(
    val request: WebSheetRequest,
    val onAuthCompleted: (SyncChannel) -> Unit,
    val onDismissed: (wasFullBrowser: Boolean) -> Unit
)

private data class PendingBackupRestore(
    val rawJson: String,
    val displayName: String?,
    val summary: BackupContentSummary
)

private data class PendingAutoBackupRestore(
    val info: AutoBackupInfo,
    val diff: AutoBackupDiff
)

private data class PendingEncryptedImport(
    val raw: String,
    val displayName: String?
)

@Composable
fun HaiyuApp(
    onRequestNotificationPermission: ((Boolean) -> Unit) -> Unit,
    onSystemBarThemeChanged: (Boolean) -> Unit = {},
    shortcutRequest: AppShortcut? = null,
    onShortcutConsumed: () -> Unit = {}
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
    var scheduleRequestedWeek by rememberSaveable { mutableIntStateOf(-1) }
    var scheduleWeekNonce by rememberSaveable { mutableIntStateOf(0) }
    var syncRequestedMode by rememberSaveable { mutableIntStateOf(0) }
    var syncModeNonce by rememberSaveable { mutableIntStateOf(0) }
    var pendingAutoSyncOnEnter by rememberSaveable { mutableStateOf(false) }
    var activeWebSheetSession by remember { mutableStateOf<ActiveWebSheetSession?>(null) }
    var lastGradeSkipReason by rememberSaveable { mutableStateOf<String?>(null) }

    // In-App GitHub Releases Updater state
    var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusSummary by remember { mutableStateOf<String?>(null) }
    var showCampusServicesSheet by remember { mutableStateOf(false) }
    var showGlobalShareCodeDialog by remember { mutableStateOf(false) }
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

    // Root-owned sync lease: survives tab switches, is single-flight and generation-safe.
    fun beginHostSync(): Int? {
        if (isJwSyncing) return null
        isJwSyncing = true
        return syncRequestGate.next()
    }

    fun endHostSync(token: Int) {
        if (!syncRequestGate.isCurrent(token)) return
        isJwSyncing = false
        activeSyncJob = null
    }

    fun cancelHostSync() {
        syncRequestGate.invalidate()
        isJwSyncing = false
        activeSyncJob?.cancel()
        activeSyncJob = null
    }

    // Zero-permission legacy package (cn.gdou.haiyu.schedule <= v2.7.0) detection off the UI thread!
    val lifecycleOwner = LocalLifecycleOwner.current
    var legacyInstall by remember { mutableStateOf<io.github.rex25415.haiyu.schedule.update.LegacyInstallInfo?>(null) }
    var showLegacyDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val detected = withContext(Dispatchers.IO) { LegacyPackageDetector.detectLegacyInstall(context) }
        legacyInstall = detected
        if (detected != null && !snapshot.settings.legacyCleanupDismissed) {
            showLegacyDialog = true
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    val detected = withContext(Dispatchers.IO) { LegacyPackageDetector.detectLegacyInstall(context) }
                    legacyInstall = detected
                    if (detected == null) showLegacyDialog = false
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

    fun showToast(msg: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun feedbackContextWithCrash(base: String?): String? {
        val crash = CrashLog.readForFeedback(context)
        return listOfNotNull(base?.takeIf { it.isNotBlank() }, crash)
            .joinToString("\n\n")
            .ifBlank { null }
    }

    // 本地落盘失败时不再完全静默：存储空间不足等情况下及时告知用户“刚才的修改可能未保存”。
    LaunchedEffect(repo) {
        repo.persistError.collect { message ->
            if (!message.isNullOrBlank()) showToast(message)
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
                    availableUpdate = result.release
                    updateStatusSummary = "发现新版本 v${result.release.versionName}"
                    repo.updateSettings { it.copy(lastUpdateCheckEpochMs = nowMs) }
                    if (manual || result.release.versionName != snapshot.settings.ignoredUpdateVersion) {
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
            // 强停/OEM 清理会清掉已排闹钟；每次冷启动幂等补排，避免提醒就这样永久失效
            ClassReminderScheduler.rescheduleNextReminder(context)
        }
        val st = snapshot.settings
        val due = System.currentTimeMillis() - st.lastUpdateCheckEpochMs >= AppUpdateManager.AUTO_CHECK_INTERVAL_MS
        if (st.autoCheckUpdates && due) {
            checkForUpdates(manual = false)
        }
    }

    // 数据时光机：每日首次打开后在 IO 线程尝试留存一份当前状态；失败静默（repo 内记录日志），不阻塞首帧，不新增提醒/网络/权限
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                repo.ensureDailyAutoBackupIfNeeded()
            } catch (_: Exception) {
                // 自动备份失败不影响正常使用
            }
        }
    }

    fun syncWidgetsAndReminders() {
        effectsSignal.tryEmit(Unit)
    }

    fun copyShareCode(code: String) {
        clipboard.setText(AnnotatedString(code))
        showToast("已复制课表分享码，直接粘贴发给同班同学即可")
    }

    fun importShareCode(raw: String, jumpToSchedule: Boolean = false) {
        val result = repo.importScheduleShareCode(raw)
        result.onSuccess { count ->
            // 新导入的课表不应被后台仍在跑的同步结果覆盖。
            cancelHostSync()
            syncWidgetsAndReminders()
            if (jumpToSchedule) currentTab = 0
            showToast("导入成功：已导入 $count 条课程并同步校历")
        }.onFailure { err ->
            showToast(err.message ?: "分享码导入失败")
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
                        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            }
        }
    }

    fun exportScheduleImage(weekNumber: Int) {
        val snap = snapshot
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ScheduleImageExporter.exportWeekScheduleImageAndShare(context, snap, weekNumber)
                }
                when {
                    !res.ok -> showToast("当前没有课程可生成图片，请先同步课表")
                    res.savedToGallery -> showToast("高清课表图已保存至手机相册（Pictures/海屿空间）")
                    else -> showToast("已生成第 $weekNumber 周高清课表图")
                }
            } catch (e: Exception) {
                showToast("生成课表图失败：${e.message}")
            }
        }
    }

    fun exportIcsAsync() {
        val snap = snapshot
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    IcsExporter.exportToIcsAndShare(context, snap)
                }
                if (!ok) showToast("当前没有可导出的课程，请先同步课表")
            } catch (e: Exception) {
                showToast("导出日历失败：${e.message}")
            }
        }
    }

    fun exportFullBackupAsync() {
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    repo.exportFullBackupAndShare(context)
                }
                if (ok) showToast("已生成全量备份文件，可保存本地或发给自己换机还原")
            } catch (e: Exception) {
                showToast("导出备份失败：${e.message}")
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
            val inspection = withContext(Dispatchers.IO) { repo.inspectFullBackupJson(rawJson) }
            inspection.onSuccess { summary ->
                if (!summary.isRecoverable) {
                    showToast("备份文件中没有可恢复的数据")
                } else {
                    pendingBackupRestore = PendingBackupRestore(rawJson, displayName, summary)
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
                        // 边读边计数，超过 5MB 立即放弃；不要先把超大文件全部读进内存。
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > 5 * 1024 * 1024) {
                                return@withContext Result.failure<String>(
                                    IllegalArgumentException("备份文件过大（超过 5MB）")
                                )
                            }
                            out.write(buffer, 0, read)
                        }
                        Result.success(out.toByteArray().toString(Charsets.UTF_8))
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

    fun applyFullBackupRestore(rawJson: String, allowSettingsOnlyOverwrite: Boolean = false) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    repo.importFullBackupJson(
                        rawJson,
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
    }

    fun applyUndoSafetySnapshot() {
        scope.launch {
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
        scope.launch {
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

    // Zero-WebView Native Background Quick Refresh (0ms UI jank, ~0MB extra RAM!)
    fun triggerQuickRefreshSchedule() {
        val syncToken = beginHostSync() ?: return
        showToast("正在快速刷新课表...")
        val snap = snapshot
        val preferred = when (nativeEngine.lastReadyChannel) {
            SyncChannel.ON_CAMPUS -> SyncChannel.ON_CAMPUS
            SyncChannel.WEBVPN -> SyncChannel.WEBVPN
            else -> if (snap.settings.preferOffCampusChannel) SyncChannel.WEBVPN else SyncChannel.ON_CAMPUS
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = nativeEngine.quickRefreshCourses(
                    context = context,
                    preferredChannel = preferred,
                    savedYear = snap.settings.lastSyncYearCode,
                    savedSem = snap.settings.lastSyncSemesterCode,
                    savedTermLabel = snap.settings.academicYearLabel,
                    preferLegacyWfw = false
                )
                when (outcome) {
                    is QuickRefreshNativeOutcome.Success -> {
                        isJwLoggedIn = true
                        if (outcome.channel == SyncChannel.WEBVPN && (!snap.settings.preferOffCampusChannel || snap.settings.preferLegacyWfw)) {
                            repo.updateSettings { it.copy(preferOffCampusChannel = true, preferLegacyWfw = false) }
                        }
                        val diff = GdouNativeSyncEngine.summarizeCourseRefreshDiff(
                            previousCourses = snap.courses,
                            nextCourses = outcome.courses,
                            practiceCount = outcome.practiceCourses.size
                        )
                        val detected = repo.replaceSyncedCourses(
                            courses = outcome.courses,
                            semesterStartDate = outcome.startDate,
                            totalWeeks = outcome.totalWeeks,
                            academicYearLabel = outcome.termLabel,
                            yearCode = outcome.yearCode,
                            semesterCode = outcome.semesterCode,
                            detectedCampusId = outcome.detectedCampusId,
                            practiceCourses = outcome.practiceCourses
                        )
                        syncWidgetsAndReminders()
                        val campusChanged = detected != null && detected != snap.settings.campus
                        showToast(
                            if (campusChanged) "${diff.message} · 已切换「${detected!!.label}」作息"
                            else diff.message
                        )
                    }
                    is QuickRefreshNativeOutcome.NeedsLogin -> {
                        isJwLoggedIn = false
                        if (outcome.isWebVpnDenied) {
                            repo.updateSettings { it.copy(preferOffCampusChannel = true, preferLegacyWfw = false) }
                        }
                        externalAuthTrigger = ExternalAuthTrigger(
                            nonce = externalAuthTrigger.nonce + 1,
                            channel = outcome.channel,
                            resumeUrl = outcome.resumeUrl,
                            reason = outcome.reason,
                            isMfa = outcome.isMfa,
                            isWebVpnDenied = outcome.isWebVpnDenied,
                            autoQuickRefreshAfterLogin = true
                        )
                        syncRequestedMode = 0
                        syncModeNonce++
                        currentTab = 1
                        showToast(outcome.reason)
                    }
                    is QuickRefreshNativeOutcome.Error -> {
                        showToast(outcome.message)
                    }
                }
            } finally {
                endHostSync(syncToken)
            }
        }
        activeSyncJob = job
        job.start()
    }

    // 桌面长按快捷方式：只做导航 / 触发一次现有入口，不新增任何直接数据写入或网络逻辑。
    // 放到 HaiyuTheme 之前，确保主题/Content 重建不会重复消费；消费后立即通知 Activity 清空。
    LaunchedEffect(shortcutRequest) {
        when (shortcutRequest) {
            AppShortcut.ADD_DDL -> {
                academicRequestedSubTab = 0
                academicSubTabNonce++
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
            null -> Unit
        }
        if (shortcutRequest != null) onShortcutConsumed()
    }

    HaiyuTheme(
        palette = snapshot.settings.themePalette,
        darkModeOption = snapshot.settings.darkMode
    ) { isDark ->
        LaunchedEffect(isDark) {
            onSystemBarThemeChanged(isDark)
        }

        // Smooth Predictive-Back friendly navigation: Back from Sync/Academic/Settings returns to Schedule
        BackHandler(enabled = currentTab != 0 && activeWebSheetSession == null) {
            currentTab = 0
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                snackbarHost = {
                    if (activeWebSheetSession == null) {
                        SnackbarHost(snackbarHostState) { data ->
                            Snackbar(
                                snackbarData = data,
                                shape = RoundedCornerShape(14.dp),
                                containerColor = if (isDark) Color(0xFF1F2D2B) else MaterialTheme.colorScheme.inverseSurface,
                                contentColor = if (isDark) Color(0xFFE2EEEC) else MaterialTheme.colorScheme.inverseOnSurface,
                                actionColor = if (isDark) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.inversePrimary
                            )
                        }
                    }
                },
                bottomBar = {
                    Column {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.28f else 0.42f)
                        )
                        NavigationBar {
                            tabs.forEachIndexed { idx, tab ->
                                NavigationBarItem(
                                    selected = currentTab == idx,
                                    onClick = { currentTab = idx },
                                    icon = {
                                        if (idx == 3 && (availableUpdate != null || legacyInstall != null)) {
                                            BadgedBox(badge = { Badge() }) {
                                                Icon(tab.icon, contentDescription = tab.label)
                                            }
                                        } else {
                                            Icon(tab.icon, contentDescription = tab.label)
                                        }
                                    },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                    }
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
                        animationSpec = tween(durationMillis = 150),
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
                            onOpenWebSheet = { req, onAuthDone, onDismissed ->
                                activeWebSheetSession = ActiveWebSheetSession(
                                    request = req,
                                    onAuthCompleted = onAuthDone,
                                    onDismissed = onDismissed
                                )
                            },
                            onLoginStateChanged = { isJwLoggedIn = it },
                            onUpdateChannelPrefs = { offCampus, desktopUa, legacyWfw ->
                                repo.updateSettings {
                                    it.copy(
                                        preferOffCampusChannel = offCampus,
                                        preferDesktopUa = desktopUa,
                                        preferLegacyWfw = legacyWfw
                                    )
                                }
                            },
                            onToggleFavoriteBuilding = { campus, building ->
                                val added = repo.toggleFavoriteBuilding(campus, building)
                                showToast(if (added) "已置顶常去教学楼「$building」" else "已取消置顶「$building」")
                            },
                            onToggleFavoriteClassroom = { campus, building, room, seats, type ->
                                val added = repo.toggleFavoriteClassroom(campus, building, room, seats, type)
                                showToast(if (added) "已收藏自习教室「$room」" else "已取消收藏「$room」")
                            },
                            onCoursesSynced = { courses, startDate, totalWeeks, termLabel, yearCode, semCode, detectedCampusId, practiceCourses ->
                                val detected = repo.replaceSyncedCourses(
                                    courses = courses,
                                    semesterStartDate = startDate,
                                    totalWeeks = totalWeeks,
                                    academicYearLabel = termLabel,
                                    yearCode = yearCode,
                                    semesterCode = semCode,
                                    detectedCampusId = detectedCampusId,
                                    practiceCourses = practiceCourses
                                )
                                syncWidgetsAndReminders()
                                detected
                            },
                            onGradesSynced = { grades, levelExams ->
                                lastGradeSkipReason = null
                                repo.replaceSyncedGrades(grades, levelExams)
                            },
                            onExamsSynced = { exams ->
                                repo.replaceSyncedExams(exams)
                                syncWidgetsAndReminders()
                            },
                            onGradeSkipReasonChanged = { reason ->
                                lastGradeSkipReason = reason
                            },
                            onShowMessage = { msg ->
                                val skipMatch = Regex("成绩跳过\\(([^)]+)\\)").find(msg)
                                if (skipMatch != null) {
                                    lastGradeSkipReason = skipMatch.groupValues[1].trim()
                                }
                                showToast(msg)
                            },
                            onOpenCampusServices = { showCampusServicesSheet = true },
                            onOpenShareCode = { showGlobalShareCodeDialog = true },
                            onOpenFeedback = { extraBrief ->
                                feedbackSyncContext = feedbackContextWithCrash(extraBrief)
                                showGlobalFeedbackDialog = true
                            },
                            onSyncFinishedJumpSchedule = { currentTab = 0 },
                            onSyncFinishedJumpAcademic = { subTab ->
                                academicRequestedSubTab = subTab
                                academicSubTabNonce++
                                currentTab = 2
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
                                onSelectCampus = { campus ->
                                    repo.updateSettings { it.copy(campus = campus) }
                                    syncWidgetsAndReminders()
                                    showToast("已切换至${campus.label}作息规则")
                                },
                                onLoadDemoData = {
                                    cancelHostSync()
                                    repo.loadDemoData()
                                    syncWidgetsAndReminders()
                                    showToast("已加载${snapshot.settings.campus.label}示例课表、作业、成绩与考场")
                                },
                                onToggleShowNonCurrentWeek = {
                                    val next = !snapshot.settings.showNonCurrentWeekCourses
                                    repo.updateSettings { it.copy(showNonCurrentWeekCourses = next) }
                                    showToast(if (next) "已显示非本周课程" else "已隐藏非本周课程（仅看本周）")
                                },
                                onSaveCourse = { course ->
                                    repo.upsertCourse(course)
                                    syncWidgetsAndReminders()
                                    showToast("已保存课程：${course.name}")
                                },
                                onDeleteCourse = { id ->
                                    repo.deleteCourse(id)
                                    syncWidgetsAndReminders()
                                    showToast("已删除该课程")
                                },
                                onRescheduleSingleWeek = { courseId, weekNum, newDay, newStart, newEnd, newLoc ->
                                    val ok = repo.rescheduleSingleWeek(courseId, weekNum, newDay, newStart, newEnd, newLoc)
                                    if (ok) {
                                        syncWidgetsAndReminders()
                                        showToast("已仅调整第 $weekNum 周上课安排，其他周次不受影响")
                                    } else {
                                        showToast("调整失败，请检查该课程周次")
                                    }
                                },
                                onTogglePinConflictCourse = { target, peers ->
                                    val pinned = repo.togglePinConflictCourse(target, peers)
                                    syncWidgetsAndReminders()
                                    showToast(if (pinned) "已置顶显示「${target.name}」" else "已取消置顶「${target.name}」")
                                },
                                onUpdateCourseNote = { courseId, note ->
                                    repo.updateCourseNote(courseId, note)
                                    showToast(if (note.isBlank()) "已清空本课笔记" else "已保存课堂笔记")
                                },
                                onUpdateCourseAttendance = { courseId, absDelta, bonusDelta ->
                                    repo.updateCourseAttendance(courseId, absDelta, bonusDelta)
                                },
                                onAddTask = { task ->
                                    repo.upsertTask(task)
                                    syncWidgetsAndReminders()
                                    showToast("已记入作业 DDL：${task.title}")
                                },
                                onToggleTaskDone = { id ->
                                    repo.toggleTaskDone(id)
                                    syncWidgetsAndReminders()
                                },
                                onExportWeekImage = { weekNum -> exportScheduleImage(weekNum) },
                                onCopyWeekScheduleText = { weekNum ->
                                    val txt = GdouTimeRules.formatWeekScheduleAsText(
                                        courses = snapshot.courses,
                                        weekNumber = weekNum,
                                        campus = snapshot.settings.campus,
                                        termLabel = snapshot.settings.academicYearLabel,
                                        pinnedKeys = snapshot.settings.pinnedConflictKeys.toSet()
                                    )
                                    clipboard.setText(AnnotatedString(txt))
                                    showToast("已复制第 $weekNum 周课表文本，可直接发微信/QQ")
                                },
                                onGetShareCode = { repo.exportScheduleShareCode() },
                                onCopyShareCode = { copyShareCode(it) },
                                onImportShareCode = { importShareCode(it) },
                                onParsePartnerShareCode = { raw -> repo.parseScheduleShareCode(raw) },
                                onSavePartnerProfile = { name, code ->
                                    repo.updateSettings {
                                        it.copy(savedPartnerName = name, savedPartnerCode = code)
                                    }
                                },
                                onShowMessage = { showToast(it) },
                                onApplyHolidayShift = { sw, sd, tw, td, move ->
                                    val count = repo.applyHolidayShift(sw, sd, tw, td, move)
                                    syncWidgetsAndReminders()
                                    if (count > 0) {
                                        showToast("调休成功：已同步调整 $count 节课程")
                                    } else {
                                        showToast("源日期当天没有排课，未执行调休")
                                    }
                                },
                                onOpenEmptyClassroom = {
                                    syncRequestedMode = 1
                                    syncModeNonce++
                                    currentTab = 1
                                },
                                onToggleCompactBanner = {
                                    val next = !snapshot.settings.compactScheduleBanner
                                    repo.updateSettings { it.copy(compactScheduleBanner = next) }
                                    showToast(if (next) "已收起为极简预告条，课表视野更开阔" else "已展开完整下节看板")
                                },
                                onCopyCourseInfo = { summary ->
                                    clipboard.setText(AnnotatedString(summary))
                                    showToast("已复制课程上课时间与教室，可直接发给同学")
                                },
                                onDismissScheduleTips = {
                                    repo.updateSettings { it.copy(dismissedScheduleTips = true) }
                                },
                                onOpenCampusServices = { showCampusServicesSheet = true }
                            )

                            2 -> AcademicScreen(
                                snapshot = snapshot,
                                isDark = isDark,
                                visitNonce = academicVisitNonce,
                                requestedSubTab = academicRequestedSubTab,
                                subTabRequestNonce = academicSubTabNonce,
                                lastGradeSkipReason = lastGradeSkipReason,
                                onSubTabChanged = { sub -> academicRequestedSubTab = sub },
                                onJumpToSync = {
                                    syncRequestedMode = 0
                                    syncModeNonce++
                                    currentTab = 1
                                },
                                onAddTask = { task ->
                                    repo.upsertTask(task)
                                    syncWidgetsAndReminders()
                                    showToast("已保存作业 DDL：${task.title}")
                                },
                                onToggleTaskDone = { id ->
                                    repo.toggleTaskDone(id)
                                    syncWidgetsAndReminders()
                                },
                                onDeleteTask = { id ->
                                    repo.deleteTask(id)
                                    syncWidgetsAndReminders()
                                    showToast("已删除该作业任务")
                                },
                                onClearCompletedTasks = {
                                    val removed = repo.clearCompletedTasks()
                                    syncWidgetsAndReminders()
                                    if (removed > 0) showToast("已清理 $removed 条已完成作业")
                                },
                                onAddGrade = { g ->
                                    repo.upsertGrade(g)
                                    showToast("已加入模拟成绩：${g.courseName}")
                                },
                                onUpdateGrade = { g ->
                                    repo.upsertGrade(g)
                                    showToast("已保存「${g.courseName}」分项成绩明细")
                                },
                                onUpdateCreditTargets = { targets ->
                                    repo.updateSettings { it.copy(creditTargets = targets) }
                                    showToast("已保存毕业目标学分要求")
                                },
                                onDeleteGrade = { id ->
                                    repo.deleteGrade(id)
                                    showToast("已移除该记录")
                                },
                                onAddExam = { ex ->
                                    repo.upsertExam(ex)
                                    syncWidgetsAndReminders()
                                    showToast("已保存考试安排：${ex.courseName}")
                                },
                                onDeleteExam = { id ->
                                    repo.deleteExam(id)
                                    syncWidgetsAndReminders()
                                    showToast("已删除该项")
                                },
                                onToggleExamPin = { id ->
                                    val pinned = repo.toggleExamPin(id)
                                    syncWidgetsAndReminders()
                                    showToast(if (pinned) "已置顶，将优先显示在桌面倒计时组件首行" else "已取消置顶")
                                },
                                onCopyExamsText = {
                                    val txt = GdouTimeRules.formatExamsAsText(
                                        snapshot.exams,
                                        snapshot.settings.academicYearLabel
                                    )
                                    clipboard.setText(AnnotatedString(txt))
                                    showToast("已复制全部考试清单，可直接发微信/QQ")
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
                                onLaunchLegacyApp = {
                                    if (!LegacyPackageDetector.launchLegacyApp(context)) {
                                        showToast("无法打开旧版应用，请从桌面手动打开复制分享码")
                                    }
                                },
                                onOpenLegacyUninstall = {
                                    if (!LegacyPackageDetector.openLegacyAppUninstallSettings(context)) {
                                        showToast("请前往系统设置 → 应用管理卸载旧版「海屿课表」")
                                    }
                                },
                                onOpenGitHubRepo = {
                                    if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.REPO_WEB_URL)) {
                                        showToast("未检测到可用浏览器，仓库地址：${AppUpdateManager.REPO_WEB_URL}")
                                    }
                                },
                                onOpenFeedback = {
                                    feedbackSyncContext = feedbackContextWithCrash(
                                        listOfNotNull(
                                            nativeEngine.formatLastDiagnosticBrief(),
                                            nativeEngine.formatLastPerfProfileBrief()
                                        ).joinToString("\n")
                                    )
                                    showGlobalFeedbackDialog = true
                                },
                                onShareApkFile = {
                                    val ok = AppUpdateManager.shareInstalledApk(
                                        context = context,
                                        versionName = io.github.rex25415.haiyu.schedule.BuildConfig.VERSION_NAME
                                    )
                                    if (!ok) {
                                        showToast("未能调起文件分享，可改用「发下载页链接」或复制直链")
                                    }
                                },
                                onSystemShareApp = {
                                    val shareText = AppUpdateManager.buildAppShareText()
                                    if (!AppUpdateManager.sharePlainText(context, "分享海屿空间给同学", shareText)) {
                                        clipboard.setText(AnnotatedString(shareText))
                                        showToast("已复制推荐文案与下载链接，可直接粘贴发送")
                                    }
                                },
                                onCopyShareAppText = {
                                    clipboard.setText(AnnotatedString(AppUpdateManager.buildAppShareText()))
                                    showToast("已复制推荐文案与下载页链接，直接粘贴发给同学即可")
                                },
                                onCopyDownloadPageLink = {
                                    clipboard.setText(AnnotatedString(AppUpdateManager.DOWNLOAD_PAGE_URL))
                                    showToast("已复制中文多线下载主页链接（免翻 GitHub）")
                                },
                                onCopyDirectApkLink = { url ->
                                    clipboard.setText(AnnotatedString(url))
                                    showToast("已复制国内加速安装包直链")
                                },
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
                                onToggleReminder = { enabled ->
                                    if (!enabled) {
                                        repo.updateSettings { it.copy(reminderEnabled = false) }
                                        ClassReminderScheduler.rescheduleNextReminder(context)
                                        showToast("已关闭提醒")
                                    } else {
                                        onRequestNotificationPermission { granted ->
                                            repo.updateSettings { it.copy(reminderEnabled = granted) }
                                            ClassReminderScheduler.rescheduleNextReminder(context)
                                            if (granted) {
                                                showToast("已开启课前与考前精准提醒")
                                            } else {
                                                showToast("未授予通知权限，无法开启提醒；请在系统设置中允许「海屿空间」发送通知后重试")
                                            }
                                        }
                                    }
                                },
                                onToggleDailyBriefing = { enabled ->
                                    if (!enabled) {
                                        repo.updateSettings { it.copy(dailyBriefingEnabled = false) }
                                        syncWidgetsAndReminders()
                                        showToast("已关闭每日课程简报")
                                    } else {
                                        onRequestNotificationPermission { granted ->
                                            repo.updateSettings { it.copy(dailyBriefingEnabled = granted) }
                                            syncWidgetsAndReminders()
                                            if (granted) {
                                                showToast("已开启每日课程简报，将按设置的时间推送今日安排")
                                            } else {
                                                showToast("未授予通知权限，无法开启每日课程简报")
                                            }
                                        }
                                    }
                                },
                                onTestNotification = {
                                    // Android 13+ 先在系统弹窗拿到通知权限，再真正发通知；不能先发后授权导致静默丢失
                                    onRequestNotificationPermission { granted ->
                                        if (granted) {
                                            ClassReminderScheduler.sendTestNotification(context)
                                            showToast("已发送测试通知，请查看手机通知栏")
                                        } else {
                                            showToast("未授予通知权限，无法发送测试通知")
                                        }
                                    }
                                },
                                onRefreshWidget = {
                                    WidgetScheduleHelper.refreshAllWidgets(context)
                                    ClassReminderScheduler.scheduleMidnightWidgetRefresh(context)
                                    showToast("已立即刷新全部 4 款海屿桌面小组件")
                                },
                                onExportWeekImage = {
                                    val curWeek = GdouTimeRules.calculateCurrentWeek(
                                        snapshot.settings.semesterStartDate,
                                        snapshot.settings.totalWeeks
                                    )
                                    exportScheduleImage(curWeek)
                                },
                                onExportIcs = { exportIcsAsync() },
                                onExportFullBackup = { exportFullBackupAsync() },
                                onExportEncryptedBackup = {
                                    encryptedExportError = null
                                    showEncryptedExportDialog = true
                                },
                                onImportFullBackupUri = { uri -> importFullBackupUri(uri) },
                                onGetShareCode = { repo.exportScheduleShareCode() },
                                onCopyShareCode = { copyShareCode(it) },
                                onImportShareCode = { importShareCode(it) },
                                onLoadDemoData = {
                                    cancelHostSync()
                                    repo.loadDemoData()
                                    syncWidgetsAndReminders()
                                    showToast("已加载示例数据")
                                },
                                onLogoutJwSession = {
                                    cancelHostSync()
                                    nativeEngine.clearAllCookiesAndCache()
                                    try { WebStorage.getInstance().deleteAllData() } catch (_: Throwable) {}
                                    repo.updateSettings { it.copy(preferLegacyWfw = false) }
                                    isJwLoggedIn = false
                                    showToast("已彻底退出教务账号并清除浏览器缓存")
                                },
                                onClearAllData = {
                                    cancelHostSync()
                                    repo.clearAllAcademicData()
                                    syncWidgetsAndReminders()
                                    showToast("已清空所有本地课表、作业、成绩与考场")
                                },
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
                }
            }

            // Full-screen top-level Ephemeral Auth / Original Browser overlay (covers bottom NavigationBar completely;
            // opaque backdrop stays full-bleed behind IME so underlying screens can NEVER bleed through!)
            activeWebSheetSession?.let { session ->
                key(session.request) {
                    EphemeralGdouWebSheet(
                        request = session.request,
                        onAuthCompleted = { authedChannel ->
                            session.onAuthCompleted(authedChannel)
                            activeWebSheetSession = null
                        },
                        onSwitchRequest = { nextReq ->
                            activeWebSheetSession = session.copy(request = nextReq)
                        },
                        onOpenShareCode = {
                            activeWebSheetSession = null
                            showGlobalShareCodeDialog = true
                        },
                        onDomGradesScraped = { grades, levels ->
                            lastGradeSkipReason = null
                            repo.replaceSyncedGrades(grades, levels)
                        },
                        onDomExamsScraped = { exams ->
                            repo.replaceSyncedExams(exams)
                            syncWidgetsAndReminders()
                        },
                        onShowMessage = { showToast(it) },
                        onDismiss = {
                            val wasFullBrowser = session.request.mode == WebSheetMode.FULL_BROWSER
                            activeWebSheetSession = null
                            session.onDismissed(wasFullBrowser)
                        }
                    )
                }
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .padding(bottom = 12.dp)
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = if (isDark) Color(0xFF1F2D2B) else MaterialTheme.colorScheme.inverseSurface,
                        contentColor = if (isDark) Color(0xFFE2EEEC) else MaterialTheme.colorScheme.inverseOnSurface,
                        actionColor = if (isDark) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.inversePrimary
                    )
                }
            }
        }

        if (showCampusServicesSheet) {
            val currentWeek = remember(snapshot.settings.semesterStartDate, snapshot.settings.totalWeeks) {
                GdouTimeRules.calculateCurrentWeek(
                    snapshot.settings.semesterStartDate,
                    snapshot.settings.totalWeeks
                )
            }
            CampusServicesBottomSheet(
                currentWeek = currentWeek,
                totalWeeks = snapshot.settings.totalWeeks,
                semesterStartDate = snapshot.settings.semesterStartDate,
                academicYearLabel = snapshot.settings.academicYearLabel,
                onOpenUrl = { title, url ->
                    val safeUrl = if (CampusOfficialService.isAllowedExternalPortalUrl(url)) {
                        url
                    } else {
                        CampusOfficialService.URL_JWC_NOTICES
                    }
                    if (!AppUpdateManager.openUrlInBrowser(context, safeUrl)) {
                        clipboard.setText(AnnotatedString(safeUrl))
                        showToast("未检测到可用浏览器，已复制「$title」链接")
                    }
                },
                onOpenWebSyncPortal = {
                    syncRequestedMode = 0
                    syncModeNonce++
                    currentTab = 1
                },
                onAddNoticeAsTask = { notice ->
                    pendingNoticeForTask = notice
                },
                onDismiss = { showCampusServicesSheet = false }
            )
        }

        if (showGlobalShareCodeDialog) {
            ScheduleShareCodeDialog(
                shareCode = repo.exportScheduleShareCode(),
                onCopyCode = { copyShareCode(it) },
                onImportCode = { importShareCode(it, jumpToSchedule = true) },
                onDismiss = { showGlobalShareCodeDialog = false }
            )
        }

        if (showGlobalFeedbackDialog) {
            val st = snapshot.settings
            val diagInfo = remember(
                st.campus,
                st.preferOffCampusChannel,
                st.gridRowDensity,
                st.darkMode,
                feedbackSyncContext
            ) {
                val brand = Build.BRAND.orEmpty().trim()
                val model = Build.MODEL.orEmpty().trim()
                val deviceModel = when {
                    brand.isBlank() -> model
                    model.startsWith(brand, ignoreCase = true) -> model
                    else -> "$brand $model".trim()
                }
                AppUpdateManager.buildDiagnosticInfo(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    androidRelease = Build.VERSION.RELEASE ?: "Unknown",
                    sdkInt = Build.VERSION.SDK_INT,
                    campusLabel = st.campus.label,
                    densityLabel = st.gridRowDensity.label,
                    darkModeLabel = st.darkMode.label,
                    deviceModel = deviceModel,
                    channelLabel = if (st.preferOffCampusChannel) "校外 WebVPN" else "校园网直连",
                    recentSyncBrief = feedbackSyncContext
                )
            }
            val feedbackTemplate = remember(diagInfo) {
                AppUpdateManager.buildFeedbackTemplate(diagInfo)
            }
            FeedbackGuideDialog(
                diagnosticInfo = diagInfo,
                onOpenSurvey = {
                    showGlobalFeedbackDialog = false
                    val url = AppUpdateManager.FEEDBACK_SURVEY_URL
                    if (url.isNotBlank() && !AppUpdateManager.openUrlInBrowser(context, url)) {
                        clipboard.setText(AnnotatedString(url))
                        showToast("未检测到浏览器，已复制免登录反馈表链接")
                    }
                },
                onJoinQqGroup = {
                    val qqNum = AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER
                    if (!AppUpdateManager.openQqGroup(context, qqNum, AppUpdateManager.FEEDBACK_QQ_GROUP_JOIN_URL)) {
                        clipboard.setText(AnnotatedString(qqNum))
                        showToast("未唤起 QQ，已复制群号 $qqNum 至剪贴板")
                    }
                },
                onCopyQqGroup = {
                    clipboard.setText(AnnotatedString(AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER))
                },
                onOpenEmailFeedback = {
                    showGlobalFeedbackDialog = false
                    val email = AppUpdateManager.FEEDBACK_EMAIL
                    if (!AppUpdateManager.openEmailFeedback(context, email, BuildConfig.VERSION_NAME, feedbackTemplate)) {
                        clipboard.setText(AnnotatedString(email))
                        showToast("未检测到邮件应用，已复制邮箱地址：$email")
                    }
                },
                onOpenBugReport = {
                    showGlobalFeedbackDialog = false
                    val prefilled = AppUpdateManager.buildBugReportUrl(diagInfo, st.campus.label)
                    if (!AppUpdateManager.openUrlInBrowser(context, prefilled)) {
                        clipboard.setText(AnnotatedString(prefilled))
                        showToast("未检测到浏览器，已复制自动预填反馈链接")
                    }
                },
                onOpenFeatureRequest = {
                    showGlobalFeedbackDialog = false
                    if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.FEATURE_REQUEST_URL)) {
                        clipboard.setText(AnnotatedString(AppUpdateManager.FEATURE_REQUEST_URL))
                        showToast("未检测到浏览器，已复制功能建议页链接")
                    }
                },
                onCopyFeedbackTemplate = {
                    clipboard.setText(AnnotatedString(feedbackTemplate))
                },
                onCopyIssuesUrl = {
                    val target = AppUpdateManager.FEEDBACK_SURVEY_URL.ifBlank { AppUpdateManager.ISSUES_URL }
                    clipboard.setText(AnnotatedString(target))
                    showToast("已复制问题反馈页链接")
                },
                onOpenGitHubRepo = {
                    showGlobalFeedbackDialog = false
                    if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.REPO_WEB_URL)) {
                        showToast("未检测到可用浏览器，仓库地址：${AppUpdateManager.REPO_WEB_URL}")
                    }
                },
                onDismiss = { showGlobalFeedbackDialog = false }
            )
        }

        if (showEncryptedExportDialog) {
            BackupPasswordDialog(
                title = "加密导出全量备份",
                description = "设置一个至少 6 位的密码。备份会用 PBKDF2 + AES-GCM 加密后导出为 .hyenc 文件；密码不会保存到任何地方，忘记后无法恢复此备份。普通明文备份仍可在上方单独导出。",
                confirmLabel = "加密导出",
                requireConfirm = true,
                errorMessage = encryptedExportError,
                isWorking = isEncryptingBackup,
                onDismiss = {
                    if (!isEncryptingBackup) {
                        showEncryptedExportDialog = false
                        encryptedExportError = null
                    }
                },
                onConfirm = { password -> exportEncryptedBackupAsync(password) }
            )
        }

        pendingEncryptedImport?.let { pending ->
            BackupPasswordDialog(
                title = "输入加密备份密码",
                description = "该备份已用密码加密（${pending.displayName?.take(48) ?: "所选文件"}）。密码仅用于本次解密，不会保存到任何地方。",
                confirmLabel = "解密并查看内容",
                requireConfirm = false,
                errorMessage = encryptedImportError,
                isWorking = isDecryptingImport,
                onDismiss = {
                    if (!isDecryptingImport) {
                        pendingEncryptedImport = null
                        encryptedImportError = null
                    }
                },
                onConfirm = { password -> confirmEncryptedImport(password) }
            )
        }

        pendingBackupRestore?.let { pending ->
            val displayName = pending.displayName?.takeIf { it.isNotBlank() }?.take(48)
            val backupSummary = pending.summary
            val localSummary = snapshot.backupContentSummary()
            val settingsOnlyWarning = if (backupSummary.isSettingsOnly) {
                "注意：该备份仅含个性化设置，不含课表/成绩/考试/作业；恢复会清空本机现有学业数据。"
            } else null
            AlertDialog(
                onDismissRequest = { pendingBackupRestore = null },
                title = { Text("从备份恢复并覆盖本机数据？") },
                text = {
                    Text(buildString {
                        append("将从${if (displayName != null) "「$displayName」" else "所选备份文件"}恢复，并替换本机现有数据。\n")
                        append("备份内容：${backupSummary.summaryText()}。\n")
                        if (localSummary.totalAcademicCount > 0) {
                            append("本机现有：课表 ${localSummary.courseCount} 条、成绩 ${localSummary.gradeCount} 门、")
                            append("考试 ${localSummary.examCount} 场、作业 ${localSummary.taskCount} 项。\n")
                        }
                        if (settingsOnlyWarning != null) {
                            append(settingsOnlyWarning).append('\n')
                        }
                        append("建议先导出当前全量备份；确认后会先保存操作前快照，可在「设置 → 桌面小组件与数据备份」撤销上一次批量覆盖。")
                    })
                },
                confirmButton = {
                    Button(
                        onClick = {
                            pendingBackupRestore = null
                            cancelHostSync()
                            applyFullBackupRestore(
                                pending.rawJson,
                                allowSettingsOnlyOverwrite = backupSummary.isSettingsOnly
                            )
                        }
                    ) { Text(if (backupSummary.isSettingsOnly) "仍然覆盖" else "确认恢复") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingBackupRestore = null }) { Text("取消") }
                }
            )
        }

        if (showUndoSafetyConfirm) {
            val safetyInfo = safetySnapshotInfo
            AlertDialog(
                onDismissRequest = { showUndoSafetyConfirm = false },
                title = { Text("撤销上次批量覆盖？") },
                text = {
                    if (safetyInfo == null) {
                        Text("自动快照已被清理或读取失败，无法撤销。可改用「导出全量备份」中的历史文件恢复。")
                    } else {
                        Text(
                            "将把本机数据恢复到「${safetyInfo.reason.ifBlank { "上次批量操作" }}」之前的状态。\n" +
                                "快照内容：${safetyInfo.summaryText}。\n" +
                                "当前对课表、成绩、考试、作业与设置所做的未备份修改将被替换；撤销成功后这份自动快照会被消费，不能重复撤销。"
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showUndoSafetyConfirm = false
                            if (safetyInfo != null) {
                                cancelHostSync()
                                applyUndoSafetySnapshot()
                            }
                        },
                        enabled = safetyInfo != null
                    ) { Text("确认撤销") }
                },
                dismissButton = {
                    TextButton(onClick = { showUndoSafetyConfirm = false }) { Text("取消") }
                }
            )
        }

        pendingAutoBackupRestore?.let { pending ->
            val targetInfo = pending.info
            val diff = pending.diff
            AlertDialog(
                onDismissRequest = {
                    pendingAutoBackupRestore = null
                    showAutoBackupSheet = true
                },
                title = { Text("从数据时光机恢复？") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "将把本机数据恢复到 ${formatAutoBackupTime(targetInfo.savedAtMs)} 保存的「${targetInfo.reason.ifBlank { "自动快照" }}」。"
                        )
                        Text(
                            "恢复前会自动把当前状态另存为「$AUTO_BACKUP_REASON_BEFORE_RESTORE」，目标快照本身不会被删除。"
                        )
                        Text("恢复后会改变：", fontWeight = FontWeight.SemiBold)
                        diff.highlightLines(limit = 6).forEach { line ->
                            Text("· $line", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        pendingAutoBackupRestore = null
                        showAutoBackupSheet = false
                        cancelHostSync()
                        applyRestoreAutoBackup(targetInfo)
                    }) { Text("确认恢复") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingAutoBackupRestore = null
                        showAutoBackupSheet = true
                    }) { Text("取消") }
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
            QuickAddTaskDialog(
                availableCourses = remember(snapshot.courses) { snapshot.courses.map { it.name }.distinct() },
                initialTitle = notice.title.removePrefix("关于").take(40),
                initialNote = "${notice.categoryLabel}${if (notice.date.isNotBlank()) "（${notice.date}）" else ""}\n官网原文：${notice.url}",
                dialogTitleOverride = "从教务公告创建 DDL 提醒",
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
                    repo.updateSettings { it.copy(ignoredUpdateVersion = ver) }
                    showToast("已忽略 v$ver 自动弹窗（随时可在「设置 → 应用更新」手动升级）")
                },
                onShowMessage = { showToast(it) }
            )
        }

        val activeLegacy = legacyInstall
        if (showLegacyDialog && activeLegacy != null) {
            val hasMigrated = snapshot.courses.isNotEmpty()
            val legacyVer = activeLegacy.versionName.removePrefix("v").removePrefix("V")
            AlertDialog(
                onDismissRequest = {
                    showLegacyDialog = false
                    repo.updateSettings { it.copy(legacyCleanupDismissed = true) }
                },
                title = { Text("检测到旧版海屿课表（v$legacyVer）") },
                text = {
                    Text(
                        text = if (hasMigrated) {
                            "因 v2.8.0 起升级开源协议并迁移独立应用标识（现已升级为「海屿空间」），无法直接覆盖旧版图标。\n\n检测到海屿空间已同步课表，你可以直接前往系统页面安全卸载旧版（卸载旧版不会影响当前的任何数据）。"
                        } else {
                            "因 v2.8.0 起升级开源协议并迁移独立应用标识（现已升级为「海屿空间」），无法直接覆盖旧版，桌面目前会有两个图标。\n\n建议先在海屿空间同步教务（或打开旧版复制「同班分享码」导入），确认课表无误后再卸载旧版。"
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showLegacyDialog = false
                            repo.updateSettings { it.copy(legacyCleanupDismissed = true) }
                            if (!LegacyPackageDetector.openLegacyAppUninstallSettings(context)) {
                                showToast("请前往系统设置 → 应用管理卸载旧版「海屿课表」")
                            }
                        }
                    ) { Text("去卸载旧版") }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showLegacyDialog = false
                            repo.updateSettings { it.copy(legacyCleanupDismissed = true) }
                            if (!hasMigrated) {
                                LegacyPackageDetector.launchLegacyApp(context)
                            }
                        }
                    ) { Text(if (hasMigrated) "稍后再说" else "先打开旧版") }
                }
            )
        }
    }
}
