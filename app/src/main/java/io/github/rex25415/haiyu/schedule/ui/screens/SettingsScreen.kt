package io.github.rex25415.haiyu.schedule.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.ui.components.AboutUpdateWorkbenchSheet
import io.github.rex25415.haiyu.schedule.ui.components.AppearanceWorkbenchSheet
import io.github.rex25415.haiyu.schedule.ui.components.BellScheduleReferenceDialog
import io.github.rex25415.haiyu.schedule.ui.components.OemKeepAliveGuideDialog
import io.github.rex25415.haiyu.schedule.ui.components.ShareAppDialog
import io.github.rex25415.haiyu.schedule.ui.components.WidgetsBackupWorkbenchSheet
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppSignatureVerifier
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.LegacyInstallInfo
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * v5 设置首页：一屏 5 组可展开目录（默认全部折叠、一次只展开一组）。
 *
 * 分组顺序按日常高频在前：课表显示 → 提醒与简报 → 应用锁与隐私保护 → 学期与校区 → 外观、备份与关于。
 * 折叠态只显示标题 + 实时摘要；点整行展开后，原有全部开关/分段器/按钮/说明/弹窗/回调原样保留。
 * 展开键用 rememberSaveable 保存（HaiyuApp 的 tab SaveableStateProvider 会在切 tab 后恢复）。
 * 纯逻辑（分组枚举、展开键、摘要）见 SettingsCategoryLogic.kt；展开区内容见 SettingsCategoryParts.kt。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    snapshot: AppDataSnapshot,
    availableUpdate: AppReleaseInfo?,
    legacyInstall: LegacyInstallInfo?,
    isCheckingUpdate: Boolean,
    updateStatusSummary: String?,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onLaunchLegacyApp: () -> Unit,
    onOpenLegacyUninstall: () -> Unit,
    onOpenGitHubRepo: () -> Unit,
    onOpenFeedback: () -> Unit,
    onShareApkFile: () -> Unit = {},
    onSystemShareApp: () -> Unit,
    onCopyShareAppText: () -> Unit,
    onCopyDownloadPageLink: () -> Unit,
    onCopyDirectApkLink: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    isImportingWallpaper: Boolean = false,
    wallpaperStatus: Pair<Boolean, String>? = null,
    onClearWallpaperStatus: () -> Unit = {},
    onPickWallpaperUri: (Uri) -> Unit,
    onClearWallpaper: () -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onToggleDailyBriefing: (Boolean) -> Unit = {},
    onTestNotification: () -> Unit,
    onRefreshWidget: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onExportWeekImage: () -> Unit = {},
    onExportIcs: () -> Unit,
    onExportFullBackup: () -> Unit,
    onExportEncryptedBackup: () -> Unit = {},
    onImportFullBackupUri: (Uri) -> Unit,
    @Suppress("UNUSED_PARAMETER") onGetShareCode: () -> String? = { null },
    @Suppress("UNUSED_PARAMETER") onCopyShareCode: (String) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onImportShareCode: (String) -> Unit = {},
    onLoadDemoData: () -> Unit,
    onLogoutJwSession: () -> Unit,
    onClearAllData: () -> Unit,
    onOpenCampusServices: () -> Unit = {},
    safetySnapshotSummary: String? = null,
    onUndoLastBulkAction: () -> Unit = {},
    autoBackupCount: Int = 0,
    onOpenAutoBackup: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val signatureInfo = remember { AppSignatureVerifier.verifyCurrentApp(context) }
    var exactAlarmGranted by remember { mutableStateOf(ClassReminderScheduler.canScheduleExactAlarms(context)) }
    var notificationsEnabled by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                exactAlarmGranted = ClassReminderScheduler.canScheduleExactAlarms(context)
                notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val settings = snapshot.settings
    var showDatePicker by remember { mutableStateOf(false) }
    var showTermMetaDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showLoadDemoConfirm by remember { mutableStateOf(false) }
    var showBellRefDialog by remember { mutableStateOf(false) }
    var showOemGuideDialog by remember { mutableStateOf(false) }
    var showShareAppDialog by remember { mutableStateOf(false) }

    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showWidgetsBackupSheet by remember { mutableStateOf(false) }
    var showAboutUpdateSheet by remember { mutableStateOf(false) }

    // 当前展开的分组 storageKey（null = 全部折叠）。默认全部折叠；点不同组自动收起上一组。
    var expandedCategoryKey by rememberSaveable { mutableStateOf(DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY) }

    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickWallpaperUri(uri)
    }
    val wallpaperDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPickWallpaperUri(uri)
    }
    val backupRestorePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportFullBackupUri(uri)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
        ) {
            item(key = "settings_header") {
                Column {
                    Text("设置", style = MaterialTheme.typography.headlineSmall)
                    // 副标题精简：只留版本号 + 上次同步（不再铺一整行 all-campus 长文案）。
                    Text(
                        text = "海屿空间 v${BuildConfig.VERSION_NAME}" +
                            if (settings.lastSyncTime.isNotBlank()) " · 上次同步 ${settings.lastSyncTime}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 重要提示（更新 / 旧版卸载）仍放在目录之前，折叠不影响其可见性。
            if (availableUpdate != null) {
                item(key = "settings_update") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenUpdateDialog() }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "发现新版本 v${availableUpdate.versionName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "点击即可应用内一键下载升级，保留全部课表与作业记录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            Button(
                                onClick = onOpenUpdateDialog,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("立即更新", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            if (legacyInstall != null) {
                item(key = "settings_legacy") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                val legacyVer = legacyInstall.versionName.removePrefix("v").removePrefix("V")
                                Text(
                                    text = "检测到旧版（v$legacyVer）仍留在手机上",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (snapshot.courses.isEmpty()) {
                                    "因 v2.8.0 起迁移独立应用标识，建议先打开旧版复制「同班分享码」导入海屿空间，确认课表就绪后再卸载旧版。"
                                } else {
                                    "海屿空间数据已就绪！点下方按钮可直接前往系统页安全卸载旧版图标（不影响当前数据）。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            if (snapshot.courses.isEmpty()) {
                                // 1.3× 大字号下自动改为上下堆叠整行按钮，避免「前往卸载旧版」被挤裁。
                                SettingsResponsiveButtonRow(
                                    first = { buttonModifier ->
                                        OutlinedButton(
                                            onClick = onLaunchLegacyApp,
                                            modifier = buttonModifier,
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) {
                                            Text("打开旧版", fontSize = 12.sp, maxLines = 1)
                                        }
                                    },
                                    second = { buttonModifier ->
                                        Button(
                                            onClick = onOpenLegacyUninstall,
                                            modifier = buttonModifier,
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) {
                                            Text("前往卸载旧版", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                )
                            } else {
                                Button(
                                    onClick = onOpenLegacyUninstall,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("前往卸载旧版", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // 一屏目录：5 组默认全部折叠；展开/收起带高度+淡入淡出动画，一次最多展开一组。
            item(key = "settings_directory") {
                Card(
                    shape = SETTINGS_DIRECTORY_CARD_SHAPE,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SETTINGS_DIRECTORY_CARD_SHAPE)
                    ) {
                        SettingsCategory.entries.forEachIndexed { index, category ->
                            val expanded = isSettingsCategoryExpanded(expandedCategoryKey, category)
                            SettingsCategoryDirectoryRow(
                                category = category,
                                summary = settingsCategorySummary(category, settings, autoBackupCount),
                                expanded = expanded,
                                onToggle = {
                                    expandedCategoryKey = toggledSettingsCategoryKey(expandedCategoryKey, category)
                                }
                            )
                            AnimatedVisibility(
                                visible = expanded,
                                enter = expandVertically(animationSpec = tween(durationMillis = 220)) +
                                    fadeIn(animationSpec = tween(durationMillis = 180)),
                                exit = shrinkVertically(animationSpec = tween(durationMillis = 200)) +
                                    fadeOut(animationSpec = tween(durationMillis = 120))
                            ) {
                                when (category) {
                                    SettingsCategory.SCHEDULE_DISPLAY -> ScheduleDisplayCategoryBody(
                                        settings = settings,
                                        onUpdateSettings = onUpdateSettings
                                    )
                                    SettingsCategory.REMINDERS -> RemindersCategoryBody(
                                        settings = settings,
                                        exactAlarmGranted = exactAlarmGranted,
                                        notificationsEnabled = notificationsEnabled,
                                        onUpdateSettings = onUpdateSettings,
                                        onToggleReminder = onToggleReminder,
                                        onToggleDailyBriefing = onToggleDailyBriefing,
                                        onTestNotification = onTestNotification,
                                        onOpenOemGuide = { showOemGuideDialog = true }
                                    )
                                    SettingsCategory.PRIVACY_SECURITY -> PrivacySecurityCategoryBody(
                                        settings = settings,
                                        onUpdateSettings = onUpdateSettings
                                    )
                                    SettingsCategory.CAMPUS_TERM -> CampusTermCategoryBody(
                                        settings = settings,
                                        onUpdateSettings = onUpdateSettings,
                                        onOpenDatePicker = { showDatePicker = true },
                                        onOpenTermMeta = { showTermMetaDialog = true },
                                        onOpenBellRef = { showBellRefDialog = true },
                                        onOpenCampusServices = onOpenCampusServices
                                    )
                                    SettingsCategory.APPEARANCE_BACKUP_ABOUT -> AppearanceBackupAboutCategoryBody(
                                        settings = settings,
                                        availableUpdate = availableUpdate,
                                        safetySnapshotSummary = safetySnapshotSummary,
                                        onOpenAppearance = { showAppearanceSheet = true },
                                        onOpenWidgetsBackup = { showWidgetsBackupSheet = true },
                                        onOpenAboutUpdate = { showAboutUpdateSheet = true },
                                        onOpenFeedback = onOpenFeedback
                                    )
                                }
                            }
                            if (index != SettingsCategory.entries.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAppearanceSheet) {
        AppearanceWorkbenchSheet(
            settings = settings,
            isImportingWallpaper = isImportingWallpaper,
            wallpaperStatus = wallpaperStatus,
            onUpdateSettings = onUpdateSettings,
            onPickWallpaper = {
                try {
                    wallpaperPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                } catch (_: Exception) {
                    try {
                        wallpaperDocPicker.launch(arrayOf("image/*"))
                    } catch (_: Exception) {}
                }
            },
            onPickWallpaperFromFiles = {
                try {
                    wallpaperDocPicker.launch(arrayOf("image/*"))
                } catch (_: Exception) {}
            },
            onClearWallpaper = onClearWallpaper,
            onDismiss = {
                onClearWallpaperStatus()
                showAppearanceSheet = false
            }
        )
    }

    if (showWidgetsBackupSheet) {
        WidgetsBackupWorkbenchSheet(
            onRefreshWidget = onRefreshWidget,
            onExportIcs = onExportIcs,
            onExportFullBackup = onExportFullBackup,
            onExportEncryptedBackup = onExportEncryptedBackup,
            onLaunchBackupRestore = {
                backupRestorePicker.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onLoadDemoData = {
                showWidgetsBackupSheet = false
                showLoadDemoConfirm = true
            },
            onRequestClearData = { showClearConfirm = true },
            undoSnapshotSummary = safetySnapshotSummary,
            onUndoLastBulkAction = {
                showWidgetsBackupSheet = false
                onUndoLastBulkAction()
            },
            autoBackupCount = autoBackupCount,
            onOpenAutoBackup = {
                showWidgetsBackupSheet = false
                onOpenAutoBackup()
            },
            onDismiss = { showWidgetsBackupSheet = false }
        )
    }

    if (showAboutUpdateSheet) {
        AboutUpdateWorkbenchSheet(
            settings = settings,
            signatureInfo = signatureInfo,
            availableUpdate = availableUpdate,
            isCheckingUpdate = isCheckingUpdate,
            updateStatusSummary = updateStatusSummary,
            onCheckForUpdates = onCheckForUpdates,
            onOpenUpdateDialog = onOpenUpdateDialog,
            onOpenShareApp = { showShareAppDialog = true },
            onOpenFeedback = onOpenFeedback,
            onOpenGitHubRepo = onOpenGitHubRepo,
            onUpdateSettings = onUpdateSettings,
            onLogoutJwSession = onLogoutJwSession,
            onDismiss = { showAboutUpdateSheet = false }
        )
    }

    if (showDatePicker) {
        val initialMillis = remember(settings.semesterStartDate) {
            GdouTimeRules.parseLocalDate(settings.semesterStartDate)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            val alignedMonday = picked.with(DayOfWeek.MONDAY)
                            val formatted = alignedMonday.format(DateTimeFormatter.ISO_LOCAL_DATE)
                            onUpdateSettings { it.copy(semesterStartDate = formatted) }
                        }
                        showDatePicker = false
                    }
                ) { Text("确定（对齐该周周一）") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTermMetaDialog) {
        var totalWeeksInput by remember { mutableStateOf(settings.totalWeeks.toString()) }
        var termLabelInput by remember { mutableStateOf(settings.academicYearLabel) }

        AlertDialog(
            onDismissRequest = { showTermMetaDialog = false },
            title = { Text("编辑学期名称与总周数") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = termLabelInput,
                        onValueChange = { termLabelInput = it },
                        label = { Text("学期名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = totalWeeksInput,
                        onValueChange = { totalWeeksInput = it.filter(Char::isDigit) },
                        label = { Text("总教学周数 (1-30)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                academicYearLabel = termLabelInput.trim().ifBlank { it.academicYearLabel },
                                totalWeeks = (totalWeeksInput.toIntOrNull() ?: it.totalWeeks).coerceIn(1, 30)
                            )
                        }
                        showTermMetaDialog = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showTermMetaDialog = false }) { Text("取消") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("确认清空本地学术数据？") },
            text = { Text("将清除本地保存的课表、作业 DDL、成绩和考试记录（不会影响学校教务系统里的原始数据，随时可重新同步）。") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllData()
                        showClearConfirm = false
                    }
                ) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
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
                        "建议先返回「换机迁移与本地备份」导出全量备份；确认后会自动保存操作前快照，" +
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

    if (showBellRefDialog) {
        BellScheduleReferenceDialog(
            initialCampus = settings.campus,
            onDismiss = { showBellRefDialog = false }
        )
    }

    if (showOemGuideDialog) {
        OemKeepAliveGuideDialog(
            onDismiss = { showOemGuideDialog = false }
        )
    }

    if (showShareAppDialog) {
        val targetVer = availableUpdate?.versionName ?: BuildConfig.VERSION_NAME
        val directMirrorUrl = remember(targetVer, availableUpdate) {
            AppUpdateManager.buildMirrorApkUrl(targetVer, availableUpdate?.apkDownloadUrl)
        }
        ShareAppDialog(
            targetVersionName = targetVer,
            directMirrorApkUrl = directMirrorUrl,
            onShareApkFile = {
                showShareAppDialog = false
                onShareApkFile()
            },
            onSystemShare = {
                showShareAppDialog = false
                onSystemShareApp()
            },
            onCopyShareText = {
                onCopyShareAppText()
            },
            onCopyDownloadPageUrl = {
                onCopyDownloadPageLink()
            },
            onCopyDirectApkUrl = {
                onCopyDirectApkLink(directMirrorUrl)
            },
            onDismiss = { showShareAppDialog = false }
        )
    }
}
