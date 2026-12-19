package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.RepositoryJson
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.RepositoryStorage
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.data.inferDefaultSemesterMonday
import io.github.rex25415.haiyu.schedule.data.inferDefaultTermLabel
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * 数据层拆分后的纯 JVM 回归：默认学期推断、初始快照、.tmp 提升/损坏隔离/迁移写回与失败日志。
 * 不实例化 AppRepository（Android Context），存储层的 Android 日志由 [RecordingLog] 替换。
 */
class RepositoryStorageTest {

    private class RecordingLog : RepositoryLogSink {
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()

        override fun warn(message: String, error: Throwable?) {
            warnings += message
        }

        override fun error(message: String, error: Throwable) {
            errors += message
        }
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-repo-storage-test").toFile()

    private fun withTempDir(block: (File) -> Unit) {
        val dir = tempDir()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun sampleSnapshot() = AppDataSnapshot(
        courses = listOf(
            CourseItem(
                id = "c1",
                name = "海洋科学导论",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = listOf(1, 2, 3)
            )
        ),
        settings = AppSettings(
            semesterStartDate = "2025-09-01",
            academicYearLabel = "2025-2026 第一学期",
            settingsVersion = SNAPSHOT_SETTINGS_VERSION
        ),
        schemaVersion = SNAPSHOT_SCHEMA_VERSION
    )

    @Test
    fun defaultSemesterInferenceCoversAllMonthBranches() {
        // 8 月及以后：当年 9 月 1 日所在周一
        assertEquals(LocalDate.of(2026, 8, 31), inferDefaultSemesterMonday(LocalDate.of(2026, 8, 15)))
        assertEquals(LocalDate.of(2026, 8, 31), inferDefaultSemesterMonday(LocalDate.of(2026, 9, 1)))
        // 1 月：上一年 9 月 1 日所在周一
        assertEquals(LocalDate.of(2025, 9, 1), inferDefaultSemesterMonday(LocalDate.of(2026, 1, 10)))
        // 2–7 月：当年 2 月 24 日所在周一
        assertEquals(LocalDate.of(2026, 2, 23), inferDefaultSemesterMonday(LocalDate.of(2026, 3, 10)))
        assertEquals(LocalDate.of(2026, 2, 23), inferDefaultSemesterMonday(LocalDate.of(2026, 7, 31)))
        assertEquals(LocalDate.of(2025, 9, 1), inferDefaultSemesterMonday(LocalDate.of(2025, 12, 31)))

        assertEquals("2026-2027 第一学期", inferDefaultTermLabel(LocalDate.of(2026, 8, 15)))
        assertEquals("2025-2026 第一学期", inferDefaultTermLabel(LocalDate.of(2026, 1, 10)))
        assertEquals("2025-2026 第一学期", inferDefaultTermLabel(LocalDate.of(2025, 12, 31)))
        assertEquals("2025-2026 第二学期", inferDefaultTermLabel(LocalDate.of(2026, 2, 10)))
        assertEquals("2025-2026 第二学期", inferDefaultTermLabel(LocalDate.of(2026, 7, 31)))
    }

    @Test
    fun freshSnapshotUsesInferredTermAndCurrentVersions() {
        val snapshot = createFreshSnapshot(LocalDate.of(2026, 8, 15))

        assertTrue(snapshot.courses.isEmpty())
        assertTrue(snapshot.grades.isEmpty())
        assertTrue(snapshot.exams.isEmpty())
        assertTrue(snapshot.tasks.isEmpty())
        assertEquals("2026-08-31", snapshot.settings.semesterStartDate)
        assertEquals("2026-2027 第一学期", snapshot.settings.academicYearLabel)
        assertTrue(snapshot.settings.showWeekend)
        assertEquals(SNAPSHOT_SETTINGS_VERSION, snapshot.settings.settingsVersion)
        assertEquals(SNAPSHOT_SCHEMA_VERSION, snapshot.schemaVersion)
    }

    @Test
    fun freshInstallReturnsDefaultsWithoutWritingFiles() = withTempDir { dir ->
        val loaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()

        assertEquals(SNAPSHOT_SETTINGS_VERSION, loaded.settings.settingsVersion)
        assertEquals(SNAPSHOT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(loaded.courses.isEmpty())
        assertTrue(loaded.grades.isEmpty())
        assertTrue(loaded.exams.isEmpty())
        assertTrue(loaded.tasks.isEmpty())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun persistThenReloadRoundTripsAndKeepsOriginalFileName() = withTempDir { dir ->
        val snapshot = sampleSnapshot()
        assertTrue(RepositoryStorage(dir, log = RecordingLog()).persistSnapshot(snapshot))

        val mainFile = File(dir, "haiyu_schedule_v1.json")
        assertTrue(mainFile.isFile)
        assertTrue(mainFile.length() > 0L)
        assertFalse(File(dir, "haiyu_schedule_v1.json.tmp").exists())
        assertFalse(File(dir, "haiyu_schedule_v1.json.tmp.new").exists())

        val reloaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()
        assertEquals(snapshot, reloaded)
    }

    @Test
    fun corruptMainFileIsQuarantinedAndFreshStateReturned() = withTempDir { dir ->
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        mainFile.writeText("{ definitely not valid json", Charsets.UTF_8)
        val log = RecordingLog()

        val loaded = RepositoryStorage(dir, log = log).loadInitialSnapshot()

        assertEquals(SNAPSHOT_SETTINGS_VERSION, loaded.settings.settingsVersion)
        assertEquals(SNAPSHOT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(loaded.courses.isEmpty())
        assertFalse(mainFile.exists())
        val quarantined = File(dir, "haiyu_schedule_v1.json.corrupt")
        assertTrue(quarantined.isFile)
        assertEquals("{ definitely not valid json", quarantined.readText(Charsets.UTF_8))
        assertTrue(log.warnings.any { it.contains("读取本地快照失败: haiyu_schedule_v1.json") })
        assertTrue(log.warnings.any { it.contains("已将无法解析的 haiyu_schedule_v1.json 隔离为 haiyu_schedule_v1.json.corrupt") })
    }

    @Test
    fun validMainSurvivesAndCorruptTmpIsQuarantined() = withTempDir { dir ->
        val snapshot = sampleSnapshot()
        assertTrue(RepositoryStorage(dir, log = RecordingLog()).persistSnapshot(snapshot))
        val tmpFile = File(dir, "haiyu_schedule_v1.json.tmp")
        tmpFile.writeText("half-written garbage", Charsets.UTF_8)

        val loaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()

        assertEquals(snapshot, loaded)
        assertTrue(File(dir, "haiyu_schedule_v1.json").isFile)
        assertFalse(tmpFile.exists())
        assertTrue(File(dir, "haiyu_schedule_v1.json.tmp.corrupt").isFile)
    }

    @Test
    fun newerValidTmpIsPromotedOverValidMain() = withTempDir { dir ->
        val newer = sampleSnapshot().copy(
            settings = sampleSnapshot().settings.copy(academicYearLabel = "2026-2027 第一学期")
        )
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        mainFile.writeText(RepositoryJson.storage.encodeToString(sampleSnapshot()), Charsets.UTF_8)
        assertTrue(mainFile.setLastModified(1_000_000L))
        val tmpFile = File(dir, "haiyu_schedule_v1.json.tmp")
        tmpFile.writeText(RepositoryJson.storage.encodeToString(newer), Charsets.UTF_8)
        assertTrue(tmpFile.setLastModified(2_000_000L))

        val loaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()

        assertEquals(newer, loaded)
        assertFalse(tmpFile.exists())
        assertFalse(File(dir, "haiyu_schedule_v1.json.corrupt").exists())
        assertEquals(newer, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }

    @Test
    fun recoverableTmpTakesOverWhenMainIsCorrupt() = withTempDir { dir ->
        val pending = sampleSnapshot()
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        mainFile.writeText("corrupt main", Charsets.UTF_8)
        File(dir, "haiyu_schedule_v1.json.tmp")
            .writeText(RepositoryJson.storage.encodeToString(pending), Charsets.UTF_8)

        val loaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()

        assertEquals(pending, loaded)
        assertEquals(pending, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
        assertFalse(File(dir, "haiyu_schedule_v1.json.tmp").exists())
        val quarantined = File(dir, "haiyu_schedule_v1.json.corrupt")
        assertTrue(quarantined.isFile)
        assertEquals("corrupt main", quarantined.readText(Charsets.UTF_8))
    }

    @Test
    fun bothCorruptFilesAreQuarantinedBeforeFallingBackToFreshState() = withTempDir { dir ->
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        mainFile.writeText("corrupt main", Charsets.UTF_8)
        val tmpFile = File(dir, "haiyu_schedule_v1.json.tmp")
        tmpFile.writeText("corrupt tmp", Charsets.UTF_8)

        val loaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()

        assertEquals(SNAPSHOT_SETTINGS_VERSION, loaded.settings.settingsVersion)
        assertFalse(mainFile.exists())
        assertFalse(tmpFile.exists())
        assertEquals("corrupt main", File(dir, "haiyu_schedule_v1.json.corrupt").readText(Charsets.UTF_8))
        assertEquals("corrupt tmp", File(dir, "haiyu_schedule_v1.json.tmp.corrupt").readText(Charsets.UTF_8))
    }

    @Test
    fun legacySnapshotIsMigratedAndWrittenBackOnLoad() = withTempDir { dir ->
        val legacy = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1",
                    name = "高等数学A",
                    dayOfWeek = 2,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2)
                )
            ),
            settings = AppSettings(
                semesterStartDate = "2026-08-31",
                showWeekend = false,
                // v1 旧的 showWeekend=false 在迁移时按历史语义恢复为 true
                settingsVersion = 1
            ),
            schemaVersion = 0
        )
        val mainFile = File(dir, "haiyu_schedule_v1.json")
        mainFile.writeText(RepositoryJson.storage.encodeToString(legacy), Charsets.UTF_8)

        val loaded = RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot()

        assertEquals(SNAPSHOT_SETTINGS_VERSION, loaded.settings.settingsVersion)
        // v3→v4 Quiet Week：旧数据默认只看本周、旧引导条退场；v1 的 showWeekend 迁移仍生效。
        assertFalse(loaded.settings.showNonCurrentWeekCourses)
        assertTrue(loaded.settings.dismissedScheduleTips)
        assertEquals(1, loaded.schemaVersion)
        assertTrue(loaded.settings.showWeekend)
        assertEquals(legacy.courses, loaded.courses)
        // 迁移结果已写回主文件：下一次加载直接得到 schema=1/settings=4 的同一份数据
        val persisted = RepositoryJson.storage.decodeFromString(
            AppDataSnapshot.serializer(),
            mainFile.readText(Charsets.UTF_8)
        )
        assertEquals(1, persisted.schemaVersion)
        assertEquals(SNAPSHOT_SETTINGS_VERSION, persisted.settings.settingsVersion)
        assertFalse(persisted.settings.showNonCurrentWeekCourses)
        assertTrue(persisted.settings.dismissedScheduleTips)
        assertTrue(persisted.settings.showWeekend)
        assertEquals(loaded, RepositoryStorage(dir, log = RecordingLog()).loadInitialSnapshot())
    }

    @Test
    fun unwritableDirectoryFailsPersistWithOriginalLogAndNoMainFile() = withTempDir { dir ->
        val blocked = File(dir, "blocked-dir")
        blocked.writeText("not a directory", Charsets.UTF_8)
        val log = RecordingLog()

        assertFalse(RepositoryStorage(blocked, log = log).persistSnapshot(sampleSnapshot()))
        assertEquals(listOf("写入本地数据失败"), log.errors)
        assertFalse(File(blocked, "haiyu_schedule_v1.json").exists())
    }
}
