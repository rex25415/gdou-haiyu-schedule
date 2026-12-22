package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CourseTermScope
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SCHEMA_VERSION
import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.SyncChangeKinds
import io.github.rex25415.haiyu.schedule.data.SyncEventKinds
import io.github.rex25415.haiyu.schedule.data.applyCourseWeekMoves
import io.github.rex25415.haiyu.schedule.data.applyScheduleShareBundle
import io.github.rex25415.haiyu.schedule.data.buildShareableScheduleBundle
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.data.hasArchivableTimetable
import io.github.rex25415.haiyu.schedule.data.mergeSyncedCourseMetadata
import io.github.rex25415.haiyu.schedule.data.partitionCourseWeekMovesForTerm
import io.github.rex25415.haiyu.schedule.data.planReplaceSyncedCourses
import io.github.rex25415.haiyu.schedule.data.shouldSaveUndoSnapshotBeforeBulkOverwrite
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import io.github.rex25415.haiyu.schedule.ui.components.parseWeeksExpression
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RepositoryAndMigrationTest {

    private val lenientJson = Json { ignoreUnknownKeys = true }

    @Test
    fun legacySnapshotJsonMigratesCleanlyWithAllNewSettingsDefaults() {
        val v240Payload = """
            {
              "courses": [
                {"id": "k1", "name": "高等数学A", "dayOfWeek": 2, "startSection": 1, "endSection": 2, "weeks": [1, 2, 3]}
              ],
              "settings": {
                "campus": "YANGJIANG",
                "semesterStartDate": "2026-08-31",
                "settingsVersion": 2
              }
            }
        """.trimIndent()

        val decoded = lenientJson.decodeFromString(AppDataSnapshot.serializer(), v240Payload)
        assertEquals(1, decoded.courses.size)
        assertEquals(GdouCampus.YANGJIANG, decoded.settings.campus)
        assertTrue(decoded.settings.favoriteBuildings.isEmpty())
        assertTrue(decoded.settings.favoriteClassrooms.isEmpty())
        assertFalse(decoded.settings.receiveBetaUpdates)
        assertTrue(decoded.settings.autoCheckUpdates)
        assertEquals(20, decoded.settings.totalWeeks)
    }

    @Test
    fun scheduleShareBundleRoundTripPreservesCampusTermAndCourses() {
        val bundle = ScheduleShareBundle(
            campus = GdouCampus.HAIBIN,
            semesterStartDate = "2026-08-31",
            totalWeeks = 19,
            academicYearLabel = "2026-2027 第一学期",
            courses = listOf(
                CourseItem(
                    id = "",
                    name = "船舶原理",
                    location = "教学楼203",
                    dayOfWeek = 4,
                    startSection = 5,
                    endSection = 6,
                    weeks = listOf(1, 2, 3)
                )
            )
        )
        val raw = lenientJson.encodeToString(ScheduleShareBundle.serializer(), bundle)
        val restored = lenientJson.decodeFromString(ScheduleShareBundle.serializer(), raw)
        assertEquals("HAIYU_GDOU_V1", restored.format)
        assertEquals(GdouCampus.HAIBIN, restored.campus)
        assertEquals(19, restored.totalWeeks)
        assertEquals("船舶原理", restored.courses.single().name)
    }

    @Test
    fun parseWeeksExpressionSupportsRangesOddEvenSingletonsAndChineseCommas() {
        assertEquals((1..16).toList(), parseWeeksExpression("1-16", 20))
        assertEquals(listOf(1, 3, 5, 7, 10, 12, 14), parseWeeksExpression("1-8(单)，10～15双", 20))
        assertEquals(listOf(2, 4, 5, 6, 9), parseWeeksExpression("2, 4, 5-6, 9", 18))
        assertTrue(parseWeeksExpression("未知周次", 20).isEmpty())
    }

    @Test
    fun mergeSyncedCourseMetadata_preservesUserNoteAndAttendanceWhileBackfillingRemarks() {
        val prevCourses = listOf(
            CourseItem(
                id = "old-1",
                name = "海洋气象学",
                teacher = "陈老师",
                location = "海博楼301",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = (1..16).toList(),
                note = "记得带计算器",
                absenceCount = 1,
                bonusCount = 2
            ),
            CourseItem(
                id = "old-2",
                name = "数值分析",
                teacher = "李老师",
                location = "钟海楼02010",
                dayOfWeek = 3,
                startSection = 5,
                endSection = 6,
                weeks = (1..16).toList(),
                note = ""
            )
        )
        val freshSynced = listOf(
            CourseItem(
                id = "new-1",
                name = "海洋气象学",
                teacher = "陈老师",
                location = "海博楼301",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = (1..16).toList(),
                note = "教务选课备注：实验班"
            ),
            CourseItem(
                id = "new-2",
                name = "数值分析",
                teacher = "李老师",
                location = "钟海楼02010",
                dayOfWeek = 3,
                startSection = 5,
                endSection = 6,
                weeks = (1..16).toList(),
                note = "上机自带电脑"
            )
        )

        val merged = mergeSyncedCourseMetadata(prevCourses, freshSynced)
        assertEquals("记得带计算器", merged[0].note)
        assertEquals(1, merged[0].absenceCount)
        assertEquals(2, merged[0].bonusCount)
        assertEquals("上机自带电脑", merged[1].note)
    }

    @Test
    fun backupRecoverabilityAcceptsPracticeLevelExamsAndCustomSettings() {
        assertFalse(AppDataSnapshot().hasRecoverableBackupContent())
        // 实时快照必然带 settingsVersion=4/schemaVersion=1；只差版本号的空快照不是“个性化设置”。
        assertFalse(
            AppDataSnapshot(
                settings = AppSettings(settingsVersion = SNAPSHOT_SETTINGS_VERSION),
                schemaVersion = SNAPSHOT_SCHEMA_VERSION
            ).hasRecoverableBackupContent()
        )
        // 新装/迁移后的空快照（仅 settingsVersion=4 + 随安装日期推导的默认学期）同样不可恢复。
        listOf(LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1), LocalDate.of(2027, 8, 30)).forEach { today ->
            val fresh = createFreshSnapshot(today)
            assertFalse("fresh snapshot for $today", fresh.hasRecoverableBackupContent())
            val freshSummary = fresh.backupContentSummary()
            assertTrue(freshSummary.hasNoAcademicData)
            assertFalse(freshSummary.isSettingsOnly)
            assertFalse(freshSummary.isRecoverable)
        }
        assertTrue(
            AppDataSnapshot(
                practiceCourses = listOf(PracticeCourseItem(name = "海洋认识实习"))
            ).hasRecoverableBackupContent()
        )
        assertTrue(
            AppDataSnapshot(
                levelExams = listOf(LevelExamItem(examName = "大学英语四级", score = "542"))
            ).hasRecoverableBackupContent()
        )
        assertTrue(
            AppDataSnapshot(
                settings = AppSettings(reminderEnabled = true)
            ).hasRecoverableBackupContent()
        )
        // 既有 settings-only 语义（reminderEnabled）保持。
        val reminderSummary = AppDataSnapshot(settings = AppSettings(reminderEnabled = true)).backupContentSummary()
        assertTrue(reminderSummary.isSettingsOnly)
        assertTrue(reminderSummary.isRecoverable)
    }

    private fun sampleMove(id: String = "m1") = CourseWeekMove(
        id = id,
        sourceName = "船舶原理",
        sourceDayOfWeek = 4,
        sourceStartSection = 5,
        sourceEndSection = 6,
        sourceWeek = 5,
        targetWeek = 5,
        targetDayOfWeek = 6,
        targetStartSection = 5,
        targetEndSection = 6,
        targetLocation = "教学楼203",
        noteSuffix = "第5周临时调课（原周四 5-6节）",
        targetNote = "记得带计算器",
        scopeYearCode = "2025-2026",
        scopeSemesterCode = "1",
        scopeSemesterStartDate = "2025-09-01"
    )

    @Test
    fun shareBundleUsesExplicitWhitelistAndCarriesOnlyCurrentTermMoves() {
        val currentMove = sampleMove("m1")
        val oldTermMove = sampleMove("m-old").copy(
            scopeYearCode = "2024-2025",
            scopeSemesterCode = "2",
            scopeSemesterStartDate = "2025-02-24",
            targetNote = null
        )
        val baseline = CourseItem(
            id = "src", name = "船舶原理", teacher = "王老师", location = "教学楼203",
            dayOfWeek = 4, startSection = 5, endSection = 6, weeks = (1..16).filter { it != 5 },
            note = "私密课堂笔记", absenceCount = 1, bonusCount = 4,
            customStartTime = "08:00", customEndTime = "09:00", isManual = false
        )
        val movedCopy = CourseItem(
            id = "copy", name = "船舶原理", teacher = "王老师", location = "教学楼203",
            dayOfWeek = 6, startSection = 5, endSection = 6, weeks = listOf(5),
            note = "副本上的私密笔记", absenceCount = 2, bonusCount = 3,
            customStartTime = "08:00", customEndTime = "09:00",
            isManual = true, rescheduleMoveId = "m1"
        )
        val snapshot = AppDataSnapshot(
            courses = listOf(baseline, movedCopy),
            settings = AppSettings(
                campus = GdouCampus.HAIBIN,
                semesterStartDate = "2025-09-01",
                totalWeeks = 19,
                academicYearLabel = "2025-2026 第一学期",
                lastSyncYearCode = "2025-2026",
                lastSyncSemesterCode = "1",
                courseWeekMoves = listOf(currentMove, oldTermMove)
            )
        )

        val bundle = snapshot.buildShareableScheduleBundle()!!

        assertEquals(2, bundle.courses.size)
        bundle.courses.forEach { c ->
            assertEquals("", c.note)
            assertEquals(0, c.absenceCount)
            assertEquals(0, c.bonusCount)
            assertNull(c.customStartTime)
            assertNull(c.customEndTime)
            assertEquals("", c.id)
        }
        // 当前学期调课记录随码导出，其它学期的记录不带出；move 上保存的个人备注覆盖也要清掉
        assertEquals(listOf("m1"), bundle.courseWeekMoves.map { it.id })
        assertNull(bundle.courseWeekMoves.single().targetNote)
        assertEquals("m1", bundle.courses.single { it.isManual }.rescheduleMoveId)
        assertEquals("", bundle.courses.single { !it.isManual }.rescheduleMoveId)
        // 学号密码等本来就不在模型里；教师/教室/节次等课表必需字段仍保留
        assertEquals("王老师", bundle.courses.first().teacher)
        assertEquals("教学楼203", bundle.courses.first().location)

        // 编解码往返仍可解析
        val codec = Json { prettyPrint = false; ignoreUnknownKeys = true; encodeDefaults = false }
        val decoded = codec.decodeFromString(
            ScheduleShareBundle.serializer(),
            codec.encodeToString(ScheduleShareBundle.serializer(), bundle)
        )
        assertEquals("m1", decoded.courseWeekMoves.single().id)
        assertNull(decoded.courseWeekMoves.single().targetNote)
    }

    @Test
    fun importingNewShareBundleKeepsMovesSoTheMovedWeekIsRebuiltAfterNextSync() {
        val move = sampleMove("m1")
        val baseline = CourseItem(
            id = "", name = "船舶原理", teacher = "王老师", location = "教学楼203",
            dayOfWeek = 4, startSection = 5, endSection = 6, weeks = (1..16).filter { it != 5 },
            isManual = false
        )
        val movedCopy = CourseItem(
            id = "", name = "船舶原理", teacher = "王老师", location = "教学楼203",
            dayOfWeek = 6, startSection = 5, endSection = 6, weeks = listOf(5),
            isManual = true, rescheduleMoveId = "m1"
        )
        val bundle = ScheduleShareBundle(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = "2025-09-01",
            totalWeeks = 19,
            academicYearLabel = "2025-2026 第一学期",
            courses = listOf(baseline, movedCopy),
            courseWeekMoves = listOf(move)
        )
        val current = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "mine", name = "我的旧课", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = listOf(1)
                )
            ),
            settings = AppSettings(
                semesterStartDate = "2024-09-02",
                lastSyncYearCode = "2024-2025",
                lastSyncSemesterCode = "1",
                courseWeekMoves = listOf(sampleMove("old"))
            )
        )

        val imported = applyScheduleShareBundle(current, bundle)

        assertEquals(listOf("船舶原理", "船舶原理"), imported.courses.map { it.name })
        assertTrue(imported.courses.none { it.id == "mine" })
        assertEquals("m1", imported.courses.single { it.isManual }.rescheduleMoveId)
        assertEquals("2025-09-01", imported.settings.semesterStartDate)
        assertEquals(listOf("m1"), imported.settings.courseWeekMoves.map { it.id })

        // 接收方之后同步同一学期：move 仍能匹配，第 5 周只出现一份调课后的副本
        val newScope = CourseTermScope(yearCode = "2025-2026", semesterCode = "1", startDate = "2025-09-01")
        val (applicable, otherTerms) = partitionCourseWeekMovesForTerm(imported.settings.courseWeekMoves, newScope)
        assertEquals(listOf("m1"), applicable.map { it.id })
        assertTrue(otherTerms.isEmpty())
        val freshBaseline = sourceCourseForShare()
        val applied = applyCourseWeekMoves(listOf(freshBaseline), applicable)
        val weekFive = applied.syncedCourses + applied.generatedCourses
        assertEquals(1, weekFive.count { 5 in it.weeks })
        assertEquals(6, weekFive.single { 5 in it.weeks }.dayOfWeek)
        assertEquals("m1", weekFive.single { 5 in it.weeks }.rescheduleMoveId)
    }

    private fun sourceCourseForShare() = CourseItem(
        id = "fresh-src", name = "船舶原理", teacher = "王老师", location = "教学楼203",
        dayOfWeek = 4, startSection = 5, endSection = 6, weeks = (1..16).toList(), isManual = false
    )

    @Test
    fun legacyShareCodeWithoutMovesStillParsesAndDanglingMoveIdsAreCleared() {
        // v3.7.1 旧分享码：没有 courseWeekMoves，但副本带 rescheduleMoveId
        val oldCode = """{"campus":"HUGUANG","semesterStartDate":"2026-08-31","totalWeeks":20,"academicYearLabel":"2026-2027 第一学期","courses":[{"id":"","name":"船舶原理","dayOfWeek":6,"startSection":5,"endSection":6,"weeks":[5],"isManual":true,"rescheduleMoveId":"gone"}]}"""
        val codec = Json { prettyPrint = false; ignoreUnknownKeys = true; encodeDefaults = false }
        val bundle = codec.decodeFromString(ScheduleShareBundle.serializer(), oldCode)
        assertTrue(bundle.courseWeekMoves.isEmpty())

        val imported = applyScheduleShareBundle(AppDataSnapshot(), bundle)

        val copy = imported.courses.single()
        assertTrue(copy.isManual)
        // 悬空 move 引用清空：副本降级为普通手工课，下一次同步不会再被当成“待重建副本”丢掉
        assertEquals("", copy.rescheduleMoveId)
        assertTrue(imported.settings.courseWeekMoves.isEmpty())
    }

    @Test
    fun backupSummaryDistinguishesSettingsOnlyFromRealAcademicContent() {
        val settingsOnly = AppDataSnapshot(settings = AppSettings(reminderEnabled = true)).backupContentSummary()
        assertTrue(settingsOnly.isSettingsOnly)
        assertTrue(settingsOnly.hasNoAcademicData)
        assertEquals(0, settingsOnly.totalAcademicCount)
        assertTrue(settingsOnly.isRecoverable)
        assertEquals("仅含个性化设置（无课表/实践/成绩/等级考/考试/作业）", settingsOnly.summaryText())

        val practiceOnly = AppDataSnapshot(
            practiceCourses = listOf(PracticeCourseItem(name = "海洋认识实习"))
        ).backupContentSummary()
        assertFalse(practiceOnly.isSettingsOnly)
        assertEquals(1, practiceOnly.practiceCourseCount)
        assertTrue(practiceOnly.isRecoverable)

        val empty = AppDataSnapshot().backupContentSummary()
        assertTrue(empty.hasNoAcademicData)
        assertFalse(empty.isSettingsOnly)
        assertFalse(empty.isRecoverable)
    }

    // ==================== D1：分享码导入基线 / S1 示例态判定（经纯同步计划串联） ====================

    private fun termCourse(
        id: String,
        name: String,
        location: String = "合成楼101",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = (1..16).toList(),
        teacher: String = "合成老师",
        isManual: Boolean = false
    ) = CourseItem(
        id = id, name = name, teacher = teacher, location = location,
        dayOfWeek = day, startSection = start, endSection = end, weeks = weeks, isManual = isManual
    )

    @Test
    fun importedShareBaselineFirstTermSwitchSyncIsSilentAndNextSyncRecordsRealChange() {
        val oldTerm = AppSettings(
            semesterStartDate = "2024-09-02",
            totalWeeks = 20,
            academicYearLabel = "2024-2025 第一学期",
            lastSyncYearCode = "2024-2025",
            lastSyncSemesterCode = "1"
        )
        val prior = AppDataSnapshot(
            courses = listOf(termCourse("mine-old", "我的旧学期课", location = "旧楼101")),
            settings = oldTerm
        )
        val bundle = ScheduleShareBundle(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = "2025-09-01",
            totalWeeks = 20,
            academicYearLabel = "2025-2026 第一学期",
            courses = listOf(
                termCourse("", "同学课A", location = "同学楼101", day = 2, start = 3, end = 4),
                termCourse("", "同学课B", location = "同学楼202", day = 4, start = 5, end = 6)
            )
        )
        val imported = applyScheduleShareBundle(prior, bundle)
        assertTrue(imported.settings.importedShareBaseline)
        assertFalse(imported.settings.demoDataActive)
        assertTrue(imported.syncEvents.isEmpty())
        // 导入不改接收方旧的教务学期代码 → 首次同步新学期会被 didTermSwitch 判为切学期。
        assertEquals("2024-2025", imported.settings.lastSyncYearCode)
        assertFalse("导入的同班课表不能作为旧学期归档", imported.hasArchivableTimetable())

        val ownCourses = listOf(
            termCourse("own-1", "自己的课A", location = "自己楼101", day = 1, start = 1, end = 2, teacher = "自己老师"),
            termCourse("own-2", "自己的课B", location = "自己楼202", day = 3, start = 5, end = 6, teacher = "自己老师")
        )
        val first = planReplaceSyncedCourses(
            current = imported,
            courses = ownCourses,
            semesterStartDate = "2025-09-01",
            totalWeeks = 20,
            academicYearLabel = "2025-2026 第一学期",
            yearCode = "2025-2026",
            semesterCode = "1",
            detectedCampusId = null,
            practiceCourses = emptyList(),
            syncEpochMs = 100_000L,
            nowLabel = "09-01 09:00"
        )
        val afterFirst = first.snapshot
        assertTrue("导入后首次真实同步不得产生「同学课表→自己课表」差异事件", afterFirst.syncEvents.isEmpty())
        assertTrue("跨学期首次同步也不得把导入课表归档", afterFirst.archivedTimetables.isEmpty())
        assertFalse("首次同步提交后基线标记必须清零", afterFirst.settings.importedShareBaseline)
        assertFalse(afterFirst.settings.demoDataActive)
        // 第 10 轮合并回归：真实课表同步必须同时推进总同步时刻与课表新鲜度时刻（applySyncedCoursesSettings 接线）。
        assertEquals("首次课表同步推进总同步时刻", 100_000L, afterFirst.settings.lastSyncEpochMs)
        assertEquals("09-01 09:00", afterFirst.settings.lastSyncTime)
        assertEquals("首次课表同步推进课表新鲜度时刻", 100_000L, afterFirst.settings.lastCoursesSyncEpochMs)
        assertEquals("2025-2026", afterFirst.settings.lastSyncYearCode)
        assertEquals("1", afterFirst.settings.lastSyncSemesterCode)
        assertEquals(listOf("自己的课A", "自己的课B"), afterFirst.courses.map { it.name })
        assertFalse("导入基线首次同步不作为普通切学期去抑制后续考试历史", first.suppressExamHistoryForTermSwitch)

        val secondCourses = listOf(
            ownCourses[0].copy(id = "own-1-new", location = "自己楼101-新"),
            ownCourses[1].copy(id = "own-2-new")
        )
        val second = planReplaceSyncedCourses(
            current = afterFirst,
            courses = secondCourses,
            semesterStartDate = "2025-09-01",
            totalWeeks = 20,
            academicYearLabel = "2025-2026 第一学期",
            yearCode = "2025-2026",
            semesterCode = "1",
            detectedCampusId = null,
            practiceCourses = emptyList(),
            syncEpochMs = 200_000L,
            nowLabel = "09-02 09:00"
        )
        assertEquals("标记清零后第二次同步的真实变化必须正常记录", 1, second.snapshot.syncEvents.size)
        assertEquals("第二次课表同步推进课表新鲜度时刻", 200_000L, second.snapshot.settings.lastCoursesSyncEpochMs)
        assertEquals(200_000L, second.snapshot.settings.lastSyncEpochMs)
        val event = second.snapshot.syncEvents.single()
        assertEquals(SyncEventKinds.COURSE, event.kind)
        assertEquals(1, event.changes.size)
        assertEquals(SyncChangeKinds.COURSE_LOCATION, event.changes.single().kind)
        assertEquals("自己的课A", event.changes.single().title)
        assertEquals("上课地点：自己楼101 → 自己楼101-新", event.changes.single().detail)
        assertTrue(second.snapshot.archivedTimetables.isEmpty())
        assertEquals(listOf("自己的课A", "自己的课B"), second.snapshot.courses.map { it.name })
        assertFalse(second.snapshot.settings.importedShareBaseline)
    }

    @Test
    fun importedShareBaselineSameTermFirstSyncIsSilentAndNextSyncRecordsRealChange() {
        val term = AppSettings(
            semesterStartDate = "2025-09-01",
            totalWeeks = 20,
            academicYearLabel = "2025-2026 第一学期",
            lastSyncYearCode = "2025-2026",
            lastSyncSemesterCode = "1"
        )
        val prior = AppDataSnapshot(courses = listOf(termCourse("mine", "我的课", location = "旧楼")), settings = term)
        val bundle = ScheduleShareBundle(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = "2025-09-01",
            totalWeeks = 20,
            academicYearLabel = "2025-2026 第一学期",
            courses = listOf(termCourse("", "同学课", location = "同学楼", day = 2, start = 3, end = 4))
        )
        val imported = applyScheduleShareBundle(prior, bundle)
        val own = listOf(termCourse("own-src", "自己的课", location = "自己楼101", day = 2, start = 3, end = 4, weeks = (1..12).toList()))
        val first = planReplaceSyncedCourses(
            imported, own, "2025-09-01", 20, "2025-2026 第一学期", "2025-2026", "1",
            null, emptyList(), 50_000L, "09-01 09:00"
        )
        assertTrue(first.snapshot.syncEvents.isEmpty())
        assertTrue(first.snapshot.archivedTimetables.isEmpty())
        assertFalse(first.suppressExamHistoryForTermSwitch)
        assertFalse(first.snapshot.settings.importedShareBaseline)

        // 再同步一次无变化（随机 id 换新）不产生事件。
        val unchanged = planReplaceSyncedCourses(
            first.snapshot, listOf(own.single().copy(id = "own-new-id")), "2025-09-01", 20,
            "2025-2026 第一学期", "2025-2026", "1", null, emptyList(), 60_000L, "09-02 09:00"
        )
        assertTrue(unchanged.snapshot.syncEvents.isEmpty())

        // 第二次真实改动（周次 1-12 → 1-16）正常记录一条周次变化。
        val changed = planReplaceSyncedCourses(
            unchanged.snapshot, listOf(own.single().copy(id = "own-again", weeks = (1..16).toList())), "2025-09-01", 20,
            "2025-2026 第一学期", "2025-2026", "1", null, emptyList(), 70_000L, "09-03 09:00"
        )
        assertEquals(1, changed.snapshot.syncEvents.size)
        val event = changed.snapshot.syncEvents.single()
        assertEquals(SyncEventKinds.COURSE, event.kind)
        assertEquals(SyncChangeKinds.COURSE_WEEKS, event.changes.single().kind)
    }

    @Test
    fun demoDataWithRenamedTermLabelDoesNotLeakIntoHistoryOrArchiveAfterRealSync() {
        val demoSettings = AppSettings(
            semesterStartDate = "2026-08-31",
            totalWeeks = 20,
            academicYearLabel = "2026-2027 第一学期", // 用户在示例态里把学期名改成了真实名称
            lastSyncYearCode = "2026-2027",
            lastSyncSemesterCode = "1",
            demoDataActive = true
        )
        val demo = AppDataSnapshot(
            courses = listOf(termCourse("demo-1", "高等数学A(上)", location = "示例楼101", teacher = "示例老师")),
            settings = demoSettings
        )
        val realCourses = listOf(termCourse("real-1", "真实课A", location = "真实楼101", day = 2, start = 3, end = 4, teacher = "真实老师"))

        val sameTerm = planReplaceSyncedCourses(
            demo, realCourses, "2026-08-31", 20, "2026-2027 第一学期", "2026-2027", "1",
            null, emptyList(), 300_000L, "09-01 08:00"
        )
        assertTrue("示例中改学期名后首次真实同步不得把示例课记为差异", sameTerm.snapshot.syncEvents.isEmpty())
        assertTrue("示例态不得被归档", sameTerm.snapshot.archivedTimetables.isEmpty())
        assertFalse(sameTerm.snapshot.settings.demoDataActive)
        assertEquals(listOf("真实课A"), sameTerm.snapshot.courses.map { it.name })

        // 示例中改学期名 + 跨学期：既不能产生差异事件，也不能把示例课表归档成旧学期。
        val nextTerm = planReplaceSyncedCourses(
            demo, realCourses, "2027-02-22", 20, "2026-2027 第二学期", "2026-2027", "2",
            null, emptyList(), 301_000L, "02-22 08:00"
        )
        assertTrue("示例中改学期名且跨学期不得产生差异事件", nextTerm.snapshot.syncEvents.isEmpty())
        assertTrue("示例中改学期名且跨学期不得归档", nextTerm.snapshot.archivedTimetables.isEmpty())
    }

    @Test
    fun regularRealTermSwitchStillRecordsTermEventAndArchivesOldTimetable() {
        val prevSettings = AppSettings(
            semesterStartDate = "2024-09-02",
            totalWeeks = 20,
            academicYearLabel = "2024-2025 第一学期",
            lastSyncYearCode = "2024-2025",
            lastSyncSemesterCode = "1"
        )
        val current = AppDataSnapshot(courses = listOf(termCourse("old", "旧学期课")), settings = prevSettings)
        val nextCourses = listOf(termCourse("new", "新学期课", day = 3, start = 5, end = 6))
        val plan = planReplaceSyncedCourses(
            current, nextCourses, "2025-02-24", 20, "2024-2025 第二学期", "2024-2025", "2",
            null, emptyList(), 400_000L, "02-24 09:00"
        )
        assertEquals(1, plan.snapshot.syncEvents.size)
        assertEquals(SyncEventKinds.TERM, plan.snapshot.syncEvents.single().kind)
        assertTrue(plan.suppressExamHistoryForTermSwitch)
        assertEquals(1, plan.snapshot.archivedTimetables.size)
        val archive = plan.snapshot.archivedTimetables.single()
        assertEquals("2024-2025", archive.yearCode)
        assertEquals("1", archive.semesterCode)
        assertEquals(listOf("旧学期课"), archive.courses.map { it.name })
        assertEquals(listOf("新学期课"), plan.snapshot.courses.map { it.name })
        assertFalse(plan.snapshot.settings.importedShareBaseline)
    }

    @Test
    fun demoStateSkipsUndoSnapshotBeforeBulkOverwriteWhileRealStateKeepsIt() {
        assertTrue(
            "真实数据/清空前的批量覆盖仍写单槽撤销快照",
            shouldSaveUndoSnapshotBeforeBulkOverwrite(AppDataSnapshot())
        )
        assertFalse(
            "示例态（退出示例/再次加载示例）不得覆盖真实数据撤销槽",
            shouldSaveUndoSnapshotBeforeBulkOverwrite(AppDataSnapshot(settings = AppSettings(demoDataActive = true)))
        )
        assertTrue(
            "非示例态（含分享码导入基线）保持原行为",
            shouldSaveUndoSnapshotBeforeBulkOverwrite(AppDataSnapshot(settings = AppSettings(importedShareBaseline = true)))
        )
    }
}
