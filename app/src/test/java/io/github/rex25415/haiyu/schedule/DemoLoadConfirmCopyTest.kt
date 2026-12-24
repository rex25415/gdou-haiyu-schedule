package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.SyncHistoryEvent
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import io.github.rex25415.haiyu.schedule.ui.demoExitConfirmCopy
import io.github.rex25415.haiyu.schedule.ui.demoLoadConfirmCopy
import io.github.rex25415.haiyu.schedule.ui.hasAnyAcademicData
import io.github.rex25415.haiyu.schedule.ui.isDemoSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首次使用「先看示例」的确认文案与示例态判定（纯 JVM）：
 * - 完全空态（无课程/成绩/考试/DDL）用非破坏性文案：不问「覆盖」、不要求先导出备份、不承诺可撤销；
 * - 只要有任何真实学业数据，保持原来的强警示与「仍要加载示例」确认键；
 * - 示例态只认 loadDemoData 写入的持久化 demoDataActive 标记（绝不从可编辑学期名推断）。
 */
class DemoLoadConfirmCopyTest {

    private fun course() = CourseItem(
        name = "示例课程",
        dayOfWeek = 1,
        startSection = 1,
        endSection = 2,
        weeks = listOf(1, 2)
    )

    @Test
    fun emptySnapshot_usesNonDestructiveCopy() {
        val snapshot = AppDataSnapshot()
        assertFalse(hasAnyAcademicData(snapshot))
        val copy = demoLoadConfirmCopy(snapshot)
        assertEquals("加载示例课表体验？", copy.title)
        assertEquals("加载示例", copy.confirmLabel)
        assertFalse(copy.isDestructive)
        assertFalse("空态不应再说覆盖当前数据: ${copy.message}", copy.message.contains("覆盖"))
        assertFalse("空态不应要求先导出备份: ${copy.message}", copy.message.contains("导出全量备份"))
        assertFalse("空态无从撤销，不应承诺撤销快照: ${copy.message}", copy.message.contains("撤销上一次"))
        assertTrue("空态文案应说明不联网/不影响真实数据: ${copy.message}", copy.message.contains("不联网"))
        assertTrue("空态文案应给出后续登录同步或清空示例的路径: ${copy.message}", copy.message.contains("登录教务"))
        // 过期路径已补全中间分组
        assertTrue(copy.message.contains("设置 → 外观、备份与关于 → 桌面小组件与数据备份"))
    }

    @Test
    fun anyRealAcademicData_keepsDestructiveCopy() {
        val withCourse = AppDataSnapshot(courses = listOf(course()))
        val withTask = AppDataSnapshot(tasks = listOf(TodoTaskItem(title = "作业")))
        val withExam = AppDataSnapshot(exams = listOf(ExamItem(courseName = "考试", examTimeRaw = "2026-12-28(09:00-11:00)")))
        listOf(withCourse, withTask, withExam).forEach { snapshot ->
            assertTrue(hasAnyAcademicData(snapshot))
            val copy = demoLoadConfirmCopy(snapshot)
            assertEquals("用示例数据覆盖当前数据？", copy.title)
            assertEquals("仍要加载示例", copy.confirmLabel)
            assertTrue(copy.isDestructive)
            assertTrue(copy.message.contains("会替换现有的课程、实践课、等级考、成绩、考试、作业 DDL 与历史学期档案"))
            assertTrue(copy.message.contains("撤销上一次批量覆盖"))
            // 旧文案一直省略的中间分组已补全
            assertTrue(copy.message.contains("设置 → 外观、备份与关于 → 桌面小组件与数据备份"))
            assertFalse(copy.message.contains("「设置 → 桌面小组件与数据备份」"))
        }
    }

    @Test
    fun archivedTermsOrSyncHistoryOnly_areNotTreatedAsEmpty() {
        // Critic round-3 P1 回归：loadDemoData 会清 archivedTimetables 与 syncEvents，因此「仅剩历史学期档案/
        // 调课动态」的用户也绝不能被当作空态而收到「不会影响任何真实数据」的非破坏性文案。
        val archivedOnly = AppDataSnapshot(
            archivedTimetables = listOf(
                ArchivedTimetable(id = "archive-1", academicYearLabel = "2025-2026 第二学期")
            )
        )
        assertTrue("仅历史学期档案也算真实学业数据", hasAnyAcademicData(archivedOnly))
        val archivedCopy = demoLoadConfirmCopy(archivedOnly)
        assertTrue(archivedCopy.isDestructive)
        assertEquals("用示例数据覆盖当前数据？", archivedCopy.title)
        assertFalse("不得承诺不影响真实数据", archivedCopy.message.contains("不会影响任何真实数据"))
        assertTrue(archivedCopy.message.contains("历史学期档案"))

        val historyOnly = AppDataSnapshot(
            syncEvents = listOf(SyncHistoryEvent(id = "event-1", kind = "course"))
        )
        assertTrue("仅调课动态也算真实学业数据", hasAnyAcademicData(historyOnly))
        assertTrue(demoLoadConfirmCopy(historyOnly).isDestructive)

        // 纯空态（无任何这些字段）仍是非破坏性文案。
        assertFalse(hasAnyAcademicData(AppDataSnapshot()))
        assertFalse(demoLoadConfirmCopy(AppDataSnapshot()).isDestructive)
    }

    @Test
    fun demoExitCopy_explainsScopeAndConfirmLabel() {
        val copy = demoExitConfirmCopy()
        assertEquals("退出示例并返回欢迎页？", copy.title)
        assertEquals("退出示例", copy.confirmLabel)
        assertTrue(copy.message.contains("只影响本机示例数据"))
        assertTrue(copy.message.contains("欢迎页"))
        assertTrue("退出示例确认文案应说明手动加课/已同步真实记录会保留", copy.message.contains("会保留"))
    }

    @Test
    fun isDemoSchedule_onlyMatchesPersistedDemoFlag() {
        assertFalse(isDemoSchedule(AppDataSnapshot()))
        assertFalse(isDemoSchedule(AppDataSnapshot(settings = AppSettings(academicYearLabel = "2026-2027 第一学期"))))
        // P1-3 回归：真实用户把学期名改成含「示例课表」→ 仍不是示例态，不能出现「退出示例」误清数据。
        assertFalse(
            "不得由可编辑学期名推断示例态",
            isDemoSchedule(AppDataSnapshot(settings = AppSettings(academicYearLabel = "湖光校区示例课表")))
        )
        assertFalse(
            isDemoSchedule(
                AppDataSnapshot(
                    courses = listOf(course()),
                    settings = AppSettings(academicYearLabel = "海滨校区示例课表")
                )
            )
        )
        // 正例：只有持久化标记为 true（loadDemoData 写入）才是示例态；即使学期名被改或示例课程被删光也成立。
        assertTrue(isDemoSchedule(AppDataSnapshot(settings = AppSettings(demoDataActive = true))))
        assertTrue(
            isDemoSchedule(
                AppDataSnapshot(settings = AppSettings(demoDataActive = true, academicYearLabel = "自定义名称"))
            )
        )
    }
}
