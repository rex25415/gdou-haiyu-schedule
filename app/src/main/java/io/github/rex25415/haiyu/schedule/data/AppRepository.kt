package io.github.rex25415.haiyu.schedule.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val PERSIST_TAG = "HaiyuRepository"

/** 当前本地快照的结构/迁移版本；低于此值会在读取或恢复备份时执行一次性迁移。 */
internal const val SNAPSHOT_SETTINGS_VERSION = 3

/** 顶层数据结构版本（与 settingsVersion 分开）；旧快照缺省为 0，当前为 1。 */
internal const val SNAPSHOT_SCHEMA_VERSION = 1

class AppRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dataFile = File(appContext.filesDir, "haiyu_schedule_v1.json")
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val pendingPersistSnapshot = AtomicReference<AppDataSnapshot?>(null)
    private val persistDrainScheduled = AtomicBoolean(false)

    /**
     * 单写者锁：所有会修改 `_state` 的公共方法都在 `synchronized(stateLock)` 内完成
     * “重读当前快照 → 计算 → persist”，避免主线程设置开关与 IO 线程的备份恢复/壁纸保存互相覆盖。
     * 只锁内存里的读改写（微秒级）；磁盘写入仍交给单线程 ioExecutor 异步防抖，网络/JSON 解码/图片读写等重活都在锁外。
     * 持锁顺序固定为 stateLock → `persist`（persist 内部仍同步在 stateLock 上，可重入）。
     */
    private val stateLock = Any()

    private val storageJson = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val compactJson = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val safetySnapshotStore = SafetySnapshotStore(
        file = File(appContext.filesDir, "haiyu_safety_snapshot.json"),
        json = storageJson
    )
    private val _safetySnapshotInfo = MutableStateFlow(safetySnapshotStore.readInfo())

    /** 最近一次批量覆盖前的自动快照信息；为 null 表示没有可撤销的快照。 */
    val safetySnapshotInfo: StateFlow<SafetySnapshotInfo?> = _safetySnapshotInfo.asStateFlow()

    private val autoBackupStore = AutoBackupStore(
        directory = File(appContext.filesDir, "auto_backups"),
        json = storageJson,
        legacySafetySnapshotFile = File(appContext.filesDir, "haiyu_safety_snapshot.json")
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
            Log.w(PERSIST_TAG, "读取自动快照目录失败", e)
            emptyList()
        }
    }

    private val _persistError = MutableStateFlow<String?>(null)

    /**
     * 最近一次本地落盘失败的原因；写盘成功后清空。UI 可收集它来提示“保存失败”。
     * 只读暴露，不改变原有状态流。
     */
    val persistError: StateFlow<String?> = _persistError.asStateFlow()

    /**
     * 全量同步里 replaceSyncedCourses 先于 replaceSyncedExams 执行：若课表刚切了学期，
     * 紧接着的考试同步不应把旧学期的整批考试当成“移除+新增”，消费一次后复位。
     */
    private var suppressNextExamHistoryForTermSwitch = false

    private val _state = MutableStateFlow(loadInitialSnapshot())
    val state: StateFlow<AppDataSnapshot> = _state.asStateFlow()

    private fun loadInitialSnapshot(): AppDataSnapshot {
        val tmpFile = File(appContext.filesDir, "haiyu_schedule_v1.json.tmp")
        val mainAvailable = dataFile.exists() && dataFile.length() > 0L
        val tmpAvailable = tmpFile.exists() && tmpFile.length() > 0L
        val mainSnapshot = if (mainAvailable) readSnapshotFile(dataFile) else null
        val pendingSnapshot = if (tmpAvailable) readSnapshotFile(tmpFile) else null
        // 完整写入且能解析的 .tmp 说明上一次落盘在 rename 之前被中断，它比主文件更新，优先恢复。
        val preferPending = pendingSnapshot != null &&
            (mainSnapshot == null || tmpFile.lastModified() >= dataFile.lastModified())
        val chosen = if (preferPending) pendingSnapshot else mainSnapshot
        if (chosen != null) {
            if (preferPending) {
                if (mainAvailable && mainSnapshot == null) {
                    quarantineBrokenFile(dataFile, "corrupt")
                }
                promotePendingFile(tmpFile)
            } else if (tmpAvailable && pendingSnapshot == null) {
                // 主文件完好而 .tmp 损坏（例如写到一半被杀进程）：隔离坏 tmp，避免以后误用。
                quarantineBrokenFile(tmpFile, "corrupt")
            }
            return migrateLoadedSnapshot(chosen)
        }
        // 主文件与 .tmp 都无法解析：先隔离现场再回到首次安装状态，避免把坏文件当默认数据继续覆盖掉证据。
        if (mainAvailable) quarantineBrokenFile(dataFile, "corrupt")
        if (tmpAvailable) quarantineBrokenFile(tmpFile, "corrupt")
        return createFreshSnapshot()
    }

    private fun readSnapshotFile(file: File): AppDataSnapshot? {
        return try {
            val content = file.readText(Charsets.UTF_8)
            if (content.isBlank()) return null
            storageJson.decodeFromString(AppDataSnapshot.serializer(), content)
        } catch (e: Exception) {
            Log.w(PERSIST_TAG, "读取本地快照失败: ${file.name}", e)
            null
        }
    }

    private fun promotePendingFile(tmpFile: File) {
        if (tmpFile.renameTo(dataFile)) return
        try {
            tmpFile.copyTo(dataFile, overwrite = true)
            tmpFile.delete()
        } catch (e: Exception) {
            // 保留完整的 .tmp，下次启动还能再尝试恢复
            Log.e(PERSIST_TAG, "把可恢复的 .tmp 提升为主文件失败，保留 .tmp 待下次启动重试", e)
        }
    }

    private fun quarantineBrokenFile(file: File, suffix: String) {
        try {
            val dest = File(file.parentFile, "${file.name}.$suffix")
            if (dest.exists()) dest.delete()
            if (file.renameTo(dest)) {
                Log.w(PERSIST_TAG, "已将无法解析的 ${file.name} 隔离为 ${dest.name}")
            } else {
                file.copyTo(dest, overwrite = true)
                file.delete()
                Log.w(PERSIST_TAG, "已将无法解析的 ${file.name} 复制隔离为 ${dest.name}")
            }
        } catch (e: Exception) {
            Log.w(PERSIST_TAG, "隔离损坏文件失败: ${file.name}", e)
        }
    }

    private fun migrateLoadedSnapshot(decoded: AppDataSnapshot): AppDataSnapshot {
        if (decoded.settings.settingsVersion >= SNAPSHOT_SETTINGS_VERSION &&
            decoded.schemaVersion >= SNAPSHOT_SCHEMA_VERSION
        ) {
            return decoded
        }
        val migrated = migrateAppSnapshot(decoded)
        // 迁移结果写回主文件；失败时仅本次使用内存中的迁移结果，下一次启动会重跑迁移（幂等）。
        if (!persistSnapshotToDisk(migrated)) {
            Log.w(PERSIST_TAG, "迁移后的数据写盘失败，本次仍使用内存中的迁移结果")
        }
        return migrated
    }

    private fun createFreshSnapshot(): AppDataSnapshot {
        val today = LocalDate.now()
        val termStart = inferDefaultSemesterMonday(today)
        val yearLabel = inferDefaultTermLabel(today)
        return AppDataSnapshot(
            courses = emptyList(),
            grades = emptyList(),
            exams = emptyList(),
            tasks = emptyList(),
            settings = AppSettings(
                semesterStartDate = termStart.format(DateTimeFormatter.ISO_LOCAL_DATE),
                academicYearLabel = yearLabel,
                showWeekend = true,
                settingsVersion = SNAPSHOT_SETTINGS_VERSION
            ),
            schemaVersion = SNAPSHOT_SCHEMA_VERSION
        )
    }

    private fun inferDefaultSemesterMonday(today: LocalDate): LocalDate {
        val anchor = if (today.monthValue >= 8) {
            LocalDate.of(today.year, 9, 1)
        } else if (today.monthValue == 1) {
            LocalDate.of(today.year - 1, 9, 1)
        } else {
            LocalDate.of(today.year, 2, 24)
        }
        return anchor.with(DayOfWeek.MONDAY)
    }

    private fun inferDefaultTermLabel(today: LocalDate): String {
        return when {
            today.monthValue >= 8 -> "${today.year}-${today.year + 1} 第一学期"
            today.monthValue == 1 -> "${today.year - 1}-${today.year} 第一学期"
            else -> "${today.year - 1}-${today.year} 第二学期"
        }
    }

    private fun persist(snapshot: AppDataSnapshot) {
        // 所有调用方都应已持有 stateLock（可重入）；这里再同步一次作为防御，保证状态更新与异步落盘入队原子。
        synchronized(stateLock) {
            // Immediate 0ms state update on main thread; coalesce rapid bursts on dedicated ordered IO thread
            _state.value = snapshot
            pendingPersistSnapshot.set(snapshot)
            if (persistDrainScheduled.compareAndSet(false, true)) {
                ioExecutor.execute { drainPendingPersists() }
            }
        }
    }

    /**
     * 在批量覆盖前留一份当前状态；即使写快照失败也绝不阻塞用户主动操作。调用方持有 stateLock；内部再同步防御，
     * 确保读到的是同一临界区里的当前快照。
     * 同时写入旧单槽 SafetySnapshotStore（保留「撤销上次批量覆盖」按钮兼容）与多版本 AutoBackupStore（数据时光机）。
     * [forceAutoBackup] = true 时忽略「与最新快照内容相同」去重（用于需固定 reason 的「从数据时光机恢复前」备份）。
     */
    private fun saveSafetySnapshot(reason: String, forceAutoBackup: Boolean = false) {
        synchronized(stateLock) {
            try {
                val current = _state.value
                val nowMs = System.currentTimeMillis()
                safetySnapshotStore.save(current, reason, nowMs)?.let { _safetySnapshotInfo.value = it }
                autoBackupStore.save(current, reason, nowMs, dedupeSameContent = !forceAutoBackup)
                _autoBackupInfo.value = autoBackupStore.listInfo()
            } catch (e: Exception) {
                Log.w(PERSIST_TAG, "写入操作前自动快照失败", e)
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
            Result.success(buildAutoBackupDiff(_state.value, migrated))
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
                val current = _state.value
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
                suppressNextExamHistoryForTermSwitch = false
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
            Log.w(PERSIST_TAG, "删除自动快照失败", e)
            false
        }
    }

    /** 重新从目录读取自动快照列表（例如外部修改目录后）；正常保存/删除/恢复已自动刷新。 */
    fun refreshAutoBackups() {
        synchronized(stateLock) {
            try {
                _autoBackupInfo.value = autoBackupStore.listInfo()
            } catch (e: Exception) {
                Log.w(PERSIST_TAG, "刷新自动快照列表失败", e)
            }
        }
    }

    /** 数据时光机「立即备份」：把当前状态保存为一份手动自动快照；空/无学业数据时返回明确失败。 */
    fun createManualAutoBackup(): Result<AutoBackupInfo> {
        return try {
            val saved = synchronized(stateLock) {
                val current = _state.value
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
                val current = _state.value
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
            Log.w(PERSIST_TAG, "每日自动备份失败", e)
            null
        }
    }

    private fun drainPendingPersists() {
        try {
            while (true) {
                val next = pendingPersistSnapshot.getAndSet(null) ?: break
                val ok = persistSnapshotToDisk(next)
                if (ok) {
                    if (_persistError.value != null) _persistError.value = null
                } else {
                    _persistError.value = "本地保存失败：最近的修改可能尚未写入存储，请检查存储空间后重试"
                }
            }
        } finally {
            persistDrainScheduled.set(false)
            if (pendingPersistSnapshot.get() != null && persistDrainScheduled.compareAndSet(false, true)) {
                ioExecutor.execute { drainPendingPersists() }
            }
        }
    }

    /**
     * 把一份快照完整写入 .tmp 后原子替换主文件。
     * - 先写独立的 .tmp.new 暂存文件，完整写完后才替换 .tmp：写失败（如磁盘满）只删除半截暂存文件，
     *   既不破坏主文件，也不破坏之前可能留存的完整 .tmp，返回 false；
     * - rename 失败（个别文件系统不能覆盖既有文件）：退化为覆盖复制；复制也失败时保留完整 .tmp 供下次启动恢复，
     *   绝不先删除主文件。
     */
    private fun persistSnapshotToDisk(snapshot: AppDataSnapshot): Boolean {
        val tmpFile = File(appContext.filesDir, "haiyu_schedule_v1.json.tmp")
        val stagedFile = File(appContext.filesDir, "haiyu_schedule_v1.json.tmp.new")
        try {
            val encoded = storageJson.encodeToString(snapshot)
            stagedFile.writeText(encoded, Charsets.UTF_8)
            if (!stagedFile.renameTo(tmpFile)) {
                // 个别文件系统 rename 不能覆盖既有 tmp：退化为复制后再删除暂存文件
                stagedFile.copyTo(tmpFile, overwrite = true)
                stagedFile.delete()
            }
        } catch (e: Exception) {
            Log.e(PERSIST_TAG, "写入本地数据失败", e)
            // 只清理半截的暂存文件；主文件与之前的 .tmp 都不受影响
            runCatching { stagedFile.delete() }
            return false
        }
        if (tmpFile.renameTo(dataFile)) return true
        return try {
            tmpFile.copyTo(dataFile, overwrite = true)
            tmpFile.delete()
            true
        } catch (e: Exception) {
            Log.e(PERSIST_TAG, "落盘 rename/复制失败，保留完整 .tmp 待下次启动恢复", e)
            false
        }
    }

    /**
     * 在重课冲突簇中置顶某门课程（优先展示于课表卡片、顶部提醒与课前通知；再次点击取消置顶）
     */
    fun togglePinConflictCourse(target: CourseItem, peers: List<CourseItem>): Boolean {
        val targetKey = GdouTimeRules.courseConflictKey(target)
        val peerKeys = peers.map { GdouTimeRules.courseConflictKey(it) }.toSet()
        return synchronized(stateLock) {
            val current = _state.value
            val existing = current.settings.pinnedConflictKeys.toMutableList()
            val wasPinned = targetKey in existing
            existing.removeAll { it in peerKeys || it == targetKey }
            if (!wasPinned) {
                existing.add(targetKey)
            }
            persist(current.copy(settings = current.settings.copy(pinnedConflictKeys = existing)))
            !wasPinned
        }
    }

    /**
     * 导出全量本地换机备份（课表 + 作业 DDL + 成绩 + 考试 + 设置，纯离线无账号密码）
     */
    fun exportFullBackupAndShare(context: Context): Boolean {
        val current = _state.value
        val sanitized = current.copy(
            settings = current.settings.copy(scheduleBgFileName = "")
        )
        val text = prettyJson.encodeToString(sanitized)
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
        val current = _state.value
        val sanitized = current.copy(
            settings = current.settings.copy(scheduleBgFileName = "")
        )
        val text = prettyJson.encodeToString(sanitized)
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
            val decoded = storageJson.decodeFromString(AppDataSnapshot.serializer(), cleaned)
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
            val decoded = storageJson.decodeFromString(AppDataSnapshot.serializer(), cleaned)
            val summary = decoded.backupContentSummary()
            if (!summary.isRecoverable) {
                return Result.failure(IllegalArgumentException("备份文件中没有可恢复的数据"))
            }
            val migrated = migrateAppSnapshot(decoded)
            // 当前摘要校验、安全快照、persist 必须在同一临界区，避免与设置/壁纸等写入互相覆盖
            return synchronized(stateLock) {
                val current = _state.value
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
                suppressNextExamHistoryForTermSwitch = false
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
     * 零权限保存自定义课表壁纸（单次流落盘缓冲 + ImageDecoder/BitmapFactory 双引擎适配 Android 8–17 与 HEIC/EXIF 旋转，
     * 自动等比压至 <= 1440px，仅存本机私有目录）
     */
    fun saveScheduleBackgroundFromUri(uri: Uri): Result<String> {
        var tempSrcFile: File? = null
        var decodedBitmap: Bitmap? = null
        var outputBitmap: Bitmap? = null
        return try {
            val stream = try {
                appContext.contentResolver.openInputStream(uri)
                    ?: appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.createInputStream()
            } catch (_: SecurityException) {
                return Result.failure(IllegalArgumentException("没有读取该图片的临时权限，请点「从系统文件选图」重试"))
            } catch (_: Exception) {
                null
            } ?: return Result.failure(IllegalArgumentException("无法打开所选图片，请确认图片未被移除后重试"))

            val maxInputBytes = 40L * 1024L * 1024L
            val tmp = File.createTempFile("wp_src_", ".img", appContext.cacheDir)
            tempSrcFile = tmp
            var totalCopied = 0L
            stream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        totalCopied += read
                        if (totalCopied > maxInputBytes) {
                            return Result.failure(IllegalArgumentException("所选图片体积过大（超过 40MB），请选择轻量图片"))
                        }
                        out.write(buf, 0, read)
                    }
                }
            }
            if (totalCopied <= 0L) {
                return Result.failure(IllegalArgumentException("所选图片内容为空（若为云相册照片请先下载到本地后再试）"))
            }

            decodedBitmap = decodeScaledWallpaperFile(tmp, maxDim = 1440)
                ?: return Result.failure(IllegalArgumentException("图片格式暂不支持或文件已损坏，请换一张 JPG/PNG/HEIC 图片"))

            val flattenNeeded = decodedBitmap.hasAlpha() || decodedBitmap.config != Bitmap.Config.ARGB_8888
            val bitmapToSave = if (flattenNeeded) {
                val safe = Bitmap.createBitmap(
                    decodedBitmap.width.coerceAtLeast(1),
                    decodedBitmap.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                val canvas = Canvas(safe)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(decodedBitmap, 0f, 0f, null)
                outputBitmap = safe
                safe
            } else {
                decodedBitmap
            }

            val newName = "schedule_bg_${System.currentTimeMillis()}.jpg"
            val dstFile = File(appContext.filesDir, newName)
            val dstTmp = File(appContext.filesDir, "$newName.tmp")
            val compressed = FileOutputStream(dstTmp).use { out ->
                bitmapToSave.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            if (!compressed || !dstTmp.exists() || dstTmp.length() <= 0L) {
                dstTmp.delete()
                return Result.failure(IllegalArgumentException("壁纸编码保存失败，请检查设备剩余存储空间"))
            }
            if (dstFile.exists()) dstFile.delete()
            if (!dstTmp.renameTo(dstFile)) {
                dstTmp.copyTo(dstFile, overwrite = true)
                dstTmp.delete()
            }

            // URI 读取/图片解码/压缩/落盘等重活都在锁外完成；最后在同一临界区重读当前状态、决定 oldName、删除旧图并 persist
            synchronized(stateLock) {
                val current = _state.value
                val oldName = current.settings.scheduleBgFileName
                val defaultAlpha = if (current.settings.courseCardAlpha >= 0.99f) 0.86f else current.settings.courseCardAlpha
                persist(
                    current.copy(
                        settings = current.settings.copy(
                            scheduleBgFileName = newName,
                            courseCardAlpha = defaultAlpha
                        )
                    )
                )
                if (oldName.isNotBlank() && oldName != newName) {
                    File(appContext.filesDir, oldName).delete()
                }
            }
            Result.success(newName)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("设置壁纸失败：${e.message ?: "未知错误"}"))
        } finally {
            outputBitmap?.let { if (!it.isRecycled) it.recycle() }
            decodedBitmap?.let { if (it !== outputBitmap && !it.isRecycled) it.recycle() }
            tempSrcFile?.delete()
        }
    }

    private fun decodeScaledWallpaperFile(srcFile: File, maxDim: Int = 1440): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val source = ImageDecoder.createSource(srcFile)
                return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    // Software allocator is mandatory so Bitmap.compress() never fails on HARDWARE bitmaps
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val (tw, th) = computeScaledTargetDimensions(info.size.width, info.size.height, maxDim)
                    if (tw > 0 && th > 0) {
                        decoder.setTargetSize(tw, th)
                    }
                }
            } catch (_: Throwable) {
                // Fall back to BitmapFactory if ImageDecoder fails on an uncommon container
            }
        }
        return decodeViaBitmapFactory(srcFile, maxDim)
    }

    private fun decodeViaBitmapFactory(srcFile: File, maxDim: Int = 1440): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Note: decodeFile with inJustDecodeBounds=true always returns null; inspect outWidth/outHeight instead
        BitmapFactory.decodeFile(srcFile.absolutePath, boundsOpts)
        val srcW = boundsOpts.outWidth
        val srcH = boundsOpts.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        val sample = computeBitmapInSampleSize(srcW, srcH, maxDim)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(srcFile.absolutePath, decodeOpts) ?: return null
        val (targetW, targetH) = computeScaledTargetDimensions(decoded.width, decoded.height, maxDim)
        if (decoded.width == targetW && decoded.height == targetH) return decoded
        val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        if (scaled !== decoded && !decoded.isRecycled) decoded.recycle()
        return scaled
    }

    fun clearScheduleBackground() {
        synchronized(stateLock) {
            val current = _state.value
            val oldName = current.settings.scheduleBgFileName
            persist(current.copy(settings = current.settings.copy(scheduleBgFileName = "")))
            if (oldName.isNotBlank()) {
                File(appContext.filesDir, oldName).delete()
            }
        }
    }

    fun getScheduleBackgroundFile(fileName: String): File? {
        if (fileName.isBlank()) return null
        val f = File(appContext.filesDir, fileName)
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun toggleFavoriteBuilding(campus: GdouCampus, building: String): Boolean {
        val normalized = building.trim()
        if (normalized.isEmpty()) return false
        val key = "${campus.id}|$normalized"
        return synchronized(stateLock) {
            val current = _state.value
            val existing = current.settings.favoriteBuildings.toMutableList()
            val added = if (key in existing) {
                existing.removeAll { it == key }
                false
            } else {
                existing.add(0, key)
                true
            }
            persist(current.copy(settings = current.settings.copy(favoriteBuildings = existing)))
            added
        }
    }

    fun toggleFavoriteClassroom(
        campus: GdouCampus,
        building: String,
        roomName: String,
        seats: String = "",
        roomType: String = ""
    ): Boolean {
        val cleanRoom = roomName.trim()
        val cleanBuilding = building.trim()
        if (cleanRoom.isEmpty()) return false
        val matchPrefix = "${campus.id}|$cleanBuilding|$cleanRoom|"
        val legacyExact = "${campus.id}|$cleanBuilding|$cleanRoom"
        val encoded = "$matchPrefix${seats.trim()}|${roomType.trim()}"
        return synchronized(stateLock) {
            val current = _state.value
            val existing = current.settings.favoriteClassrooms.toMutableList()
            val wasPresent = existing.any { it.startsWith(matchPrefix) || it == legacyExact }
            existing.removeAll { it.startsWith(matchPrefix) || it == legacyExact }
            val added = if (!wasPresent) {
                existing.add(0, encoded)
                true
            } else {
                false
            }
            persist(current.copy(settings = current.settings.copy(favoriteClassrooms = existing)))
            added
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        synchronized(stateLock) {
            val current = _state.value
            persist(current.copy(settings = transform(current.settings)))
        }
    }

    fun replaceSyncedCourses(
        courses: List<CourseItem>,
        semesterStartDate: String?,
        totalWeeks: Int?,
        academicYearLabel: String?,
        yearCode: String? = null,
        semesterCode: String? = null,
        detectedCampusId: String? = null,
        practiceCourses: List<PracticeCourseItem> = emptyList()
    ): GdouCampus? {
        return synchronized(stateLock) {
        val current = _state.value
        // 只保留用户自己添加的 manual 课；周次覆盖生成的单周副本会按最新教务基线重建
        val manualCourses = current.courses.filter { it.isManual && it.rescheduleMoveId.isBlank() }
        // Preserve user's local notes & attendance counts across re-syncs!
        val mergedCourses = mergeSyncedCourseMetadata(current.courses, courses)
        val nowLabel = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val syncEpochMs = System.currentTimeMillis()
        val detectedCampus = GdouCampus.fromIdOrNull(detectedCampusId)
        val nextSettings = current.settings.copy(
            campus = detectedCampus ?: current.settings.campus,
            semesterStartDate = semesterStartDate?.takeIf { it.isNotBlank() } ?: current.settings.semesterStartDate,
            totalWeeks = (totalWeeks ?: current.settings.totalWeeks).coerceIn(1, 30),
            academicYearLabel = academicYearLabel?.takeIf { it.isNotBlank() } ?: current.settings.academicYearLabel,
            lastSyncYearCode = yearCode?.takeIf { it.isNotBlank() } ?: current.settings.lastSyncYearCode,
            lastSyncSemesterCode = semesterCode?.takeIf { it.isNotBlank() } ?: current.settings.lastSyncSemesterCode,
            lastSyncTime = nowLabel,
            lastSyncEpochMs = syncEpochMs
        )
        // 覆盖记录绑定学年/学期：只应用当前学期的记录，其他学期的原样保留（切回去仍可重建，不再被裁剪）
        val termScope = nextSettings.termScope()
        val (applicableMoves, otherTermMoves) = partitionCourseWeekMovesForTerm(
            current.settings.courseWeekMoves,
            termScope
        )
        val moveApplied = applyCourseWeekMoves(mergedCourses, applicableMoves)
        val coloredCourses = assignStableCourseColors(moveApplied.syncedCourses + moveApplied.generatedCourses)
        val retainedMoves = otherTermMoves + moveApplied.activeMoves + moveApplied.inactiveMoves
        val nextCourses = coloredCourses + manualCourses
        // 「调课动态」：比较提交前的 effective 课表与本次提交后的新 effective 课表（覆盖副本与手工课不参与噪音检测）
        suppressNextExamHistoryForTermSwitch = isTermSwitchForCourses(current, nextSettings)
        val courseHistoryEvent = buildCourseSyncHistoryEvent(
            previous = current,
            nextCourses = nextCourses,
            nextSettings = nextSettings,
            epochMs = syncEpochMs,
            nextPracticeCount = practiceCourses.size
        )
        val nextSyncEvents = if (courseHistoryEvent != null) {
            appendSyncHistoryEvent(current.syncEvents, courseHistoryEvent)
        } else current.syncEvents
        // 「历史学期课表」：真实切学期且旧课表有非示例/非纯手工内容时，先把旧学期 effective 课表留档再覆盖
        val archiveOnTermSwitch = buildArchiveOnTermSwitch(
            previous = current,
            nextSettings = nextSettings,
            nowMs = syncEpochMs
        )
        val nextArchivedTimetables = if (archiveOnTermSwitch != null) {
            upsertArchivedTimetable(current.archivedTimetables, archiveOnTermSwitch)
        } else current.archivedTimetables
        // Automatically clean up leftover demo tasks / demo grades / demo exams once real courses are synced!
        val cleanedTasks = current.tasks.filterNot { isLegacyOrFlaggedDemoTask(it) }
        val cleanedGrades = current.grades.filterNot { isLegacyOrFlaggedDemoGrade(it) }
        val cleanedExams = current.exams.filterNot { isLegacyOrFlaggedDemoExam(it) }
        persist(
            current.copy(
                courses = nextCourses,
                practiceCourses = practiceCourses,
                tasks = cleanedTasks,
                grades = cleanedGrades,
                exams = cleanedExams,
                settings = nextSettings.copy(courseWeekMoves = retainedMoves),
                syncEvents = nextSyncEvents,
                archivedTimetables = nextArchivedTimetables
            )
        )
        detectedCampus
        }
    }

    private fun isLegacyOrFlaggedDemoTask(t: TodoTaskItem): Boolean {
        if (t.isDemo) return true
        return t.note.startsWith("示例：") ||
            (t.title == "高数第 5 章课后习题" && t.courseName == "高等数学A(上)") ||
            (t.title == "数据结构实验报告（链表与栈）" && t.courseName == "数据结构与算法实验")
    }

    private fun isLegacyOrFlaggedDemoGrade(g: GradeItem): Boolean {
        if (g.isDemo) return true
        if (g.isSimulated) return false
        return (g.courseName == "线性代数" && g.teacher == "王启明" && g.score == "91") ||
            (g.courseName == "C语言程序设计" && g.teacher == "林海涛" && g.score == "95") ||
            (g.courseName == "大学物理B" && g.teacher == "赵志远" && g.score == "84")
    }

    private fun isLegacyOrFlaggedDemoExam(e: ExamItem): Boolean {
        if (e.isDemo) return true
        return e.courseName.contains("[示例]")
    }

    fun upsertCourse(course: CourseItem) {
        synchronized(stateLock) {
        val current = _state.value
        val existingIdx = current.courses.indexOfFirst { it.id == course.id }
        val existing = if (existingIdx >= 0) current.courses[existingIdx] else null
        val linkedMove = existing?.rescheduleMoveId?.takeIf { it.isNotBlank() }?.let { moveId ->
            current.settings.courseWeekMoves.firstOrNull { it.id == moveId }
        }
        // 悬空的 rescheduleMoveId（旧分享码等）会让副本在同步时被当成“待重建副本”丢掉；保存时直接降级为普通手工课
        val safeCourse = if (course.rescheduleMoveId.isNotBlank() &&
            current.settings.courseWeekMoves.none { it.id == course.rescheduleMoveId }
        ) course.copy(rescheduleMoveId = "") else course
        val nextList = current.courses.toMutableList()
        var nextMoves = current.settings.courseWeekMoves
        if (existingIdx >= 0 && existing != null && linkedMove != null) {
            // 编辑的是单周调课/调休副本：修改要写回所属 move，否则下次同步会被“基线 + 旧 move”重建覆盖。
            val singleWeek = safeCourse.weeks.singleOrNull()
            val updatedMove = linkedMove.copy(
                targetWeek = singleWeek ?: linkedMove.targetWeek,
                targetDayOfWeek = safeCourse.dayOfWeek,
                targetStartSection = safeCourse.startSection,
                targetEndSection = safeCourse.endSection,
                targetLocation = safeCourse.location.trim(),
                targetName = if (safeCourse.name != existing.name) safeCourse.name else linkedMove.targetName,
                targetTeacher = if (safeCourse.teacher != existing.teacher) safeCourse.teacher else linkedMove.targetTeacher,
                targetNote = if (safeCourse.note != existing.note) safeCourse.note else linkedMove.targetNote
            )
            nextMoves = current.settings.courseWeekMoves.map { if (it.id == linkedMove.id) updatedMove else it }
            nextList[existingIdx] = safeCourse.copy(weeks = listOf(updatedMove.targetWeek))
        } else if (existingIdx >= 0) {
            nextList[existingIdx] = safeCourse
        } else {
            val assignedColor = if (safeCourse.colorIndex >= 0) safeCourse.colorIndex else nextColorForName(safeCourse.name, current.courses)
            nextList.add(safeCourse.copy(colorIndex = assignedColor))
        }
        persist(current.copy(courses = nextList, settings = current.settings.copy(courseWeekMoves = nextMoves)))
        }
    }

    fun deleteCourse(courseId: String) {
        synchronized(stateLock) {
        val current = _state.value
        val target = current.courses.firstOrNull { it.id == courseId }
        val scope = current.settings.termScope()
        val remainingMoves = when {
            target == null -> current.settings.courseWeekMoves
            target.rescheduleMoveId.isNotBlank() ->
                current.settings.courseWeekMoves.filterNot { it.id == target.rescheduleMoveId }
            !target.isManual ->
                current.settings.courseWeekMoves.filterNot { it.matchesSource(target) && it.belongsToTerm(scope) }
            else -> current.settings.courseWeekMoves
        }
        val remainingMoveIds = remainingMoves.map { it.id }.toSet()
        val removedMoveIds = current.settings.courseWeekMoves
            .map { it.id }
            .filterNot { it in remainingMoveIds }
            .toSet()
        persist(
            current.copy(
                // 删除基线课时，一并清掉由被删 move 生成的孤儿副本（之前会残留到下次同步）
                courses = current.courses.filterNot { c ->
                    c.id == courseId || (c.rescheduleMoveId.isNotBlank() && c.rescheduleMoveId in removedMoveIds)
                },
                settings = current.settings.copy(courseWeekMoves = remainingMoves)
            )
        )
        }
    }

    /**
     * 快速更新单门课的课堂笔记 / 考勤备忘（无需进入完整编辑表单）
     */
    fun updateCourseNote(courseId: String, newNote: String) {
        synchronized(stateLock) {
        val current = _state.value
        val trimmed = newNote.trim()
        val target = current.courses.firstOrNull { it.id == courseId }
        val linkedMoveId = target?.rescheduleMoveId?.takeIf { it.isNotBlank() }
        // 单周调课/调休副本的笔记属于该 move 的本地覆盖，写进 move 才不会在下次同步被重建覆盖
        val nextMoves = if (linkedMoveId != null && current.settings.courseWeekMoves.any { it.id == linkedMoveId }) {
            current.settings.courseWeekMoves.map { if (it.id == linkedMoveId) it.copy(targetNote = trimmed) else it }
        } else current.settings.courseWeekMoves
        val updated = current.courses.map { c ->
            if (c.id == courseId) c.copy(note = trimmed) else c
        }
        persist(current.copy(courses = updated, settings = current.settings.copy(courseWeekMoves = nextMoves)))
        }
    }

    /**
     * 快速更新单门课的考勤/平时分小记（请假/缺勤 或 发言/加分次数，同步应用至同名课程便于跨节统计）
     */
    fun updateCourseAttendance(courseId: String, absenceDelta: Int, bonusDelta: Int) {
        synchronized(stateLock) {
        val current = _state.value
        val targetName = current.courses.firstOrNull { it.id == courseId }?.name?.trim() ?: return
        val updated = current.courses.map { c ->
            if (c.id == courseId || c.name.trim() == targetName) {
                c.copy(
                    absenceCount = (c.absenceCount + absenceDelta).coerceIn(0, 99),
                    bonusCount = (c.bonusCount + bonusDelta).coerceIn(0, 99)
                )
            } else c
        }
        persist(current.copy(courses = updated))
        }
    }

    /**
     * 仅调本周（单次临时调课）：将该课程的指定周次独立拆分到新时间/教室，完全不影响其他周次！
     */
    fun rescheduleSingleWeek(
        courseId: String,
        weekNumber: Int,
        newDay: Int,
        newStartSection: Int,
        newEndSection: Int,
        newLocation: String
    ): Boolean {
        return synchronized(stateLock) {
        val current = _state.value
        val src = current.courses.firstOrNull { it.id == courseId } ?: return false
        if (weekNumber !in src.weeks) return false
        val cleanLocation = newLocation.trim()

        // 已由单周覆盖生成的副本再次被调整：直接改所属 move 的目标，不另起一条。
        if (src.isManual && src.rescheduleMoveId.isNotBlank()) {
            val linked = current.settings.courseWeekMoves.firstOrNull { it.id == src.rescheduleMoveId }
            if (linked != null) {
                val newMoves = current.settings.courseWeekMoves.map { m ->
                    if (m.id == linked.id) m.copy(
                        targetDayOfWeek = newDay,
                        targetStartSection = newStartSection,
                        targetEndSection = newEndSection,
                        targetLocation = cleanLocation
                    ) else m
                }
                val updated = current.courses.map { c ->
                    if (c.id == courseId) c.copy(
                        dayOfWeek = newDay,
                        startSection = newStartSection,
                        endSection = newEndSection,
                        location = cleanLocation
                    ) else c
                }
                persist(current.copy(courses = updated, settings = current.settings.copy(courseWeekMoves = newMoves)))
                return true
            }
        }

        val shiftNote = "第${weekNumber}周临时调课（原${GdouTimeRules.dayOfWeekLabel(src.dayOfWeek)} ${src.startSection}-${src.endSection}节）"
        // 只有来自教务基线的课程才需要持久化 move；用户手加课本来就永久保留。
        val currentScope = current.settings.termScope()
        val newMove = if (!src.isManual) {
            CourseWeekMove(
                sourceName = src.name,
                sourceDayOfWeek = src.dayOfWeek,
                sourceStartSection = src.startSection,
                sourceEndSection = src.endSection,
                sourceWeek = weekNumber,
                targetWeek = weekNumber,
                targetDayOfWeek = newDay,
                targetStartSection = newStartSection,
                targetEndSection = newEndSection,
                targetLocation = cleanLocation,
                noteSuffix = shiftNote,
                scopeYearCode = currentScope.yearCode,
                scopeSemesterCode = currentScope.semesterCode,
                scopeSemesterStartDate = currentScope.startDate
            )
        } else null

        val updated = current.courses.toMutableList()
        val remainingWeeks = src.weeks.filter { it != weekNumber }
        if (remainingWeeks.isEmpty()) {
            updated.removeAll { it.id == courseId }
        } else {
            val idx = updated.indexOfFirst { it.id == courseId }
            if (idx >= 0) updated[idx] = src.copy(weeks = remainingWeeks)
        }

        updated.add(
            src.copy(
                id = UUID.randomUUID().toString(),
                dayOfWeek = newDay,
                startSection = newStartSection,
                endSection = newEndSection,
                location = cleanLocation,
                weeks = listOf(weekNumber),
                note = if (src.note.isBlank()) shiftNote else "${src.note} · $shiftNote",
                customStartTime = null,
                customEndTime = null,
                isManual = true,
                rescheduleMoveId = newMove?.id.orEmpty()
            )
        )
        persist(
            current.copy(
                courses = updated,
                settings = if (newMove != null) {
                    current.settings.copy(courseWeekMoves = current.settings.courseWeekMoves + newMove)
                } else current.settings
            )
        )
        true
        }
    }

    fun applyHolidayShift(
        sourceWeek: Int,
        sourceDay: Int,
        targetWeek: Int,
        targetDay: Int,
        moveInsteadOfCopy: Boolean
    ): Int {
        return synchronized(stateLock) {
        val current = _state.value
        val plan = planHolidayShift(
            courses = current.courses,
            moves = current.settings.courseWeekMoves,
            sourceWeek = sourceWeek,
            sourceDay = sourceDay,
            targetWeek = targetWeek,
            targetDay = targetDay,
            moveInsteadOfCopy = moveInsteadOfCopy,
            newMoveScope = current.settings.termScope()
        )
        if (plan.matchedCount == 0) return 0
        persist(
            current.copy(
                courses = plan.courses,
                settings = current.settings.copy(courseWeekMoves = plan.moves)
            )
        )
        plan.matchedCount
        }
    }

    // ==================== 作业 / 实验 DDL 管理 ====================

    fun upsertTask(task: TodoTaskItem) {
        synchronized(stateLock) {
        val current = _state.value
        val list = current.tasks.toMutableList()
        val idx = list.indexOfFirst { it.id == task.id }
        if (idx >= 0) list[idx] = task else list.add(0, task)
        persist(current.copy(tasks = list))
        }
    }

    fun toggleTaskDone(taskId: String) {
        synchronized(stateLock) {
        val current = _state.value
        val list = current.tasks.map { if (it.id == taskId) it.copy(isDone = !it.isDone) else it }
        persist(current.copy(tasks = list))
        }
    }

    fun deleteTask(taskId: String) {
        synchronized(stateLock) {
        val current = _state.value
        persist(current.copy(tasks = current.tasks.filterNot { it.id == taskId }))
        }
    }

    fun clearCompletedTasks(): Int {
        return synchronized(stateLock) {
        val current = _state.value
        val removed = current.tasks.count { it.isDone }
        if (removed > 0) {
            persist(current.copy(tasks = current.tasks.filterNot { it.isDone }))
        }
        removed
        }
    }

    // ==================== 成绩与考试 ====================

    fun replaceSyncedGrades(grades: List<GradeItem>, levelExams: List<LevelExamItem> = emptyList()) {
        synchronized(stateLock) {
        val current = _state.value
        val simulated = current.grades.filter { it.isSimulated }
        // 教务分项与用户手写备忘分字段保存；同步只更新 breakdown，userMemo 按稳定身份继承
        val merged = mergeSyncedGrades(current.grades, grades)
        val nowLabel = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val syncEpochMs = System.currentTimeMillis()
        persist(
            current.copy(
                grades = merged + simulated,
                levelExams = if (levelExams.isNotEmpty()) levelExams else current.levelExams,
                settings = current.settings.copy(lastSyncTime = nowLabel, lastSyncEpochMs = syncEpochMs)
            )
        )
        }
    }

    fun upsertGrade(grade: GradeItem) {
        synchronized(stateLock) {
        val current = _state.value
        val list = current.grades.toMutableList()
        val idx = list.indexOfFirst { it.id == grade.id }
        if (idx >= 0) list[idx] = grade else list.add(0, grade)
        persist(current.copy(grades = list))
        }
    }

    fun deleteGrade(gradeId: String) {
        synchronized(stateLock) {
        val current = _state.value
        persist(current.copy(grades = current.grades.filterNot { it.id == gradeId }))
        }
    }

    fun replaceSyncedExams(exams: List<ExamItem>) {
        synchronized(stateLock) {
        val current = _state.value
        val manual = current.exams.filter { it.isManual }
        val pinnedKeys = current.exams
            .filter { !it.isManual && it.isPinned }
            .map { "${it.courseName.trim()}|${it.examTimeRaw.trim()}" }
            .toSet()
        val pinnedNames = current.exams
            .filter { !it.isManual && it.isPinned }
            .map { it.courseName.trim() }
            .toSet()
        val merged = exams.map { ex ->
            val wasPinned = "${ex.courseName.trim()}|${ex.examTimeRaw.trim()}" in pinnedKeys ||
                ex.courseName.trim() in pinnedNames
            if (wasPinned) ex.copy(isPinned = true) else ex
        }
        val nowLabel = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val syncEpochMs = System.currentTimeMillis()
        val nextExams = merged + manual
        // 学期切换后的首次考试同步不把整批旧考试当“移除+新增”；消费掉 replaceSyncedCourses 留下的标记
        val suppressExamHistory = suppressNextExamHistoryForTermSwitch
        suppressNextExamHistoryForTermSwitch = false
        val examHistoryEvent = buildExamSyncHistoryEvent(
            previous = current,
            nextExams = nextExams,
            epochMs = syncEpochMs,
            suppressForTermSwitch = suppressExamHistory
        )
        val nextSyncEvents = if (examHistoryEvent != null) {
            appendSyncHistoryEvent(current.syncEvents, examHistoryEvent)
        } else current.syncEvents
        persist(
            current.copy(
                exams = nextExams,
                settings = current.settings.copy(lastSyncTime = nowLabel, lastSyncEpochMs = syncEpochMs),
                syncEvents = nextSyncEvents
            )
        )
        }
    }

    fun toggleExamPin(examId: String): Boolean {
        return synchronized(stateLock) {
        val current = _state.value
        var nextPinned = false
        val updated = current.exams.map { ex ->
            if (ex.id == examId) {
                nextPinned = !ex.isPinned
                ex.copy(isPinned = nextPinned)
            } else ex
        }
        persist(current.copy(exams = updated))
        nextPinned
        }
    }

    fun upsertExam(exam: ExamItem) {
        synchronized(stateLock) {
        val current = _state.value
        val list = current.exams.toMutableList()
        val idx = list.indexOfFirst { it.id == exam.id }
        if (idx >= 0) list[idx] = exam else list.add(0, exam)
        persist(current.copy(exams = list))
        }
    }

    fun deleteExam(examId: String) {
        synchronized(stateLock) {
        val current = _state.value
        persist(current.copy(exams = current.exams.filterNot { it.id == examId }))
        }
    }

    // ==================== 课表分享码导入/导出（同班一键互传） ====================

    fun exportScheduleShareCode(): String? {
        val bundle = _state.value.buildShareableScheduleBundle() ?: return null
        return compactJson.encodeToString(bundle)
    }

    fun parseScheduleShareCode(raw: String): Result<ScheduleShareBundle> {
        return try {
            val cleaned = raw.trim()
            val startIdx = cleaned.indexOf('{')
            val endIdx = cleaned.lastIndexOf('}')
            if (startIdx < 0 || endIdx <= startIdx) {
                return Result.failure(IllegalArgumentException("未识别到有效的海屿课表分享码"))
            }
            val bundle = compactJson.decodeFromString(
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
            val current = _state.value
            val next = applyScheduleShareBundle(current, bundle)
            saveSafetySnapshot("导入同班分享码")
            suppressNextExamHistoryForTermSwitch = false
            persist(next)
            Result.success(next.courses.size)
        }
    }

    fun loadDemoData() {
        synchronized(stateLock) {
        val current = _state.value
        val campus = current.settings.campus
        val mondayThisWeek = LocalDate.now().with(DayOfWeek.MONDAY).minusWeeks(4)
        val demoTasks = listOf(
            TodoTaskItem(
                title = "数据结构实验报告（链表与栈）",
                courseName = "数据结构与算法实验",
                dueDate = LocalDate.now().plusDays(2).format(DateTimeFormatter.ISO_LOCAL_DATE),
                note = "示例：在课表点任意课程即可快捷添加作业 DDL",
                isDemo = true
            ),
            TodoTaskItem(
                title = "高数第 5 章课后习题",
                courseName = "高等数学A(上)",
                dueDate = LocalDate.now().plusDays(5).format(DateTimeFormatter.ISO_LOCAL_DATE),
                isDemo = true
            )
        )
        saveSafetySnapshot("加载示例课表")
        suppressNextExamHistoryForTermSwitch = false
        persist(
            current.copy(
                courses = GdouTimeRules.createDemoCourses(campus),
                grades = GdouTimeRules.createDemoGrades(),
                exams = GdouTimeRules.createDemoExams(campus),
                tasks = demoTasks,
                settings = current.settings.copy(
                    semesterStartDate = mondayThisWeek.format(DateTimeFormatter.ISO_LOCAL_DATE),
                    totalWeeks = 20,
                    academicYearLabel = "${campus.label}示例课表",
                    courseWeekMoves = emptyList()
                ),
                syncEvents = emptyList()
            )
        )
        }
    }

    fun clearAllAcademicData() {
        synchronized(stateLock) {
        val current = _state.value
        saveSafetySnapshot("清空本地学术数据")
        suppressNextExamHistoryForTermSwitch = false
        persist(
            current.copy(
                courses = emptyList(),
                practiceCourses = emptyList(),
                grades = emptyList(),
                levelExams = emptyList(),
                exams = emptyList(),
                tasks = emptyList(),
                settings = current.settings.copy(courseWeekMoves = emptyList()),
                syncEvents = emptyList(),
                // 清空学业数据时一并清掉历史学期档案；操作前的自动快照（saveSafetySnapshot）可撤销恢复
                archivedTimetables = emptyList()
            )
        )
        }
    }

    private fun nextColorForName(name: String, existing: List<CourseItem>): Int {
        existing.firstOrNull { it.name.trim() == name.trim() && it.colorIndex >= 0 }?.let {
            return it.colorIndex
        }
        return kotlin.math.abs(name.hashCode()) % 12
    }

    companion object {
        @Volatile
        private var instance: AppRepository? = null

        fun getInstance(context: Context): AppRepository {
            return instance ?: synchronized(this) {
                instance ?: AppRepository(context).also { instance = it }
            }
        }
    }
}

internal fun computeScaledTargetDimensions(
    srcWidth: Int,
    srcHeight: Int,
    maxDim: Int = 1440
): Pair<Int, Int> {
    val safeMax = maxDim.coerceAtLeast(1)
    if (srcWidth <= 0 || srcHeight <= 0) return safeMax to safeMax
    if (srcWidth <= safeMax && srcHeight <= safeMax) return srcWidth to srcHeight
    val scale = safeMax.toFloat() / maxOf(srcWidth, srcHeight).toFloat()
    val w = (srcWidth * scale).toInt().coerceIn(1, safeMax)
    val h = (srcHeight * scale).toInt().coerceIn(1, safeMax)
    return w to h
}

internal fun computeBitmapInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    maxDim: Int = 1440
): Int {
    val safeMax = maxDim.coerceAtLeast(1)
    if (srcWidth <= 0 || srcHeight <= 0) return 1
    var sample = 1
    while (srcWidth / sample > safeMax || srcHeight / sample > safeMax) {
        sample *= 2
    }
    return sample
}

internal fun mergeSyncedCourseMetadata(
    previousCourses: List<CourseItem>,
    syncedCourses: List<CourseItem>
): List<CourseItem> {
    val nonManualPrev = previousCourses.filterNot { it.isManual }
    val prevBySlot = nonManualPrev.associateBy {
        "${it.name.trim()}|${it.dayOfWeek}|${it.startSection}|${it.endSection}"
    }
    val prevByName = nonManualPrev
        .filter { it.note.isNotBlank() || it.absenceCount > 0 || it.bonusCount > 0 }
        .associateBy { it.name.trim() }
    return syncedCourses.map { c ->
        val matched = prevBySlot["${c.name.trim()}|${c.dayOfWeek}|${c.startSection}|${c.endSection}"]
            ?: prevByName[c.name.trim()]
        if (matched != null) {
            c.copy(
                courseType = c.courseType.ifBlank { matched.courseType },
                examMethod = c.examMethod.ifBlank { matched.examMethod },
                classGroup = c.classGroup.ifBlank { matched.classGroup },
                totalHours = c.totalHours.ifBlank { matched.totalHours },
                note = matched.note.ifBlank { c.note },
                absenceCount = if (c.absenceCount > 0) c.absenceCount else matched.absenceCount,
                bonusCount = if (c.bonusCount > 0) c.bonusCount else matched.bonusCount
            )
        } else c
    }
}

internal fun assignStableCourseColors(courses: List<CourseItem>): List<CourseItem> {
    val colorMap = LinkedHashMap<String, Int>()
    var nextIdx = 0
    return courses.map { c ->
        val key = c.name.trim()
        val idx = colorMap.getOrPut(key) {
            val assigned = nextIdx % 12
            nextIdx++
            assigned
        }
        c.copy(colorIndex = idx)
    }
}

/**
 * 分享码的显式白名单：只导出课表本身（课名/教师/教室/节次/周次/学分等）与当前学期的单周调课记录。
 * 课堂笔记 note、缺勤/加分次数 absenceCount/bonusCount、自定义时间 customStartTime/customEndTime 属个人数据，
 * 一律不导出；move 上可能保存的备注覆盖 targetNote 同样清掉。
 */
internal fun AppDataSnapshot.buildShareableScheduleBundle(): ScheduleShareBundle? {
    if (courses.isEmpty()) return null
    val scope = settings.termScope()
    val shareableMoves = settings.courseWeekMoves
        .filter { it.belongsToTerm(scope) }
        .map { it.copy(targetNote = null) }
    val shareableMoveIds = shareableMoves.map { it.id }.toSet()
    return ScheduleShareBundle(
        campus = settings.campus,
        semesterStartDate = settings.semesterStartDate,
        totalWeeks = settings.totalWeeks,
        academicYearLabel = settings.academicYearLabel,
        courses = courses.map { it.toShareableCourse(shareableMoveIds) },
        courseWeekMoves = shareableMoves
    )
}

internal fun CourseItem.toShareableCourse(shareableMoveIds: Set<String>): CourseItem = CourseItem(
    id = "",
    name = name,
    teacher = teacher,
    location = location,
    dayOfWeek = dayOfWeek,
    startSection = startSection,
    endSection = endSection,
    weeks = weeks,
    colorIndex = colorIndex,
    credit = credit,
    courseType = courseType,
    examMethod = examMethod,
    classGroup = classGroup,
    totalHours = totalHours,
    // note / absenceCount / bonusCount / customStartTime / customEndTime 为个人字段，显式不导出
    isManual = isManual,
    rescheduleMoveId = rescheduleMoveId.takeIf { it.isNotBlank() && it in shareableMoveIds }.orEmpty()
)

/**
 * 导入分享码的纯状态计算：
 * - 新分享码带 courseWeekMoves：副本的 rescheduleMoveId 保留，接收方下次同步自己的教务后仍能重建调课；
 * - 旧分享码（v3.7.1 及更早）只有已应用的课程、没有 moves：悬空的 rescheduleMoveId 清空，
 *   副本按普通手工单周课保留（向后兼容，不会再被同步丢掉）；
 * - 导入整体替换课程与当前学期的覆盖记录（由 UI 在调用前确认覆盖）。
 */
internal fun applyScheduleShareBundle(
    current: AppDataSnapshot,
    bundle: ScheduleShareBundle
): AppDataSnapshot {
    val effectiveStartDate = bundle.semesterStartDate.ifBlank { current.settings.semesterStartDate }
    val importedMoves = bundle.courseWeekMoves
        .distinctBy { it.id }
        .map { move ->
            if (move.hasTermScope()) move
            else move.copy(scopeSemesterStartDate = effectiveStartDate.trim())
        }
    val validMoveIds = importedMoves.map { it.id }.toSet()
    val importedCourses = assignStableCourseColors(
        bundle.courses.map { course ->
            val validMoveId = course.rescheduleMoveId.takeIf { it.isNotBlank() && it in validMoveIds }.orEmpty()
            course.copy(id = UUID.randomUUID().toString(), rescheduleMoveId = validMoveId)
        }
    )
    return current.copy(
        courses = importedCourses,
        settings = current.settings.copy(
            campus = bundle.campus,
            semesterStartDate = effectiveStartDate,
            totalWeeks = bundle.totalWeeks.coerceIn(1, 30),
            academicYearLabel = bundle.academicYearLabel.ifBlank { current.settings.academicYearLabel },
            courseWeekMoves = importedMoves
        ),
        // 导入的是别人的课表，不是本机同步历史；清空旧的“调课动态”，避免把两段无关课表的差异混进历史
        syncEvents = emptyList()
    )
}

/**
 * 本地快照迁移（幂等）：
 * A. settingsVersion < 3 时的旧数据迁移：
 *   1. 旧版用户手写成绩备忘：把旧的 breakdown 快照进 legacyBreakdown，明显非教务格式的旧值直接回填 userMemo；
 *   2. 旧 CourseWeekMove 没有学期作用域：按快照当时的 settings（lastSyncYearCode/lastSyncSemesterCode/semesterStartDate）补齐，
 *      这样升级后第一次切到别的学期同步，旧调课不会被误套到新学期，也不会丢；
 *   3. 清理悬空的 rescheduleMoveId（如旧分享码导入后没有对应 move 的副本），降级为普通手工课；
 *   4. 保留 v2.3.0 的 showWeekend 迁移。
 * B. 顶层 schemaVersion < SNAPSHOT_SCHEMA_VERSION 时只补 schemaVersion（不改 settingsVersion=3 的数据内容），
 *    新增设置字段（应用锁/防截屏/锁屏隐私/简报时间/已读公告键）都有默认值，旧 JSON 解码时自动补齐。
 */
internal fun migrateAppSnapshot(snapshot: AppDataSnapshot): AppDataSnapshot {
    val settingsNeedsMigration = snapshot.settings.settingsVersion < SNAPSHOT_SETTINGS_VERSION
    val schemaNeedsMigration = snapshot.schemaVersion < SNAPSHOT_SCHEMA_VERSION
    if (!settingsNeedsMigration && !schemaNeedsMigration) return snapshot
    val legacySettings = snapshot.settings
    if (!settingsNeedsMigration) {
        // 只需补顶层 schemaVersion：其余数据/设置原样保留（幂等）
        return snapshot.copy(schemaVersion = SNAPSHOT_SCHEMA_VERSION)
    }
    val legacyScope = legacySettings.termScope()
    val scopedMoves = legacySettings.courseWeekMoves.map { move ->
        if (move.hasTermScope()) move
        else move.copy(
            scopeYearCode = legacyScope.yearCode,
            scopeSemesterCode = legacyScope.semesterCode,
            scopeSemesterStartDate = legacyScope.startDate
        )
    }
    val moveIds = scopedMoves.map { it.id }.toSet()
    val sanitizedCourses = snapshot.courses.map { course ->
        if (course.rescheduleMoveId.isNotBlank() && course.rescheduleMoveId !in moveIds) {
            course.copy(rescheduleMoveId = "")
        } else course
    }
    return snapshot.copy(
        courses = sanitizedCourses,
        grades = migrateLegacyGradeMemos(snapshot.grades),
        settings = legacySettings.copy(
            showWeekend = if (legacySettings.settingsVersion < 2) true else legacySettings.showWeekend,
            settingsVersion = SNAPSHOT_SETTINGS_VERSION,
            courseWeekMoves = scopedMoves
        ),
        schemaVersion = SNAPSHOT_SCHEMA_VERSION
    )
}
