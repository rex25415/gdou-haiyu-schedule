package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AppBootLoader
import io.github.rex25415.haiyu.schedule.data.RepositoryJson
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.RepositoryStorage
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotEnvelope
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotStore
import io.github.rex25415.haiyu.schedule.data.StorageFsync
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files

/**
 * IR-02 启动加载边界（纯 JVM，临时目录）：
 * 主快照/旧 schema 迁移写回/`.tmp` 优先/损坏安全快照 best-effort 的契约在移到 IO 后保持不变。
 */
class AppBootLoaderTest {

    private class RecordingLog : RepositoryLogSink {
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()

        override fun warn(message: String, error: Throwable?) {
            warnings.add(message)
        }

        override fun error(message: String, error: Throwable) {
            errors.add(message)
        }
    }

    private class RecordingFsync(private val failWrite: Boolean = false) : StorageFsync {
        val events = mutableListOf<String>()

        override fun writeAndSync(file: File, bytes: ByteArray) {
            events.add("writeAndSync:${file.name}")
            if (failWrite) throw IOException("simulated staged write failure")
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
            }
        }

        override fun syncFile(file: File) {
            events.add("syncFile:${file.name}")
        }

        override fun syncDirectory(directory: File) {
            events.add("syncDirectory:${directory.name}")
        }
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-boot-loader-test").toFile()

    private fun course(id: String, name: String) = CourseItem(
        id = id,
        name = name,
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = listOf(1, 2)
    )

    private fun snapshot(
        name: String,
        settingsVersion: Int = SNAPSHOT_SETTINGS_VERSION,
        schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION,
        showNonCurrentWeekCourses: Boolean = false,
        dismissedScheduleTips: Boolean = true
    ): AppDataSnapshot = AppDataSnapshot(
        courses = listOf(course("c-$name", name)),
        settings = AppSettings(
            settingsVersion = settingsVersion,
            showNonCurrentWeekCourses = showNonCurrentWeekCourses,
            dismissedScheduleTips = dismissedScheduleTips
        ),
        schemaVersion = schemaVersion
    )

    private fun writeMain(dir: File, snapshot: AppDataSnapshot) {
        File(dir, AppBootLoader.DATA_FILE_NAME).writeText(
            RepositoryJson.storage.encodeToString(AppDataSnapshot.serializer(), snapshot),
            Charsets.UTF_8
        )
    }

    private fun safetyFile(dir: File): File = File(dir, AppBootLoader.SAFETY_FILE_NAME)

    @Test
    fun freshInstallReturnsDefaultSnapshotWithoutCreatingAnyFile() {
        val dir = tempDir()
        try {
            val log = RecordingLog()
            val payload = AppBootLoader.load(dir, log = log)
            assertTrue(payload.snapshot.courses.isEmpty())
            assertEquals(SNAPSHOT_SETTINGS_VERSION, payload.snapshot.settings.settingsVersion)
            assertEquals(SNAPSHOT_SCHEMA_VERSION, payload.snapshot.schemaVersion)
            assertNull(payload.safetyInfo)
            assertFalse(File(dir, AppBootLoader.DATA_FILE_NAME).exists())
            assertFalse(safetyFile(dir).exists())
            assertEquals(0L, payload.mainFileBytes)
            assertEquals(0L, payload.tmpFileBytes)
            assertTrue(log.warnings.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun existingMainAndSafetySnapshotAreBothLoadedWithoutDuplicateWrite() {
        val dir = tempDir()
        try {
            val snap = snapshot("海屿")
            val fsync = RecordingFsync()
            assertTrue(RepositoryStorage(dir, log = RecordingLog(), fsync = fsync).persistSnapshot(snap))
            val savedInfo = SafetySnapshotStore(safetyFile(dir), RepositoryJson.storage).save(snap, "清空本地学术数据", 123456789L)
            assertNotNull(savedInfo)

            val fsyncForLoad = RecordingFsync()
            val payload = AppBootLoader.load(dir, log = RecordingLog(), fsync = fsyncForLoad)

            assertEquals(snap, payload.snapshot)
            assertEquals(savedInfo, payload.safetyInfo)
            assertEquals("清空本地学术数据", payload.safetyInfo?.reason)
            assertTrue(payload.mainFileBytes > 0L)
            assertEquals(0L, payload.tmpFileBytes)
            // 已是当前版本：启动加载只读，不应有任何写盘/fsync。
            assertTrue(fsyncForLoad.events.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun completeNewerTmpIsPreferredOverOlderMainAndPromoted() {
        val dir = tempDir()
        try {
            val older = snapshot("旧主文件")
            val newer = snapshot("残留新tmp")
            assertTrue(RepositoryStorage(dir, log = RecordingLog()).persistSnapshot(older))
            val mainFile = File(dir, AppBootLoader.DATA_FILE_NAME)
            mainFile.setLastModified(1_000_000L)
            val tmpFile = File(dir, AppBootLoader.DATA_FILE_NAME + ".tmp")
            tmpFile.writeText(
                RepositoryJson.storage.encodeToString(AppDataSnapshot.serializer(), newer),
                Charsets.UTF_8
            )
            tmpFile.setLastModified(System.currentTimeMillis())

            val payload = AppBootLoader.load(dir, log = RecordingLog())

            assertEquals(newer, payload.snapshot)
            assertEquals("残留新tmp", payload.snapshot.courses.single().name)
            assertFalse(".tmp 应已提升为主文件", tmpFile.exists())
            assertEquals(newer, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacySchemaTriggersOneMigrationWriteBackAndReturnsMigratedSnapshot() {
        val dir = tempDir()
        try {
            val legacy = snapshot(
                "旧学期",
                settingsVersion = 3,
                schemaVersion = 1,
                showNonCurrentWeekCourses = true,
                dismissedScheduleTips = false
            )
            writeMain(dir, legacy)
            val fsync = RecordingFsync()
            val log = RecordingLog()

            val payload = AppBootLoader.load(dir, log = log, fsync = fsync)

            assertEquals(4, payload.snapshot.settings.settingsVersion)
            assertFalse(payload.snapshot.settings.showNonCurrentWeekCourses)
            assertTrue(payload.snapshot.settings.dismissedScheduleTips)
            // 迁移写回：先写 .tmp.new 并 fsync，再走原子替换，最后同步父目录（平台差异不锁死 rename/copy 路径）。
            assertEquals(
                listOf("writeAndSync:haiyu_schedule_v1.json.tmp.new"),
                fsync.events.filter { it.startsWith("writeAndSync:") }
            )
            assertTrue(fsync.events.any { it.startsWith("syncDirectory:") })
            assertTrue(log.warnings.isEmpty())

            // 写回后的主文件已是 v4：再次启动不再重复迁移写回（幂等）。
            val secondFsync = RecordingFsync()
            val second = AppBootLoader.load(dir, log = RecordingLog(), fsync = secondFsync)
            assertEquals(payload.snapshot, second.snapshot)
            assertTrue(secondFsync.events.none { it.startsWith("writeAndSync:") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun migrationWriteBackFailureStillReturnsMigratedInMemorySnapshot() {
        val dir = tempDir()
        try {
            writeMain(
                dir,
                snapshot(
                    "旧学期",
                    settingsVersion = 3,
                    schemaVersion = 1,
                    showNonCurrentWeekCourses = true,
                    dismissedScheduleTips = false
                )
            )
            val log = RecordingLog()
            val payload = AppBootLoader.load(dir, log = log, fsync = RecordingFsync(failWrite = true))

            assertEquals(4, payload.snapshot.settings.settingsVersion)
            assertFalse(payload.snapshot.settings.showNonCurrentWeekCourses)
            assertTrue(log.warnings.any { it.contains("迁移后的数据写盘失败") })
            // 磁盘仍是旧版本（写失败不损坏原文件），下次启动会再次幂等迁移。
            val onDisk = RepositoryJson.storage.decodeFromString(
                AppDataSnapshot.serializer(),
                File(dir, AppBootLoader.DATA_FILE_NAME).readText(Charsets.UTF_8)
            )
            assertEquals(3, onDisk.settings.settingsVersion)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptSafetySnapshotIsIgnoredAndMainStillLoads() {
        val dir = tempDir()
        try {
            val snap = snapshot("完好主快照")
            assertTrue(RepositoryStorage(dir, log = RecordingLog()).persistSnapshot(snap))
            safetyFile(dir).writeText("{broken-json", Charsets.UTF_8)

            val payload = AppBootLoader.load(dir, log = RecordingLog())

            assertEquals(snap, payload.snapshot)
            assertNull(payload.safetyInfo)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun safetyEnvelopeWithoutRecoverableContentYieldsNullSummary() {
        val dir = tempDir()
        try {
            val snap = snapshot("主快照")
            writeMain(dir, snap)
            val emptyEnvelope = SafetySnapshotEnvelope(
                savedAtMs = 1_700_000_000_000L,
                reason = "空壳",
                snapshot = AppDataSnapshot()
            )
            safetyFile(dir).writeText(
                RepositoryJson.storage.encodeToString(SafetySnapshotEnvelope.serializer(), emptyEnvelope),
                Charsets.UTF_8
            )

            val payload = AppBootLoader.load(dir, log = RecordingLog())

            assertEquals(snap, payload.snapshot)
            assertNull(payload.safetyInfo)
        } finally {
            dir.deleteRecursively()
        }
    }
}
