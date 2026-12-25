package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.components.EmptyRoomDefaultSelection
import io.github.rex25415.haiyu.schedule.ui.components.courseDetailToEmptyRoomRequest
import io.github.rex25415.haiyu.schedule.ui.components.emptyRoomDefaultsFor
import io.github.rex25415.haiyu.schedule.ui.components.realignEmptyRoomDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * 「查空教室」默认筛选（校区 / 周次 / 星期）随跨天、跨周、设置校区变化对齐的纯逻辑回归：
 * - 默认值计算以传入的 today 为准（周次夹逼 1..totalWeeks）；
 * - 只有「当前值 == 旧默认值」（用户没手动改过该维度）才跟随新默认；
 * - 用户手动筛过的维度不被跨天 / 跨周 / 换校区覆盖。
 */
class EmptyRoomDefaultsTest {

    private val startDate = "2026-08-31" // 周一，第 1 周
    private val totalWeeks = 19

    private fun defaults(
        campus: GdouCampus = GdouCampus.HAIBIN,
        date: LocalDate
    ): EmptyRoomDefaultSelection = emptyRoomDefaultsFor(
        campus = campus,
        semesterStartDate = startDate,
        totalWeeks = totalWeeks,
        today = date
    )

    private fun selection(
        campus: GdouCampus = GdouCampus.HAIBIN,
        week: Int,
        dayOfWeek: Int
    ) = EmptyRoomDefaultSelection(campus = campus, week = week, dayOfWeek = dayOfWeek)

    // -----------------------------------------------------------------------
    // 默认值计算：today / 学期起点 / 总周数
    // -----------------------------------------------------------------------

    @Test
    fun defaultsUseGivenTodayForWeekAndDay() {
        // 第 1 周周三
        assertEquals(selection(GdouCampus.HAIBIN, 1, 3), defaults(date = LocalDate.of(2026, 9, 2)))
        // 第 1 周周日
        assertEquals(selection(GdouCampus.HAIBIN, 1, 7), defaults(date = LocalDate.of(2026, 9, 6)))
        // 跨周：第 2 周周一
        assertEquals(selection(GdouCampus.HAIBIN, 2, 1), defaults(date = LocalDate.of(2026, 9, 7)))
        // 第 6 周周五（10-09）
        assertEquals(selection(GdouCampus.HAIBIN, 6, 5), defaults(date = LocalDate.of(2026, 10, 9)))
    }

    @Test
    fun defaultsKeepCampusFromSettingsAndClampWeekToTerm() {
        assertEquals(
            selection(GdouCampus.HUGUANG, 2, 2),
            defaults(campus = GdouCampus.HUGUANG, date = LocalDate.of(2026, 9, 8))
        )
        // 开学前：周次夹逼到第 1 周，星期仍是当天（周一）。
        assertEquals(
            selection(GdouCampus.HAIBIN, 1, 1),
            defaults(date = LocalDate.of(2026, 8, 24))
        )
        // 结课后：周次夹逼到总周数（19），星期仍是当天。
        val afterTerm = defaults(date = LocalDate.of(2027, 1, 12)) // 周二
        assertEquals(19, afterTerm.week)
        assertEquals(2, afterTerm.dayOfWeek)
    }

    @Test
    fun changingSemesterStartDateMovesDefaultWeekForSameToday() {
        val today = LocalDate.of(2026, 9, 14) // 周一
        val oldDefaults = defaults(date = today)
        val newDefaults = emptyRoomDefaultsFor(
            campus = GdouCampus.HAIBIN,
            semesterStartDate = "2026-09-07", // 学期起点后移一周
            totalWeeks = totalWeeks,
            today = today
        )
        assertEquals(3, oldDefaults.week)
        assertEquals(2, newDefaults.week)
        assertEquals(oldDefaults.dayOfWeek, newDefaults.dayOfWeek)
        assertNotEquals(oldDefaults, newDefaults)
    }

    // -----------------------------------------------------------------------
    // 对齐：只有未被用户手动改过的维度才跟随
    // -----------------------------------------------------------------------

    @Test
    fun sameDayDefaultsAreNoOp() {
        val current = selection(GdouCampus.HAIBIN, 3, 2)
        val same = defaults(date = LocalDate.of(2026, 9, 15)) // 第 3 周周二
        assertEquals(current, same)
        assertEquals(current, realignEmptyRoomDefaults(current, current, same))
    }

    @Test
    fun crossDayFollowsTodayWhenUserHadNotManuallyPickedDay() {
        val previous = defaults(date = LocalDate.of(2026, 9, 14)) // 第 3 周周一
        val next = defaults(date = LocalDate.of(2026, 9, 15)) // 第 3 周周二
        assertEquals(selection(GdouCampus.HAIBIN, 3, 1), previous)
        assertEquals(selection(GdouCampus.HAIBIN, 3, 2), next)
        // 用户仍停在全部默认：只跟随星期，周次不变。
        assertEquals(selection(GdouCampus.HAIBIN, 3, 2), realignEmptyRoomDefaults(previous, previous, next))
    }

    @Test
    fun crossDayDoesNotOverrideManuallyPickedDay() {
        val previous = defaults(date = LocalDate.of(2026, 9, 14)) // 第 3 周周一
        val next = defaults(date = LocalDate.of(2026, 9, 15)) // 第 3 周周二
        // 用户手动选了周五(5) 与周三(3)：跨天后保持。
        assertEquals(selection(GdouCampus.HAIBIN, 3, 5), realignEmptyRoomDefaults(selection(week = 3, dayOfWeek = 5), previous, next))
        assertEquals(selection(GdouCampus.HAIBIN, 3, 3), realignEmptyRoomDefaults(selection(week = 3, dayOfWeek = 3), previous, next))
    }

    @Test
    fun crossWeekSundayToMondayFollowsWeekAndDayTogether() {
        val previous = defaults(date = LocalDate.of(2026, 9, 6)) // 第 1 周周日
        val next = defaults(date = LocalDate.of(2026, 9, 7)) // 第 2 周周一
        assertEquals(selection(GdouCampus.HAIBIN, 1, 7), previous)
        assertEquals(selection(GdouCampus.HAIBIN, 2, 1), next)
        // 用户未手动筛选：周次与星期同时跟随新一周的今天。
        assertEquals(selection(GdouCampus.HAIBIN, 2, 1), realignEmptyRoomDefaults(previous, previous, next))
    }

    @Test
    fun crossWeekFollowsOnlyWeekWhenUserManuallyPickedDay() {
        val previous = defaults(date = LocalDate.of(2026, 9, 6)) // 第 1 周周日
        val next = defaults(date = LocalDate.of(2026, 9, 7)) // 第 2 周周一
        // 用户原本手动把星期改成周三(3)；跨周后周次从默认第 1 周跟随到第 2 周，星期仍保持周三。
        assertEquals(
            selection(GdouCampus.HAIBIN, 2, 3),
            realignEmptyRoomDefaults(selection(week = 1, dayOfWeek = 3), previous, next)
        )
    }

    @Test
    fun crossWeekFollowsOnlyDayWhenUserManuallyPickedWeek() {
        val previous = defaults(date = LocalDate.of(2026, 9, 6)) // 第 1 周周日
        val next = defaults(date = LocalDate.of(2026, 9, 7)) // 第 2 周周一
        // 用户手动选了第 5 周提前看考场；跨周不把周次改回默认，星期仍按未手动改过而跟随到周一。
        assertEquals(
            selection(GdouCampus.HAIBIN, 5, 1),
            realignEmptyRoomDefaults(selection(week = 5, dayOfWeek = 7), previous, next)
        )
    }

    @Test
    fun multiDayAwayFollowsDirectlyToLatestDefaults() {
        // 从第 1 周周日直接跨到第 2 周周三（两天没打开）：按最新默认对齐。
        val previous = defaults(date = LocalDate.of(2026, 9, 6))
        val next = defaults(date = LocalDate.of(2026, 9, 9))
        assertEquals(selection(GdouCampus.HAIBIN, 2, 3), realignEmptyRoomDefaults(previous, previous, next))
    }

    // -----------------------------------------------------------------------
    // 校区：settings.campus 变化
    // -----------------------------------------------------------------------

    @Test
    fun settingsCampusChangeFollowsWhenUserHadNotManuallyPickedCampus() {
        val previous = selection(GdouCampus.HAIBIN, 3, 2)
        val next = selection(GdouCampus.HUGUANG, 3, 2)
        assertEquals(
            selection(GdouCampus.HUGUANG, 3, 2),
            realignEmptyRoomDefaults(previous, previous, next)
        )
    }

    @Test
    fun settingsCampusChangeDoesNotOverrideManuallyPickedCampus() {
        val previous = selection(GdouCampus.HAIBIN, 3, 2) // settings.campus 原为海滨
        val next = selection(GdouCampus.HUGUANG, 3, 2) // 设置里改成湖光
        // 用户早在筛选里手动改到阳江：保持阳江，不被设置覆盖。
        assertEquals(
            selection(GdouCampus.YANGJIANG, 3, 2),
            realignEmptyRoomDefaults(selection(GdouCampus.YANGJIANG, 3, 2), previous, next)
        )
    }

    @Test
    fun campusAndDayChangesFollowOnlyTheUntouchedDimensions() {
        // 设置换校区（海滨→湖光）与跨天（周一→周二）同时发生：
        // 用户手动选了星期(周五)、校区保持默认 → 校区跟随湖光、星期保留周五。
        val previous = selection(GdouCampus.HAIBIN, 3, 1)
        val next = selection(GdouCampus.HUGUANG, 3, 2)
        assertEquals(
            selection(GdouCampus.HUGUANG, 3, 5),
            realignEmptyRoomDefaults(selection(GdouCampus.HAIBIN, 3, 5), previous, next)
        )
        // 用户手动切到阳江、星期保持默认 → 跨天时星期跟随，校区保留阳江。
        assertEquals(
            selection(GdouCampus.YANGJIANG, 3, 2),
            realignEmptyRoomDefaults(selection(GdouCampus.YANGJIANG, 3, 1), previous, next)
        )
    }

    // -----------------------------------------------------------------------
    // P-10：课程详情一键跳转同教学楼空教室
    // -----------------------------------------------------------------------

    @Test
    fun courseDetailToEmptyRoomMapsCampusBuildingsAndAdvancesNextSlot() {
        val huguang = courseDetailToEmptyRoomRequest(
            campus = GdouCampus.HUGUANG,
            location = "广学楼201",
            week = 6,
            dayOfWeek = 3,
            courseStartSection = 1,
            courseEndSection = 2,
            totalWeeks = 19,
            requestId = 10
        )
        assertEquals("广学楼", huguang?.buildingKeyword)
        assertEquals(GdouCampus.HUGUANG, huguang?.campus)
        assertEquals(6, huguang?.weekNumber)
        assertEquals(3, huguang?.dayOfWeek)
        assertEquals(3, huguang?.startSection)
        assertEquals(4, huguang?.endSection)
        assertEquals(10, huguang?.requestId)

        val haibin = courseDetailToEmptyRoomRequest(
            campus = GdouCampus.HAIBIN,
            location = "实305",
            week = 2,
            dayOfWeek = 1,
            courseStartSection = 3,
            courseEndSection = 4,
            totalWeeks = 19,
            requestId = 11
        )
        assertEquals("实验楼", haibin?.buildingKeyword)
        assertEquals(5, haibin?.startSection)
        assertEquals(6, haibin?.endSection)

        val yangjiang = courseDetailToEmptyRoomRequest(
            campus = GdouCampus.YANGJIANG,
            location = "铭德楼A203",
            week = 4,
            dayOfWeek = 5,
            courseStartSection = 5,
            courseEndSection = 6,
            totalWeeks = 19,
            requestId = 12
        )
        assertEquals("铭德楼", yangjiang?.buildingKeyword)
        assertEquals(7, yangjiang?.startSection)
        assertEquals(8, yangjiang?.endSection)

        val yihai = courseDetailToEmptyRoomRequest(
            campus = GdouCampus.HUGUANG,
            location = "艺海楼B301",
            week = 4,
            dayOfWeek = 2,
            courseStartSection = 7,
            courseEndSection = 8,
            totalWeeks = 19,
            requestId = 13
        )
        assertEquals("艺海楼", yihai?.buildingKeyword)
        assertEquals(9, yihai?.startSection)
        assertEquals(10, yihai?.endSection)
    }

    @Test
    fun courseDetailToEmptyRoomHandlesLateSlotAndRejectsInvalidInputs() {
        val late = courseDetailToEmptyRoomRequest(
            campus = GdouCampus.HUGUANG,
            location = "钟海楼02018",
            week = 5,
            dayOfWeek = 4,
            courseStartSection = 9,
            courseEndSection = 10,
            totalWeeks = 19,
            requestId = 20
        )
        assertEquals(9, late?.startSection)
        assertEquals(10, late?.endSection)

        val veryLate = courseDetailToEmptyRoomRequest(
            campus = GdouCampus.HUGUANG,
            location = "钟海楼02018",
            week = 5,
            dayOfWeek = 4,
            courseStartSection = 11,
            courseEndSection = 12,
            totalWeeks = 19,
            requestId = 21
        )
        assertEquals(11, veryLate?.startSection)
        assertEquals(12, veryLate?.endSection)

        // 无法识别教学楼或参数越界时返回 null
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, "操场", 5, 4, 1, 2, 19, 22))
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, " ", 5, 4, 1, 2, 19, 23))
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, "广学楼201", 0, 4, 1, 2, 19, 24))
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, "广学楼201", 20, 4, 1, 2, 19, 25))
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, "广学楼201", 5, 8, 1, 2, 19, 26))
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, "广学楼201", 5, 4, 1, 2, 0, 27))
        assertNull(courseDetailToEmptyRoomRequest(GdouCampus.HUGUANG, "广学楼201", 5, 4, 1, 2, 19, 0))
    }
}
