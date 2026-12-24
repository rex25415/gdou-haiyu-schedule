package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AutoBackupEnvelope
import io.github.rex25415.haiyu.schedule.data.AutoBackupStore
import io.github.rex25415.haiyu.schedule.data.RepositoryBackupCoordinator
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.autoBackupContentHash
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executor

/**
 * 第 12 轮后端 AutoBackup 性能回归：全部使用合成课程与真实磁盘文件，断言生产计数与恢复链路。
 */
class Round12BackendPerfTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private class ManualExecutor : Executor {
        val tasks = mutableListOf<Runnable>()
        override fun execute(command: Runnable) {
            tasks.add(command)
        }
    }

    private object SilentLog : RepositoryLogSink {
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable) = Unit
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-r12-backend-perf").toFile()

    private fun snapshotWithCourse(name: String): AppDataSnapshot = AppDataSnapshot(
        courses = listOf(
            CourseItem(
                id = "c-$name",
                name = name,
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = listOf(1)
            )
        )
    )

    private fun writeEnvelopeFile(file: File, envelope: AutoBackupEnvelope) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(AutoBackupEnvelope.serializer(), envelope), Charsets.UTF_8)
    }

    @Test
    fun loadEnvelopeByIdReadsOneFileWithoutDirectoryScan() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val ids = (1..12).map { i ->
                store.save(snapshotWithCourse("直读合成课$i"), "第${i}次", nowMs = i * 1000L)!!.id
            }
            val readsBefore = store.envelopeReadCount
            val scansBefore = store.directoryScanCount
            val hashesBefore = store.contentHashComputeCount
            val targetId = ids[3]

            val loaded = store.loadEnvelope(targetId)

            assertNotNull(loaded)
            assertEquals("直读合成课4", loaded!!.snapshot.courses.single().name)
            assertEquals(targetId, loaded.id)
            assertEquals("按 ID 直读只应读目标一份信封", readsBefore + 1, store.envelopeReadCount)
            assertEquals("按 ID 直读不应枚举目录", scansBefore, store.directoryScanCount)
            assertEquals("新信封已有持久化哈希，不应重算", hashesBefore, store.contentHashComputeCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun directLegacyTargetStillGetsContentHash() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val snapshot = snapshotWithCourse("旧版直读目标合成课")
            writeEnvelopeFile(
                File(backupDir, "legacy-direct.json"),
                AutoBackupEnvelope(
                    id = "legacy-direct",
                    savedAtMs = 7_000L,
                    reason = "旧版自动快照",
                    snapshot = snapshot
                )
            )

            val loaded = store.loadEnvelope("legacy-direct")

            assertNotNull(loaded)
            assertEquals("旧版直读目标合成课", loaded!!.snapshot.courses.single().name)
            assertEquals(autoBackupContentHash(snapshot, json), loaded.contentHash)
            assertEquals(1, store.envelopeReadCount)
            assertEquals(0, store.directoryScanCount)
            assertEquals(1, store.contentHashComputeCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyCustomFilenameFallsBackToScanAndGetsTargetHash() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val snapshot = snapshotWithCourse("旧夹具自定义文件名合成课")
            writeEnvelopeFile(
                File(backupDir, "renamed-old-backup.json"),
                AutoBackupEnvelope(
                    id = "legacy-custom-id",
                    savedAtMs = 8_000L,
                    reason = "旧版自动快照",
                    snapshot = snapshot
                )
            )

            val loaded = store.loadEnvelope("legacy-custom-id")

            assertNotNull(loaded)
            assertEquals("旧夹具自定义文件名合成课", loaded!!.snapshot.courses.single().name)
            assertEquals(autoBackupContentHash(snapshot, json), loaded.contentHash)
            assertEquals("旧文件名需回退一次目录扫描", 1, store.directoryScanCount)
            assertEquals(1, store.envelopeReadCount)
            assertEquals("只为目标补哈希", 1, store.contentHashComputeCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mismatchedFilenameContentIsNeverTrustedButInternalIdRemainsReachable() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            writeEnvelopeFile(
                File(backupDir, "alias-id.json"),
                AutoBackupEnvelope(
                    id = "other-id",
                    savedAtMs = 9_000L,
                    reason = "内容与文件名不符合成快照",
                    snapshot = snapshotWithCourse("别名文件合成课")
                )
            )

            assertNull("文件名不能冒充内部 id", store.loadEnvelope("alias-id"))
            assertEquals("直读一次 + 回退全扫描一次", 2, store.envelopeReadCount)
            assertEquals(1, store.directoryScanCount)

            val byInternalId = store.loadEnvelope("other-id")
            assertNotNull("旧自定义文件名仍可按内部 id 扫描命中", byInternalId)
            assertEquals("别名文件合成课", byInternalId!!.snapshot.courses.single().name)
            assertTrue("目标哈希仍被补算", byInternalId.contentHash.isNotBlank())
            assertEquals(3, store.envelopeReadCount)
            assertEquals(2, store.directoryScanCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptGeneratedFileFallsBackToValidCustomNamedEnvelope() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            backupDir.mkdirs()
            File(backupDir, "legacy-recover.json").writeText("{not-json", Charsets.UTF_8)
            val snapshot = snapshotWithCourse("损坏直读回退合成课")
            writeEnvelopeFile(
                File(backupDir, "custom-copy.json"),
                AutoBackupEnvelope(
                    id = "legacy-recover",
                    savedAtMs = 11_000L,
                    reason = "自定义文件名有效副本",
                    snapshot = snapshot
                )
            )

            val loaded = store.loadEnvelope("legacy-recover")

            assertNotNull("损坏的直读文件应回退全扫描并找到有效副本", loaded)
            assertEquals("损坏直读回退合成课", loaded!!.snapshot.courses.single().name)
            assertEquals(autoBackupContentHash(snapshot, json), loaded.contentHash)
            assertEquals("直读损坏文件 1 次 + 回退扫描 2 份", 3, store.envelopeReadCount)
            assertEquals(1, store.directoryScanCount)
            assertEquals(1, store.contentHashComputeCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unsafeIdsAreRejectedWithoutAnyFileReadOrDirectoryScan() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            writeEnvelopeFile(
                File(backupDir, "legacy-safe.json"),
                AutoBackupEnvelope(
                    id = "legacy-safe",
                    savedAtMs = 10_000L,
                    reason = "安全校验合成快照",
                    snapshot = snapshotWithCourse("安全校验合成课")
                )
            )
            val readsBefore = store.envelopeReadCount
            val scansBefore = store.directoryScanCount

            val unsafeIds = listOf(
                "",
                "../legacy-safe",
                "..\\legacy-safe",
                "sub/legacy-safe",
                ".",
                "..",
                "legacy.safe",
                "legacy safe",
                "x".repeat(81)
            )
            unsafeIds.forEach { id ->
                assertNull("不安全 id 必须拒绝：[$id]", store.loadEnvelope(id))
            }

            assertEquals("不安全 id 不应读取任何信封", readsBefore, store.envelopeReadCount)
            assertEquals("不安全 id 不应枚举目录", scansBefore, store.directoryScanCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restoreAutoBackupReadsTargetOnceThenOneFullSaveScan() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val saved = (1..12).map { i ->
                store.saveWithList(
                    snapshot = snapshotWithCourse("恢复合成课$i"),
                    reason = "第${i}次",
                    nowMs = i * 1000L
                )!!.saved
            }
            val target = saved[1]
            var current = snapshotWithCourse("恢复前当前合成课")
            var persisted: AppDataSnapshot? = null
            val coordinator = RepositoryBackupCoordinator(
                filesDir = dir,
                stateLock = Any(),
                currentState = { current },
                persist = { persisted = it },
                resetTermSwitchSuppression = {},
                log = SilentLog,
                autoBackupStore = store,
                loadExecutor = ManualExecutor()
            )
            val readsBefore = store.envelopeReadCount
            val scansBefore = store.directoryScanCount

            val result = coordinator.restoreAutoBackup(target.id)

            assertTrue("恢复应成功：${result.exceptionOrNull()?.message}", result.isSuccess)
            assertEquals("恢复合成课2", persisted!!.courses.single().name)
            // 12 份时：直读目标 1 次 + 保存恢复前备份前的一次全目录扫描 12 次 = 13 次（基线实现为 24 次）。
            assertEquals("恢复总信封读取应为 13", readsBefore + 13, store.envelopeReadCount)
            assertEquals("恢复只应枚举目录一次", scansBefore + 1, store.directoryScanCount)
            assertEquals(12, backupDir.listFiles()!!.count { it.name.endsWith(".json") })
            assertNull("最旧未受保护快照应被淘汰", store.loadEnvelope(saved.first().id))
            assertNotNull("受保护的恢复目标必须保留", store.loadEnvelope(target.id))
            current = persisted!!
        } finally {
            dir.deleteRecursively()
        }
    }
}
