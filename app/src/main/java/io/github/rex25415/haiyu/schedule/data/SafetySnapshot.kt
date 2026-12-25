package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * 破坏性批量操作（加载示例、清空、导入分享码、恢复备份）前的自动本地快照。
 * 只保留最近一份，用于“撤销上一次批量覆盖”；不是全量备份的替代品。
 */
@Serializable
internal data class SafetySnapshotEnvelope(
    val savedAtMs: Long = 0L,
    val reason: String = "",
    val snapshot: AppDataSnapshot = AppDataSnapshot(),
    /**
     * 每次写入重新生成的版本令牌；旧版本写出的快照没有该字段（解码为 ""），
     * 此时用 savedAtMs + reason 兜底作为版本标识。
     */
    val version: String = ""
)

/** 撤销快照的版本标识：用于「读锁外读取 → 锁内消费」之间检测快照是否已被更新的操作替换。 */
internal fun SafetySnapshotEnvelope.versionToken(): String =
    version.ifBlank { "legacy:$savedAtMs:$reason" }

data class SafetySnapshotInfo(
    val savedAtMs: Long,
    val reason: String,
    val summary: BackupContentSummary
) {
    val summaryText: String get() = summary.summaryText()
}

internal fun SafetySnapshotEnvelope.toInfo(): SafetySnapshotInfo =
    SafetySnapshotInfo(
        savedAtMs = savedAtMs,
        reason = reason,
        summary = snapshot.backupContentSummary()
    )

/**
 * 简单可靠的本地单槽快照文件：
 * - 先写 .tmp 再 rename，避免半截 JSON 被当成可恢复快照；
 * - 文件损坏/不存在时返回 null，不影响正常启动；
 * - 读-改-删都在单例仓库内同步调用（批量操作本来频率极低）。
 */
internal data class SafetySnapshotSaveResult(
    val info: SafetySnapshotInfo,
    val versionToken: String
)

internal class SafetySnapshotStore(
    private val file: File,
    private val json: Json
) {
    /** 仅测试/诊断：读取并尝试解码单槽快照的次数。 */
    internal var envelopeReadCount: Int = 0
        private set

    /** 最近一次 [saveWithVersionToken] / [save] 成功写入的版本令牌（供协调器免二次读盘校验）。 */
    @Volatile
    internal var lastSavedVersionToken: String? = null
        private set

    private fun tmpFile(): File = File(file.parentFile, "${file.name}.tmp")

    fun readEnvelope(): SafetySnapshotEnvelope? {
        envelopeReadCount += 1
        return try {
            if (!file.exists() || file.length() <= 0L) return null
            val decoded = json.decodeFromString(SafetySnapshotEnvelope.serializer(), file.readText(Charsets.UTF_8))
            // 没有可识别内容的空壳快照视为无效，避免 UI 给出无意义的撤销入口
            if (decoded.savedAtMs <= 0L || !decoded.snapshot.hasRecoverableBackupContent()) {
                return null
            }
            decoded
        } catch (_: Throwable) {
            null
        }
    }

    fun readInfo(): SafetySnapshotInfo? = readEnvelope()?.toInfo()

    fun save(snapshot: AppDataSnapshot, reason: String, nowMs: Long = System.currentTimeMillis()): SafetySnapshotInfo? =
        saveWithVersionToken(snapshot, reason, nowMs)?.info

    fun saveWithVersionToken(
        snapshot: AppDataSnapshot,
        reason: String,
        nowMs: Long = System.currentTimeMillis()
    ): SafetySnapshotSaveResult? {
        if (nowMs <= 0L || !snapshot.hasRecoverableBackupContent()) return null
        val envelope = SafetySnapshotEnvelope(
            savedAtMs = nowMs,
            reason = reason,
            snapshot = snapshot,
            version = UUID.randomUUID().toString()
        )
        val tmp = tmpFile()
        return try {
            tmp.writeText(json.encodeToString(SafetySnapshotEnvelope.serializer(), envelope), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            val token = envelope.versionToken()
            lastSavedVersionToken = token
            SafetySnapshotSaveResult(
                info = envelope.toInfo(),
                versionToken = token
            )
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            null
        }
    }

    fun clear() {
        runCatching { file.delete() }
        runCatching { tmpFile().delete() }
        lastSavedVersionToken = null
    }
}
