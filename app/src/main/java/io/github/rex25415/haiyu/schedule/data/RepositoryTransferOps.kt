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
internal class RepositoryTransferCoordinator(
    private val stateLock: Any,
    private val currentState: () -> AppDataSnapshot,
    private val persist: (AppDataSnapshot) -> Unit,
    private val saveSafetySnapshot: (String) -> Unit,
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
     * 只读解析备份内容摘要：不修改状态、不落盘，供 UI 在让用户确认覆盖前展示“备份里有什么”。
     */
    fun inspectFullBackupJson(rawJson: String): Result<BackupContentSummary> {
        return try {
            val cleaned = rawJson.trim()
            if (cleaned.isEmpty()) return Result.failure(IllegalArgumentException("备份文件为空"))
            val decoded = RepositoryJson.storage.decodeFromString(AppDataSnapshot.serializer(), cleaned)
            Result.success(decoded.backupContentSummary())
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
        return try {
            // 重活（JSON 解码、摘要校验、迁移）都在锁外完成
            val cleaned = rawJson.trim()
            if (cleaned.isEmpty()) return Result.failure(IllegalArgumentException("备份文件为空"))
            val decoded = RepositoryJson.storage.decodeFromString(AppDataSnapshot.serializer(), cleaned)
            val summary = decoded.backupContentSummary()
            if (!summary.isRecoverable) {
                return Result.failure(IllegalArgumentException("备份文件中没有可恢复的数据"))
            }
            val migrated = migrateAppSnapshot(decoded)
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
                val restored = migrated.copy(
                    courses = assignStableCourseColors(migrated.courses),
                    settings = migrated.settings.copy(
                        scheduleBgFileName = current.settings.scheduleBgFileName,
                        settingsVersion = maxOf(SNAPSHOT_SETTINGS_VERSION, migrated.settings.settingsVersion)
                    ),
                    // 旧版本全量备份没有 archivedTimetables 字段（解码为空）：不要清空本机已有历史学期档案；
                    // 备份里带档案时跟随备份恢复。
                    archivedTimetables = resolveArchivedTimetablesForRestore(
                        currentArchives = current.archivedTimetables,
                        backupArchives = migrated.archivedTimetables
                    )
                )
                saveSafetySnapshot("恢复全量备份")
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

    fun exportScheduleShareCode(): String? {
        val bundle = currentState().buildShareableScheduleBundle() ?: return null
        return RepositoryJson.compact.encodeToString(bundle)
    }

    fun parseScheduleShareCode(raw: String): Result<ScheduleShareBundle> {
        return try {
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
            Result.success(bundle)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("分享码格式有误：${e.message}"))
        }
    }

    fun importScheduleShareCode(raw: String): Result<Int> {
        val parsed = parseScheduleShareCode(raw)
        val bundle = parsed.getOrElse { return Result.failure(it) }
        // 分享码解析在锁外；应用导入（替换课程/清空调课历史/保留学期档案）与安全快照在同一临界区
        return synchronized(stateLock) {
            val current = currentState()
            val next = applyScheduleShareBundle(current, bundle)
            saveSafetySnapshot("导入同班分享码")
            resetTermSwitchSuppression()
            persist(next)
            Result.success(next.courses.size)
        }
    }
}
