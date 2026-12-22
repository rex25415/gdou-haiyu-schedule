package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_BEFORE_RESTORE
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_DAILY
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_MAX_COUNT
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.data.AutoBackupStore
import io.github.rex25415.haiyu.schedule.data.RepositoryBackupCoordinator
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotStore
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * RepositoryBackupCoordinator 级回归：
 * - F6：撤销快照保留当前壁纸引用、复位学期切换抑制、版本抬升与 RestorePolicy 一致；
 * - F9：锁外读取→锁内消费之间若有更新快照，撤销失败且不消费新快照；
 * - 启动懒加载：构造期不扫描 auto_backups；后台结果不覆盖期间发布的更新列表；
 * - 自动快照操作走单次扫描，不重复全量解码。
 */
class RepositoryBackupCoordinatorTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private class ManualExecutor : Executor {
        val tasks = mutableListOf<Runnable>()
        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun runAll() {
            val pending = tasks.toList()
            tasks.clear()
            pending.forEach { it.run() }
        }
    }

    private object SilentLog : RepositoryLogSink {
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable) = Unit
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-backup-coordinator-test").toFile()

    private fun safetyStore(dir: File): SafetySnapshotStore =
        SafetySnapshotStore(File(dir, "haiyu_safety_snapshot.json"), json)

    private fun backupStore(dir: File): AutoBackupStore = AutoBackupStore(
        directory = File(dir, "auto_backups"),
        json = json,
        legacySafetySnapshotFile = File(dir, "haiyu_safety_snapshot.json")
    )

    private fun course(id: String, name: String) = CourseItem(
        id = id,
        name = name,
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = listOf(1)
    )

    private fun snapshotWithCourse(
        name: String,
        bg: String = "",
        settingsVersion: Int = SNAPSHOT_SETTINGS_VERSION,
        schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION,
        archived: List<ArchivedTimetable> = emptyList()
    ): AppDataSnapshot = AppDataSnapshot(
        courses = listOf(course("c-$name", name)),
        settings = AppSettings(scheduleBgFileName = bg, settingsVersion = settingsVersion),
        schemaVersion = schemaVersion,
        archivedTimetables = archived
    )

    @Test
    fun restoreSafetySnapshotPreservesCurrentWallpaperResetsSuppressionAndLiftsVersions() {
        val dir = tempDir()
        try {
            val safety = safetyStore(dir)
            val backups = backupStore(dir)
            val executor = ManualExecutor()
            var current = AppDataSnapshot(
                courses = listOf(course("old", "旧课")),
                settings = AppSettings(scheduleBgFileName = "bg-old.jpg", settingsVersion = 3),
                schemaVersion = 0
            )
            var persisted: AppDataSnapshot? = null
            var resetCount = 0
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = { resetCount += 1 },
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = backups,
                loadExecutor = executor
            )

            coordinator.saveSafetySnapshot("清空本地学术数据")
            assertNotNull(safety.readInfo())
            // 之后用户换了壁纸并抬高了当前版本（例如升级/恢复），撤销必须保留“当前”的壁纸与版本号。
            current = snapshotWithCourse(
                "新状态",
                bg = "bg-new.jpg",
                settingsVersion = 7,
                schemaVersion = 5
            )

            val result = coordinator.restoreSafetySnapshot()
            assertTrue(result.isSuccess)
            val restored = persisted!!
            assertEquals("旧课", restored.courses.single().name)
            assertEquals("bg-new.jpg", restored.settings.scheduleBgFileName)
            assertEquals(7, restored.settings.settingsVersion)
            assertEquals(5, restored.schemaVersion)
            assertEquals(1, resetCount)
            assertNull(safety.readInfo())
            assertNull(coordinator.safetySnapshotInfo.value)

            // 撤销快照已消费：再次撤销返回明确失败，不会重复覆盖。
            assertTrue(coordinator.restoreSafetySnapshot().isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restoreSafetySnapshotFailsWhenNewerSnapshotReplacedItBeforeCommit() {
        val dir = tempDir()
        try {
            val safety = safetyStore(dir)
            val backups = backupStore(dir)
            val executor = ManualExecutor()
            var current = snapshotWithCourse("旧状态")
            var persisted: AppDataSnapshot? = null
            var resetCount = 0
            lateinit var coordinator: RepositoryBackupCoordinator
            coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = { resetCount += 1 },
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = backups,
                loadExecutor = executor,
                onAfterSafetySnapshotRead = {
                    // 模拟：撤销已读到旧快照、尚未加锁提交时，另一个批量操作写入更新的安全快照。
                    current = snapshotWithCourse("更新后的状态")
                    coordinator.saveSafetySnapshot("更新的快照")
                }
            )

            coordinator.saveSafetySnapshot("清空本地学术数据")
            current = snapshotWithCourse("恢复前状态")

            val result = coordinator.restoreSafetySnapshot()
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("已更新") == true)
            // 未提交、未清空、未复位；更新的快照仍可撤销。
            assertNull(persisted)
            assertEquals(0, resetCount)
            val latest = safety.readInfo()
            assertNotNull(latest)
            assertEquals("更新的快照", latest!!.reason)
            assertEquals("更新的快照", coordinator.safetySnapshotInfo.value?.reason)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restoreAutoBackupUsesSharedPolicyForWallpaperVersionsAndSuppression() {
        val dir = tempDir()
        try {
            val safety = safetyStore(dir)
            val backups = backupStore(dir)
            val executor = ManualExecutor()
            val backupSnapshot = AppDataSnapshot(
                courses = listOf(course("b", "旧备份课")),
                settings = AppSettings(scheduleBgFileName = "bg-snapshot.jpg", settingsVersion = 3),
                schemaVersion = 0
            )
            val saved = backups.saveWithList(backupSnapshot, "手动立即备份", nowMs = 1000L)!!.saved
            var current = AppDataSnapshot(
                courses = listOf(course("cur", "当前课")),
                settings = AppSettings(
                    scheduleBgFileName = "bg-current.jpg",
                    settingsVersion = SNAPSHOT_SETTINGS_VERSION
                ),
                schemaVersion = SNAPSHOT_SCHEMA_VERSION,
                archivedTimetables = listOf(
                    ArchivedTimetable(id = "cur-a", academicYearLabel = "2025-2026 第二学期")
                )
            )
            var persisted: AppDataSnapshot? = null
            var resetCount = 0
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = { resetCount += 1 },
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = backups,
                loadExecutor = executor
            )

            val result = coordinator.restoreAutoBackup(saved.id)
            assertTrue(result.isSuccess)
            val restored = persisted!!
            assertEquals("旧备份课", restored.courses.single().name)
            assertEquals("bg-current.jpg", restored.settings.scheduleBgFileName)
            assertEquals(SNAPSHOT_SETTINGS_VERSION, restored.settings.settingsVersion)
            assertEquals(SNAPSHOT_SCHEMA_VERSION, restored.schemaVersion)
            // 旧备份没有历史档案字段：保留本机已有档案。
            assertEquals(listOf("cur-a"), restored.archivedTimetables.map { it.id })
            assertEquals(1, resetCount)
            val preRestore = safety.readInfo()
            assertNotNull(preRestore)
            assertEquals(AUTO_BACKUP_REASON_BEFORE_RESTORE, preRestore!!.reason)
            // 恢复前快照与目标快照都由 saveSafetySnapshot 的单次扫描结果发布，无需额外 listInfo。
            val infos = coordinator.autoBackupInfo.value
            assertTrue(infos.any { it.reason == AUTO_BACKUP_REASON_BEFORE_RESTORE })
            assertTrue(infos.any { it.id == saved.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== D3：满 12 份恢复时目标快照不被淘汰 ====================

    @Test
    fun restoreOldestAutoBackupWhenFullKeepsTargetAndPreRestoreBackupWithinLimit() {
        val dir = tempDir()
        try {
            val backups = backupStore(dir)
            val seeded = (1..AUTO_BACKUP_MAX_COUNT).map { i ->
                backups.saveWithList(snapshotWithCourse("旧备份$i"), "第${i}次", nowMs = i * 1000L)!!.saved
            }
            assertEquals(AUTO_BACKUP_MAX_COUNT, seeded.size)
            val target = seeded.first() // 最旧一份（savedAtMs=1000）
            val secondOldest = seeded[1]
            var current = snapshotWithCourse("当前状态")
            var persisted: AppDataSnapshot? = null
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = backups,
                loadExecutor = ManualExecutor()
            )

            val result = coordinator.restoreAutoBackup(target.id)
            assertTrue(result.isSuccess)
            assertEquals("旧备份1", persisted!!.courses.single().name)
            val infos = coordinator.autoBackupInfo.value
            assertEquals(AUTO_BACKUP_MAX_COUNT, infos.size)
            assertEquals("列表不得出现重复 id", AUTO_BACKUP_MAX_COUNT, infos.map { it.id }.toSet().size)
            assertTrue("目标快照本身不得被删除", infos.any { it.id == target.id })
            assertTrue("恢复前状态必须另存为「从数据时光机恢复前」", infos.any { it.reason == AUTO_BACKUP_REASON_BEFORE_RESTORE })
            assertFalse("被淘汰的应是原第二旧快照", infos.any { it.id == secondOldest.id })
            assertTrue("列表仍按 savedAtMs 倒序", infos.zipWithNext().all { (a, b) -> a.savedAtMs >= b.savedAtMs })
            assertNotNull("目标快照文件必须仍在磁盘上", backups.loadEnvelope(target.id))
            assertNull(backups.loadEnvelope(secondOldest.id))
            assertEquals(AUTO_BACKUP_MAX_COUNT, backups.listInfo().size)
            assertEquals(AUTO_BACKUP_MAX_COUNT, File(dir, "auto_backups").listFiles()!!.count { it.name.endsWith(".json") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restoreMiddleOrNewestAutoBackupAtFullCapacityAlsoKeepsTargetWithoutDuplicates() {
        listOf(5, AUTO_BACKUP_MAX_COUNT - 1).forEach { targetIndex ->
            val dir = tempDir()
            try {
                val backups = backupStore(dir)
                val seeded = (1..AUTO_BACKUP_MAX_COUNT).map { i ->
                    backups.saveWithList(snapshotWithCourse("旧备份$i"), "第${i}次", nowMs = i * 1000L)!!.saved
                }
                val target = seeded[targetIndex]
                var current = snapshotWithCourse("当前状态-$targetIndex")
                var persisted: AppDataSnapshot? = null
                val coordinator = RepositoryBackupCoordinator(
                    filesDir = dir,
                    stateLock = Any(),
                    currentState = { current },
                    persist = { persisted = it },
                    resetTermSwitchSuppression = {},
                    log = SilentLog,
                    safetySnapshotStore = safetyStore(dir),
                    autoBackupStore = backups,
                    loadExecutor = ManualExecutor()
                )

                val result = coordinator.restoreAutoBackup(target.id)
                assertTrue(result.isSuccess)
                assertEquals("旧备份${targetIndex + 1}", persisted!!.courses.single().name)
                val infos = coordinator.autoBackupInfo.value
                assertEquals(AUTO_BACKUP_MAX_COUNT, infos.size)
                assertEquals(AUTO_BACKUP_MAX_COUNT, infos.map { it.id }.toSet().size)
                assertTrue(infos.any { it.id == target.id })
                assertTrue(infos.any { it.reason == AUTO_BACKUP_REASON_BEFORE_RESTORE })
                assertNotNull(backups.loadEnvelope(target.id))
                assertEquals(AUTO_BACKUP_MAX_COUNT, backups.listInfo().size)
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun constructorDoesNotScanAutoBackupsAndBackgroundLoadPublishesList() {
        val dir = tempDir()
        try {
            val seed = backupStore(dir)
            assertNotNull(seed.save(snapshotWithCourse("旧A"), "旧1", 1000L))
            assertNotNull(seed.save(snapshotWithCourse("旧B"), "旧2", 2000L))

            val counting = backupStore(dir)
            val executor = ManualExecutor()
            val current = snapshotWithCourse("当前")
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = counting,
                loadExecutor = executor
            )

            // 构造返回时不得读目录/解码任何自动快照，流初值为空列表；只调度了一个后台加载任务。
            assertTrue(coordinator.autoBackupInfo.value.isEmpty())
            assertEquals(0, counting.directoryScanCount)
            assertEquals(0, counting.envelopeReadCount)
            assertEquals(1, executor.tasks.size)

            executor.runAll()

            val list = coordinator.autoBackupInfo.value
            assertEquals(2, list.size)
            assertEquals("旧2", list[0].reason)
            assertEquals(2000L, list[0].savedAtMs)
            assertTrue(counting.directoryScanCount >= 1)
            assertTrue(counting.envelopeReadCount >= 2)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backgroundLoadResultDoesNotOverwriteListPublishedDuringLoad() {
        val dir = tempDir()
        val executor = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val staleInfos = listOf(
                AutoBackupInfo(
                    id = "stale",
                    savedAtMs = 1L,
                    reason = "加载开始时的旧列表",
                    summary = AppDataSnapshot().backupContentSummary()
                )
            )
            var loaderCalls = 0
            var current = snapshotWithCourse("加载期间保存")
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = backupStore(dir),
                loadExecutor = executor,
                initialAutoBackupLoader = {
                    loaderCalls += 1
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    staleInfos
                }
            )

            assertTrue(entered.await(5, TimeUnit.SECONDS))
            // 后台加载已开始（startRevision=0）但尚未提交；此时保存一份新的操作前快照并发布列表。
            coordinator.saveSafetySnapshot("清空本地学术数据")
            val published = coordinator.autoBackupInfo.value
            assertEquals(1, published.size)
            assertEquals("清空本地学术数据", published.single().reason)

            release.countDown()
            executor.shutdown()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))

            // 更早开始的加载结果必须被丢弃，不能覆盖期间发布的更新列表。
            val after = coordinator.autoBackupInfo.value
            assertEquals(1, after.size)
            assertEquals("清空本地学术数据", after.single().reason)
            assertFalse(after.any { it.id == "stale" })
            assertEquals(1, loaderCalls)
        } finally {
            release.countDown()
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun autoBackupMutationsUseSingleDirectoryScanAndPublishReturnedList() {
        val dir = tempDir()
        try {
            val seed = backupStore(dir)
            assertNotNull(seed.save(snapshotWithCourse("旧A"), "旧1", 1000L))
            assertNotNull(seed.save(snapshotWithCourse("旧B"), "旧2", 2000L))

            val counting = backupStore(dir)
            val executor = ManualExecutor()
            var current = snapshotWithCourse("当前状态")
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = counting,
                loadExecutor = executor
            )

            // 保存安全快照：saveWithList 一次扫描（2 次已有信封解码），直接发布 3 份列表；不再 prune/listInfo 各扫一遍。
            coordinator.saveSafetySnapshot("清空本地学术数据")
            assertEquals(1, counting.directoryScanCount)
            assertEquals(2, counting.envelopeReadCount)
            assertEquals(3, coordinator.autoBackupInfo.value.size)
            assertEquals("清空本地学术数据", coordinator.autoBackupInfo.value.first().reason)
            val savedId = coordinator.autoBackupInfo.value.first().id

            // 删除：一次扫描完成删除 + 列表刷新。
            val beforeDeleteScan = counting.directoryScanCount
            assertTrue(coordinator.deleteAutoBackup(savedId))
            assertEquals(beforeDeleteScan + 1, counting.directoryScanCount)
            assertEquals(2, coordinator.autoBackupInfo.value.size)

            // 手动备份：一次扫描完成去重/写入/裁剪/列表。
            current = snapshotWithCourse("手动备份状态")
            val beforeManualScan = counting.directoryScanCount
            val manual = coordinator.createManualAutoBackup()
            assertTrue(manual.isSuccess)
            assertEquals(beforeManualScan + 1, counting.directoryScanCount)
            assertEquals(3, coordinator.autoBackupInfo.value.size)
            assertTrue(coordinator.autoBackupInfo.value.any { it.reason == "手动立即备份" })

            // 每日备份：内容与最新一致 → 一次扫描后直接跳过，不写新文件。
            val dailyNow = System.currentTimeMillis() + 5_000L
            val beforeDailySkipScan = counting.directoryScanCount
            assertNull(coordinator.ensureDailyAutoBackupIfNeeded(dailyNow))
            assertEquals(beforeDailySkipScan + 1, counting.directoryScanCount)
            assertEquals(3, coordinator.autoBackupInfo.value.size)

            // 每日备份：内容变化 → 同一次扫描既做判断又做保存/裁剪/列表（旧实现为 3 遍）。
            current = snapshotWithCourse("每日备份状态")
            val beforeDailySaveScan = counting.directoryScanCount
            val daily = coordinator.ensureDailyAutoBackupIfNeeded(dailyNow)
            assertNotNull(daily)
            assertEquals(AUTO_BACKUP_REASON_DAILY, daily!!.reason)
            assertEquals(beforeDailySaveScan + 1, counting.directoryScanCount)
            assertEquals(4, coordinator.autoBackupInfo.value.size)
            assertEquals(AUTO_BACKUP_REASON_DAILY, coordinator.autoBackupInfo.value.first().reason)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun constructorDoesNotReadSafetySnapshotAndAcceptsPreloadedSafetyInfo() {
        val dir = tempDir()
        try {
            val saved = safetyStore(dir).save(snapshotWithCourse("旧状态"), "清空本地学术数据", 111L)
            assertNotNull(saved)
            assertNotNull(safetyStore(dir).readInfo())

            val executor = ManualExecutor()
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { snapshotWithCourse("当前") },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = backupStore(dir),
                loadExecutor = executor
            )
            // IR-02：构造期与初始后台加载都不再同步 readInfo()；未显式传入时首值为 null。
            assertNull(coordinator.safetySnapshotInfo.value)
            executor.runAll()
            assertNull(coordinator.safetySnapshotInfo.value)

            // 启动 IO 已读出的摘要经 initialSafetyInfo 传入 → 立即可用（不等后台线程）。
            val preloaded = safetyStore(dir).readInfo()
            val withInitial = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { snapshotWithCourse("当前") },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = backupStore(dir),
                loadExecutor = ManualExecutor(),
                initialSafetyInfo = preloaded
            )
            assertEquals("清空本地学术数据", withInitial.safetySnapshotInfo.value?.reason)
            assertEquals(preloaded, withInitial.safetySnapshotInfo.value)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dailyBackupReusesInitialLazyScanWithoutRescanningDirectory() {
        val dir = tempDir()
        try {
            val seed = backupStore(dir)
            assertNotNull(seed.save(snapshotWithCourse("旧A"), "旧1", 1000L))
            assertNotNull(seed.save(snapshotWithCourse("旧B"), "旧2", 2000L))

            val counting = backupStore(dir)
            val executor = ManualExecutor()
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { snapshotWithCourse("当前状态") },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = counting,
                loadExecutor = executor
            )
            executor.runAll()
            assertEquals(listOf("旧2", "旧1"), coordinator.autoBackupInfo.value.map { it.reason })
            val scansAfterInitialLoad = counting.directoryScanCount
            val readsAfterInitialLoad = counting.envelopeReadCount

            val daily = coordinator.ensureDailyAutoBackupIfNeeded(10_000L)

            assertNotNull(daily)
            assertEquals(AUTO_BACKUP_REASON_DAILY, daily!!.reason)
            // 初始懒加载的 scan 结果被单次复用：每日备份判断没有再扫目录/再解码已有快照。
            assertEquals(scansAfterInitialLoad, counting.directoryScanCount)
            assertEquals(readsAfterInitialLoad, counting.envelopeReadCount)
            assertEquals(3, coordinator.autoBackupInfo.value.size)
            assertEquals(AUTO_BACKUP_REASON_DAILY, coordinator.autoBackupInfo.value.first().reason)

            // 缓存已被消费（单次）：第二次（内容变化后的）每日判断必须重新扫目录拿最新列表。
            val beforeSecond = counting.directoryScanCount
            assertNull(coordinator.ensureDailyAutoBackupIfNeeded(11_000L))
            assertEquals(beforeSecond + 1, counting.directoryScanCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dailyBackupReleasesStateLockDuringScanAndRevalidatesAfterConcurrentMutation() {
        val dir = tempDir()
        try {
            val seed = backupStore(dir)
            seed.save(snapshotWithCourse("旧A"), "旧1", 1000L)
            seed.save(snapshotWithCourse("旧B"), "旧2", 2000L)
            val oldId = seed.listInfo().first { it.reason == "旧2" }.id

            val stateLock = Any()
            val scanReached = CountDownLatch(1)
            val releaseScan = CountDownLatch(1)
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = stateLock,
                currentState = { snapshotWithCourse("当前状态") },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safetyStore(dir),
                autoBackupStore = backupStore(dir),
                loadExecutor = ManualExecutor(),
                onAfterDailyBackupScan = {
                    scanReached.countDown()
                    releaseScan.await(5, TimeUnit.SECONDS)
                }
            )
            val holder = arrayOfNulls<AutoBackupInfo>(1)
            val dailyThread = Thread { holder[0] = coordinator.ensureDailyAutoBackupIfNeeded(10_000L) }
            dailyThread.start()
            assertTrue("scan/hash 钩子未到达", scanReached.await(5, TimeUnit.SECONDS))

            // 钩子阻塞期间：stateLock 必须未被每日备份任务持有 → 其它线程可立即获取（旧实现会阻塞）。
            val lockAcquired = CountDownLatch(1)
            val probe = Thread { synchronized(stateLock) { lockAcquired.countDown() } }
            probe.start()
            assertTrue("scan/hash 期间 stateLock 必须空闲", lockAcquired.await(500, TimeUnit.MILLISECONDS))
            probe.join(1000L)

            // 并发的真正写者（删除一份自动快照，同样在 stateLock 内）现在可以立即完成，推进 revision。
            assertTrue(coordinator.deleteAutoBackup(oldId))

            releaseScan.countDown()
            dailyThread.join(5_000L)
            assertFalse("每日备份线程不应超时未结束", dailyThread.isAlive)

            val daily = holder[0]
            assertNotNull("竞态后应重新扫描并在锁内复核提交", daily)
            assertEquals(AUTO_BACKUP_REASON_DAILY, daily!!.reason)
            val all = coordinator.autoBackupInfo.value
            assertEquals(1, all.count { it.reason == AUTO_BACKUP_REASON_DAILY })
            assertTrue(all.none { it.id == oldId })
            assertEquals(2, all.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun demoModeBulkOpsKeepExistingUndoSlotWhileStillWritingAutoBackup() {
        // Critic C3：示例态下导入分享码 / 恢复备份 / 时光机恢复传 writeUndoSlot=false，
        // 保留「加载示例前」真实数据的单槽撤销快照；多版本自动快照仍照常另存。
        val dir = tempDir()
        try {
            val safety = safetyStore(dir)
            val backups = backupStore(dir)
            val executor = ManualExecutor()
            var current = snapshotWithCourse("真实课表")
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { current = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = backups,
                loadExecutor = executor
            )

            // 1) 加载示例前：真实数据写入单槽撤销快照。
            coordinator.saveSafetySnapshot("加载示例课表")
            val undoBefore = safety.readInfo()
            assertNotNull(undoBefore)
            assertEquals("加载示例课表", undoBefore!!.reason)

            // 2) 进入示例态后执行批量操作：writeUndoSlot=false 不覆盖单槽。
            current = AppDataSnapshot(
                courses = listOf(course("demo", "示例课")),
                settings = AppSettings(demoDataActive = true, importedShareBaseline = true),
                schemaVersion = SNAPSHOT_SCHEMA_VERSION
            )
            coordinator.saveSafetySnapshot("导入同班分享码", writeUndoSlot = false)
            coordinator.saveSafetySnapshot("恢复全量备份", writeUndoSlot = false)
            coordinator.saveSafetySnapshot(AUTO_BACKUP_REASON_BEFORE_RESTORE, forceAutoBackup = true, writeUndoSlot = false)

            val undoAfter = safety.readInfo()
            assertNotNull("单槽撤销快照必须仍然存在", undoAfter)
            assertEquals("示例态批量操作不得覆盖原撤销槽 reason", "加载示例课表", undoAfter!!.reason)
            assertEquals("示例态批量操作不得覆盖原撤销槽内容", undoBefore.savedAtMs, undoAfter.savedAtMs)
            val infos = coordinator.autoBackupInfo.value
            assertTrue("多版本自动快照仍应记录导入操作", infos.any { it.reason == "导入同班分享码" })
            // 相同内容的「恢复全量备份」会被多版本自动快照去重；强制另存的「从数据时光机恢复前」必须存在。
            assertTrue("多版本自动快照仍应记录强制恢复前快照", infos.any { it.reason == AUTO_BACKUP_REASON_BEFORE_RESTORE })

            // 3) 非示例态默认行为不变：写单槽。
            current = snapshotWithCourse("退出示例后")
            coordinator.saveSafetySnapshot("清空本地学术数据")
            assertEquals("清空本地学术数据", safety.readInfo()?.reason)
        } finally {
            dir.deleteRecursively()
        }
    }
}
