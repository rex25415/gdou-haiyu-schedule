package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * 操作前自动快照（撤销）与「数据时光机」多版本自动备份的编排。
 *
 * 并发边界：文件读取/解码/旧版迁移在 [stateLock] 外完成；凡是读取当前快照并提交新状态的地方，
 * 都在 AppRepository 传入的同一把 [stateLock] 内通过 [currentState] 重读、再经 [persist] 写入，
 * 保证与设置/壁纸/同步等其它写者互斥；[persist] 内部仍走 AppRepository 的单线程持久化队列。
 * 本类不新增线程，也不直接写主数据文件。
 */
internal class RepositoryBackupCoordinator(
    filesDir: File,
    private val stateLock: Any,
    private val currentState: () -> AppDataSnapshot,
    private val persist: (AppDataSnapshot) -> Unit,
    private val resetTermSwitchSuppression: () -> Unit,
    private val log: RepositoryLogSink = AndroidRepositoryLogSink
) {
    private val safetySnapshotStore = SafetySnapshotStore(
        file = File(filesDir, "haiyu_safety_snapshot.json"),
        json = RepositoryJson.storage
    )
    private val _safetySnapshotInfo = MutableStateFlow(safetySnapshotStore.readInfo())

    /** 最近一次批量覆盖前的自动快照信息；为 null 表示没有可撤销的快照。 */
    val safetySnapshotInfo: StateFlow<SafetySnapshotInfo?> = _safetySnapshotInfo.asStateFlow()

    private val autoBackupStore = AutoBackupStore(
        directory = File(filesDir, "auto_backups"),
        json = RepositoryJson.storage,
        legacySafetySnapshotFile = File(filesDir, "haiyu_safety_snapshot.json")
    )
    private val _autoBackupInfo = MutableStateFlow(loadInitialAutoBackupInfos())

    /** 「数据时光机」多版本自动快照列表（按 savedAtMs 倒序）；初始化时从目录读取，保存/删除/恢复后刷新。 */
    val autoBackupInfo: StateFlow<List<AutoBackupInfo>> = _autoBackupInfo.asStateFlow()

    private fun loadInitialAutoBackupInfos(): List<AutoBackupInfo> {
        return try {
            // 旧单槽 hai yu_safety_snapshot.json 迁移：仅当新目录为空且旧快照有效时保存一份「旧版自动快照」（幂等）
            autoBackupStore.migrateLegacySafetySnapshotIfNeeded(System.currentTimeMillis())
            autoBackupStore.listInfo()
        } catch (e: Exception) {
            log.warn("读取自动快照目录失败", e)
            emptyList()
        }
    }

    /**
     * 在批量覆盖前留一份当前状态；即使写快照失败也绝不阻塞用户主动操作。调用方持有 stateLock；内部再同步防御，
     * 确保读到的是同一临界区里的当前快照。
     * 同时写入旧单槽 SafetySnapshotStore（保留「撤销上次批量覆盖」按钮兼容）与多版本 AutoBackupStore（数据时光机）。
     * [forceAutoBackup] = true 时忽略「与最新快照内容相同」去重（用于需固定 reason 的「从数据时光机恢复前」备份）。
     */
    fun saveSafetySnapshot(reason: String, forceAutoBackup: Boolean = false) {
        synchronized(stateLock) {
            try {
                val current = currentState()
                val nowMs = System.currentTimeMillis()
                safetySnapshotStore.save(current, reason, nowMs)?.let { _safetySnapshotInfo.value = it }
                autoBackupStore.save(current, reason, nowMs, dedupeSameContent = !forceAutoBackup)
                _autoBackupInfo.value = autoBackupStore.listInfo()
            } catch (e: Exception) {
                log.warn("写入操作前自动快照失败", e)
            }
        }
    }

    /**
     * 撤销上一次批量覆盖（加载示例 / 清空 / 导入分享码 / 恢复备份前自动保存的状态）。
     * 成功后消费这份快照，避免后续误重复覆盖；无快照时返回明确错误。
     */
    fun restoreSafetySnapshot(): Result<String> {
        return try {
            // 文件读取/解码/迁移在锁外完成，避免大文件阻塞其它状态的读改写
            val envelope = safetySnapshotStore.readEnvelope()
                ?: return Result.failure(
                    IllegalArgumentException("没有可撤销的自动快照（仅在加载示例、清空数据、导入分享码、恢复备份前自动保存）")
                )
            val migrated = migrateAppSnapshot(envelope.snapshot)
            val restored = migrated.copy(
                courses = assignStableCourseColors(migrated.courses),
                settings = migrated.settings.copy(
                    settingsVersion = maxOf(SNAPSHOT_SETTINGS_VERSION, migrated.settings.settingsVersion)
                ),
                schemaVersion = maxOf(SNAPSHOT_SCHEMA_VERSION, migrated.schemaVersion)
            )
            // 提交与快照消费必须在同一临界区，避免与其它写成交错
            synchronized(stateLock) {
                persist(restored)
                safetySnapshotStore.clear()
                _safetySnapshotInfo.value = null
            }
            Result.success(
                "已撤销「${envelope.reason.ifBlank { "上次批量操作" }}」，恢复到操作前的本地数据" +
                    "（课表 ${restored.courses.size} 条 · 成绩 ${restored.grades.size} 门 · 考试 ${restored.exams.size} 场）"
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("撤销失败：${e.message ?: "自动快照无法读取"}"))
        }
    }

    /**
     * 只读：读取指定自动快照并生成「当前状态 → 该快照」的差异预览（用于恢复确认弹窗）。
     * 文件解码在锁外；快照不删除、不改状态。
     */
    fun inspectAutoBackupDiff(id: String): Result<AutoBackupDiff> {
        return try {
            val envelope = autoBackupStore.loadEnvelope(id)
                ?: return Result.failure(IllegalArgumentException("自动快照不存在或已损坏，可能已被淘汰"))
            val migrated = migrateAppSnapshot(envelope.snapshot)
            Result.success(buildAutoBackupDiff(currentState(), migrated))
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("读取自动快照失败：${e.message ?: "自动快照无法读取"}"))
        }
    }

    /**
     * 从「数据时光机」恢复指定自动快照：
     * - 文件读取/解码/旧版迁移在锁外；
     * - 锁内重读当前状态，先调用 [saveSafetySnapshot] 把当前状态另存为固定 reason=「从数据时光机恢复前」
     *   （同时保留旧单槽撤销入口），再 persist 恢复后的快照；
     * - 保留当前 scheduleBgFileName（旧快照引用的背景图文件可能已被删除），settingsVersion/schemaVersion 抬到当前；
     * - 不删除目标快照或其它快照；成功后刷新 autoBackupInfo。
     */
    fun restoreAutoBackup(id: String): Result<String> {
        return try {
            val envelope = autoBackupStore.loadEnvelope(id)
                ?: return Result.failure(IllegalArgumentException("自动快照不存在或已损坏，可能已被淘汰"))
            val migrated = migrateAppSnapshot(envelope.snapshot)
            val restoredCourses = assignStableCourseColors(migrated.courses)
            val restored = synchronized(stateLock) {
                val current = currentState()
                val next = migrated.copy(
                    courses = restoredCourses,
                    settings = migrated.settings.copy(
                        scheduleBgFileName = current.settings.scheduleBgFileName,
                        settingsVersion = maxOf(
                            SNAPSHOT_SETTINGS_VERSION,
                            migrated.settings.settingsVersion,
                            current.settings.settingsVersion
                        )
                    ),
                    // 旧版单槽迁移来的快照可能没有历史课表档案：保留本机已有档案；快照带档案时以快照时点为准
                    archivedTimetables = resolveArchivedTimetablesForRestore(
                        currentArchives = current.archivedTimetables,
                        backupArchives = migrated.archivedTimetables
                    ),
                    schemaVersion = maxOf(SNAPSHOT_SCHEMA_VERSION, migrated.schemaVersion, current.schemaVersion)
                )
                // 恢复前先把当前状态另存一份（固定 reason、强制新建，不因与最新内容相同而跳过）
                saveSafetySnapshot(AUTO_BACKUP_REASON_BEFORE_RESTORE, forceAutoBackup = true)
                resetTermSwitchSuppression()
                persist(next)
                _autoBackupInfo.value = autoBackupStore.listInfo()
                next
            }
            Result.success(
                "已从数据时光机恢复「${envelope.reason.ifBlank { "自动快照" }}」的快照" +
                    "（课表 ${restored.courses.size} 条 · 成绩 ${restored.grades.size} 门 · 考试 ${restored.exams.size} 场）；" +
                    "恢复前的状态已另存为「$AUTO_BACKUP_REASON_BEFORE_RESTORE」"
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("恢复自动快照失败：${e.message ?: "自动快照无法读取"}"))
        }
    }

    /** 删除一份自动快照（文件删除；不触碰当前状态，也不影响旧单槽撤销）。 */
    fun deleteAutoBackup(id: String): Boolean {
        return try {
            synchronized(stateLock) {
                val deleted = autoBackupStore.delete(id)
                _autoBackupInfo.value = autoBackupStore.listInfo()
                deleted
            }
        } catch (e: Exception) {
            log.warn("删除自动快照失败", e)
            false
        }
    }

    /** 重新从目录读取自动快照列表（例如外部修改目录后）；正常保存/删除/恢复已自动刷新。 */
    fun refreshAutoBackups() {
        synchronized(stateLock) {
            try {
                _autoBackupInfo.value = autoBackupStore.listInfo()
            } catch (e: Exception) {
                log.warn("刷新自动快照列表失败", e)
            }
        }
    }

    /** 数据时光机「立即备份」：把当前状态保存为一份手动自动快照；空/无学业数据时返回明确失败。 */
    fun createManualAutoBackup(): Result<AutoBackupInfo> {
        return try {
            val saved = synchronized(stateLock) {
                val current = currentState()
                if (!current.hasRecoverableBackupContent()) return@synchronized null
                autoBackupStore.save(current, AUTO_BACKUP_REASON_MANUAL, System.currentTimeMillis())
                    ?.also { _autoBackupInfo.value = autoBackupStore.listInfo() }
            }
            if (saved == null) {
                Result.failure(IllegalArgumentException("当前没有可备份的课表/成绩等数据"))
            } else {
                Result.success(saved)
            }
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("立即备份失败：${e.message ?: "未知错误"}"))
        }
    }

    /**
     * 每日首次打开 App 的自动备份（root 在 IO 协程调用，不阻塞首帧）：
     * 当前快照可恢复、今天尚无「每日自动备份」且最新一份内容与当前不同 → 保存一份「每日自动备份」。
     * 同日不重复；空数据不写；不新增通知/网络/权限。任何失败只记日志返回 null。
     */
    fun ensureDailyAutoBackupIfNeeded(nowMs: Long = System.currentTimeMillis()): AutoBackupInfo? {
        return try {
            synchronized(stateLock) {
                val current = currentState()
                if (!current.hasRecoverableBackupContent()) return@synchronized null
                val infos = autoBackupStore.listInfo()
                val currentHash = autoBackupStore.contentHashOf(current)
                if (!shouldCreateDailyAutoBackup(infos, nowMs, currentHash)) return@synchronized null
                val saved = autoBackupStore.save(current, AUTO_BACKUP_REASON_DAILY, nowMs)
                if (saved != null) {
                    _autoBackupInfo.value = autoBackupStore.listInfo()
                }
                saved
            }
        } catch (e: Exception) {
            log.warn("每日自动备份失败", e)
            null
        }
    }
}
