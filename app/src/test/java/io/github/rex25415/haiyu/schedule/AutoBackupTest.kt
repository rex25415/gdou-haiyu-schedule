package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_MAX_COUNT
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_BEFORE_RESTORE
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_DAILY
import io.github.rex25415.haiyu.schedule.data.AUTO_BACKUP_REASON_LEGACY
import io.github.rex25415.haiyu.schedule.data.AutoBackupEnvelope
import io.github.rex25415.haiyu.schedule.data.AutoBackupInfo
import io.github.rex25415.haiyu.schedule.data.AutoBackupStore
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotEnvelope
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.autoBackupLocalDayKey
import io.github.rex25415.haiyu.schedule.data.autoBackupContentHash
import io.github.rex25415.haiyu.schedule.data.buildAutoBackupDiff
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.data.sameAutoBackupLocalDay
import io.github.rex25415.haiyu.schedule.data.selectAutoBackupIdsToKeep
import io.github.rex25415.haiyu.schedule.data.shouldCreateDailyAutoBackup
import io.github.rex25415.haiyu.schedule.data.shouldCheckDailyBackupOnResume
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId

/**
 * 数据时光机（多版本自动快照）纯文件存储 / 每日备份去重 / 差异预览测试。
 * 所有课名、成绩、考试均为合成数据，不使用真实个人课表。
 */
class AutoBackupTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun tempDir(): File = Files.createTempDirectory("haiyu-auto-backup-test").toFile()

    private fun course(
        id: String,
        name: String,
        location: String = "",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = listOf(1, 2),
        isManual: Boolean = false
    ) = CourseItem(
        id = id,
        name = name,
        location = location,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks,
        isManual = isManual
    )

    private fun snapshotWithCourse(name: String): AppDataSnapshot =
        AppDataSnapshot(courses = listOf(course(id = "c-$name", name = name)))

    private fun writeLegacyEnvelope(
        backupDir: File,
        fileName: String,
        id: String,
        savedAtMs: Long,
        snapshot: AppDataSnapshot
    ) {
        backupDir.mkdirs()
        val envelope = AutoBackupEnvelope(
            id = id,
            savedAtMs = savedAtMs,
            reason = "旧版自动快照",
            snapshot = snapshot
        )
        File(backupDir, fileName).writeText(
            json.encodeToString(AutoBackupEnvelope.serializer(), envelope),
            Charsets.UTF_8
        )
    }

    private fun epochAt(date: LocalDate, hour: Int): Long =
        date.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun info(
        id: String,
        savedAtMs: Long,
        reason: String = "",
        hash: String = ""
    ): AutoBackupInfo = AutoBackupInfo(
        id = id,
        savedAtMs = savedAtMs,
        reason = reason,
        summary = AppDataSnapshot().backupContentSummary(),
        contentHash = hash
    )

    @Test
    fun saveListNewestFirstPrunesToLimitAndKeepsEnvelopesReadable() {
        val dir = tempDir()
        try {
            val store = AutoBackupStore(File(dir, "auto_backups"), json)
            val savedIds = (1..14).map { i ->
                val saved = store.save(snapshotWithCourse("合成课程$i"), "第${i}次", nowMs = i * 1000L)
                assertNotNull(saved)
                saved!!.id
            }
            val list = store.listInfo()
            assertEquals(AUTO_BACKUP_MAX_COUNT, list.size)
            assertEquals(12, list.size)
            // 倒序：最新在前，最旧的 1、2 被淘汰
            assertEquals(14000L, list.first().savedAtMs)
            assertEquals(3000L, list.last().savedAtMs)
            assertTrue(list.zipWithNext().all { (a, b) -> a.savedAtMs >= b.savedAtMs })
            // 最旧两份被淘汰后无法再加载；第 3 新的仍可加载
            assertNull(store.loadEnvelope(savedIds[0]))
            assertNull(store.loadEnvelope(savedIds[1]))
            assertNotNull(store.loadEnvelope(savedIds[2]))
            val allFiles = File(dir, "auto_backups").listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
            assertEquals(12, allFiles.size)
            assertEquals("合成课程14", store.loadEnvelope(list.first().id)?.snapshot?.courses?.single()?.name)
            assertEquals("第14次", list.first().reason)
            assertEquals(1, list.first().summary.courseCount)
            assertTrue(list.first().summaryText.contains("课表 1 条"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sameContentAsLatestIsDeduplicatedButOlderContentCanBeSavedAgain() {
        val dir = tempDir()
        try {
            val store = AutoBackupStore(File(dir, "auto_backups"), json)
            val a = snapshotWithCourse("合成课程A")
            val b = snapshotWithCourse("合成课程B")
            val first = store.save(a, "第一次", nowMs = 1000L)
            assertNotNull(first)
            val dup = store.save(a, "第二次同内容", nowMs = 2000L)
            assertEquals(first!!.id, dup!!.id)
            assertEquals(1000L, dup.savedAtMs)
            assertEquals(1, store.listInfo().size)

            val savedB = store.save(b, "B", nowMs = 3000L)
            assertEquals(2, store.listInfo().size)
            // A 不再是最新一份，后续再存 A 会新建一份（只与最新比）
            val savedAgain = store.save(a, "A 再次", nowMs = 4000L)
            assertNotEquals(first.id, savedAgain!!.id)
            assertEquals(3, store.listInfo().size)
            assertEquals("A 再次", store.listInfo().first().reason)
            assertNotNull(savedB)

            // 非法入参不保存
            assertNull(store.save(AppDataSnapshot(), "空", 5000L))
            assertNull(store.save(a, "时间非法", 0L))
            assertEquals(3, store.listInfo().size)
            // 强制关闭去重（恢复前备份 helper）对最新同内容也会新建
            val forced = store.saveBeforeRestore(a, nowMs = 6000L)
            assertNotNull(forced)
            assertEquals(AUTO_BACKUP_REASON_BEFORE_RESTORE, forced!!.reason)
            assertEquals(6000L, forced.savedAtMs)
            assertEquals(4, store.listInfo().size)
            assertEquals(forced.id, store.listInfo().first().id)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptTempAndEmptyFilesAreSkippedWithoutAffectingValidOnes() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val valid = store.save(snapshotWithCourse("好快照"), "正常", nowMs = 1000L)!!
            backupDir.mkdirs()
            File(backupDir, "broken.json").writeText("{not-json", Charsets.UTF_8)
            File(backupDir, "empty.json").writeText("", Charsets.UTF_8)
            File(backupDir, "pending.json.tmp").writeText("{partial", Charsets.UTF_8)
            // 合法 JSON 但没有 id/不可恢复内容也不算有效快照
            File(backupDir, "noid.json").writeText(
                json.encodeToString(AutoBackupEnvelope.serializer(), AutoBackupEnvelope(savedAtMs = 100L, snapshot = AppDataSnapshot())),
                Charsets.UTF_8
            )

            val list = store.listInfo()
            assertEquals(1, list.size)
            assertEquals(valid.id, list.single().id)
            assertNull(store.loadEnvelope("broken"))
            assertNull(store.loadEnvelope(""))
            assertEquals("好快照", store.loadEnvelope(valid.id)!!.snapshot.courses.single().name)
            assertTrue(store.delete(valid.id))
            assertFalse(store.delete(valid.id))
            assertTrue(store.listInfo().isEmpty())
            assertTrue(File(backupDir, "broken.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun savedSnapshotRoundTripsAllFieldsAndSummary() {
        val dir = tempDir()
        try {
            val store = AutoBackupStore(File(dir, "auto_backups"), json)
            val snapshot = AppDataSnapshot(
                courses = listOf(course("c1", "合成海洋学", location = "合成楼101", weeks = listOf(1, 2, 3))),
                practiceCourses = listOf(PracticeCourseItem(id = "p1", name = "合成实践", weeksText = "第17周")),
                grades = listOf(
                    GradeItem(
                        id = "g1", academicYear = "2025-2026", semester = "第一学期", courseName = "合成海洋学",
                        score = "88", gradePoint = 3.6, credit = 3.0, userMemo = "合成备注"
                    )
                ),
                levelExams = listOf(LevelExamItem(id = "l1", examName = "合成等级考", score = "500")),
                exams = listOf(
                    ExamItem(
                        id = "e1", courseName = "合成海洋学", examTimeRaw = "2026-01-08(09:00-11:00)",
                        location = "合成楼101", seatNumber = "12"
                    )
                ),
                tasks = listOf(TodoTaskItem(id = "t1", title = "合成作业")),
                settings = AppSettings(
                    settingsVersion = 3,
                    academicYearLabel = "2025-2026 第一学期",
                    appLockEnabled = true,
                    appLockGraceMinutes = 5,
                    dailyBriefingMinuteOfDay = 450
                ),
                archivedTimetables = listOf(
                    ArchivedTimetable(
                        id = "a1", academicYearLabel = "2024-2025 第二学期", savedAtMs = 900L,
                        courses = listOf(course("old", "合成旧课"))
                    )
                ),
                schemaVersion = 1
            )
            val saved = store.save(snapshot, "测试往返", nowMs = 123456L)!!
            assertEquals("测试往返", saved.reason)
            assertEquals(1, saved.summary.courseCount)
            assertEquals(1, saved.summary.practiceCourseCount)
            assertEquals(1, saved.summary.gradeCount)
            assertEquals(1, saved.summary.levelExamCount)
            assertEquals(1, saved.summary.examCount)
            assertEquals(1, saved.summary.taskCount)
            assertEquals(1, saved.summary.archivedTimetableCount)
            assertEquals(snapshot.backupContentSummary(), saved.summary)
            assertTrue(saved.summaryText.contains("历史课表 1 个学期"))

            val loaded = store.loadEnvelope(saved.id)
            assertNotNull(loaded)
            assertEquals(snapshot, loaded!!.snapshot)
            assertEquals(1, loaded.schemaVersion)
            assertEquals("测试往返", loaded.reason)
            assertEquals(123456L, loaded.savedAtMs)
            assertEquals(store.contentHashOf(snapshot), loaded.contentHash)
            // 手动构造的旧 envelope（没有 contentHash）读取时也能补出 hash
            val files = File(dir, "auto_backups").listFiles()!!.filter { it.name.endsWith(".json") }
            assertEquals(1, files.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacySingleSlotIsMigratedOnceAsOldAutoBackup() {
        val dir = tempDir()
        try {
            val legacyFile = File(dir, "haiyu_safety_snapshot.json")
            val legacySnapshot = AppDataSnapshot(
                courses = listOf(course("legacy-c", "合成旧版课程")),
                settings = AppSettings(settingsVersion = 3, academicYearLabel = "2024-2025 第二学期")
            )
            legacyFile.writeText(
                json.encodeToString(
                    SafetySnapshotEnvelope.serializer(),
                    SafetySnapshotEnvelope(savedAtMs = 111L, reason = "加载示例课表", snapshot = legacySnapshot)
                ),
                Charsets.UTF_8
            )
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json, legacySafetySnapshotFile = legacyFile)

            val migrated = store.migrateLegacySafetySnapshotIfNeeded(nowMs = 5000L)
            assertNotNull(migrated)
            assertEquals(AUTO_BACKUP_REASON_LEGACY, migrated!!.reason)
            assertEquals(5000L, migrated.savedAtMs)
            val list = store.listInfo()
            assertEquals(1, list.size)
            assertEquals(AUTO_BACKUP_REASON_LEGACY, list.single().reason)
            assertEquals(legacySnapshot, store.loadEnvelope(list.single().id)!!.snapshot)
            // 旧单槽文件保留，不删
            assertTrue(legacyFile.exists())
            // 幂等：新目录已有内容后不再迁移
            assertNull(store.migrateLegacySafetySnapshotIfNeeded(nowMs = 6000L))
            assertEquals(1, store.listInfo().size)
            // 用户主动删除这份迁移来的快照后，旧单槽不会在下次启动时“复活”
            assertTrue(store.delete(migrated.id))
            assertNull(store.migrateLegacySafetySnapshotIfNeeded(nowMs = 6500L))
            assertTrue(store.listInfo().isEmpty())

            // 新目录已有内容时不迁移旧文件（即使旧文件合法）
            val backupDir2 = File(dir, "auto_backups_2")
            val store2 = AutoBackupStore(backupDir2, json, legacySafetySnapshotFile = legacyFile)
            assertNotNull(store2.save(snapshotWithCourse("新快照"), "已有", 7000L))
            assertNull(store2.migrateLegacySafetySnapshotIfNeeded(nowMs = 8000L))
            assertEquals(1, store2.listInfo().size)
            assertEquals("已有", store2.listInfo().single().reason)

            // 损坏的旧文件不迁移
            val corruptLegacy = File(dir, "corrupt_legacy.json").apply { writeText("{bad", Charsets.UTF_8) }
            val store3 = AutoBackupStore(File(dir, "auto_backups_3"), json, legacySafetySnapshotFile = corruptLegacy)
            assertNull(store3.migrateLegacySafetySnapshotIfNeeded(nowMs = 9000L))
            assertTrue(store3.listInfo().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneHonorsCustomMaxCountAndIgnoresCorruptFiles() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            for (i in 1..5) {
                store.save(snapshotWithCourse("课$i"), "第${i}次", nowMs = i * 1000L)
            }
            File(backupDir, "corrupt.json").writeText("{bad", Charsets.UTF_8)
            val removed = store.prune(maxCount = 2)
            assertEquals(3, removed)
            val list = store.listInfo()
            assertEquals(2, list.size)
            assertEquals(5000L, list[0].savedAtMs)
            assertEquals(4000L, list[1].savedAtMs)
            assertTrue(File(backupDir, "corrupt.json").exists())
            assertEquals(0, store.prune(maxCount = 5))
            assertEquals(2, store.prune(maxCount = 0))
            assertTrue(store.listInfo().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dailyAutoBackupDedupeRulesArePureAndTestable() {
        val zone = ZoneId.systemDefault()
        val day1 = LocalDate.of(2026, 3, 10)
        val day2 = day1.plusDays(1)
        val day1Morning = epochAt(day1, 8)
        val day1Evening = epochAt(day1, 20)
        val day2Morning = epochAt(day2, 8)

        // 没有任何快照 → 需要每日备份
        assertTrue(shouldCreateDailyAutoBackup(emptyList(), day1Morning, "hash-a"))
        // 今天已有每日备份 → 同日不再写（即使内容不同）
        val dailyToday = listOf(info("d1", day1Morning, AUTO_BACKUP_REASON_DAILY, "hash-a"))
        assertFalse(shouldCreateDailyAutoBackup(dailyToday, day1Evening, "hash-b"))
        // 昨天的每日备份 + 内容变了 → 今天应写新每日备份
        assertTrue(shouldCreateDailyAutoBackup(dailyToday, day2Morning, "hash-b"))
        // 昨天的每日备份 + 最新内容与当前完全相同 → 去重不写
        assertFalse(shouldCreateDailyAutoBackup(dailyToday, day2Morning, "hash-a"))
        // 最新是今天的手动/操作前快照且内容不同，但今天还没有每日备份 → 仍应补每日备份
        val manualToday = listOf(info("m1", day1Morning, "手动立即备份", "hash-x"))
        assertTrue(shouldCreateDailyAutoBackup(manualToday, day1Evening, "hash-y"))
        // 时间非法不写
        assertFalse(shouldCreateDailyAutoBackup(emptyList(), 0L, "hash-a"))

        // store 层集成：每天的不同内容各存一份，同日同内容不重复
        val dir = tempDir()
        try {
            val store = AutoBackupStore(File(dir, "auto_backups"), json)
            val day1Snapshot = snapshotWithCourse("合成每日A")
            val day2Snapshot = snapshotWithCourse("合成每日B")
            val saved1 = store.save(day1Snapshot, AUTO_BACKUP_REASON_DAILY, day1Morning)
            assertNotNull(saved1)
            assertFalse(shouldCreateDailyAutoBackup(store.listInfo(), day1Evening, store.contentHashOf(day1Snapshot)))
            assertTrue(shouldCreateDailyAutoBackup(store.listInfo(), day2Morning, store.contentHashOf(day2Snapshot)))
            assertNotNull(store.save(day2Snapshot, AUTO_BACKUP_REASON_DAILY, day2Morning))
            val list = store.listInfo()
            assertEquals(2, list.size)
            assertTrue(list.all { it.isDaily })
            assertEquals(day2Morning, list.first().savedAtMs)
            assertFalse(shouldCreateDailyAutoBackup(store.listInfo(), day2Morning, store.contentHashOf(day2Snapshot)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resumeDailyBackupCheckIsThrottledPerLocalDayAndMatchesDedupeDayBoundary() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day1 = LocalDate.of(2026, 3, 10)
        val day2 = day1.plusDays(1)
        fun epochIn(date: LocalDate, hour: Int, minute: Int, second: Int, z: ZoneId): Long =
            date.atTime(hour, minute, second).atZone(z).toInstant().toEpochMilli()

        val day1Morning = epochIn(day1, 8, 0, 0, zone)
        val day1LastSecond = epochIn(day1, 23, 59, 59, zone)
        val day2FirstSecond = epochIn(day2, 0, 0, 0, zone)

        // 日键只在本地午夜翻转（固定时区，避免测试依赖机器时区）
        assertEquals("2026-03-10", autoBackupLocalDayKey(day1Morning, zone))
        assertEquals("2026-03-10", autoBackupLocalDayKey(day1LastSecond, zone))
        assertEquals("2026-03-11", autoBackupLocalDayKey(day2FirstSecond, zone))
        // 无效时间不代表任何一天
        assertEquals("", autoBackupLocalDayKey(0L, zone))
        assertEquals("", autoBackupLocalDayKey(-1L, zone))

        // 首次（尚无检查记录）/跨午夜后 → 需要触发一次
        assertTrue(shouldCheckDailyBackupOnResume(null, "2026-03-10"))
        assertTrue(shouldCheckDailyBackupOnResume("", "2026-03-10"))
        assertTrue(shouldCheckDailyBackupOnResume("2026-03-09", "2026-03-10"))
        // 同日多次 resume → 不再重复扫描
        assertFalse(shouldCheckDailyBackupOnResume("2026-03-10", "2026-03-10"))
        // 无有效今日（无效时间）→ 不触发
        assertFalse(shouldCheckDailyBackupOnResume(null, ""))
        assertFalse(shouldCheckDailyBackupOnResume("2026-03-10", ""))

        // 与仓库层 sameAutoBackupLocalDay 同一「本地日」口径（系统时区）：日键相同 ⇔ 同一本地日
        val systemZone = ZoneId.systemDefault()
        val sameDayMorning = epochIn(day1, 8, 0, 0, systemZone)
        val sameDayLastSecond = epochIn(day1, 23, 59, 59, systemZone)
        val nextDayStart = epochIn(day2, 0, 0, 0, systemZone)
        assertEquals(
            autoBackupLocalDayKey(sameDayMorning) == autoBackupLocalDayKey(sameDayLastSecond),
            sameAutoBackupLocalDay(sameDayMorning, sameDayLastSecond)
        )
        assertTrue(sameAutoBackupLocalDay(sameDayMorning, sameDayLastSecond))
        assertEquals(
            autoBackupLocalDayKey(sameDayMorning) == autoBackupLocalDayKey(nextDayStart),
            sameAutoBackupLocalDay(sameDayMorning, nextDayStart)
        )
        assertFalse(sameAutoBackupLocalDay(sameDayMorning, nextDayStart))
        assertFalse(sameAutoBackupLocalDay(0L, sameDayMorning))
        assertFalse(sameAutoBackupLocalDay(sameDayMorning, 0L))

        // 跨日边界与 repo 幂等判定一致翻转：昨天 23:59:59 的每日备份/检查记录 →
        // 次日 00:00:00 的 resume 需要再检查（日键不同），repo 对「昨日每日备份 + 内容变化」允许新建；
        // 而同日 23:59:59 的检查记录与同日每日备份都不再触发。
        val yesterdayDaily = listOf(info("d1", sameDayLastSecond, AUTO_BACKUP_REASON_DAILY, "hash-a"))
        assertTrue(
            shouldCheckDailyBackupOnResume(
                autoBackupLocalDayKey(yesterdayDaily.single().savedAtMs),
                autoBackupLocalDayKey(nextDayStart)
            )
        )
        assertTrue(shouldCreateDailyAutoBackup(yesterdayDaily, nextDayStart, "hash-b"))
        assertFalse(
            shouldCheckDailyBackupOnResume(
                autoBackupLocalDayKey(yesterdayDaily.single().savedAtMs),
                autoBackupLocalDayKey(yesterdayDaily.single().savedAtMs)
            )
        )
        assertFalse(shouldCreateDailyAutoBackup(yesterdayDaily, sameDayLastSecond, "hash-b"))
    }

    @Test
    fun diffReportsCategoryCountsTermSettingAndDetails() {
        val current = AppDataSnapshot(
            courses = listOf(
                course("c1", "合成海洋学", location = "合成楼A101"),
                course("c2", "合成数学", location = "合成楼B202")
            ),
            practiceCourses = listOf(PracticeCourseItem(id = "p1", name = "合成实践")),
            grades = listOf(
                GradeItem(id = "g1", academicYear = "2025-2026", semester = "第一学期", courseName = "合成海洋学", score = "88", gradePoint = 3.6, credit = 3.0),
                GradeItem(id = "g2", academicYear = "2025-2026", semester = "第一学期", courseName = "合成数学", score = "91", gradePoint = 4.0, credit = 4.0)
            ),
            levelExams = listOf(LevelExamItem(id = "l1", examName = "合成等级考", score = "500")),
            exams = listOf(
                ExamItem(id = "e1", courseName = "合成海洋学", examTimeRaw = "2026-01-08(09:00-11:00)", location = "合成楼A101")
            ),
            tasks = listOf(TodoTaskItem(id = "t1", title = "合成作业1"), TodoTaskItem(id = "t2", title = "合成作业2")),
            archivedTimetables = listOf(ArchivedTimetable(id = "a1", academicYearLabel = "2024-2025 第二学期")),
            settings = AppSettings(settingsVersion = 3, academicYearLabel = "2025-2026 第一学期")
        )
        val backup = current.copy(
            courses = listOf(course("c1", "合成海洋学", location = "合成楼A101 改")),
            practiceCourses = emptyList(),
            grades = current.grades + GradeItem(
                id = "g3", academicYear = "2025-2026", semester = "第一学期", courseName = "合成英语", score = "85", gradePoint = 3.4, credit = 2.0
            ),
            levelExams = emptyList(),
            exams = current.exams + ExamItem(
                id = "e2", courseName = "合成数学", examTimeRaw = "2026-01-09(14:00-16:00)", location = "合成楼B202"
            ),
            archivedTimetables = emptyList(),
            settings = current.settings.copy(academicYearLabel = "2024-2025 第二学期")
        )

        val diff = buildAutoBackupDiff(current, backup)
        val byKey = diff.categories.associateBy { it.key }
        assertEquals(listOf("courses", "practice", "grades", "levelExams", "exams", "tasks", "archivedTimetables"), diff.categories.map { it.key })
        assertEquals(2, byKey.getValue("courses").currentCount)
        assertEquals(1, byKey.getValue("courses").backupCount)
        assertEquals(-1, byKey.getValue("courses").delta)
        assertEquals(1, byKey.getValue("practice").currentCount)
        assertEquals(0, byKey.getValue("practice").backupCount)
        assertEquals(2, byKey.getValue("grades").currentCount)
        assertEquals(3, byKey.getValue("grades").backupCount)
        assertEquals(1, byKey.getValue("levelExams").currentCount)
        assertEquals(0, byKey.getValue("levelExams").backupCount)
        assertEquals(1, byKey.getValue("exams").currentCount)
        assertEquals(2, byKey.getValue("exams").backupCount)
        assertEquals(2, byKey.getValue("tasks").currentCount)
        assertEquals(2, byKey.getValue("tasks").backupCount)
        assertFalse(byKey.getValue("tasks").changed)
        assertEquals(1, byKey.getValue("archivedTimetables").currentCount)
        assertEquals(0, byKey.getValue("archivedTimetables").backupCount)
        assertTrue(diff.termChanged)
        assertTrue(diff.hasAnyChanges)
        assertEquals("2024-2025 第二学期", diff.backupTermLabel)
        assertTrue(diff.courseChanges.isNotEmpty())
        assertTrue(diff.examChanges.isNotEmpty())

        val summary = diff.summaryText()
        assertTrue(summary.contains("学期设置"))
        assertTrue(summary.contains("课表 2 → 1（-1）"))
        assertTrue(summary.contains("成绩 2 → 3（+1）"))
        assertTrue(summary.contains("历史课表 1 → 0（-1）"))
        assertTrue(summary.contains("课程/考试明细变化"))
        // 未变化的类别不出现在摘要里
        assertFalse(summary.contains("作业"))

        val highlights = diff.highlightLines(limit = 2)
        assertTrue(highlights.any { it.contains("学期设置") })
        assertTrue(highlights.any { it.contains("课表 2 → 1") })
        assertTrue(highlights.any { it.contains("合成") })
        assertTrue(highlights.any { it.contains("另有") })
    }

    @Test
    fun diffOfIdenticalSnapshotsIsEmptyAndDetailOnlyChangeIsDetected() {
        val base = AppDataSnapshot(
            courses = listOf(course("c1", "合成海洋学", location = "合成楼A101")),
            grades = listOf(
                GradeItem(id = "g1", academicYear = "2025-2026", semester = "第一学期", courseName = "合成海洋学", score = "88", gradePoint = 3.6, credit = 3.0)
            ),
            settings = AppSettings(settingsVersion = 3, academicYearLabel = "2025-2026 第一学期")
        )
        val same = buildAutoBackupDiff(base, base)
        assertFalse(same.hasAnyChanges)
        assertFalse(same.termChanged)
        assertTrue(same.categories.all { !it.changed })
        assertTrue(same.courseChanges.isEmpty())
        assertTrue(same.examChanges.isEmpty())
        assertEquals("内容与当前一致（恢复后数据不变）", same.summaryText())
        assertEquals(listOf("内容与当前一致（恢复后数据不变）"), same.highlightLines())

        // 数量完全相同但课程地点变化 → 摘要提示明细变化
        val moved = base.copy(courses = listOf(course("c1", "合成海洋学", location = "合成楼A102")))
        val detailOnly = buildAutoBackupDiff(base, moved)
        assertTrue(detailOnly.categories.all { !it.changed })
        assertFalse(detailOnly.termChanged)
        assertTrue(detailOnly.hasAnyChanges)
        assertTrue(detailOnly.courseChanges.isNotEmpty())
        assertTrue(detailOnly.summaryText().contains("课程/考试明细变化"))
        assertTrue(detailOnly.highlightLines().any { it.contains("合成海洋学") })

        // 仅开学日变化也算学期设置变化
        val dateChanged = base.copy(settings = base.settings.copy(semesterStartDate = "2026-09-07"))
        val dateDiff = buildAutoBackupDiff(base, dateChanged)
        assertTrue(dateDiff.termChanged)
        assertTrue(dateDiff.summaryText().contains("学期设置"))
    }

    @Test
    fun saveWithListScansDirectoryOnceAndReturnsFullPrunedList() {
        val dir = tempDir()
        try {
            val seed = AutoBackupStore(File(dir, "auto_backups"), json)
            assertNotNull(seed.save(snapshotWithCourse("旧A"), "旧1", nowMs = 1000L))
            assertNotNull(seed.save(snapshotWithCourse("旧B"), "旧2", nowMs = 2000L))

            val counting = AutoBackupStore(File(dir, "auto_backups"), json)
            val result = counting.saveWithList(snapshotWithCourse("新C"), "第三次", nowMs = 3000L)
            assertNotNull(result)
            // 一次目录枚举、仅解码已有的 2 份；新写入的直接从内存构造摘要，不再回读。
            assertEquals(1, counting.directoryScanCount)
            assertEquals(2, counting.envelopeReadCount)
            assertEquals(3, result!!.all.size)
            assertEquals(listOf(3000L, 2000L, 1000L), result.all.map { it.savedAtMs })
            assertEquals("第三次", result.all.first().reason)
            assertEquals(result.saved.id, result.all.first().id)
            assertEquals(3, counting.listInfo().size)

            // 去重命中：同样只扫描一次，返回原列表且不新增文件/行。
            val scanBeforeDedupe = counting.directoryScanCount
            val readBeforeDedupe = counting.envelopeReadCount
            val deduped = counting.saveWithList(snapshotWithCourse("新C"), "重复内容", nowMs = 4000L)
            assertNotNull(deduped)
            assertEquals(result.saved.id, deduped!!.saved.id)
            assertEquals(3000L, deduped.saved.savedAtMs)
            assertEquals(scanBeforeDedupe + 1, counting.directoryScanCount)
            assertEquals(readBeforeDedupe + 3, counting.envelopeReadCount)
            assertEquals(3, deduped.all.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun freshEmptySnapshotIsNeverAcceptedAsAutoBackup() {
        val dir = tempDir()
        try {
            val store = AutoBackupStore(File(dir, "auto_backups"), json)
            // createFreshSnapshot 仅 settingsVersion=4（以及随安装日期推导的默认学期），不是可恢复内容。
            val fresh = createFreshSnapshot(LocalDate.of(2027, 3, 1))
            assertNull(store.save(fresh, AUTO_BACKUP_REASON_DAILY, nowMs = 1000L))
            assertNull(store.saveWithList(fresh, AUTO_BACKUP_REASON_DAILY, nowMs = 2000L))
            assertNull(store.save(AppDataSnapshot(settings = AppSettings(settingsVersion = SNAPSHOT_SETTINGS_VERSION)), "仅版本号", 3000L))
            assertFalse(store.saveWithList(AppDataSnapshot(), "空", nowMs = 4000L) != null)
            assertTrue(store.listInfo().isEmpty())
            // 版本号差异不掩盖真实个性化设置：settings-only 仍可保存（既有语义）。
            val reminder = AppDataSnapshot(settings = AppSettings(reminderEnabled = true))
            assertNotNull(store.save(reminder, AUTO_BACKUP_REASON_DAILY, nowMs = 5000L))
            assertEquals(1, store.listInfo().size)
            assertTrue(store.listInfo().single().summary.isSettingsOnly)
            assertTrue(store.listInfo().single().summary.isRecoverable)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ==================== D3：12 份裁剪保护受保护快照 ====================

    @Test
    fun selectAutoBackupIdsToKeepProtectsRequestedIdsFillsWithNewestAndDeduplicates() {
        val ids = listOf("a", "b", "c", "d", "e")
        // 默认（无 protectedIds）保持原滚动裁剪：只留最新 maxCount 个。
        assertEquals(listOf("a", "b", "c"), selectAutoBackupIdsToKeep(ids, maxCount = 3))
        // 受保护项即使最旧也保留，其余名额用最新快照填满。
        assertEquals(listOf("a", "b", "e"), selectAutoBackupIdsToKeep(ids, maxCount = 3, protectedIds = setOf("e")))
        // 重复 id 只保留一次；不存在的受保护 id 被忽略。
        assertEquals(
            listOf("a", "b", "e"),
            selectAutoBackupIdsToKeep(listOf("a", "b", "c", "a", "d", "e", "e"), maxCount = 3, protectedIds = setOf("e", "missing"))
        )
        // 受保护项多于上限时只保最新 maxCount 个受保护项，同样不重复。
        assertEquals(
            listOf("c", "d"),
            selectAutoBackupIdsToKeep(ids, maxCount = 2, protectedIds = setOf("c", "d", "e"))
        )
        assertEquals(
            listOf("a", "b", "e"),
            selectAutoBackupIdsToKeep(ids, maxCount = 3, protectedIds = setOf("a", "b", "e"))
        )
        assertTrue(selectAutoBackupIdsToKeep(ids, maxCount = 0, protectedIds = setOf("e")).isEmpty())
    }

    @Test
    fun protectedIdSurvivesPruningWhenTwelveBackupsAreFull() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val ids = (1..AUTO_BACKUP_MAX_COUNT).map { i ->
                store.save(snapshotWithCourse("合成课$i"), "第${i}次", nowMs = i * 1000L)!!.id
            }
            val oldest = ids.first()
            val secondOldest = ids[1]

            val result = store.saveWithList(
                snapshotWithCourse("新快照"),
                "新保存",
                nowMs = 13_000L,
                protectedIds = setOf(oldest)
            )!!
            assertEquals(AUTO_BACKUP_MAX_COUNT, result.all.size)
            assertEquals("保存在裁剪后不得出现重复 id", AUTO_BACKUP_MAX_COUNT, result.all.map { it.id }.toSet().size)
            assertTrue("受保护的最旧快照必须保留", result.all.any { it.id == oldest })
            assertEquals(oldest, result.all.last().id)
            assertTrue("新快照必须保留", result.all.any { it.savedAtMs == 13_000L })
            assertFalse("被淘汰的是原第二旧快照", result.all.any { it.id == secondOldest })
            assertEquals(result.all.map { it.id }.toSet(), store.listInfo().map { it.id }.toSet())
            assertEquals(AUTO_BACKUP_MAX_COUNT, backupDir.listFiles()!!.count { it.name.endsWith(".json") })
            assertNotNull(store.loadEnvelope(oldest))
            assertNull(store.loadEnvelope(secondOldest))

            // 不传 protectedIds 时保持原行为：淘汰最旧（此时为 1000 那份 oldest）。
            val normal = store.saveWithList(snapshotWithCourse("再新"), "普通保存", nowMs = 14_000L)!!
            assertEquals(AUTO_BACKUP_MAX_COUNT, normal.all.size)
            assertFalse("未受保护时仍淘汰最旧", normal.all.any { it.id == oldest })
            assertTrue(normal.all.any { it.savedAtMs == 14_000L })
            assertEquals(AUTO_BACKUP_MAX_COUNT, normal.all.map { it.id }.toSet().size)

            // saveOnScan：复用扫描结果，多个受保护项都保留，并填满 12 份、无重复。
            val scansBefore = store.directoryScanCount
            val scan = store.scan()
            assertEquals(scansBefore + 1, store.directoryScanCount)
            val protectedIds = setOf(normal.all.last().id, normal.all[normal.all.size - 3].id)
            val viaScan = store.saveOnScan(
                scan = scan,
                snapshot = snapshotWithCourse("扫描后保存"),
                reason = "scan 保存",
                nowMs = 15_000L,
                protectedIds = protectedIds
            )!!
            assertEquals(AUTO_BACKUP_MAX_COUNT, viaScan.all.size)
            assertEquals(12, viaScan.all.map { it.id }.toSet().size)
            assertTrue(viaScan.all.map { it.id }.containsAll(protectedIds))
            assertTrue(viaScan.all.any { it.savedAtMs == 15_000L })
            assertEquals("saveOnScan 不得再扫描目录", scansBefore + 1, store.directoryScanCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyScanHashesOnlyNewestAndLoadTargetStillGetsHash() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val snapshots = (1..12).associateWith { i -> snapshotWithCourse("旧版合成课$i") }
            for (i in 1..12) {
                writeLegacyEnvelope(
                    backupDir = backupDir,
                    fileName = "legacy-$i.json",
                    id = "legacy-$i",
                    savedAtMs = i * 1000L,
                    snapshot = snapshots.getValue(i)
                )
            }

            val scan = store.scan()
            assertEquals(12, store.envelopeReadCount)
            assertEquals("12 份旧信封只应给最新一份补哈希", 1, store.contentHashComputeCount)
            assertEquals(12, scan.entries.size)
            assertEquals("legacy-12", scan.entries.first().second.id)
            assertEquals("legacy-12", scan.infos.first().id)
            val expectedNewestHash = autoBackupContentHash(snapshots.getValue(12), json)
            assertEquals(expectedNewestHash, scan.entries.first().second.contentHash)
            assertEquals(expectedNewestHash, scan.infos.first().contentHash)
            assertTrue("非最新旧信封不应补哈希", scan.entries.drop(1).all { it.second.contentHash.isEmpty() })
            assertTrue("非最新旧信封摘要不应带哈希", scan.infos.drop(1).all { it.contentHash.isEmpty() })

            val loaded = store.loadEnvelope("legacy-3")
            assertNotNull(loaded)
            assertEquals("旧版合成课3", loaded!!.snapshot.courses.single().name)
            assertEquals(autoBackupContentHash(snapshots.getValue(3), json), loaded.contentHash)
            assertEquals("按 ID 命中的目标也必须得到哈希", 2, store.contentHashComputeCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyNewestStillDedupesSameContentAndCreatesForDifferentContent() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val newestSnapshot = snapshotWithCourse("旧版最新合成课")
            writeLegacyEnvelope(
                backupDir = backupDir,
                fileName = "legacy-newest.json",
                id = "legacy-newest",
                savedAtMs = 12_000L,
                snapshot = newestSnapshot
            )
            writeLegacyEnvelope(
                backupDir = backupDir,
                fileName = "legacy-older.json",
                id = "legacy-older",
                savedAtMs = 9_000L,
                snapshot = snapshotWithCourse("旧版更早合成课")
            )

            val deduped = store.saveWithList(
                snapshot = newestSnapshot,
                reason = "同内容保存",
                nowMs = 13_000L
            )
            assertNotNull(deduped)
            assertEquals("legacy-newest", deduped!!.saved.id)
            assertEquals(12_000L, deduped.saved.savedAtMs)
            assertEquals(autoBackupContentHash(newestSnapshot, json), deduped.saved.contentHash)
            assertEquals(2, deduped.all.size)
            assertEquals("同内容去重不应新建文件", 2, backupDir.listFiles()!!.count { it.name.endsWith(".json") })
            assertEquals("旧信封去重扫描只补最新哈希 + 本次快照哈希", 2, store.contentHashComputeCount)

            val otherSnapshot = snapshotWithCourse("旧版后的新合成课")
            val created = store.saveWithList(
                snapshot = otherSnapshot,
                reason = "不同内容保存",
                nowMs = 13_000L
            )
            assertNotNull(created)
            assertNotEquals("legacy-newest", created!!.saved.id)
            assertEquals(13_000L, created.saved.savedAtMs)
            assertEquals(autoBackupContentHash(otherSnapshot, json), created.saved.contentHash)
            assertEquals(3, created.all.size)
            assertEquals(3, backupDir.listFiles()!!.count { it.name.endsWith(".json") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyTimestampTieKeepsSortedFirstAndMaxBySelection() {
        val dir = tempDir()
        try {
            val backupDir = File(dir, "auto_backups")
            val store = AutoBackupStore(backupDir, json)
            val snapshotA = snapshotWithCourse("并列旧快照甲")
            val snapshotB = snapshotWithCourse("并列旧快照乙")
            writeLegacyEnvelope(
                backupDir = backupDir,
                fileName = "legacy-a.json",
                id = "legacy-a",
                savedAtMs = 5_000L,
                snapshot = snapshotA
            )
            writeLegacyEnvelope(
                backupDir = backupDir,
                fileName = "legacy-b.json",
                id = "legacy-b",
                savedAtMs = 5_000L,
                snapshot = snapshotB
            )

            val scan = store.scan()
            assertEquals(listOf("legacy-b", "legacy-a"), scan.entries.map { it.second.id })
            assertEquals(1, store.contentHashComputeCount)
            val hashB = autoBackupContentHash(snapshotB, json)
            val hashA = autoBackupContentHash(snapshotA, json)
            assertEquals("并列时应选中 id 较大的首项", hashB, scan.entries.first().second.contentHash)
            assertEquals(hashB, scan.infos.first().contentHash)
            assertTrue("并列时非首项保持空哈希", scan.infos.last().contentHash.isEmpty())

            // shouldCreateDailyAutoBackup 对并列项用 maxByOrNull：有序输入下必须与首项一致。
            assertFalse(
                "最新项哈希一致时不应再创建每日备份",
                shouldCreateDailyAutoBackup(scan.infos, nowMs = 6_000L, currentContentHash = hashB)
            )
            assertTrue(
                "仅非首项并列快照内容相同时仍算不同内容",
                shouldCreateDailyAutoBackup(scan.infos, nowMs = 6_000L, currentContentHash = hashA)
            )

            val deduped = store.saveWithList(snapshotB, "并列最新同内容", nowMs = 6_000L)
            assertNotNull(deduped)
            assertEquals("legacy-b", deduped!!.saved.id)
            assertEquals(5_000L, deduped.saved.savedAtMs)
            assertEquals(2, deduped.all.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
