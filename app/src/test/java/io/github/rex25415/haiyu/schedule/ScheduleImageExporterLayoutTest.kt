package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.SCHEDULE_CARD_LINE_HEIGHT_FACTOR
import io.github.rex25415.haiyu.schedule.data.SCHEDULE_CARD_TEXT_BOTTOM_PADDING_PX
import io.github.rex25415.haiyu.schedule.data.SCHEDULE_CARD_TEXT_GAP_PX
import io.github.rex25415.haiyu.schedule.data.placeScheduleCardLocationTop
import io.github.rex25415.haiyu.schedule.data.planScheduleCardTextLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleImageExporterLayoutTest {

    @Test
    fun oneSectionCardPlanFitsTitleAndLocationInsideAvailableHeight() {
        val cardHeight = 144f
        val available = cardHeight - 11f - SCHEDULE_CARD_TEXT_BOTTOM_PADDING_PX

        val plan = planScheduleCardTextLayout(
            availableHeightPx = available,
            baseTitleTextSizePx = 26f,
            baseLocationTextSizePx = 21f,
            hasLocation = true
        )

        assertTrue(plan.showLocation)
        assertTrue(plan.titleMaxLines in 2..4)
        assertTrue(plan.locationMaxLines in 1..2)
        val estimatedHeight = estimatedHeight(plan)
        assertTrue("estimated=$estimatedHeight available=$available", estimatedHeight <= available + 0.01f)
    }

    @Test
    fun twoSectionCardKeepsBaseFontsAndAllowsFourTitleLinesPlusTwoLocationLines() {
        val available = 304f - 11f - SCHEDULE_CARD_TEXT_BOTTOM_PADDING_PX

        val plan = planScheduleCardTextLayout(
            availableHeightPx = available,
            baseTitleTextSizePx = 26f,
            baseLocationTextSizePx = 21f,
            hasLocation = true
        )

        assertTrue(plan.showLocation)
        assertEquals(26f, plan.titleTextSizePx, 0.01f)
        assertEquals(21f, plan.locationTextSizePx, 0.01f)
        assertEquals(4, plan.titleMaxLines)
        assertEquals(2, plan.locationMaxLines)
        assertTrue(estimatedHeight(plan) <= available + 0.01f)
    }

    @Test
    fun narrowSevenDayColumnsAlsoFitInsideShortCard() {
        val available = 144f - 11f - SCHEDULE_CARD_TEXT_BOTTOM_PADDING_PX

        val plan = planScheduleCardTextLayout(
            availableHeightPx = available,
            baseTitleTextSizePx = 21f,
            baseLocationTextSizePx = 17f,
            hasLocation = true
        )

        assertTrue(plan.showLocation)
        assertTrue(plan.titleMaxLines >= 2)
        assertTrue(estimatedHeight(plan) <= available + 0.01f)
    }

    @Test
    fun badgeReducedSpaceStillFitsWithoutOverflow() {
        val available = 144f - 11f - 29f - SCHEDULE_CARD_TEXT_BOTTOM_PADDING_PX

        val plan = planScheduleCardTextLayout(
            availableHeightPx = available,
            baseTitleTextSizePx = 26f,
            baseLocationTextSizePx = 21f,
            hasLocation = true
        )

        assertTrue(plan.titleMaxLines >= 2)
        assertTrue(estimatedHeight(plan) <= available + 0.01f)
        assertFalse(plan.titleTextSizePx <= 0f)
    }

    @Test
    fun locationPlacementReturnsNullInsteadOfMovingLocationOverTitle() {
        val fits = placeScheduleCardLocationTop(
            titleTopPx = 11f,
            titleHeightPx = 60f,
            locationHeightPx = 25f,
            cardBottomPx = 150f
        )
        assertEquals(77f, fits!!, 0.01f)

        // 旧实现的 coerceAtMost 会把地点移到 82px，压住从 11px 延伸到 111px 的标题。
        val overlapsTitle = placeScheduleCardLocationTop(
            titleTopPx = 11f,
            titleHeightPx = 100f,
            locationHeightPx = 50f,
            cardBottomPx = 140f
        )
        assertNull(overlapsTitle)
    }

    private fun estimatedHeight(plan: io.github.rex25415.haiyu.schedule.data.ScheduleCardTextPlan): Float {
        val title = plan.titleMaxLines * plan.titleTextSizePx * SCHEDULE_CARD_LINE_HEIGHT_FACTOR
        val location = if (plan.showLocation) {
            plan.locationMaxLines * plan.locationTextSizePx * SCHEDULE_CARD_LINE_HEIGHT_FACTOR + SCHEDULE_CARD_TEXT_GAP_PX
        } else {
            0f
        }
        return title + location
    }
}
