package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.SyncHistoryChange
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 数据时光机最多保留的自动快照数量；超出时统一淘汰最旧的一份。 */
internal const val AUTO_BACKUP_MAX_COUNT = 12

internal const val AUTO_BACKUP_REASON_DAILY = "每日自动备份"
internal const val AUTO_BACKUP_REASON_BEFORE_RESTORE = "从数据时光机恢复前"
internal const val AUTO_BACKUP_REASON_LEGACY = "旧版自动快照"
internal const val AUTO_BACKUP_REASON_MANUAL = "手动立即备份"

/**
 * 单份自动快照文件的内容（一份 JSON 一个文件）。
 * 字段全部带默认值：旧版单槽 SafetySnapshotEnvelope 迁移时复用同一序列化器读取（其字段是 savedAtMs/reason/snapshot）。
 */
@Serializable
internal data class AutoBackupEnvelope(
    val id: String = "",
    val savedAtMs: Long = 0L,
    val reason: String = "",
    val schemaVersion: Int = 0,
    val contentHash: String = "",
    val snapshot: AppDataSnapshot = AppDataSnapshot()
)

/** 列表展示用的轻量摘要（不携带完整 snapshot，避免 UI 持有大量数据）。 */
data class AutoBackupInfo(
    val id: String,
    val savedAtMs: Long,
    val reason: String,
    val summary: BackupContentSummary,
    val contentHash: String = "",
    val schemaVersion: Int = 0
) {
    val isDaily: Boolean get() = reason == AUTO_BACKUP_REASON_DAILY
    val summaryText: String get() = summary.summaryText()
}

internal fun AutoBackupEnvelope.toInfo(): AutoBackupInfo = AutoBackupInfo(
    id = id,
    savedAtMs = savedAtMs,
    reason = reason,
    summary = snapshot.backupContentSummary(),
    contentHash = contentHash,
    schemaVersion = schemaVersion
)

/** 对 snapshot 的规范化 JSON 做 SHA-256，用于「与最新快照内容相同则去重」。 */
internal fun autoBackupContentHash(snapshot: AppDataSnapshot, json: Json): String {
    val raw = json.encodeToString(AppDataSnapshot.serializer(), snapshot)
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte) }
}

/**
 * 「数据时光机」多版本自动快照存储：
 * - 目录 `filesDir/auto_backups/`，每份一个 `auto-<时间戳>-<随机>.json`；
 * - 先写 `.json.tmp` 再 rename，损坏的单份文件读取时跳过，不影响其它；
 * - `save` 校验 `nowMs > 0` 且 snapshot 可恢复；默认与最新一份内容相同则去重（不重复写大字段）；
 * - 最多保留 [AUTO_BACKUP_MAX_COUNT] 份，统一淘汰 savedAtMs 最旧；每日/操作前/手动备份一视同仁。
 * 纯文件操作，无 Android 依赖，可直接在 JUnit 用临时目录测试。
 */
internal class AutoBackupStore(
    private val directory: File,
    private val json: Json,
    private val legacySafetySnapshotFile: File? = null
) {
    private fun backupFiles(): List<File> =
        directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedBy { it.name }
            .orEmpty()

    private fun readEnvelope(file: File): AutoBackupEnvelope? {
        return try {
            if (!file.isFile || file.length() <= 0L) return null
            val envelope = json.decodeFromString(
                AutoBackupEnvelope.serializer(),
                file.readText(Charsets.UTF_8)
            )
            if (envelope.savedAtMs <= 0L || envelope.id.isBlank() || !envelope.snapshot.hasRecoverableBackupContent()) {
                return null
            }
            if (envelope.contentHash.isBlank()) {
                envelope.copy(contentHash = autoBackupContentHash(envelope.snapshot, json))
            } else envelope
        } catch (_: Throwable) {
            null
        }
    }

    private fun envelopes(): List<Pair<File, AutoBackupEnvelope>> =
        backupFiles().mapNotNull { file -> readEnvelope(file)?.let { file to it } }

    private fun sortedEnvelopes(): List<Pair<File, AutoBackupEnvelope>> = envelopes().sortedWith(
        compareByDescending<Pair<File, AutoBackupEnvelope>> { it.second.savedAtMs }
            .thenByDescending { it.second.id }
    )

    /** 按 savedAtMs 倒序列出所有可读快照；损坏/临时/空文件自动跳过。 */
    fun listInfo(): List<AutoBackupInfo> = sortedEnvelopes().map { it.second.toInfo() }

    /**
     * 保存一份自动快照。
     * @param dedupeSameContent 默认 true：若最新一份（savedAtMs 最大）的 snapshot 内容哈希与本次相同，直接复用它、不重复写盘。
     *        恢复前备份等需要固定 reason 的场景可传 false 强制新建一份。
     */
    fun save(
        snapshot: AppDataSnapshot,
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
        dedupeSameContent: Boolean = true
    ): AutoBackupInfo? {
        if (nowMs <= 0L || !snapshot.hasRecoverableBackupContent()) return null
        var tmp: File? = null
        return try {
            val hash = autoBackupContentHash(snapshot, json)
            if (dedupeSameContent) {
                val latest = envelopes().maxByOrNull { it.second.savedAtMs }
                if (latest != null && latest.second.contentHash == hash) {
                    return latest.second.toInfo()
                }
            }
            directory.mkdirs()
            val id = "auto-$nowMs-${UUID.randomUUID().toString().take(8)}"
            val envelope = AutoBackupEnvelope(
                id = id,
                savedAtMs = nowMs,
                reason = reason,
                schemaVersion = snapshot.schemaVersion,
                contentHash = hash,
                snapshot = snapshot
            )
            val target = File(directory, "$id.json")
            val tmpFile = File(directory, "$id.json.tmp")
            tmp = tmpFile
            val encoded = json.encodeToString(AutoBackupEnvelope.serializer(), envelope)
            tmpFile.writeText(encoded, Charsets.UTF_8)
            if (!tmpFile.renameTo(target)) {
                tmpFile.copyTo(target, overwrite = true)
                tmpFile.delete()
            }
            tmp = null
            prune(AUTO_BACKUP_MAX_COUNT)
            envelope.toInfo()
        } catch (_: Throwable) {
            runCatching { tmp?.delete() }
            null
        }
    }

    /** 从数据时光机恢复前的强制备份（固定 reason，不受「与最新内容相同」去重影响）。 */
    fun saveBeforeRestore(
        currentSnapshot: AppDataSnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): AutoBackupInfo? = save(
        snapshot = currentSnapshot,
        reason = AUTO_BACKUP_REASON_BEFORE_RESTORE,
        nowMs = nowMs,
        dedupeSameContent = false
    )

    fun loadEnvelope(id: String): AutoBackupEnvelope? =
        envelopes().firstOrNull { it.second.id == id }?.second

    fun delete(id: String): Boolean {
        val hit = envelopes().firstOrNull { it.second.id == id } ?: return false
        return hit.first.delete()
    }

    /** 只保留最新 [maxCount] 份有效快照，返回删除份数；损坏文件不参与淘汰也不被当作有效份数。 */
    fun prune(maxCount: Int = AUTO_BACKUP_MAX_COUNT): Int {
        val valid = sortedEnvelopes()
        var removed = 0
        valid.drop(maxCount.coerceAtLeast(0)).forEach { (file, _) ->
            if (file.delete()) removed++
        }
        return removed
    }

    /** 仅用于测试/彻底清理：删除目录内所有快照文件与临时文件。 */
    fun clear() {
        directory.listFiles()?.forEach { file ->
            if (file.isFile) runCatching { file.delete() }
        }
    }

    fun contentHashOf(snapshot: AppDataSnapshot): String = autoBackupContentHash(snapshot, json)

    /**
     * 旧版单槽 `haiyu_safety_snapshot.json` 迁移：
     * 仅当新目录尚无任何可读快照且旧文件可读/有效时，保存为一份 reason=「旧版自动快照」；
     * 新目录一旦有内容即不再执行（幂等）；旧文件保留不删，旧单槽逻辑仍可独立工作。
     */
    fun migrateLegacySafetySnapshotIfNeeded(nowMs: Long = System.currentTimeMillis()): AutoBackupInfo? {
        if (nowMs <= 0L) return null
        val legacyFile = legacySafetySnapshotFile ?: return null
        val marker = File(directory, ".legacy_safety_migrated")
        // 一次性迁移标记：即使用户之后删光了自动快照，也不会在下一次启动时把旧单槽再次“复活”
        if (marker.isFile) return null
        if (listInfo().isNotEmpty()) {
            // 新目录已有备份：旧单槽不再迁移；落标记避免以后用户删空目录后旧单槽“复活”
            runCatching {
                directory.mkdirs()
                marker.writeText("1", Charsets.UTF_8)
            }
            return null
        }
        val legacy = try {
            if (!legacyFile.isFile || legacyFile.length() <= 0L) return null
            json.decodeFromString(SafetySnapshotEnvelope.serializer(), legacyFile.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            null
        } ?: return null
        if (!legacy.snapshot.hasRecoverableBackupContent()) return null
        val migrated = save(
            snapshot = legacy.snapshot,
            reason = AUTO_BACKUP_REASON_LEGACY,
            nowMs = nowMs,
            dedupeSameContent = false
        )
        if (migrated != null) {
            runCatching {
                directory.mkdirs()
                marker.writeText("1", Charsets.UTF_8)
            }
        }
        return migrated
    }
}

internal fun sameAutoBackupLocalDay(aMs: Long, bMs: Long): Boolean {
    if (aMs <= 0L || bMs <= 0L) return false
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochMilli(aMs).atZone(zone).toLocalDate() ==
        Instant.ofEpochMilli(bMs).atZone(zone).toLocalDate()
}

/**
 * 纯函数：今天是否还需要写一份「每日自动备份」。
 * - 今天已有 reason=每日自动备份 → false（同日不重复）；
 * - 最新一份快照与当前内容哈希完全一致 → false（内容没变，不重复写大字段；昨天的每日备份仍可恢复当前状态）；
 * - 其余 → true。
 */
internal fun shouldCreateDailyAutoBackup(
    backups: List<AutoBackupInfo>,
    nowMs: Long,
    currentContentHash: String = ""
): Boolean {
    if (nowMs <= 0L) return false
    if (backups.any { it.reason == AUTO_BACKUP_REASON_DAILY && sameAutoBackupLocalDay(it.savedAtMs, nowMs) }) return false
    if (currentContentHash.isNotBlank()) {
        val latest = backups.maxByOrNull { it.savedAtMs }
        if (latest != null && latest.contentHash == currentContentHash) return false
    }
    return true
}

// ==================== 恢复前差异预览 ====================

data class AutoBackupCategoryDiff(
    val key: String,
    val label: String,
    val currentCount: Int,
    val backupCount: Int
) {
    val delta: Int get() = backupCount - currentCount
    val changed: Boolean get() = currentCount != backupCount

    val description: String
        get() = buildString {
            append(label).append(' ').append(currentCount).append(" → ").append(backupCount)
            if (changed) {
                append("（")
                if (delta > 0) append('+')
                append(delta)
                append('）')
            }
        }
}

/**
 * 纯数据：从当前状态恢复到某份自动快照后会改变什么（数量差异 + 课程/考试细节变化）。
 * 只含计数与合成/展示文案，不携带账号密码；由 UI 在恢复确认弹窗中展示。
 */
data class AutoBackupDiff(
    val categories: List<AutoBackupCategoryDiff> = emptyList(),
    val currentTermLabel: String = "",
    val backupTermLabel: String = "",
    val termChanged: Boolean = false,
    val courseChanges: List<SyncHistoryChange> = emptyList(),
    val examChanges: List<SyncHistoryChange> = emptyList()
) {
    val hasAnyChanges: Boolean
        get() = termChanged || categories.any { it.changed } || courseChanges.isNotEmpty() || examChanges.isNotEmpty()

    /** 一句话摘要：只列有数量差异的类别与学期变化；若数量一致但有细节变化也会提示。 */
    fun summaryText(): String {
        val parts = ArrayList<String>()
        if (termChanged) {
            parts += "学期设置「${currentTermLabel.ifBlank { "未命名" }}」→「${backupTermLabel.ifBlank { "未命名" }}」"
        }
        categories.filter { it.changed }.forEach { parts += it.description }
        val detailCount = courseChanges.size + examChanges.size
        if (detailCount > 0) parts += "课程/考试明细变化 $detailCount 项"
        return if (parts.isEmpty()) "内容与当前一致（恢复后数据不变）" else parts.joinToString("；")
    }

    /** 给确认弹窗用的逐行要点（最多 [limit] 条课程/考试细节，超出以汇总行提示）。 */
    fun highlightLines(limit: Int = 8): List<String> {
        val lines = ArrayList<String>()
        if (termChanged) {
            lines += "学期设置：「${currentTermLabel.ifBlank { "未命名" }}」→「${backupTermLabel.ifBlank { "未命名" }}」"
        }
        categories.filter { it.changed }.forEach { lines += it.description }
        val details = (courseChanges + examChanges).map { change ->
            listOf(change.title.trim(), change.detail.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
        }.filter { it.isNotEmpty() }
        lines += details.take(limit.coerceAtLeast(0))
        if (details.size > limit.coerceAtLeast(0)) {
            lines += "…另有 ${details.size - limit.coerceAtLeast(0)} 项课程/考试细节变化"
        }
        return if (lines.isEmpty()) listOf("内容与当前一致（恢复后数据不变）") else lines
    }
}

/**
 * 纯函数：比较当前状态 [current] 与待恢复快照 [backup]，描述「恢复后会怎样变化」。
 * 数量类别：课表 / 实践 / 成绩 / 等级考 / 考试 / 作业 / 历史课表；学期设置单独比较标签、学年学期代码与开学日；
 * 课程/考试细节复用 detectCourseChanges / detectExamChanges（方向：current → backup，即恢复后新增/移除了什么）。
 */
internal fun buildAutoBackupDiff(
    current: AppDataSnapshot,
    backup: AppDataSnapshot
): AutoBackupDiff {
    fun category(key: String, label: String, currentCount: Int, backupCount: Int) =
        AutoBackupCategoryDiff(key = key, label = label, currentCount = currentCount, backupCount = backupCount)

    val categories = listOf(
        category("courses", "课表", current.courses.size, backup.courses.size),
        category("practice", "实践", current.practiceCourses.size, backup.practiceCourses.size),
        category("grades", "成绩", current.grades.size, backup.grades.size),
        category("levelExams", "等级考", current.levelExams.size, backup.levelExams.size),
        category("exams", "考试", current.exams.size, backup.exams.size),
        category("tasks", "作业", current.tasks.size, backup.tasks.size),
        category("archivedTimetables", "历史课表", current.archivedTimetables.size, backup.archivedTimetables.size)
    )
    val currentTerm = current.settings
    val backupTerm = backup.settings
    val termChanged = currentTerm.academicYearLabel.trim() != backupTerm.academicYearLabel.trim() ||
        currentTerm.lastSyncYearCode.trim() != backupTerm.lastSyncYearCode.trim() ||
        currentTerm.lastSyncSemesterCode.trim() != backupTerm.lastSyncSemesterCode.trim() ||
        currentTerm.semesterStartDate.trim() != backupTerm.semesterStartDate.trim()
    return AutoBackupDiff(
        categories = categories,
        currentTermLabel = currentTerm.academicYearLabel.trim(),
        backupTermLabel = backupTerm.academicYearLabel.trim(),
        termChanged = termChanged,
        courseChanges = detectCourseChanges(current.courses, backup.courses),
        examChanges = detectExamChanges(current.exams, backup.exams)
    )
}
