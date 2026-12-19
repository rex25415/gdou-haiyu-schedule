package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.RepositoryJson
import io.github.rex25415.haiyu.schedule.data.RepositoryLogSink
import io.github.rex25415.haiyu.schedule.data.RepositoryStorage
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.data.migrateAppSnapshot
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.ui.screens.LARGE_FONT_SCALE_THRESHOLD
import io.github.rex25415.haiyu.schedule.ui.screens.ScheduleHeroKind
import io.github.rex25415.haiyu.schedule.ui.screens.ScheduleHeroPresentation
import io.github.rex25415.haiyu.schedule.ui.screens.ScheduleStatusChipKind
import io.github.rex25415.haiyu.schedule.ui.screens.WEEK_GRID_MAX_FONT_SCALE
import io.github.rex25415.haiyu.schedule.ui.screens.defaultDayViewForFontScale
import io.github.rex25415.haiyu.schedule.ui.screens.isLargeFontScale
import io.github.rex25415.haiyu.schedule.ui.screens.orderedStatusChipKinds
import io.github.rex25415.haiyu.schedule.ui.screens.scheduleHeroPresentation
import io.github.rex25415.haiyu.schedule.ui.screens.scopeChipContentDescription
import io.github.rex25415.haiyu.schedule.ui.screens.scopeChipLabel
import io.github.rex25415.haiyu.schedule.ui.screens.scopeChipOnClickLabel
import io.github.rex25415.haiyu.schedule.ui.screens.scopeChipStateDescription
import io.github.rex25415.haiyu.schedule.ui.screens.shouldShowScheduleTips
import io.github.rex25415.haiyu.schedule.ui.screens.shouldShowScopeChip
import io.github.rex25415.haiyu.schedule.ui.screens.shouldShowStatusChipRow
import io.github.rex25415.haiyu.schedule.ui.screens.usesActiveGradient
import io.github.rex25415.haiyu.schedule.ui.screens.weekGridContentFontScale
import io.github.rex25415.haiyu.schedule.ui.screens.weekPickerColumnCount
import io.github.rex25415.haiyu.schedule.ui.screens.weekPickerGridHeightDp
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * v5 Quiet Week 首页纯逻辑回归：
 * 1. settings v3→v4 一次性迁移（默认只看本周 / 旧引导条退场 / v4 保留用户选择 / 幂等 / 磁盘写回）；
 * 2. 范围胶囊（仅本周 / 含其他周）文案、状态描述、显示条件；
 * 3. 状态胶囊优先级（冲突 → 考试 → 临期 DDL → 整周实践 → 调课动态）；
 * 4. 大字号阈值（默认日视图、周网格局部字号封顶、Hero 分级、周选择弹窗列数）。
 */
class ScheduleQuietWeekTest {

    private class NoopLog : RepositoryLogSink {
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable) = Unit
    }

    // -----------------------------------------------------------------------
    // 1. 默认设置与迁移
    // -----------------------------------------------------------------------

    @Test
    fun appSettingsDefaultsToQuietWeekWithOnboardingVisibleForFreshInstall() {
        val defaults = AppSettings()
        assertFalse("默认只看本周（不显示其他周预览）", defaults.showNonCurrentWeekCourses)
        assertFalse("新装引导条先展示，首次交互后退场", defaults.dismissedScheduleTips)
        assertEquals(4, SNAPSHOT_SETTINGS_VERSION)
        assertEquals(0, defaults.settingsVersion)

        val fresh = createFreshSnapshot(java.time.LocalDate.of(2026, 12, 19))
        assertEquals(SNAPSHOT_SETTINGS_VERSION, fresh.settings.settingsVersion)
        assertEquals(SNAPSHOT_SCHEMA_VERSION, fresh.schemaVersion)
        assertFalse(fresh.settings.showNonCurrentWeekCourses)
        assertFalse(fresh.settings.dismissedScheduleTips)
        assertTrue(fresh.settings.showWeekend)
    }

    @Test
    fun legacyV3SnapshotMigratesOnceToQuietWeekDefaults() {
        val v3 = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "合成课程", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = listOf(1, 2)
                )
            ),
            settings = AppSettings(
                settingsVersion = 3,
                showNonCurrentWeekCourses = true,
                dismissedScheduleTips = false,
                showWeekend = false,
                lastSeenNoticeKeys = listOf("notice-a")
            ),
            schemaVersion = 1
        )

        val migrated = migrateAppSnapshot(v3)

        assertEquals(4, migrated.settings.settingsVersion)
        assertFalse("旧默认的“显示其他周预览”迁移为默认只看本周", migrated.settings.showNonCurrentWeekCourses)
        assertTrue("旧版常驻引导条迁移后直接退场", migrated.settings.dismissedScheduleTips)
        assertEquals("v3 时用户已有的 showWeekend 选择要保留", false, migrated.settings.showWeekend)
        assertEquals(listOf("notice-a"), migrated.settings.lastSeenNoticeKeys)
        assertEquals(v3.courses, migrated.courses)
        assertEquals(1, migrated.schemaVersion)

        // 幂等：已是 v4 再迁移返回同一份对象
        assertEquals(migrated, migrateAppSnapshot(migrated))
        assertNotEquals(v3, migrated)
    }

    @Test
    fun v3SnapshotThatWasAlreadyManuallyDismissedStaysDismissed() {
        val v3 = AppDataSnapshot(
            settings = AppSettings(settingsVersion = 3, showNonCurrentWeekCourses = true, dismissedScheduleTips = true),
            schemaVersion = 1
        )
        val migrated = migrateAppSnapshot(v3)
        assertEquals(4, migrated.settings.settingsVersion)
        assertFalse(migrated.settings.showNonCurrentWeekCourses)
        assertTrue(migrated.settings.dismissedScheduleTips)
    }

    @Test
    fun v4SnapshotKeepsUserChoiceToReenableOtherWeekPreview() {
        // 用户升级后在 v4 里手动重新打开「含其他周」、且没有关闭新装引导条：读取/再次迁移不得覆盖。
        val v4 = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "c1", name = "合成课程", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = listOf(1)
                )
            ),
            settings = AppSettings(
                settingsVersion = 4,
                showNonCurrentWeekCourses = true,
                dismissedScheduleTips = false
            ),
            schemaVersion = 1
        )

        val migrated = migrateAppSnapshot(v4)

        assertEquals(v4, migrated)
        assertEquals(4, migrated.settings.settingsVersion)
        assertTrue(migrated.settings.showNonCurrentWeekCourses)
        assertFalse(migrated.settings.dismissedScheduleTips)
    }

    @Test
    fun v4SnapshotWithOldSchemaOnlyBumpsSchemaAndKeepsSettings() {
        val v4 = AppDataSnapshot(
            settings = AppSettings(
                settingsVersion = 4,
                showNonCurrentWeekCourses = true,
                dismissedScheduleTips = true
            ),
            schemaVersion = 0
        )

        val migrated = migrateAppSnapshot(v4)

        assertEquals(1, migrated.schemaVersion)
        assertEquals(4, migrated.settings.settingsVersion)
        assertTrue("已到 v4 的用户选择（含重新打开预览）保留", migrated.settings.showNonCurrentWeekCourses)
        assertTrue(migrated.settings.dismissedScheduleTips)
        assertEquals(migrated, migrateAppSnapshot(migrated))
    }

    @Test
    fun v1AndV2SnapshotsRunLegacyMigrationThenQuietWeekDefaults() {
        // v1：旧 showWeekend=false 恢复为 true；旧手写 breakdown 回填 userMemo。
        val v1 = AppDataSnapshot(
            grades = listOf(
                GradeItem(
                    id = "g1", academicYear = "2025-2026", semester = "第一学期", courseName = "合成课程",
                    score = "92", gradePoint = 4.2, credit = 3.0, breakdown = "老师划的重点：第七章不考"
                )
            ),
            settings = AppSettings(settingsVersion = 1, showWeekend = false),
            schemaVersion = 0
        )
        val migratedV1 = migrateAppSnapshot(v1)
        assertEquals(4, migratedV1.settings.settingsVersion)
        assertEquals(1, migratedV1.schemaVersion)
        assertTrue(migratedV1.settings.showWeekend)
        assertEquals("老师划的重点：第七章不考", migratedV1.grades.single().userMemo)
        assertEquals("老师划的重点：第七章不考", migratedV1.grades.single().legacyBreakdown)
        assertFalse(migratedV1.settings.showNonCurrentWeekCourses)
        assertTrue(migratedV1.settings.dismissedScheduleTips)
        assertEquals(migratedV1, migrateAppSnapshot(migratedV1))

        // v2：旧调课记录补齐学期作用域；showWeekend 已有选择保留；随后接上 v4 的 Quiet Week 默认。
        val unscopedMove = CourseWeekMove(
            id = "m1",
            sourceName = "合成课程",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 3,
            targetDayOfWeek = 2,
            targetStartSection = 3,
            targetEndSection = 4
        )
        val v2 = AppDataSnapshot(
            settings = AppSettings(
                settingsVersion = 2,
                showWeekend = false,
                showNonCurrentWeekCourses = true,
                lastSyncYearCode = "2025-2026",
                lastSyncSemesterCode = "1",
                semesterStartDate = "2025-09-01",
                courseWeekMoves = listOf(unscopedMove)
            ),
            schemaVersion = 0
        )
        val migratedV2 = migrateAppSnapshot(v2)
        assertEquals(4, migratedV2.settings.settingsVersion)
        assertEquals(1, migratedV2.schemaVersion)
        assertFalse("v2 已有 showWeekend 选择保留", migratedV2.settings.showWeekend)
        val scoped = migratedV2.settings.courseWeekMoves.single()
        assertEquals("2025-2026", scoped.scopeYearCode)
        assertEquals("1", scoped.scopeSemesterCode)
        assertEquals("2025-09-01", scoped.scopeSemesterStartDate)
        assertFalse(migratedV2.settings.showNonCurrentWeekCourses)
        assertTrue(migratedV2.settings.dismissedScheduleTips)
        assertEquals(migratedV2, migrateAppSnapshot(migratedV2))
    }

    @Test
    fun v3OnDiskMigratesOnceAndV4UserReenableSurvivesReload() {
        val dir = Files.createTempDirectory("haiyu-quiet-week-test").toFile()
        try {
            val v3 = AppDataSnapshot(
                courses = listOf(
                    CourseItem(
                        id = "c1", name = "合成课程", dayOfWeek = 1, startSection = 1, endSection = 2,
                        weeks = listOf(1, 2)
                    )
                ),
                settings = AppSettings(
                    settingsVersion = 3,
                    showNonCurrentWeekCourses = true,
                    dismissedScheduleTips = false
                ),
                schemaVersion = 1
            )
            val mainFile = File(dir, "haiyu_schedule_v1.json")
            mainFile.writeText(RepositoryJson.storage.encodeToString(v3), Charsets.UTF_8)

            val storage = RepositoryStorage(dir, log = NoopLog())
            val loaded = storage.loadInitialSnapshot()
            assertEquals(4, loaded.settings.settingsVersion)
            assertFalse(loaded.settings.showNonCurrentWeekCourses)
            assertTrue(loaded.settings.dismissedScheduleTips)
            assertEquals(v3.courses, loaded.courses)

            // 迁移结果已写回主文件。
            val persisted = RepositoryJson.storage.decodeFromString(
                AppDataSnapshot.serializer(),
                mainFile.readText(Charsets.UTF_8)
            )
            assertEquals(4, persisted.settings.settingsVersion)
            assertFalse(persisted.settings.showNonCurrentWeekCourses)
            assertTrue(persisted.settings.dismissedScheduleTips)

            // 用户随后在 v4 里重新打开「含其他周」：下一次加载不得再被迁移覆盖。
            val reenabled = loaded.copy(
                settings = loaded.settings.copy(showNonCurrentWeekCourses = true, dismissedScheduleTips = false)
            )
            assertTrue(storage.persistSnapshot(reenabled))
            val reloaded = RepositoryStorage(dir, log = NoopLog()).loadInitialSnapshot()
            assertEquals(reenabled, reloaded)
            assertTrue(reloaded.settings.showNonCurrentWeekCourses)
            assertFalse(reloaded.settings.dismissedScheduleTips)
            assertEquals(4, reloaded.settings.settingsVersion)
            assertEquals(reenabled, RepositoryStorage(dir, log = NoopLog()).loadInitialSnapshot())
        } finally {
            dir.deleteRecursively()
        }
    }

    // -----------------------------------------------------------------------
    // 2. 范围胶囊（仅本周 / 含其他周）
    // -----------------------------------------------------------------------

    @Test
    fun scopeChipLabelsAndSemanticsExplainBothStates() {
        // 默认：只看本周
        assertEquals("仅本周", scopeChipLabel(showNonCurrentWeekCourses = false))
        assertEquals("课程范围：仅显示本周课程", scopeChipContentDescription(showNonCurrentWeekCourses = false))
        assertEquals("仅显示本周课程；点按显示其他周预览", scopeChipStateDescription(showNonCurrentWeekCourses = false))
        assertEquals("显示其他周课程预览", scopeChipOnClickLabel(showNonCurrentWeekCourses = false))

        // 开启：含其他周
        assertEquals("含其他周", scopeChipLabel(showNonCurrentWeekCourses = true))
        assertEquals("课程范围：含其他周课程预览", scopeChipContentDescription(showNonCurrentWeekCourses = true))
        assertEquals("含其他周课程预览；点按仅显示本周课程", scopeChipStateDescription(showNonCurrentWeekCourses = true))
        assertEquals("仅显示本周课程", scopeChipOnClickLabel(showNonCurrentWeekCourses = true))

        // 两种状态的可理解文案互不相同、且不再是旧眼睛图标的“显示或隐藏非本周课程”笼统说法
        assertNotEquals(scopeChipLabel(false), scopeChipLabel(true))
        assertFalse(scopeChipStateDescription(false).contains("隐藏"))
        assertTrue(scopeChipStateDescription(false).contains("仅显示本周课程"))
        assertTrue(scopeChipStateDescription(false).contains("显示其他周预览"))
    }

    @Test
    fun scopeChipOnlyAppearsInWeekViewAndRowHasReasonableVisibility() {
        assertTrue("周视图显示范围胶囊", shouldShowScopeChip(isDayViewMode = false))
        assertFalse("日视图不显示不适用的范围胶囊", shouldShowScopeChip(isDayViewMode = true))

        // 周视图即使没有任何状态入口，也保留这一行作为范围胶囊的落点。
        assertTrue(shouldShowStatusChipRow(isDayViewMode = false, hasAnyStatus = false))
        assertTrue(shouldShowStatusChipRow(isDayViewMode = false, hasAnyStatus = true))
        // 日视图没有状态入口时整行不渲染，不浪费高度。
        assertFalse(shouldShowStatusChipRow(isDayViewMode = true, hasAnyStatus = false))
        assertTrue("日视图有冲突/考试/DDL 等入口时仍显示状态胶囊", shouldShowStatusChipRow(isDayViewMode = true, hasAnyStatus = true))
    }

    // -----------------------------------------------------------------------
    // 3. 引导条退场
    // -----------------------------------------------------------------------

    @Test
    fun scheduleTipsHideWhenDismissedCompactDayOrLargeFont() {
        assertTrue(
            "新装、1.0×、周视图、非紧凑：首屏可见一次",
            shouldShowScheduleTips(
                dismissedScheduleTips = false,
                isCompactBannerActive = false,
                isDayViewMode = false,
                isLargeFont = false
            )
        )
        assertFalse(
            "旧数据迁移 / 手动× / 首次交互后不再显示",
            shouldShowScheduleTips(
                dismissedScheduleTips = true,
                isCompactBannerActive = false,
                isDayViewMode = false,
                isLargeFont = false
            )
        )
        assertFalse(
            "紧凑高度不占空间",
            shouldShowScheduleTips(
                dismissedScheduleTips = false,
                isCompactBannerActive = true,
                isDayViewMode = false,
                isLargeFont = false
            )
        )
        assertFalse(
            "日视图不显示",
            shouldShowScheduleTips(
                dismissedScheduleTips = false,
                isCompactBannerActive = false,
                isDayViewMode = true,
                isLargeFont = false
            )
        )
        assertFalse(
            "大字号默认日视图，不允许引导条再挤首屏",
            shouldShowScheduleTips(
                dismissedScheduleTips = false,
                isCompactBannerActive = false,
                isDayViewMode = false,
                isLargeFont = true
            )
        )
    }

    // -----------------------------------------------------------------------
    // 4. 状态胶囊优先级
    // -----------------------------------------------------------------------

    @Test
    fun statusChipsPutConflictExamAndDeadlineBeforePracticeAndSyncChanges() {
        assertEquals(
            listOf(
                ScheduleStatusChipKind.CONFLICT,
                ScheduleStatusChipKind.EXAMS,
                ScheduleStatusChipKind.URGENT_DEADLINE,
                ScheduleStatusChipKind.PRACTICE_WEEK,
                ScheduleStatusChipKind.SYNC_CHANGES
            ),
            orderedStatusChipKinds(
                hasConflictClusters = true,
                hasWeekExams = true,
                hasUrgentDeadline = true,
                hasPracticeCourses = true,
                hasSyncChanges = true
            )
        )
        assertEquals(emptyList<ScheduleStatusChipKind>(), orderedStatusChipKinds(false, false, false, false, false))
        // 冲突优先于考试（即使没有 DDL）
        assertEquals(
            listOf(ScheduleStatusChipKind.CONFLICT, ScheduleStatusChipKind.EXAMS),
            orderedStatusChipKinds(
                hasConflictClusters = true,
                hasWeekExams = true,
                hasUrgentDeadline = false,
                hasPracticeCourses = false,
                hasSyncChanges = false
            )
        )
        // 只有整周实践 / 调课动态时入口仍然保留，但排在最后
        assertEquals(
            listOf(ScheduleStatusChipKind.PRACTICE_WEEK, ScheduleStatusChipKind.SYNC_CHANGES),
            orderedStatusChipKinds(
                hasConflictClusters = false,
                hasWeekExams = false,
                hasUrgentDeadline = false,
                hasPracticeCourses = true,
                hasSyncChanges = true
            )
        )
        // 临期 DDL 排在整周实践之前
        assertEquals(
            listOf(ScheduleStatusChipKind.URGENT_DEADLINE, ScheduleStatusChipKind.PRACTICE_WEEK),
            orderedStatusChipKinds(
                hasConflictClusters = false,
                hasWeekExams = false,
                hasUrgentDeadline = true,
                hasPracticeCourses = true,
                hasSyncChanges = false
            )
        )
    }

    // -----------------------------------------------------------------------
    // 5. 大字号系统性适配
    // -----------------------------------------------------------------------

    @Test
    fun largeFontThresholdDefaultsToDayViewOnlyFromFontScale() {
        assertEquals(1.25f, LARGE_FONT_SCALE_THRESHOLD)
        assertFalse(isLargeFontScale(1.0f))
        assertFalse(isLargeFontScale(1.2f))
        assertTrue(isLargeFontScale(1.25f))
        assertTrue(isLargeFontScale(1.3f))
        assertTrue(isLargeFontScale(2.0f))

        assertFalse("1.0× 默认周视图（不回归）", defaultDayViewForFontScale(1.0f))
        assertFalse("1.2× 仍默认周视图", defaultDayViewForFontScale(1.2f))
        assertTrue("1.25× 起默认日视图", defaultDayViewForFontScale(1.25f))
        assertTrue("1.3× 验收默认日视图", defaultDayViewForFontScale(1.3f))
    }

    @Test
    fun weekGridFontScaleIsCappedAt115PercentWithoutChangingBaseline() {
        assertEquals(1.15f, WEEK_GRID_MAX_FONT_SCALE)
        assertEquals(1.0f, weekGridContentFontScale(1.0f), 0.0001f)
        assertEquals(1.0f, weekGridContentFontScale(0.85f), 0.0001f)
        assertEquals(1.15f, weekGridContentFontScale(1.3f), 0.0001f)
        assertEquals(1.15f, weekGridContentFontScale(2.0f), 0.0001f)
        // 低于阈值时保持原始缩放（1.1× 不被压缩）
        assertEquals(1.1f, weekGridContentFontScale(1.1f), 0.0001f)
    }

    @Test
    fun onlyActiveHeroUsesFullGradientCard() {
        assertTrue(scheduleHeroPresentation(ScheduleHeroKind.ACTIVE, isCompactHeight = false, isLargeFont = false).usesActiveGradient())
        assertTrue(scheduleHeroPresentation(ScheduleHeroKind.ACTIVE, isCompactHeight = true, isLargeFont = false).usesActiveGradient())
        assertTrue(scheduleHeroPresentation(ScheduleHeroKind.ACTIVE, isCompactHeight = false, isLargeFont = true).usesActiveGradient())

        for (kind in listOf(ScheduleHeroKind.TOMORROW_FIRST, ScheduleHeroKind.IDLE)) {
            for (compact in listOf(false, true)) {
                for (large in listOf(false, true)) {
                    val presentation = scheduleHeroPresentation(kind, isCompactHeight = compact, isLargeFont = large)
                    assertFalse(
                        "$kind(compact=$compact, large=$large) 不应使用 ACTIVE 渐变大卡",
                        presentation.usesActiveGradient()
                    )
                    assertTrue(
                        "$kind(compact=$compact, large=$large) 应使用安静预告条",
                        presentation in setOf(
                            ScheduleHeroPresentation.QUIET_STRIP_EXPANDED,
                            ScheduleHeroPresentation.QUIET_STRIP_COMPACT,
                            ScheduleHeroPresentation.QUIET_STRIP_LARGE_FONT_ADAPTIVE,
                            ScheduleHeroPresentation.QUIET_IDLE_STRIP
                        )
                    )
                }
            }
        }

        // 具体分支：1.0× 今日有课 -> 完整渐变展开卡；明日首节 -> 安静两行条；IDLE -> 安静单行条。
        assertEquals(
            ScheduleHeroPresentation.ACTIVE_EXPANDED_GRADIENT,
            scheduleHeroPresentation(ScheduleHeroKind.ACTIVE, isCompactHeight = false, isLargeFont = false)
        )
        assertEquals(
            ScheduleHeroPresentation.ACTIVE_COMPACT_GRADIENT,
            scheduleHeroPresentation(ScheduleHeroKind.ACTIVE, isCompactHeight = true, isLargeFont = false)
        )
        assertEquals(
            ScheduleHeroPresentation.QUIET_STRIP_EXPANDED,
            scheduleHeroPresentation(ScheduleHeroKind.TOMORROW_FIRST, isCompactHeight = false, isLargeFont = false)
        )
        assertEquals(
            ScheduleHeroPresentation.QUIET_STRIP_COMPACT,
            scheduleHeroPresentation(ScheduleHeroKind.TOMORROW_FIRST, isCompactHeight = true, isLargeFont = false)
        )
        assertEquals(
            ScheduleHeroPresentation.QUIET_IDLE_STRIP,
            scheduleHeroPresentation(ScheduleHeroKind.IDLE, isCompactHeight = false, isLargeFont = false)
        )
        // 大字号：不论是否紧凑/是否手动收起，一律走自适应两行结构（不回到旧的硬裁紧凑行）。
        assertEquals(
            ScheduleHeroPresentation.QUIET_STRIP_LARGE_FONT_ADAPTIVE,
            scheduleHeroPresentation(ScheduleHeroKind.TOMORROW_FIRST, isCompactHeight = true, isLargeFont = true)
        )
        assertEquals(
            ScheduleHeroPresentation.QUIET_STRIP_LARGE_FONT_ADAPTIVE,
            scheduleHeroPresentation(ScheduleHeroKind.IDLE, isCompactHeight = false, isLargeFont = true)
        )
        assertEquals(
            ScheduleHeroPresentation.ACTIVE_LARGE_FONT_ADAPTIVE,
            scheduleHeroPresentation(ScheduleHeroKind.ACTIVE, isCompactHeight = true, isLargeFont = true)
        )
    }

    @Test
    fun weekPickerUsesFewerColumnsAndMoreHeightAtLargeFont() {
        assertEquals(5, weekPickerColumnCount(1.0f))
        assertEquals(5, weekPickerColumnCount(1.15f))
        assertEquals(4, weekPickerColumnCount(1.2f))
        assertEquals(4, weekPickerColumnCount(1.3f))
        assertEquals(3, weekPickerColumnCount(1.9f))
        assertEquals(250, weekPickerGridHeightDp(1.0f))
        assertEquals(300, weekPickerGridHeightDp(1.3f))
    }
}
