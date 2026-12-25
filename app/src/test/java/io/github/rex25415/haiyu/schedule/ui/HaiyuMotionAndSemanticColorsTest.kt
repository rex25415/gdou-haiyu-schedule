package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuDarkBadgeInk
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Coastal Editorial 2.0 动效与语义扩展色纯 JVM 回归：
 * - HaiyuMotion 时长阶梯 <= 300ms、阻尼克制、减弱动画退化为 snap()/0ms；
 * - haiyuSemanticColors 在全部 6 套主题（Mint/Ocean/Amber × Light/Dark）上的文字与徽标对比度 >= 4.5:1。
 */
class HaiyuMotionAndSemanticColorsTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    @Test
    fun motionDurationsStayCrispAndRespectReducedMotion() {
        assertEquals(120, HaiyuMotion.DurationQuick)
        assertEquals(180, HaiyuMotion.DurationStandard)
        assertEquals(240, HaiyuMotion.DurationMedium)
        assertEquals(300, HaiyuMotion.DurationSlow)
        assertTrue(HaiyuMotion.DurationSlow <= 320)

        assertTrue(HaiyuMotion.indicatorSpring<Float>(reduced = false) is SpringSpec<Float>)
        assertTrue(HaiyuMotion.indicatorSpring<Float>(reduced = true) is SnapSpec<Float>)

        val ind = HaiyuMotion.indicatorSpring<Float>(reduced = false) as SpringSpec<Float>
        assertTrue("indicatorSpring damping must stay restrained", ind.dampingRatio >= 0.82f)

        val acc = HaiyuMotion.accordionSpring<Float>(reduced = false) as SpringSpec<Float>
        assertEquals(Spring.DampingRatioNoBouncy, acc.dampingRatio, 0.0001f)
        assertTrue(HaiyuMotion.accordionSpring<Float>(reduced = true) is SnapSpec<Float>)

        val press = HaiyuMotion.pressSpring(reduced = false) as SpringSpec<Float>
        assertTrue("pressSpring damping must stay restrained", press.dampingRatio >= 0.82f)
        assertTrue(HaiyuMotion.pressSpring(reduced = true) is SnapSpec<Float>)

        val fade = HaiyuMotion.fadeSpec(reduced = false) as TweenSpec<Float>
        assertEquals(HaiyuMotion.DurationStandard, fade.durationMillis)
        assertTrue(HaiyuMotion.fadeSpec(reduced = true) is SnapSpec<Float>)

        assertEquals(HaiyuMotion.DurationMedium, HaiyuMotion.numberRollDuration(reduced = false))
        assertEquals(0, HaiyuMotion.numberRollDuration(reduced = true))
    }

    @Test
    fun semanticColorsMeetContrastAcrossAllSixSchemes() {
        for (palette in AppThemePalette.entries) {
            for (dark in listOf(false, true)) {
                val scheme = haiYuColorScheme(palette, isDark = dark)
                val sem = haiyuSemanticColors(isDark = dark)
                val tag = "${palette.name}/${if (dark) "dark" else "light"}"

                assertEquals("$tag darkBadgeInk", Color(0xFF0A1614), sem.darkBadgeInk)
                assertEquals("$tag darkBadgeInk constant", HaiyuDarkBadgeInk, sem.darkBadgeInk)

                assertTrue(
                    "$tag examOnContainer on examContainer = ${contrast(sem.examOnContainer, sem.examContainer)}",
                    contrast(sem.examOnContainer, sem.examContainer) >= 4.5f
                )
                assertTrue(
                    "$tag examOnAccent on examAccent = ${contrast(sem.examOnAccent, sem.examAccent)}",
                    contrast(sem.examOnAccent, sem.examAccent) >= 4.5f
                )
                assertTrue(
                    "$tag examAccent on card = ${contrast(sem.examAccent, scheme.surfaceContainerLowest)}",
                    contrast(sem.examAccent, scheme.surfaceContainerLowest) >= 4.5f
                )

                assertTrue(
                    "$tag conflictOnContainer on conflictContainer = ${contrast(sem.conflictOnContainer, sem.conflictContainer)}",
                    contrast(sem.conflictOnContainer, sem.conflictContainer) >= 4.5f
                )
                assertTrue(
                    "$tag conflictOnAccent on conflictAccent = ${contrast(sem.conflictOnAccent, sem.conflictAccent)}",
                    contrast(sem.conflictOnAccent, sem.conflictAccent) >= 4.5f
                )
                assertTrue(
                    "$tag conflictAccent on card = ${contrast(sem.conflictAccent, scheme.surfaceContainerLowest)}",
                    contrast(sem.conflictAccent, scheme.surfaceContainerLowest) >= 4.5f
                )

                assertTrue(
                    "$tag staggeredOnContainer on staggeredContainer = ${contrast(sem.staggeredOnContainer, sem.staggeredContainer)}",
                    contrast(sem.staggeredOnContainer, sem.staggeredContainer) >= 4.5f
                )
                assertTrue(
                    "$tag freeSlotOnContainer on freeSlotContainer = ${contrast(sem.freeSlotOnContainer, sem.freeSlotContainer)}",
                    contrast(sem.freeSlotOnContainer, sem.freeSlotContainer) >= 4.5f
                )
                assertTrue(
                    "$tag successOnContainer on successContainer = ${contrast(sem.successOnContainer, sem.successContainer)}",
                    contrast(sem.successOnContainer, sem.successContainer) >= 4.5f
                )
                assertTrue(
                    "$tag successAccent on card = ${contrast(sem.successAccent, scheme.surfaceContainerLowest)}",
                    contrast(sem.successAccent, scheme.surfaceContainerLowest) >= 4.5f
                )
            }
        }
    }
}
