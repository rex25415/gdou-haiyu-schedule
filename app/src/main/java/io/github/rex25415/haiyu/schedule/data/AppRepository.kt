package io.github.rex25415.haiyu.schedule.data

import android.content.Context
import android.net.Uri
import android.os.Looper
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
import io.github.rex25415.haiyu.schedule.model.effectiveCourseSyncEpochMs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 本地状态仓库。
 *
 * IR-02：构造期不再做任何磁盘读/解码/写回——主快照（含旧 schema 迁移）、安全快照摘要由 [AppStartup] 的
 * IO 协程经 [AppBootLoader] 读完后，以 [initialSnapshot]/[initialSafetyInfo] 传入；构造本身只建内存对象。
 */
class AppRepository internal constructor(
    context: Context,
    initialSnapshot: AppDataSnapshot,
    initialSafetyInfo: SafetySnapshotInfo? = null
) {

    private val appContext = context.applicationContext
    /** 首帧前使用的 5 标量设置镜像（独立小 SP）；只在 persist/Ready 自愈时写，值未变不落盘。 */
    private val bootPrefs = BootPrefs(appContext)
    private val storage = RepositoryStorage(appContext.filesDir)

    /** 单线程持久化 executor 的线程引用：供 [PersistQueue] 识别“调用方自己就是持久化线程”，避免 flushBlocking 自等。 */
    @Volatile
    private var persistIoThread: Thread? = null
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "haiyu-persist-io").also { persistIoThread = it }
    }

    /**
     * 单写者锁：所有会修改 `_state` 的公共方法都在 `synchronized(stateLock)` 内完成
     * “重读当前快照 → 计算 → persist”，避免主线程设置开关与 IO 线程的备份恢复/壁纸保存互相覆盖。
     * 只锁内存里的读改写（微秒级）；磁盘写入仍交给单线程 ioExecutor 异步防抖，网络/JSON 解码/图片读写等重活都在锁外。
     * 持锁顺序固定为 stateLock → `persist`（persist 内部仍同步在 stateLock 上，可重入）。
     */
    private val stateLock = Any()

    /**
     * 全量同步里 replaceSyncedCourses 先于 replaceSyncedExams 执行：若课表刚切了学期，
     * 紧接着的考试同步不应把旧学期的整批考试当成“移除+新增”，消费一次后复位。
     */
    private var suppressNextExamHistoryForTermSwitch = false

    private val _persistError = MutableStateFlow<String?>(null)

    /**
     * 最近一次本地落盘失败的原因；写盘成功后清空。UI 可收集它来提示“保存失败”。
     * 只读暴露，不改变原有状态流。
     */
    val persistError: StateFlow<String?> = _persistError.asStateFlow()

    /**
     * 本地快照持久化队列（F3/O1）：合并高频写、失败保留待写快照 + 有界退避重试、成功后清错。
     * 磁盘写入仍在单线程 [ioExecutor] 上执行；[PersistQueue] 内部锁只在入队/状态切换时短暂持有，
     * 锁顺序保持 `stateLock → PersistQueue.lock`，且队列从不在持锁时回调本类，不存在锁嵌套/反转。
     */
    private val persistQueue = PersistQueue(
        executor = ioExecutor,
        persist = { snapshot -> storage.persistSnapshot(snapshot) },
        onErrorChanged = { message -> _persistError.value = message },
        isExecutorThread = { Thread.currentThread() === persistIoThread }
    )

    /** 操作前自动快照 / 数据时光机的编排；文件读取在锁外，提交仍走同一 stateLock + persist。 */
    private val backupCoordinator = RepositoryBackupCoordinator(
        filesDir = appContext.filesDir,
        stateLock = stateLock,
        currentState = { _state.value },
        persist = { persist(it) },
        resetTermSwitchSuppression = { suppressNextExamHistoryForTermSwitch = false },
        initialSafetyInfo = initialSafetyInfo
    )

    /** 最近一次批量覆盖前的自动快照信息；为 null 表示没有可撤销的快照。 */
    val safetySnapshotInfo: StateFlow<SafetySnapshotInfo?> = backupCoordinator.safetySnapshotInfo

    /** 「数据时光机」多版本自动快照列表（按 savedAtMs 倒序）；初始化时从目录读取，保存/删除/恢复后刷新。 */
    val autoBackupInfo: StateFlow<List<AutoBackupInfo>> = backupCoordinator.autoBackupInfo

    /** 全量备份导入导出与同班分享码；重活/解析在锁外，安全快照与 persist 在同一 stateLock 内。 */
    private val transferCoordinator = RepositoryTransferCoordinator(
        stateLock = stateLock,
        currentState = { _state.value },
        persist = { persist(it) },
        saveSafetySnapshot = { reason -> backupCoordinator.saveSafetySnapshot(reason) },
        resetTermSwitchSuppression = { suppressNextExamHistoryForTermSwitch = false }
    )

    /** 课表壁纸解码/落盘/引用清理；图片重活在锁外，仅提交引用与删除旧图在 stateLock 内。 */
    private val wallpaperCoordinator = RepositoryWallpaperCoordinator(
        appContext = appContext,
        stateLock = stateLock,
        currentState = { _state.value },
        persist = { persist(it) }
    )

    private val _state = MutableStateFlow(initialSnapshot)
    val state: StateFlow<AppDataSnapshot> = _state.asStateFlow()

    init {
        // 首次 Ready 时自愈首帧镜像（如升级后首次补齐）；之后每次 persist 都会同步。
        bootPrefs.syncFrom(initialSnapshot)
    }

    private fun persist(snapshot: AppDataSnapshot) {
        // 所有调用方都应已持有 stateLock（可重入）；这里再同步一次作为防御，保证状态更新与异步落盘入队原子。
        synchronized(stateLock) {
            // Immediate 0ms state update on main thread; PersistQueue coalesces rapid bursts on the dedicated ordered IO thread.
            _state.value = snapshot
            persistQueue.enqueue(snapshot)
            // 主题/防截屏/应用锁开关等 5 个首帧标量镜像（值未变时不写；apply 异步）。
            bootPrefs.syncFrom(snapshot)
        }
    }

    /**
     * 手动重试尚未落盘的本地快照（如用户在清理存储空间后、回到前台时）：立即为当前待写快照再试一轮并重置退避预算。
     * 无待写内容时为空操作；待写快照会一直保留到真正写盘成功，写盘成功后 [persistError] 自动清空。
     */
    fun retryPersistNow() {
        persistQueue.retryPersistNow()
    }

    /**
     * 阻塞等待当前排队/待重试的快照落盘完成，最多等待 [timeoutMs] 毫秒（默认 2000ms，覆盖一轮 120/400/1000ms 退避）。
     * 适用于 MainActivity.onStop 等生命周期收尾；调用返回 true 表示调用时已无待写快照，false 表示超时或仍写失败
     * （快照不会丢：保留待写 + persistError，之后 [retryPersistNow] 或任何新的状态修改都会再次触发落盘）。
     *
     * 不会在持久化 IO 线程上自等死锁：[PersistQueue.flushBlocking] 检测当前线程，drain 内直接返回，executor 线程上就地执行。
     */
    fun flushBlocking(timeoutMs: Long = 2000L): Boolean = persistQueue.flushBlocking(timeoutMs)

    /** 在批量覆盖前留一份当前状态（撤销/数据时光机入口）；实现见 RepositoryBackupCoordinator。 */
    private fun saveSafetySnapshot(reason: String, forceAutoBackup: Boolean = false) {
        backupCoordinator.saveSafetySnapshot(reason, forceAutoBackup)
    }

    /**
     * 撤销上一次批量覆盖（加载示例 / 清空 / 导入分享码 / 恢复备份前自动保存的状态）。
     * 成功后消费这份快照，避免后续误重复覆盖；无快照时返回明确错误。
     */
    fun restoreSafetySnapshot(): Result<String> = backupCoordinator.restoreSafetySnapshot()

    /**
     * 只读：读取指定自动快照并生成「当前状态 → 该快照」的差异预览（用于恢复确认弹窗）。
     * 文件解码在锁外；快照不删除、不改状态。
     */
    fun inspectAutoBackupDiff(id: String): Result<AutoBackupDiff> = backupCoordinator.inspectAutoBackupDiff(id)

    /**
     * 从「数据时光机」恢复指定自动快照（文档见 RepositoryBackupCoordinator.restoreAutoBackup）：
     * 文件读取/解码/迁移在锁外；锁内先另存当前状态再 persist 恢复后的快照，仍走同一 stateLock 单写者。
     */
    fun restoreAutoBackup(id: String): Result<String> = backupCoordinator.restoreAutoBackup(id)

    /** 删除一份自动快照（文件删除；不触碰当前状态，也不影响旧单槽撤销）。 */
    fun deleteAutoBackup(id: String): Boolean = backupCoordinator.deleteAutoBackup(id)

    /** 重新从目录读取自动快照列表（例如外部修改目录后）；正常保存/删除/恢复已自动刷新。 */
    fun refreshAutoBackups() {
        backupCoordinator.refreshAutoBackups()
    }

    /** 数据时光机「立即备份」：把当前状态保存为一份手动自动快照；空/无学业数据时返回明确失败。 */
    fun createManualAutoBackup(): Result<AutoBackupInfo> = backupCoordinator.createManualAutoBackup()

    /**
     * 每日首次打开 App 的自动备份（root 在 IO 协程调用，不阻塞首帧）：
     * 当前快照可恢复、今天尚无「每日自动备份」且最新一份内容与当前不同 → 保存一份「每日自动备份」。
     * 同日不重复；空数据不写；不新增通知/网络/权限。任何失败只记日志返回 null。
     */
    fun ensureDailyAutoBackupIfNeeded(nowMs: Long = System.currentTimeMillis()): AutoBackupInfo? =
        backupCoordinator.ensureDailyAutoBackupIfNeeded(nowMs)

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

    /** 导出全量本地换机备份（课表 + 作业 DDL + 成绩 + 考试 + 设置，纯离线无账号密码）；实现见 RepositoryTransferCoordinator。 */
    fun exportFullBackupAndShare(context: Context): Boolean =
        transferCoordinator.exportFullBackupAndShare(context)

    /**
     * 加密导出全量备份：明文字符串只在内存中生成并立即用用户密码加密，写盘的只有密文文件。
     * 文件名后缀 .hyenc，UI 导入时会按 HAIYU_BACKUP_ENC_V1 头自动识别并询问密码。
     */
    fun exportEncryptedBackupAndShare(context: Context, password: String): Boolean =
        transferCoordinator.exportEncryptedBackupAndShare(context, password)

    /**
     * 只读解析备份内容摘要：不修改状态、不落盘，供 UI 在让用户确认覆盖前展示“备份里有什么”。
     */
    fun inspectFullBackupJson(rawJson: String): Result<BackupContentSummary> =
        transferCoordinator.inspectFullBackupJson(rawJson)

    /**
     * 恢复全量备份。默认拒绝“仅含个性化设置”的备份去覆盖有学业数据的本机（会把课表/成绩/考试/作业清空）；
     * UI 展示 [inspectFullBackupJson] 摘要并取得用户明确同意后，可传 allowSettingsOnlyOverwrite = true。
     * 重活（解码/摘要/迁移）在锁外，当前摘要校验、安全快照与 persist 在同一 stateLock 内。
     */
    fun importFullBackupJson(
        rawJson: String,
        allowSettingsOnlyOverwrite: Boolean = false
    ): Result<String> = transferCoordinator.importFullBackupJson(rawJson, allowSettingsOnlyOverwrite)

    /**
     * 零权限保存自定义课表壁纸（单次流落盘缓冲 + ImageDecoder/BitmapFactory 双引擎适配 Android 8–17 与 HEIC/EXIF 旋转，
     * 自动等比压至 <= 1440px，仅存本机私有目录）；实现见 RepositoryWallpaperCoordinator。
     */
    fun saveScheduleBackgroundFromUri(uri: Uri): Result<String> =
        wallpaperCoordinator.saveScheduleBackgroundFromUri(uri)

    fun clearScheduleBackground() {
        wallpaperCoordinator.clearScheduleBackground()
    }

    fun getScheduleBackgroundFile(fileName: String): File? =
        wallpaperCoordinator.getScheduleBackgroundFile(fileName)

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
        // 真实课表同步成功：总同步时间与课表新鲜度时刻一起推进，并清除示例态（P1-3：即使教务返回缺学期名也不能残留示例态）。
        val nextSettings = applySyncedCoursesSettings(current.settings, nowLabel, syncEpochMs).copy(
            campus = detectedCampus ?: current.settings.campus,
            semesterStartDate = semesterStartDate?.takeIf { it.isNotBlank() } ?: current.settings.semesterStartDate,
            totalWeeks = (totalWeeks ?: current.settings.totalWeeks).coerceIn(1, 30),
            academicYearLabel = academicYearLabel?.takeIf { it.isNotBlank() } ?: current.settings.academicYearLabel,
            lastSyncYearCode = yearCode?.takeIf { it.isNotBlank() } ?: current.settings.lastSyncYearCode,
            lastSyncSemesterCode = semesterCode?.takeIf { it.isNotBlank() } ?: current.settings.lastSyncSemesterCode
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
            // 状态变换抽到纯函数 planDeleteCourse（F7）：删除单周调课副本 = 撤销调课并把源周次还给基线课；
            // 删除基线课仍清掉当前学期匹配的 move 与孤儿副本；悬空 moveId 副本只删自身。
            val plan = planDeleteCourse(
                courses = current.courses,
                moves = current.settings.courseWeekMoves,
                courseId = courseId,
                scope = current.settings.termScope()
            )
            persist(
                current.copy(
                    courses = plan.courses,
                    settings = current.settings.copy(courseWeekMoves = plan.moves)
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

    /**
     * 替换教务同步的成绩与等级考（保持旧调用语义）：[levelExams] 非空才覆盖本地等级考；空列表视为“本次未拉取/未知”，
     * 保留本地旧等级考（兼容原生/网页抓取中等级考查询失败或只抓到成绩表的情况）。
     * 已确认本次等级考拉取完成的调用请使用三参重载并传 `levelExamsAuthoritative = true`（O1）。
     */
    fun replaceSyncedGrades(grades: List<GradeItem>, levelExams: List<LevelExamItem> = emptyList()) {
        replaceSyncedGrades(grades, levelExams, levelExamsAuthoritative = false)
    }

    /**
     * 替换教务同步的成绩与等级考（O1）。
     * @param levelExamsAuthoritative true 表示本次 [levelExams] 是“已确认拉取完成”的完整结果：直接采用，
     *   空列表表示教务侧确实没有等级考 → 清空本地过期等级考；false 保持旧行为（空列表保留本地）。
     */
    fun replaceSyncedGrades(
        grades: List<GradeItem>,
        levelExams: List<LevelExamItem>,
        levelExamsAuthoritative: Boolean
    ) {
        synchronized(stateLock) {
        val nowLabel = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val syncEpochMs = System.currentTimeMillis()
        persist(
            applySyncedGradesSnapshot(
                current = _state.value,
                grades = grades,
                levelExams = levelExams,
                levelExamsAuthoritative = levelExamsAuthoritative,
                nowLabel = nowLabel,
                syncEpochMs = syncEpochMs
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
        val nowLabel = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val syncEpochMs = System.currentTimeMillis()
        // 学期切换后的首次考试同步不把整批旧考试当“移除+新增”；消费掉 replaceSyncedCourses 留下的标记
        val suppressExamHistory = suppressNextExamHistoryForTermSwitch
        suppressNextExamHistoryForTermSwitch = false
        persist(
            applySyncedExamsSnapshot(
                current = _state.value,
                exams = exams,
                nowLabel = nowLabel,
                syncEpochMs = syncEpochMs,
                suppressExamHistoryForTermSwitch = suppressExamHistory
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

    /** 导出同班分享码（显式白名单见 RepositoryCourseOps.buildShareableScheduleBundle）。 */
    fun exportScheduleShareCode(): String? = transferCoordinator.exportScheduleShareCode()

    fun parseScheduleShareCode(raw: String): Result<ScheduleShareBundle> =
        transferCoordinator.parseScheduleShareCode(raw)

    /** 导入同班分享码：解析在锁外，替换课程/清空调课历史与安全快照在同一 stateLock 内。 */
    fun importScheduleShareCode(raw: String): Result<Int> = transferCoordinator.importScheduleShareCode(raw)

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
                // P2-C：示例态必须自洽——清掉真实实践课/等级考/历史学期档案，避免示例中混着真实记录、
                // 退出示例时连带清空未明确告知的真实数据（加载前安全快照仍可撤销整次覆盖）。
                practiceCourses = emptyList(),
                grades = GdouTimeRules.createDemoGrades(),
                levelExams = emptyList(),
                exams = GdouTimeRules.createDemoExams(campus),
                tasks = demoTasks,
                settings = current.settings.copy(
                    semesterStartDate = mondayThisWeek.format(DateTimeFormatter.ISO_LOCAL_DATE),
                    totalWeeks = 20,
                    academicYearLabel = "${campus.label}示例课表",
                    courseWeekMoves = emptyList(),
                    demoDataActive = true
                ),
                syncEvents = emptyList(),
                archivedTimetables = emptyList()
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
                settings = current.settings.copy(courseWeekMoves = emptyList(), demoDataActive = false),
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

        /** 仅供 [AppStartup] 在 IO 构造完成后安装；安装先于 bootState=Ready 发布。 */
        internal fun installInstance(repository: AppRepository) {
            instance = repository
        }

        internal fun instanceOrNull(): AppRepository? = instance

        /**
         * 兼容旧调用：
         * - Ready 后立即返回单例（UI 组合期、主线程回调、叶子组件）；
         * - Ready 前的后台线程（小组件/接收器 goAsync+IO、协程 IO 线程）会等待启动落定（有上限 3s）；
         * - Ready 前的主线程直接抛错——**绝不返回空/默认快照**，避免取消闹钟、渲染「待同步」或覆盖数据。
         */
        fun getInstance(context: Context): AppRepository {
            instance?.let { return it }
            val appContext = context.applicationContext
            AppStartup.start(appContext)
            if (Looper.myLooper() != Looper.getMainLooper()) {
                AppStartup.awaitReadyBlocking()?.let { return it }
            }
            throw IllegalStateException("AppRepository 尚未就绪：请在 AppStartup Ready 之后访问（启动壳阶段不能读取仓库）")
        }
    }
}

// ==================== 同步落库的纯状态迁移（不依赖 Android / 系统时钟，JVM 单测直接覆盖） ====================

/**
 * 真实课表同步成功后的设置迁移（[AppRepository.replaceSyncedCourses] 的设置部分）：
 * - 推进总同步时间 `lastSyncTime/lastSyncEpochMs`；
 * - 同时把课表新鲜度时刻 [AppSettings.lastCoursesSyncEpochMs] 推到本次同步；
 * - 清除示例态 `demoDataActive`：真实教务课表已替换示例课，提醒/简报/指标恢复正常。
 */
internal fun applySyncedCoursesSettings(settings: AppSettings, nowLabel: String, syncEpochMs: Long): AppSettings =
    settings.copy(
        lastSyncTime = nowLabel,
        lastSyncEpochMs = syncEpochMs,
        lastCoursesSyncEpochMs = syncEpochMs,
        demoDataActive = false
    )

/**
 * 仅成绩 / 仅考试同步成功后的设置迁移（[AppRepository.replaceSyncedGrades] / [AppRepository.replaceSyncedExams] 的设置部分）：
 * - 成绩、考试同步确实写入了真实数据，继续推进总同步时间 `lastSyncTime/lastSyncEpochMs`；
 * - **不得推进课表新鲜度**：[AppSettings.lastCoursesSyncEpochMs] 取同步前的课表时刻原值
 *   （旧数据未单独记录时先固化为同步前的 [AppSettings.lastSyncEpochMs]），这样首页 `已 N 天未同步`
 *   与简报首行在只同步成绩/考试后仍然按旧课表时间展示；
 * - **不得清除示例态**：示例课仍在，`demoDataActive` 原样保留，提醒/简报/指标/陈旧提示继续抑制；
 *   只有真实课表同步、分享码导入、清空或恢复快照才会改变示例标记。
 */
internal fun applySyncedGradesOrExamsSettings(settings: AppSettings, nowLabel: String, syncEpochMs: Long): AppSettings =
    settings.copy(
        lastSyncTime = nowLabel,
        lastSyncEpochMs = syncEpochMs,
        lastCoursesSyncEpochMs = effectiveCourseSyncEpochMs(settings)
    )

/**
 * 成绩 / 等级考同步的纯落库迁移（[AppRepository.replaceSyncedGrades] 的状态部分）：
 * 合并成绩（保留用户备忘与模拟项）、按权威标记解析等级考、推进总同步时间；
 * 不推进课表新鲜度、不清除示例态（见 [applySyncedGradesOrExamsSettings]）。
 */
internal fun applySyncedGradesSnapshot(
    current: AppDataSnapshot,
    grades: List<GradeItem>,
    levelExams: List<LevelExamItem>,
    levelExamsAuthoritative: Boolean,
    nowLabel: String,
    syncEpochMs: Long
): AppDataSnapshot {
    val simulated = current.grades.filter { it.isSimulated }
    // 教务分项与用户手写备忘分字段保存；同步只更新 breakdown，userMemo 按稳定身份继承
    val merged = mergeSyncedGrades(current.grades, grades)
    return current.copy(
        grades = merged + simulated,
        levelExams = resolveSyncedLevelExams(current.levelExams, levelExams, levelExamsAuthoritative),
        settings = applySyncedGradesOrExamsSettings(current.settings, nowLabel, syncEpochMs)
    )
}

/**
 * 考试同步的纯落库迁移（[AppRepository.replaceSyncedExams] 的状态部分）：
 * 合并手工考试、继承置顶、记录考试变化历史、推进总同步时间；
 * 不推进课表新鲜度、不清除示例态（见 [applySyncedGradesOrExamsSettings]）。
 * [suppressExamHistoryForTermSwitch] 对应仓库里刚切过学期时的一次性抑制标记。
 */
internal fun applySyncedExamsSnapshot(
    current: AppDataSnapshot,
    exams: List<ExamItem>,
    nowLabel: String,
    syncEpochMs: Long,
    suppressExamHistoryForTermSwitch: Boolean = false
): AppDataSnapshot {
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
    val nextExams = merged + manual
    val examHistoryEvent = buildExamSyncHistoryEvent(
        previous = current,
        nextExams = nextExams,
        epochMs = syncEpochMs,
        suppressForTermSwitch = suppressExamHistoryForTermSwitch
    )
    val nextSyncEvents = if (examHistoryEvent != null) {
        appendSyncHistoryEvent(current.syncEvents, examHistoryEvent)
    } else current.syncEvents
    return current.copy(
        exams = nextExams,
        settings = applySyncedGradesOrExamsSettings(current.settings, nowLabel, syncEpochMs),
        syncEvents = nextSyncEvents
    )
}
