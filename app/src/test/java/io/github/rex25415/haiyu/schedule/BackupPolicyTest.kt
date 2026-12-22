package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.RestorePolicy
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.effectiveCourseSyncEpochMs
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * F1（空快照判定 / 摘要同源）与 RestorePolicy（F6 统一恢复策略）纯函数回归。
 */
class BackupPolicyTest {

    private fun course(id: String, name: String) = CourseItem(
        id = id,
        name = name,
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = listOf(1)
    )

    @Test
    fun freshSnapshotIsNotRecoverableForAnyInstallDate() {
        // 覆盖各默认推导分支：1 月、2-7 月、8 月后、跨年、闰年。
        val dates = listOf(
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 2, 24),
            LocalDate.of(2026, 8, 31),
            LocalDate.of(2026, 9, 1),
            LocalDate.of(2026, 12, 20),
            LocalDate.of(2027, 1, 15),
            LocalDate.of(2027, 3, 1),
            LocalDate.of(2027, 8, 30),
            LocalDate.of(2028, 2, 29),
            LocalDate.of(2028, 7, 31),
            LocalDate.of(2028, 8, 1)
        )
        dates.forEach { today ->
            val fresh = createFreshSnapshot(today)
            assertFalse("fresh snapshot for $today must not be recoverable", fresh.hasRecoverableBackupContent())
            val summary = fresh.backupContentSummary()
            assertTrue("fresh snapshot for $today has no academic data", summary.hasNoAcademicData)
            assertFalse("fresh snapshot for $today is not settings-only", summary.isSettingsOnly)
            assertFalse("fresh snapshot for $today is not recoverable", summary.isRecoverable)
            assertEquals(0, summary.totalAcademicCount)
            assertEquals("不含任何可恢复数据", summary.summaryText())
        }

        // 穷举十余年里的每一天，确保“安装日期推导默认学期”的判定对任意 today 都成立（含跨年、闰年边界）。
        var day = LocalDate.of(2025, 1, 1)
        val lastDay = LocalDate.of(2035, 12, 31)
        while (!day.isAfter(lastDay)) {
            val fresh = createFreshSnapshot(day)
            assertFalse("fresh snapshot for $day must not be recoverable", fresh.hasRecoverableBackupContent())
            assertFalse("fresh snapshot for $day is not settings-only", fresh.backupContentSummary().isSettingsOnly)
            day = day.plusDays(1)
        }
    }

    @Test
    fun versionOnlyAndDerivedDefaultTermAreNotUserSignificantSettings() {
        // 仅版本号不同（实时快照每次都会写 settingsVersion=4/schemaVersion=1）不算个性化设置。
        val versionOnly = AppDataSnapshot(
            settings = AppSettings(settingsVersion = SNAPSHOT_SETTINGS_VERSION),
            schemaVersion = SNAPSHOT_SCHEMA_VERSION
        )
        assertFalse(versionOnly.hasRecoverableBackupContent())
        val versionOnlySummary = versionOnly.backupContentSummary()
        assertTrue(versionOnlySummary.hasNoAcademicData)
        assertFalse(versionOnlySummary.isSettingsOnly)
        assertFalse(versionOnlySummary.isRecoverable)

        // 2027 年春季学期默认推导：2027-02-22（周一）+ 2026-2027 第二学期。
        val derivedSpring = AppDataSnapshot(
            settings = AppSettings(
                semesterStartDate = "2027-02-22",
                academicYearLabel = "2026-2027 第二学期",
                settingsVersion = SNAPSHOT_SETTINGS_VERSION
            ),
            schemaVersion = SNAPSHOT_SCHEMA_VERSION
        )
        assertFalse(derivedSpring.hasRecoverableBackupContent())
        assertFalse(derivedSpring.backupContentSummary().isSettingsOnly)

        // 用户手动改到非推导默认值（9/6 开学而不是 8/30）仍视为个性化设置。
        val customTerm = AppDataSnapshot(
            settings = AppSettings(
                semesterStartDate = "2027-09-06",
                academicYearLabel = "2027-2028 第一学期",
                settingsVersion = SNAPSHOT_SETTINGS_VERSION
            )
        )
        assertTrue(customTerm.hasRecoverableBackupContent())
        val customTermSummary = customTerm.backupContentSummary()
        assertTrue(customTermSummary.hasNoAcademicData)
        assertTrue(customTermSummary.isSettingsOnly)
        assertTrue(customTermSummary.isRecoverable)

        // 只改开学日（标签仍是默认第一学期）也不属于推导默认。
        val customDateOnly = AppDataSnapshot(
            settings = AppSettings(
                semesterStartDate = "2026-09-07",
                settingsVersion = SNAPSHOT_SETTINGS_VERSION
            )
        )
        assertTrue(customDateOnly.hasRecoverableBackupContent())
        assertTrue(customDateOnly.backupContentSummary().isSettingsOnly)
    }

    @Test
    fun reminderEnabledSettingsOnlySemanticsArePreserved() {
        val reminder = AppDataSnapshot(settings = AppSettings(reminderEnabled = true))
        assertTrue(reminder.hasRecoverableBackupContent())
        val summary = reminder.backupContentSummary()
        assertTrue(summary.hasNoAcademicData)
        assertTrue(summary.isSettingsOnly)
        assertTrue(summary.isRecoverable)
        assertEquals(0, summary.totalAcademicCount)
        assertEquals("仅含个性化设置（无课表/实践/成绩/等级考/考试/作业）", summary.summaryText())

        // 默认空快照（无任何设置）仍不可恢复，与既有 RepositoryAndMigrationTest 一致。
        val empty = AppDataSnapshot()
        assertFalse(empty.hasRecoverableBackupContent())
        val emptySummary = empty.backupContentSummary()
        assertTrue(emptySummary.hasNoAcademicData)
        assertFalse(emptySummary.isSettingsOnly)
        assertFalse(emptySummary.isRecoverable)
    }

    @Test
    fun runtimeOnlySettingsWritesDoNotMakeEmptySnapshotRecoverable() {
        // 新装空数据时，首帧自动检查更新、打开公告、同步通道回退等动作会自动写这些运行态字段；
        // 它们不是“用户实质设置”，不得让空快照重新变成可恢复备份（否则每日自动备份会再次写空快照）。
        val runtimeOnly = AppDataSnapshot(
            settings = AppSettings(
                settingsVersion = SNAPSHOT_SETTINGS_VERSION,
                lastSyncYearCode = "2026-2027",
                lastSyncSemesterCode = "1",
                lastSyncTime = "12-20 08:00",
                lastSyncEpochMs = 123456L,
                lastCoursesSyncEpochMs = 123456L,
                lastUpdateCheckEpochMs = 123456L,
                ignoredUpdateVersion = "v9.9.9",
                lastSeenNoticeKeys = listOf("https://jwc.gdou.edu.cn/notice/1.htm"),
                preferOffCampusChannel = false,
                preferLegacyWfw = true,
                preferDesktopUa = true,
                scheduleBgFileName = "schedule_bg_123.jpg",
                legacyCleanupDismissed = true,
                dismissedScheduleTips = true
            ),
            schemaVersion = SNAPSHOT_SCHEMA_VERSION
        )
        assertFalse(runtimeOnly.hasRecoverableBackupContent())
        val runtimeOnlySummary = runtimeOnly.backupContentSummary()
        assertTrue(runtimeOnlySummary.hasNoAcademicData)
        assertFalse(runtimeOnlySummary.isSettingsOnly)
        assertFalse(runtimeOnlySummary.isRecoverable)

        // 真正的用户偏好仍然算“个性化设置”，settings-only 备份可恢复。
        listOf(
            AppSettings(reminderEnabled = true),
            AppSettings(favoriteBuildings = listOf("HUGUANG|钟海楼")),
            AppSettings(campus = GdouCampus.YANGJIANG),
            AppSettings(themePalette = AppThemePalette.DEEP_OCEAN),
            AppSettings(showNonCurrentWeekCourses = true),
            AppSettings(dailyBriefingEnabled = true),
            AppSettings(appLockEnabled = true),
            AppSettings(academicYearLabel = "自定义学年")
        ).forEach { settings ->
            val snapshot = AppDataSnapshot(settings = settings)
            assertTrue("settings should be recoverable: $settings", snapshot.hasRecoverableBackupContent())
            val summary = snapshot.backupContentSummary()
            assertTrue(summary.isSettingsOnly)
            assertTrue(summary.isRecoverable)
        }
    }

    @Test
    fun restorePolicyPreservesCurrentWallpaperLiftsVersionsAndKeepsArchives() {
        val current = AppDataSnapshot(
            courses = listOf(course("cur", "当前课")),
            settings = AppSettings(
                scheduleBgFileName = "bg-current.jpg",
                settingsVersion = 7,
                academicYearLabel = "2026-2027 第一学期",
                lastSyncEpochMs = 9_000L,
                lastCoursesSyncEpochMs = 8_000L
            ),
            schemaVersion = 5,
            archivedTimetables = listOf(ArchivedTimetable(id = "cur-a", academicYearLabel = "2025-2026 第二学期"))
        )
        val backup = AppDataSnapshot(
            courses = listOf(course("old-1", "旧课A"), course("old-2", "旧课A"), course("old-3", "旧课B")),
            settings = AppSettings(
                scheduleBgFileName = "bg-old.jpg",
                settingsVersion = 3,
                academicYearLabel = "2025-2026 第一学期",
                lastSyncEpochMs = 5_000L
            ),
            schemaVersion = 0
        )

        val planned = RestorePolicy.plan(current, backup)
        // 壁纸引用保留当前设备的，避免指向快照里可能已被删除的旧图。
        assertEquals("bg-current.jpg", planned.settings.scheduleBgFileName)
        // 版本号取当前代码常量、恢复快照、当前状态三者最大值（旧备份不能把版本号降级）。
        assertEquals(7, planned.settings.settingsVersion)
        assertEquals(5, planned.schemaVersion)
        // 课表按新列表重新稳定分配颜色。
        assertEquals(listOf(0, 0, 1), planned.courses.map { it.colorIndex })
        // 旧备份/旧安全快照没有历史档案字段时保留本机已有档案。
        assertEquals(listOf("cur-a"), planned.archivedTimetables.map { it.id })
        // 其他设置内容跟随待恢复快照。
        assertEquals("2025-2026 第一学期", planned.settings.academicYearLabel)
        // 旧备份没有独立的课表同步时刻（默认 0）：恢复后由读取方回退到备份里的总同步时间，不继承本机当前值。
        assertEquals(0L, planned.settings.lastCoursesSyncEpochMs)
        assertEquals(5_000L, effectiveCourseSyncEpochMs(planned.settings))

        // 新备份自带课表同步时刻：原样恢复，不受本机当前值影响。
        val newerBackup = backup.copy(
            settings = backup.settings.copy(lastSyncEpochMs = 7_000L, lastCoursesSyncEpochMs = 6_000L)
        )
        val plannedNewer = RestorePolicy.plan(current, newerBackup)
        assertEquals(7_000L, plannedNewer.settings.lastSyncEpochMs)
        assertEquals(6_000L, plannedNewer.settings.lastCoursesSyncEpochMs)
        assertEquals(6_000L, effectiveCourseSyncEpochMs(plannedNewer.settings))

        // 快照自带历史档案时以快照时点为准。
        val backupWithArchive = backup.copy(
            archivedTimetables = listOf(ArchivedTimetable(id = "old-a", academicYearLabel = "2024-2025 第二学期"))
        )
        val plannedWithArchive = RestorePolicy.plan(current, backupWithArchive)
        assertEquals(listOf("old-a"), plannedWithArchive.archivedTimetables.map { it.id })

        // 低版本快照恢复到默认当前状态：至少抬到当前常量版本。
        val old = AppDataSnapshot(
            courses = listOf(course("x", "旧版本课")),
            settings = AppSettings(settingsVersion = 1, scheduleBgFileName = "old.jpg"),
            schemaVersion = 0
        )
        val floor = RestorePolicy.plan(AppDataSnapshot(), old)
        assertEquals(SNAPSHOT_SETTINGS_VERSION, floor.settings.settingsVersion)
        assertEquals(SNAPSHOT_SCHEMA_VERSION, floor.schemaVersion)
        assertEquals("", floor.settings.scheduleBgFileName)
        assertEquals(listOf(0), floor.courses.map { it.colorIndex })
    }
}
