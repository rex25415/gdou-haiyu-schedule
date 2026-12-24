package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.SyncChangeKinds
import io.github.rex25415.haiyu.schedule.data.SyncEventKinds
import io.github.rex25415.haiyu.schedule.data.buildArchiveOnTermSwitch
import io.github.rex25415.haiyu.schedule.data.buildCourseSyncHistoryEvent
import io.github.rex25415.haiyu.schedule.data.didTermSwitch
import io.github.rex25415.haiyu.schedule.data.hasArchivableTimetable
import io.github.rex25415.haiyu.schedule.data.isTermSwitchForCourses
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.ui.demoLoadConfirmCopy
import io.github.rex25415.haiyu.schedule.ui.hasAnyAcademicData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 12 轮 D12-1 回归：真实数据的「历史学期档案 / 调课动态」只以持久化 `demoDataActive` 判断示例态，
 * 不再由用户可编辑的 `academicYearLabel`（含「示例课表」）推断。示例态（demoDataActive=true）行为不变。
 */
class Round12DemoScopeFixTest {

    private fun settings(
        label: String,
        year: String,
        sem: String,
        start: String,
        demo: Boolean = false
    ) = AppSettings(
        academicYearLabel = label,
        lastSyncYearCode = year,
        lastSyncSemesterCode = sem,
        semesterStartDate = start,
        demoDataActive = demo
    )

    private fun course(name: String = "海洋科学导论", day: Int = 1) = CourseItem(
        id = "c-$name",
        name = name,
        teacher = "张老师",
        location = "钟海楼0203",
        dayOfWeek = day,
        startSection = 1,
        endSection = 2,
        weeks = (1..16).toList()
    )

    private fun move() = CourseWeekMove(
        id = "move-1",
        sourceName = "海洋科学导论",
        sourceDayOfWeek = 1,
        sourceStartSection = 1,
        sourceEndSection = 2,
        sourceWeek = 3,
        targetWeek = 4,
        targetDayOfWeek = 2,
        targetStartSection = 3,
        targetEndSection = 4,
        targetLocation = "钟海楼0101"
    )

    private fun realRenamedLabel() = settings(
        label = "2025-2026 第一学期（示例课表）",
        year = "2025-2026",
        sem = "1",
        start = "2025-09-01",
        demo = false
    )

    private val nextTerm = settings(
        label = "2025-2026 第二学期",
        year = "2025-2026",
        sem = "2",
        start = "2026-02-23"
    )

    @Test
    fun realSchedule_renamedLabelContainingDemoText_stillArchivesAndRecordsTermSwitch() {
        val previous = AppDataSnapshot(courses = listOf(course()), settings = realRenamedLabel())
        assertTrue("真实基线 + 标签含示例课表 仍应可归档", previous.hasArchivableTimetable())
        assertTrue(didTermSwitch(previous.settings, nextTerm))
        assertTrue(isTermSwitchForCourses(previous, nextTerm))

        val archive = buildArchiveOnTermSwitch(previous, nextTerm, nowMs = 9001L)
        assertNotNull("真实用户把学期名改成含「示例课表」后跨学期同步仍必须归档", archive)
        assertEquals(listOf("海洋科学导论"), archive!!.courses.map { it.name })
        assertEquals("1", archive.semesterCode)

        val history = buildCourseSyncHistoryEvent(
            previous = previous,
            nextCourses = listOf(course(name = "新学期课程")),
            nextSettings = nextTerm,
            epochMs = 9002L
        )
        assertNotNull("跨学期同步不得被当成示例首次同步而丢弃调课动态", history)
        assertEquals(SyncEventKinds.TERM, history!!.kind)
        assertEquals("已切换学期并同步课表", history.summary)
    }

    @Test
    fun realSchedule_renamedLabelContainingDemoText_stillRecordsRealCourseChanges() {
        val previous = AppDataSnapshot(courses = listOf(course()), settings = realRenamedLabel())
        val nextCourses = listOf(course(), course(name = "新开课程", day = 2))
        val event = buildCourseSyncHistoryEvent(
            previous = previous,
            nextCourses = nextCourses,
            nextSettings = previous.settings,
            epochMs = 9010L
        )
        assertNotNull("真实基线的同学习变化仍应生成调课动态", event)
        assertEquals(SyncEventKinds.COURSE, event!!.kind)
        assertTrue(event.changes.any { it.kind == SyncChangeKinds.COURSE_ADDED && it.title == "新开课程" })

        // 空白旧快照仍属首次同步，不生成噪音事件（与标签无关）。
        assertNull(
            buildCourseSyncHistoryEvent(
                AppDataSnapshot(settings = previous.settings),
                nextCourses = nextCourses,
                nextSettings = previous.settings,
                epochMs = 9011L
            )
        )
    }

    @Test
    fun demoDataActiveTrue_stillSkipsArchiveAndHistoryEvenWithRealLookingLabel() {
        val demo = AppDataSnapshot(
            courses = listOf(course()),
            settings = settings(
                label = "2025-2026 第一学期",
                year = "2025-2026",
                sem = "1",
                start = "2025-09-01",
                demo = true
            )
        )
        assertFalse("示例态不得归档", demo.hasArchivableTimetable())
        assertNull(buildArchiveOnTermSwitch(demo, nextTerm, nowMs = 9020L))
        assertNull(
            "示例态跨学期同步不得记录调课动态",
            buildCourseSyncHistoryEvent(
                previous = demo,
                nextCourses = listOf(course(name = "真实课")),
                nextSettings = nextTerm,
                epochMs = 9021L
            )
        )
        assertFalse(isTermSwitchForCourses(demo, nextTerm))
    }

    // ==================== D12-2：加载示例影响范围 ====================

    @Test
    fun courseWeekMovesOnly_snapshotIsCountedAsRealDataAndGetsDestructiveDemoConfirmCopy() {
        val movesOnly = AppDataSnapshot(
            settings = AppSettings(courseWeekMoves = listOf(move()))
        )
        assertTrue("仅留存调课记录也是 loadDemoData 会清掉的真实数据", hasAnyAcademicData(movesOnly))
        val copy = demoLoadConfirmCopy(movesOnly)
        assertTrue("有真实数据时加载示例必须是破坏性确认", copy.isDestructive)
        assertEquals("用示例数据覆盖当前数据？", copy.title)
        assertEquals("仍要加载示例", copy.confirmLabel)
        assertFalse("不得再承诺不影响真实数据", copy.message.contains("不会影响任何真实数据"))
        assertTrue("必须提示先导出全量备份", copy.message.contains("导出全量备份"))
        assertTrue("必须提示可撤销上一次批量覆盖", copy.message.contains("撤销上一次批量覆盖"))
    }

    @Test
    fun nonAcademicSettingsStayNonDestructiveWhileRealDataStillCounts() {
        // 只改过提醒等非学业设置：不算学业数据，仍走非破坏性文案（不把全部 settings 算作学术数据）。
        val settingsOnly = AppDataSnapshot(settings = AppSettings(reminderEnabled = true))
        assertFalse(hasAnyAcademicData(settingsOnly))
        assertFalse(demoLoadConfirmCopy(settingsOnly).isDestructive)

        // 空快照仍为非破坏性。
        assertFalse(hasAnyAcademicData(AppDataSnapshot()))
        assertFalse(demoLoadConfirmCopy(AppDataSnapshot()).isDestructive)

        // 已有真实成绩/档案等回归不变：仍视为有真实学业数据。
        val withTask = AppDataSnapshot(tasks = listOf(TodoTaskItem(title = "作业")))
        assertTrue(hasAnyAcademicData(withTask))
        assertTrue(demoLoadConfirmCopy(withTask).isDestructive)
    }
}
