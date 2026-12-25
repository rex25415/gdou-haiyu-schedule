package io.github.rex25415.haiyu.schedule.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 全量备份导出/加密分享/摘要解析/覆盖恢复与同班分享码导入导出的编排。
 *
 * 并发边界：JSON 解码、迁移与校验在 [stateLock] 外完成；只有“重读当前状态 → 安全快照 → persist”这一段
 * 在 AppRepository 传入的同一把 [stateLock] 内执行，且仍通过 [persist] 进入同一单线程落盘队列。
 */
/**
 * R6：全量备份预检后的中间产物（仅保留规范化快照与摘要，不持有原始 JSON 原文）。
 * 供确认弹窗到实际恢复之间复用，避免第二次完整解码与全字段规范化。
 */
internal class PreparedFullBackup(
    internal val snapshot: AppDataSnapshot,
    val summary: BackupContentSummary
)

internal class RepositoryTransferCoordinator(
    private val stateLock: Any,
    private val currentState: () -> AppDataSnapshot,
    private val persist: (AppDataSnapshot) -> Unit,
    private val saveSafetySnapshot: (String, Boolean) -> Unit,
    private val resetTermSwitchSuppression: () -> Unit
) {
    /**
     * 导出全量本地换机备份（课表 + 作业 DDL + 成绩 + 考试 + 设置，纯离线无账号密码）
     */
    fun exportFullBackupAndShare(context: Context): Boolean {
        val current = currentState()
        val sanitized = current.copy(
            settings = current.settings.copy(scheduleBgFileName = "")
        )
        val text = RepositoryJson.pretty.encodeToString(sanitized)
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
        val backupFile = File(exportDir, "海屿空间全量备份_$stamp.json")
        backupFile.writeText(text, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            backupFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "海屿空间全量备份 ($stamp)")
            clipData = ClipData.newRawUri("海屿空间全量备份.json", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "保存或发送全量备份文件").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        return true
    }

    /**
     * 加密导出全量备份：明文字符串只在内存中生成并立即用用户密码加密，写盘的只有密文文件。
     * 文件名后缀 .hyenc，UI 导入时会按 HAIYU_BACKUP_ENC_V1 头自动识别并询问密码。
     */
    fun exportEncryptedBackupAndShare(context: Context, password: String): Boolean {
        val current = currentState()
        val sanitized = current.copy(
            settings = current.settings.copy(scheduleBgFileName = "")
        )
        val text = RepositoryJson.pretty.encodeToString(sanitized)
        val encrypted = encryptBackup(text, password).getOrElse { err ->
            throw IllegalArgumentException(err.message ?: "备份加密失败")
        }
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
        val backupFile = File(exportDir, "海屿空间加密备份_$stamp.hyenc")
        backupFile.writeText(encrypted, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            backupFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "海屿空间加密全量备份 ($stamp)")
            clipData = ClipData.newRawUri("海屿空间加密备份.hyenc", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "保存或发送加密全量备份文件").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        return true
    }

    /**
     * 预检并缓存规范化后的全量备份（R6）：不修改状态、不落盘，结果可直接交给 [importPreparedFullBackup]。
     */
    fun prepareFullBackupJson(rawJson: String): Result<PreparedFullBackup> {
        return try {
            val normalized = decodeAndNormalizeFullBackupJson(rawJson).getOrElse { return Result.failure(it) }
            Result.success(
                PreparedFullBackup(
                    snapshot = normalized,
                    summary = normalized.backupContentSummary()
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("备份文件格式无效：${e.message ?: "解析失败"}"))
        }
    }

    /**
     * 只读解析备份内容摘要：不修改状态、不落盘，供 UI 在让用户确认覆盖前展示“备份里有什么”。
     * 与 [importFullBackupJson] 共用同一解码 + 校验/规范化入口（[prepareFullBackupJson]）。
     */
    fun inspectFullBackupJson(rawJson: String): Result<BackupContentSummary> =
        prepareFullBackupJson(rawJson).map { it.summary }

    /**
     * 使用 [prepareFullBackupJson] 已解码规范化的结果直接恢复，不再二次解码或规范化（R6）。
     */
    fun importPreparedFullBackup(
        prepared: PreparedFullBackup,
        allowSettingsOnlyOverwrite: Boolean = false
    ): Result<String> {
        return try {
            val summary = prepared.summary
            if (!summary.isRecoverable) {
                return Result.failure(IllegalArgumentException("备份文件中没有可恢复的数据"))
            }
            val migrated = migrateAppSnapshot(prepared.snapshot)
            // 当前摘要校验、安全快照、persist 必须在同一临界区，避免与设置/壁纸等写入互相覆盖
            return synchronized(stateLock) {
                val current = currentState()
                val currentSummary = current.backupContentSummary()
                if (summary.isSettingsOnly && !allowSettingsOnlyOverwrite && currentSummary.totalAcademicCount > 0) {
                    return@synchronized Result.failure(
                        IllegalArgumentException(
                            "该备份仅含个性化设置、不含课表/成绩/考试/作业，恢复会清空本机现有学业数据，已取消。"
                        )
                    )
                }
                // 与撤销/数据时光机共用同一恢复策略：保留当前壁纸引用、抬升版本号、
                // 旧备份缺历史档案时保留本机档案、备份带档案时跟随备份恢复。
                val restored = RestorePolicy.plan(current, migrated)
                // 示例态下恢复全量备份不覆盖「加载示例前」的单槽撤销快照；多版本自动快照仍照常另存。
                saveSafetySnapshot("恢复全量备份", shouldSaveUndoSnapshotBeforeBulkOverwrite(current))
                resetTermSwitchSuppression()
                persist(restored)
                Result.success(
                    "已恢复：课表 ${restored.courses.size} 条 · 实践 ${restored.practiceCourses.size} 条 · " +
                        "等级考 ${restored.levelExams.size} 项 · 作业 ${restored.tasks.size} 项 · " +
                        "成绩 ${restored.grades.size} 门 · 考试 ${restored.exams.size} 场"
                )
            }
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("备份文件格式无效：${e.message ?: "解析失败"}"))
        }
    }

    /**
     * 恢复全量备份。默认拒绝“仅含个性化设置”的备份去覆盖有学业数据的本机（会把课表/成绩/考试/作业清空）；
     * UI 展示 [inspectFullBackupJson] 摘要并取得用户明确同意后，可传 allowSettingsOnlyOverwrite = true。
     */
    fun importFullBackupJson(
        rawJson: String,
        allowSettingsOnlyOverwrite: Boolean = false
    ): Result<String> {
        val prepared = prepareFullBackupJson(rawJson).getOrElse { return Result.failure(it) }
        return importPreparedFullBackup(prepared, allowSettingsOnlyOverwrite)
    }

    fun exportScheduleShareCode(): String? {
        val bundle = currentState().buildShareableScheduleBundle() ?: return null
        return RepositoryJson.compact.encodeToString(bundle)
    }

    fun parseScheduleShareCode(raw: String): Result<ScheduleShareBundle> {
        return try {
            if (raw.length > IMPORT_MAX_SHARE_CODE_CHARS) {
                return Result.failure(
                    IllegalArgumentException(
                        "分享码过长（超过 ${IMPORT_MAX_SHARE_CODE_CHARS / (1024 * 1024)} MB 上限），已拒绝读取"
                    )
                )
            }
            val cleaned = raw.trim()
            val startIdx = cleaned.indexOf('{')
            val endIdx = cleaned.lastIndexOf('}')
            if (startIdx < 0 || endIdx <= startIdx) {
                return Result.failure(IllegalArgumentException("未识别到有效的海屿课表分享码"))
            }
            val bundle = RepositoryJson.compact.decodeFromString(
                ScheduleShareBundle.serializer(),
                cleaned.substring(startIdx, endIdx + 1)
            )
            if (bundle.courses.isEmpty()) {
                return Result.failure(IllegalArgumentException("分享码中不包含课程数据"))
            }
            // 统一校验/规范化：format 白名单、开学日、totalWeeks、周次/节次/星期、move、长度与数量上限。
            val normalized = normalizeScheduleShareBundle(bundle).getOrElse { return Result.failure(it) }
            if (normalized.courses.isEmpty()) {
                return Result.failure(IllegalArgumentException("分享码中的课程均无有效周次，已拒绝导入"))
            }
            Result.success(normalized)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("分享码格式有误：${e.message}"))
        }
    }

    fun importScheduleShareCode(raw: String): Result<Int> {
        val parsed = parseScheduleShareCode(raw)
        val bundle = parsed.getOrElse { err ->
            // B-11（方案 B）：保留 parseScheduleShareCode 原返回契约，仅在面向 UI 的导入失败分支剥离输入片段。
            val sanitized = err.message.orEmpty()
                .substringBefore("JSON input:")
                .substringBefore("Current input:")
                .trim()
                .ifEmpty { "分享码格式有误，请检查是否复制完整后重试" }
            return Result.failure(IllegalArgumentException(sanitized))
        }
        // 分享码解析在锁外；应用导入（替换课程/清空调课历史/保留学期档案）与安全快照在同一临界区
        return synchronized(stateLock) {
            val current = currentState()
            val next = applyScheduleShareBundle(current, bundle)
            // 示例态下导入分享码不覆盖「加载示例前」的单槽撤销快照；多版本自动快照仍照常另存。
            saveSafetySnapshot("导入同班分享码", shouldSaveUndoSnapshotBeforeBulkOverwrite(current))
            resetTermSwitchSuppression()
            persist(next)
            Result.success(next.courses.size)
        }
    }
}
