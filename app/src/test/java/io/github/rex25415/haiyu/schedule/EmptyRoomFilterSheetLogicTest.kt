package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.ui.components.emptyRoomFilterHint
import io.github.rex25415.haiyu.schedule.ui.components.emptyRoomFilterSummary
import io.github.rex25415.haiyu.schedule.ui.components.emptyRoomSheetCtaLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the presentation contract of the empty-classroom filter bottom sheet:
 * the summary row, the sticky CTA and the hint must keep describing the exact same filter state
 * that the previous inline deck exposed (campus/week/day, slot, building/floor, category, seat size).
 */
class EmptyRoomFilterSheetLogicTest {

    private fun summary(
        campus: String = "海滨",
        week: Int = 16,
        day: String = "周六",
        slot: String = "9-10节",
        building: String = "全部楼栋",
        floor: String? = null,
        onlySelfStudy: Boolean = true,
        size: String = "不限座"
    ) = emptyRoomFilterSummary(
        campusLabel = campus,
        weekNumber = week,
        dayLabel = day,
        slotLabel = slot,
        buildingLabel = building,
        floorLabel = floor,
        onlySelfStudy = onlySelfStudy,
        sizeLabel = size
    )

    @Test
    fun summaryMatchesTheLegacyCollapsedRowOrderAndSeparator() {
        assertEquals(
            "海滨 · 第16周 周六 · 9-10节 · 全部楼栋 · 仅自习教室 · 不限座",
            summary()
        )
    }

    @Test
    fun summaryCarriesEveryFilterDimensionIncludingOptionalFloorAndCategory() {
        assertEquals(
            "湖光 · 第3周 周一 · 上午连空(1-4) · 广学楼 3楼 · 自习+专业室 · 小室 ≤60座",
            summary(
                campus = "湖光",
                week = 3,
                day = "周一",
                slot = "上午连空(1-4)",
                building = "广学楼",
                floor = "3楼",
                onlySelfStudy = false,
                size = "小室 ≤60座"
            )
        )
        assertEquals(
            "阳江 · 第20周 周日 · 下午连空(5-8) · 海科楼一 5楼+ · 仅自习教室 · 大室 ≥100座",
            summary(
                campus = "阳江",
                week = 20,
                day = "周日",
                slot = "下午连空(5-8)",
                building = "海科楼一",
                floor = "5楼+",
                size = "大室 ≥100座"
            )
        )
    }

    @Test
    fun summaryFallsBackToRawBuildingKeywordWhenNotAPreset() {
        assertEquals(
            "海滨 · 第1周 周三 · 1-2节 · 自定义楼 · 仅自习教室 · 不限座",
            summary(week = 1, day = "周三", slot = "1-2节", building = "自定义楼")
        )
    }

    @Test
    fun stickyCtaUsesExactResultCountOrPlainCollapseWhenNoResultYet() {
        assertEquals("查看 106 间空教室", emptyRoomSheetCtaLabel(106))
        assertEquals("查看 0 间空教室", emptyRoomSheetCtaLabel(0))
        assertEquals("收起筛选", emptyRoomSheetCtaLabel(null))
    }

    @Test
    fun ctaNeverLosesCountFormattingForLargeNumbers() {
        assertEquals("查看 1234 间空教室", emptyRoomSheetCtaLabel(1234))
    }

    @Test
    fun hintKeepsAllThreeLegacyStates() {
        assertEquals(
            "正在从教务系统拉取该时段的空教室，请稍候…",
            emptyRoomFilterHint(isQuerying = true, hasResults = false)
        )
        assertEquals(
            "选好节次与楼栋后点下方「立即查询」，即可查看该时段空教室。",
            emptyRoomFilterHint(isQuerying = false, hasResults = false)
        )
        assertEquals(
            "楼栋数字=当前类别/座数下空房数 · 改节次重查，其余即时生效",
            emptyRoomFilterHint(isQuerying = false, hasResults = true)
        )
        // Once results exist, an in-flight refresh keeps the same explanatory hint (the sticky footer
        // adds the separate “正在刷新…” caption).
        assertEquals(
            "楼栋数字=当前类别/座数下空房数 · 改节次重查，其余即时生效",
            emptyRoomFilterHint(isQuerying = true, hasResults = true)
        )
    }

    @Test
    fun hintStillNamesTheQueryTriggerAndInstantFilters() {
        val hint = emptyRoomFilterHint(isQuerying = false, hasResults = true)
        assertTrue(hint.contains("改节次重查"))
        assertTrue(hint.contains("其余即时生效"))
    }
}
