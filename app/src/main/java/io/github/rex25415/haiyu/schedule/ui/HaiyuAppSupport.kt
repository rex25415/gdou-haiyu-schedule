package io.github.rex25415.haiyu.schedule.ui

import android.content.Context
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.rex25415.haiyu.schedule.data.AutoBackupDiff
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.ui.components.WebSheetRequest
import io.github.rex25415.haiyu.schedule.util.CrashLog

/**
 * 根编排层（HaiyuApp）专用的纯数据结构与无状态 helper。
 *
 * 这里只放不持有 Compose 状态、不产生副作用的逻辑，便于单测与复用；
 * 状态本身仍由 HaiyuApp 持有：值通过参数传入，修改通过回调写回。
 */

internal data class NavTab(
    val label: String,
    val icon: ImageVector
)

/** 根级持有的网页登录 / 完整浏览器会话（Auth 与完整浏览器共用一套全屏覆盖层）。 */
internal data class ActiveWebSheetSession(
    val request: WebSheetRequest,
    val onAuthCompleted: (SyncChannel) -> Unit,
    val onDismissed: (wasFullBrowser: Boolean) -> Unit
)

/** 已解析、等待用户确认的全量备份恢复。 */
internal data class PendingBackupRestore(
    val rawJson: String,
    val displayName: String?,
    val summary: BackupContentSummary
)

/** 已读取差异、等待用户确认的「数据时光机」自动快照恢复。 */
internal data class PendingAutoBackupRestore(
    val info: AutoBackupInfo,
    val diff: AutoBackupDiff
)

/** 已识别为加密备份（.hyenc）、等待输入密码的导入。 */
internal data class PendingEncryptedImport(
    val raw: String,
    val displayName: String?
)

/**
 * 拼装反馈上下文：用户附言 + 最近一次崩溃日志（若有）。
 * 崩溃日志在调用时读取（与原 root 内联实现一致），不提前缓存。
 */
internal fun feedbackContextWithCrash(context: Context, base: String?): String? {
    val crash = CrashLog.readForFeedback(context)
    return listOfNotNull(base?.takeIf { it.isNotBlank() }, crash)
        .joinToString("\n\n")
        .ifBlank { null }
}

/** 从同步状态消息中解析「成绩跳过(xxx)」里的跳过原因；没有则返回 null。 */
internal fun extractGradeSkipReason(message: String): String? {
    val skipMatch = Regex("成绩跳过\\(([^)]+)\\)").find(message)
    return skipMatch?.groupValues?.get(1)?.trim()
}

/** 旧版安装提示里的版本号（去掉可能带上的 v/V 前缀）。 */
internal fun legacyVersionLabel(versionName: String): String =
    versionName.removePrefix("v").removePrefix("V")

/**
 * 全量备份覆盖确认弹窗正文（纯文本拼装，文案与原 root 完全一致）。
 * [displayName] 为所选文件的展示名；[backupSummary] 为备份内容摘要；
 * [localSummary] 为本机当前数据摘要。
 */
internal fun buildFullBackupRestoreMessage(
    displayName: String?,
    backupSummary: BackupContentSummary,
    localSummary: BackupContentSummary
): String {
    val shownName = displayName?.takeIf { it.isNotBlank() }?.take(48)
    val settingsOnlyWarning = if (backupSummary.isSettingsOnly) {
        "注意：该备份仅含个性化设置，不含课表/成绩/考试/作业；恢复会清空本机现有学业数据。"
    } else null
    return buildString {
        append("将从${if (shownName != null) "「$shownName」" else "所选备份文件"}恢复，并替换本机现有数据。\n")
        append("备份内容：${backupSummary.summaryText()}。\n")
        if (localSummary.totalAcademicCount > 0) {
            append("本机现有：课表 ${localSummary.courseCount} 条、成绩 ${localSummary.gradeCount} 门、")
            append("考试 ${localSummary.examCount} 场、作业 ${localSummary.taskCount} 项。\n")
        }
        if (settingsOnlyWarning != null) {
            append(settingsOnlyWarning).append('\n')
        }
        append("建议先导出当前全量备份；确认后会先保存操作前快照，可在「设置 → 桌面小组件与数据备份」撤销上一次批量覆盖。")
    }
}
