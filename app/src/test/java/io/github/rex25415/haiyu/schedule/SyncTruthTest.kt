package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.AgendaBuilder
import io.github.rex25415.haiyu.schedule.data.TermWeekPhase
import io.github.rex25415.haiyu.schedule.data.applyScheduleShareBundle
import io.github.rex25415.haiyu.schedule.data.applySyncedCoursesSettings
import io.github.rex25415.haiyu.schedule.data.applySyncedExamsSnapshot
import io.github.rex25415.haiyu.schedule.data.applySyncedGradesOrExamsSettings
import io.github.rex25415.haiyu.schedule.data.applySyncedGradesSnapshot
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.effectiveCourseSyncEpochMs
import io.github.rex25415.haiyu.schedule.reminder.shouldScheduleDailyBriefing
import io.github.rex25415.haiyu.schedule.reminder.shouldScheduleRealWorldReminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 10 轮同步真相（F2/F3）：课表新鲜度与总同步时间解耦、仅成绩/考试同步不清除示例态。
 *
 * 仓库方法本身依赖 Android Context，这里直接覆盖其落库状态迁移所用的纯函数
 * （[applySyncedGradesSnapshot]/[applySyncedExamsSnapshot]/[applySyncedCoursesSettings] 等），
 * 并用 AgendaBuilder / 提醒门控验证用户可感知后果。
 */
class SyncTruthTest {

    private val dayMs = 24L * 60L * 60L * 1000L
    private val nowMs = 1_800_000_000_000L
    private val nineDaysAgo = nowMs - 9 * dayMs

    private fun demoCourse() = CourseItem(
        id = "demo-c1",
        name = "示例课程",
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = listOf(1)
    )

    private fun realGrade(id: String, name: String, score: String = "88") = GradeItem(
        id = id,
        academicYear = "2025-2026",
        semester = "第一学期",
        courseName = name,
        score = score,
        gradePoint = 3.7,
        credit = 3.0
    )

    // ------------------------------------------------------------ F2 时刻选择与纯迁移

    @Test
    fun effectiveCourseSyncEpochMs_prefersCoursesClockAndFallsBackForLegacyData() {
        // 新装：两者都未知
        assertEquals(0L, effectiveCourseSyncEpochMs(AppSettings()))
        // 旧数据（升级前只有总同步时间）→ 回退总时间，维持既有提示口径
        assertEquals(500L, effectiveCourseSyncEpochMs(AppSettings(lastSyncEpochMs = 500L)))
        // 已单独记录课表时刻 → 即使总同步时间更新（仅成绩/考试同步），课表时刻仍优先
        assertEquals(
            400L,
            effectiveCourseSyncEpochMs(AppSettings(lastSyncEpochMs = 500L, lastCoursesSyncEpochMs = 400L))
        )
        // 非法/未来之外的负值不当作可信课表时刻：回退总时间；两者都非法按未知处理
        assertEquals(500L, effectiveCourseSyncEpochMs(AppSettings(lastSyncEpochMs = 500L, lastCoursesSyncEpochMs = -1L)))
        assertEquals(0L, effectiveCourseSyncEpochMs(AppSettings(lastSyncEpochMs = -1L)))
    }

    @Test
    fun coursesSyncSettings_advanceBothClocksAndClearDemoState() {
        val before = AppSettings(
            campus = GdouCampus.HAIBIN,
            demoDataActive = true,
            reminderEnabled = true,
            dailyBriefingEnabled = true,
            lastSyncTime = "12-01 08:00",
            lastSyncEpochMs = nineDaysAgo,
            lastCoursesSyncEpochMs = nineDaysAgo - dayMs
        )

        val after = applySyncedCoursesSettings(before, nowLabel = "12-22 09:30", syncEpochMs = nowMs)

        assertEquals("12-22 09:30", after.lastSyncTime)
        assertEquals(nowMs, after.lastSyncEpochMs)
        assertEquals("真实课表同步必须推进课表新鲜度时刻", nowMs, after.lastCoursesSyncEpochMs)
        assertEquals(nowMs, effectiveCourseSyncEpochMs(after))
        assertFalse("真实课表同步成功才清除示例态", after.demoDataActive)
        // 只改时间戳与示例标记，其他设置（校区、提醒/简报开关）原样保留
        assertEquals(
            before.copy(
                demoDataActive = false,
                lastSyncTime = "12-22 09:30",
                lastSyncEpochMs = nowMs,
                lastCoursesSyncEpochMs = nowMs
            ),
            after
        )
        assertTrue(after.reminderEnabled && after.dailyBriefingEnabled)
    }

    @Test
    fun gradesOrExamsSyncSettings_advanceOnlyTotalSyncAndPreserveDemoState() {
        // 旧数据：只有总同步时间，尚未单独记录课表时刻
        val legacy = AppSettings(
            demoDataActive = true,
            reminderEnabled = true,
            dailyBriefingEnabled = true,
            lastSyncTime = "12-01 08:00",
            lastSyncEpochMs = nineDaysAgo,
            lastCoursesSyncEpochMs = 0L
        )

        val afterGrades = applySyncedGradesOrExamsSettings(legacy, "12-22 09:30", nowMs)
        assertEquals("成绩/考试也是真实数据同步，总时间照常推进", "12-22 09:30", afterGrades.lastSyncTime)
        assertEquals(nowMs, afterGrades.lastSyncEpochMs)
        assertEquals("升级前旧总时刻先固化为课表时刻，不得被顶成刚刚", nineDaysAgo, afterGrades.lastCoursesSyncEpochMs)
        assertEquals(nineDaysAgo, effectiveCourseSyncEpochMs(afterGrades))
        assertTrue("示例课仍在时必须保持示例态", afterGrades.demoDataActive)
        assertEquals(legacy.copy(lastSyncTime = "12-22 09:30", lastSyncEpochMs = nowMs, lastCoursesSyncEpochMs = nineDaysAgo), afterGrades)

        // 之后再次仅成绩/考试同步：课表时刻保持最初固化值，总时间继续推进
        val afterSecond = applySyncedGradesOrExamsSettings(afterGrades, "12-24 21:00", nowMs + 2 * dayMs)
        assertEquals(nineDaysAgo, afterSecond.lastCoursesSyncEpochMs)
        assertEquals(nowMs + 2 * dayMs, afterSecond.lastSyncEpochMs)
        assertTrue(afterSecond.demoDataActive)

        // 已单独记录课表时刻的常规数据：课表时刻原样保留，总时间推进
        val tracked = AppSettings(
            demoDataActive = false,
            lastSyncEpochMs = 1_500L,
            lastCoursesSyncEpochMs = 1_000L
        )
        val afterTracked = applySyncedGradesOrExamsSettings(tracked, "12-22 09:30", 2_000L)
        assertEquals(1_000L, afterTracked.lastCoursesSyncEpochMs)
        assertEquals(2_000L, afterTracked.lastSyncEpochMs)
        assertFalse(afterTracked.demoDataActive)
    }

    @Test
    fun gradesOnFreshInstall_keepsLegacyFallbackWithoutFakingATrackedCourseClock() {
        // 全新安装（两者都未知）仅同步成绩：不伪造独立的课表时刻（仍为 0），与旧数据同一回退口径，
        // 读取时以总同步时间为准（与升级前行为一致）；一旦真实课表同步过，独立课表时刻就与总时间解耦。
        val after = applySyncedGradesOrExamsSettings(AppSettings(), "12-22 09:30", nowMs)
        assertEquals(nowMs, after.lastSyncEpochMs)
        assertEquals(0L, after.lastCoursesSyncEpochMs)
        assertEquals(nowMs, effectiveCourseSyncEpochMs(after))

        // 真实课表同步后写入独立课表时刻；此后仅成绩同步（9 天后）不会推进课表时刻。
        val firstCourseSync = applySyncedCoursesSettings(after, "12-22 10:00", nowMs)
        assertEquals(nowMs, firstCourseSync.lastCoursesSyncEpochMs)
        val laterGrades = applySyncedGradesOrExamsSettings(firstCourseSync, "12-31 09:30", nowMs + 9 * dayMs)
        assertEquals(nowMs, laterGrades.lastCoursesSyncEpochMs)
        assertEquals(nowMs + 9 * dayMs, laterGrades.lastSyncEpochMs)
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = effectiveCourseSyncEpochMs(laterGrades),
                nowMs = nowMs + 9 * dayMs
            )
        )
    }

    @Test
    fun gradesOnlySync_doesNotHideStaleTimetableWarningOnHome() {
        val settingsBefore = AppSettings(
            semesterStartDate = "2026-08-31",
            totalWeeks = 20,
            lastSyncEpochMs = nineDaysAgo,
            lastCoursesSyncEpochMs = 0L
        )
        val afterGrades = applySyncedGradesOrExamsSettings(settingsBefore, "12-22 09:30", nowMs)
        val courseEpoch = effectiveCourseSyncEpochMs(afterGrades)

        // 用户场景：课表 9 天没刷新，只点了「仅同步成绩与 GPA」→ 「已 N 天未同步」仍必须出现且天数按课表算。
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = courseEpoch,
                nowMs = nowMs
            )
        )
        assertEquals(9L, AgendaBuilder.daysSinceSync(courseEpoch, nowMs))

        // 反例（旧 bug）：若把总 lastSyncEpochMs 当课表时刻，提示会被这一次成绩同步误清除 —— 证明上面的断言确实能捕获回归。
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = afterGrades.lastSyncEpochMs,
                nowMs = nowMs
            )
        )

        // 真实课表同步后（新时刻 = now）提示消失
        val afterCourses = applySyncedCoursesSettings(afterGrades, "12-22 10:00", nowMs + 1000L)
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = effectiveCourseSyncEpochMs(afterCourses),
                nowMs = nowMs + 1000L
            )
        )
    }

    // ------------------------------------------------------------ F3 示例态边界 + F2 落库状态

    @Test
    fun applySyncedGradesSnapshot_savesRealGradesButKeepsDemoStateAndCourseFreshness() {
        val demoExam = "示例考试"
        val before = AppDataSnapshot(
            courses = listOf(demoCourse()),
            grades = listOf(
                GradeItem(
                    id = "sim-1",
                    academicYear = "2025-2026",
                    semester = "第一学期",
                    courseName = "模拟课程",
                    score = "90",
                    gradePoint = 4.0,
                    credit = 2.0,
                    isSimulated = true
                )
            ),
            levelExams = listOf(LevelExamItem(id = "lv-old", examName = "旧等级考", score = "500")),
            exams = listOf(ExamItem(id = "e-demo", courseName = demoExam, examTimeRaw = "2026-09-07(09:00-11:00)", isDemo = true)),
            settings = AppSettings(
                demoDataActive = true,
                reminderEnabled = true,
                dailyBriefingEnabled = true,
                lastSyncTime = "12-01 08:00",
                lastSyncEpochMs = nineDaysAgo,
                lastCoursesSyncEpochMs = 0L
            )
        )

        val after = applySyncedGradesSnapshot(
            current = before,
            grades = listOf(realGrade("real-1", "真实课程A")),
            levelExams = emptyList(),
            levelExamsAuthoritative = false,
            nowLabel = "12-22 09:30",
            syncEpochMs = nowMs
        )

        // 成绩确实落库：真实成绩并入、模拟项保留、旧等级考因非权威空列表保留
        assertEquals(listOf("真实课程A"), after.grades.filterNot { it.isSimulated }.map { it.courseName })
        assertTrue("模拟成绩应继续保留", after.grades.any { it.isSimulated })
        assertEquals(listOf("lv-old"), after.levelExams.map { it.id })
        // 示例课仍在 → 示例态保持；旧总时刻固化为课表时刻，不被这次成绩同步顶成刚刚
        assertTrue("示例课仍在时保留示例态", after.settings.demoDataActive)
        assertEquals(before.courses, after.courses)
        assertEquals(before.exams, after.exams)
        assertEquals("12-22 09:30", after.settings.lastSyncTime)
        assertEquals(nowMs, after.settings.lastSyncEpochMs)
        assertEquals(nineDaysAgo, after.settings.lastCoursesSyncEpochMs)

        // 示例态下提醒/简报/陈旧提示继续抑制（即使课程非空且课表时刻已 9 天）
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = after.courses.isNotEmpty(),
                lastSyncEpochMs = effectiveCourseSyncEpochMs(after.settings),
                nowMs = nowMs,
                isDemoData = after.settings.demoDataActive
            )
        )
        assertFalse(shouldScheduleRealWorldReminders(after.settings.demoDataActive, after.settings.reminderEnabled))
        assertFalse(shouldScheduleDailyBriefing(after.settings.demoDataActive, after.settings.dailyBriefingEnabled))

        // 非示例的真实课表：仅成绩同步后课表过期提示仍按课表时刻显示
        val realBefore = before.copy(settings = before.settings.copy(demoDataActive = false))
        val realAfter = applySyncedGradesSnapshot(
            current = realBefore,
            grades = listOf(realGrade("real-1", "真实课程A")),
            levelExams = listOf(LevelExamItem(id = "lv-new", examName = "新等级考", score = "520")),
            levelExamsAuthoritative = true,
            nowLabel = "12-22 09:30",
            syncEpochMs = nowMs
        )
        assertFalse(realAfter.settings.demoDataActive)
        assertEquals("权威非空等级考正常覆盖", listOf("lv-new"), realAfter.levelExams.map { it.id })
        assertEquals(nineDaysAgo, effectiveCourseSyncEpochMs(realAfter.settings))
        assertTrue(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = true,
                lastSyncEpochMs = effectiveCourseSyncEpochMs(realAfter.settings),
                nowMs = nowMs,
                isDemoData = realAfter.settings.demoDataActive
            )
        )
    }

    @Test
    fun applySyncedExamsSnapshot_savesExamsButKeepsDemoStateAndCourseFreshness() {
        val before = AppDataSnapshot(
            courses = listOf(demoCourse()),
            exams = listOf(
                ExamItem(id = "e-demo", courseName = "示例考试", examTimeRaw = "2026-09-07(09:00-11:00)", isDemo = true),
                ExamItem(id = "e-manual", courseName = "手工考试", examTimeRaw = "2026-09-09(09:00-10:00)", isManual = true),
                ExamItem(id = "e-old-pinned", courseName = "高数", examTimeRaw = "2026-09-10(09:00-11:00)", isPinned = true)
            ),
            settings = AppSettings(
                demoDataActive = true,
                reminderEnabled = true,
                lastSyncTime = "12-01 08:00",
                lastSyncEpochMs = nineDaysAgo,
                lastCoursesSyncEpochMs = 0L
            )
        )

        val after = applySyncedExamsSnapshot(
            current = before,
            exams = listOf(
                ExamItem(id = "e-new-pinned", courseName = "高数", examTimeRaw = "2026-09-10(09:00-11:00)"),
                ExamItem(id = "e-new-2", courseName = "英语", examTimeRaw = "2026-09-12(14:30-16:30)")
            ),
            nowLabel = "12-22 09:30",
            syncEpochMs = nowMs
        )

        // 考试确实落库：同步考试替换示例考试、手工考试保留、置顶按同名同时间继承
        assertEquals(setOf("高数", "英语", "手工考试"), after.exams.map { it.courseName }.toSet())
        assertFalse("示例考试应被本次真实考试结果替换", after.exams.any { it.isDemo })
        assertTrue("同步回来的同场考试继承置顶", after.exams.single { it.courseName == "高数" }.isPinned)
        assertTrue("手工考试保留", after.exams.single { it.courseName == "手工考试" }.isManual)
        // 示例课仍在 → 示例态保持；课表时刻固化旧总时刻不被推进
        assertTrue("示例课仍在时保留示例态", after.settings.demoDataActive)
        assertEquals(before.courses, after.courses)
        assertEquals("12-22 09:30", after.settings.lastSyncTime)
        assertEquals(nowMs, after.settings.lastSyncEpochMs)
        assertEquals(nineDaysAgo, after.settings.lastCoursesSyncEpochMs)
        assertEquals(nineDaysAgo, effectiveCourseSyncEpochMs(after.settings))
        assertFalse(shouldScheduleRealWorldReminders(after.settings.demoDataActive, after.settings.reminderEnabled))
        assertFalse(
            AgendaBuilder.shouldShowStaleSyncWarning(
                termPhase = TermWeekPhase.IN_TERM,
                hasCourses = after.courses.isNotEmpty(),
                lastSyncEpochMs = effectiveCourseSyncEpochMs(after.settings),
                nowMs = nowMs,
                isDemoData = after.settings.demoDataActive
            )
        )
        // 考试变化历史照常记录（旧真实考试 → 新高数/英语）
        assertTrue("考试变化应记录到调课动态", after.syncEvents.any { it.kind == "exam" && it.changes.isNotEmpty() })

        // 切学期刚同步过课表时的一次性抑制参数仍然生效：不把整批旧考试当变化记入历史
        val realBeforeExams = before.copy(settings = before.settings.copy(demoDataActive = false))
        val changedExams = listOf(ExamItem(id = "e-new-english", courseName = "英语", examTimeRaw = "2026-09-12(14:30-16:30)"))
        val suppressed = applySyncedExamsSnapshot(
            current = realBeforeExams,
            exams = changedExams,
            nowLabel = "12-22 09:30",
            syncEpochMs = nowMs,
            suppressExamHistoryForTermSwitch = true
        )
        assertFalse(suppressed.settings.demoDataActive)
        assertTrue(suppressed.syncEvents.isEmpty())
        // 同样输入不抑制时会正常记录考试变化（证明上面的空历史确实来自抑制参数）
        val recorded = applySyncedExamsSnapshot(
            current = realBeforeExams,
            exams = changedExams,
            nowLabel = "12-22 09:30",
            syncEpochMs = nowMs
        )
        assertTrue(recorded.syncEvents.any { it.kind == "exam" && it.changes.isNotEmpty() })
    }

    @Test
    fun shareCodeImport_stillReplacesDemoStateWithRealTimetable() {
        // 示例态边界：除真实课表同步外，导入真实同学的课表（分享码）同样会清掉示例态；
        // 分享码导入不是教务同步，不推进「上次同步/课表同步」时刻（维持既有行为）。
        val demo = AppDataSnapshot(
            courses = listOf(demoCourse()),
            settings = AppSettings(
                demoDataActive = true,
                lastSyncTime = "12-01 08:00",
                lastSyncEpochMs = 5_000L,
                lastCoursesSyncEpochMs = 4_000L
            )
        )
        val bundle = ScheduleShareBundle(
            campus = GdouCampus.HAIBIN,
            semesterStartDate = "2026-08-31",
            totalWeeks = 19,
            academicYearLabel = "2026-2027 第一学期",
            courses = listOf(
                CourseItem(
                    id = "",
                    name = "导入课程",
                    dayOfWeek = 2,
                    startSection = 1,
                    endSection = 2,
                    weeks = listOf(1, 2)
                )
            )
        )

        val imported = applyScheduleShareBundle(demo, bundle)

        assertFalse("导入真实课表后示例标记必须清除", imported.settings.demoDataActive)
        assertEquals(listOf("导入课程"), imported.courses.map { it.name })
        assertEquals("12-01 08:00", imported.settings.lastSyncTime)
        assertEquals(5_000L, imported.settings.lastSyncEpochMs)
        assertEquals(4_000L, imported.settings.lastCoursesSyncEpochMs)
        assertEquals(4_000L, effectiveCourseSyncEpochMs(imported.settings))
    }
}
