package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.migrateAppSnapshot
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.effectiveCourseSyncEpochMs
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第五轮地基：新增设置字段默认值 / 顶层 schemaVersion 迁移 / JSON 兼容。
 */
class FoundationSchemaTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun newSettingsFieldsAndSchemaVersionHaveExpectedDefaults() {
        val settings = AppSettings()
        assertFalse(settings.appLockEnabled)
        assertEquals(1, settings.appLockGraceMinutes)
        assertFalse(settings.screenCaptureProtected)
        assertFalse(settings.lockScreenPrivacy)
        // 桌面小组件默认跟随应用锁隐藏详情（安全默认）；用户可显式关闭。
        assertTrue(settings.widgetFollowsAppLock)
        assertEquals(420, settings.dailyBriefingMinuteOfDay)
        assertTrue(settings.lastSeenNoticeKeys.isEmpty())
        // 第 10 轮：课表同步时刻与总同步时刻分离；旧数据/新装默认 0（读取时回退 lastSyncEpochMs）
        assertEquals(0L, settings.lastCoursesSyncEpochMs)
        assertEquals(0L, settings.lastSyncEpochMs)
        assertEquals(0L, effectiveCourseSyncEpochMs(settings))
        // 既有字段不受影响
        assertFalse(settings.dailyBriefingEnabled)
        // AppSettings 数据类默认 settingsVersion 仍是 0（只有新建快照/迁移后的快照才是当前版本 4）
        assertEquals(0, settings.settingsVersion)
        assertEquals(4, SNAPSHOT_SETTINGS_VERSION)
        assertEquals(1, SNAPSHOT_SCHEMA_VERSION)
        assertEquals(0, AppDataSnapshot().schemaVersion)
        assertEquals(1, AppSettings().appLockGraceMinutes)
        // v5 Quiet Week：新装默认只看本周，引导条先展示、首次交互后退场。
        assertFalse(settings.showNonCurrentWeekCourses)
        assertFalse(settings.dismissedScheduleTips)
    }

    @Test
    fun legacyV3JsonWithoutSchemaVersionMigratesToSchema1AndKeepsAllFields() {
        val legacy = """
            {
              "courses":[{"id":"c1","name":"海洋科学导论","teacher":"张老师","location":"钟海楼0203","dayOfWeek":1,"startSection":1,"endSection":2,"weeks":[1,2,3],"note":"我的笔记"}],
              "practiceCourses":[{"id":"p1","name":"海洋认识实习","weeksText":"第17周","weeks":[17]}],
              "grades":[{"id":"g1","academicYear":"2025-2026","semester":"第一学期","courseName":"海洋科学导论","score":"92","gradePoint":4.2,"credit":3.0,"breakdown":"平时:90 · 期末:92","userMemo":"我的备注"}],
              "levelExams":[{"id":"l1","examName":"大学英语四级","score":"542"}],
              "exams":[{"id":"e1","courseName":"海洋科学导论","examTimeRaw":"2026-01-08(09:00-11:00)","location":"广学楼101","seatNumber":"18"}],
              "tasks":[{"id":"t1","title":"第5章作业","isDone":false}],
              "settings":{"settingsVersion":3,"academicYearLabel":"2025-2026 第一学期","lastSyncYearCode":"2025-2026","lastSyncSemesterCode":"1","semesterStartDate":"2025-09-01","lastSyncTime":"12-18 10:00","lastSyncEpochMs":123456},
              "syncEvents":[{"id":"course-1","epochMs":1000,"kind":"course","termLabel":"2025-2026 第一学期","summary":"发现 1 项变化：地点变更 1","changes":[{"kind":"course_location","targetType":"course","title":"海洋科学导论","detail":"上课地点：A → B"}]}],
              "archivedTimetables":[{"id":"archive-1","yearCode":"2024-2025","semesterCode":"2","academicYearLabel":"2024-2025 第二学期","savedAtMs":900,"courses":[{"id":"old","name":"旧课","dayOfWeek":2,"startSection":3,"endSection":4,"weeks":[1]}],"courseWeekMoves":[]}]
            }
        """.trimIndent()
        val decoded = json.decodeFromString(AppDataSnapshot.serializer(), legacy)

        // 旧 JSON 没有 schemaVersion / 新设置字段：按默认值解析
        assertEquals(0, decoded.schemaVersion)
        assertEquals(3, decoded.settings.settingsVersion)
        assertFalse(decoded.settings.appLockEnabled)
        assertEquals(1, decoded.settings.appLockGraceMinutes)
        assertFalse(decoded.settings.screenCaptureProtected)
        assertFalse(decoded.settings.lockScreenPrivacy)
        assertTrue("旧 JSON 没有 widgetFollowsAppLock 时按默认 true 解析", decoded.settings.widgetFollowsAppLock)
        assertEquals(420, decoded.settings.dailyBriefingMinuteOfDay)
        assertTrue(decoded.settings.lastSeenNoticeKeys.isEmpty())
        assertEquals("旧 JSON 没有 lastCoursesSyncEpochMs 时默认 0", 0L, decoded.settings.lastCoursesSyncEpochMs)

        val migrated = migrateAppSnapshot(decoded)

        assertEquals(1, migrated.schemaVersion)
        assertEquals(4, migrated.settings.settingsVersion)
        // v3→v4 Quiet Week 一次性迁移：旧默认开启的其他周预览改为默认只看本周，旧引导条退场。
        assertFalse(migrated.settings.showNonCurrentWeekCourses)
        assertTrue(migrated.settings.dismissedScheduleTips)
        // 原有数据与新增数据都不丢、不被改动
        assertEquals(decoded.courses, migrated.courses)
        assertEquals(decoded.practiceCourses, migrated.practiceCourses)
        assertEquals(decoded.grades, migrated.grades)
        assertEquals(decoded.levelExams, migrated.levelExams)
        assertEquals(decoded.exams, migrated.exams)
        assertEquals(decoded.tasks, migrated.tasks)
        assertEquals(decoded.syncEvents, migrated.syncEvents)
        assertEquals(decoded.archivedTimetables, migrated.archivedTimetables)
        assertEquals("2025-2026 第一学期", migrated.settings.academicYearLabel)
        assertEquals(123456L, migrated.settings.lastSyncEpochMs)
        assertEquals("迁移不伪造独立的课表时刻，保持 0 由读取方回退旧总同步时间", 0L, migrated.settings.lastCoursesSyncEpochMs)
        assertEquals(123456L, effectiveCourseSyncEpochMs(migrated.settings))
        assertEquals("我的备注", migrated.grades.single().userMemo)
        assertEquals("我的笔记", migrated.courses.single().note)
        // 幂等：已迁移的快照再迁移返回同一对象
        assertEquals(migrated, migrateAppSnapshot(migrated))
    }

    @Test
    fun schema1SnapshotIsReturnedUnchangedEvenWithCustomNewSettings() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "海洋科学导论", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1, 2)
                )
            ),
            settings = AppSettings(
                settingsVersion = 4,
                appLockEnabled = true,
                appLockGraceMinutes = 5,
                screenCaptureProtected = true,
                lockScreenPrivacy = true,
                dailyBriefingEnabled = true,
                dailyBriefingMinuteOfDay = 450,
                lastSeenNoticeKeys = listOf("notice-1", "notice-2"),
                // 已是 v4 的用户显式选择：重新打开其他周预览、关闭引导条，迁移不得覆盖。
                showNonCurrentWeekCourses = true,
                dismissedScheduleTips = false
            ),
            schemaVersion = 1
        )
        assertEquals(snapshot, migrateAppSnapshot(snapshot))
        // 再次调用仍幂等
        assertEquals(snapshot, migrateAppSnapshot(migrateAppSnapshot(snapshot)))
    }

    @Test
    fun legacySettingsVersion3BumpsToQuietWeekWithoutRerunningLegacyMigration() {
        // settingsVersion=3 的旧数据：只升 v3→v4（Quiet Week 默认 + 补 schemaVersion），不能重跑 settingsVersion<3 的旧迁移
        val unscopedMove = CourseWeekMove(
            id = "m1",
            sourceName = "海洋科学导论",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 5,
            targetDayOfWeek = 3,
            targetStartSection = 7,
            targetEndSection = 8,
            targetLocation = "实验楼301"
        )
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "海洋科学导论", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = listOf(1, 2, 3)
                )
            ),
            grades = listOf(
                GradeItem(
                    id = "g1", academicYear = "2025-2026", semester = "第一学期", courseName = "海洋科学导论",
                    score = "92", gradePoint = 4.2, credit = 3.0, breakdown = "平时:90 · 期末:92", userMemo = ""
                )
            ),
            settings = AppSettings(
                settingsVersion = 3,
                lastSyncYearCode = "2025-2026",
                lastSyncSemesterCode = "1",
                semesterStartDate = "2025-09-01",
                courseWeekMoves = listOf(unscopedMove)
            ),
            schemaVersion = 0
        )

        val migrated = migrateAppSnapshot(snapshot)

        assertEquals(1, migrated.schemaVersion)
        assertEquals(4, migrated.settings.settingsVersion)
        assertFalse(migrated.settings.showNonCurrentWeekCourses)
        assertTrue(migrated.settings.dismissedScheduleTips)
        // v3 时用户已有的 showWeekend 选择保留（默认 true）
        assertTrue(migrated.settings.showWeekend)
        // 旧 settingsVersion<3 迁移不重跑：move 作用域保持为空、grade 的 legacyBreakdown 不回填
        assertEquals(listOf(unscopedMove), migrated.settings.courseWeekMoves)
        assertEquals("", migrated.settings.courseWeekMoves.single().scopeYearCode)
        assertEquals("", migrated.grades.single().legacyBreakdown)
        assertEquals("", migrated.grades.single().userMemo)
        assertEquals(snapshot.courses, migrated.courses)
    }

    @Test
    fun legacySettingsVersionMigrationAlsoSetsSchemaVersionAndKeepsOldBehavior() {
        // 旧 settingsVersion<3 的迁移仍照旧执行，并同时补 schemaVersion
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "海洋科学导论", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = listOf(1, 2, 3)
                )
            ),
            grades = listOf(
                GradeItem(
                    id = "g1", academicYear = "2025-2026", semester = "第一学期", courseName = "海洋科学导论",
                    score = "92", gradePoint = 4.2, credit = 3.0, breakdown = "老师划的重点：第七章不考"
                )
            ),
            settings = AppSettings(settingsVersion = 1, showWeekend = false)
        )
        val migrated = migrateAppSnapshot(snapshot)
        assertEquals(4, migrated.settings.settingsVersion)
        assertEquals(1, migrated.schemaVersion)
        // v1/v2 旧迁移之后同样接上 v4 Quiet Week 默认。
        assertFalse(migrated.settings.showNonCurrentWeekCourses)
        assertTrue(migrated.settings.dismissedScheduleTips)
        // v<3 迁移照旧：showWeekend 被置 true，旧手写 breakdown 回填 userMemo + legacyBreakdown 快照
        assertTrue(migrated.settings.showWeekend)
        assertEquals("老师划的重点：第七章不考", migrated.grades.single().userMemo)
        assertEquals("老师划的重点：第七章不考", migrated.grades.single().legacyBreakdown)
        assertEquals(migrated, migrateAppSnapshot(migrated))
    }

    @Test
    fun jsonRoundTripPreservesNewSettingsFieldsAndSchemaVersion() {
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "海洋科学导论", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1, 2)
                )
            ),
            settings = AppSettings(
                settingsVersion = 4,
                appLockEnabled = true,
                appLockGraceMinutes = 5,
                screenCaptureProtected = true,
                lockScreenPrivacy = true,
                widgetFollowsAppLock = false,
                dailyBriefingEnabled = true,
                dailyBriefingMinuteOfDay = 1290,
                lastSeenNoticeKeys = listOf("2025-2026|notice-a", "2025-2026|notice-b"),
                lastSyncEpochMs = 1_700_000_000_000L,
                lastCoursesSyncEpochMs = 1_699_999_000_000L
            ),
            schemaVersion = 1
        )
        val raw = json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val restored = json.decodeFromString(AppDataSnapshot.serializer(), raw)

        assertEquals(snapshot, restored)
        assertEquals(1, restored.schemaVersion)
        assertTrue(restored.settings.appLockEnabled)
        assertEquals(5, restored.settings.appLockGraceMinutes)
        assertTrue(restored.settings.screenCaptureProtected)
        assertTrue(restored.settings.lockScreenPrivacy)
        assertFalse("显式关闭的 widgetFollowsAppLock 应随 JSON 往返保留", restored.settings.widgetFollowsAppLock)
        assertEquals(1290, restored.settings.dailyBriefingMinuteOfDay)
        assertEquals(listOf("2025-2026|notice-a", "2025-2026|notice-b"), restored.settings.lastSeenNoticeKeys)
        assertEquals(1_700_000_000_000L, restored.settings.lastSyncEpochMs)
        assertEquals("课表同步时刻应随 JSON 往返保留", 1_699_999_000_000L, restored.settings.lastCoursesSyncEpochMs)
        assertEquals(1_699_999_000_000L, effectiveCourseSyncEpochMs(restored.settings))
        // 未开启时也正常
        val defaultRoundTrip = json.decodeFromString(
            AppDataSnapshot.serializer(),
            json.encodeToString(AppDataSnapshot.serializer(), AppDataSnapshot())
        )
        assertEquals(0, defaultRoundTrip.schemaVersion)
        assertEquals(1, defaultRoundTrip.settings.appLockGraceMinutes)
    }

    @Test
    fun oldFullBackupWithoutNewFieldsStillDecodesAndMigrates() {
        // 旧全量备份（没有 schemaVersion/新设置字段，settingsVersion=3）
        val oldBackup = """
            {"courses":[{"id":"c1","name":"海洋科学导论","dayOfWeek":1,"startSection":1,"endSection":2,"weeks":[1]}],
             "settings":{"settingsVersion":3,"academicYearLabel":"2025-2026 第一学期","lastSyncYearCode":"2025-2026","lastSyncSemesterCode":"1","semesterStartDate":"2025-09-01"}}
        """.trimIndent()
        val decoded = json.decodeFromString(AppDataSnapshot.serializer(), oldBackup)
        assertEquals(0, decoded.schemaVersion)
        val migrated = migrateAppSnapshot(decoded)
        assertEquals(1, migrated.schemaVersion)
        assertEquals(4, migrated.settings.settingsVersion)
        assertFalse(migrated.settings.showNonCurrentWeekCourses)
        assertTrue(migrated.settings.dismissedScheduleTips)
        assertEquals(1, migrated.courses.size)
        assertEquals("2025-2026 第一学期", migrated.settings.academicYearLabel)
        assertEquals(420, migrated.settings.dailyBriefingMinuteOfDay)
        assertTrue(migrated.settings.lastSeenNoticeKeys.isEmpty())
        assertEquals(0L, migrated.settings.lastCoursesSyncEpochMs)
    }

    @Test
    fun importedShareBaselineDefaultsFalseRoundTripsAndSurvivesMigrationWithoutSchemaBump() {
        // D1：新增的运行态标记按「缺省 false、不改变既有数据语义」约定加入，不抬 settingsVersion/schemaVersion。
        assertFalse(AppSettings().importedShareBaseline)
        assertEquals(4, SNAPSHOT_SETTINGS_VERSION)
        assertEquals(1, SNAPSHOT_SCHEMA_VERSION)

        // 旧 JSON 没有 importedShareBaseline 字段：按默认 false 解析，迁移后仍为 false 且版本照旧补齐。
        val legacy = json.decodeFromString(
            AppDataSnapshot.serializer(),
            """{"courses":[],"settings":{"settingsVersion":3,"academicYearLabel":"2025-2026 第一学期"}}"""
        )
        assertFalse(legacy.settings.importedShareBaseline)
        val migratedLegacy = migrateAppSnapshot(legacy)
        assertEquals(1, migratedLegacy.schemaVersion)
        assertEquals(4, migratedLegacy.settings.settingsVersion)
        assertFalse(migratedLegacy.settings.importedShareBaseline)

        // 显式 true 随 JSON 往返保留；已是当前 schema 的快照迁移是恒等变换。
        val flagged = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "海洋科学导论", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1, 2)
                )
            ),
            settings = AppSettings(settingsVersion = 4, importedShareBaseline = true),
            schemaVersion = 1
        )
        val restored = json.decodeFromString(
            AppDataSnapshot.serializer(),
            json.encodeToString(AppDataSnapshot.serializer(), flagged)
        )
        assertTrue(restored.settings.importedShareBaseline)
        assertEquals(flagged, restored)
        assertEquals(flagged, migrateAppSnapshot(flagged))

        // 仍是旧 settingsVersion 的快照即使已带该字段（升级/恢复中间态），迁移只抬版本号，不清掉该值。
        val legacyWithFlag = flagged.copy(settings = flagged.settings.copy(settingsVersion = 3), schemaVersion = 0)
        val migratedFlag = migrateAppSnapshot(legacyWithFlag)
        assertTrue(migratedFlag.settings.importedShareBaseline)
        assertEquals(4, migratedFlag.settings.settingsVersion)
        assertEquals(1, migratedFlag.schemaVersion)
    }
}
