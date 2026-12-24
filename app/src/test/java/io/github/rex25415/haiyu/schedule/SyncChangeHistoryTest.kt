package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.SyncChangeKinds
import io.github.rex25415.haiyu.schedule.data.SyncEventKinds
import io.github.rex25415.haiyu.schedule.data.applyScheduleShareBundle
import io.github.rex25415.haiyu.schedule.data.appendSyncHistoryEvent
import io.github.rex25415.haiyu.schedule.data.buildCourseSyncHistoryEvent
import io.github.rex25415.haiyu.schedule.data.buildExamSyncHistoryEvent
import io.github.rex25415.haiyu.schedule.data.detectCourseChanges
import io.github.rex25415.haiyu.schedule.data.detectExamChanges
import io.github.rex25415.haiyu.schedule.data.didTermSwitch
import io.github.rex25415.haiyu.schedule.data.summarizeSyncChanges
import io.github.rex25415.haiyu.schedule.data.syncChangeKindLabel
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.SyncHistoryChange
import io.github.rex25415.haiyu.schedule.model.SyncHistoryEvent
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SyncChangeHistoryTest {

    private fun course(
        name: String = "海洋科学导论",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = (1..16).toList(),
        location: String = "钟海楼0203",
        teacher: String = "张老师",
        isManual: Boolean = false,
        moveId: String = "",
        id: String = ""
    ) = CourseItem(
        id = id.ifBlank { UUID.randomUUID().toString() },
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

    private fun exam(
        name: String = "海洋科学导论",
        time: String = "2026-12-28(09:00-11:00)",
        location: String = "广学楼101",
        seat: String = "18",
        type: String = "期末考试",
        year: String = "2026-2027",
        sem: String = "第一学期",
        isManual: Boolean = false,
        isDemo: Boolean = false
    ) = ExamItem(
        id = UUID.randomUUID().toString(),
        academicYear = year,
        semester = sem,
        courseName = name,
        examTimeRaw = time,
        location = location,
        seatNumber = seat,
        examType = type,
        isManual = isManual,
        isDemo = isDemo
    )

    private fun settings(
        label: String = "2025-2026 第一学期",
        year: String = "2025-2026",
        sem: String = "1",
        start: String = "2025-09-01"
    ) = AppSettings(
        academicYearLabel = label,
        lastSyncYearCode = year,
        lastSyncSemesterCode = sem,
        semesterStartDate = start
    )

    // ==================== detectCourseChanges ====================

    @Test
    fun unchangedCoursesProduceNoChangesEvenWithFreshIds() {
        val prev = listOf(course(location = "广学楼101"), course(name = "高等数学", day = 2, start = 3, end = 4, location = "钟海楼0203"))
        val next = prev.map { it.copy(id = UUID.randomUUID().toString()) }
        assertTrue(detectCourseChanges(prev, next).isEmpty())
    }

    @Test
    fun addedAndRemovedCoursesAreReported() {
        val kept = course(name = "海洋科学导论")
        val removed = course(name = "大学物理", day = 2, start = 3, end = 4)
        val added = course(name = "概率论", day = 3, start = 5, end = 6, location = "广学楼302")
        val changes = detectCourseChanges(listOf(kept, removed), listOf(kept.copy(id = UUID.randomUUID().toString()), added))
        assertEquals(2, changes.size)
        val add = changes.single { it.kind == SyncChangeKinds.COURSE_ADDED }
        assertEquals("概率论", add.title)
        assertTrue(add.detail.contains("周三 第5-6节"))
        assertTrue(add.detail.contains("广学楼302"))
        val remove = changes.single { it.kind == SyncChangeKinds.COURSE_REMOVED }
        assertEquals("大学物理", remove.title)
        assertTrue(remove.detail.contains("周二 第3-4节"))
    }

    @Test
    fun locationChangeIsNotReportedAsAddRemove() {
        val changes = detectCourseChanges(
            listOf(course(location = "钟海楼0203")),
            listOf(course(location = "科技楼301"))
        )
        val change = changes.single()
        assertEquals(SyncChangeKinds.COURSE_LOCATION, change.kind)
        assertEquals("海洋科学导论", change.title)
        assertEquals("上课地点：钟海楼0203 → 科技楼301", change.detail)
        assertEquals("钟海楼0203", change.before)
        assertEquals("科技楼301", change.after)
    }

    @Test
    fun timeAndTeacherChangeArePairedByCourseName() {
        val changes = detectCourseChanges(
            listOf(course(day = 1, start = 1, end = 2, teacher = "张老师")),
            listOf(course(day = 3, start = 7, end = 8, teacher = "李老师"))
        )
        assertEquals(2, changes.size)
        assertTrue(changes.none { it.kind == SyncChangeKinds.COURSE_ADDED || it.kind == SyncChangeKinds.COURSE_REMOVED })
        val time = changes.single { it.kind == SyncChangeKinds.COURSE_TIME }
        assertEquals("上课时间：周一 第1-2节 → 周三 第7-8节", time.detail)
        val teacher = changes.single { it.kind == SyncChangeKinds.COURSE_TEACHER }
        assertEquals("任课教师：张老师 → 李老师", teacher.detail)
    }

    @Test
    fun weeksChangeIsReportedOncePerCourseNotPerWeek() {
        val changes = detectCourseChanges(
            listOf(course(weeks = (1..16).toList())),
            listOf(course(weeks = (1..8).toList() + (10..16).toList()))
        )
        val change = changes.single()
        assertEquals(SyncChangeKinds.COURSE_WEEKS, change.kind)
        assertEquals("上课周次：1-16周 → 1-8,10-16周", change.detail)
    }

    @Test
    fun singleWeekRescheduleOverrideCopiesAndManualCoursesDoNotProduceNoise() {
        val baselineBefore = course(weeks = (1..16).filter { it != 5 }, id = "old-base")
        val oldCopy = course(day = 3, start = 7, end = 8, weeks = listOf(5), isManual = true, moveId = "move-1", id = "old-copy")
        val manual = course(name = "我的自习", day = 5, start = 9, end = 10, isManual = true, id = "manual")
        val baselineAfter = course(weeks = (1..16).filter { it != 5 }, id = "new-base")
        val newCopy = course(day = 3, start = 7, end = 8, weeks = listOf(5), isManual = true, moveId = "move-1", id = "new-copy")
        val changes = detectCourseChanges(
            listOf(baselineBefore, oldCopy, manual),
            listOf(baselineAfter, newCopy, manual.copy(id = "manual-still"))
        )
        assertTrue(changes.isEmpty())
    }

    @Test
    fun multipleSectionsOfSameCourseKeepStablePairing() {
        val prev = listOf(
            course(name = "大学英语", day = 1, start = 1, end = 2, weeks = (1..8).toList(), teacher = "王老师"),
            course(name = "大学英语", day = 3, start = 3, end = 4, weeks = (9..16).toList(), teacher = "王老师")
        )
        val next = listOf(
            course(name = "大学英语", day = 1, start = 1, end = 2, weeks = (1..8).toList(), teacher = "王老师"),
            course(name = "大学英语", day = 3, start = 3, end = 4, weeks = (9..16).toList(), teacher = "王老师", location = "新教室")
        )
        val change = detectCourseChanges(prev, next).single()
        assertEquals(SyncChangeKinds.COURSE_LOCATION, change.kind)
        assertEquals("上课地点：钟海楼0203 → 新教室", change.detail)
    }

    // ==================== detectExamChanges ====================

    @Test
    fun unchangedExamsProduceNoChangesEvenWithFreshIds() {
        val prev = listOf(exam())
        val next = listOf(exam())
        assertTrue(detectExamChanges(prev, next).isEmpty())
    }

    @Test
    fun examTimeLocationAndSeatChangesAreReportedSeparately() {
        val changes = detectExamChanges(
            listOf(exam(time = "2026-12-28(09:00-11:00)", location = "广学楼101", seat = "18")),
            listOf(exam(time = "2026-12-29(14:30-16:30)", location = "科技楼301", seat = "20"))
        )
        assertEquals(3, changes.size)
        assertEquals("考试时间：2026-12-28(09:00-11:00) → 2026-12-29(14:30-16:30)", changes.single { it.kind == SyncChangeKinds.EXAM_TIME }.detail)
        assertEquals("考试地点：广学楼101 → 科技楼301", changes.single { it.kind == SyncChangeKinds.EXAM_LOCATION }.detail)
        assertEquals("座位号：18 → 20", changes.single { it.kind == SyncChangeKinds.EXAM_SEAT }.detail)
        assertTrue(changes.all { it.title == "海洋科学导论" })
    }

    @Test
    fun addedAndRemovedExamsAreReportedButManualAndDemoExamsAreIgnored() {
        val changes = detectExamChanges(
            previous = listOf(exam(name = "旧考试"), exam(name = "手工考试", isManual = true), exam(name = "示例考试", isDemo = true)),
            next = listOf(exam(name = "新考试"), exam(name = "手工考试", isManual = true), exam(name = "示例考试", isDemo = true))
        )
        assertEquals(2, changes.size)
        assertEquals("新考试", changes.single { it.kind == SyncChangeKinds.EXAM_ADDED }.title)
        assertEquals("旧考试", changes.single { it.kind == SyncChangeKinds.EXAM_REMOVED }.title)
    }

    // ==================== 事件构建：首次同步 / 学期切换 / 真实变化 ====================

    @Test
    fun firstSyncDoesNotRecordAddedCoursesOrExams() {
        val previous = AppDataSnapshot(settings = settings())
        val nextCourses = listOf(course(name = "A"), course(name = "B", day = 2))
        val nextSettings = settings()
        assertNull(buildCourseSyncHistoryEvent(previous, nextCourses, nextSettings, epochMs = 1000L))

        val examsPrevious = AppDataSnapshot(settings = settings())
        assertNull(
            buildExamSyncHistoryEvent(
                examsPrevious,
                listOf(exam(name = "高数"), exam(name = "英语")),
                epochMs = 1000L
            )
        )
    }

    @Test
    fun demoOrManualOnlyPreviousScheduleIsTreatedAsFirstSync() {
        val demoPrevious = AppDataSnapshot(
            courses = listOf(course(name = "示例课")),
            settings = settings(label = "湖光校区示例课表", year = "2026-2027", start = "2026-08-31")
                .copy(demoDataActive = true)
        )
        assertNull(
            buildCourseSyncHistoryEvent(
                demoPrevious,
                listOf(course(name = "真实课")),
                settings(label = "2026-2027 第一学期", year = "2026-2027", start = "2026-08-31"),
                epochMs = 2000L
            )
        )
        val manualOnly = AppDataSnapshot(
            courses = listOf(course(name = "我的课", isManual = true)),
            settings = settings()
        )
        assertNull(buildCourseSyncHistoryEvent(manualOnly, listOf(course(name = "教务课")), settings(), epochMs = 2000L))
    }

    @Test
    fun demoFlagWithRenamedTermLabelStillCountsAsFirstSyncWhileRealFlagKeepsOldBehavior() {
        // S1：示例中把学期名改成真实名称后，仅靠 label 会漏判；demoDataActive 必须兜住首次同步判定。
        val renamedLabel = settings(label = "2026-2027 第一学期", year = "2026-2027", start = "2026-08-31")
        val renamedDemo = AppDataSnapshot(
            courses = listOf(course(name = "示例课")),
            settings = renamedLabel.copy(demoDataActive = true)
        )
        assertNull(
            buildCourseSyncHistoryEvent(
                renamedDemo,
                listOf(course(name = "真实课")),
                renamedLabel,
                epochMs = 2000L
            )
        )
        // 非示例态（demoDataActive=false）且 label 正常：保持原行为，旧教务基线被整体替换仍记录真实变化。
        val real = renamedDemo.copy(settings = renamedLabel.copy(demoDataActive = false))
        val event = buildCourseSyncHistoryEvent(
            real,
            listOf(course(name = "真实课")),
            renamedLabel,
            epochMs = 2000L
        )
        assertNotNull(event)
        assertEquals(SyncEventKinds.COURSE, event!!.kind)
        assertTrue(event.changes.any { it.kind == SyncChangeKinds.COURSE_REMOVED && it.title == "示例课" })
        assertTrue(event.changes.any { it.kind == SyncChangeKinds.COURSE_ADDED && it.title == "真实课" })
    }

    @Test
    fun importedShareBaselineIsTreatedAsFirstSyncEvenAcrossTermSwitch() {
        val oldTerm = settings(label = "2024-2025 第二学期", year = "2024-2025", sem = "2", start = "2025-02-24")
        val prior = AppDataSnapshot(
            courses = listOf(course(name = "我上学期的课", location = "旧教室")),
            settings = oldTerm
        )
        val bundle = ScheduleShareBundle(
            campus = GdouCampus.HUGUANG,
            semesterStartDate = "2025-09-01",
            totalWeeks = 20,
            academicYearLabel = "2025-2026 第一学期",
            courses = listOf(
                CourseItem(
                    id = "", name = "同学课", teacher = "李老师", location = "同学教室",
                    dayOfWeek = 2, startSection = 3, endSection = 4, weeks = (1..16).toList()
                )
            )
        )
        val imported = applyScheduleShareBundle(prior, bundle)
        assertTrue(imported.settings.importedShareBaseline)
        assertFalse(imported.settings.demoDataActive)
        assertTrue(imported.syncEvents.isEmpty())
        // 接收方仍保留自己旧学期的教务代码：直接同步新学期会被判为切学期。
        val newTerm = settings(label = "2025-2026 第一学期", year = "2025-2026", sem = "1", start = "2025-09-01")
        assertTrue(didTermSwitch(imported.settings, newTerm))
        assertNull(
            buildCourseSyncHistoryEvent(
                imported,
                listOf(course(name = "自己的课", location = "A")),
                newTerm,
                epochMs = 3000L
            )
        )
        // 首次同步成功后标记清零 → 下一次真实改教室仍正常记录一条地点变化。
        val afterFirstSync = imported.copy(
            courses = listOf(course(name = "自己的课", location = "旧教室")),
            settings = newTerm.copy(importedShareBaseline = false, demoDataActive = false)
        )
        val event = buildCourseSyncHistoryEvent(
            afterFirstSync,
            listOf(course(name = "自己的课", location = "新教室")),
            newTerm,
            epochMs = 4000L
        )
        assertNotNull(event)
        assertEquals(SyncEventKinds.COURSE, event!!.kind)
        assertEquals(SyncChangeKinds.COURSE_LOCATION, event.changes.single().kind)
    }

    @Test
    fun realCourseChangeCreatesEventWithSummaryAndTermInfo() {
        val previous = AppDataSnapshot(
            courses = listOf(course(location = "旧教室")),
            settings = settings()
        )
        val nextCourses = listOf(course(location = "新教室"))
        val event = buildCourseSyncHistoryEvent(previous, nextCourses, settings(), epochMs = 5000L)
        assertNotNull(event)
        event!!
        assertEquals(SyncEventKinds.COURSE, event.kind)
        assertEquals(5000L, event.epochMs)
        assertEquals("2025-2026 第一学期", event.termLabel)
        assertEquals("2025-2026", event.yearCode)
        assertEquals("1", event.semesterCode)
        assertEquals(1, event.changes.size)
        assertEquals(SyncChangeKinds.COURSE_LOCATION, event.changes.single().kind)
        assertEquals("发现 1 项变化：地点变更 1", event.summary)
        assertFalse(event.truncated)
    }

    @Test
    fun unchangedSyncCreatesNoEvent() {
        val previous = AppDataSnapshot(courses = listOf(course()), settings = settings())
        assertNull(buildCourseSyncHistoryEvent(previous, listOf(course().copy(id = "fresh")), settings(), epochMs = 3000L))
    }

    @Test
    fun termSwitchRecordsSingleTermEventInsteadOfWholeScheduleDiff() {
        val previous = AppDataSnapshot(
            courses = listOf(course(name = "旧学期课", location = "A")),
            settings = settings(label = "2024-2025 第二学期", year = "2024-2025", sem = "2", start = "2025-02-24")
        )
        val nextSettings = settings(label = "2025-2026 第一学期", year = "2025-2026", sem = "1", start = "2025-09-01")
        val nextCourses = listOf(course(name = "新学期课1"), course(name = "新学期课2", day = 2), course(name = "新学期课3", day = 3))
        val event = buildCourseSyncHistoryEvent(previous, nextCourses, nextSettings, epochMs = 7000L, nextPracticeCount = 2)
        assertNotNull(event)
        event!!
        assertEquals(SyncEventKinds.TERM, event.kind)
        assertEquals("已切换学期并同步课表", event.summary)
        assertEquals(1, event.changes.size)
        val change = event.changes.single()
        assertEquals(SyncChangeKinds.TERM_SYNCED, change.kind)
        assertEquals("新学期课表已同步", change.title)
        assertTrue(change.detail.contains("2025-2026 第一学期"))
        assertTrue(change.detail.contains("课表 3 条"))
        assertTrue(change.detail.contains("实践 2 条"))
        assertEquals("2025-2026", event.yearCode)
        assertEquals("1", event.semesterCode)
    }

    @Test
    fun didTermSwitchUsesCodesWhenPresentAndFallsBackToLabelOrStartDate() {
        assertEquals(
            true,
            didTermSwitch(settings(year = "2024-2025", sem = "1"), settings(year = "2025-2026", sem = "1"))
        )
        // 代码一致时即使标签有微小写法差异也不算切学期
        assertFalse(
            didTermSwitch(
                settings(label = "2025-2026 第一学期", year = "2025-2026", sem = "1"),
                settings(label = "2025-2026学年第一学期", year = "2025-2026", sem = "1")
            )
        )
        // 没有代码时退回标签 / 开学日期
        assertTrue(
            didTermSwitch(
                settings(label = "旧标签", year = "", sem = "", start = "2025-02-24"),
                settings(label = "新标签", year = "", sem = "", start = "2025-09-01")
            )
        )
        assertFalse(
            didTermSwitch(
                settings(label = "同一标签", year = "", sem = "", start = "2025-09-01"),
                settings(label = "同一标签", year = "", sem = "", start = "2025-09-01")
            )
        )
    }

    @Test
    fun examChangesCreateExamEventButOnlyAfterThereWereSyncedExams() {
        val previous = AppDataSnapshot(exams = listOf(exam(location = "旧考场")), settings = settings())
        val event = buildExamSyncHistoryEvent(previous, listOf(exam(location = "新考场")), epochMs = 8000L)
        assertNotNull(event)
        event!!
        assertEquals(SyncEventKinds.EXAM, event.kind)
        assertEquals("发现 1 项变化：考试地点变更 1", event.summary)
        assertEquals(SyncChangeKinds.EXAM_LOCATION, event.changes.single().kind)
        assertEquals("2025-2026 第一学期", event.termLabel)

        // 考试首次出现（上次没有教务考试）不记录
        val noExams = AppDataSnapshot(settings = settings())
        assertNull(buildExamSyncHistoryEvent(noExams, listOf(exam()), epochMs = 8000L))
        // 只有手工/示例考试也不算有旧教务考试
        val manualOnly = AppDataSnapshot(exams = listOf(exam(isManual = true), exam(isDemo = true)), settings = settings())
        assertNull(buildExamSyncHistoryEvent(manualOnly, listOf(exam()), epochMs = 8000L))
    }

    @Test
    fun examEventIsSuppressedForTermSwitchOrDisjointExamTerms() {
        val previous = AppDataSnapshot(exams = listOf(exam(location = "旧考场")), settings = settings())
        assertNull(
            buildExamSyncHistoryEvent(
                previous,
                listOf(exam(location = "新考场")),
                epochMs = 9000L,
                suppressForTermSwitch = true
            )
        )
        val oldTermExam = exam(year = "2024-2025", sem = "第二学期")
        val newTermExam = listOf(exam(year = "2025-2026", sem = "第一学期", location = "新考场"))
        assertNull(
            buildExamSyncHistoryEvent(
                AppDataSnapshot(exams = listOf(oldTermExam), settings = settings()),
                newTermExam,
                epochMs = 9000L
            )
        )
    }

    // ==================== 摘要与历史裁剪 ====================

    @Test
    fun summaryGroupsCountsByKindInStableOrder() {
        val changes = listOf(
            change(SyncChangeKinds.COURSE_TEACHER),
            change(SyncChangeKinds.COURSE_LOCATION),
            change(SyncChangeKinds.COURSE_LOCATION),
            change(SyncChangeKinds.COURSE_ADDED)
        )
        val summary = summarizeSyncChanges(changes)
        assertEquals("发现 4 项变化：新增课程 1、地点变更 2、教师变更 1", summary)
        assertEquals("地点变更", syncChangeKindLabel(SyncChangeKinds.COURSE_LOCATION))
        assertEquals("其他变化", syncChangeKindLabel("some_future_kind"))
    }

    @Test
    fun appendEventKeepsNewestFirstAndDropsOldEvents() {
        var history: List<SyncHistoryEvent> = emptyList()
        for (i in 0 until 35) {
            history = appendSyncHistoryEvent(history, event("e$i", epoch = i * 1000L, changeCount = 1))
        }
        assertEquals(30, history.size)
        assertEquals("e34", history.first().id)
        assertEquals("e5", history.last().id)
        // 不是按插入顺序，而是按 epochMs 倒序
        assertEquals(history.map { it.epochMs }, history.map { it.epochMs }.sortedDescending())
    }

    @Test
    fun appendEventCapsTotalChangesAndMarksTruncatedEvents() {
        var history: List<SyncHistoryEvent> = emptyList()
        for (i in 0 until 4) {
            history = appendSyncHistoryEvent(
                history,
                event("e$i", epoch = i * 1000L, changeCount = 3),
                maxEvents = 10,
                maxTotalChanges = 5
            )
        }
        // 最新 e3 保留 3 条，e2 只能保留 2 条并被标 truncated，更早的 e1/e0 不再保留
        assertEquals(listOf("e3", "e2"), history.map { it.id })
        assertEquals(3, history[0].changes.size)
        assertEquals(2, history[1].changes.size)
        assertTrue(history[1].truncated)
        assertEquals(5, history.sumOf { it.changes.size })
    }

    @Test
    fun perEventChangeCapMarksTruncatedButKeepsSummary() {
        val bigChanges = (1..70).map { idx -> change(SyncChangeKinds.COURSE_LOCATION, title = "课程$idx") }
        val bigEvent = SyncHistoryEvent(
            id = "big",
            epochMs = 1234L,
            kind = SyncEventKinds.COURSE,
            summary = summarizeSyncChanges(bigChanges),
            changes = bigChanges
        )
        val history = appendSyncHistoryEvent(emptyList(), bigEvent)
        assertEquals(1, history.size)
        assertEquals(60, history.single().changes.size)
        assertTrue(history.single().truncated)
        assertTrue(history.single().summary.startsWith("发现 70 项变化"))
    }

    @Test
    fun emptyEventIsIgnoredAndEmptyExistingCanReceiveEvent() {
        val existing = listOf(event("old", epoch = 1000L))
        val empty = event("empty", epoch = 2000L, changeCount = 0)
        assertEquals(existing, appendSyncHistoryEvent(existing, empty))
        val appended = appendSyncHistoryEvent(emptyList(), event("new", epoch = 2000L))
        assertEquals(listOf("new"), appended.map { it.id })
    }

    // ==================== 序列化兼容 ====================

    @Test
    fun syncEventsRoundTripThroughJsonAndOldSnapshotJsonStillDecodes() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val snapshot = AppDataSnapshot(
            courses = listOf(course()),
            settings = settings(),
            syncEvents = listOf(event("course-1", epoch = 1111L, changeCount = 2))
        )
        val encoded = json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val restored = json.decodeFromString(AppDataSnapshot.serializer(), encoded)
        assertEquals(snapshot.syncEvents, restored.syncEvents)
        assertEquals(2, restored.syncEvents.single().changes.size)
        assertEquals(SyncChangeKinds.COURSE_LOCATION, restored.syncEvents.single().changes.first().kind)

        // 旧版本 JSON 没有 syncEvents 字段：默认空列表，不影响已有字段
        val oldPayload = """{"courses":[],"settings":{"settingsVersion":3,"academicYearLabel":"2025-2026 第一学期"}}"""
        val old = json.decodeFromString(AppDataSnapshot.serializer(), oldPayload)
        assertTrue(old.syncEvents.isEmpty())
        assertEquals("2025-2026 第一学期", old.settings.academicYearLabel)
    }

    private fun change(kind: String, title: String = "海洋科学导论") = SyncHistoryChange(
        kind = kind,
        targetType = "course",
        title = title,
        detail = "detail-$kind"
    )

    private fun event(id: String, epoch: Long, changeCount: Int = 1) = SyncHistoryEvent(
        id = id,
        epochMs = epoch,
        kind = SyncEventKinds.COURSE,
        termLabel = "2025-2026 第一学期",
        yearCode = "2025-2026",
        semesterCode = "1",
        summary = "summary-$id",
        changes = (1..changeCount).map { idx -> change(SyncChangeKinds.COURSE_LOCATION, title = "课程$idx") }
    )
}
