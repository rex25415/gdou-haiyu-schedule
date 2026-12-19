package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.RepositoryJson
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.RepositoryStorage
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.StorageFsync
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files

/**
 * 落盘持久性（F4）纯 JVM 回归：通过可注入 [StorageFsync] 观察同步顺序、故障与降级，
 * 不依赖真实 fsync 的可观测性；同时验证默认实现（真实 FileOutputStream + fd.sync）下内容完整、可回读。
 */
class RepositoryStorageDurabilityTest {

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

    private class RecordingFsync(
        private val failWrite: Boolean = false,
        private val failWriteAfterWriting: Boolean = false,
        private val failDirectory: Boolean = false,
        private val onDirectorySync: ((File) -> Unit)? = null
    ) : StorageFsync {
        val events = mutableListOf<String>()

        override fun writeAndSync(file: File, bytes: ByteArray) {
            events.add("writeAndSync:${file.name}")
            if (failWrite) throw IOException("simulated staged write failure")
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
            }
            if (failWriteAfterWriting) throw IOException("simulated fd.sync failure")
        }

        override fun syncFile(file: File) {
            events.add("syncFile:${file.name}")
        }

        override fun syncDirectory(directory: File) {
            events.add("syncDirectory:${directory.name}")
            onDirectorySync?.invoke(directory)
            if (failDirectory) throw IOException("simulated directory fsync failure")
        }
    }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("haiyu-repo-durability-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun sampleSnapshot(termLabel: String = "2025-2026 第一学期") = AppDataSnapshot(
        courses = listOf(
            CourseItem(
                id = "c1",
                name = "海洋科学导论",
                teacher = "张老师",
                location = "钟海楼0203",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = listOf(1, 2, 3, 4, 5)
            )
        ),
        settings = AppSettings(
            semesterStartDate = "2025-09-01",
            academicYearLabel = termLabel,
            settingsVersion = SNAPSHOT_SETTINGS_VERSION
        ),
        schemaVersion = SNAPSHOT_SCHEMA_VERSION
    )

    @Test
    fun persistSyncsStagedFileThenParentDirectoryAfterMainReplacement() = withTempDir { dir ->
        val snapshot = sampleSnapshot()
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        val tmpFile = File(dir, "haiyu_schedule_v1.json.tmp")
        val stagedFile = File(dir, "haiyu_schedule_v1.json.tmp.new")
        var mainTextAtDirSync: String? = null
        var tmpExistsAtDirSync = true
        var stagedExistsAtDirSync = true
        val fsync = RecordingFsync(
            onDirectorySync = {
                mainTextAtDirSync = if (mainFile.isFile) mainFile.readText(Charsets.UTF_8) else null
                tmpExistsAtDirSync = tmpFile.exists()
                stagedExistsAtDirSync = stagedFile.exists()
            }
        )
        val log = RecordingLog()

        assertTrue(RepositoryStorage(dir, log = log, fsync = fsync).persistSnapshot(snapshot))

        // 顺序：先写并同步 .tmp.new（fd.sync），最后才在替换主文件成功后同步父目录。
        assertEquals(
            listOf("writeAndSync:${stagedFile.name}", "syncDirectory:${dir.name}"),
            fsync.events
        )
        // 目录 fsync 发生时主文件已经是完整新内容，.tmp / .tmp.new 均已清理。
        assertEquals(
            snapshot,
            RepositoryJson.storage.decodeFromString(AppDataSnapshot.serializer(), mainTextAtDirSync ?: "")
        )
        assertFalse(tmpExistsAtDirSync)
        assertFalse(stagedExistsAtDirSync)
        assertEquals(emptyList<String>(), log.errors)
        assertEquals(snapshot, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }

    @Test
    fun persistedUtf8ContentIsCompleteAndReloadableWithDefaultFsync() = withTempDir { dir ->
        val snapshot = sampleSnapshot().copy(
            courses = listOf(
                CourseItem(
                    id = "c1",
                    name = "海洋科学导论 🌊",
                    teacher = "张老师",
                    location = "钟海楼 0203",
                    dayOfWeek = 1,
                    startSection = 1,
                    endSection = 2,
                    weeks = (1..16).toList(),
                    note = "多字节内容：éüñ ✓ · 第5周临时调课"
                )
            )
        )
        val log = RecordingLog()
        val storage = RepositoryStorage(dir, log = log)

        assertTrue(storage.persistSnapshot(snapshot))

        val mainFile = File(dir, "haiyu_schedule_v1.json")
        val expectedJson = RepositoryJson.storage.encodeToString(snapshot)
        assertEquals(expectedJson, mainFile.readText(Charsets.UTF_8))
        assertEquals(expectedJson.toByteArray(Charsets.UTF_8).size.toLong(), mainFile.length())
        assertEquals(snapshot, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
        assertTrue(log.errors.isEmpty())
        // Windows JVM 等不支持目录 fsync 的环境只允许留下降级 warning，不能影响成功返回值/内容。
        assertTrue(log.warnings.all { it.contains("同步数据目录失败") })
    }

    @Test
    fun secondPersistReplacesMainWithNewSnapshotAndLeavesNoTemporaryFiles() = withTempDir { dir ->
        val first = sampleSnapshot("first")
        val second = sampleSnapshot("second")
        val storage = RepositoryStorage(dir, log = RecordingLog())

        assertTrue(storage.persistSnapshot(first))
        assertTrue(storage.persistSnapshot(second))

        val mainFile = File(dir, "haiyu_schedule_v1.json")
        assertEquals(RepositoryJson.storage.encodeToString(second), mainFile.readText(Charsets.UTF_8))
        assertFalse(File(dir, "haiyu_schedule_v1.json.tmp").exists())
        assertFalse(File(dir, "haiyu_schedule_v1.json.tmp.new").exists())
        assertEquals(second, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }

    @Test
    fun failedStagedWriteKeepsPreviousMainAndPendingTmpAndLogsOriginalError() = withTempDir { dir ->
        val first = sampleSnapshot("first")
        val pendingTmp = sampleSnapshot("pending-tmp")
        val next = sampleSnapshot("next")
        assertTrue(RepositoryStorage(dir, log = RecordingLog()).persistSnapshot(first))

        val mainFile = File(dir, "haiyu_schedule_v1.json")
        val tmpFile = File(dir, "haiyu_schedule_v1.json.tmp")
        val stagedFile = File(dir, "haiyu_schedule_v1.json.tmp.new")
        val mainBefore = mainFile.readText(Charsets.UTF_8)
        val pendingText = RepositoryJson.storage.encodeToString(pendingTmp)
        tmpFile.writeText(pendingText, Charsets.UTF_8)

        val failingFsync = RecordingFsync(failWrite = true)
        val log = RecordingLog()
        assertFalse(RepositoryStorage(dir, log = log, fsync = failingFsync).persistSnapshot(next))

        // 写暂存文件就失败：不触碰旧主文件与既有完整 .tmp，只清理本次暂存文件，也不做目录 fsync。
        assertEquals(listOf("writeAndSync:${stagedFile.name}"), failingFsync.events)
        assertEquals(mainBefore, mainFile.readText(Charsets.UTF_8))
        assertEquals(pendingText, tmpFile.readText(Charsets.UTF_8))
        assertFalse(stagedFile.exists())
        assertEquals(listOf("写入本地数据失败"), log.errors)
        assertTrue(log.warnings.isEmpty())
        // 旧主文件与既有 .tmp 都仍可正常加载（.tmp 更新，优先恢复）。
        assertEquals(pendingTmp, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }

    @Test
    fun fdSyncFailureAfterStagedWriteIsReportedAsFailureAndCleansStagedFile() = withTempDir { dir ->
        val first = sampleSnapshot("first")
        val next = sampleSnapshot("next")
        assertTrue(RepositoryStorage(dir, log = RecordingLog()).persistSnapshot(first))
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        val stagedFile = File(dir, "haiyu_schedule_v1.json.tmp.new")
        val mainBefore = mainFile.readText(Charsets.UTF_8)
        val log = RecordingLog()
        val failingFsync = RecordingFsync(failWriteAfterWriting = true)

        assertFalse(RepositoryStorage(dir, log = log, fsync = failingFsync).persistSnapshot(next))

        assertEquals(listOf("writeAndSync:${stagedFile.name}"), failingFsync.events)
        assertEquals(mainBefore, mainFile.readText(Charsets.UTF_8))
        assertFalse(stagedFile.exists())
        assertFalse(File(dir, "haiyu_schedule_v1.json.tmp").exists())
        assertEquals(listOf("写入本地数据失败"), log.errors)
        assertEquals(first, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }

    @Test
    fun directorySyncFailureDoesNotFailSuccessfulPersist() = withTempDir { dir ->
        val snapshot = sampleSnapshot()
        val fsync = RecordingFsync(failDirectory = true)
        val log = RecordingLog()

        assertTrue(RepositoryStorage(dir, log = log, fsync = fsync).persistSnapshot(snapshot))

        assertEquals(
            listOf("writeAndSync:haiyu_schedule_v1.json.tmp.new", "syncDirectory:${dir.name}"),
            fsync.events
        )
        assertTrue(File(dir, "haiyu_schedule_v1.json").isFile)
        assertEquals(emptyList<String>(), log.errors)
        assertTrue(log.warnings.any { it.contains("同步数据目录失败") })
        assertEquals(snapshot, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }
}
