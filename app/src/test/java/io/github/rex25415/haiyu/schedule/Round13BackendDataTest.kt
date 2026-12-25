package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_DAILY
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_MANUAL
import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.AgendaDay
import io.github.rex25415.haiyu.schedule.data.AgendaItem
import io.github.rex25415.haiyu.schedule.data.AgendaKind
import io.github.rex25415.haiyu.schedule.data.AutoBackupEnvelope
import io.github.rex25415.haiyu.schedule.data.AutoBackupStore
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_HEADER
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.RepositoryBackupCoordinator
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.RepositoryTransferCoordinator
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotStore
import io.github.rex25415.haiyu.schedule.data.applyCourseWeekMoves
import io.github.rex25415.haiyu.schedule.data.autoBackupContentHash
import io.github.rex25415.haiyu.schedule.data.backupImportReadLimitBytes
import io.github.rex25415.haiyu.schedule.data.backupImportTooLargeMessage
import io.github.rex25415.haiyu.schedule.data.encodeAutoBackupEnvelopeJson
import io.github.rex25415.haiyu.schedule.data.readBackupText
import io.github.rex25415.haiyu.schedule.data.semesterSortRank
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.reminder.buildDailyBriefing
import io.github.rex25415.haiyu.schedule.reminder.planNextClassReminder
import io.github.rex25415.haiyu.schedule.util.formatCrashFeedbackText
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 第 13 轮 Wave 1（pod-backend-data）定向回归与行为测试。
 * 全部使用合成数据，无真实个人信息、无 Android 设备依赖。
 */
class Round13BackendDataTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object SilentLog : RepositoryLogSink {
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable) = Unit
    }

    private class ManualExecutor : Executor {
        override fun execute(command: Runnable) = Unit
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-r13-backend-data").toFile()

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/$relativePath"),
            File("app/src/main/$relativePath")
        )
        return candidates.first { it.isFile }.readText(Charsets.UTF_8)
    }

    private fun snapshotWithCourse(name: String, settings: AppSettings = AppSettings()): AppDataSnapshot =
        AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c-$name",
                    name = name,
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2)
                )
            ),
            settings = settings
        )

    // ==================== B-01（R3）：锁内不再二次读盘解码安全快照 ====================

    @Test
    fun restoreSafetySnapshotReadsEnvelopeOnceOnSuccessAndOnRevisionMismatch() {
        val dir = tempDir()
        try {
            val safety = SafetySnapshotStore(File(dir, "haiyu_safety_snapshot.json"), json)
            val backups = AutoBackupStore(File(dir, "auto_backups"), json)
            var current = snapshotWithCourse("初始课")
            var persisted: AppDataSnapshot? = null
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = backups,
                loadExecutor = ManualExecutor()
            )
            coordinator.saveSafetySnapshot("清空前")
            current = snapshotWithCourse("清空后")
            val readsBefore = safety.envelopeReadCount

            val result = coordinator.restoreSafetySnapshot()

            assertTrue(result.isSuccess)
            assertEquals("初始课", persisted?.courses?.single()?.name)
            assertEquals("B-01：成功撤销只能读盘解码一次安全快照", readsBefore + 1, safety.envelopeReadCount)

            // 模拟 TOCTOU：锁外读取后、加锁提交前被另一笔 saveSafetySnapshot 覆盖
            var replacedPersisted: AppDataSnapshot? = null
            lateinit var raceCoordinator: RepositoryBackupCoordinator
            val raceSafety = SafetySnapshotStore(File(dir, "haiyu_safety_race.json"), json)
            raceCoordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { replacedPersisted = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = raceSafety,
                autoBackupStore = AutoBackupStore(File(dir, "auto_backups_race"), json),
                loadExecutor = ManualExecutor(),
                onAfterSafetySnapshotRead = {
                    raceCoordinator.saveSafetySnapshot("并发新快照")
                }
            )
            raceCoordinator.saveSafetySnapshot("旧快照")
            val raceReadsBefore = raceSafety.envelopeReadCount

            val raceResult = raceCoordinator.restoreSafetySnapshot()

            assertTrue(raceResult.isFailure)
            assertTrue(raceResult.exceptionOrNull()?.message?.contains("已更新") == true)
            assertNull(replacedPersisted)
            assertEquals("B-01：竞态拒绝也不得在锁内二次读盘", raceReadsBefore + 1, raceSafety.envelopeReadCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun concurrentDoubleRestoreSafetySnapshotAllowsOnlyOneCommit() {
        val dir = tempDir()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val safety = SafetySnapshotStore(File(dir, "haiyu_safety_snapshot.json"), json)
            val backups = AutoBackupStore(File(dir, "auto_backups"), json)
            var current = snapshotWithCourse("旧课")
            val commitCount = AtomicInteger(0)
            val barrier = CyclicBarrier(2)
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {
                    commitCount.incrementAndGet()
                    current = it
                },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = backups,
                loadExecutor = ManualExecutor(),
                onAfterSafetySnapshotRead = {
                    barrier.await(5, TimeUnit.SECONDS)
                }
            )
            coordinator.saveSafetySnapshot("批量前")
            current = snapshotWithCourse("新课")
            val readsBefore = safety.envelopeReadCount

            val f1 = pool.submit<Result<String>> { coordinator.restoreSafetySnapshot() }
            val f2 = pool.submit<Result<String>> { coordinator.restoreSafetySnapshot() }
            val results = listOf(f1.get(5, TimeUnit.SECONDS), f2.get(5, TimeUnit.SECONDS))

            assertEquals("并发双撤销只应成功一次", 1, results.count { it.isSuccess })
            assertEquals("并发双撤销另一线程必须失败", 1, results.count { it.isFailure })
            assertEquals(1, commitCount.get())
            assertEquals(readsBefore + 2, safety.envelopeReadCount)
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }

    // ==================== B-06：其余自动快照操作移出 stateLock + 乱序保护 ====================

    @Test
    fun autoBackupLockFreeOperationsStayConsistentUnderConcurrency() {
        val dir = tempDir()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val backups = AutoBackupStore(File(dir, "auto_backups"), json)
            var current = snapshotWithCourse("并发课", AppSettings(semesterStartDate = "2026-08-31"))
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { current = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = SafetySnapshotStore(File(dir, "safety.json"), json),
                autoBackupStore = backups,
                loadExecutor = ManualExecutor()
            )
            // 外部写入一份文件后 refreshAutoBackups 应能看见
            val external = backups.save(snapshotWithCourse("外部课"), "外部写入", nowMs = 1_000L)!!
            coordinator.refreshAutoBackups()
            assertTrue(coordinator.autoBackupInfo.value.any { it.id == external.id })

            // 并发手动备份 + 刷新 + 删除，最终内存列表必须与磁盘一致
            val done = CountDownLatch(6)
            repeat(3) { i ->
                pool.submit {
                    try {
                        coordinator.createManualAutoBackup()
                        coordinator.refreshAutoBackups()
                    } finally {
                        done.countDown()
                    }
                }
                pool.submit {
                    try {
                        if (i == 0) coordinator.deleteAutoBackup(external.id)
                        coordinator.refreshAutoBackups()
                    } finally {
                        done.countDown()
                    }
                }
            }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(
                backups.listInfo().map { it.id }.toSet(),
                coordinator.autoBackupInfo.value.map { it.id }.toSet()
            )
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun sourceTripwire_autoBackupOpsKeepDiskWorkOutsideStateLock() {
        // 源码 tripwire（非行为测试）：确认 B-06 三个方法不在 stateLock 内执行 withAutoStore。
        val src = readMainSource("java/io/github/rex25415/haiyu/schedule/data/RepositoryBackupOps.kt")
        listOf(
            "fun deleteAutoBackup(",
            "fun refreshAutoBackups(",
            "fun createManualAutoBackup("
        ).forEach { sig ->
            val start = src.indexOf(sig)
            assertTrue("找不到 $sig", start >= 0)
            val body = src.substring(start, minOf(src.length, start + 1_600))
            val lockIdx = body.indexOf("synchronized(stateLock)")
            val storeIdx = body.indexOf("withAutoStore {")
            assertTrue("$sig 应调用 withAutoStore", storeIdx >= 0)
            if (sig == "fun createManualAutoBackup(") {
                assertTrue("$sig 应在锁外调用 withAutoStore", lockIdx in 0 until storeIdx)
                val firstLockEnd = body.indexOf("}", lockIdx)
                assertTrue("$sig 的 withAutoStore 必须在取快照的 stateLock 之后", storeIdx > firstLockEnd)
            } else {
                assertTrue("$sig 应在 withAutoStore 之后才进入 stateLock 发布", lockIdx > storeIdx)
            }
        }
    }

    // ==================== CA-01 / CA-06：seq 复核防过期 scan 与令牌清理 ====================

    @Test
    fun dailyBackupDetectsDeleteBeforePublishViaMutationSeqAndDoesNotResurrect() {
        val dir = tempDir()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val backups = AutoBackupStore(File(dir, "auto_backups"), json)
            val savedA = backups.save(snapshotWithCourse("旧A"), "旧1", nowMs = 1_000L)!!
            val savedB = backups.save(snapshotWithCourse("旧B"), "旧2", nowMs = 2_000L)!!
            val current = snapshotWithCourse("当前状态")
            val mutatedBeforePublish = CountDownLatch(1)
            val releasePublish = CountDownLatch(1)
            val triggered = AtomicInteger(0)
            lateinit var coordinator: RepositoryBackupCoordinator
            var deleteFuture: java.util.concurrent.Future<Boolean>? = null
            coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = SafetySnapshotStore(File(dir, "safety.json"), json),
                autoBackupStore = backups,
                loadExecutor = ManualExecutor(),
                onAfterDailyBackupScan = {
                    if (triggered.getAndIncrement() == 0) {
                        // 线程 A 在释放 autoStoreLock 后、进 stateLock 发布前挂起：此时 autoBackupRevision 未变，但 seq 已 +1。
                        deleteFuture = pool.submit<Boolean> { coordinator.deleteAutoBackup(savedB.id) }
                        assertTrue(mutatedBeforePublish.await(5, TimeUnit.SECONDS))
                    }
                },
                onBeforeAutoBackupPublish = {
                    mutatedBeforePublish.countDown()
                    releasePublish.await(5, TimeUnit.SECONDS)
                }
            )

            val daily = coordinator.ensureDailyAutoBackupIfNeeded(10_000L)
            releasePublish.countDown()
            assertTrue(deleteFuture!!.get(5, TimeUnit.SECONDS))

            assertNotNull(daily)
            assertEquals(AUTO_BACKUP_REASON_DAILY, daily!!.reason)
            val ids = coordinator.autoBackupInfo.value.map { it.id }.toSet()
            assertFalse("CA-01：已删除的旧B不得被过期 scan 复活", savedB.id in ids)
            assertTrue(savedA.id in ids)
            assertTrue(daily.id in ids)
            assertEquals(backups.listInfo().map { it.id }.toSet(), ids)
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun dailyBackupDetectsManualBackupBeforePublishViaMutationSeqAndKeepsBoth() {
        val dir = tempDir()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val backups = AutoBackupStore(File(dir, "auto_backups"), json)
            backups.save(snapshotWithCourse("旧A"), "旧1", nowMs = 1_000L)!!
            val current = snapshotWithCourse("当前状态")
            val mutatedBeforePublish = CountDownLatch(1)
            val releasePublish = CountDownLatch(1)
            val triggered = AtomicInteger(0)
            lateinit var coordinator: RepositoryBackupCoordinator
            var manualFuture: java.util.concurrent.Future<Result<io.github.rex25415.haiyu.schedule.data.AutoBackupInfo>>? = null
            coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = {},
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = SafetySnapshotStore(File(dir, "safety.json"), json),
                autoBackupStore = backups,
                loadExecutor = ManualExecutor(),
                onAfterDailyBackupScan = {
                    if (triggered.getAndIncrement() == 0) {
                        manualFuture = pool.submit<Result<io.github.rex25415.haiyu.schedule.data.AutoBackupInfo>> {
                            coordinator.createManualAutoBackup()
                        }
                        assertTrue(mutatedBeforePublish.await(5, TimeUnit.SECONDS))
                    }
                },
                onBeforeAutoBackupPublish = {
                    mutatedBeforePublish.countDown()
                    releasePublish.await(5, TimeUnit.SECONDS)
                }
            )

            val daily = coordinator.ensureDailyAutoBackupIfNeeded(10_000L)
            releasePublish.countDown()
            val manual = manualFuture!!.get(5, TimeUnit.SECONDS).getOrThrow()

            // 重扫看到同内容的新建手动备份 M 后应按去重跳过（返回 null），绝不以过期 scan 覆盖/吞掉 M。
            assertNull("CA-01：重扫命中同内容手动备份后应去重跳过", daily)
            val ids = coordinator.autoBackupInfo.value.map { it.id }.toSet()
            assertTrue("CA-01：并发新建的手动备份不得被吞掉", manual.id in ids)
            assertEquals(backups.listInfo().map { it.id }.toSet(), ids)
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun safetySnapshotStoreClearResetsTokenAndDirectSaveInvalidatesRestore() {
        val dir = tempDir()
        try {
            val safety = SafetySnapshotStore(File(dir, "safety.json"), json)
            val saved = safety.save(snapshotWithCourse("旧课"), "首次", nowMs = 1_000L)
            assertNotNull(saved)
            assertNotNull(safety.lastSavedVersionToken)

            safety.clear()
            assertNull("CA-06：clear() 必须清空 lastSavedVersionToken", safety.lastSavedVersionToken)

            // 直接经 store 覆盖（绕过协调器镜像）也应被 restoreSafetySnapshot 的实时令牌校验拦住
            var persisted: AppDataSnapshot? = null
            val current = snapshotWithCourse("当前")
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                safetySnapshotStore = safety,
                autoBackupStore = AutoBackupStore(File(dir, "auto_backups"), json),
                loadExecutor = ManualExecutor(),
                onAfterSafetySnapshotRead = {
                    safety.save(snapshotWithCourse("直写新快照"), "旁路覆盖", nowMs = 2_000L)
                }
            )
            coordinator.saveSafetySnapshot("原始快照")
            val res = coordinator.restoreSafetySnapshot()
            assertTrue(res.isFailure)
            assertTrue(res.exceptionOrNull()?.message?.contains("已更新") == true)
            assertNull(persisted)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== B-12：查表 SHA-256 与免双次编码 ====================

    @Test
    fun autoBackupContentHashAndEnvelopeJsonMatchStandardSerialization() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1",
                    name = "高等数学\"A\"\\1\n第二行😀",
                    location = "广学楼208",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2, 3)
                )
            ),
            settings = AppSettings(academicYearLabel = "2026-2027 第一学期")
        )
        val rawSnapshot = json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val expectedHash = MessageDigest.getInstance("SHA-256")
            .digest(rawSnapshot.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedHash, autoBackupContentHash(snapshot, json))

        val envelope = AutoBackupEnvelope(
            id = "auto-123456-abcd1234",
            savedAtMs = 123_456L,
            reason = "含\"引号\"\\斜杠\n换行与中文😀",
            schemaVersion = snapshot.schemaVersion,
            contentHash = expectedHash,
            snapshot = snapshot
        )
        val expectedJson = json.encodeToString(AutoBackupEnvelope.serializer(), envelope)
        val fastJson = encodeAutoBackupEnvelopeJson(envelope, rawSnapshot, json)
        assertEquals("免二次编码输出必须与标准序列化器逐字节等价", expectedJson, fastJson)

        val prettyJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
        assertEquals(
            prettyJson.encodeToString(AutoBackupEnvelope.serializer(), envelope),
            encodeAutoBackupEnvelopeJson(envelope, rawSnapshot, prettyJson)
        )

        val noDefaultsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
        assertEquals(
            noDefaultsJson.encodeToString(AutoBackupEnvelope.serializer(), envelope),
            encodeAutoBackupEnvelopeJson(envelope, rawSnapshot, noDefaultsJson)
        )

        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val saved = store.saveWithList(snapshot, AUTO_BACKUP_REASON_MANUAL, nowMs = 5_000L)!!.saved
            val diskText = File(backupDir, "${saved.id}.json").readText(Charsets.UTF_8)
            val loaded = json.decodeFromString(AutoBackupEnvelope.serializer(), diskText)
            assertEquals(snapshot, loaded.snapshot)
            assertEquals(expectedHash, loaded.contentHash)
            assertEquals(AUTO_BACKUP_REASON_MANUAL, loaded.reason)
            assertEquals(1, store.contentHashComputeCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== B-03 + B-11：首块探测 + PreparedFullBackup + 分享码错文剥离 ====================

    @Test
    fun readBackupTextAbortsOversizedPlaintextAtPlainLimitBeforeReadLimit() {
        val plainLimit = 64L * 1024L
        val readLimit = backupImportReadLimitBytes(plainLimit)
        assertTrue(readLimit > plainLimit + 16_384L)

        val prefixes = listOf(
            "{\"courses\":[]}".toByteArray(Charsets.UTF_8),
            "\uFEFF  {\"courses\":[]}".toByteArray(Charsets.UTF_8),
            "${ENCRYPTED_BACKUP_HEADER}_FAKE\nbody".toByteArray(Charsets.UTF_8)
        )
        prefixes.forEach { prefix ->
            var readBytes = 0L
            val stream = object : InputStream() {
                private var idx = 0
                override fun read(): Int = if (idx < prefix.size) prefix[idx++].toInt() and 0xFF else ' '.code
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    var written = 0
                    while (written < len) {
                        val next = if (idx < prefix.size) prefix[idx++].toInt() and 0xFF else ' '.code
                        b[off + written] = next.toByte()
                        written += 1
                    }
                    readBytes += written
                    return written
                }
            }
            val result = readBackupText(stream, plainBytesLimit = plainLimit)
            assertTrue(result.isFailure)
            assertEquals(backupImportTooLargeMessage(plainLimit), result.exceptionOrNull()?.message)
            assertTrue(
                "非加密大文件必须在 plainLimit 附近中止（read=$readBytes, plain=$plainLimit, readLimit=$readLimit）",
                readBytes <= plainLimit + 8_192L
            )
        }
    }

    @Test
    fun readBackupTextAcceptsSplitBomEncryptedHeaderBeyondPlainLimit() {
        val plainLimit = 1024L
        val header = "\uFEFF  $ENCRYPTED_BACKUP_HEADER\r\n".toByteArray(Charsets.UTF_8)
        val body = "A".repeat(1200).toByteArray(Charsets.UTF_8)
        val full = header + body
        assertTrue(full.size > plainLimit)
        assertTrue(full.size <= backupImportReadLimitBytes(plainLimit))
        // 每次仅返回 1 字节，验证跨块分片探测
        val oneByteStream = object : InputStream() {
            private var pos = 0
            override fun read(): Int = if (pos < full.size) full[pos++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= full.size) return -1
                b[off] = full[pos++]
                return 1
            }
        }
        val result = readBackupText(oneByteStream, plainBytesLimit = plainLimit)
        assertTrue(result.isSuccess)
        assertEquals(String(full, Charsets.UTF_8), result.getOrThrow())
    }

    @Test
    fun prepareAndImportPreparedFullBackupWorkAndKeepOldWrappers() {
        var state = snapshotWithCourse("当前课", AppSettings(semesterStartDate = "2026-08-31"))
        var safetyCount = 0
        var resetCount = 0
        val coordinator = RepositoryTransferCoordinator(
            stateLock = Any(),
            currentState = { state },
            persist = { state = it },
            saveSafetySnapshot = { _, _ -> safetyCount += 1 },
            resetTermSwitchSuppression = { resetCount += 1 }
        )
        val backup = snapshotWithCourse(
            "备份课",
            AppSettings(semesterStartDate = "2026-08-31", academicYearLabel = "2026-2027 第一学期")
        )
        val raw = json.encodeToString(AppDataSnapshot.serializer(), backup)

        val prepared = coordinator.prepareFullBackupJson(raw).getOrThrow()
        assertEquals(coordinator.inspectFullBackupJson(raw).getOrThrow(), prepared.summary)
        val imported = coordinator.importPreparedFullBackup(prepared)
        assertTrue(imported.isSuccess)
        assertEquals("备份课", state.courses.single().name)
        assertEquals(1, safetyCount)
        assertEquals(1, resetCount)

        // 仅含设置备份：默认拒绝覆盖已有学业数据
        val settingsOnly = AppDataSnapshot(settings = AppSettings(reminderEnabled = true, semesterStartDate = "2026-08-31"))
        val preparedSettingsOnly = coordinator.prepareFullBackupJson(
            json.encodeToString(AppDataSnapshot.serializer(), settingsOnly)
        ).getOrThrow()
        assertTrue(coordinator.importPreparedFullBackup(preparedSettingsOnly, allowSettingsOnlyOverwrite = false).isFailure)
        assertTrue(coordinator.importPreparedFullBackup(preparedSettingsOnly, allowSettingsOnlyOverwrite = true).isSuccess)
    }

    @Test
    fun importScheduleShareCodeStripsRawInputSnippetWhileParsePreservesContract() {
        var state = AppDataSnapshot()
        val coordinator = RepositoryTransferCoordinator(
            stateLock = Any(),
            currentState = { state },
            persist = { state = it },
            saveSafetySnapshot = { _, _ -> },
            resetTermSwitchSuppression = {}
        )
        val marker = "SYNTH_MARKER_R13_B11"
        val badRaw = "{\"campus\":$marker}"

        val parseMsg = coordinator.parseScheduleShareCode(badRaw).exceptionOrNull()?.message.orEmpty()
        assertTrue("方案 B：保持 parseScheduleShareCode 原返回契约", parseMsg.contains("JSON input:"))

        val importMsg = coordinator.importScheduleShareCode(badRaw).exceptionOrNull()?.message.orEmpty()
        assertTrue(importMsg.startsWith("分享码格式有误："))
        assertFalse(importMsg.contains("JSON input:"))
        assertFalse(importMsg.contains("Current input:"))
        assertFalse(importMsg.contains(marker))
    }

    // ==================== B-05：考试时间非法钟点拒绝与跨零点加 1 天 ====================

    @Test
    fun parseExamTimeWindowRejectsInvalidClockAndHandlesMidnightRollover() {
        assertNull(GdouTimeRules.parseExamTimeWindow("2026-12-28(25:99-26:80)"))
        assertNull(GdouTimeRules.parseExamTimeWindow("2026-12-28(24:00-25:00)"))
        assertNull(GdouTimeRules.parseExamTimeWindow("2026-12-28(09:00-09:60)"))
        assertNull(GdouTimeRules.parseExamTimeWindow("2026-12-28(09:00-25:00)"))
        assertNull(GdouTimeRules.parseExamEndDateTime("2026-12-28(25:99-26:80)"))
        // 无时间字段仍沿用默认 09:00-11:00
        assertEquals(
            LocalDateTime.of(2026, 12, 28, 11, 0),
            GdouTimeRules.parseExamEndDateTime("2026-12-28")
        )
        // 跨零点加 1 天
        assertEquals(
            LocalDateTime.of(2026, 12, 29, 1, 30),
            GdouTimeRules.parseExamEndDateTime("2026-12-28(23:30-01:00)")
        )

        val today = LocalDate.of(2026, 12, 28)
        val exam = ExamItem(
            id = "ov-1",
            courseName = "跨零点测试",
            examTimeRaw = "2026-12-28(23:30-01:00)"
        )
        val day = AgendaBuilder.buildAgenda(
            AppDataSnapshot(exams = listOf(exam)),
            today = today,
            nowMinutes = 23 * 60 + 50
        ).first()
        val item = day.items.single()
        assertEquals("23:30-01:30", item.timeText)
        assertEquals(25 * 60 + 30, item.endMinute)
        assertFalse("23:50 时跨零点考试尚未结束", item.isPast)

        val ics = IcsExporter.buildIcsCalendarContent(
            AppDataSnapshot(exams = listOf(exam)),
            now = Instant.parse("2026-12-01T00:00:00Z")
        ).replace("\r\n ", "")
        assertTrue(ics.contains("DTSTART:20261228T153000Z\r\n"))
        assertTrue(ics.contains("DTEND:20261228T173000Z\r\n"))
    }

    // ==================== B-13 + B-14.2/3/5：索引、正则外提、铭德楼、学期排序、parseTaskDueDate ====================

    @Test
    fun applyCourseWeekMovesIndexedHandlesLargeInputAndKeepsInactiveMoves() {
        val count = 600
        val courses = (0 until count).map { i ->
            CourseItem(
                id = "c-$i",
                name = "合成课程$i",
                dayOfWeek = (i % 7) + 1,
                startSection = 1,
                endSection = 2,
                weeks = if (i == 0) listOf(3) else listOf(1, 3, 5)
            )
        }
        val activeMoves = (0 until count).map { i ->
            CourseWeekMove(
                id = "m-$i",
                sourceName = "合成课程$i",
                sourceDayOfWeek = (i % 7) + 1,
                sourceStartSection = 1,
                sourceEndSection = 2,
                sourceWeek = 3,
                targetWeek = 10,
                targetDayOfWeek = 6,
                targetStartSection = 5,
                targetEndSection = 6,
                targetLocation = "合成楼${i % 10}",
                targetName = if (i == 1) "改名课程1" else ""
            )
        }
        val unmatched = CourseWeekMove(
            id = "m-unmatched",
            sourceName = "不存在的课程",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 2,
            targetWeek = 8,
            targetDayOfWeek = 2,
            targetStartSection = 3,
            targetEndSection = 4
        )

        val applied = applyCourseWeekMoves(courses, activeMoves + unmatched)
        assertEquals(count, applied.activeMoves.size)
        assertEquals(listOf("m-unmatched"), applied.inactiveMoves.map { it.id })
        assertEquals(count - 1, applied.syncedCourses.size) // i==0 唯一周次被移走后剔除
        assertEquals(count, applied.generatedCourses.size)
        assertEquals("改名课程1", applied.generatedCourses.first { it.rescheduleMoveId == "m-1" }.name)
        assertTrue(applied.syncedCourses.none { 3 in it.weeks })
    }

    @Test
    fun yangjiangMingdeBuildingAndChineseSemesterOrdinalAndNoticeCategories() {
        assertEquals("铭德楼" to 2, GdouTimeRules.extractBuildingAndFloor("铭德楼208", GdouCampus.YANGJIANG))
        assertEquals(3, semesterSortRank("第三学期"))
        assertEquals(2, semesterSortRank("第二学期"))
        assertEquals(1, semesterSortRank("第一学期"))
        assertEquals(3, semesterSortRank("第3学期"))
        assertEquals(0, semesterSortRank("未知学期"))

        val csv = CsvExporter.exportGradesCsv(
            AppDataSnapshot(
                grades = listOf(
                    GradeItem(academicYear = "2025-2026", semester = "第一学期", courseName = "一", score = "80", gradePoint = 3.0, credit = 2.0),
                    GradeItem(academicYear = "2025-2026", semester = "第三学期", courseName = "三", score = "80", gradePoint = 3.0, credit = 2.0),
                    GradeItem(academicYear = "2025-2026", semester = "第二学期", courseName = "二", score = "80", gradePoint = 3.0, credit = 2.0)
                )
            )
        )
        val dataLines = csv.removePrefix("\uFEFF").split("\r\n").drop(2).filter { it.isNotBlank() }
        assertEquals(listOf("三", "二", "一"), dataLines.map { it.split(",")[2] })

        assertEquals("考试/考核", CampusOfficialService.classifyNoticeCategory("关于期末考试巡查的通知"))
        assertEquals("选课/重修", CampusOfficialService.classifyNoticeCategory("关于公选课预选的通知"))
        assertEquals("成绩/学籍", CampusOfficialService.classifyNoticeCategory("关于成绩核对的通知"))
        assertEquals("校历/调休", CampusOfficialService.classifyNoticeCategory("关于清明放假调休的通知"))
        assertEquals("教学通知", CampusOfficialService.classifyNoticeCategory("关于举办教学讲座的通知"))
    }

    @Test
    fun reminderPlannerHoistedTermStartAndTaskDueDateReuseMatchSemantics() {
        val course = CourseItem(
            id = "c1",
            name = "第2周课",
            dayOfWeek = 1,
            startSection = 1,
            endSection = 2,
            weeks = listOf(2)
        )
        val batch = planNextClassReminder(
            courses = listOf(course),
            semesterStartDate = "2026-08-31",
            totalWeeks = 2,
            campus = GdouCampus.HUGUANG,
            reminderMinutesBefore = 10,
            now = LocalDateTime.of(2026, 8, 25, 9, 0)
        )
        assertNotNull(batch)
        assertEquals(LocalDateTime.of(2026, 9, 7, 8, 0), batch!!.triggerAt)

        assertNull(
            planNextClassReminder(
                courses = listOf(course.copy(weeks = listOf(3))),
                semesterStartDate = "2026-08-31",
                totalWeeks = 2,
                campus = GdouCampus.HUGUANG,
                reminderMinutesBefore = 10,
                now = LocalDateTime.of(2026, 8, 31, 7, 0)
            )
        )

        val today = LocalDate.of(2026, 3, 5)
        val snap = AppDataSnapshot(
            settings = AppSettings(semesterStartDate = "2026-03-02", totalWeeks = 20),
            tasks = listOf(
                TodoTaskItem(id = "ok", title = "合法任务", dueDate = " 2026-03-05 "),
                TodoTaskItem(id = "bad", title = "坏日期任务", dueDate = "2026-02-30")
            )
        )
        val agendaIds = AgendaBuilder.buildAgenda(snap, today)[0].items.map { it.id }
        assertEquals(listOf("ok"), agendaIds)
        val briefing = buildDailyBriefing(snap, LocalDateTime.of(2026, 3, 5, 7, 0))
        assertTrue(briefing.body.contains("合法任务"))
        assertFalse(briefing.body.contains("坏日期任务"))
    }

    // ==================== K-01 / K-11 / B-16.1（源码 tripwire） & K-14 ====================

    @Test
    fun sourceTripwire_scheduleImageExporterFixesVisibilityRecycleAndOrphanUri() {
        // 源码 tripwire（非 Android 设备行为测试）：依赖 Bitmap/MediaStore/FileProvider，无 Robolectric。
        val codeOnly = readMainSource("java/io/github/rex25415/haiyu/schedule/data/ScheduleImageExporter.kt")
            .lines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        assertFalse("K-01：不得再用 queryIntentActivities 预检分享", codeOnly.contains("queryIntentActivities"))
        assertTrue("K-01：应捕获 ActivityNotFoundException", codeOnly.contains("ActivityNotFoundException"))
        assertTrue("K-11：Bitmap 应在 finally 中 recycle", codeOnly.contains("} finally {") && codeOnly.contains("if (!bitmap.isRecycled) bitmap.recycle()"))
        assertTrue("B-16.1：openOutputStream 为空须抛异常并清理", codeOnly.contains("resolver.openOutputStream(mediaUri)") && codeOnly.contains("throw IOException("))
        assertTrue("B-16.1：异常路径须 delete mediaUri", codeOnly.contains(".delete(mediaUri, null, null)"))
    }

    @Test
    fun crashLogUsesLastModifiedInsteadOfAsyncApply() {
        val textWithTime = formatCrashFeedbackText(
            raw = "synthetic trace",
            savedAtMs = Instant.parse("2026-12-25T02:30:00Z").toEpochMilli(),
            zoneId = ZoneId.of("Asia/Shanghai")
        )
        assertTrue(textWithTime.contains("（2026-12-25 10:30）"))
        assertTrue(textWithTime.endsWith("synthetic trace"))

        val textNoTime = formatCrashFeedbackText(raw = "synthetic trace", savedAtMs = 0L)
        assertTrue(textNoTime.startsWith("上次崩溃日志（仅本机保存"))
        assertTrue(textNoTime.endsWith("synthetic trace"))

        // 源码 tripwire：崩溃处理器中不得再调用 SharedPreferences.apply()
        val src = readMainSource("java/io/github/rex25415/haiyu/schedule/util/CrashLog.kt")
        val installStart = src.indexOf("fun install(")
        val installEnd = src.indexOf("fun readForFeedback(")
        val installBody = src.substring(installStart, installEnd)
        val installCodeLines = installBody.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        assertFalse("K-14：崩溃处理器不应异步 apply SharedPreferences", installCodeLines.contains(".apply()"))
        assertTrue("K-14：读取端应使用 file.lastModified()", src.contains("file.lastModified()"))
    }

    // ==================== P-09：AgendaBuilder.formatAgendaAsText ====================

    @Test
    fun formatAgendaAsTextCoversTodayMultiDayMixedItemsAndEmptyStates() {
        assertEquals("", AgendaBuilder.formatAgendaAsText(emptyList()))
        assertEquals("", AgendaBuilder.formatAgendaAsText(emptyList(), todayOnly = true))

        val today = LocalDate.of(2026, 3, 5)
        val emptyDays = AgendaBuilder.buildAgenda(AppDataSnapshot(), today)
        assertEquals("", AgendaBuilder.formatAgendaAsText(emptyDays, todayOnly = false))
        assertEquals("", AgendaBuilder.formatAgendaAsText(emptyDays, todayOnly = true))

        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1",
                    name = "数据结构",
                    teacher = "张老师",
                    location = "广学楼101",
                    dayOfWeek = 4,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1)
                )
            ),
            exams = listOf(
                ExamItem(
                    id = "e1",
                    courseName = "大学物理",
                    examTimeRaw = "2026-03-05(14:30-16:30)",
                    location = "广学楼201",
                    seatNumber = "12"
                )
            ),
            tasks = listOf(
                TodoTaskItem(id = "t1", title = "实验报告", courseName = "大学物理", dueDate = "2026-03-05"),
                TodoTaskItem(id = "t2", title = "下周作业", dueDate = "2026-03-08", dueTime = "23:59")
            ),
            settings = AppSettings(semesterStartDate = "2026-03-02", totalWeeks = 20)
        )
        val days = AgendaBuilder.buildAgenda(snapshot, today)

        val todayText = AgendaBuilder.formatAgendaAsText(days, todayOnly = true)
        assertTrue(todayText.startsWith("【海屿空间】今日议程\n今天（3月5日）"))
        assertTrue(todayText.contains("• [课程] 08:10-09:45 数据结构 @ 广学楼101（张老师）"))
        assertTrue(todayText.contains("• [考试] 14:30-16:30 大学物理 @ 广学楼201（12号座）"))
        assertTrue(todayText.contains("• [DDL] 全天 实验报告（大学物理）"))
        assertFalse("todayOnly 不应包含其他天", todayText.contains("下周作业"))

        val weekText = AgendaBuilder.formatAgendaAsText(days, todayOnly = false)
        assertTrue(weekText.startsWith("【海屿空间】近期议程\n今天（3月5日）"))
        assertTrue(weekText.contains("周日（3月8日）\n  • [DDL] 23:59 下周作业"))
        assertFalse("无安排日应自动跳过", weekText.contains("明天（3月6日）"))
        assertFalse("无安排日应自动跳过", weekText.contains("周六（3月7日）"))

        // todayOnly 且无“今天”标签时回退首日
        val customDay = listOf(
            AgendaDay(
                date = LocalDate.of(2026, 3, 9),
                label = "周一",
                items = listOf(
                    AgendaItem(
                        id = "x",
                        date = LocalDate.of(2026, 3, 9),
                        kind = AgendaKind.TASK,
                        title = "回退项",
                        timeText = "全天",
                        isAllDay = true
                    )
                )
            )
        )
        val fallbackText = AgendaBuilder.formatAgendaAsText(customDay, todayOnly = true)
        assertTrue(fallbackText.contains("周一（3月9日）"))
        assertTrue(fallbackText.contains("[DDL] 全天 回退项"))
    }
}
