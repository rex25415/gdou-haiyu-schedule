package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Round 12「日历导出 2.0」行为矩阵。
 *
 * 用合成的课程/考试/DDL 测试，不依赖 Android、系统时区或真实数据；所有时间断言均以
 * Asia/Shanghai → UTC 的预期文本为准。
 */
class Round12IcsExportTest {

    private val now = Instant.parse("2026-11-24T12:00:00Z")
    private val settings = AppSettings(
        campus = GdouCampus.HUGUANG,
        semesterStartDate = "2026-08-31",
        totalWeeks = 20,
        academicYearLabel = "2026-2027 第一学期"
    )

    private fun exam(
        id: String = "exam-1",
        name: String = "高等数学",
        academicYear: String = "2026-2027",
        semester: String = "第一学期",
        examType: String = "期末考试",
        timeRaw: String = "2026-12-28(08:00-10:00)",
        location: String = "广学楼A101",
        seat: String = "18"
    ) = ExamItem(
        id = id,
        academicYear = academicYear,
        semester = semester,
        courseName = name,
        examTimeRaw = timeRaw,
        location = location,
        seatNumber = seat,
        examType = examType,
        campus = "湖光校区"
    )

    private fun task(
        id: String = "task-1",
        title: String = "实验报告",
        courseName: String = "大学物理",
        dueDate: String = "2026-12-31",
        dueTime: String = "23:59",
        note: String = "带计算器",
        isDone: Boolean = false
    ) = TodoTaskItem(
        id = id,
        title = title,
        courseName = courseName,
        dueDate = dueDate,
        dueTime = dueTime,
        note = note,
        isDone = isDone
    )

    private fun snapshot(
        courses: List<CourseItem> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        tasks: List<TodoTaskItem> = emptyList()
    ) = AppDataSnapshot(courses = courses, exams = exams, tasks = tasks, settings = settings)

    private fun export(snapshot: AppDataSnapshot, at: Instant = now): String =
        IcsExporter.buildIcsCalendarContent(snapshot, at)

    private fun unfold(ics: String): String = ics.replace("\r\n ", "")

    /** 去掉 BEGIN/END 的外层，保留折行后的原样；断言用对应展开后的 events()。 */
    private fun eventBlocks(ics: String): List<String> =
        unfold(ics).split("BEGIN:VEVENT").drop(1).map { it.substringBefore("END:VEVENT") }

    private fun uidLines(ics: String): List<String> =
        unfold(ics).split("\r\n").filter { it.startsWith("UID:") }.map { it.removePrefix("UID:") }

    private fun blockNamed(ics: String, summary: String): String =
        eventBlocks(ics).single { it.contains("SUMMARY:$summary\r\n") }

    private fun assertPhysicalLinesAreFolded(ics: String) {
        ics.split("\r\n").forEach { line ->
            assertTrue(
                "物理行超过 75 UTF-8 octets: ${line.take(24)}…",
                line.toByteArray(Charsets.UTF_8).size <= 75
            )
        }
        assertFalse("不能含裸 CR", ics.replace("\r\n", "").contains('\r'))
        assertFalse("不能含裸 LF", ics.replace("\r\n", "").contains('\n'))
        assertTrue("折行应续行缩进", ics.split("\r\n").any { it.startsWith(" ") })
    }

    private val uidPattern = Regex("""^[0-9a-f]{24}-(?:exam|task)@haiyu-schedule\.local$""")

    @Test
    fun onlyExamsAndOpenTasksExportWithoutAnyCourses() {
        val ics = export(snapshot(exams = listOf(exam()), tasks = listOf(task())))

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertEquals(2, ics.split("BEGIN:VEVENT").size - 1)
        val unfolded = unfold(ics)
        assertTrue(unfolded.contains("SUMMARY:考试｜高等数学\r\n"))
        assertTrue(unfolded.contains("SUMMARY:截止｜实验报告\r\n"))
        assertFalse("考试和 DDL 不得携带新 VALARM", unfolded.contains("VALARM"))
        assertPhysicalLinesAreFolded(ics)
    }

    @Test
    fun emptyOrOnlyCompletedAndCountdownContentReturnsEmpty() {
        assertEquals("", export(snapshot()))
        assertEquals(
            "",
            export(
                snapshot(
                    exams = listOf(exam(timeRaw = "2027-01-01(00:00-00:00)", examType = "放假倒数日")),
                    tasks = listOf(task(isDone = true))
                )
            )
        )
    }

    @Test
    fun completedTasksAndCountdownExamsAreExcludedFromMixedContent() {
        val ics = export(
            snapshot(
                exams = listOf(
                    exam(id = "real", name = "真实考试"),
                    exam(id = "holiday", name = "放假倒计时", examType = "放假倒数日"),
                    exam(id = "anniversary", name = "校庆纪念日", examType = "纪念日")
                ),
                tasks = listOf(
                    task(id = "open", title = "要交的作业"),
                    task(id = "done", title = "已完成作业", isDone = true)
                )
            )
        )
        val unfolded = unfold(ics)
        assertEquals(2, ics.split("BEGIN:VEVENT").size - 1)
        assertTrue(unfolded.contains("SUMMARY:考试｜真实考试\r\n"))
        assertTrue(unfolded.contains("SUMMARY:截止｜要交的作业\r\n"))
        assertFalse(unfolded.contains("放假倒计时"))
        assertFalse(unfolded.contains("校庆纪念日"))
        assertFalse(unfolded.contains("已完成作业"))
    }

    @Test
    fun addingExamAndTaskDoesNotAlterExistingCourseEventBytes() {
        val course = CourseItem(
            id = "c1",
            name = "海洋科学导论",
            teacher = "张老师",
            location = "钟海楼0203",
            dayOfWeek = 1,
            startSection = 1,
            endSection = 2,
            weeks = listOf(1, 2),
            note = "带实验册"
        )
        val courseOnly = export(snapshot(courses = listOf(course)))
        val mixed = export(snapshot(courses = listOf(course), exams = listOf(exam()), tasks = listOf(task())))

        val courseEvent = courseOnly.substringAfter("BEGIN:VEVENT").substringBefore("END:VEVENT")
        assertTrue("新旧混合导出必须逐字节保留课程 VEVENT 段", mixed.contains("BEGIN:VEVENT$courseEvent" + "END:VEVENT"))
        assertEquals(2 + 1 + 1, mixed.split("BEGIN:VEVENT").size - 1)
    }

    @Test
    fun examTimesConvertFromShanghaiToUtcIncludingLateNightAndDateRollover() {
        val ics = export(
            snapshot(
                exams = listOf(
                    exam(id = "early", name = "早场", timeRaw = "2026-12-28(08:00-10:00)"),
                    exam(id = "late", name = "晚场", timeRaw = "2026-12-28(22:00-23:30)"),
                    exam(id = "late-start", name = "深夜场", timeRaw = "2026-12-28(23:30-23:59)"),
                    exam(id = "overnight", name = "跨零点场", timeRaw = "2026-12-28(23:30-01:00)"),
                    exam(id = "after-midnight", name = "凌晨场", timeRaw = "2026-12-29(00:30-01:30)")
                )
            )
        )

        val early = blockNamed(ics, "考试｜早场")
        assertTrue(early.contains("DTSTART:20261228T000000Z\r\n"))
        assertTrue(early.contains("DTEND:20261228T020000Z\r\n"))
        val late = blockNamed(ics, "考试｜晚场")
        assertTrue(late.contains("DTSTART:20261228T140000Z\r\n"))
        assertTrue(late.contains("DTEND:20261228T153000Z\r\n"))
        val lateStart = blockNamed(ics, "考试｜深夜场")
        assertTrue(lateStart.contains("DTSTART:20261228T153000Z\r\n"))
        assertTrue(lateStart.contains("DTEND:20261228T155900Z\r\n"))
        // GdouTimeRules.parseExamTimeWindow 把跨零点结束归一到次日 01:30；导出按次日计算 DTEND。
        val overnight = blockNamed(ics, "考试｜跨零点场")
        assertTrue(overnight.contains("DTSTART:20261228T153000Z\r\n"))
        assertTrue(overnight.contains("DTEND:20261228T173000Z\r\n"))
        // 上海 00:30 对应 UTC 前一自然日 16:30，不能沿用本机时区。
        val afterMidnight = blockNamed(ics, "考试｜凌晨场")
        assertTrue(afterMidnight.contains("DTSTART:20261228T163000Z\r\n"))
        assertTrue(afterMidnight.contains("DTEND:20261228T173000Z\r\n"))
        assertFalse(unfold(ics).contains("TZID="))
        assertPhysicalLinesAreFolded(ics)
    }

    @Test
    fun ddlUsesExclusiveNextDayAllDayDateAcrossMonthAndLeapYear() {
        val ics = export(
            snapshot(
                tasks = listOf(
                    task(id = "new-year", title = "跨年作业", dueDate = "2026-12-31", dueTime = "23:59"),
                    task(id = "month-end", title = "月底作业", dueDate = "2027-01-31", dueTime = ""),
                    task(id = "feb-normal", title = "平年二月作业", dueDate = "2026-02-28", dueTime = "09:00"),
                    task(id = "feb-leap", title = "闰年二月作业", dueDate = "2028-02-28", dueTime = "09:00")
                )
            )
        )
        val blocks = eventBlocks(ics)
        assertEquals(4, blocks.size)
        assertTrue(blocks.all { it.contains("TRANSP:TRANSPARENT\r\n") })
        assertTrue(blocks.none { it.contains("VALARM") })

        val newYear = blockNamed(ics, "截止｜跨年作业")
        assertTrue(newYear.contains("DTSTART;VALUE=DATE:20261231\r\n"))
        assertTrue(newYear.contains("DTEND;VALUE=DATE:20270101\r\n"))
        assertFalse(newYear.contains("DTEND;VALUE=DATE:20261231\r\n"))
        assertTrue(newYear.contains("截止时间：23:59"))
        assertTrue(newYear.contains("所属课程：大学物理"))
        assertTrue(newYear.contains("备注：带计算器"))

        val monthEnd = blockNamed(ics, "截止｜月底作业")
        assertTrue(monthEnd.contains("DTSTART;VALUE=DATE:20270131\r\n"))
        assertTrue(monthEnd.contains("DTEND;VALUE=DATE:20270201\r\n"))
        assertTrue(monthEnd.contains("截止时间：全天"))

        val febNormal = blockNamed(ics, "截止｜平年二月作业")
        assertTrue(febNormal.contains("DTSTART;VALUE=DATE:20260228\r\n"))
        assertTrue(febNormal.contains("DTEND;VALUE=DATE:20260301\r\n"))
        val febLeap = blockNamed(ics, "截止｜闰年二月作业")
        assertTrue(febLeap.contains("DTSTART;VALUE=DATE:20280228\r\n"))
        assertTrue(febLeap.contains("DTEND;VALUE=DATE:20280229\r\n"))
        assertPhysicalLinesAreFolded(ics)
    }

    @Test
    fun invalidExamAndTaskFieldsAreSkippedIndividuallyAndLegacyHourIsNormalized() {
        val badExams = listOf(
            exam(id = "bad-date", name = "坏日期考试", timeRaw = "2026-02-30(09:00-10:00)"),
            exam(id = "bad-text", name = "坏文本考试", timeRaw = "考试时间待定"),
            exam(id = "bad-empty", name = "空时间考试", timeRaw = "")
        )
        val badTasks = listOf(
            task(id = "bad-day", title = "坏日期作业", dueDate = "2026-02-30"),
            task(id = "bad-empty-day", title = "空日期作业", dueDate = ""),
            task(id = "bad-hour", title = "坏小时作业", dueTime = "25:00"),
            task(id = "bad-minute", title = "坏分钟作业", dueTime = "09:60")
        )
        // D2（dueTime 口径统一）合并后：`9:00` 是合法的旧数据格式，统一解析为 09:00 并照常导出，
        // 不再被当作非法项丢弃；非法的小时/分钟仍逐项跳过。
        val legacyHourTasks = listOf(task(id = "good-legacy-hour", title = "不补零作业", dueTime = "9:00"))
        val mixed = snapshot(
            exams = badExams + exam(id = "good", name = "有效考试"),
            tasks = badTasks + legacyHourTasks + task(id = "good", title = "有效作业")
        )
        val unfolded = unfold(export(mixed))
        assertEquals(3, eventBlocks(export(mixed)).size)
        assertTrue(unfolded.contains("SUMMARY:考试｜有效考试\r\n"))
        assertTrue(unfolded.contains("SUMMARY:截止｜有效作业\r\n"))
        assertTrue(unfolded.contains("SUMMARY:截止｜不补零作业\r\n"))
        assertTrue(unfolded.contains("截止时间：09:00"))
        // 合法旧格式已导出到截止日当天，不得把 09:00 当无效项或跨日错位。
        assertTrue(unfolded.contains("DTSTART;VALUE=DATE:20261231\r\n"))
        (badExams.map { it.courseName } + badTasks.map { it.title }).forEach { skipped ->
            assertFalse("非法项不应生成事件：$skipped", unfolded.contains(skipped))
        }
        assertEquals("", export(snapshot(exams = badExams, tasks = badTasks)))
    }

    @Test
    fun examSummarySeatAndLocationAreEscapedAndFoldWithoutLosingInformation() {
        val richExam = exam(
            name = "高数, 期末; 重点\\A",
            examType = "期末考试;笔试",
            location = "广学楼, A101; 东",
            seat = "18号,靠窗"
        )
        val richTask = task(
            title = "实验报告, 第一版; 最终\\稿",
            courseName = "物理,实验;A",
            note = "带计算器\\2B\n第二行"
        )
        val ics = export(snapshot(exams = listOf(richExam), tasks = listOf(richTask)))
        val unfolded = unfold(ics)

        assertTrue(unfolded.contains("""SUMMARY:考试｜高数\, 期末\; 重点\\A"""))
        assertTrue(unfolded.contains("""SUMMARY:截止｜实验报告\, 第一版\; 最终\\稿"""))
        assertTrue(unfolded.contains("""LOCATION:广学楼\, A101\; 东"""))
        assertTrue(unfolded.contains("考试类型：期末考试\\;笔试"))
        assertTrue(unfolded.contains("""座位号：18号\,靠窗"""))
        assertTrue(unfolded.contains("开考时间：2026-12-28 08:00"))
        assertTrue(unfolded.contains("结束时间：2026-12-28 10:00"))
        assertTrue(unfolded.contains("""地点：广学楼\, A101\; 东"""))
        assertTrue(unfolded.contains("截止日期：2026-12-31"))
        assertTrue(unfolded.contains("截止时间：23:59"))
        assertTrue(unfolded.contains("""所属课程：物理\,实验\;A"""))
        assertTrue(unfolded.contains("""备注：带计算器\\2B\n第二行"""))
        assertFalse(unfolded.contains("VALARM"))
        assertPhysicalLinesAreFolded(ics)
    }

    @Test
    fun examWithBlankLocationAndSeatStaysReadableAndOmitsLocationProperty() {
        val ics = export(
            snapshot(
                exams = listOf(exam(location = "  ", seat = " "))
            )
        )
        val unfolded = unfold(ics)
        val block = eventBlocks(ics).single()
        assertFalse(block.contains("LOCATION:"))
        assertFalse(block.contains("座位号："))
        assertTrue(unfolded.contains("SUMMARY:考试｜高等数学\r\n"))
        assertTrue(unfolded.contains("考试类型：期末考试"))
        assertTrue(unfolded.contains("开考时间：2026-12-28 08:00"))
        assertTrue(unfolded.contains("结束时间：2026-12-28 10:00"))
        assertTrue(unfolded.contains("地点：待定"))
    }

    @Test
    fun examUidIsStableAcrossResyncEditsAndRandomIds() {
        val base = exam(id = "random-old-id")
        val baseUid = uidLines(export(snapshot(exams = listOf(base)))).single()
        assertTrue("考试 UID 应为 24 hex + -exam 后缀：$baseUid", uidPattern.matches(baseUid))

        val resynced = base.copy(
            id = "another-random-id-after-sync",
            location = "科技楼B202",
            seatNumber = "42",
            examTimeRaw = "2026-12-29(14:30-16:30)"
        )
        val resyncedUid = uidLines(export(snapshot(exams = listOf(resynced)), at = Instant.parse("2026-12-01T00:00:00Z"))).single()
        assertEquals("改地点/时间/座号或重新同步换 id 不得改变考试 UID", baseUid, resyncedUid)
        assertFalse(uidLines(export(snapshot(exams = listOf(resynced)))).single().contains("random"))
    }

    @Test
    fun examUidChangesWithEachIdentityFieldAndDuplicatesRemainDistinctAndStable() {
        val base = exam(id = "base")
        val variants = listOf(
            base,
            base.copy(id = "a", academicYear = "2027-2028"),
            base.copy(id = "b", semester = "第二学期"),
            base.copy(id = "c", examType = "补考"),
            base.copy(id = "d", courseName = "大学英语")
        )
        val variantUids = variants.map { uidLines(export(snapshot(exams = listOf(it)))).single() }
        assertEquals("学年/学期/类型/课程名任一变化都应是不同 UID", 5, variantUids.toSet().size)
        variantUids.forEach { assertTrue(uidPattern.matches(it)) }

        val duplicateA = base.copy(id = "dup-a", seatNumber = "1")
        val duplicateB = base.copy(id = "dup-b", seatNumber = "2")
        val duplicateUids = uidLines(export(snapshot(exams = listOf(duplicateA, duplicateB))))
        assertEquals(2, duplicateUids.size)
        assertEquals("语义重复的两场考试不能共用 UID", 2, duplicateUids.toSet().size)
        val fresh = listOf(duplicateA.copy(id = "fresh-a"), duplicateB.copy(id = "fresh-b"))
        assertEquals(duplicateUids.toSet(), uidLines(export(snapshot(exams = fresh))).toSet())
    }

    @Test
    fun courseExamAndTaskUidNamespacesDoNotCollide() {
        val course = CourseItem(
            id = "course-id",
            name = "高等数学",
            teacher = "李老师",
            dayOfWeek = 1,
            startSection = 1,
            endSection = 2,
            weeks = listOf(1)
        )
        val ics = export(
            snapshot(
                courses = listOf(course),
                exams = listOf(exam(id = "exam-id", name = "高等数学")),
                tasks = listOf(task(id = "task-id", title = "高等数学"))
            )
        )
        val uids = uidLines(ics)
        assertEquals(3, uids.size)
        assertEquals(3, uids.toSet().size)
        assertTrue(uids.any { Regex("""^[0-9a-f]{24}-w1@haiyu-schedule\.local$""").matches(it) })
        assertTrue(uids.any { Regex("""^[0-9a-f]{24}-exam@haiyu-schedule\.local$""").matches(it) })
        assertTrue(uids.any { Regex("""^[0-9a-f]{24}-task@haiyu-schedule\.local$""").matches(it) })
    }

    @Test
    fun mixedExportKeepsValarmOnlyOnCourseEvents() {
        val course = CourseItem(
            id = "c1",
            name = "大学化学",
            dayOfWeek = 2,
            startSection = 1,
            endSection = 2,
            weeks = listOf(1, 2)
        )
        val ics = export(
            snapshot(
                courses = listOf(course),
                exams = listOf(exam(id = "e1"), exam(id = "e2", name = "大学英语")),
                tasks = listOf(task(id = "t1"), task(id = "t2", title = "课程论文"))
            )
        )
        assertEquals("只有 2 个课程周次携带 VALARM", 2, ics.split("BEGIN:VALARM").size - 1)
        assertEquals(2, ics.split("TRIGGER:-PT15M").size - 1)
        val examAndTaskBlocks = eventBlocks(ics).filterNot { it.contains("SUMMARY:大学化学\r\n") }
        assertEquals(4, examAndTaskBlocks.size)
        assertTrue(examAndTaskBlocks.none { it.contains("VALARM") })
        assertTrue(eventBlocks(ics).filter { it.contains("SUMMARY:大学化学\r\n") }.all { it.contains("BEGIN:VALARM") })
    }

    @Test
    fun ddlUidUsesIdAndHasDeterministicFallbackForBlankIds() {
        val original = task(id = "stable-task-id", title = "旧标题", dueDate = "2026-12-31", dueTime = "23:59")
        val originalUid = uidLines(export(snapshot(tasks = listOf(original)))).single()
        assertTrue(uidPattern.matches(originalUid))
        assertTrue(originalUid.endsWith("-task@haiyu-schedule.local"))

        val edited = original.copy(title = "改过的标题", courseName = "另一门课", dueDate = "2027-01-05", dueTime = "", note = "改了备注")
        val editedUid = uidLines(export(snapshot(tasks = listOf(edited)), at = Instant.parse("2026-12-01T00:00:00Z"))).single()
        assertEquals("同一 task.id 修改标题/截止/备注后仍应是同一 UID", originalUid, editedUid)

        val blankA = task(id = "", title = "无标识同题", courseName = "同课", dueDate = "2026-12-31", dueTime = "23:59", note = "甲")
        val blankB = blankA.copy(note = "乙")
        val first = uidLines(export(snapshot(tasks = listOf(blankA, blankB))))
        assertEquals(2, first.size)
        assertEquals("空 id 的两条 DDL 也必须有确定且不同的 UID", 2, first.toSet().size)
        first.forEach { assertTrue(uidPattern.matches(it)) }
        val afterNoteEdits = uidLines(export(snapshot(tasks = listOf(blankA.copy(note = "丙"), blankB.copy(note = "丁")))))
        assertEquals("空 id 兜底不依赖可变备注，重复导出稳定", first.toSet(), afterNoteEdits.toSet())
    }
}
