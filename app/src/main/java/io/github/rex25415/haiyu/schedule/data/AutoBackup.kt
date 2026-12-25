package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.SyncHistoryChange
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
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

/**
 * 一次目录扫描的结果：有效信封（按 savedAtMs 倒序）与对应的展示摘要。
 * `saveOnScan` / `listInfo` / `deleteWithList` 复用同一次扫描结果，避免重复全量解码。
 */
internal data class AutoBackupScan(
    val entries: List<Pair<File, AutoBackupEnvelope>>,
    val infos: List<AutoBackupInfo>
)

/** `saveWithList` 的返回值：本次保存/复用的摘要 + 保存（并裁剪）后的完整最新列表。 */
internal data class AutoBackupSaveResult(
    val saved: AutoBackupInfo,
    val all: List<AutoBackupInfo>
)

/** `deleteWithList` 的返回值：是否删除成功 + 删除后的完整最新列表。 */
internal data class AutoBackupDeleteResult(
    val deleted: Boolean,
    val all: List<AutoBackupInfo>
)

private val ENVELOPE_ORDER = compareByDescending<Pair<File, AutoBackupEnvelope>> { it.second.savedAtMs }
    .thenByDescending { it.second.id }

/** 生成文件名所用的安全 id 白名单：禁止空串、路径分隔符、`.` 与超长文件名。 */
private val SAFE_AUTO_BACKUP_ID_RE = Regex("""^[A-Za-z0-9_-]{1,80}$""")

/**
 * 纯函数（D3）：从按「新 → 旧」排好序的候选快照 id 中选出要保留的 id。
 * - 受保护项（[protectedIds] 命中，按新→旧）优先保留，约占配额；其余用最新快照按新→旧填满至多 [maxCount] 个；
 * - 同一 id 只出现一次（去重）；受保护项多于上限时只保最新 [maxCount] 个受保护项；
 * - 返回值保持输入的新→旧顺序，便于直接决定删除哪些文件。
 */
internal fun selectAutoBackupIdsToKeep(
    orderedIdsNewestFirst: List<String>,
    maxCount: Int = AUTO_BACKUP_MAX_COUNT,
    protectedIds: Set<String> = emptySet()
): List<String> {
    if (maxCount <= 0) return emptyList()
    val distinct = orderedIdsNewestFirst.distinct()
    val protected = distinct.filter { it in protectedIds }.take(maxCount)
    val remaining = maxCount - protected.size
    val kept = LinkedHashSet<String>(maxCount)
    kept.addAll(protected)
    if (remaining > 0) {
        for (id in distinct) {
            if (kept.size >= maxCount) break
            kept.add(id)
        }
    }
    return distinct.filter { it in kept }
}

/** 对 snapshot 的规范化 JSON 做 SHA-256（复用查表十六进制工具），用于「与最新快照内容相同则去重」。 */
internal fun autoBackupContentHash(snapshot: AppDataSnapshot, json: Json): String =
    sha256Hex(json.encodeToString(AppDataSnapshot.serializer(), snapshot))

/**
 * 将已编码好的 [encodedSnapshot] 直接嵌入 [AutoBackupEnvelope] JSON，避免对同一份 snapshot
 * 再次执行整份序列化（B-12）；非默认格式化（prettyPrint 或省略默认值）回退标准序列化器。
 */
internal fun encodeAutoBackupEnvelopeJson(
    envelope: AutoBackupEnvelope,
    encodedSnapshot: String,
    json: Json
): String {
    val config = json.configuration
    if (config.prettyPrint || !config.encodeDefaults) {
        return json.encodeToString(AutoBackupEnvelope.serializer(), envelope)
    }
    val idJson = json.encodeToString(String.serializer(), envelope.id)
    val reasonJson = json.encodeToString(String.serializer(), envelope.reason)
    val hashJson = json.encodeToString(String.serializer(), envelope.contentHash)
    return buildString(encodedSnapshot.length + idJson.length + reasonJson.length + hashJson.length + 128) {
        append("{\"id\":").append(idJson)
        append(",\"savedAtMs\":").append(envelope.savedAtMs)
        append(",\"reason\":").append(reasonJson)
        append(",\"schemaVersion\":").append(envelope.schemaVersion)
        append(",\"contentHash\":").append(hashJson)
        append(",\"snapshot\":").append(encodedSnapshot)
        append('}')
    }
}

/**
 * 「数据时光机」多版本自动快照存储：
 * - 目录 `filesDir/auto_backups/`，每份一个 `auto-<时间戳>-<随机>.json`；
 * - 先写 `.json.tmp` 再 rename，损坏的单份文件读取时跳过，不影响其它；
 * - `save` 校验 `nowMs > 0` 且 snapshot 可恢复；默认与最新一份内容相同则去重（不重复写大字段）；
 * - 旧版无 `contentHash` 的信封不批量重算：只为当前最新一项与按 ID 命中的目标按需补算；
 * - `loadEnvelope` 先用安全 id 直读 `<id>.json`，内容 id 不符/缺失/损坏时回退全目录扫描；
 * - 最多保留 [AUTO_BACKUP_MAX_COUNT] 份，默认淘汰 savedAtMs 最旧；每日/操作前/手动备份一视同仁。
 *   保存时可传入 `protectedIds`（如「正在恢复的目标快照」）优先保留，再用最新快照填满配额（D3）。
 * 纯文件操作，无 Android 依赖，可直接在 JUnit 用临时目录测试。
 */
internal class AutoBackupStore(
    private val directory: File,
    private val json: Json,
    private val legacySafetySnapshotFile: File? = null
) {
    /** 仅供测试/诊断：目录枚举次数；用于防止 save 退化成多遍全目录扫描。 */
    internal var directoryScanCount: Int = 0
        private set

    /** 仅供测试/诊断：读取并尝试解码的单份信封次数。 */
    internal var envelopeReadCount: Int = 0
        private set

    /** 仅供测试/诊断：真正执行整份快照编码 + SHA-256 的次数（含为旧信封补内容哈希）。 */
    internal var contentHashComputeCount: Int = 0
        private set

    private fun computeContentHash(snapshot: AppDataSnapshot): String {
        return encodeSnapshotAndHash(snapshot).second
    }

    private fun encodeSnapshotAndHash(snapshot: AppDataSnapshot): Pair<String, String> {
        contentHashComputeCount += 1
        val raw = json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        return raw to sha256Hex(raw)
    }

    /** 旧版本信封没有 contentHash：只为真正被消费的条目（最新项/按 ID 目标）补算。 */
    private fun withContentHashIfMissing(envelope: AutoBackupEnvelope): AutoBackupEnvelope {
        if (envelope.contentHash.isNotBlank()) return envelope
        return envelope.copy(contentHash = computeContentHash(envelope.snapshot))
    }

    private fun backupFiles(): List<File> {
        directoryScanCount += 1
        return directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    private fun readEnvelope(file: File): AutoBackupEnvelope? {
        envelopeReadCount += 1
        return try {
            if (!file.isFile || file.length() <= 0L) return null
            val envelope = json.decodeFromString(
                AutoBackupEnvelope.serializer(),
                file.readText(Charsets.UTF_8)
            )
            if (envelope.savedAtMs <= 0L || envelope.id.isBlank() || !envelope.snapshot.hasRecoverableBackupContent()) {
                return null
            }
            envelope
        } catch (_: Throwable) {
            null
        }
    }

    private fun envelopes(): List<Pair<File, AutoBackupEnvelope>> =
        backupFiles().mapNotNull { file -> readEnvelope(file)?.let { file to it } }

    private fun sortedEnvelopes(): List<Pair<File, AutoBackupEnvelope>> = envelopes().sortedWith(
        ENVELOPE_ORDER
    )

    /**
     * 排序后只有首项会被当作最新快照消费：`saveOnScan` 取 `firstOrNull()`，`shouldCreateDailyAutoBackup`
     * 对同一有序列表取 `maxByOrNull { savedAtMs }`（并列保留首项）。只为它补哈希；其余旧条目保持空哈希。
     */
    private fun withLatestContentHash(
        sorted: List<Pair<File, AutoBackupEnvelope>>
    ): List<Pair<File, AutoBackupEnvelope>> {
        if (sorted.isEmpty()) return sorted
        val (file, latest) = sorted.first()
        return listOf(file to withContentHashIfMissing(latest)) + sorted.drop(1)
    }

    /** 按 savedAtMs 倒序列出所有可读快照；损坏/临时/空文件自动跳过。 */
    fun listInfo(): List<AutoBackupInfo> = scan().infos

    /**
     * 只扫描一次目录，返回按 savedAtMs 倒序的有效信封及对应展示摘要。
     * 调用方在同一把锁内可把该结果同时用于去重/裁剪（`saveOnScan`）与列表刷新，避免重复解码整份快照。
     */
    fun scan(): AutoBackupScan {
        val sorted = withLatestContentHash(sortedEnvelopes())
        return AutoBackupScan(entries = sorted, infos = sorted.map { it.second.toInfo() })
    }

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
    ): AutoBackupInfo? = saveWithList(snapshot, reason, nowMs, dedupeSameContent)?.saved

    /**
     * 保存并返回保存后的完整列表：一次目录扫描即可完成「找最新去重 → 写入 → 裁剪 → 生成列表」，
     * 调用方无需再调用 `listInfo()` 触发第二轮全量解码。去重命中时不会新建文件。
     */
    fun saveWithList(
        snapshot: AppDataSnapshot,
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
        dedupeSameContent: Boolean = true,
        protectedIds: Set<String> = emptySet()
    ): AutoBackupSaveResult? {
        // 空/非法输入在扫描目录之前就拒绝（与旧版 save 的检查顺序一致，避免空快照也触发全目录解码）。
        if (nowMs <= 0L || !snapshot.hasRecoverableBackupContent()) return null
        return saveOnScan(
            scan = scan(),
            snapshot = snapshot,
            reason = reason,
            nowMs = nowMs,
            dedupeSameContent = dedupeSameContent,
            protectedIds = protectedIds
        )
    }

    /**
     * 基于已有 [scan] 保存：去重、写入、按 [AUTO_BACKUP_MAX_COUNT] 裁剪与生成最新列表全部复用该次扫描，
     * 不会再次枚举/解码目录。调用方须保证 [scan] 与本次写入在同一把锁内（本类不自行加锁）。
     *
     * @param contentHash 调用方已算好的 snapshot 内容哈希（如每日备份路径），为空时现算。
     * @param protectedIds 裁剪时优先保留的快照 id（默认空 = 原有「只留最新 N 份」行为）；
     *        受保护项 + 最新快照一起填满 [AUTO_BACKUP_MAX_COUNT] 份，其余才删除，且不会产生重复 id。
     */
    fun saveOnScan(
        scan: AutoBackupScan,
        snapshot: AppDataSnapshot,
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
        dedupeSameContent: Boolean = true,
        contentHash: String? = null,
        protectedIds: Set<String> = emptySet()
    ): AutoBackupSaveResult? {
        if (nowMs <= 0L || !snapshot.hasRecoverableBackupContent()) return null
        var tmp: File? = null
        return try {
            val (preEncodedSnapshot, hash) = if (contentHash != null) {
                null to contentHash
            } else {
                encodeSnapshotAndHash(snapshot)
            }
            if (dedupeSameContent) {
                // scan.entries 已按 savedAtMs 倒序（同时间按 id 倒序），首项即最新一份。
                val latest = scan.entries.firstOrNull()
                if (latest != null && latest.second.contentHash == hash) {
                    return AutoBackupSaveResult(
                        saved = latest.second.toInfo(),
                        all = scan.infos
                    )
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
            val encodedSnapshot = preEncodedSnapshot ?: json.encodeToString(AppDataSnapshot.serializer(), snapshot)
            val encoded = encodeAutoBackupEnvelopeJson(envelope, encodedSnapshot, json)
            tmpFile.writeText(encoded, Charsets.UTF_8)
            if (!tmpFile.renameTo(target)) {
                tmpFile.copyTo(target, overwrite = true)
                tmpFile.delete()
            }
            tmp = null
            // 复用本次扫描结果完成裁剪与列表生成：无需 prune()/listInfo() 再各做一轮全量解码。
            val combined = (scan.entries + (target to envelope)).sortedWith(ENVELOPE_ORDER)
            // 同一 id 若有多个文件只认最新的那份；再按「受保护项优先 + 最新填满」选出保留集合。
            val distinctCombined = combined.distinctBy { it.second.id }
            val keptIds = selectAutoBackupIdsToKeep(
                orderedIdsNewestFirst = distinctCombined.map { it.second.id },
                maxCount = AUTO_BACKUP_MAX_COUNT,
                protectedIds = protectedIds
            ).toSet()
            val kept = distinctCombined.filter { it.second.id in keptIds }
            val keptInfos = kept.map { it.second.toInfo() }
            val keptFiles = kept.map { it.first.absolutePath }.toSet()
            // 未入选的（含同 id 的旧重复文件）一律删除。
            combined.forEach { (file, _) ->
                if (file.absolutePath !in keptFiles) file.delete()
            }
            AutoBackupSaveResult(
                saved = envelope.toInfo(),
                all = keptInfos
            )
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

    fun loadEnvelope(id: String): AutoBackupEnvelope? {
        if (!SAFE_AUTO_BACKUP_ID_RE.matches(id)) return null
        // 正常路径：写盘固定为 <id>.json，直接按安全 id 读一份；不枚举目录、不碰其它快照。
        val directFile = File(directory, "$id.json")
        val direct = if (directFile.isFile) readEnvelope(directFile) else null
        val hit = if (direct != null && direct.id == id) {
            direct
        } else {
            // 文件缺失、损坏、内容 id 不符或旧夹具自定义文件名：回退原全目录扫描，不能信任文件名。
            envelopes().firstOrNull { it.second.id == id }?.second ?: return null
        }
        return withContentHashIfMissing(hit)
    }

    fun delete(id: String): Boolean = deleteWithList(id).deleted

    /** 一次扫描完成删除并返回剩余列表，避免 delete + listInfo 两遍全量解码。 */
    fun deleteWithList(id: String): AutoBackupDeleteResult {
        val sorted = withLatestContentHash(sortedEnvelopes())
        val allInfos = sorted.map { it.second.toInfo() }
        val hit = sorted.firstOrNull { it.second.id == id }
            ?: return AutoBackupDeleteResult(deleted = false, all = allInfos)
        val deleted = hit.first.delete()
        if (!deleted) return AutoBackupDeleteResult(deleted = false, all = allInfos)
        val remaining = withLatestContentHash(sorted.filterNot { it.first == hit.first })
        return AutoBackupDeleteResult(
            deleted = true,
            all = remaining.map { it.second.toInfo() }
        )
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

    fun contentHashOf(snapshot: AppDataSnapshot): String = computeContentHash(snapshot)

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

/**
 * 本地日键（`yyyy-MM-dd`，默认系统时区）：与 [sameAutoBackupLocalDay] 共用同一「本地日」口径，
 * 供根层按「本地日」节流每日自动备份检查；非正时间戳返回空串（不代表任何一天）。
 */
internal fun autoBackupLocalDayKey(
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): String {
    if (nowMs <= 0L) return ""
    return Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
}

internal fun sameAutoBackupLocalDay(aMs: Long, bMs: Long): Boolean {
    if (aMs <= 0L || bMs <= 0L) return false
    return autoBackupLocalDayKey(aMs) == autoBackupLocalDayKey(bMs)
}

/**
 * 纯函数（D4）：前台恢复（ON_RESUME）时是否还需要触发一次「每日自动备份」检查。
 *
 * 只做本地日的进程内节流：
 * - 今天已检查过（`lastCheckedDayKey == todayKey`）→ false，同日多次回前台不重复全量扫描 auto_backups；
 * - 首次（null/空）或跨过本地午夜后（日键不同）→ true，补触发一次；
 * - todayKey 为空（无效时间）→ false。
 *
 * 与仓库层的幂等语义一致且分工明确：本函数只决定「今天是否已经查过」；真正是否落盘仍由
 * `ensureDailyAutoBackupIfNeeded` 内的 [sameAutoBackupLocalDay]（今天已有每日备份则跳过）与
 * [shouldCreateDailyAutoBackup]（最新内容哈希相同则去重）判定，因此跨日但内容没变也不会重复写大字段。
 */
internal fun shouldCheckDailyBackupOnResume(lastCheckedDayKey: String?, todayKey: String): Boolean {
    if (todayKey.isBlank()) return false
    return lastCheckedDayKey != todayKey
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
