package io.github.rex25415.haiyu.schedule.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_CHANNEL_ID
import io.github.rex25415.haiyu.schedule.ui.isDeviceSecureNow
import io.github.rex25415.haiyu.schedule.ui.demoLoadConfirmCopy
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
import io.github.rex25415.haiyu.schedule.update.SignatureVerificationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialColophon
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialPageTitleBlock
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * v6 Coastal Editorial 设置首页：一屏 5 组可展开的刊物目录 / 偏好索引（默认全部折叠、一次只展开一组）。
 * 页头是潮汐小签 + serif「设置」刊头；目录卡为暖纸底 + 发丝线，行首是 serif 序号 01–05。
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
    val appContext = remember(context) { context.applicationContext }
    val lifecycleOwner = LocalLifecycleOwner.current
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    // K-23 / CB-12：证书 SHA-256 验签与 5 项系统权限/安全 IPC 移到 Dispatchers.IO，
    // 进程内缓存最近一次结果消除切回设置 Tab 时的首帧闪烁。
    var signatureInfo by remember { mutableStateOf(cachedAppSignatureResult) }
    val initialSysState = remember { cachedSettingsSystemState }
    var exactAlarmGranted by remember { mutableStateOf(initialSysState?.exactAlarmGranted ?: true) }
    var notificationsEnabled by remember { mutableStateOf(initialSysState?.notificationsEnabled ?: true) }
    var classReminderChannelImportance by remember { mutableStateOf(initialSysState?.classReminderChannelImportance) }
    var dailyBriefingChannelImportance by remember { mutableStateOf(initialSysState?.dailyBriefingChannelImportance) }
    // 折叠摘要要如实反映应用锁是否真的在保护：设备没有安全锁屏时应用锁处于 fail-open（不拦截）。
    var deviceLockSecure by remember { mutableStateOf(initialSysState?.deviceLockSecure ?: true) }
    LaunchedEffect(appContext) {
        if (signatureInfo == null) {
            val verified = withContext(Dispatchers.IO) {
                AppSignatureVerifier.verifyCurrentApp(appContext)
            }
            cachedAppSignatureResult = verified
            signatureInfo = verified
        }
    }
    LaunchedEffect(lifecycleOwner, appContext) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val state = withContext(Dispatchers.IO) {
                readSettingsSystemState(appContext)
            }
            cachedSettingsSystemState = state
            exactAlarmGranted = state.exactAlarmGranted
            notificationsEnabled = state.notificationsEnabled
            classReminderChannelImportance = state.classReminderChannelImportance
            dailyBriefingChannelImportance = state.dailyBriefingChannelImportance
            deviceLockSecure = state.deviceLockSecure
        }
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
            contentPadding = PaddingValues(
                start = HaiyuEditorial.PageHorizontal,
                end = HaiyuEditorial.PageHorizontal,
                top = 8.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
        ) {
            item(key = "settings_header") {
                // Coastal Editorial 章首页眉：潮汐小签 + serif 标题，版本/上次同步收为一条小 caption。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EditorialPageTitleBlock(
                            overline = "海屿空间 · 偏好",
                            title = "设置",
                            modifier = Modifier.weight(1f)
                        )
                        HaiyuTideMark(
                            modifier = Modifier
                                .padding(end = 2.dp)
                                .width(56.dp)
                                .height(20.dp),
                            color = MaterialTheme.colorScheme.primary,
                            alpha = 0.38f,
                            strokeWidth = 1.2.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    // 副标题精简：只留版本号 + 上次同步（不再铺一整行 all-campus 长文案）。
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height(HaiyuEditorial.Hairline)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "海屿空间 v${BuildConfig.VERSION_NAME}" +
                                if (settings.lastSyncTime.isNotBlank()) " · 上次同步 ${settings.lastSyncTime}" else "",
                            style = HaiyuEditorial.Meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 重要提示（更新 / 旧版卸载）仍放在目录之前，折叠不影响其可见性。
            if (availableUpdate != null) {
                item(key = "settings_update") {
                    EditorialCard(
                        shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(HaiyuEditorial.CardRadius))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "查看新版本更新",
                                onClick = onOpenUpdateDialog
                            )
                    ) {
                        Column(modifier = Modifier.padding(HaiyuEditorial.CardPadding)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                EditorialOverline(text = "新版本 · 可更新")
                                Spacer(modifier = Modifier.weight(1f))
                                HaiyuTideMark(
                                    modifier = Modifier
                                        .width(40.dp)
                                        .height(14.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    alpha = 0.45f,
                                    strokeWidth = 1.1.dp
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "发现新版本 v${availableUpdate.versionName}",
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontSize = 20.sp,
                                            lineHeight = 26.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "点击即可应用内一键下载升级，保留全部课表与作业记录",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = onOpenUpdateDialog,
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text("立即更新", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }

            if (legacyInstall != null) {
                item(key = "settings_legacy") {
                    EditorialCard(
                        shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                        border = BorderStroke(
                            HaiyuEditorial.Hairline,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(HaiyuEditorial.CardPadding)) {
                            val legacyVer = legacyInstall.versionName.removePrefix("v").removePrefix("V")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                EditorialOverline(
                                    text = "旧版提醒",
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "检测到旧版（v$legacyVer）仍留在手机上",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = 19.sp,
                                    lineHeight = 25.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (snapshot.courses.isEmpty()) {
                                    "因 v2.8.0 起迁移独立应用标识，建议先打开旧版复制「同班分享码」导入海屿空间，确认课表就绪后再卸载旧版。"
                                } else {
                                    "海屿空间数据已就绪！点下方按钮可直接前往系统页安全卸载旧版图标（不影响当前数据）。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            if (snapshot.courses.isEmpty()) {
                                // 1.3× 大字号下自动改为上下堆叠整行按钮，避免「前往卸载旧版」被挤裁。
                                SettingsResponsiveButtonRow(
                                    first = { buttonModifier ->
                                        OutlinedButton(
                                            onClick = onLaunchLegacyApp,
                                            modifier = buttonModifier,
                                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) {
                                            Text("打开旧版", fontSize = 12.sp, maxLines = 1)
                                        }
                                    },
                                    second = { buttonModifier ->
                                        Button(
                                            onClick = onOpenLegacyUninstall,
                                            modifier = buttonModifier,
                                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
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
                                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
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
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 像刊物目录页的栏头：小眉题 + 发丝线 + 条目数。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 2.dp, end = 2.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EditorialOverline(
                            text = "目录",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(HaiyuEditorial.Hairline)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "${SettingsCategory.entries.size.toString().padStart(2, '0')} 组偏好",
                            style = HaiyuEditorial.Meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    EditorialCard(
                        shape = SETTINGS_DIRECTORY_CARD_SHAPE,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(
                            HaiyuEditorial.Hairline,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                        )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SettingsCategory.entries.forEachIndexed { index, category ->
                                val expanded = isSettingsCategoryExpanded(expandedCategoryKey, category)
                                SettingsCategoryDirectoryRow(
                                    category = category,
                                    summary = settingsCategorySummary(
                                        category = category,
                                        settings = settings,
                                        autoBackupCount = autoBackupCount,
                                        deviceLockSecure = deviceLockSecure
                                    ),
                                    expanded = expanded,
                                    onToggle = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        expandedCategoryKey = toggledSettingsCategoryKey(expandedCategoryKey, category)
                                    }
                                )
                                AnimatedVisibility(
                                    visible = expanded,
                                    enter = expandVertically(
                                        animationSpec = HaiyuMotion.accordionSpring(reducedMotion)
                                    ) + fadeIn(
                                        animationSpec = if (reducedMotion) {
                                            snap()
                                        } else {
                                            tween(
                                                durationMillis = HaiyuMotion.DurationStandard,
                                                delayMillis = 40,
                                                easing = HaiyuMotion.TideEaseOut
                                            )
                                        }
                                    ),
                                    exit = shrinkVertically(
                                        animationSpec = if (reducedMotion) {
                                            snap()
                                        } else {
                                            tween(durationMillis = 200, easing = HaiyuMotion.TideEaseInOut)
                                        }
                                    ) + fadeOut(
                                        animationSpec = if (reducedMotion) {
                                            snap()
                                        } else {
                                            tween(durationMillis = 110, easing = HaiyuMotion.TideExit)
                                        }
                                    )
                                ) {
                                    when (category) {
                                        SettingsCategory.SCHEDULE_DISPLAY -> ScheduleDisplayCategoryBody(
                                            settings = settings,
                                            onUpdateSettings = onUpdateSettings
                                        )
                                        SettingsCategory.REMINDERS -> RemindersCategoryBody(
                                            snapshot = snapshot,
                                            settings = settings,
                                            exactAlarmGranted = exactAlarmGranted,
                                            notificationsEnabled = notificationsEnabled,
                                            classReminderChannelImportance = classReminderChannelImportance,
                                            dailyBriefingChannelImportance = dailyBriefingChannelImportance,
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
                                            autoBackupCount = autoBackupCount,
                                            onOpenAppearance = { showAppearanceSheet = true },
                                            onOpenWidgetsBackup = { showWidgetsBackupSheet = true },
                                            onOpenAboutUpdate = { showAboutUpdateSheet = true },
                                            onOpenFeedback = onOpenFeedback
                                        )
                                    }
                                }
                                if (index != SettingsCategory.entries.lastIndex) {
                                    EditorialHairline(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // SM-01：极轻居中刊尾署名收口，锚定折叠态底部暖纸留白。
            item(key = "settings_colophon") {
                EditorialColophon(
                    versionName = BuildConfig.VERSION_NAME,
                    text = "纯本地运行 · 零广告零中转 · 海屿空间",
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
        // SM-04：顶部 16dp 柔和渐隐遮罩，消除滚动后标题在状态栏下硬切（不拦截触摸）。
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(16.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background,
                            Color.Transparent
                        )
                    )
                )
        )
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
        // U-02 / F6：所有触发根层 Snackbar 或外部弹窗/选择器的入口统一先收起 Sheet，避免窗口叠层遮挡。
        WidgetsBackupWorkbenchSheet(
            onRefreshWidget = {
                showWidgetsBackupSheet = false
                onRefreshWidget()
            },
            onExportIcs = {
                showWidgetsBackupSheet = false
                onExportIcs()
            },
            onExportFullBackup = {
                showWidgetsBackupSheet = false
                onExportFullBackup()
            },
            onExportEncryptedBackup = {
                showWidgetsBackupSheet = false
                onExportEncryptedBackup()
            },
            onLaunchBackupRestore = {
                showWidgetsBackupSheet = false
                backupRestorePicker.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onLoadDemoData = {
                showWidgetsBackupSheet = false
                showLoadDemoConfirm = true
            },
            onRequestClearData = {
                showWidgetsBackupSheet = false
                showClearConfirm = true
            },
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
        // CB-05：验签 IO 尚未返回时也立即弹出 Sheet（传入 null 显示「正在校验签名…」），不静默吞点击。
        AboutUpdateWorkbenchSheet(
            settings = settings,
            signatureInfo = signatureInfo,
            availableUpdate = availableUpdate,
            isCheckingUpdate = isCheckingUpdate,
            updateStatusSummary = updateStatusSummary,
            onCheckForUpdates = onCheckForUpdates,
            onOpenUpdateDialog = {
                showAboutUpdateSheet = false
                onOpenUpdateDialog()
            },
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
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = {
                Text(
                    "编辑学期名称与总周数",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            },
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
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = {
                Text(
                    "确认清空本地学术数据？",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            },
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
        // 与课表空态共用同一套文案：没有任何学业数据时不再说「覆盖当前数据」，有真实数据保持强警示。
        val demoCopy = demoLoadConfirmCopy(snapshot)
        AlertDialog(
            onDismissRequest = { showLoadDemoConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = {
                Text(
                    demoCopy.title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            },
            text = { Text(demoCopy.message) },
            confirmButton = {
                Button(
                    onClick = {
                        showLoadDemoConfirm = false
                        onLoadDemoData()
                    }
                ) { Text(demoCopy.confirmLabel) }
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

/** K-23 / CB-12：进程内缓存安装包签名验签结果与最近系统权限状态，避免切 Tab 重复 IPC 或首帧跳变。 */
@Volatile
private var cachedAppSignatureResult: SignatureVerificationResult? = null

@Volatile
private var cachedSettingsSystemState: SettingsSystemState? = null

private data class SettingsSystemState(
    val exactAlarmGranted: Boolean,
    val notificationsEnabled: Boolean,
    val classReminderChannelImportance: Int?,
    val dailyBriefingChannelImportance: Int?,
    val deviceLockSecure: Boolean
)

private fun readSettingsSystemState(context: Context): SettingsSystemState = SettingsSystemState(
    exactAlarmGranted = ClassReminderScheduler.canScheduleExactAlarms(context),
    notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled(),
    classReminderChannelImportance = readNotificationChannelImportance(context, ClassReminderScheduler.CHANNEL_ID),
    dailyBriefingChannelImportance = readNotificationChannelImportance(context, DAILY_BRIEFING_CHANNEL_ID),
    deviceLockSecure = isDeviceSecureNow(context)
)

/**
 * 读取某个通知频道当前的 importance（API 26+）；频道尚未创建、或个别 ROM 读取异常时返回 null，
 * 按「不阻止」处理（宁可漏报也不误报红字）。返回 0 即 IMPORTANCE_NONE，表示该通知类别被系统关闭。
 */
private fun readNotificationChannelImportance(context: Context, channelId: String): Int? = try {
    NotificationManagerCompat.from(context).getNotificationChannel(channelId)?.importance
} catch (_: Exception) {
    null
}
