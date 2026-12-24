package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.RepositoryJson
import io.github.rex25415.haiyu.schedule.data.RepositoryTransferCoordinator
import io.github.rex25415.haiyu.schedule.data.SHARE_BUNDLE_FORMAT_V1
import io.github.rex25415.haiyu.schedule.data.buildShareCodePreview
import io.github.rex25415.haiyu.schedule.data.normalizeShareCodePreviewError
import io.github.rex25415.haiyu.schedule.data.shouldStartShareCodePreview
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 12 轮 · 分享码导入前预检预览（纯 JVM，全部使用合成数据）：
 * - [buildShareCodePreview] 只做聚合，数值与跨校区/跨学期提醒对齐真实导入语义；
 * - 预览文本 / toString 绝不泄漏课程名、教师、教室、备注等明细；
 * - 复用生产解析入口 [RepositoryTransferCoordinator.parseScheduleShareCode]，确认预检只读。
 */
class Round12ShareCodePreviewTest {

    private class CoordinatorHarness(initial: AppDataSnapshot = AppDataSnapshot()) {
        var state: AppDataSnapshot = initial
        var persistCount: Int = 0
        var safetySnapshotCount: Int = 0
        val coordinator: RepositoryTransferCoordinator = RepositoryTransferCoordinator(
            stateLock = Any(),
            currentState = { state },
            persist = { next -> state = next; persistCount += 1 },
            saveSafetySnapshot = { _, _ -> safetySnapshotCount += 1 },
            resetTermSwitchSuppression = {}
        )
    }

    // ---------- 聚合数值 ----------

    @Test
    fun aggregateNumbersAndLabelsFollowBundle() {
        val preview = buildShareCodePreview(
            bundle = bundle(
                campus = GdouCampus.YANGJIANG,
                label = "2026-2027 第二学期",
                totalWeeks = 18,
                courses = listOf(course("c1"), course("c2"), course("c3")),
                moves = listOf(move("m1"), move("m2"))
            ),
            currentCourseCount = 7,
            currentTermLabel = "2026-2027 第二学期",
            currentCampus = GdouCampus.YANGJIANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals(GdouCampus.YANGJIANG, preview.targetCampus)
        assertEquals("阳江校区", preview.targetCampusLabel)
        assertEquals("2026-2027 第二学期", preview.targetTermLabel)
        assertFalse(preview.targetTermMissing)
        assertEquals(18, preview.totalWeeks)
        assertEquals(3, preview.courseCount)
        assertEquals(2, preview.moveCount)
        assertEquals(7, preview.currentCourseCount)
        assertEquals(3, preview.afterImportCourseCount)
        assertFalse(preview.switchesCampus)
        assertFalse(preview.switchesTerm)
        assertNull(preview.switchReminder)
        assertNull(preview.termFallbackNote)
        assertFalse(preview.startDateChanged)
        assertNull(preview.startDateReminder)
        assertEquals("2026-08-31", preview.currentStartDate)
        assertEquals("2026-08-31", preview.targetStartDate)
        assertEquals(
            listOf(
                "将导入：阳江校区 · 2026-2027 第二学期 · 18 周 · 3 条课程 · 2 条调课记录",
                "本机课程 7 → 3 条"
            ),
            preview.previewLines
        )
    }

    @Test
    fun everyCampusUsesExistingChineseLabel() {
        val expected = mapOf(
            GdouCampus.HUGUANG to "湖光校区",
            GdouCampus.HAIBIN to "海滨校区",
            GdouCampus.YANGJIANG to "阳江校区"
        )
        assertEquals(expected.keys, GdouCampus.entries.toSet())
        expected.forEach { (campus, label) ->
            val preview = buildShareCodePreview(
                bundle(campus = campus),
                0,
                "2026-2027 第一学期",
                GdouCampus.HUGUANG,
                currentStartDate = "2026-08-31"
            )
            assertEquals(label, preview.targetCampusLabel)
            assertTrue(preview.summaryLine.startsWith("将导入：$label · "))
        }
    }

    @Test
    fun emptyScheduleCountsZeroToImportedTotal() {
        val preview = buildShareCodePreview(
            bundle = bundle(courses = List(4) { index -> course("c$index") }),
            currentCourseCount = 0,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals(0, preview.currentCourseCount)
        assertEquals(4, preview.afterImportCourseCount)
        assertEquals(4, preview.courseCount)
        assertTrue(preview.previewLines.contains("本机课程 0 → 4 条"))
        assertFalse(preview.switchesCampus)
        assertFalse(preview.switchesTerm)
    }

    @Test
    fun negativeCurrentCourseCountIsClampedToZero() {
        val preview = buildShareCodePreview(
            bundle = bundle(courses = listOf(course("c1"), course("c2"))),
            currentCourseCount = -3,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals(0, preview.currentCourseCount)
        assertEquals(2, preview.afterImportCourseCount)
        assertEquals("本机课程 0 → 2 条", preview.countLine)
    }

    @Test
    fun moveCountReflectsCourseWeekMovesSize() {
        val noMoves = buildShareCodePreview(
            bundle = bundle(moves = emptyList()),
            currentCourseCount = 2,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals(0, noMoves.moveCount)
        assertTrue(noMoves.summaryLine.endsWith("1 条课程 · 0 条调课记录"))

        val withMoves = buildShareCodePreview(
            bundle = bundle(moves = listOf(move("m1"), move("m2"), move("m3"))),
            currentCourseCount = 2,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals(3, withMoves.moveCount)
        assertTrue(withMoves.summaryLine.endsWith("1 条课程 · 3 条调课记录"))
    }

    // ---------- 学期标签兜底与跨校区 / 跨学期提醒 ----------

    @Test
    fun blankTermLabelFallsBackAndDoesNotClaimTermSwitch() {
        listOf("", "   ", "\t\n").forEach { blankLabel ->
            val preview = buildShareCodePreview(
                bundle = bundle(label = blankLabel, courses = listOf(course("c1"), course("c2"))),
                currentCourseCount = 0,
                currentTermLabel = " 2025-2026 第二学期 ",
                currentCampus = GdouCampus.HUGUANG,
                currentStartDate = "2026-08-31"
            )
            assertEquals("学期名未填写", preview.targetTermLabel)
            assertTrue(preview.targetTermMissing)
            assertEquals("2025-2026 第二学期", preview.currentTermLabel)
            // 导入时空学期标签会沿用本机标签：不能误报“将切换学期”。
            assertFalse(preview.switchesTerm)
            assertNull(preview.switchReminder)
            assertEquals("对方未填写学期名，导入后沿用本机学期标签。", preview.termFallbackNote)
            assertTrue(preview.summaryLine.contains("学期名未填写"))
            assertTrue(preview.previewLines.none { line -> line.contains("null", ignoreCase = true) })
            assertTrue(preview.previewLines.contains(preview.termFallbackNote))
        }
    }

    @Test
    fun blankTermLabelOnBothSidesStillUsesFallbackWithoutReminder() {
        val preview = buildShareCodePreview(
            bundle = bundle(label = "  "),
            currentCourseCount = 1,
            currentTermLabel = "",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals("学期名未填写", preview.targetTermLabel)
        assertTrue(preview.targetTermMissing)
        assertFalse(preview.switchesTerm)
        assertFalse(preview.switchesCampus)
        assertNull(preview.switchReminder)
        assertEquals(3, preview.previewLines.size)
    }

    @Test
    fun crossCampusOnlyFlagsCampusAndReminds() {
        val preview = buildShareCodePreview(
            bundle = bundle(campus = GdouCampus.HAIBIN, label = "2026-2027 第一学期"),
            currentCourseCount = 5,
            currentTermLabel = " 2026-2027 第一学期 ",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertTrue(preview.switchesCampus)
        assertFalse(preview.switchesTerm)
        val reminder = preview.switchReminder!!
        assertTrue(reminder.contains("湖光校区"))
        assertTrue(reminder.contains("切换校区"))
        assertFalse(reminder.contains("学期"))
        assertTrue(preview.previewLines.contains(reminder))
        assertEquals(3, preview.previewLines.size)
        assertNull(preview.termFallbackNote)
    }

    @Test
    fun crossTermOnlyFlagsTermAndRemindsWithTrimmedLabels() {
        val preview = buildShareCodePreview(
            bundle = bundle(campus = GdouCampus.HAIBIN, label = " 2026-2027 第二学期 "),
            currentCourseCount = 5,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HAIBIN,
            currentStartDate = "2026-08-31"
        )
        assertFalse(preview.switchesCampus)
        assertTrue(preview.switchesTerm)
        assertEquals("2026-2027 第二学期", preview.targetTermLabel)
        val reminder = preview.switchReminder!!
        assertTrue(reminder.contains("切换学期"))
        assertTrue(reminder.contains("2026-2027 第一学期"))
        assertFalse(reminder.contains("校区"))
        assertTrue(preview.previewLines.contains(reminder))
        assertEquals(3, preview.previewLines.size)
    }

    @Test
    fun crossCampusAndCrossTermFlagsBothAndRemindsOnce() {
        val preview = buildShareCodePreview(
            bundle = bundle(campus = GdouCampus.YANGJIANG, label = "2026-2027 第二学期"),
            currentCourseCount = 5,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertTrue(preview.switchesCampus)
        assertTrue(preview.switchesTerm)
        val reminder = preview.switchReminder!!
        assertTrue(reminder.contains("校区和学期"))
        assertTrue(reminder.contains("湖光校区"))
        assertTrue(reminder.contains("2026-2027 第一学期"))
        assertTrue(preview.previewLines.contains(reminder))
        assertEquals(3, preview.previewLines.size)
        assertNull(preview.termFallbackNote)
    }

    @Test
    fun trimmedEqualLabelsDoNotCountAsCrossTerm() {
        val preview = buildShareCodePreview(
            bundle = bundle(campus = GdouCampus.HUGUANG, label = "  2026-2027 第一学期  "),
            currentCourseCount = 0,
            currentTermLabel = "\t2026-2027 第一学期\n",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertFalse(preview.switchesCampus)
        assertFalse(preview.switchesTerm)
        assertNull(preview.switchReminder)
        assertEquals("2026-2027 第一学期", preview.targetTermLabel)
        assertEquals("2026-2027 第一学期", preview.currentTermLabel)
        assertFalse(preview.targetTermMissing)
    }

    @Test
    fun nonBlankTargetOverBlankCurrentCountsAsTermSwitch() {
        val preview = buildShareCodePreview(
            bundle = bundle(label = "2026-2027 第一学期"),
            currentCourseCount = 0,
            currentTermLabel = "   ",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertTrue(preview.switchesTerm)
        assertFalse(preview.targetTermMissing)
        assertTrue(preview.switchReminder!!.contains("切换学期"))
    }

    // ---------- 开学日变化提醒（UI-B1：只比学期名会漏报被覆盖的开学日） ----------

    @Test
    fun sameTermLabelWithDifferentStartDateShowsExplicitOldAndNewDateReminder() {
        val preview = buildShareCodePreview(
            bundle = bundle(label = "2026-2027 第一学期", semesterStartDate = "2026-09-07"),
            currentCourseCount = 3,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertFalse(preview.switchesCampus)
        assertFalse(preview.switchesTerm)
        assertNull(preview.switchReminder)
        assertTrue(preview.startDateChanged)
        assertEquals("2026-08-31", preview.currentStartDate)
        assertEquals("2026-09-07", preview.targetStartDate)
        val reminder = preview.startDateReminder!!
        assertEquals("开学日将由 2026-08-31 改为 2026-09-07，周次日期会随之调整。", reminder)
        assertTrue(reminder.contains("2026-08-31"))
        assertTrue(reminder.contains("2026-09-07"))
        assertTrue(reminder.contains("周次日期"))
        assertEquals(
            listOf(
                "将导入：湖光校区 · 2026-2027 第一学期 · 20 周 · 1 条课程 · 0 条调课记录",
                "本机课程 3 → 1 条",
                reminder
            ),
            preview.previewLines
        )
    }

    @Test
    fun sameStartDateDoesNotRemindEvenWhenWhitespaceDiffers() {
        val preview = buildShareCodePreview(
            bundle = bundle(semesterStartDate = " 2026-08-31 "),
            currentCourseCount = 0,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "\t2026-08-31\n"
        )
        assertFalse(preview.startDateChanged)
        assertNull(preview.startDateReminder)
        assertEquals("2026-08-31", preview.targetStartDate)
        assertEquals("2026-08-31", preview.currentStartDate)
        assertFalse(preview.previewLines.any { it.contains("开学日") })
        assertEquals(2, preview.previewLines.size)
    }

    @Test
    fun blankTargetStartDateKeepsLocalDateAndNeverReminds() {
        listOf("", "   ", "\t\n").forEach { blankStartDate ->
            val preview = buildShareCodePreview(
                bundle = bundle(semesterStartDate = blankStartDate),
                currentCourseCount = 2,
                currentTermLabel = "2026-2027 第一学期",
                currentCampus = GdouCampus.HUGUANG,
                currentStartDate = "2026-08-31"
            )
            assertFalse(preview.startDateChanged)
            assertNull(preview.startDateReminder)
            assertNull(preview.targetStartDate)
            assertEquals("2026-08-31", preview.currentStartDate)
            assertFalse(preview.previewLines.any { it.contains("开学日") })
            assertEquals(2, preview.previewLines.size)
        }
    }

    @Test
    fun differentTermLabelStillRemindsAndCombinesWithStartDateReminder() {
        val labelOnly = buildShareCodePreview(
            bundle = bundle(label = "2026-2027 第二学期", semesterStartDate = "2026-08-31"),
            currentCourseCount = 2,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertTrue(labelOnly.switchesTerm)
        assertFalse(labelOnly.startDateChanged)
        assertNull(labelOnly.startDateReminder)
        assertTrue(labelOnly.switchReminder!!.contains("切换学期"))
        assertEquals(3, labelOnly.previewLines.size)

        val allChanged = buildShareCodePreview(
            bundle = bundle(
                campus = GdouCampus.HAIBIN,
                label = "2026-2027 第二学期",
                semesterStartDate = "2026-09-07"
            ),
            currentCourseCount = 2,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertTrue(allChanged.switchesCampus)
        assertTrue(allChanged.switchesTerm)
        assertTrue(allChanged.startDateChanged)
        assertTrue(allChanged.switchReminder!!.contains("校区和学期"))
        assertEquals("开学日将由 2026-08-31 改为 2026-09-07，周次日期会随之调整。", allChanged.startDateReminder)
        assertEquals(4, allChanged.previewLines.size)
        assertTrue(
            allChanged.previewLines.indexOf(allChanged.switchReminder!!) <
                allChanged.previewLines.indexOf(allChanged.startDateReminder!!)
        )
    }

    @Test
    fun invalidStartDatesAreHandledSafelyWithoutCrash() {
        // 非法目标日期：生产解析器会直接拒绝，纯函数保守忽略（不当作变化、不崩溃、无提醒）。
        listOf("not-a-date", "2026-02-30", "2026-8-31", "20260831", "2026/09/07").forEach { invalid ->
            val preview = buildShareCodePreview(
                bundle = bundle(semesterStartDate = invalid),
                currentCourseCount = 1,
                currentTermLabel = "2026-2027 第一学期",
                currentCampus = GdouCampus.HUGUANG,
                currentStartDate = "2026-08-31"
            )
            assertFalse("非法目标开学日不应报变化：$invalid", preview.startDateChanged)
            assertNull(preview.startDateReminder)
            assertNull(preview.targetStartDate)
            assertEquals(2, preview.previewLines.size)
        }

        // 本机值缺失或非法：有效目标日期导入后会写入，按“变化”提醒且不回显本机脏值。
        listOf("", "   ", "坏日期").forEach { badLocal ->
            val preview = buildShareCodePreview(
                bundle = bundle(semesterStartDate = "2026-09-07"),
                currentCourseCount = 1,
                currentTermLabel = "2026-2027 第一学期",
                currentCampus = GdouCampus.HUGUANG,
                currentStartDate = badLocal
            )
            assertTrue(preview.startDateChanged)
            assertEquals("2026-09-07", preview.targetStartDate)
            val reminder = preview.startDateReminder!!
            assertTrue(reminder.contains("2026-09-07"))
            assertTrue(reminder.contains("本机未填写或无效"))
            assertFalse(reminder.contains("坏日期"))
            assertNull(preview.switchReminder)
            assertEquals(3, preview.previewLines.size)
        }
    }

    // ---------- 隐私：只聚合，不泄漏明细 ----------

    @Test
    fun previewNeverLeaksCourseTeacherOrOtherDetails() {
        val courseToken = "SYNTH_COURSE_NAME_9f3a"
        val teacherToken = "SYNTH_TEACHER_71bd"
        val locationToken = "SYNTH_ROOM_c2d8"
        val noteToken = "SYNTH_NOTE_4a6e"
        val moveTargetToken = "SYNTH_MOVE_TARGET_0b1c"
        val syntheticBundle = bundle(
            courses = listOf(
                course(
                    id = "secret-1",
                    name = "$courseToken 高等数学",
                    teacher = teacherToken,
                    location = locationToken,
                    note = noteToken
                ),
                course(id = "secret-2", name = "另一门合成课程", teacher = "另一位合成教师")
            ),
            moves = listOf(
                move("m1", sourceName = courseToken).copy(
                    targetName = moveTargetToken,
                    targetTeacher = teacherToken,
                    targetLocation = locationToken,
                    noteSuffix = noteToken
                )
            )
        )
        val preview = buildShareCodePreview(
            syntheticBundle,
            currentCourseCount = 1,
            currentTermLabel = "2026-2027 第一学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        val displayText = buildString {
            appendLine(preview.summaryLine)
            appendLine(preview.countLine)
            preview.previewLines.forEach { appendLine(it) }
            appendLine(preview.toString())
        }
        val sensitiveTokens = listOf(courseToken, teacherToken, locationToken, noteToken, moveTargetToken)
        sensitiveTokens.forEach { token ->
            assertFalse("预览不得包含明细标记 $token", displayText.contains(token))
        }
        // 先证明标记确实存在于输入分享包，避免测试空转。
        val rawJson = RepositoryJson.compact.encodeToString(syntheticBundle)
        sensitiveTokens.forEach { token -> assertTrue("合成标记应存在于输入包：$token", rawJson.contains(token)) }
        // 聚合数值仍然完整可见。
        assertEquals(2, preview.courseCount)
        assertEquals(1, preview.moveCount)
        assertTrue(preview.summaryLine.contains("2 条课程"))
        assertTrue(preview.summaryLine.contains("1 条调课记录"))
    }

    // ---------- 生产解析入口 + 只读语义 ----------

    @Test
    fun productionParserThenPreviewReportsNormalizedAggregatesWithoutWriting() {
        val harness = CoordinatorHarness()
        val courses = List(4) { index ->
            val start = 1 + (index % 3) * 2
            course(
                id = "p$index",
                name = "合成课程 $index",
                teacher = "合成教师 $index",
                day = index % 5 + 1,
                start = start,
                end = start + 1
            )
        }
        val raw = RepositoryJson.compact.encodeToString(
            bundle(
                campus = GdouCampus.HAIBIN,
                label = "2026-2027 第一学期",
                totalWeeks = 18,
                courses = courses,
                moves = listOf(move("m1"), move("m2"))
            )
        )
        val parsed = harness.coordinator.parseScheduleShareCode(raw).getOrThrow()
        val preview = buildShareCodePreview(
            bundle = parsed,
            currentCourseCount = 3,
            currentTermLabel = "2025-2026 第二学期",
            currentCampus = GdouCampus.HUGUANG,
            currentStartDate = "2026-08-31"
        )
        assertEquals("海滨校区", preview.targetCampusLabel)
        assertEquals("2026-2027 第一学期", preview.targetTermLabel)
        assertEquals(18, preview.totalWeeks)
        assertEquals(4, preview.courseCount)
        assertEquals(4, preview.afterImportCourseCount)
        assertEquals(2, preview.moveCount)
        assertTrue(preview.switchesCampus)
        assertTrue(preview.switchesTerm)
        assertFalse(preview.startDateChanged)
        assertNull(preview.startDateReminder)
        assertEquals("本机课程 3 → 4 条", preview.countLine)
        // 预检（解析 + 构建预览）是只读的：不落盘、不写安全快照、不改状态。
        assertEquals(0, harness.persistCount)
        assertEquals(0, harness.safetySnapshotCount)
        assertEquals(AppDataSnapshot(), harness.state)
    }

    @Test
    fun invalidCodeFailsWithInlineFriendlyMessageAndNoWrites() {
        val harness = CoordinatorHarness()
        val badInputs = listOf(
            "not-a-share-code" to "未识别到有效的海屿课表分享码",
            "http://example.invalid/no-json" to "未识别到有效的海屿课表分享码",
            "{\"format\":\"HAIYU_GDOU_V1\",\"courses\":[]}" to "分享码中不包含课程数据"
        )
        badInputs.forEach { (raw, expectedMessage) ->
            val result = harness.coordinator.parseScheduleShareCode(raw)
            assertTrue(result.isFailure)
            assertEquals(expectedMessage, normalizeShareCodePreviewError(result.exceptionOrNull()))
        }
        assertEquals(0, harness.persistCount)
        assertEquals(0, harness.safetySnapshotCount)
        assertEquals(AppDataSnapshot(), harness.state)
    }

    @Test
    fun malformedJsonInlineMessageDropsEmbeddedRawInputSnippet() {
        val harness = CoordinatorHarness()
        val rawMarker = "SYNTH_RAW_CODE_MARKER_5c9d"
        val raw = "{\"campus\":$rawMarker}"
        val failure = harness.coordinator.parseScheduleShareCode(raw)
        assertTrue(failure.isFailure)
        val rawMessage = failure.exceptionOrNull()?.message.orEmpty()
        // 先确认底层异常消息确实附带了原文片段，避免测试空转。
        assertTrue(rawMessage.contains("JSON input:"))
        assertTrue(rawMessage.contains(rawMarker))
        val inline = normalizeShareCodePreviewError(failure.exceptionOrNull())
        assertTrue(inline.startsWith("分享码格式有误："))
        assertFalse(inline.contains(rawMarker))
        assertFalse(inline.contains("JSON input:"))
        assertFalse(inline.contains("\n"))
        assertFalse(inline.contains("JsonDecodingException"))
        assertEquals(0, harness.persistCount)
        assertEquals(0, harness.safetySnapshotCount)
        assertEquals(AppDataSnapshot(), harness.state)
    }

    // ---------- 对话框辅助状态决策（纯函数） ----------

    @Test
    fun shouldStartPreviewRequiresNonBlankInputAndNoInFlightRequest() {
        assertFalse(shouldStartShareCodePreview("", false))
        assertFalse(shouldStartShareCodePreview("   \n\t ", false))
        assertFalse(shouldStartShareCodePreview("   \n\t ", true))
        assertTrue(shouldStartShareCodePreview("{\"campus\":\"HUGUANG\"}", false))
        // 正在校验时重复点击必须被防抖。
        assertFalse(shouldStartShareCodePreview("{\"campus\":\"HUGUANG\"}", true))
    }

    @Test
    fun previewErrorNormalizationKeepsOnlySingleLineMessage() {
        assertEquals(
            "分享码过长（超过 2 MB 上限），已拒绝读取",
            normalizeShareCodePreviewError(IllegalArgumentException("分享码过长（超过 2 MB 上限），已拒绝读取"))
        )
        assertEquals(
            "分享码格式有误： Unexpected JSON token",
            normalizeShareCodePreviewError(IllegalArgumentException(" 分享码格式有误：\n  Unexpected   JSON\ttoken  "))
        )
        assertEquals(
            "分享码校验失败，请检查是否复制完整后重试",
            normalizeShareCodePreviewError(null)
        )
        assertEquals(
            "分享码校验失败，请检查是否复制完整后重试",
            normalizeShareCodePreviewError(IllegalStateException())
        )
        assertEquals(
            "分享码校验失败，请检查是否复制完整后重试",
            normalizeShareCodePreviewError(IllegalArgumentException("   "))
        )
    }

    @Test
    fun previewErrorNormalizationDropsExceptionIdentityAndStackAndCapsLength() {
        val withStack = IllegalStateException("坏码").apply { fillInStackTrace() }
        val normalized = normalizeShareCodePreviewError(withStack)
        assertEquals("坏码", normalized)
        assertFalse(normalized.contains("Exception"))
        assertFalse(normalized.contains("java."))
        assertFalse(normalized.contains("\n"))
        assertFalse(normalized.contains("at "))

        val long = normalizeShareCodePreviewError(IllegalArgumentException("错".repeat(500)))
        assertTrue(long.endsWith("…"))
        assertEquals(161, long.length)
    }

    // ---------- 接线 tripwire（仅源码字符串辅助检查；行为由上方纯函数 / 生产解析入口测试证明） ----------

    @Test
    fun hostsAndDialogWirePreviewContextWithoutBreakingLegacyDefaults() {
        val screen = mainFile("java/io/github/rex25415/haiyu/schedule/ui/screens/ScheduleScreen.kt")
        val screenStart = screen.indexOf("ScheduleShareCodeDialog(")
        assertTrue("ScheduleScreen 应保留 ScheduleShareCodeDialog 调用点", screenStart >= 0)
        val screenCall = screen.substring(screenStart, minOf(screen.length, screenStart + 900))
        assertTrue(screenCall.contains("onPreviewCode = onParsePartnerShareCode"))
        assertTrue(screenCall.contains("currentCourseCount = snapshot.courses.size"))
        assertTrue(screenCall.contains("currentTermLabel = settings.academicYearLabel"))
        assertTrue(screenCall.contains("currentCampus = settings.campus"))
        assertTrue(screenCall.contains("currentStartDate = snapshot.settings.semesterStartDate"))

        val app = mainFile("java/io/github/rex25415/haiyu/schedule/ui/HaiyuApp.kt")
        val appStart = app.indexOf("ScheduleShareCodeDialog(")
        assertTrue("HaiyuApp 应保留全局 ScheduleShareCodeDialog 调用点", appStart >= 0)
        val appCall = app.substring(appStart, minOf(app.length, appStart + 1000))
        assertTrue(appCall.contains("onPreviewCode = { raw -> repo.parseScheduleShareCode(raw) }"))
        assertTrue(appCall.contains("currentCourseCount = snapshot.courses.size"))
        assertTrue(appCall.contains("currentTermLabel = snapshot.settings.academicYearLabel"))
        assertTrue(appCall.contains("currentCampus = snapshot.settings.campus"))
        assertTrue(appCall.contains("currentStartDate = snapshot.settings.semesterStartDate"))
        assertTrue(appCall.contains("onImportCode = { importShareCode(it, jumpToSchedule = true) }"))

        val dialogs = mainFile("java/io/github/rex25415/haiyu/schedule/ui/components/StudentToolboxDialogs.kt")
        val dialogStart = dialogs.indexOf("fun ScheduleShareCodeDialog(")
        assertTrue(dialogStart >= 0)
        val dialogBlock = dialogs.substring(dialogStart, minOf(dialogs.length, dialogStart + 16000))
        // 新参数全部带默认值：旧调用方 / 旧测试不传也能编译并保持直接确认行为。
        assertTrue(dialogBlock.contains("onPreviewCode: ((String) -> Result<ScheduleShareBundle>)? = null"))
        assertTrue(dialogBlock.contains("currentCourseCount: Int = 0"))
        assertTrue(dialogBlock.contains("currentTermLabel: String = \"\""))
        assertTrue(dialogBlock.contains("currentCampus: GdouCampus = GdouCampus.HUGUANG"))
        assertTrue(dialogBlock.contains("currentStartDate: String = \"\""))
        assertTrue("预检调用透传本机开学日", dialogBlock.contains("currentStartDate = currentStartDate"))
        assertTrue("确认卡渲染开学日变化提醒", dialogBlock.contains("preview.startDateReminder?.let"))
        assertTrue("后台线程解析", dialogBlock.contains("withContext(Dispatchers.Default)"))
        assertTrue("请求 token 丢弃过期结果", dialogBlock.contains("if (previewRequestToken != requestToken) return@launch"))
        assertTrue("空回调走旧确认路径", dialogBlock.contains("if (onPreviewCode == null) {"))
        assertTrue(dialogBlock.contains("正在校验分享码…"))
        assertTrue(dialogBlock.contains("覆盖当前课表并导入？"))
        assertTrue("确认后仅调用一次原 onImportCode", dialogBlock.contains("onImportCode(pending.raw)"))
    }

    // ---------- 合成数据辅助（全部为虚构内容） ----------

    /** 仅供上面的源码 tripwire 定位 main 源文件；与既有护栏测试相同的定位方式。 */
    private fun mainFile(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main")
            val nested = File(dir, "app/src/main")
            val root = when {
                direct.isDirectory -> direct
                nested.isDirectory -> nested
                else -> null
            }
            if (root != null) return File(root, relative).readText(Charsets.UTF_8).replace("\r\n", "\n")
            dir = dir.parentFile
        }
        error("无法定位 app/src/main（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun course(
        id: String,
        name: String = "合成课程$id",
        teacher: String = "",
        location: String = "",
        note: String = "",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = listOf(1, 2, 3)
    ): CourseItem = CourseItem(
        id = id,
        name = name,
        teacher = teacher,
        location = location,
        note = note,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = weeks
    )

    private fun move(id: String, sourceName: String = "合成课程$id"): CourseWeekMove = CourseWeekMove(
        id = id,
        sourceName = sourceName,
        sourceDayOfWeek = 1,
        sourceStartSection = 1,
        sourceEndSection = 2,
        sourceWeek = 2,
        targetWeek = 3,
        targetDayOfWeek = 2,
        targetStartSection = 3,
        targetEndSection = 4
    )

    private fun bundle(
        campus: GdouCampus = GdouCampus.HUGUANG,
        label: String = "2026-2027 第一学期",
        totalWeeks: Int = 20,
        courses: List<CourseItem> = listOf(course("c1")),
        moves: List<CourseWeekMove> = emptyList(),
        semesterStartDate: String = "2026-08-31"
    ): ScheduleShareBundle = ScheduleShareBundle(
        format = SHARE_BUNDLE_FORMAT_V1,
        campus = campus,
        semesterStartDate = semesterStartDate,
        totalWeeks = totalWeeks,
        academicYearLabel = label,
        courses = courses,
        courseWeekMoves = moves
    )
}
