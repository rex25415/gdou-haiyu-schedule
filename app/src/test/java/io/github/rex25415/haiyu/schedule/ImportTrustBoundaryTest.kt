package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_BACKUP_JSON_BYTES
import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_COURSES
import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_MOVES
import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_NOTE_TEXT
import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_SHARE_CODE_CHARS
import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_SHORT_TEXT
import io.github.rex25415.haiyu.schedule.data.RepositoryJson
import io.github.rex25415.haiyu.schedule.data.RepositoryTransferCoordinator
import io.github.rex25415.haiyu.schedule.data.SHARE_BUNDLE_FORMAT_V1
import io.github.rex25415.haiyu.schedule.data.applyScheduleShareBundle
import io.github.rex25415.haiyu.schedule.data.buildStableIcsCourseUidBases
import io.github.rex25415.haiyu.schedule.data.decodeAndNormalizeFullBackupJson
import io.github.rex25415.haiyu.schedule.data.normalizeFullBackupSnapshot
import io.github.rex25415.haiyu.schedule.data.normalizeScheduleShareBundle
import io.github.rex25415.haiyu.schedule.data.normalizeStrictIsoDate
import io.github.rex25415.haiyu.schedule.data.partitionCourseWeekMovesForTerm
import io.github.rex25415.haiyu.schedule.data.termScope
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * F8 导入信任边界：分享码与全量备份共用同一套校验/规范化规则。
 * 全部为纯 JVM 测试：不依赖 Android Context，也不触碰磁盘。
 */
class ImportTrustBoundaryTest {

    private class CoordinatorHarness(initial: AppDataSnapshot) {
        var state: AppDataSnapshot = initial
        var persistCount: Int = 0
        var safetySnapshotCount: Int = 0
        var undoSlotWriteCount: Int = 0
        val coordinator: RepositoryTransferCoordinator = RepositoryTransferCoordinator(
            stateLock = Any(),
            currentState = { state },
            persist = { next -> state = next; persistCount += 1 },
            saveSafetySnapshot = { _, writeUndoSlot ->
                safetySnapshotCount += 1
                if (writeUndoSlot) undoSlotWriteCount += 1
            },
            resetTermSwitchSuppression = {}
        )
    }

    // ---------- 分享码：format / 开学日 ----------

    @Test
    fun shareBundleFormatWhitelistAcceptsDefaultAndRejectsUnknown() {
        val ok = normalizeScheduleShareBundle(validBundle()).getOrThrow()
        assertEquals(SHARE_BUNDLE_FORMAT_V1, ok.format)

        for (badFormat in listOf("EVIL", "HAIYU_GDOU_V2", "", "haiyu_gdou_v1", "HAIYU_GDOU_V1 ")) {
            val failed = normalizeScheduleShareBundle(validBundle(format = badFormat))
            assertFailureContains(failed, "格式")
            assertTrue(failed.exceptionOrNull()!!.message!!.contains(SHARE_BUNDLE_FORMAT_V1))
        }

        // 旧分享码没有 format 字段：反序列化默认即 HAIYU_GDOU_V1，仍可解析。
        val legacyRaw = """{"campus":"HUGUANG","semesterStartDate":"2026-08-31","totalWeeks":20,"academicYearLabel":"2026-2027 第一学期","courses":[{"id":"","name":"船舶原理","dayOfWeek":6,"startSection":5,"endSection":6,"weeks":[5],"isManual":true,"rescheduleMoveId":"gone"}]}"""
        val decoded = RepositoryJson.compact.decodeFromString(ScheduleShareBundle.serializer(), legacyRaw)
        assertEquals(SHARE_BUNDLE_FORMAT_V1, decoded.format)
        val normalized = normalizeScheduleShareBundle(decoded).getOrThrow()
        assertEquals(SHARE_BUNDLE_FORMAT_V1, normalized.format)
        assertEquals(1, normalized.courses.size)
        // 无 moves 的旧分享码：悬空 rescheduleMoveId 兼容清空
        assertEquals("", normalized.courses.single().rescheduleMoveId)
    }

    @Test
    fun shareBundleRejectsMalformedSemesterStartDatesWithClearMessage() {
        val invalidDates = listOf(
            "不是日期", "2026-8-31", "2026-02-30", "2026-13-01", "2026-00-10",
            "20260831", "2026/08/31", "2026-08-31T00:00", "26-08-31", "2026-08-31x"
        )
        invalidDates.forEach { bad ->
            val failed = normalizeScheduleShareBundle(validBundle(semesterStartDate = bad))
            assertFailureContains(failed, "开学日期")
        }
        assertNull(normalizeStrictIsoDate("2026-2-3"))
        assertNull(normalizeStrictIsoDate("2026-02-29"))
        // 合法日期（含闰日、带首尾空白）会被规范化
        assertEquals("2024-02-29", normalizeStrictIsoDate("2024-02-29"))
        assertEquals("2026-08-31", normalizeStrictIsoDate(" 2026-08-31 "))
        assertEquals(
            "2024-02-29",
            normalizeScheduleShareBundle(validBundle(semesterStartDate = "2024-02-29")).getOrThrow().semesterStartDate
        )
        assertEquals(
            "2026-08-31",
            normalizeScheduleShareBundle(validBundle(semesterStartDate = " 2026-08-31 ")).getOrThrow().semesterStartDate
        )
    }

    @Test
    fun shareBundleAcceptsBlankSemesterStartDateForCurrentTermFallback() {
        val blank = normalizeScheduleShareBundle(validBundle(semesterStartDate = "")).getOrThrow()
        assertEquals("", blank.semesterStartDate)

        val current = AppDataSnapshot(
            courses = listOf(validCourse(id = "mine", name = "我的旧课")),
            settings = AppSettings(semesterStartDate = "2025-09-01", totalWeeks = 18)
        )
        val bundle = validBundle(
            semesterStartDate = "",
            campus = GdouCampus.HAIBIN,
            totalWeeks = 19,
            courses = listOf(
                validCourse(id = "sender", name = "船舶原理", weeks = listOf(5), rescheduleMoveId = "m1")
            ),
            moves = listOf(sampleMove(id = "m1", sourceWeek = 5, targetWeek = 5))
        )
        val imported = applyScheduleShareBundle(current, bundle)
        assertEquals("2025-09-01", imported.settings.semesterStartDate)
        assertEquals(19, imported.settings.totalWeeks)
        assertEquals("m1", imported.courses.single().rescheduleMoveId)
        val move = imported.settings.courseWeekMoves.single()
        assertEquals("m1", move.id)
        assertEquals("2025-09-01", move.scopeSemesterStartDate)
    }

    // ---------- 分享码：totalWeeks / weeks ----------

    @Test
    fun shareBundleNormalizesTotalWeeksAndFiltersWeeks() {
        assertEquals(1, normalizeScheduleShareBundle(validBundle(totalWeeks = 0)).getOrThrow().totalWeeks)
        assertEquals(1, normalizeScheduleShareBundle(validBundle(totalWeeks = -5)).getOrThrow().totalWeeks)
        assertEquals(1, normalizeScheduleShareBundle(validBundle(totalWeeks = Int.MIN_VALUE)).getOrThrow().totalWeeks)
        assertEquals(30, normalizeScheduleShareBundle(validBundle(totalWeeks = 31)).getOrThrow().totalWeeks)
        assertEquals(30, normalizeScheduleShareBundle(validBundle(totalWeeks = Int.MAX_VALUE)).getOrThrow().totalWeeks)
        assertEquals(20, normalizeScheduleShareBundle(validBundle(totalWeeks = 20)).getOrThrow().totalWeeks)

        val dirtyWeeks = listOf(0, 1, 99, 2147483647, -3, 3, 3, 2)
        val normalized = normalizeScheduleShareBundle(
            validBundle(courses = listOf(validCourse(weeks = dirtyWeeks)))
        ).getOrThrow()
        assertEquals(listOf(1, 2, 3), normalized.courses.single().weeks)

        val clampedTotalKeepsLegalCourseWeeks = normalizeScheduleShareBundle(
            validBundle(totalWeeks = 31, courses = listOf(validCourse(weeks = (1..40).toList())))
        ).getOrThrow()
        assertEquals(30, clampedTotalKeepsLegalCourseWeeks.totalWeeks)
        // totalWeeks 是展示/排程范围，不再用来裁剪合法课程数据（1..40）；否则用户调小总周数后
        // 导出再导入会静默丢课（IR-03）。
        assertEquals((1..40).toList(), clampedTotalKeepsLegalCourseWeeks.courses.single().weeks)

        val totalOne = normalizeScheduleShareBundle(
            validBundle(totalWeeks = 0, courses = listOf(validCourse(weeks = listOf(1, 2, 3))))
        ).getOrThrow()
        assertEquals(1, totalOne.totalWeeks)
        assertEquals(listOf(1, 2, 3), totalOne.courses.single().weeks)
    }

    @Test
    fun shareBundleDropsCoursesWhoseWeeksAreAllOutOfRange() {
        val mixed = normalizeScheduleShareBundle(
            validBundle(
                totalWeeks = 20,
                courses = listOf(
                    validCourse(id = "good", name = "有效课", weeks = listOf(1, 20)),
                    validCourse(id = "all-bad", name = "越界课", weeks = listOf(0, 99, Int.MAX_VALUE)),
                    validCourse(id = "empty-weeks", name = "未设周次", weeks = emptyList())
                )
            )
        ).getOrThrow()
        assertEquals(listOf("有效课", "未设周次"), mixed.courses.map { it.name })
        assertEquals(listOf(1, 20), mixed.courses[0].weeks)
        assertEquals(emptyList<Int>(), mixed.courses[1].weeks)

        val harness = CoordinatorHarness(AppDataSnapshot(courses = listOf(validCourse(id = "mine"))))
        val onlyBad = shareCode(
            validBundle(courses = listOf(validCourse(name = "越界课", weeks = listOf(0, 99, Int.MAX_VALUE))))
        )
        val parsed = harness.coordinator.parseScheduleShareCode(onlyBad)
        assertFailureContains(parsed, "周次")
        val imported = harness.coordinator.importScheduleShareCode(onlyBad)
        assertFailureContains(imported, "周次")
        assertEquals(0, harness.persistCount)
        assertEquals(0, harness.safetySnapshotCount)
        assertEquals("mine", harness.state.courses.single().id)
    }

    // ---------- 分享码：星期 / 节次 / move / 长度与数量 ----------

    @Test
    fun shareBundleRejectsOutOfRangeDayOrSections() {
        val badDays = listOf(
            validCourse(dayOfWeek = 0),
            validCourse(dayOfWeek = 8),
            validCourse(dayOfWeek = Int.MAX_VALUE),
            validCourse(dayOfWeek = -1)
        )
        badDays.forEach { bad ->
            assertFailureContains(normalizeScheduleShareBundle(validBundle(courses = listOf(bad))), "星期")
        }
        val badSections = listOf(
            validCourse(startSection = 0, endSection = 2),
            validCourse(startSection = 1, endSection = 13),
            validCourse(startSection = 1, endSection = 99),
            validCourse(startSection = 3, endSection = 2),
            validCourse(startSection = 13, endSection = 13),
            validCourse(startSection = -1, endSection = -1)
        )
        badSections.forEach { bad ->
            assertFailureContains(normalizeScheduleShareBundle(validBundle(courses = listOf(bad))), "节次")
        }
        // 边界合法值
        val boundary = normalizeScheduleShareBundle(
            validBundle(
                courses = listOf(
                    validCourse(id = "a", dayOfWeek = 1, startSection = 1, endSection = 1),
                    validCourse(id = "b", dayOfWeek = 7, startSection = 12, endSection = 12)
                )
            )
        ).getOrThrow()
        assertEquals(2, boundary.courses.size)
    }

    @Test
    fun shareBundleDropsInvalidMovesDeduplicatesIdsAndClearsDanglingRefs() {
        val moves = listOf(
            sampleMove(id = "m-ok", sourceWeek = 2, targetWeek = 20),
            sampleMove(id = "m-target-week-zero", targetWeek = 0),
            sampleMove(id = "m-target-week-huge", targetWeek = Int.MAX_VALUE),
            sampleMove(id = "m-target-day", targetDayOfWeek = 8),
            sampleMove(id = "m-target-section-start", targetStartSection = 0),
            sampleMove(id = "m-target-section-end", targetEndSection = 99),
            sampleMove(id = "m-target-order", targetStartSection = 5, targetEndSection = 4),
            sampleMove(id = "m-source-week", sourceWeek = 99),
            sampleMove(id = "m-source-day", sourceDayOfWeek = 0),
            sampleMove(id = "m-source-section", sourceStartSection = 0),
            sampleMove(id = "m-source-order", sourceStartSection = 5, sourceEndSection = 4),
            sampleMove(id = "m-ok", targetWeek = 4),
            sampleMove(id = "  ", targetWeek = 5), // 空 id 补 UUID
            sampleMove(id = "m-ok-dup", targetWeek = 19),
            sampleMove(id = "m-ok-dup", targetWeek = 18)
        )
        val courses = listOf(
            validCourse(id = "c-ref-ok", rescheduleMoveId = "m-ok"),
            validCourse(id = "c-ref-dropped", rescheduleMoveId = "m-target-week-huge"),
            validCourse(id = "c-ref-missing", rescheduleMoveId = "missing"),
            validCourse(id = "c-ref-dup", rescheduleMoveId = "m-ok-dup")
        )
        val normalized = normalizeScheduleShareBundle(
            validBundle(totalWeeks = 20, courses = courses, moves = moves)
        ).getOrThrow()
        val ids = normalized.courseWeekMoves.map { it.id }
        assertEquals(3, ids.size)
        assertEquals(ids.distinct().size, ids.size)
        assertTrue(ids.all { it.isNotBlank() })
        assertTrue("m-ok" in ids && "m-ok-dup" in ids)
        assertTrue(
            ids.none {
                it in setOf(
                    "m-target-week-zero", "m-target-week-huge", "m-target-day",
                    "m-target-section-start", "m-target-section-end", "m-target-order",
                    "m-source-week", "m-source-day", "m-source-section", "m-source-order"
                )
            }
        )
        // 重复 id 只保留第一条（m-ok 首条 targetWeek=20；m-ok-dup 首条 targetWeek=19）
        assertEquals(20, normalized.courseWeekMoves.first { it.id == "m-ok" }.targetWeek)
        assertEquals(19, normalized.courseWeekMoves.first { it.id == "m-ok-dup" }.targetWeek)
        // 空 id 的 move 被补成新 UUID 并保留（targetWeek=5）
        assertTrue(normalized.courseWeekMoves.any { it.targetWeek == 5 && it.id !in setOf("m-ok", "m-ok-dup") })
        // 分享码 move 作用域被清空，由 apply 补齐
        normalized.courseWeekMoves.forEach { m ->
            assertEquals("", m.scopeYearCode)
            assertEquals("", m.scopeSemesterCode)
            assertEquals("", m.scopeSemesterStartDate)
        }
        // 悬空引用清空
        assertEquals("m-ok", normalized.courses[0].rescheduleMoveId)
        assertEquals("", normalized.courses[1].rescheduleMoveId)
        assertEquals("", normalized.courses[2].rescheduleMoveId)
        assertEquals("m-ok-dup", normalized.courses[3].rescheduleMoveId)
    }

    @Test
    fun shareBundleTruncatesOverlongStringsOnCodePointBoundaries() {
        val longShort = "A".repeat(300)
        val longNote = "汉".repeat(2500)
        val emojiBoundary = "a".repeat(IMPORT_MAX_NOTE_TEXT - 1) + "😀" + "b"
        val course = validCourse(name = longShort, note = longNote).copy(
            teacher = "T".repeat(300),
            location = "L".repeat(201),
            credit = "C".repeat(250),
            courseType = "Y".repeat(250),
            examMethod = "E".repeat(250),
            classGroup = "G".repeat(250),
            totalHours = "H".repeat(250)
        )
        val move = sampleMove(id = "m1").copy(
            sourceName = "S".repeat(300),
            targetLocation = "L".repeat(300),
            noteSuffix = "N".repeat(600),
            targetName = "TN".repeat(150),
            targetTeacher = "TT".repeat(150),
            targetNote = "T".repeat(2500),
            scopeYearCode = "Y".repeat(100),
            scopeSemesterCode = "S".repeat(100),
            scopeSemesterStartDate = "D".repeat(100)
        )
        val normalized = normalizeScheduleShareBundle(
            validBundle(courses = listOf(course), moves = listOf(move))
        ).getOrThrow()
        val c = normalized.courses.single()
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.name.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.teacher.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.location.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.credit.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.courseType.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.examMethod.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.classGroup.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, c.totalHours.length)
        assertEquals(IMPORT_MAX_NOTE_TEXT, c.note.length)
        val m = normalized.courseWeekMoves.single()
        assertEquals(IMPORT_MAX_SHORT_TEXT, m.sourceName.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, m.targetLocation.length)
        assertEquals(500, m.noteSuffix.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, m.targetName.length)
        assertEquals(IMPORT_MAX_SHORT_TEXT, m.targetTeacher.length)
        assertEquals(IMPORT_MAX_NOTE_TEXT, m.targetNote!!.length)
        assertEquals("", m.scopeYearCode)
        assertEquals("", m.scopeSemesterCode)
        assertEquals("", m.scopeSemesterStartDate)

        val clippedEmoji = normalizeScheduleShareBundle(
            validBundle(courses = listOf(validCourse(note = emojiBoundary)))
        ).getOrThrow().courses.single().note
        assertEquals(IMPORT_MAX_NOTE_TEXT - 1, clippedEmoji.length)
        assertEquals("a".repeat(IMPORT_MAX_NOTE_TEXT - 1), clippedEmoji)
        assertTrue(clippedEmoji.none { Character.isHighSurrogate(it) || Character.isLowSurrogate(it) })

        val clippedMoveEmoji = normalizeScheduleShareBundle(
            validBundle(
                courses = listOf(validCourse()),
                moves = listOf(sampleMove(id = "m1").copy(targetNote = emojiBoundary))
            )
        ).getOrThrow().courseWeekMoves.single().targetNote
        assertEquals(IMPORT_MAX_NOTE_TEXT - 1, clippedMoveEmoji!!.length)
    }

    @Test
    fun shareBundleRejectsTooManyCoursesOrMoves() {
        val tooManyCourses = List(IMPORT_MAX_COURSES + 1) { index ->
            validCourse(id = "c$index", name = "课程$index")
        }
        assertFailureContains(normalizeScheduleShareBundle(validBundle(courses = tooManyCourses)), "上限")
        val tooManyMoves = List(IMPORT_MAX_MOVES + 1) { index -> sampleMove(id = "m$index") }
        assertFailureContains(normalizeScheduleShareBundle(validBundle(moves = tooManyMoves)), "上限")

        val atLimit = normalizeScheduleShareBundle(
            validBundle(courses = List(IMPORT_MAX_COURSES) { index -> validCourse(id = "c$index", name = "课程$index") })
        )
        assertTrue(atLimit.isSuccess)
    }

    @Test
    fun overlongIdsAreRegeneratedInsteadOfPersisted() {
        val longId = "x".repeat(300)
        val snapshot = validSnapshot(
            courses = listOf(validCourse(id = longId, name = "长 id 课程", rescheduleMoveId = "m1")),
            moves = listOf(sampleMove(id = longId, targetWeek = 5))
        )
        val normalized = normalizeFullBackupSnapshot(snapshot).getOrThrow()
        val course = normalized.courses.single()
        val move = normalized.settings.courseWeekMoves.single()
        assertTrue(course.id.isNotBlank())
        assertTrue(course.id.length <= 128)
        assertNotEquals(longId, course.id)
        assertTrue(move.id.length <= 128)
        assertNotEquals(longId, move.id)
        // 旧的长 move id 已被替换，指向它的课程引用随之清空
        assertEquals("", course.rescheduleMoveId)

        val shareNormalized = normalizeScheduleShareBundle(
            validBundle(
                courses = listOf(validCourse(id = longId, rescheduleMoveId = longId)),
                moves = listOf(sampleMove(id = longId, targetWeek = 5))
            )
        ).getOrThrow()
        assertEquals(1, shareNormalized.courseWeekMoves.size)
        assertTrue(shareNormalized.courseWeekMoves.single().id.length <= 128)
        assertEquals("", shareNormalized.courses.single().rescheduleMoveId)
    }

    // ---------- 分享码：入口（parse / import / apply） ----------

    @Test
    fun parseScheduleShareCodeRejectsOversizedRawAndDirtyInputsWithoutStateChange() {
        val initial = AppDataSnapshot(courses = listOf(validCourse(id = "mine", name = "本机课程")))
        val harness = CoordinatorHarness(initial)

        val oversized = "x".repeat(IMPORT_MAX_SHARE_CODE_CHARS + 1)
        assertFailureContains(harness.coordinator.parseScheduleShareCode(oversized), "过长")
        assertFailureContains(harness.coordinator.importScheduleShareCode(oversized), "过长")

        val dirtyRawCodes = listOf(
            shareCode(validBundle(format = "EVIL")) to "格式",
            shareCode(validBundle(semesterStartDate = "2026-02-30")) to "开学日期",
            shareCode(validBundle(semesterStartDate = "not-a-date")) to "开学日期",
            shareCode(validBundle(courses = listOf(validCourse(dayOfWeek = 8)))) to "星期",
            shareCode(validBundle(courses = listOf(validCourse(startSection = 0)))) to "节次",
            shareCode(validBundle(courses = listOf(validCourse(endSection = 99)))) to "节次",
            shareCode(validBundle(courses = listOf(validCourse(startSection = 5, endSection = 4)))) to "节次",
            "完全不是分享码" to "未识别",
            "{not valid json}" to "格式"
        )
        dirtyRawCodes.forEach { (raw, expected) ->
            assertFailureContains(harness.coordinator.parseScheduleShareCode(raw), expected)
            assertFailureContains(harness.coordinator.importScheduleShareCode(raw), expected)
        }
        assertEquals(0, harness.persistCount)
        assertEquals(0, harness.safetySnapshotCount)
        assertEquals(initial, harness.state)
    }

    @Test
    fun parseAndImportShareCodeNormalizeRecoverableDirtyPayloadAndRegenerateIds() {
        val initial = AppDataSnapshot(courses = listOf(validCourse(id = "mine", name = "本机课程")))
        val harness = CoordinatorHarness(initial)
        val dirtyBundle = ScheduleShareBundle(
            campus = GdouCampus.HAIBIN,
            semesterStartDate = "2026-08-31",
            totalWeeks = 31,
            academicYearLabel = "2026-2027 第一学期",
            courses = listOf(
                validCourse(
                    id = "sender-1",
                    name = "船舶原理",
                    weeks = listOf(0, 1, 99, Int.MAX_VALUE, 2, 2, 1),
                    rescheduleMoveId = "m-ok"
                ),
                validCourse(id = "sender-2", name = "整门越界", weeks = listOf(0, 99)),
                validCourse(id = "sender-3", name = "调课副本", weeks = listOf(5), rescheduleMoveId = "m-bad")
                    .copy(isManual = true)
            ),
            courseWeekMoves = listOf(
                sampleMove(id = "m-ok", sourceWeek = 2, targetWeek = 5),
                sampleMove(id = "m-bad", targetWeek = 99),
                sampleMove(id = "m-dup", targetWeek = 3),
                sampleMove(id = "m-dup", targetWeek = 4)
            )
        )
        val raw = shareCode(dirtyBundle)

        val parsed = harness.coordinator.parseScheduleShareCode(raw).getOrThrow()
        assertEquals(0, harness.persistCount) // 只解析不改状态
        assertEquals(30, parsed.totalWeeks)
        assertEquals(2, parsed.courses.size)
        assertEquals(listOf(1, 2), parsed.courses[0].weeks)
        assertEquals(listOf(5), parsed.courses[1].weeks)
        assertEquals("m-ok", parsed.courses[0].rescheduleMoveId)
        assertEquals("", parsed.courses[1].rescheduleMoveId)
        assertEquals(listOf("m-ok", "m-dup"), parsed.courseWeekMoves.map { it.id })
        assertShareSnapshotInvariants(harness.state)
        assertEquals("mine", harness.state.courses.single().id)

        val importedCount = harness.coordinator.importScheduleShareCode(raw).getOrThrow()
        assertEquals(2, importedCount)
        assertEquals(1, harness.persistCount)
        assertEquals(1, harness.safetySnapshotCount)
        val restored = harness.state
        assertShareSnapshotInvariants(restored)
        assertEquals(GdouCampus.HAIBIN, restored.settings.campus)
        assertEquals("2026-08-31", restored.settings.semesterStartDate)
        assertEquals(30, restored.settings.totalWeeks)
        val restoredIds = restored.courses.map { it.id }
        assertTrue(restoredIds.none { it in setOf("mine", "sender-1", "sender-2", "sender-3") })
        assertEquals(2, restoredIds.toSet().size)
        val main = restored.courses.single { it.name == "船舶原理" }
        assertEquals(listOf(1, 2), main.weeks)
        assertEquals("m-ok", main.rescheduleMoveId)
        val copy = restored.courses.single { it.name == "调课副本" }
        assertTrue(copy.isManual)
        assertEquals("", copy.rescheduleMoveId)
        assertEquals(listOf("m-ok", "m-dup"), restored.settings.courseWeekMoves.map { it.id })
        restored.settings.courseWeekMoves.forEach { move ->
            assertEquals("2026-08-31", move.scopeSemesterStartDate)
        }
    }

    @Test
    fun legacyShareCodeWithoutFormatOrMovesStillParsesAndApplies() {
        val legacyRaw = """{"campus":"HUGUANG","semesterStartDate":"2026-08-31","totalWeeks":20,"academicYearLabel":"2026-2027 第一学期","courses":[{"id":"","name":"船舶原理","dayOfWeek":6,"startSection":5,"endSection":6,"weeks":[5],"isManual":true,"rescheduleMoveId":"gone"}]}"""
        val harness = CoordinatorHarness(
            AppDataSnapshot(courses = listOf(validCourse(id = "mine", name = "我的旧课")))
        )
        val parsed = harness.coordinator.parseScheduleShareCode(legacyRaw).getOrThrow()
        assertEquals(SHARE_BUNDLE_FORMAT_V1, parsed.format)
        assertTrue(parsed.courseWeekMoves.isEmpty())
        assertEquals("", parsed.courses.single().rescheduleMoveId)

        val imported = applyScheduleShareBundle(harness.state, parsed)
        val copy = imported.courses.single()
        assertTrue(copy.isManual)
        assertTrue(copy.id.isNotBlank())
        assertNotEquals("", copy.id)
        assertEquals("", copy.rescheduleMoveId)
        assertTrue(imported.settings.courseWeekMoves.isEmpty())
        assertEquals("2026-08-31", imported.settings.semesterStartDate)
        assertEquals(20, imported.settings.totalWeeks)
        assertEquals(listOf(5), copy.weeks)
    }

    @Test
    fun applyScheduleShareBundleDirectlyIsSafeForDirtyBundles() {
        val current = AppDataSnapshot(
            courses = listOf(validCourse(id = "mine", name = "我的旧课")),
            settings = AppSettings(semesterStartDate = "2025-09-01", totalWeeks = 18)
        )
        val hardInvalid = listOf(
            validBundle(format = "EVIL"),
            validBundle(semesterStartDate = "2026-02-30"),
            validBundle(courses = listOf(validCourse(dayOfWeek = 8))),
            validBundle(courses = listOf(validCourse(startSection = 0)))
        )
        hardInvalid.forEach { bad ->
            assertEquals(current, applyScheduleShareBundle(current, bad))
        }

        val dirtyRecoverable = ScheduleShareBundle(
            campus = GdouCampus.HAIBIN,
            semesterStartDate = "2026-08-31",
            totalWeeks = 99,
            courses = listOf(
                validCourse(
                    id = "x",
                    name = "保留课",
                    weeks = listOf(0, 1, 99, Int.MAX_VALUE, 1),
                    rescheduleMoveId = "m1"
                ),
                validCourse(id = "y", name = "整门越界", weeks = listOf(0, 99))
            ),
            courseWeekMoves = listOf(
                sampleMove(id = "m1", targetWeek = 5),
                sampleMove(id = "m-bad", targetWeek = 99)
            )
        )
        val applied = applyScheduleShareBundle(current, dirtyRecoverable)
        assertEquals(listOf("保留课"), applied.courses.map { it.name })
        val kept = applied.courses.single()
        assertEquals(listOf(1), kept.weeks)
        assertTrue(kept.id.isNotBlank())
        assertNotEquals("x", kept.id)
        assertEquals("m1", kept.rescheduleMoveId)
        assertEquals(30, applied.settings.totalWeeks)
        assertEquals("2026-08-31", applied.settings.semesterStartDate)
        assertEquals(GdouCampus.HAIBIN, applied.settings.campus)
        assertEquals(listOf("m1"), applied.settings.courseWeekMoves.map { it.id })
        assertEquals("2026-08-31", applied.settings.courseWeekMoves.single().scopeSemesterStartDate)
        assertTrue(applied.syncEvents.isEmpty())
        assertTrue(applied.courses.none { it.id == "mine" })
    }

    // ---------- 全量备份：inspect / import 共用同一校验 ----------

    @Test
    fun fullBackupInspectAndImportShareValidationForBadDateGeometryAndMalformedJson() {
        val initial = AppDataSnapshot(courses = listOf(validCourse(id = "mine", name = "本机课程")))
        val harness = CoordinatorHarness(initial)
        val badPayloads = listOf(
            snapshotJson(validSnapshot(semesterStartDate = "不是日期")) to "开学日期",
            snapshotJson(validSnapshot(semesterStartDate = "2026-02-30")) to "开学日期",
            snapshotJson(validSnapshot(semesterStartDate = "2026-8-31")) to "开学日期",
            snapshotJson(validSnapshot(semesterStartDate = "")) to "开学日期",
            snapshotJson(validSnapshot(courses = listOf(validCourse(dayOfWeek = 8)))) to "星期",
            snapshotJson(validSnapshot(courses = listOf(validCourse(dayOfWeek = 0)))) to "星期",
            snapshotJson(validSnapshot(courses = listOf(validCourse(startSection = 0)))) to "节次",
            snapshotJson(validSnapshot(courses = listOf(validCourse(endSection = 99)))) to "节次",
            snapshotJson(validSnapshot(courses = listOf(validCourse(startSection = 5, endSection = 4)))) to "节次",
            "   " to "为空",
            "{not json}" to "格式"
        )
        badPayloads.forEach { (raw, expected) ->
            assertFailureContains(harness.coordinator.inspectFullBackupJson(raw), expected)
            assertFailureContains(harness.coordinator.importFullBackupJson(raw), expected)
        }
        assertEquals(0, harness.persistCount)
        assertEquals(0, harness.safetySnapshotCount)
        assertEquals(initial, harness.state)
    }

    @Test
    fun fullBackupClampsTotalWeeksAndFiltersWeeksOnInspectAndImport() {
        val initial = AppDataSnapshot(courses = listOf(validCourse(id = "mine", name = "本机课程")))
        val harness = CoordinatorHarness(initial)
        val snapshot = validSnapshot(
            totalWeeks = 31,
            courses = listOf(validCourse(id = "c1", name = "船舶原理", weeks = listOf(0, 1, 99, Int.MAX_VALUE, 2, 2)))
        )
        val raw = snapshotJson(snapshot)
        val inspected = harness.coordinator.inspectFullBackupJson(raw).getOrThrow()
        assertEquals(1, inspected.courseCount)
        assertEquals(0, inspected.courseWeekMoveCount)
        assertEquals(0, harness.persistCount)

        val message = harness.coordinator.importFullBackupJson(raw).getOrThrow()
        assertTrue(message.startsWith("已恢复：课表 1 条"))
        assertEquals(1, harness.persistCount)
        assertEquals(1, harness.safetySnapshotCount)
        val restored = harness.state
        assertEquals(30, restored.settings.totalWeeks)
        assertEquals(listOf(1, 2), restored.courses.single().weeks)
        assertEquals("c1", restored.courses.single().id)
        assertTrue(restored.courses.none { it.id == "mine" })

        // 0 / 负数 / Int.MIN / Int.MAX 的夹逼；全部周次越界的课程被丢弃。
        assertEquals(1, normalizeFullBackupSnapshot(validSnapshot(totalWeeks = 0)).getOrThrow().settings.totalWeeks)
        assertEquals(1, normalizeFullBackupSnapshot(validSnapshot(totalWeeks = -7)).getOrThrow().settings.totalWeeks)
        assertEquals(1, normalizeFullBackupSnapshot(validSnapshot(totalWeeks = Int.MIN_VALUE)).getOrThrow().settings.totalWeeks)
        assertEquals(30, normalizeFullBackupSnapshot(validSnapshot(totalWeeks = 31)).getOrThrow().settings.totalWeeks)
        assertEquals(30, normalizeFullBackupSnapshot(validSnapshot(totalWeeks = Int.MAX_VALUE)).getOrThrow().settings.totalWeeks)
        val clampedToOne = normalizeFullBackupSnapshot(
            validSnapshot(totalWeeks = 0, courses = listOf(validCourse(weeks = listOf(2, 3))))
        ).getOrThrow()
        assertEquals(1, clampedToOne.settings.totalWeeks)
        // 调小 totalWeeks 不能连带丢掉既有合法周次的课程；周次保留，展示/导出范围由上层决定。
        assertEquals(listOf(2, 3), clampedToOne.courses.single().weeks)
    }

    @Test
    fun fullBackupDeduplicatesIdsDropsInvalidMovesAndClearsDanglingRefs() {
        val snapshot = validSnapshot(
            courses = listOf(
                validCourse(id = "dup", name = "课程甲", rescheduleMoveId = "m-ok"),
                validCourse(id = "dup", name = "课程乙", rescheduleMoveId = "m-bad-target"),
                validCourse(id = "", name = "课程丙", rescheduleMoveId = "m-dup"),
                validCourse(id = "  padded-id  ", name = "课程丁")
            ),
            moves = listOf(
                sampleMove(id = "m-dup", targetWeek = 3),
                sampleMove(id = "m-dup", targetWeek = 4),
                sampleMove(id = "m-bad-target", targetWeek = 99),
                sampleMove(id = "m-bad-day", targetDayOfWeek = 8),
                sampleMove(id = "m-ok", targetWeek = 5)
            )
        ).copy(
            grades = listOf(grade("g"), grade("g")),
            practiceCourses = listOf(
                PracticeCourseItem(id = "p", name = "实践一"),
                PracticeCourseItem(id = "p", name = "实践二")
            )
        )
        val normalized = normalizeFullBackupSnapshot(snapshot).getOrThrow()
        val ids = normalized.courses.map { it.id }
        assertEquals(4, ids.size)
        assertEquals(4, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() })
        assertEquals("dup", ids[0])
        assertNotEquals("dup", ids[1])
        assertTrue(ids[2].isNotBlank())
        assertEquals("padded-id", ids[3])
        assertEquals(listOf("m-dup", "m-ok"), normalized.settings.courseWeekMoves.map { it.id })
        assertEquals(3, normalized.settings.courseWeekMoves.first { it.id == "m-dup" }.targetWeek)
        assertEquals("m-ok", normalized.courses[0].rescheduleMoveId)
        assertEquals("", normalized.courses[1].rescheduleMoveId)
        assertEquals("m-dup", normalized.courses[2].rescheduleMoveId)
        assertEquals("", normalized.courses[3].rescheduleMoveId)
        assertEquals(2, normalized.grades.size)
        assertEquals(2, normalized.grades.map { it.id }.toSet().size)
        assertTrue(normalized.grades.all { it.id.isNotBlank() })
        assertEquals(2, normalized.practiceCourses.size)
        assertEquals(2, normalized.practiceCourses.map { it.id }.toSet().size)
        assertTrue(normalized.practiceCourses.all { it.id.isNotBlank() })

        // 通过导入入口落盘后同样满足不变量
        val harness = CoordinatorHarness(AppDataSnapshot())
        val raw = snapshotJson(snapshot)
        val inspection = harness.coordinator.inspectFullBackupJson(raw).getOrThrow()
        assertEquals(4, inspection.courseCount)
        assertEquals(2, inspection.courseWeekMoveCount)
        assertTrue(harness.coordinator.importFullBackupJson(raw).isSuccess)
        val restored = harness.state
        assertEquals(4, restored.courses.map { it.id }.toSet().size)
        assertEquals(listOf("m-dup", "m-ok"), restored.settings.courseWeekMoves.map { it.id })
        assertEquals("", restored.courses.single { it.name == "课程乙" }.rescheduleMoveId)
    }

    @Test
    fun fullBackupPreservesLegalCourseWeeksAndMovesBeyondDisplayedTotalWeeks() {
        val otherTerm = { id: String, sourceWeek: Int, targetWeek: Int ->
            sampleMove(id = id, sourceWeek = sourceWeek, targetWeek = targetWeek).copy(
                scopeYearCode = "2024-2025",
                scopeSemesterCode = "2",
                scopeSemesterStartDate = "2025-02-24"
            )
        }
        val settings = AppSettings(
            semesterStartDate = "2025-09-01",
            totalWeeks = 18,
            academicYearLabel = "2025-2026 第一学期",
            settingsVersion = 4,
            lastSyncYearCode = "2025-2026",
            lastSyncSemesterCode = "1",
            courseWeekMoves = listOf(
                sampleMove(id = "m-current", sourceWeek = 2, targetWeek = 19),
                sampleMove(id = "m-current-ok", sourceWeek = 2, targetWeek = 18),
                otherTerm("m-old", 5, 25),
                otherTerm("m-old-too-big", 5, 31),
                sampleMove(id = "m-current-bad-day", targetDayOfWeek = 8),
                otherTerm("m-other-day-bad", 5, 25).copy(targetDayOfWeek = 8)
            )
        )
        val snapshot = AppDataSnapshot(
            courses = listOf(validCourse(id = "c1", weeks = listOf(1, 2))),
            settings = settings
        )
        val normalized = normalizeFullBackupSnapshot(snapshot).getOrThrow()
        // 1..40 内的合法周次不再因 totalWeeks=18 被裁剪（当前学期与历史学期同等对待）；
        // 星期非法的脏 move 仍被丢弃。
        assertEquals(
            listOf("m-current", "m-current-ok", "m-old", "m-old-too-big"),
            normalized.settings.courseWeekMoves.map { it.id }
        )
        val old = normalized.settings.courseWeekMoves.single { it.id == "m-old" }
        assertEquals("2024-2025", old.scopeYearCode)
        assertEquals("2", old.scopeSemesterCode)
        assertEquals("2025-02-24", old.scopeSemesterStartDate)
    }

    @Test
    fun reduceTotalWeeksThenReimportKeepsCourseWeeksAndMovesLossless() {
        val snapshot = validSnapshot(
            totalWeeks = 16,
            courses = listOf(
                validCourse(id = "late", name = "后四周实验", weeks = listOf(17, 18, 19, 20))
            ),
            moves = listOf(sampleMove(id = "m-late", sourceWeek = 18, targetWeek = 19))
        )
        val normalizedBackup = normalizeFullBackupSnapshot(snapshot).getOrThrow()
        assertEquals(16, normalizedBackup.settings.totalWeeks)
        assertEquals(listOf(17, 18, 19, 20), normalizedBackup.courses.single().weeks)
        assertEquals(listOf("m-late"), normalizedBackup.settings.courseWeekMoves.map { it.id })

        val normalizedShare = normalizeScheduleShareBundle(
            validBundle(
                totalWeeks = 16,
                courses = listOf(validCourse(id = "late", name = "后四周实验", weeks = listOf(17, 18, 19, 20))),
                moves = listOf(sampleMove(id = "m-late", sourceWeek = 18, targetWeek = 19))
            )
        ).getOrThrow()
        assertEquals(16, normalizedShare.totalWeeks)
        assertEquals(listOf(17, 18, 19, 20), normalizedShare.courses.single().weeks)
        assertEquals(listOf("m-late"), normalizedShare.courseWeekMoves.map { it.id })
    }

    @Test
    fun shareImportBindsMovesToReceiverTermCodesSoLaterStartDateCorrectionKeepsThemApplicable() {
        val current = AppDataSnapshot(
            settings = AppSettings(
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                lastSyncYearCode = "2026-2027",
                lastSyncSemesterCode = "1",
                settingsVersion = 4
            )
        )
        val bundle = validBundle(
            semesterStartDate = "2026-09-07",
            totalWeeks = 20,
            courses = listOf(validCourse(id = "c1", weeks = listOf(5), rescheduleMoveId = "m1")),
            moves = listOf(sampleMove(id = "m1", sourceWeek = 5, targetWeek = 5))
        )
        val applied = applyScheduleShareBundle(current, bundle)
        val move = applied.settings.courseWeekMoves.single()
        assertEquals("2026-2027", move.scopeYearCode)
        assertEquals("1", move.scopeSemesterCode)
        assertEquals("2026-09-07", move.scopeSemesterStartDate)

        // 日后同步把开学日修正为另一个周一，但学年学期代码不变：仍属于当前学期，调课不失效。
        val correctedScope = applied.settings.copy(semesterStartDate = "2026-09-14").termScope()
        val (applicable, other) = partitionCourseWeekMovesForTerm(listOf(move), correctedScope)
        assertEquals(listOf("m1"), applicable.map { it.id })
        assertTrue(other.isEmpty())

        // 逐字段补齐：只有日期锚点的旧记录也会补上当前 scope 的学年/学期代码（IR-09）。
        val partial = sampleMove(id = "partial", targetWeek = 5).copy(scopeSemesterStartDate = "2026-09-07")
        val (adopted, _) = partitionCourseWeekMovesForTerm(
            listOf(partial),
            correctedScope.copy(startDate = "2026-09-07")
        )
        assertEquals("2026-2027", adopted.single().scopeYearCode)
        assertEquals("1", adopted.single().scopeSemesterCode)
    }

    @Test
    fun fullBackupCleanSnapshotRoundTripsUnchangedAndOldBackupStillRestores() {
        val clean = AppDataSnapshot(
            courses = listOf(validCourse(id = "c1", name = "海洋科学导论", weeks = listOf(1, 2))),
            grades = listOf(grade("g1")),
            settings = AppSettings(
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                academicYearLabel = "2026-2027 第一学期",
                settingsVersion = 4,
                courseWeekMoves = listOf(sampleMove(id = "m1"))
            ),
            schemaVersion = 1
        )
        assertEquals(clean, normalizeFullBackupSnapshot(clean).getOrThrow())
        assertEquals(clean, decodeAndNormalizeFullBackupJson(snapshotJson(clean)).getOrThrow())
        val once = normalizeFullBackupSnapshot(
            validSnapshot(totalWeeks = 99, courses = listOf(validCourse(weeks = listOf(0, 5, 99, Int.MAX_VALUE, 5))))
        ).getOrThrow()
        assertEquals(once, normalizeFullBackupSnapshot(once).getOrThrow())

        // 旧全量备份（settingsVersion=3，缺 schemaVersion/新字段）仍能通过校验并迁移恢复
        val oldBackup = """
            {"courses":[{"id":"c1","name":"海洋科学导论","dayOfWeek":1,"startSection":1,"endSection":2,"weeks":[1]}],
             "settings":{"settingsVersion":3,"academicYearLabel":"2025-2026 第一学期","lastSyncYearCode":"2025-2026","lastSyncSemesterCode":"1","semesterStartDate":"2025-09-01"}}
        """.trimIndent()
        val harness = CoordinatorHarness(AppDataSnapshot())
        val inspection = harness.coordinator.inspectFullBackupJson(oldBackup).getOrThrow()
        assertEquals(1, inspection.courseCount)
        assertTrue(harness.coordinator.importFullBackupJson(oldBackup).isSuccess)
        val restored = harness.state
        assertEquals(1, restored.courses.size)
        assertEquals("c1", restored.courses.single().id)
        assertEquals("2025-09-01", restored.settings.semesterStartDate)
        assertEquals(4, restored.settings.settingsVersion)
        assertEquals(1, restored.schemaVersion)
        assertFalse(restored.settings.showNonCurrentWeekCourses)
    }

    @Test
    fun fullBackupRejectsTooManyCoursesAndOversizedRawJson() {
        val tooMany = validSnapshot(
            courses = List(IMPORT_MAX_COURSES + 1) { index -> validCourse(id = "c$index", name = "课程$index") }
        )
        assertFailureContains(normalizeFullBackupSnapshot(tooMany), "上限")
        val tooManyMoves = validSnapshot(
            moves = List(IMPORT_MAX_MOVES + 1) { index -> sampleMove(id = "m$index") }
        )
        assertFailureContains(normalizeFullBackupSnapshot(tooManyMoves), "上限")

        // 统一按 UTF-8 字节计（S2）：ASCII 空格 1 字节/字符，恰好超过上限 1 字节即拒绝。
        val oversized = " ".repeat(IMPORT_MAX_BACKUP_JSON_BYTES.toInt() + 1)
        assertFailureContains(decodeAndNormalizeFullBackupJson(oversized), "过大")
    }

    @Test
    fun fullBackupNormalizationIsIdempotentAndHugeWeeksDoNotCrashIcs() {
        val dirty = validSnapshot(
            totalWeeks = Int.MAX_VALUE,
            courses = listOf(
                validCourse(id = "c1", weeks = listOf(0, 1, 99, Int.MAX_VALUE, Int.MIN_VALUE, 2, 2)),
                validCourse(id = "c2", name = "整门越界", weeks = listOf(0, 99, Int.MAX_VALUE))
            )
        )
        val normalized = normalizeFullBackupSnapshot(dirty).getOrThrow()
        assertEquals(normalized, normalizeFullBackupSnapshot(normalized).getOrThrow())
        assertEquals(30, normalized.settings.totalWeeks)
        assertEquals(1, normalized.courses.size)
        assertEquals(listOf(1, 2), normalized.courses.single().weeks)

        val harness = CoordinatorHarness(AppDataSnapshot())
        assertTrue(harness.coordinator.importFullBackupJson(snapshotJson(dirty)).isSuccess)
        val ics = IcsExporter.buildIcsCalendarContent(harness.state, now = Instant.EPOCH)
        // S3：UID 来自语义哈希（学期起点 + 课名/教师/星期/节次/有效周次），不再使用随机课程 id。
        val importedBase = buildStableIcsCourseUidBases(
            harness.state.courses,
            LocalDate.of(2026, 8, 31),
            harness.state.settings.totalWeeks
        ).single()
        assertEquals(2, ics.split("BEGIN:VEVENT").size - 1)
        assertTrue(ics.contains("UID:$importedBase-w1@haiyu-schedule.local"))
        assertTrue(ics.contains("UID:$importedBase-w2@haiyu-schedule.local"))
        assertFalse(ics.contains("-w99@"))
        assertFalse(ics.contains("-w2147483647@"))

        // 不经导入、直接构造的脏快照：导出层同样跳过越界周次与非法星期，不抛异常。
        val directDirty = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "dirty", name = "越界周次", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = listOf(0, 1, 20, 21, 99, Int.MAX_VALUE)
                ),
                CourseItem(
                    id = "bad-day", name = "非法星期", dayOfWeek = 8, startSection = 1, endSection = 2,
                    weeks = listOf(1)
                )
            ),
            settings = AppSettings(semesterStartDate = "2026-08-31", totalWeeks = 20)
        )
        val directIcs = IcsExporter.buildIcsCalendarContent(directDirty, now = Instant.EPOCH)
        val dirtyBase = buildStableIcsCourseUidBases(
            directDirty.courses.take(1),
            LocalDate.of(2026, 8, 31),
            20
        ).single()
        assertEquals(2, directIcs.split("BEGIN:VEVENT").size - 1)
        assertTrue(directIcs.contains("UID:$dirtyBase-w1@haiyu-schedule.local"))
        assertTrue(directIcs.contains("UID:$dirtyBase-w20@haiyu-schedule.local"))
        assertFalse(directIcs.contains("w21@"))
        assertFalse(directIcs.contains("w99@"))
        assertFalse(directIcs.contains("bad-day"))
    }

    // ---------- helpers ----------

    private fun validCourse(
        id: String = "c1",
        name: String = "船舶原理",
        dayOfWeek: Int = 1,
        startSection: Int = 1,
        endSection: Int = 2,
        weeks: List<Int> = listOf(1, 2),
        note: String = "",
        rescheduleMoveId: String = ""
    ): CourseItem = CourseItem(
        id = id,
        name = name,
        dayOfWeek = dayOfWeek,
        startSection = startSection,
        endSection = endSection,
        weeks = weeks,
        note = note,
        rescheduleMoveId = rescheduleMoveId
    )

    private fun sampleMove(
        id: String = "m1",
        sourceWeek: Int = 2,
        targetWeek: Int = 3,
        targetDayOfWeek: Int = 2,
        targetStartSection: Int = 1,
        targetEndSection: Int = 2,
        sourceDayOfWeek: Int = 1,
        sourceStartSection: Int = 1,
        sourceEndSection: Int = 2
    ): CourseWeekMove = CourseWeekMove(
        id = id,
        sourceName = "船舶原理",
        sourceDayOfWeek = sourceDayOfWeek,
        sourceStartSection = sourceStartSection,
        sourceEndSection = sourceEndSection,
        sourceWeek = sourceWeek,
        targetWeek = targetWeek,
        targetDayOfWeek = targetDayOfWeek,
        targetStartSection = targetStartSection,
        targetEndSection = targetEndSection
    )

    private fun validBundle(
        format: String = SHARE_BUNDLE_FORMAT_V1,
        campus: GdouCampus = GdouCampus.HUGUANG,
        semesterStartDate: String = "2026-08-31",
        totalWeeks: Int = 20,
        academicYearLabel: String = "2026-2027 第一学期",
        courses: List<CourseItem> = listOf(validCourse()),
        moves: List<CourseWeekMove> = emptyList()
    ): ScheduleShareBundle = ScheduleShareBundle(
        format = format,
        campus = campus,
        semesterStartDate = semesterStartDate,
        totalWeeks = totalWeeks,
        academicYearLabel = academicYearLabel,
        courses = courses,
        courseWeekMoves = moves
    )

    private fun validSnapshot(
        semesterStartDate: String = "2026-08-31",
        totalWeeks: Int = 20,
        courses: List<CourseItem> = listOf(validCourse()),
        moves: List<CourseWeekMove> = emptyList(),
        settingsVersion: Int = 4
    ): AppDataSnapshot = AppDataSnapshot(
        courses = courses,
        settings = AppSettings(
            semesterStartDate = semesterStartDate,
            totalWeeks = totalWeeks,
            academicYearLabel = "2026-2027 第一学期",
            settingsVersion = settingsVersion,
            courseWeekMoves = moves
        )
    )

    private fun grade(id: String): GradeItem = GradeItem(
        id = id,
        academicYear = "2025-2026",
        semester = "第一学期",
        courseName = "海洋科学导论",
        score = "90",
        gradePoint = 4.0,
        credit = 3.0
    )

    private fun shareCode(bundle: ScheduleShareBundle): String =
        RepositoryJson.compact.encodeToString(ScheduleShareBundle.serializer(), bundle)

    private fun snapshotJson(snapshot: AppDataSnapshot): String =
        RepositoryJson.storage.encodeToString(AppDataSnapshot.serializer(), snapshot)

    private fun assertFailureContains(result: Result<*>, vararg parts: String) {
        assertTrue("期望失败但实际成功", result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        parts.forEach { part ->
            assertTrue("错误信息应包含「$part」，实际：$message", message.contains(part))
        }
    }

    private fun assertShareSnapshotInvariants(snapshot: AppDataSnapshot) {
        assertTrue(snapshot.settings.totalWeeks in 1..30)
        assertTrue(normalizeStrictIsoDate(snapshot.settings.semesterStartDate) != null)
        assertEquals(snapshot.courses.size, snapshot.courses.map { it.id }.toSet().size)
        snapshot.courses.forEach { course ->
            assertTrue(course.id.isNotBlank())
            assertTrue(course.dayOfWeek in 1..7)
            assertTrue(course.startSection in 1..12 && course.endSection in 1..12)
            assertTrue(course.startSection <= course.endSection)
            assertTrue(course.weeks.isNotEmpty())
            assertTrue(course.weeks.all { it in 1..snapshot.settings.totalWeeks })
            assertEquals(course.weeks.distinct().sorted(), course.weeks)
        }
        val moveIds = snapshot.settings.courseWeekMoves.map { it.id }
        assertEquals(moveIds.size, moveIds.toSet().size)
        assertTrue(moveIds.all { it.isNotBlank() })
        snapshot.settings.courseWeekMoves.forEach { move ->
            assertTrue(move.sourceWeek in 1..snapshot.settings.totalWeeks)
            assertTrue(move.targetWeek in 1..snapshot.settings.totalWeeks)
            assertTrue(move.sourceDayOfWeek in 1..7 && move.targetDayOfWeek in 1..7)
            assertTrue(
                move.sourceStartSection in 1..12 && move.sourceEndSection in 1..12 &&
                    move.sourceStartSection <= move.sourceEndSection
            )
            assertTrue(
                move.targetStartSection in 1..12 && move.targetEndSection in 1..12 &&
                    move.targetStartSection <= move.targetEndSection
            )
        }
        snapshot.courses.forEach { course ->
            assertTrue(course.rescheduleMoveId.isBlank() || course.rescheduleMoveId in moveIds)
        }
    }

    @Test
    fun demoModeImportsStillWriteAutoBackupButSkipSingleSlotUndoOverwrite() {
        // Critic C3：示例态下导入分享码/恢复备份/时光机恢复只写多版本自动快照，不覆盖「加载示例前」的真实单槽撤销。
        val demo = AppDataSnapshot(
            courses = listOf(validCourse(id = "demo", name = "示例课")),
            settings = AppSettings(demoDataActive = true)
        )
        val harness = CoordinatorHarness(demo)
        val snapshot = validSnapshot(courses = listOf(validCourse(id = "c1", name = "船舶原理")))
        harness.coordinator.importFullBackupJson(snapshotJson(snapshot)).getOrThrow()
        assertEquals("自动快照编排仍被调用一次", 1, harness.safetySnapshotCount)
        assertEquals("示例态下不得写单槽撤销快照", 0, harness.undoSlotWriteCount)
        assertFalse("恢复后示例态清除", harness.state.settings.demoDataActive)

        // 非示例态回归：仍写单槽撤销快照。
        val real = CoordinatorHarness(AppDataSnapshot(courses = listOf(validCourse(id = "mine", name = "本机课程"))))
        real.coordinator.importFullBackupJson(snapshotJson(snapshot)).getOrThrow()
        assertEquals(1, real.safetySnapshotCount)
        assertEquals(1, real.undoSlotWriteCount)
    }
}
