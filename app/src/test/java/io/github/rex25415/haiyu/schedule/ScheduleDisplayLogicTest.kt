package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CourseOccurrenceStatus
import io.github.rex25415.haiyu.schedule.data.OccurrenceState
import io.github.rex25415.haiyu.schedule.data.ResolvedCourseTime
import io.github.rex25415.haiyu.schedule.data.ResolvedScheduledCourse
import io.github.rex25415.haiyu.schedule.data.TermWeekInfo
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.ui.components.cleanExamAgendaSubtitle
import io.github.rex25415.haiyu.schedule.ui.components.computeDayOccurrenceState
import io.github.rex25415.haiyu.schedule.ui.components.formatExamDurationLabel
import io.github.rex25415.haiyu.schedule.ui.screens.ScheduleHeroKind
import io.github.rex25415.haiyu.schedule.ui.screens.alignedDayAfterDateChange
import io.github.rex25415.haiyu.schedule.ui.screens.buildScheduleHeroState
import io.github.rex25415.haiyu.schedule.ui.screens.compactClassGroupLabel
import io.github.rex25415.haiyu.schedule.ui.screens.conflictChipLabel
import io.github.rex25415.haiyu.schedule.ui.screens.ddlChipContentDescription
import io.github.rex25415.haiyu.schedule.ui.screens.ddlChipLabel
import io.github.rex25415.haiyu.schedule.ui.screens.examBadgeLabel
import io.github.rex25415.haiyu.schedule.ui.screens.examCountdownLabel
import io.github.rex25415.haiyu.schedule.ui.screens.formatDueTag
import io.github.rex25415.haiyu.schedule.ui.screens.formatMinutesCompact
import io.github.rex25415.haiyu.schedule.ui.screens.headerTermSubtitle
import io.github.rex25415.haiyu.schedule.ui.screens.practiceChipContentDescription
import io.github.rex25415.haiyu.schedule.ui.screens.practiceChipLabel
import io.github.rex25415.haiyu.schedule.ui.screens.shortenTaskTitle
import io.github.rex25415.haiyu.schedule.ui.screens.termProgressFraction
import io.github.rex25415.haiyu.schedule.ui.screens.termProgressLabel
import io.github.rex25415.haiyu.schedule.ui.screens.weekCellContentDescription
import io.github.rex25415.haiyu.schedule.ui.screens.weekCellSubLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM 单测覆盖 v4 课表首页抽出的纯展示逻辑：
 * - 头部不再重复周次；
 * - 整周实践 / 时间冲突 / DDL 文案不再截字或混用叫法；
 * - 周选择弹窗进度与每一格的副标题 / 无障碍描述；
 * - 今日首节 Hero 在周一、周日跨周、进行中、已结课、空周、开学前、结课后等边界的选课与文案。
 */
class ScheduleDisplayLogicTest {

    // -----------------------------------------------------------------------
    // 顶部副标题 & 学期进度
    // -----------------------------------------------------------------------

    @Test
    fun headerSubtitleForCurrentWeekDoesNotRepeatSelectedWeekNumber() {
        val text = headerTermSubtitle(
            selectedWeek = 16,
            actualCurrentWeek = 16,
            totalWeeks = 19,
            academicYearLabel = "2026-2027 第一学期"
        )
        assertEquals("2026-2027 第一学期 · 共 19 周", text)
        assertFalse("副标题不应再重复大标题里的第 16 周", text.contains("16"))
        assertFalse(text.contains("19/"))
    }

    @Test
    fun headerSubtitleForPreviewWeekOnlyMentionsCurrentWeekOnce() {
        val text = headerTermSubtitle(
            selectedWeek = 15,
            actualCurrentWeek = 16,
            totalWeeks = 19,
            academicYearLabel = "2026-2027 第一学期"
        )
        assertEquals("当前第 16 周 · 预览中", text)
        assertFalse("预览周次已在大标题显示，不应重复", text.contains("15"))
    }

    @Test
    fun termProgressFractionAndLabelCoverThreePhases() {
        val inTerm = termProgressFraction(TermWeekPhase.IN_TERM, 16, 19)
        assertEquals(16f / 19f, inTerm, 0.0001f)
        assertEquals(
            "本学期进度 84% · 距结课还有 3 周",
            termProgressLabel(TermWeekPhase.IN_TERM, inTerm, remainingWeeks = 3, daysUntilStart = 0)
        )

        val before = termProgressFraction(TermWeekPhase.BEFORE_TERM, 1, 19)
        assertEquals(0f, before, 0.0001f)
        assertEquals(
            "尚未开学 · 距第 1 周还有 5 天",
            termProgressLabel(TermWeekPhase.BEFORE_TERM, before, remainingWeeks = 18, daysUntilStart = 5)
        )

        val after = termProgressFraction(TermWeekPhase.AFTER_TERM, 19, 19)
        assertEquals(1f, after, 0.0001f)
        assertEquals(
            "本学期已结课 · 假期愉快",
            termProgressLabel(TermWeekPhase.AFTER_TERM, after, remainingWeeks = 0, daysUntilStart = 0)
        )
    }

    // -----------------------------------------------------------------------
    // 周选择弹窗
    // -----------------------------------------------------------------------

    @Test
    fun weekCellSubLabelCoversCurrentExamAndEmptyBranches() {
        assertEquals("本周·2考", weekCellSubLabel(isNow = true, weekExamCount = 2, weekCourseCount = 8))
        assertEquals("本周", weekCellSubLabel(isNow = true, weekExamCount = 0, weekCourseCount = 8))
        assertEquals("8门·2考", weekCellSubLabel(isNow = false, weekExamCount = 2, weekCourseCount = 8))
        assertEquals("2场考", weekCellSubLabel(isNow = false, weekExamCount = 2, weekCourseCount = 0))
        assertEquals("8门", weekCellSubLabel(isNow = false, weekExamCount = 0, weekCourseCount = 8))
        assertEquals("无课", weekCellSubLabel(isNow = false, weekExamCount = 0, weekCourseCount = 0))
    }

    @Test
    fun weekCellContentDescriptionCarriesSelectedCurrentAndDensity() {
        assertEquals(
            "第 16 周，本周，已选中，8 门课，2 场考试",
            weekCellContentDescription(
                week = 16,
                isSelected = true,
                isNow = true,
                weekExamCount = 2,
                weekCourseCount = 8
            )
        )
        assertEquals(
            "第 3 周，无课",
            weekCellContentDescription(
                week = 3,
                isSelected = false,
                isNow = false,
                weekExamCount = 0,
                weekCourseCount = 0
            )
        )
        assertEquals(
            "第 19 周，2 场考试",
            weekCellContentDescription(
                week = 19,
                isSelected = false,
                isNow = false,
                weekExamCount = 2,
                weekCourseCount = 0
            )
        )
    }

    // -----------------------------------------------------------------------
    // 首页状态胶囊文案
    // -----------------------------------------------------------------------

    @Test
    fun practiceChipUsesCountLabelWithoutTruncatingCourseName() {
        val label = practiceChipLabel(1)
        assertEquals("整周实践 · 1 项", label)
        assertFalse(label.contains("…"))
        assertFalse(label.contains("实践："))
        assertEquals("整周实践 · 5 项", practiceChipLabel(5))

        val a11y = practiceChipContentDescription(listOf("创新创业基础", "金工实习"))
        assertTrue(a11y.contains("整周实践 2 项"))
        assertTrue(a11y.contains("创新创业基础"))
        assertTrue(a11y.contains("金工实习"))
        assertTrue(a11y.contains("点击查看"))
        assertTrue(practiceChipContentDescription(emptyList()).contains("点击查看"))
    }

    @Test
    fun conflictChipUsesUnifiedTimeConflictWording() {
        assertEquals("1 处时间冲突", conflictChipLabel(1))
        assertEquals("3 处时间冲突", conflictChipLabel(3))
        assertFalse(conflictChipLabel(2).contains("重课"))
    }

    @Test
    fun dueTagAndTaskTitleShorteningHandleBoundaries() {
        assertEquals("逾期3天", formatDueTag(-3L))
        assertEquals("今天截止", formatDueTag(0L))
        assertEquals("明天截止", formatDueTag(1L))
        assertEquals("2天后", formatDueTag(2L))

        assertEquals("高等数学作业", shortenTaskTitle("  高等数学作业  "))
        assertEquals("创新创业基础课程论…", shortenTaskTitle("创新创业基础课程论文（终稿）"))
        assertFalse(shortenTaskTitle("创新创业基础课程论文（终稿）").endsWith("（"))
        assertEquals("短", shortenTaskTitle("短", maxChars = 1))

        assertEquals("DDL 高等数学作业 · 明天截止", ddlChipLabel("高等数学作业", 1L, extraCount = 0))
        assertEquals("DDL 高等数学作业 · 明天截止 +2", ddlChipLabel("高等数学作业", 1L, extraCount = 2))

        val a11y = ddlChipContentDescription("高等数学作业", 1L, totalUrgentCount = 3)
        assertTrue(a11y.contains("高等数学作业"))
        assertTrue(a11y.contains("明天截止"))
        assertTrue(a11y.contains("另有 2 项即将截止"))
    }

    // -----------------------------------------------------------------------
    // 考试倒计时 & 教学班展示
    // -----------------------------------------------------------------------

    @Test
    fun examBadgeAndCountdownLabelsCoverBoundaries() {
        assertEquals("已考完", examBadgeLabel(-1L))
        assertEquals("今天", examBadgeLabel(0L))
        assertEquals("明天", examBadgeLabel(1L))
        assertEquals("5天后", examBadgeLabel(5L))

        assertEquals("已考完", examCountdownLabel(-2L))
        assertEquals("就在今天 · 加油！", examCountdownLabel(0L))
        assertEquals("明天开考 · 记得带证", examCountdownLabel(1L))
        assertEquals("距开考还有 5 天", examCountdownLabel(5L))
    }

    @Test
    fun compactClassGroupStripsTermPrefixAndFallsBack() {
        assertEquals("计算机2401班", compactClassGroupLabel("(2024-2025-1)-计算机2401班"))
        assertEquals("软件工程1班", compactClassGroupLabel("（2023-2024-2）软件工程1班"))
        assertEquals("教学班A", compactClassGroupLabel("教学班A"))
        assertEquals("（空）", compactClassGroupLabel("（空）"))
    }

    @Test
    fun minutesFormatterKeepsHourMinuteReadable() {
        assertEquals("0m", formatMinutesCompact(0L))
        assertEquals("45m", formatMinutesCompact(45L))
        assertEquals("1h0m", formatMinutesCompact(60L))
        assertEquals("1h35m", formatMinutesCompact(95L))
        assertEquals("0m", formatMinutesCompact(-5L))
    }

    // -----------------------------------------------------------------------
    // 今日首节 Hero 卡
    // -----------------------------------------------------------------------

    @Test
    fun mondayWithUpcomingCourseShowsTodayNextClass() {
        val todayCourse = course(name = "高等数学", day = 1)
        val tomorrowCourse = course(name = "大学物理", day = 2, location = "教学楼201")

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(status(todayCourse, OccurrenceState.UPCOMING, delta = 25L)),
            tomorrowCourses = listOf(tomorrow(tomorrowCourse)),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.ACTIVE, state.kind)
        assertEquals("下一节 · 25m后", state.badge)
        assertEquals("高等数学", state.title)
        assertEquals("08:10-09:45", state.timeText)
        assertEquals("教学楼120", state.locationText)
        assertEquals(1, state.conflictCount)
        assertFalse(state.isConflictClick)
        assertFalse(state.isOngoing)
        assertTrue(state.clickable)
        assertEquals(1, state.clickDayOfWeek)
        assertEquals(listOf("高等数学"), state.clickCourses.map { it.name })
        assertEquals("下一节 · 25m后，高等数学，08:10-09:45，教学楼120。点击查看课程详情", state.accessibilityLabel)
    }

    @Test
    fun ongoingCourseTakesPriorityOverLaterUpcomingCourse() {
        val ongoing = course(name = "工程数学", day = 1, start = 3, end = 4)
        val later = course(name = "大学英语", day = 1, start = 5, end = 6)

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(
                status(later, OccurrenceState.UPCOMING, delta = 120L),
                status(ongoing, OccurrenceState.ONGOING, delta = 35L, startTime = "10:15", endTime = "11:50")
            ),
            tomorrowCourses = listOf(tomorrow(course(name = "大学物理", day = 2))),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.ACTIVE, state.kind)
        assertTrue(state.isOngoing)
        assertEquals("上课中 · 剩 35m", state.badge)
        assertEquals("工程数学", state.title)
        assertEquals("10:15-11:50", state.timeText)
        assertEquals(listOf("工程数学"), state.clickCourses.map { it.name })
        assertTrue(state.accessibilityLabel.contains("点击查看课程详情"))
    }

    @Test
    fun longOngoingAndUpcomingDurationsUseHourMinuteFormat() {
        val ongoingState = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(status(course("工程数学", 1), OccurrenceState.ONGOING, delta = 95L)),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertEquals("上课中 · 剩 1h35m", ongoingState.badge)

        val upcomingState = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(status(course("工程数学", 1), OccurrenceState.UPCOMING, delta = 65L)),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertEquals("下一节 · 1h5m后", upcomingState.badge)
    }

    @Test
    fun mondayWithNoClassShowsTomorrowTuesdayFirstClass() {
        val tuesdayCourse = course(name = "大学物理", day = 2, location = "教学楼201")

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = listOf(tomorrow(tuesdayCourse, startTime = "10:15", endTime = "11:50")),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.TOMORROW_FIRST, state.kind)
        assertEquals("今日无课", state.badge)
        assertEquals("明日 周二 10:15", state.timeText)
        assertEquals("大学物理", state.title)
        assertEquals("教学楼201", state.locationText)
        assertEquals(2, state.clickDayOfWeek)
        assertEquals(listOf("大学物理"), state.clickCourses.map { it.name })
        assertTrue(state.clickable)
        assertFalse("明日只应出现一次", state.accessibilityLabel.contains("明日首节"))
    }

    @Test
    fun mondayAfterAllClassesFinishedShowsFinishedBadgeAndTuesdayFirstClass() {
        val todayCourse = course(name = "形势与政策教育3", day = 1)
        val tuesdayCourse = course(name = "大学物理", day = 2, location = "教学楼201")

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(status(todayCourse, OccurrenceState.FINISHED, delta = 40L)),
            tomorrowCourses = listOf(tomorrow(tuesdayCourse, startTime = "08:00", endTime = "09:35")),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.TOMORROW_FIRST, state.kind)
        assertEquals("今日已结课", state.badge)
        assertEquals("明日 周二 08:00", state.timeText)
        assertEquals("大学物理", state.title)
        assertEquals(2, state.clickDayOfWeek)
    }

    @Test
    fun sundayShowsNextMondayClassAsTomorrowAndClicksMonday() {
        val mondayCourse = course(name = "高等数学", day = 1)

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = listOf(tomorrow(mondayCourse, startTime = "08:00", endTime = "09:35")),
            todayDayOfWeek = 7,
            tomorrowDayOfWeek = 1
        )

        assertEquals(ScheduleHeroKind.TOMORROW_FIRST, state.kind)
        assertEquals("今日无课", state.badge)
        assertEquals("明日 周一 08:00", state.timeText)
        assertEquals(1, state.clickDayOfWeek)
        assertEquals(listOf("高等数学"), state.clickCourses.map { it.name })
        assertTrue(state.clickable)
    }

    @Test
    fun tomorrowFirstGroupOnlyIncludesOverlappingCourses() {
        val first = course(name = "高等数学", day = 2, start = 1, end = 2)
        val overlapping = course(name = "线性代数", day = 2, start = 2, end = 3)
        val later = course(name = "大学英语", day = 2, start = 5, end = 6)

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = listOf(tomorrow(first), tomorrow(overlapping), tomorrow(later)),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.TOMORROW_FIRST, state.kind)
        assertEquals(2, state.conflictCount)
        assertTrue(state.isConflictClick)
        assertEquals("高等数学 等 2 门课", state.title)
        assertEquals("点此查看冲突详情", state.locationText)
        assertEquals(listOf("高等数学", "线性代数"), state.clickCourses.map { it.name })
        assertTrue(state.accessibilityLabel.contains("2 门课时间冲突"))
        assertTrue(state.accessibilityLabel.contains("点击处理时间冲突"))
    }

    @Test
    fun activeUpcomingConflictGroupBuildsConflictClickTarget() {
        val first = course(name = "高等数学", day = 1, start = 1, end = 2)
        val overlapping = course(name = "线性代数", day = 1, start = 2, end = 3)

        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(
                status(first, OccurrenceState.UPCOMING, delta = 10L),
                status(overlapping, OccurrenceState.UPCOMING, delta = 10L)
            ),
            tomorrowCourses = listOf(tomorrow(course("大学物理", 2))),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.ACTIVE, state.kind)
        assertEquals("下一节 · 10m后", state.badge)
        assertEquals(2, state.conflictCount)
        assertTrue(state.isConflictClick)
        assertEquals("高等数学 等 2 门课", state.title)
        assertEquals(1, state.clickDayOfWeek)
        assertEquals(listOf("高等数学", "线性代数"), state.clickCourses.map { it.name })
    }

    @Test
    fun staggeredFlagIsPreservedForActiveAndTomorrowStates() {
        val activeState = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(
                status(course("工程数学", 1), OccurrenceState.UPCOMING, delta = 5L, staggered = true)
            ),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertTrue(activeState.isStaggered)

        val tomorrowState = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = listOf(tomorrow(course("工程数学", 2), staggered = true)),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertTrue(tomorrowState.isStaggered)
    }

    @Test
    fun emptyTodayAndTomorrowShowsNonClickableIdleMessage() {
        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.IDLE, state.kind)
        assertEquals("今天与明天都没有课，好好享受校园时光", state.title)
        assertFalse(state.clickable)
        assertTrue(state.clickCourses.isEmpty())
        assertEquals(state.title, state.accessibilityLabel)
    }

    @Test
    fun allFinishedClassesWithEmptyTomorrowMentionsFinishedCount() {
        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(
                status(course("高等数学", 1, start = 1, end = 2), OccurrenceState.FINISHED, delta = 120L),
                status(course("大学英语", 1, start = 3, end = 4), OccurrenceState.FINISHED, delta = 30L)
            ),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )

        assertEquals(ScheduleHeroKind.IDLE, state.kind)
        assertEquals("今日 2 节课已全部上完，明天也没有课", state.title)
        assertFalse(state.clickable)
    }

    @Test
    fun beforeTermAndAfterTermShowHolidayGuidanceWithoutClick() {
        val before = buildScheduleHeroState(
            termWeekInfo = TermWeekInfo(
                rawWeek = 0,
                clampedWeek = 1,
                phase = TermWeekPhase.BEFORE_TERM,
                daysUntilStart = 7L
            ),
            todayStatuses = emptyList(),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertEquals(ScheduleHeroKind.IDLE, before.kind)
        assertTrue(before.title.contains("距离开学还有 7 天"))
        assertFalse(before.clickable)

        val after = buildScheduleHeroState(
            termWeekInfo = TermWeekInfo(
                rawWeek = 20,
                clampedWeek = 19,
                phase = TermWeekPhase.AFTER_TERM,
                daysUntilStart = 0L
            ),
            todayStatuses = emptyList(),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertEquals(ScheduleHeroKind.IDLE, after.kind)
        assertTrue(after.title.contains("本学期已结束"))
        assertFalse(after.clickable)
    }

    @Test
    fun tomorrowCoursesAreIgnoredOutsideInTermPhase() {
        val state = buildScheduleHeroState(
            termWeekInfo = TermWeekInfo(
                rawWeek = 0,
                clampedWeek = 1,
                phase = TermWeekPhase.BEFORE_TERM,
                daysUntilStart = 3L
            ),
            todayStatuses = emptyList(),
            tomorrowCourses = listOf(tomorrow(course("高等数学", 1))),
            todayDayOfWeek = 7,
            tomorrowDayOfWeek = 1
        )
        assertEquals(ScheduleHeroKind.IDLE, state.kind)
        assertFalse(state.clickable)
    }

    @Test
    fun missingLocationFallsBackToPendingPlaceholder() {
        val state = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(
                status(course("高等数学", 1, location = ""), OccurrenceState.UPCOMING, delta = 15L)
            ),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 1,
            tomorrowDayOfWeek = 2
        )
        assertEquals("地点待定", state.locationText)
        assertTrue(state.accessibilityLabel.contains("地点待定"))
    }

    // -----------------------------------------------------------------------
    // U1 日视图「选中日」跨天对齐
    // -----------------------------------------------------------------------

    @Test
    fun alignedDay_stayingOnTodayFollowsNewToday() {
        // 周一(1) → 周二(2)：原来停在今天，跟随到新的今天。
        assertEquals(2, alignedDayAfterDateChange(selectedDay = 1, previousTodayDow = 1, newTodayDow = 2))
        // 周中任意一天同样跟随。
        assertEquals(4, alignedDayAfterDateChange(selectedDay = 3, previousTodayDow = 3, newTodayDow = 4))
    }

    @Test
    fun alignedDay_selectedOtherDayIsNotDisturbed() {
        // 用户手动选了周五(5)，跨天只换 today：保持周五。
        assertEquals(5, alignedDayAfterDateChange(selectedDay = 5, previousTodayDow = 1, newTodayDow = 2))
        // 即使用户选的恰好是新的今天，但原来不是停在旧今天，也不额外改写（结果本就相同）。
        assertEquals(2, alignedDayAfterDateChange(selectedDay = 2, previousTodayDow = 1, newTodayDow = 2))
    }

    @Test
    fun alignedDay_sundayToMondayFollowsAcrossWeekBoundary() {
        // 周日(7) 停在今天 → 跨周后的周一(1)，选中日跟随到新一周的周一。
        assertEquals(1, alignedDayAfterDateChange(selectedDay = 7, previousTodayDow = 7, newTodayDow = 1))
        // 周日手动选了周三(3)：跨周不打扰。
        assertEquals(3, alignedDayAfterDateChange(selectedDay = 3, previousTodayDow = 7, newTodayDow = 1))
    }

    @Test
    fun alignedDay_sameDayIsUnchanged() {
        assertEquals(3, alignedDayAfterDateChange(selectedDay = 3, previousTodayDow = 3, newTodayDow = 3))
        assertEquals(6, alignedDayAfterDateChange(selectedDay = 6, previousTodayDow = 3, newTodayDow = 3))
    }

    // -----------------------------------------------------------------------
    // R14 SC-01：Hero 文案计入今日/明日考试
    // -----------------------------------------------------------------------

    @Test
    fun sc01_pureExamDayAndMixedDayReportAccurateCounts() {
        val pureExamNoTomorrow = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 5,
            tomorrowDayOfWeek = 6,
            todayExamCount = 1,
            tomorrowExamCount = 0
        )
        assertEquals(ScheduleHeroKind.IDLE, pureExamNoTomorrow.kind)
        assertEquals("今日 1 场考试已全部结束，明天没有课", pureExamNoTomorrow.title)

        val classAndExamNoTomorrow = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(status(course("示例课程 A", 5, start = 1, end = 2, location = "教学楼 101"), OccurrenceState.FINISHED, delta = 90L)),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 5,
            tomorrowDayOfWeek = 6,
            todayExamCount = 1,
            tomorrowExamCount = 0
        )
        assertEquals(ScheduleHeroKind.IDLE, classAndExamNoTomorrow.kind)
        assertEquals("今日 1 节课与 1 场考试已全部结束，明天没有课", classAndExamNoTomorrow.title)

        val tomorrowExamOnly = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 5,
            tomorrowDayOfWeek = 6,
            todayExamCount = 0,
            tomorrowExamCount = 2
        )
        assertEquals(ScheduleHeroKind.IDLE, tomorrowExamOnly.kind)
        assertEquals("今天无课，明天有 2 场考试，记得提前准备", tomorrowExamOnly.title)

        val classAndExamTomorrowExam = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = listOf(status(course("示例课程 B", 5, start = 3, end = 4, location = "教学楼 102"), OccurrenceState.FINISHED, delta = 40L)),
            tomorrowCourses = emptyList(),
            todayDayOfWeek = 5,
            tomorrowDayOfWeek = 6,
            todayExamCount = 1,
            tomorrowExamCount = 1
        )
        assertEquals("今日 1 节课与 1 场考试已结束，明天还有 1 场考试", classAndExamTomorrowExam.title)

        val examDayWithTomorrowClass = buildScheduleHeroState(
            termWeekInfo = term(),
            todayStatuses = emptyList(),
            tomorrowCourses = listOf(tomorrow(course("示例课程 C", 6, location = "教学楼 103"))),
            todayDayOfWeek = 5,
            tomorrowDayOfWeek = 6,
            todayExamCount = 2,
            tomorrowExamCount = 0
        )
        assertEquals(ScheduleHeroKind.TOMORROW_FIRST, examDayWithTomorrowClass.kind)
        assertEquals("今日 2场考", examDayWithTomorrowClass.badge)
    }

    // -----------------------------------------------------------------------
    // R14 SC-02：日课考试实时状态判定与时长文案
    // -----------------------------------------------------------------------

    @Test
    fun sc02_dayOccurrenceStateHandlesUpcomingOngoingFinishedAndNonToday() {
        assertEquals(
            OccurrenceState.UPCOMING,
            computeDayOccurrenceState(isViewingToday = true, nowMinuteOfDay = 9 * 60 + 59, startTime = "10:00", endTime = "12:00")
        )
        assertEquals(
            OccurrenceState.ONGOING,
            computeDayOccurrenceState(isViewingToday = true, nowMinuteOfDay = 10 * 60, startTime = "10:00", endTime = "12:00")
        )
        assertEquals(
            OccurrenceState.ONGOING,
            computeDayOccurrenceState(isViewingToday = true, nowMinuteOfDay = 12 * 60, startTime = "10:00", endTime = "12:00")
        )
        assertEquals(
            OccurrenceState.FINISHED,
            computeDayOccurrenceState(isViewingToday = true, nowMinuteOfDay = 12 * 60 + 1, startTime = "10:00", endTime = "12:00")
        )
        assertEquals(
            null,
            computeDayOccurrenceState(isViewingToday = false, nowMinuteOfDay = 17 * 60, startTime = "10:00", endTime = "12:00")
        )
        assertEquals(
            null,
            computeDayOccurrenceState(isViewingToday = true, nowMinuteOfDay = -1, startTime = "10:00", endTime = "12:00")
        )

        assertEquals("120分钟", formatExamDurationLabel("10:10", "12:10"))
        assertEquals("90分钟", formatExamDurationLabel("14:00", "15:30"))
        assertEquals("闭卷", formatExamDurationLabel("bad", "15:30", fallback = "闭卷"))
    }

    // -----------------------------------------------------------------------
    // R14 SC-11：议程考试批次冗长文案清洗
    // -----------------------------------------------------------------------

    @Test
    fun sc11_cleanExamAgendaSubtitleCollapsesVerboseBatchNames() {
        assertEquals(
            "学院安排",
            cleanExamAgendaSubtitle("[2026-2027-1]学院安排考试（多校区）")
        )
        assertEquals(
            "学院安排 · 闭卷 · 12号座",
            cleanExamAgendaSubtitle("2026-2027学年第一学期学院安排考试（示范校区） · 闭卷 · 12号座")
        )
        assertEquals(
            "学院安排",
            cleanExamAgendaSubtitle("学院安排考试（多校区）")
        )
        assertEquals(
            "教务安排",
            cleanExamAgendaSubtitle("[2026-2027-1]安排考试（多校区）")
        )
        assertEquals(
            "闭卷 · 15号座",
            cleanExamAgendaSubtitle("闭卷 · 15号座")
        )
        assertEquals("", cleanExamAgendaSubtitle("   "))
    }

    // -----------------------------------------------------------------------
    // Test fixtures
    // -----------------------------------------------------------------------

    private fun term(
        phase: TermWeekPhase = TermWeekPhase.IN_TERM,
        week: Int = 16,
        daysUntilStart: Long = 0L
    ): TermWeekInfo = TermWeekInfo(
        rawWeek = week,
        clampedWeek = week,
        phase = phase,
        daysUntilStart = daysUntilStart
    )

    private fun course(
        name: String,
        day: Int,
        start: Int = 1,
        end: Int = 2,
        week: Int = 16,
        location: String = "教学楼120"
    ): CourseItem = CourseItem(
        id = "course-$name-$day-$start",
        name = name,
        location = location,
        dayOfWeek = day,
        startSection = start,
        endSection = end,
        weeks = listOf(week)
    )

    private fun status(
        course: CourseItem,
        state: OccurrenceState,
        delta: Long,
        startTime: String = "08:10",
        endTime: String = "09:45",
        staggered: Boolean = false
    ): CourseOccurrenceStatus = CourseOccurrenceStatus(
        course = course,
        time = ResolvedCourseTime(
            startTime = startTime,
            endTime = endTime,
            isSpecialStaggered = staggered
        ),
        state = state,
        minutesDelta = delta
    )

    private fun tomorrow(
        course: CourseItem,
        startTime: String = "10:15",
        endTime: String = "11:50",
        staggered: Boolean = false
    ): ResolvedScheduledCourse = ResolvedScheduledCourse(
        course = course,
        time = ResolvedCourseTime(
            startTime = startTime,
            endTime = endTime,
            isSpecialStaggered = staggered
        )
    )
}
