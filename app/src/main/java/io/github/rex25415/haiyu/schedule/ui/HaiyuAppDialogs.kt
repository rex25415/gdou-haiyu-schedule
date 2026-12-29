package io.github.rex25415.haiyu.schedule.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_BEFORE_RESTORE
import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotInfo
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.ui.components.BackupPasswordDialog
import io.github.rex25415.haiyu.schedule.ui.components.CampusServicesBottomSheet
import io.github.rex25415.haiyu.schedule.ui.components.FeedbackGuideDialog
import io.github.rex25415.haiyu.schedule.ui.components.QuickAddTaskDialog
import io.github.rex25415.haiyu.schedule.ui.components.formatAutoBackupTime
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.LegacyInstallInfo

/**
 * 根级自足 Dialog / Sheet 编组（HaiyuApp 的尾部对话框区）。
 *
 * 约定：
 * - 本文件不持有任何 Compose 状态；需要展示的值以参数传入，状态变更/业务动作通过回调交回 root。
 * - 必需的业务顺序（先收起 Sheet 再弹确认、取消时回到列表、是否允许在加密中关闭等）仍由 HaiyuApp 的回调决定，
 *   这里只负责原样调用，确保 Snackbar / Dialog 时序不变。
 * - `remember` 仅用于与原内联实现相同的纯派生值（当前周、反馈诊断串、公告课程候选），键保持相同。
 */

/** 校园服务 Bottom Sheet：当前周、公告来源与「去同步」回调由 root 提供。 */
@Composable
internal fun HaiyuCampusServicesDialog(
    totalWeeks: Int,
    semesterStartDate: String,
    academicYearLabel: String,
    onOpenWebSyncPortal: () -> Unit,
    onAddNoticeAsTask: (CampusNoticeItem) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenClassTimetableWeb: (() -> Unit)? = null,
    onFetchPortalMessages: (suspend () -> Result<List<io.github.rex25415.haiyu.schedule.sync.PortalMessageItem>>)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val currentWeek = remember(semesterStartDate, totalWeeks) {
        GdouTimeRules.calculateCurrentWeek(semesterStartDate, totalWeeks)
    }
    CampusServicesBottomSheet(
        currentWeek = currentWeek,
        totalWeeks = totalWeeks,
        semesterStartDate = semesterStartDate,
        academicYearLabel = academicYearLabel,
        onOpenUrl = { title, url ->
            val safeUrl = if (CampusOfficialService.isAllowedExternalPortalUrl(url)) {
                url
            } else {
                CampusOfficialService.URL_JWC_NOTICES
            }
            if (!AppUpdateManager.openUrlInBrowser(context, safeUrl)) {
                clipboard.setText(AnnotatedString(safeUrl))
                onShowMessage("未检测到可用浏览器，已复制「$title」链接")
            }
        },
        onOpenWebSyncPortal = onOpenWebSyncPortal,
        onAddNoticeAsTask = onAddNoticeAsTask,
        onDismiss = onDismiss,
        onCopyPhone = { label, phone ->
            clipboard.setText(AnnotatedString(phone))
            onShowMessage("已复制「$label」电话 $phone（App 不会自动拨号）")
        },
        onOpenClassTimetableWeb = onOpenClassTimetableWeb,
        onFetchPortalMessages = onFetchPortalMessages
    )
}

/** 全局问题反馈弹窗：诊断串与反馈模板的派生 remember 键与原实现一致，全部跳转/复制动作在内部完成。 */
@Composable
internal fun HaiyuGlobalFeedbackDialog(
    settings: AppSettings,
    syncContext: String?,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val st = settings
    val diagInfo = remember(
        st.campus,
        st.preferOffCampusChannel,
        st.gridRowDensity,
        st.darkMode,
        syncContext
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
            recentSyncBrief = syncContext
        )
    }
    val feedbackTemplate = remember(diagInfo) {
        AppUpdateManager.buildFeedbackTemplate(diagInfo)
    }
    FeedbackGuideDialog(
        diagnosticInfo = diagInfo,
        onOpenSurvey = {
            onDismiss()
            val url = AppUpdateManager.FEEDBACK_SURVEY_URL
            if (url.isNotBlank() && !AppUpdateManager.openUrlInBrowser(context, url)) {
                clipboard.setText(AnnotatedString(url))
                onShowMessage("未检测到浏览器，已复制免登录反馈表链接")
            }
        },
        onJoinQqGroup = {
            val qqNum = AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER
            if (!AppUpdateManager.openQqGroup(context, qqNum, AppUpdateManager.FEEDBACK_QQ_GROUP_JOIN_URL)) {
                clipboard.setText(AnnotatedString(qqNum))
                onShowMessage("未唤起 QQ，已复制群号 $qqNum 至剪贴板")
            }
        },
        onCopyQqGroup = {
            clipboard.setText(AnnotatedString(AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER))
        },
        onOpenEmailFeedback = {
            onDismiss()
            val email = AppUpdateManager.FEEDBACK_EMAIL
            if (!AppUpdateManager.openEmailFeedback(context, email, BuildConfig.VERSION_NAME, feedbackTemplate)) {
                clipboard.setText(AnnotatedString(email))
                onShowMessage("未检测到邮件应用，已复制邮箱地址：$email")
            }
        },
        onOpenBugReport = {
            onDismiss()
            val prefilled = AppUpdateManager.buildBugReportUrl(diagInfo, st.campus.label)
            if (!AppUpdateManager.openUrlInBrowser(context, prefilled)) {
                clipboard.setText(AnnotatedString(prefilled))
                onShowMessage("未检测到浏览器，已复制自动预填反馈链接")
            }
        },
        onOpenFeatureRequest = {
            onDismiss()
            if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.FEATURE_REQUEST_URL)) {
                clipboard.setText(AnnotatedString(AppUpdateManager.FEATURE_REQUEST_URL))
                onShowMessage("未检测到浏览器，已复制功能建议页链接")
            }
        },
        onCopyFeedbackTemplate = {
            clipboard.setText(AnnotatedString(feedbackTemplate))
        },
        onCopyIssuesUrl = {
            val target = AppUpdateManager.FEEDBACK_SURVEY_URL.ifBlank { AppUpdateManager.ISSUES_URL }
            clipboard.setText(AnnotatedString(target))
            onShowMessage("已复制问题反馈页链接")
        },
        onOpenGitHubRepo = {
            onDismiss()
            if (!AppUpdateManager.openUrlInBrowser(context, AppUpdateManager.REPO_WEB_URL)) {
                onShowMessage("未检测到可用浏览器，仓库地址：${AppUpdateManager.REPO_WEB_URL}")
            }
        },
        onDismiss = onDismiss
    )
}

/** 加密导出全量备份（设置密码）。[isWorking] 时禁止关闭的守卫仍由 root 的 onDismiss 决定。 */
@Composable
internal fun HaiyuEncryptedExportDialog(
    errorMessage: String?,
    isWorking: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    BackupPasswordDialog(
        title = "加密导出全量备份",
        description = "设置一个至少 6 位的密码。备份会用 PBKDF2 + AES-GCM 加密后导出为 .hyenc 文件；密码不会保存到任何地方，忘记后无法恢复此备份。普通明文备份仍可在上方单独导出。",
        confirmLabel = "加密导出",
        requireConfirm = true,
        errorMessage = errorMessage,
        isWorking = isWorking,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

/** 加密备份导入：输入密码后解密并查看内容。 */
@Composable
internal fun HaiyuEncryptedImportDialog(
    displayName: String?,
    errorMessage: String?,
    isWorking: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    BackupPasswordDialog(
        title = "输入加密备份密码",
        description = "该备份已用密码加密（${displayName?.take(48) ?: "所选文件"}）。密码仅用于本次解密，不会保存到任何地方。",
        confirmLabel = "解密并查看内容",
        requireConfirm = false,
        errorMessage = errorMessage,
        isWorking = isWorking,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

/** 全量备份覆盖本机前的二次确认（纯文案由 [buildFullBackupRestoreMessage] 生成）。 */
@Composable
internal fun HaiyuFullBackupRestoreDialog(
    pending: PendingBackupRestore,
    localSummary: BackupContentSummary,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val backupSummary = pending.summary
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        title = { Text("从备份恢复并覆盖本机数据？") },
        text = {
            Text(buildFullBackupRestoreMessage(pending.displayName, backupSummary, localSummary))
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(if (backupSummary.isSettingsOnly) "仍然覆盖" else "确认恢复")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 撤销上一次批量覆盖前的确认；快照缺失时禁用确认按钮。 */
@Composable
internal fun HaiyuUndoSafetyDialog(
    safetyInfo: SafetySnapshotInfo?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = "撤销上次批量覆盖？",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            if (safetyInfo == null) {
                Text("自动快照已被清理或读取失败，无法撤销。可改用「导出全量备份」中的历史文件恢复。")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "将本机数据恢复到「${safetyInfo.reason.ifBlank { "上次批量操作" }}」之前的状态。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "快照内容",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = safetyInfo.summaryText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Text(
                        text = "当前未备份的修改将被替换；撤销后此快照会被消费，不可重复撤销。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = safetyInfo != null,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) { Text("确认撤销") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 「数据时光机」自动快照恢复前的差异确认。关闭与取消都由 root 的回调负责回到列表。 */
@Composable
internal fun HaiyuAutoBackupRestoreDialog(
    pending: PendingAutoBackupRestore,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val targetInfo = pending.info
    val diff = pending.diff
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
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
            Button(onClick = onConfirm) { Text("确认恢复") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 从教务公告创建 DDL 提醒：预填标题/备注，并把可选课程候选的派生 remember 保留在原可见性下。 */
@Composable
internal fun HaiyuNoticeTaskDialog(
    notice: CampusNoticeItem,
    courses: List<CourseItem>,
    onDismiss: () -> Unit,
    onSave: (TodoTaskItem) -> Unit
) {
    val availableCourses = remember(courses) { courses.map { it.name }.distinct() }
    QuickAddTaskDialog(
        availableCourses = availableCourses,
        initialTitle = notice.title.removePrefix("关于").take(40),
        initialNote = "${notice.categoryLabel}${if (notice.date.isNotBlank()) "（${notice.date}）" else ""}\n官网原文：${notice.url}",
        dialogTitleOverride = "从教务公告创建 DDL 提醒",
        onDismiss = onDismiss,
        onSave = onSave
    )
}

/** 检测到旧版（cn.gdou.haiyu.schedule）时的迁移/卸载引导。 */
@Composable
internal fun HaiyuLegacyInstallDialog(
    legacy: LegacyInstallInfo,
    hasMigrated: Boolean,
    onDismissed: () -> Unit,
    onOpenUninstall: () -> Unit,
    onOpenLegacyApp: () -> Unit
) {
    val legacyVer = legacyVersionLabel(legacy.versionName)
    AlertDialog(
        onDismissRequest = onDismissed,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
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
                    onDismissed()
                    onOpenUninstall()
                }
            ) { Text("去卸载旧版") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismissed()
                    if (!hasMigrated) {
                        onOpenLegacyApp()
                    }
                }
            ) { Text(if (hasMigrated) "稍后再说" else "先打开旧版") }
        }
    )
}

/**
 * 退出教务账号 / 清除登录缓存的二次确认（设置「关于」与教务页溢出菜单共用）：
 * - 只清登录态与网页缓存；本机课表、成绩、DDL 等学业数据不受影响；
 * - 取消无副作用；确认键用错误色，文案不再说「彻底」。
 */
@Composable
internal fun HaiyuLogoutConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        title = { Text("退出教务账号并清除登录缓存？") },
        text = {
            Text(
                "将清除本机保存的教务登录态、Cookie 与网页缓存；课表、成绩、作业 DDL 等本地数据不受影响。\n\n" +
                    "下次同步教务时需要重新登录，校外使用 WebVPN 可能需要企业微信扫码或二次验证。"
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) { Text("退出并清除") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
