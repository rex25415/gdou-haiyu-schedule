package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.MAX_ARCHIVED_TIMETABLES
import io.github.rex25415.haiyu.schedule.data.archiveTermDisplayLabel
import io.github.rex25415.haiyu.schedule.data.buildArchiveOnTermSwitch
import io.github.rex25415.haiyu.schedule.data.didTermSwitch
import io.github.rex25415.haiyu.schedule.data.hasArchivableTimetable
import io.github.rex25415.haiyu.schedule.data.resolveArchivedTimetablesForRestore
import io.github.rex25415.haiyu.schedule.data.sameArchivedSemester
import io.github.rex25415.haiyu.schedule.data.upsertArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.backupContentSummary
import io.github.rex25415.haiyu.schedule.model.hasRecoverableBackupContent
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableArchiveTest {

    private fun settings(
        label: String = "2025-2026 第一学期",
        year: String = "2025-2026",
        sem: String = "1",
        start: String = "2025-09-01",
        campus: GdouCampus = GdouCampus.HUGUANG,
        totalWeeks: Int = 20,
        lastSyncTime: String = "12-18 10:00"
    ) = AppSettings(
        academicYearLabel = label,
        lastSyncYearCode = year,
        lastSyncSemesterCode = sem,
        semesterStartDate = start,
        campus = campus,
        totalWeeks = totalWeeks,
        lastSyncTime = lastSyncTime
    )

    private val nextTerm = settings(
        label = "2025-2026 第二学期",
        year = "2025-2026",
        sem = "2",
        start = "2026-02-23"
    )

    private fun course(
        id: String = "c1",
        name: String = "海洋科学导论",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = (1..16).toList(),
        location: String = "钟海楼0203",
        teacher: String = "张老师",
        isManual: Boolean = false,
        moveId: String = ""
    ) = CourseItem(
        id = id,
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks,
        isManual = isManual,
        rescheduleMoveId = moveId
    )

    private fun exam(id: String = "e1", name: String = "海洋科学导论", isManual: Boolean = false, isDemo: Boolean = false) = ExamItem(
        id = id,
        academicYear = "2025-2026",
        semester = "第一学期",
        courseName = name,
        examTimeRaw = "2026-01-08(09:00-11:00)",
        location = "广学楼101",
        seatNumber = "18",
        examType = "期末考试",
        isManual = isManual,
        isDemo = isDemo
    )

    private fun move(id: String = "m1") = CourseWeekMove(
        id = id,
        sourceName = "海洋科学导论",
        sourceDayOfWeek = 1,
        sourceStartSection = 1,
        sourceEndSection = 2,
        sourceWeek = 5,
        targetWeek = 5,
        targetDayOfWeek = 3,
        targetStartSection = 7,
        targetEndSection = 8,
        targetLocation = "实验楼301",
        noteSuffix = "第5周临时调课",
        scopeYearCode = "2025-2026",
        scopeSemesterCode = "1",
        scopeSemesterStartDate = "2025-09-01"
    )

    private fun archive(
        id: String = "a1",
        year: String = "2024-2025",
        sem: String = "1",
        label: String = "2024-2025 第一学期",
        savedAt: Long = 100L,
        start: String = "2024-09-02",
        courses: List<CourseItem> = listOf(course())
    ) = ArchivedTimetable(
        id = id,
        yearCode = year,
        semesterCode = sem,
        academicYearLabel = label,
        savedAtMs = savedAt,
        lastSyncTime = "10-01 09:00",
        semesterStartDate = start,
        totalWeeks = 20,
        campus = GdouCampus.HUGUANG,
        courses = courses
    )

    // ==================== buildArchiveOnTermSwitch ====================

    @Test
    fun termSwitchArchivesOldEffectiveTimetableWithMovesPracticeAndExams() {
        val oldMove = move("m1")
        val baselineTrimmed = course(
            id = "base", weeks = (1..16).filter { it != 5 }
        )
        val movedCopy = course(
            id = "copy", day = 3, start = 7, end = 8, weeks = listOf(5),
            location = "实验楼301", isManual = true, moveId = "m1"
        )
        val manual = course(id = "manual", name = "我的自习", day = 5, start = 9, end = 10, isManual = true)
        val practice = PracticeCourseItem(
            id = "p1", name = "海洋认识实习", teacher = "李老师", weeksText = "第17周", weeks = listOf(17), credit = "1.0"
        )
        val oldExam = exam(id = "e1")
        val previous = AppDataSnapshot(
            courses = listOf(baselineTrimmed, movedCopy, manual),
            practiceCourses = listOf(practice),
            exams = listOf(oldExam),
            settings = settings(
                campus = GdouCampus.HAIBIN,
                totalWeeks = 19,
                lastSyncTime = "12-18 10:00"
            ).copy(courseWeekMoves = listOf(oldMove))
        )
        // 新学期的调课作用域不同但旧 settings.courseWeekMoves 应原样保留
        val nextSettings = nextTerm.copy(campus = GdouCampus.HAIBIN)

        val built = buildArchiveOnTermSwitch(previous, nextSettings, nowMs = 123_456L)

        assertNotNull(built)
        built!!
        assertEquals("archive-123456", built.id)
        assertEquals(123_456L, built.savedAtMs)
        // 旧学期的身份 / 校历信息
        assertEquals("2025-2026", built.yearCode)
        assertEquals("1", built.semesterCode)
        assertEquals("2025-2026 第一学期", built.academicYearLabel)
        assertEquals("2025-09-01", built.semesterStartDate)
        assertEquals(19, built.totalWeeks)
        assertEquals(GdouCampus.HAIBIN, built.campus)
        assertEquals("12-18 10:00", built.lastSyncTime)
        // effective 数据原样留存（含单周调课后的基线 + 副本 + 手工课 + 原始 moves）
        assertEquals(previous.courses, built.courses)
        assertEquals(listOf("base", "copy", "manual"), built.courses.map { it.id })
        assertEquals(listOf(5), built.courses.single { it.id == "copy" }.weeks)
        assertEquals(listOf(oldMove), built.courseWeekMoves)
        assertEquals(previous.practiceCourses, built.practiceCourses)
        assertEquals(previous.exams, built.exams)
    }

    @Test
    fun firstSyncDemoScheduleAndManualOnlyOldDataAreNotArchived() {
        assertFalse(AppDataSnapshot(settings = settings()).hasArchivableTimetable())
        // 首次同步：旧数据为空，即使新学期设置不同也不档案
        assertNull(
            buildArchiveOnTermSwitch(
                AppDataSnapshot(settings = settings()),
                nextTerm,
                nowMs = 1000L
            )
        )
        // 示例课表（持久化标记 demoDataActive=true；仅标签不再推断）→ 真实课表：不档案
        val demo = AppDataSnapshot(
            courses = listOf(course(name = "示例课1"), course(name = "示例课2", day = 2)),
            exams = listOf(exam(name = "示例考试 [示例]").copy(isDemo = true)),
            settings = settings(label = "湖光校区示例课表", year = "2025-2026", sem = "1", start = "2025-09-01")
                .copy(demoDataActive = true)
        )
        assertFalse(demo.hasArchivableTimetable())
        assertNull(buildArchiveOnTermSwitch(demo, nextTerm, nowMs = 1000L))
        // 纯手工旧数据（只有手工课/手工考试，没有真实教务课表/实践/考试）：不档案
        val manualOnly = AppDataSnapshot(
            courses = listOf(course(id = "m", isManual = true)),
            exams = listOf(exam(id = "e", isManual = true)),
            settings = settings()
        )
        assertFalse(manualOnly.hasArchivableTimetable())
        assertNull(buildArchiveOnTermSwitch(manualOnly, nextTerm, nowMs = 1000L))
        // 同一学期重复同步（未切学期）：不档案
        val sameTermPrevious = AppDataSnapshot(
            courses = listOf(course()),
            settings = settings().copy(courseWeekMoves = listOf(move()))
        )
        assertFalse(didTermSwitch(sameTermPrevious.settings, settings()))
        assertNull(buildArchiveOnTermSwitch(sameTermPrevious, settings(), nowMs = 1000L))
    }

    @Test
    fun demoFlagWithRenamedLabelAndImportedShareBaselineAreNotArchived() {
        // S1：示例中把学期名改成真实名称，demoDataActive 仍然阻止归档（只认持久化标记，不再读可编辑标签）。
        val renamedDemo = AppDataSnapshot(
            courses = listOf(course(name = "示例课1"), course(name = "示例课2", day = 2)),
            settings = settings(label = "2025-2026 第一学期").copy(demoDataActive = true)
        )
        assertTrue("该示例快照的学期代码确实与下一学期不同", didTermSwitch(renamedDemo.settings, nextTerm))
        assertFalse(renamedDemo.hasArchivableTimetable())
        assertNull(buildArchiveOnTermSwitch(renamedDemo, nextTerm, nowMs = 7000L))

        // demoDataActive=false 且 label 正常：保持原行为，真实教务课表跨学期仍归档。
        val real = AppDataSnapshot(courses = listOf(course()), settings = settings())
        assertTrue(real.hasArchivableTimetable())
        val realArchive = buildArchiveOnTermSwitch(real, nextTerm, nowMs = 7100L)
        assertNotNull(realArchive)
        assertEquals(listOf("海洋科学导论"), realArchive!!.courses.map { it.name })

        // D1：分享码导入的同学课表基线（importedShareBaseline=true）即使旧代码 → 新学期也不得归档。
        val imported = AppDataSnapshot(
            courses = listOf(course(name = "同学课1"), course(name = "同学课2", day = 2)),
            settings = settings().copy(importedShareBaseline = true)
        )
        assertTrue(didTermSwitch(imported.settings, nextTerm))
        assertFalse(imported.hasArchivableTimetable())
        assertNull(buildArchiveOnTermSwitch(imported, nextTerm, nowMs = 7200L))
        // 标记清回 false 后，同样内容的真实基线跨学期恢复正常归档（下一次真实同步）。
        val afterFirstSync = imported.copy(settings = imported.settings.copy(importedShareBaseline = false))
        assertTrue(afterFirstSync.hasArchivableTimetable())
        assertNotNull(buildArchiveOnTermSwitch(afterFirstSync, nextTerm, nowMs = 7300L))
    }

    @Test
    fun practiceOnlyOrExamOnlyOldTimetableStillArchivesOnTermSwitch() {
        val practiceOnly = AppDataSnapshot(
            practiceCourses = listOf(PracticeCourseItem(id = "p", name = "金工实习")),
            settings = settings()
        )
        assertTrue(practiceOnly.hasArchivableTimetable())
        val fromPractice = buildArchiveOnTermSwitch(practiceOnly, nextTerm, nowMs = 2000L)
        assertNotNull(fromPractice)
        assertEquals(1, fromPractice!!.practiceCourses.size)
        assertTrue(fromPractice.courses.isEmpty())

        val examOnly = AppDataSnapshot(
            exams = listOf(exam(id = "e1"), exam(id = "e2", name = "大学英语")),
            settings = settings()
        )
        assertTrue(examOnly.hasArchivableTimetable())
        val fromExam = buildArchiveOnTermSwitch(examOnly, nextTerm, nowMs = 3000L)
        assertNotNull(fromExam)
        assertEquals(2, fromExam!!.exams.size)

        // 只有示例考试（isDemo=true）不算真实旧数据
        val demoExamOnly = AppDataSnapshot(
            exams = listOf(exam(isDemo = true)),
            settings = settings()
        )
        assertFalse(demoExamOnly.hasArchivableTimetable())
        assertNull(buildArchiveOnTermSwitch(demoExamOnly, nextTerm, nowMs = 4000L))
    }

    @Test
    fun legacySettingsWithoutCodesFallBackToLabelOrStartDate() {
        // 旧数据没有 yearCode/semesterCode：只改了开学日期（标签相同）也应识别为切学期并保留旧开学日
        val legacyPrevious = AppDataSnapshot(
            courses = listOf(course()),
            settings = settings(year = "", sem = "", start = "2025-09-01")
        )
        val legacyNext = settings(year = "", sem = "", start = "2025-09-08", label = "2025-2026 第一学期")
        assertTrue(didTermSwitch(legacyPrevious.settings, legacyNext))
        val built = buildArchiveOnTermSwitch(legacyPrevious, legacyNext, nowMs = 5000L)
        assertNotNull(built)
        built!!
        assertEquals("", built.yearCode)
        assertEquals("", built.semesterCode)
        assertEquals("2025-09-01", built.semesterStartDate)
        assertEquals("2025-2026 第一学期", built.academicYearLabel)

        // 无代码无标签的旧数据：只靠开学日也能判定切学期
        val barePrevious = AppDataSnapshot(
            courses = listOf(course()),
            settings = settings(year = "", sem = "", label = "", start = "2025-09-01")
        )
        val bareNext = settings(year = "", sem = "", label = "", start = "2026-02-23")
        val bareBuilt = buildArchiveOnTermSwitch(barePrevious, bareNext, nowMs = 6000L)
        assertNotNull(bareBuilt)
        assertEquals("2025-09-01", bareBuilt!!.semesterStartDate)
    }

    // ==================== upsertArchivedTimetable ====================

    @Test
    fun upsertDeduplicatesSameSemesterByCodesAndMovesItToFront() {
        val a = archive(id = "a", year = "2024-2025", sem = "1", label = "2024-2025 第一学期", savedAt = 100L)
        val b = archive(id = "b", year = "2024-2025", sem = "2", label = "2024-2025 第二学期", savedAt = 300L, start = "2025-02-24")
        val c = archive(id = "c", year = "2025-2026", sem = "1", label = "2025-2026 第一学期", savedAt = 200L, start = "2025-09-01")
        val existing = listOf(a, b, c)

        // 同一学期（yearCode+semesterCode 相同）再次留存：替换旧 A，不产生重复
        val newA = a.copy(id = "a-new", savedAtMs = 400L, courses = listOf(course(id = "new-course")))
        val updated = upsertArchivedTimetable(existing, newA)

        assertEquals(3, updated.size)
        assertEquals(listOf("a-new", "b", "c"), updated.map { it.id })
        assertEquals(400L, updated.first().savedAtMs)
        assertEquals(listOf("new-course"), updated.first().courses.map { it.id })
        assertEquals(1, updated.count { it.yearCode == "2024-2025" && it.semesterCode == "1" })
    }

    @Test
    fun upsertMatchesLegacyArchivesByLabelOrStartDateWhenCodesMissing() {
        // 旧档案没有代码，仅有标签+开学日；新档案带代码但同一学期 → 应视为同一学期并替换
        val legacy = archive(
            id = "legacy", year = "", sem = "", label = "2025-2026 第一学期", savedAt = 100L, start = "2025-09-01"
        )
        val withCodes = archive(
            id = "with-codes", year = "2025-2026", sem = "1", label = "2025-2026 第一学期", savedAt = 200L, start = "2025-09-01"
        )
        assertTrue(sameArchivedSemester(legacy, withCodes))
        val merged = upsertArchivedTimetable(listOf(legacy), withCodes)
        assertEquals(listOf("with-codes"), merged.map { it.id })

        // 两边都没标签：回退开学日（归一化到周一）匹配
        val dateOnlyOld = archive(id = "d-old", year = "", sem = "", label = "", savedAt = 100L, start = "2025-09-01")
        val dateOnlyNew = archive(id = "d-new", year = "", sem = "", label = "", savedAt = 300L, start = "2025-09-01")
        assertTrue(sameArchivedSemester(dateOnlyOld, dateOnlyNew))
        assertEquals(listOf("d-new"), upsertArchivedTimetable(listOf(dateOnlyOld), dateOnlyNew).map { it.id })

        // 两边都有代码且代码不同：即使标签相同也不合并（代码优先）
        val codeA = archive(id = "ca", year = "2024-2025", sem = "1", label = "同名标签", start = "2024-09-02")
        val codeB = archive(id = "cb", year = "2025-2026", sem = "1", label = "同名标签", start = "2025-09-01")
        assertFalse(sameArchivedSemester(codeA, codeB))
        assertEquals(2, upsertArchivedTimetable(listOf(codeA), codeB).size)
    }

    @Test
    fun upsertEvictsOldestWhenExceedingMaxCount() {
        var history: List<ArchivedTimetable> = emptyList()
        // 默认上限 16：17 个不同学期只留最新 16 个
        for (i in 1..17) {
            history = upsertArchivedTimetable(
                history,
                archive(
                    id = "s$i", year = "20${10 + i}-20${11 + i}", sem = "1",
                    label = "term-$i", savedAt = i * 100L, start = "20${10 + i}-09-01"
                )
            )
        }
        assertEquals(MAX_ARCHIVED_TIMETABLES, history.size)
        assertEquals(16, history.size)
        assertEquals("s17", history.first().id)
        assertEquals("s2", history.last().id)
        assertTrue(history.none { it.id == "s1" })

        // 自定义上限：只留最新 2 个
        var small: List<ArchivedTimetable> = emptyList()
        for (i in 1..4) {
            small = upsertArchivedTimetable(
                small,
                archive(id = "t$i", year = "202${i}-202${i + 1}", sem = "1", label = "t-$i", savedAt = i * 10L),
                maxCount = 2
            )
        }
        assertEquals(listOf("t4", "t3"), small.map { it.id })
        assertTrue(small.map { it.savedAtMs } == small.map { it.savedAtMs }.sortedDescending())

        // 已有列表中的同学期重复项也会被清理（保留最新保存的那条）
        val dupOld = archive(id = "dup-old", year = "2024-2025", sem = "1", savedAt = 100L)
        val dupNew = archive(id = "dup-new", year = "2024-2025", sem = "1", savedAt = 200L)
        val other = archive(id = "other", year = "2025-2026", sem = "2", savedAt = 300L, start = "2026-02-23")
        val cleaned = upsertArchivedTimetable(listOf(dupOld, dupNew, other), archive(id = "x", year = "2026-2027", sem = "1", savedAt = 400L))
        assertEquals(listOf("x", "other", "dup-new"), cleaned.map { it.id })
    }

    // ==================== 恢复备份与历史档案 ====================

    @Test
    fun restoringOldBackupWithoutArchivesKeepsCurrentArchivesButNewBackupArchivesWin() {
        val current = listOf(archive(id = "current-1"), archive(id = "current-2", year = "2025-2026", sem = "1", savedAt = 200L))
        // 旧版本全量备份：archivedTimetables 解码为空列表 → 保留本机已有档案
        assertEquals(current, resolveArchivedTimetablesForRestore(current, emptyList()))
        // 备份带有档案：采用备份里的档案
        val backupArchives = listOf(archive(id = "backup-1", year = "2023-2024", sem = "2", savedAt = 300L))
        assertEquals(backupArchives, resolveArchivedTimetablesForRestore(current, backupArchives))
        // 本机与备份都为空：仍为空
        assertTrue(resolveArchivedTimetablesForRestore(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun backupSummaryRecognizesArchivesAsAcademicContent() {
        val archivesOnly = AppDataSnapshot(archivedTimetables = listOf(archive()))
        assertTrue(archivesOnly.hasRecoverableBackupContent())
        val summary = archivesOnly.backupContentSummary()
        assertEquals(1, summary.archivedTimetableCount)
        assertFalse(summary.hasNoAcademicData)
        assertFalse(summary.isSettingsOnly)
        assertTrue(summary.isRecoverable)
        assertTrue(summary.summaryText().contains("历史课表 1 个学期"))

        // 没有任何数据时仍为空、不可恢复
        val empty = AppDataSnapshot().backupContentSummary()
        assertEquals(0, empty.archivedTimetableCount)
        assertTrue(empty.hasNoAcademicData)
        assertFalse(empty.isRecoverable)
    }

    // ==================== 序列化兼容与展示标签 ====================

    @Test
    fun archivedTimetableRoundTripsAndOldSnapshotJsonDefaultsToEmptyArchives() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val oldMove = move("m-roundtrip")
        val archive = ArchivedTimetable(
            id = "archive-777",
            yearCode = "2025-2026",
            semesterCode = "1",
            academicYearLabel = "2025-2026 第一学期",
            savedAtMs = 777L,
            lastSyncTime = "12-18 10:00",
            semesterStartDate = "2025-09-01",
            totalWeeks = 19,
            campus = GdouCampus.YANGJIANG,
            courses = listOf(
                course(id = "base-roundtrip", weeks = (1..16).filter { it != 5 }),
                course(id = "copy-roundtrip", day = 3, start = 7, end = 8, weeks = listOf(5), isManual = true, moveId = oldMove.id)
            ),
            practiceCourses = listOf(PracticeCourseItem(id = "p-roundtrip", name = "认识实习", weeksText = "第17周")),
            exams = listOf(exam(id = "e-roundtrip")),
            courseWeekMoves = listOf(oldMove)
        )
        val snapshot = AppDataSnapshot(
            courses = listOf(course()),
            settings = settings(),
            syncEvents = emptyList(),
            archivedTimetables = listOf(archive)
        )
        val encoded = json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val restored = json.decodeFromString(AppDataSnapshot.serializer(), encoded)

        assertEquals(snapshot.archivedTimetables, restored.archivedTimetables)
        val rt = restored.archivedTimetables.single()
        assertEquals(archive, rt)
        assertEquals(2, rt.courses.size)
        assertEquals(listOf(5), rt.courses.single { it.id == "copy-roundtrip" }.weeks)
        assertEquals("m-roundtrip", rt.courses.single { it.id == "copy-roundtrip" }.rescheduleMoveId)
        assertEquals(listOf("p-roundtrip"), rt.practiceCourses.map { it.id })
        assertEquals(listOf("e-roundtrip"), rt.exams.map { it.id })
        assertEquals(listOf(oldMove), rt.courseWeekMoves)
        assertEquals(GdouCampus.YANGJIANG, rt.campus)
        assertEquals(19, rt.totalWeeks)

        // 旧版本 JSON 没有 archivedTimetables 字段：默认空列表，不影响已有字段
        val oldPayload = """{"courses":[],"settings":{"settingsVersion":3,"academicYearLabel":"2025-2026 第一学期"}}"""
        val old = json.decodeFromString(AppDataSnapshot.serializer(), oldPayload)
        assertTrue(old.archivedTimetables.isEmpty())
        assertEquals("2025-2026 第一学期", old.settings.academicYearLabel)
    }

    @Test
    fun archiveDisplayLabelFallsBackFromLabelToCodesToStartDate() {
        assertEquals("2025-2026 第一学期", archive(label = "2025-2026 第一学期").archiveTermDisplayLabel())
        assertEquals(
            "2025-2026 · 第1学期",
            archive(label = "", year = "2025-2026", sem = "1").archiveTermDisplayLabel()
        )
        assertEquals(
            "2025-2026 · 第一学期",
            archive(label = "", year = "2025-2026", sem = "第一学期").archiveTermDisplayLabel()
        )
        assertEquals(
            "2025-09-01 开学",
            archive(label = "", year = "", sem = "", start = "2025-09-01").archiveTermDisplayLabel()
        )
        assertEquals(
            "未命名学期",
            archive(label = "", year = "", sem = "", start = "").archiveTermDisplayLabel()
        )
    }
}
