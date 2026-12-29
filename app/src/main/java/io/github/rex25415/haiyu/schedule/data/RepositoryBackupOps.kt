package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean

/** D3：示例态拒绝「立即备份」时返回给用户的明确中文原因（UI 直接把 failure.message 作为 toast）。 */
internal const val DEMO_MODE_BACKUP_REJECTED_REASON =
    "当前为示例课表（仅供体验），不会保存自动快照；请先同步真实课表或导入同学分享码"

/**
 * 操作前自动快照（撤销）与「数据时光机」多版本自动备份的编排。
 *
 * 并发边界：文件读取/解码/旧版迁移在 [stateLock] 外完成；凡是读取当前快照并提交新状态的地方，
 * 都在 AppRepository 传入的同一把 [stateLock] 内通过 [currentState] 重读、再经 [persist] 写入，
 * 保证与设置/壁纸/同步等其它写者互斥；[persist] 内部仍走 AppRepository 的单线程持久化队列。
 *
 * 启动性能（IR-02）：[autoBackupInfo] 与 [safetySnapshotInfo] 都不再在构造线程同步读盘——
 * 安全快照摘要由启动 IO 读完经 [initialSafetyInfo] 传入；自动快照目录（最多 12 份完整快照）仍只调度一次后台加载
 * （或注入的 [initialAutoBackupLoader]），扫描完成后在 [stateLock] 内用版本号（[autoBackupRevision]）校验再发布，
 * 避免把更早开始的扫描结果覆盖到期间已经更新过的列表上。
 * 本类只新增一个 daemon 加载线程（可用 [loadExecutor] 替换），不直接写主数据文件。
 */
internal class RepositoryBackupCoordinator(
    filesDir: File,
    private val stateLock: Any,
    private val currentState: () -> AppDataSnapshot,
    private val persist: (AppDataSnapshot) -> Unit,
    private val resetTermSwitchSuppression: () -> Unit,
    private val log: RepositoryLogSink = AndroidRepositoryLogSink,
    private val safetySnapshotStore: SafetySnapshotStore = SafetySnapshotStore(
        file = File(filesDir, "haiyu_safety_snapshot.json"),
        json = RepositoryJson.storage
    ),
    private val autoBackupStore: AutoBackupStore = AutoBackupStore(
        directory = File(filesDir, "auto_backups"),
        json = RepositoryJson.storage,
        legacySafetySnapshotFile = File(filesDir, "haiyu_safety_snapshot.json")
    ),
    loadExecutor: Executor? = null,
    /** 仅测试注入：替换初始自动快照加载器（默认：旧单槽迁移 + 全量列表）。 */
    private val initialAutoBackupLoader: (() -> List<AutoBackupInfo>)? = null,
    /** 仅测试注入：撤销快照在锁外读取/迁移之后、加锁提交之前调用，用于复现并发替换快照的竞态。 */
    private val onAfterSafetySnapshotRead: (() -> Unit)? = null,
    /** IR-02：启动 IO 已读出的安全快照摘要（best-effort，可为 null）；构造期不再同步 `readInfo()`。 */
    initialSafetyInfo: SafetySnapshotInfo? = null,
    /** 仅测试注入：每日备份的锁外 scan/hash 之后、加锁提交之前调用（用于验证锁语义与并发复核）。 */
    private val onAfterDailyBackupScan: (() -> Unit)? = null,
    /** 仅测试注入：锁外目录突变释放 autoStoreLock 之后、进入 stateLock 发布之前调用（用于复现 CA-01）。 */
    private val onBeforeAutoBackupPublish: (() -> Unit)? = null
) {
    /** 避免冷启动与 ON_RESUME 并发进入每日自动备份检查时重复扫描/哈希（single-flight）。 */
    private val dailyBackupInFlight = AtomicBoolean(false)

    private val _safetySnapshotInfo = MutableStateFlow(initialSafetyInfo)

    /** 最近一次批量覆盖前的自动快照信息；为 null 表示没有可撤销的快照。 */
    val safetySnapshotInfo: StateFlow<SafetySnapshotInfo?> = _safetySnapshotInfo.asStateFlow()

    private val _autoBackupInfo = MutableStateFlow<List<AutoBackupInfo>>(emptyList())

    /** 「数据时光机」多版本自动快照列表（按 savedAtMs 倒序）；构造后由后台加载填充，保存/删除/恢复后刷新。 */
    val autoBackupInfo: StateFlow<List<AutoBackupInfo>> = _autoBackupInfo.asStateFlow()

    /** 串行化对自动快照目录的读/写（后台迁移与前台保存不得交错）；锁序：stateLock → autoStoreLock。 */
    private val autoStoreLock = Any()

    /** 仅在 [stateLock] 内读写：每次发布新列表就 +1，使更早开始的初始加载结果失效。 */
    private var autoBackupRevision: Long = 0L

    /** 仅在 [autoStoreLock] 内递增：为每次锁外自动快照目录操作建立严格全序，防止晚到发布覆盖新状态。 */
    private var autoStoreMutationSeq: Long = 0L

    /** 仅在 [stateLock] 内读写：最近一次已发布列表对应的 [autoStoreMutationSeq]。 */
    private var publishedAutoStoreSeq: Long = 0L

    /** 仅在 [stateLock] 内读写：单槽撤销快照的进程内修订号（配合 [SafetySnapshotStore.lastSavedVersionToken] 替代锁内二次读盘解码）。 */
    private var safetySnapshotRevision: Long = 0L

    /**
     * 初始懒加载扫描结果（单次复用）：仅当发布后 [autoBackupRevision] 未变且尚未被消费时，供启动后的首次
     * 「每日自动备份」判断复用，避免刚解码完 12 份又立刻全量再解码一遍。由 [stateLock] 保护。
     * 同时记录扫描当时的 [autoStoreMutationSeq]，防止并发锁外突变后复用过期 scan（CA-01）。
     */
    private var cachedInitialScan: AutoBackupScan? = null
    private var cachedInitialScanRevision: Long = -1L
    private var cachedInitialScanSeq: Long = -1L

    /** 加载线程把刚完成的扫描及对应 seq 交给发布临界区（在 [stateLock] 内取走）；不跨线程共享其它状态。 */
    @Volatile
    private var pendingInitialScan: AutoBackupScan? = null

    @Volatile
    private var pendingInitialScanSeq: Long = -1L

    private val loaderExecutor: Executor = loadExecutor ?: Executors.newSingleThreadExecutor(
        ThreadFactory { runnable ->
            Thread(runnable, "haiyu-auto-backup-loader").apply { isDaemon = true }
        }
    )

    init {
        scheduleInitialAutoBackupLoad()
    }

    private fun <T> withAutoStore(block: () -> T): T = synchronized(autoStoreLock) { block() }

    /** 仅在 [stateLock] 内调用：发布新的自动快照列表并推进版本号，使更早开始的加载结果失效。 */
    private fun publishAutoBackupsLocked(infos: List<AutoBackupInfo>) {
        _autoBackupInfo.value = infos
        autoBackupRevision += 1L
        // 列表已变化：初始懒加载那次的 scan 缓存不再可信，及时释放（直到下次进入每日判断时重新扫描）。
        cachedInitialScan = null
        cachedInitialScanRevision = -1L
        cachedInitialScanSeq = -1L
    }

    /** 仅在 [stateLock] 内调用：按 [autoStoreMutationSeq] 拒绝乱序旧结果覆盖。 */
    private fun publishAutoBackupsIfLatestLocked(seq: Long, infos: List<AutoBackupInfo>) {
        if (seq > publishedAutoStoreSeq) {
            publishedAutoStoreSeq = seq
            publishAutoBackupsLocked(infos)
        }
    }

    private fun scheduleInitialAutoBackupLoad() {
        val loader: () -> List<AutoBackupInfo> = initialAutoBackupLoader ?: { loadInitialAutoBackupInfos() }
        try {
            loaderExecutor.execute {
                // 版本号在任务真正开始执行时读取：若这之后有保存/删除/刷新发布新列表，本次扫描结果作废。
                val startRevision = synchronized(stateLock) { autoBackupRevision }
                val infos = try {
                    loader()
                } catch (e: Exception) {
                    log.warn("读取自动快照目录失败", e)
                    null
                }
                if (infos != null) {
                    synchronized(stateLock) {
                        if (autoBackupRevision == startRevision) {
                            _autoBackupInfo.value = infos
                            // 暂存本次扫描结果及对应 seq 供每日备份复用；若期间已有新发布（revision 变了）则作废。
                            pendingInitialScan?.let { scan ->
                                cachedInitialScan = scan
                                cachedInitialScanRevision = autoBackupRevision
                                cachedInitialScanSeq = pendingInitialScanSeq
                            }
                        }
                    }
                }
                pendingInitialScan = null
                pendingInitialScanSeq = -1L
            }
        } catch (e: Exception) {
            log.warn("调度自动快照后台加载失败", e)
        }
    }

    private fun loadInitialAutoBackupInfos(): List<AutoBackupInfo> {
        return withAutoStore {
            // 旧单槽 haiyu_safety_snapshot.json 迁移：仅当新目录为空且旧快照有效时保存一份「旧版自动快照」（幂等）
            autoBackupStore.migrateLegacySafetySnapshotIfNeeded(System.currentTimeMillis())
            // 单次 scan：既生成初始列表，也把完整扫描结果（含各份 hash）与当时 seq 留给每日备份复用。
            val scan = autoBackupStore.scan()
            pendingInitialScanSeq = autoStoreMutationSeq
            pendingInitialScan = scan
            scan.infos
        }
    }

    /**
     * 在批量覆盖前留一份当前状态；即使写快照失败也绝不阻塞用户主动操作。调用方持有 stateLock；内部再同步防御，
     * 确保读到的是同一临界区里的当前快照。
     * 同时写入旧单槽 SafetySnapshotStore（保留「撤销上次批量覆盖」按钮兼容）与多版本 AutoBackupStore（数据时光机）。
     * [forceAutoBackup] = true 时忽略「与最新快照内容相同」去重（用于需固定 reason 的「从数据时光机恢复前」备份）。
     * [protectedIds] 透传给 AutoBackupStore 的裁剪逻辑（D3）：这些 id 的快照即使不是最新也不会被淘汰
     * （恢复目标快照本身必须保留）。
     * [writeUndoSlot] = false 时不覆盖旧单槽 SafetySnapshotStore（仅写多版本 AutoBackupStore）：
     * 处于示例态时导入分享码/恢复备份/时光机恢复不该把「加载示例前」的真实数据撤销槽换成示例数据。
     *
     * 自动快照保存走一次目录扫描的 `saveWithList`，直接用返回的列表刷新 [autoBackupInfo]（不再额外 listInfo 再解码一轮）。
     */
    fun saveSafetySnapshot(
        reason: String,
        forceAutoBackup: Boolean = false,
        protectedIds: Set<String> = emptySet(),
        writeUndoSlot: Boolean = true
    ) {
        synchronized(stateLock) {
            try {
                val current = currentState()
                val nowMs = System.currentTimeMillis()
                if (writeUndoSlot) {
                    safetySnapshotStore.save(current, reason, nowMs)?.let { info ->
                        _safetySnapshotInfo.value = info
                        safetySnapshotRevision += 1L
                    }
                }
                val savedPair = withAutoStore {
                    val res = autoBackupStore.saveWithList(
                        current,
                        reason,
                        nowMs,
                        dedupeSameContent = !forceAutoBackup,
                        protectedIds = protectedIds
                    )
                    res?.let { (++autoStoreMutationSeq) to it }
                }
                if (savedPair != null) {
                    publishAutoBackupsIfLatestLocked(savedPair.first, savedPair.second.all)
                }
            } catch (e: Exception) {
                log.warn("写入操作前自动快照失败", e)
            }
        }
    }

    /**
     * 撤销上一次批量覆盖（加载示例 / 清空 / 导入分享码 / 恢复备份前自动保存的状态）。
     * 成功后消费这份快照，避免后续误重复覆盖；无快照时返回明确错误。
     *
     * 并发消费（F9）：锁外读取并迁移快照；锁内**重新读取**安全快照并比较版本令牌（[versionToken]），
     * 若期间有更新的批量操作覆盖了单槽快照，则返回失败、不改状态也不清除新快照；确认未变后才 persist + clear + 复位。
     * 恢复策略统一走 [RestorePolicy]：保留当前壁纸引用、抬升版本号、保留无档案旧快照场景的本机历史课表。
     */
    fun restoreSafetySnapshot(): Result<String> {
        return try {
            // 读盘前采样单进程修订号；锁内仅做 O(1) 修订号与令牌复核，避免第二次读盘和整份 JSON 解码（B-01/R3）。
            val startRevision = synchronized(stateLock) { safetySnapshotRevision }
            // 文件读取/解码/迁移在锁外完成，避免大文件阻塞其它状态的读改写
            val envelope = safetySnapshotStore.readEnvelope()
                ?: return Result.failure(
                    IllegalArgumentException("没有可撤销的自动快照（仅在加载示例、清空数据、导入分享码、恢复备份前自动保存）")
                )
            val expectedVersion = envelope.versionToken()
            val migrated = migrateAppSnapshot(envelope.snapshot)
            onAfterSafetySnapshotRead?.invoke()
            val outcome: Result<String> = synchronized(stateLock) {
                val knownToken = safetySnapshotStore.lastSavedVersionToken
                if (safetySnapshotRevision != startRevision || (knownToken != null && knownToken != expectedVersion)) {
                    return@synchronized Result.failure(
                        IllegalArgumentException("撤销快照已更新，请重新确认后再撤销")
                    )
                }
                val current = currentState()
                val restored = RestorePolicy.plan(current, migrated)
                persist(restored)
                safetySnapshotStore.clear()
                safetySnapshotRevision += 1L
                _safetySnapshotInfo.value = null
                resetTermSwitchSuppression()
                Result.success(
                    "已撤销「${envelope.reason.ifBlank { "上次批量操作" }}」，恢复到操作前的本地数据" +
                        "（课表 ${restored.courses.size} 条 · 成绩 ${restored.grades.size} 门 · 考试 ${restored.exams.size} 场）"
                )
            }
            outcome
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
            val envelope = withAutoStore { autoBackupStore.loadEnvelope(id) }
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
     *   （合并规则见 [RestorePolicy]，与撤销/全量备份导入一致）
     * - 恢复前强制另存会触发 12 份上限裁剪：把目标快照 id 作为受保护项传入（D3），目标快照本身不会被删除；
     *   满 12 份时被滚动淘汰的是次旧的一份，其余快照仍按 savedAtMs 淘汰；
     * - 保存安全快照时已刷新 autoBackupInfo，无需再全量扫描。
     */
    fun restoreAutoBackup(id: String): Result<String> {
        return try {
            val envelope = withAutoStore { autoBackupStore.loadEnvelope(id) }
                ?: return Result.failure(IllegalArgumentException("自动快照不存在或已损坏，可能已被淘汰"))
            val migrated = migrateAppSnapshot(envelope.snapshot)
            val restored = synchronized(stateLock) {
                val current = currentState()
                val next = RestorePolicy.plan(current, migrated)
                // 恢复前先把当前状态另存一份（固定 reason、强制新建，不因与最新内容相同而跳过）；
                // 裁剪时保护目标快照本身，确保弹窗「目标快照本身不会被删除」成立（D3）。
                saveSafetySnapshot(
                    AUTO_BACKUP_REASON_BEFORE_RESTORE,
                    forceAutoBackup = true,
                    protectedIds = setOf(envelope.id),
                    writeUndoSlot = shouldSaveUndoSnapshotBeforeBulkOverwrite(current)
                )
                resetTermSwitchSuppression()
                persist(next)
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

    /** 删除一份自动快照（文件删除；不触碰当前状态，也不影响旧单槽撤销）；扫描/删盘在 [stateLock] 外执行（B-06）。 */
    fun deleteAutoBackup(id: String): Boolean {
        return try {
            val (seq, result) = withAutoStore {
                val res = autoBackupStore.deleteWithList(id)
                (++autoStoreMutationSeq) to res
            }
            onBeforeAutoBackupPublish?.invoke()
            synchronized(stateLock) {
                publishAutoBackupsIfLatestLocked(seq, result.all)
            }
            result.deleted
        } catch (e: Exception) {
            log.warn("删除自动快照失败", e)
            false
        }
    }

    /** 重新从目录读取自动快照列表（例如外部修改目录后）；扫描在 [stateLock] 外执行（B-06）。 */
    fun refreshAutoBackups() {
        try {
            val (seq, infos) = withAutoStore {
                val list = autoBackupStore.listInfo()
                (++autoStoreMutationSeq) to list
            }
            synchronized(stateLock) {
                publishAutoBackupsIfLatestLocked(seq, infos)
            }
        } catch (e: Exception) {
            log.warn("刷新自动快照列表失败", e)
        }
    }

    /**
     * 数据时光机「立即备份」：把当前状态保存为一份手动自动快照；空/无学业数据时返回明确失败。
     * D3：示例态（[AppSettings.demoDataActive]）不是真实学业数据——拒绝写入并返回明确原因，
     * 避免示例快照挤占 12 份配额、把真实历史快照挤掉。
     * B-06：仅在 [stateLock] 内读取快照与发布列表，目录扫描/JSON 编码/写盘在锁外由 [autoStoreLock] 串行。
     */
    fun createManualAutoBackup(): Result<AutoBackupInfo> {
        return try {
            val current = synchronized(stateLock) { currentState() }
            if (current.settings.demoDataActive) {
                return Result.failure(IllegalArgumentException(DEMO_MODE_BACKUP_REJECTED_REASON))
            }
            if (!current.hasRecoverableBackupContent()) {
                return Result.failure(IllegalArgumentException("当前没有可备份的课表/成绩等数据"))
            }
            val savedPair = withAutoStore {
                // D5：「立即备份」语义是用户主动要一份新快照——即使内容与最新一份相同也强制新建
                // （dedupeSameContent = false），不再静默复用旧快照却提示“已保存一份自动快照”；
                // 每日自动备份的去重逻辑保持不变。
                val res = autoBackupStore.saveWithList(
                    current,
                    AUTO_BACKUP_REASON_MANUAL,
                    System.currentTimeMillis(),
                    dedupeSameContent = false
                )
                res?.let { (++autoStoreMutationSeq) to it }
            }
            if (savedPair != null) {
                onBeforeAutoBackupPublish?.invoke()
                synchronized(stateLock) {
                    publishAutoBackupsIfLatestLocked(savedPair.first, savedPair.second.all)
                }
                Result.success(savedPair.second.saved)
            } else {
                Result.failure(IllegalArgumentException("当前没有可备份的课表/成绩等数据"))
            }
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("立即备份失败：${e.message ?: "未知错误"}"))
        }
    }

    /**
     * 每日首次打开 App 的自动备份（root 在 IO 协程调用，不阻塞首帧）：
     * 当前快照可恢复、今天尚无「每日自动备份」且最新一份内容与当前不同 → 保存一份「每日自动备份」。
     * 同日不重复；空数据不写；不新增通知/网络/权限。任何失败只记日志返回 null。
     *
     * 整个流程只扫描一次目录：`scan()` 的结果同时用于判断是否已存在今日每日备份/最新哈希，
     * 以及 `saveOnScan` 的去重/裁剪/新列表，避免旧实现 3 遍全量解码。
     */
    /*
     * 启动期耐久/性能（WP-A）：目录扫描（最多 12 份完整快照解码）与当前快照的序列化哈希都是重活，
     * 不再放进 `synchronized(stateLock)`——否则首帧后这段几十到数百 ms 里，主线程任何设置/课程写入
     * （AppRepository.persist 同样要 stateLock）都会被阻塞。
     *
     * 锁语义：
     * - 锁外：快照当前值、取目录扫描结果（优先复用初始懒加载那一次 scan，单次消费）、计算内容哈希；
     * - 锁内：仅复核 autoBackupRevision 未变且当前状态未变，再 saveOnScan + publish（与其它写者互斥）；
     * - 复核失败（期间有保存/删除/恢复/状态变更）→ 至多重试一轮；仍竞态则放弃本次，下一个冷启动再试。
     */
    fun ensureDailyAutoBackupIfNeeded(nowMs: Long = System.currentTimeMillis()): AutoBackupInfo? {
        if (!dailyBackupInFlight.compareAndSet(false, true)) return null
        return try {
            if (nowMs <= 0L) return null
            // D3：示例态不是真实学业数据——不写「每日自动备份」、不触发 12 份裁剪，也不消费初始扫描缓存。
            if (currentState().settings.demoDataActive) return null
            for (attempt in 0 until 2) {
                var startRevision = 0L
                var cachedSeq = -1L
                val cachedOrNull = synchronized(stateLock) {
                    val reusable = cachedInitialScan?.takeIf { cachedInitialScanRevision == autoBackupRevision }
                    if (reusable != null) {
                        cachedSeq = cachedInitialScanSeq
                        cachedInitialScan = null
                        cachedInitialScanSeq = -1L
                    }
                    startRevision = autoBackupRevision
                    reusable
                }
                val current = currentState()
                if (current.settings.demoDataActive) return null
                if (!current.hasRecoverableBackupContent()) return null
                var scanSeq = cachedSeq
                val scan = cachedOrNull ?: withAutoStore {
                    val fresh = autoBackupStore.scan()
                    scanSeq = autoStoreMutationSeq
                    fresh
                }
                // 今天已有「每日自动备份」→ 无需再算整份快照哈希。
                if (scan.infos.any {
                        it.reason == AUTO_BACKUP_REASON_DAILY && sameAutoBackupLocalDay(it.savedAtMs, nowMs)
                    }
                ) {
                    return null
                }
                val currentHash = autoBackupStore.contentHashOf(current)
                if (!shouldCreateDailyAutoBackup(scan.infos, nowMs, currentHash)) return null
                // 仅测试注入：此时 stateLock 必须未被持有（scan/hash 在锁外）。
                onAfterDailyBackupScan?.invoke()
                var raced = false
                val saved = synchronized(stateLock) {
                    if (autoBackupRevision != startRevision || currentState() != current) {
                        raced = true
                        null
                    } else {
                        val savedPair = withAutoStore {
                            if (autoStoreMutationSeq != scanSeq) {
                                raced = true
                                null
                            } else {
                                val res = autoBackupStore.saveOnScan(
                                    scan = scan,
                                    snapshot = current,
                                    reason = AUTO_BACKUP_REASON_DAILY,
                                    nowMs = nowMs,
                                    contentHash = currentHash
                                )
                                res?.let { (++autoStoreMutationSeq) to it }
                            }
                        }
                        savedPair?.also { publishAutoBackupsIfLatestLocked(it.first, it.second.all) }?.second?.saved
                    }
                }
                if (!raced) return saved
                // 竞态：若复用过的初始 scan 已失效，下一轮会现扫一次目录；否则下一轮仍会重新从目录扫描（不复用缓存）。
            }
            null
        } catch (e: Exception) {
            log.warn("每日自动备份失败", e)
            null
        } finally {
            dailyBackupInFlight.set(false)
        }
    }
}
