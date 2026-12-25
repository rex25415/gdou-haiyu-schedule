package io.github.rex25415.haiyu.schedule.ui

import android.content.Context
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.rex25415.haiyu.schedule.data.AutoBackupDiff
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.data.PreparedFullBackup
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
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
    val onDismissed: (wasFullBrowser: Boolean, webVpnDenied: Boolean) -> Unit
)

/** 已解析规范化、等待用户确认的全量备份恢复（R6：仅持有 PreparedFullBackup，不再保留 rawJson 原文）。 */
internal data class PendingBackupRestore(
    val prepared: PreparedFullBackup,
    val displayName: String?
) {
    val summary: BackupContentSummary get() = prepared.summary
}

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

/**
 * 一次同步完成后的结果摘要（纯数据，可提升到根层保存）：
 * 长同步跑在根作用域，切走「教务」Tab 后页面组合会被销毁；把这个摘要留在根层，
 * 非活跃时用 toast 提示完整摘要，回到教务页时仍能弹出同一套结果对话框（含查看成绩/考试/课表跳转）。
 */
data class SyncCompletionResult(
    /** 引擎摘要，例如「同步完成：课表 24 条 · 成绩 8 门 · 考试 3 场」；也用于按 " · " 拆成弹窗 bullet。 */
    val summaryText: String,
    /** 成绩变化摘要（「成绩有更新：…」），无变化或首次同步该学期时为 null。 */
    val gradeDigest: String? = null,
    /** 本次实际同步模式："all" / "courses" / "grades" / "exams"。 */
    val mode: String = "all",
    /**
     * 本次同步是否真正成功写入了真实课表（全量/指定学期同步里课表模块成功）。
     * 全量同步可能「课表失败、成绩/考试成功」仍带摘要返回；此时脚注不得声称已应用作息规则/刷新小组件。
     */
    val coursesApplied: Boolean = true
) {
    /** 结果弹窗与完成提示共用的完整摘要：摘要文本 + 成绩变化摘要（各自非空才拼接）。 */
    val fullSummary: String
        get() = listOfNotNull(
            summaryText.trim().takeIf { it.isNotEmpty() },
            gradeDigest?.trim()?.takeIf { it.isNotEmpty() }
        ).joinToString(" · ")
}

/**
 * 同步完成后的轻提示文案（纯函数）：
 * - [detailVisible] = true 表示当前正展示结果对话框（含成绩变化摘要），不再重复 toast，返回 null；
 * - [detailVisible] = false（用户已切走教务 Tab / 页面不在）时必须带完整 [summaryText] 摘要
 *   与 [gradeDigest]（「成绩有更新：新增 N 门…」），不再只提示「同步完成，数据已离线保存」；
 * - 摘要与 digest 都为空时回退到原有兜底文案。
 */
internal fun syncCompletedMessage(summaryText: String, gradeDigest: String?, detailVisible: Boolean): String? {
    if (detailVisible) return null
    return SyncCompletionResult(summaryText = summaryText, gradeDigest = gradeDigest).fullSummary
        .ifEmpty { "同步完成，数据已离线保存" }
}

/**
 * 同步结果弹窗底部脚注（纯函数，按本次实际同步模式说明落库结果）：
 * - 全量 `all` / 仅课表 `courses`：仅当 [coursesApplied] 为 true（真实课表已落库）才说明已应用当前校区作息
 *   并刷新桌面小组件；部分成功（课表模块失败）改为准确说明数据已保存、课表未更新；
 * - 仅成绩 `grades`：只保存成绩与绩点（等级考是否更新以结果 bullet 的「等级考未获取」提示为准），
 *   不声称已应用作息规则或刷新小组件；
 * - 仅考试 `exams`：只保存考试安排，同样不改课表/作息/小组件；
 * - 其他未知模式：仅说明数据已保存，不超出实际能力承诺。
 */
internal fun syncCompletionFooter(mode: String, campusLabel: String, coursesApplied: Boolean = true): String = when (mode) {
    "all", "courses" -> if (coursesApplied) {
        "已自动应用「$campusLabel」作息规则并刷新桌面小组件。"
    } else {
        "本次同步的数据已保存到本机；课表未更新，作息规则与桌面小组件未改动。"
    }
    "grades" -> "成绩与绩点已保存到本机；课表与作息规则未改动。"
    "exams" -> "考试安排已保存到本机；课表与作息规则未改动。"
    else -> "本次同步的数据已保存到本机。"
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
        append("建议先导出当前全量备份；确认后会先保存操作前快照，可在「设置 → 外观、备份与关于 → 桌面小组件与数据备份」撤销上一次批量覆盖。")
    }
}

/** 「加载示例课表」二次确认的三段文案；[isDestructive] 为 true 时表示会覆盖真实学业数据。 */
internal data class DemoLoadConfirmCopy(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val isDestructive: Boolean
)

/**
 * 纯判断：当前是否已有任何学业数据（决定「加载示例」用非破坏性文案还是强警示）。
 * 必须与 `loadDemoData()` 实际会清空的真实数据集合对齐：除当前学期课程/实践/等级考/成绩/考试/作业外，
 * 还包括历史学期档案 `archivedTimetables`、调课动态 `syncEvents` 与留存的调课记录
 * `settings.courseWeekMoves`。否则「只有历史档案/调课记录」的用户会被误导为「不会影响任何真实数据」
 * 并被清掉（Critic round-3 P1、第 12 轮 D12-2）。只统计确有学业含义的字段，不把全部设置算作学业数据。
 */
internal fun hasAnyAcademicData(snapshot: AppDataSnapshot): Boolean =
    snapshot.courses.isNotEmpty() || snapshot.practiceCourses.isNotEmpty() ||
        snapshot.grades.isNotEmpty() || snapshot.levelExams.isNotEmpty() ||
        snapshot.exams.isNotEmpty() || snapshot.tasks.isNotEmpty() ||
        snapshot.archivedTimetables.isNotEmpty() || snapshot.syncEvents.isNotEmpty() ||
        snapshot.settings.courseWeekMoves.isNotEmpty()

/**
 * 示例态判定（P1-3）：只认持久化标记 [AppSettings.demoDataActive]（loadDemoData 置 true，
 * 真实同步/分享码导入/清空学业数据时置 false）。不再从用户可编辑的 academicYearLabel 推断——
 * 否则真实学期名含「示例课表」会误出「退出示例」并清空真实学业数据。
 */
internal fun isDemoSchedule(snapshot: AppDataSnapshot): Boolean =
    snapshot.settings.demoDataActive

/**
 * 空态（无课程/成绩/考试/DDL 等任何学业数据）加载示例时，用非破坏性文案：
 * 没有数据可覆盖、也没有操作前快照可撤销，不应再问「用示例数据覆盖当前数据？」或要求先导出备份。
 * 一旦已有真实数据，保持原有强警示（会替换课程/成绩/考试/DDL 并重置学期）。
 */
internal fun demoLoadConfirmCopy(snapshot: AppDataSnapshot): DemoLoadConfirmCopy {
    return if (!hasAnyAcademicData(snapshot)) {
        DemoLoadConfirmCopy(
            title = "加载示例课表体验？",
            message = "将载入示例课程、成绩、考场与作业 DDL 供离线浏览，并把学期设为示例（20 周）。" +
                "示例只保存在本机，不联网、不上传，不会影响任何真实数据。\n\n" +
                "之后可直接登录教务同步自己的课表，或在「设置 → 外观、备份与关于 → 桌面小组件与数据备份」清空示例。",
            confirmLabel = "加载示例",
            isDestructive = false
        )
    } else {
        DemoLoadConfirmCopy(
            title = "用示例数据覆盖当前数据？",
            message = "加载示例课表会替换现有的课程、实践课、等级考、成绩、考试、作业 DDL 与历史学期档案，并重置学期设置。" +
                "建议先返回「设置 → 外观、备份与关于 → 桌面小组件与数据备份」导出全量备份；确认后会自动保存操作前快照，" +
                "可在「设置 → 外观、备份与关于 → 桌面小组件与数据备份」撤销上一次批量覆盖。",
            confirmLabel = "仍要加载示例",
            isDestructive = true
        )
    }
}

/** 退出示例前的二次确认文案（只清空示例数据，回到首次使用的欢迎页）。 */
internal data class DemoExitConfirmCopy(
    val title: String,
    val message: String,
    val confirmLabel: String
)

internal fun demoExitConfirmCopy(): DemoExitConfirmCopy = DemoExitConfirmCopy(
    title = "退出示例并返回欢迎页？",
    message = "将清空示例课表、示例成绩、示例考场与示例作业 DDL，并回到首次使用的欢迎页。" +
        "只影响本机示例数据，不会联网、不会上传；示例期间自己手动添加的课程与已同步的真实成绩/考试/DDL 会保留。" +
        "之后可重新加载示例或直接登录教务同步自己的课表。",
    confirmLabel = "退出示例"
)
