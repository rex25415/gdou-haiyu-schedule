package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.ui.components.TOOLBOX_TWO_COLUMN_FONT_SCALE
import io.github.rex25415.haiyu.schedule.ui.components.toolboxColumnCount
import io.github.rex25415.haiyu.schedule.ui.components.toolboxGridRows
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5/v6 a11y/theme 的纯 JVM 回归：
 * - 暗色三套主题的 surfaceContainerLowest 必须比背景亮一阶（卡片不再“下陷”）；
 * - v6 Coastal Editorial：浅色三套改为暖纸 / 雾纸 / 砂纸审美，旧“纯白卡片、浅色品牌色不变”
 *   断言更新为新的 editorial token，但对比门槛一个不删、只加不减；
 * - 六套主题补齐的 M3 token 不再回落到基线紫灰，Switch/分段选中态对比度满足可读性；
 * - 百宝箱小卡网格按 fontScale 在 4 列 / 2 列间切换且不丢入口。
 */
class V5ThemeA11yTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private fun rgb(hex: Long): Color = Color(0xFF000000 or hex)

    @Test
    fun darkCardSurfaceIsLiftedAboveBackgroundForEveryPalette() {
        for (palette in AppThemePalette.entries) {
            val scheme = haiYuColorScheme(palette, isDark = true)
            assertTrue(scheme.isDarkSurfaceScheme())
            assertTrue(
                "${palette.name}: dark surfaceContainerLowest must be lighter than background",
                scheme.surfaceContainerLowest.luminance() > scheme.background.luminance()
            )
            val ratio = contrast(scheme.surfaceContainerLowest, scheme.background)
            // 旧值约 1.04:1；现目标 1.2–1.35:1：可见但不刺眼。
            assertTrue("${palette.name}: dark card contrast $ratio should be >= 1.20:1", ratio >= 1.20f)
            assertTrue("${palette.name}: dark card contrast $ratio should stay subtle (<= 1.35:1)", ratio <= 1.35f)
            // Lowest 抬升后仍要高于 Low / Container，保证“卡片 > 面板”的层级方向。
            assertTrue(
                "${palette.name}: Lowest should be lighter than Low",
                scheme.surfaceContainerLowest.luminance() > scheme.surfaceContainerLow.luminance()
            )
            assertTrue(
                "${palette.name}: Lowest should be lighter than Container",
                scheme.surfaceContainerLowest.luminance() > scheme.surfaceContainer.luminance()
            )
        }
    }

    @Test
    fun darkCardTextAndOutlineStayReadable() {
        for (palette in AppThemePalette.entries) {
            val scheme = haiYuColorScheme(palette, isDark = true)
            assertTrue(
                "${palette.name}: onSurface on card",
                contrast(scheme.onSurface, scheme.surfaceContainerLowest) >= 7f
            )
            assertTrue(
                "${palette.name}: onSurfaceVariant on card",
                contrast(scheme.onSurfaceVariant, scheme.surfaceContainerLowest) >= 4.5f
            )
            assertTrue(
                "${palette.name}: outlineVariant on card",
                contrast(scheme.outlineVariant, scheme.surfaceContainerLowest) >= 1.7f
            )
            assertTrue(
                "${palette.name}: outlineVariant on background",
                contrast(scheme.outlineVariant, scheme.background) >= 2.1f
            )
        }
    }

    @Test
    fun darkSwitchTrackAndSegmentPillMeetContrastWithoutShoutingPrimary() {
        for (palette in AppThemePalette.entries) {
            val scheme = haiYuColorScheme(palette, isDark = true)
            // surfaceContainerHighest 比 High 亮一阶，供未选中 Switch / Slider 轨道使用。
            assertTrue(
                "${palette.name}: Highest should be lighter than High",
                scheme.surfaceContainerHighest.luminance() > scheme.surfaceContainerHigh.luminance()
            )
            val trackOnCard = contrast(scheme.surfaceContainerHighest, scheme.surfaceContainerLowest)
            assertTrue("${palette.name}: unchecked switch track on card = $trackOnCard", trackOnCard >= 1.58f)
            assertTrue(
                "${palette.name}: unchecked switch thumb on track",
                contrast(scheme.onSurfaceVariant, scheme.surfaceContainerHighest) >= 4.5f
            )
            // 选中开关：primary 滑块压在 primaryContainer 轨道上，清晰但不再整条亮 primary。
            assertTrue(
                "${palette.name}: checked switch thumb on container track",
                contrast(scheme.primary, scheme.primaryContainer) >= 4.5f
            )
            // 暗色软分段选中胶囊：primaryContainer 压在 High@72% 轨道上，文字用 onPrimaryContainer。
            val tabTrack = lerp(scheme.background, scheme.surfaceContainerHigh, 0.72f)
            val pillOnTrack = contrast(scheme.primaryContainer, tabTrack)
            assertTrue("${palette.name}: dark soft-tab pill on track = $pillOnTrack", pillOnTrack >= 1.55f)
            assertTrue(
                "${palette.name}: dark soft-tab selected text",
                contrast(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f
            )
            assertTrue(
                "${palette.name}: dark soft-tab unselected text",
                contrast(scheme.onSurfaceVariant, tabTrack) >= 4.5f
            )
            // 选中胶囊不是整块亮 primary（暗色 primary 只留给主 CTA）。
            assertTrue(
                "${palette.name}: dark primaryContainer pill must be much darker than primary",
                scheme.primary.luminance() > scheme.primaryContainer.luminance() * 3f
            )
        }
    }

    @Test
    fun sixSchemesFillLeakedMaterialTokensWithPaletteTintedValues() {
        val baselineDarkContainerHighest = rgb(0x36343B)
        val baselineLightContainerHighest = rgb(0xE6E0E9)
        val baselineLightInverseSurface = rgb(0x322F35)
        val baselineLightInversePrimary = rgb(0xD0BCFF)
        val baselineDarkSurfaceDim = rgb(0x141218)
        val baselineDarkSurfaceBright = rgb(0x3B383E)

        for (palette in AppThemePalette.entries) {
            for (dark in listOf(false, true)) {
                val scheme = haiYuColorScheme(palette, isDark = dark)
                val tag = "${palette.name}/${if (dark) "dark" else "light"}"
                assertNotEquals("$tag surfaceContainerHighest leaks baseline", baselineDarkContainerHighest, scheme.surfaceContainerHighest)
                assertNotEquals("$tag surfaceContainerHighest leaks light baseline", baselineLightContainerHighest, scheme.surfaceContainerHighest)
                // 未被覆盖时 surfaceDim/surfaceBright 会取 M3 暗色基线紫灰（#141218/#3B383E）。
                assertNotEquals("$tag surfaceDim leaks baseline", baselineDarkSurfaceDim, scheme.surfaceDim)
                assertNotEquals("$tag surfaceBright leaks baseline", baselineDarkSurfaceBright, scheme.surfaceBright)
                // 未被覆盖时 inverseSurface/inversePrimary 会取 M3 浅色基线紫灰。
                assertNotEquals("$tag inverseSurface leaks baseline", baselineLightInverseSurface, scheme.inverseSurface)
                assertNotEquals("$tag inversePrimary leaks baseline", baselineLightInversePrimary, scheme.inversePrimary)

                assertEquals("$tag surfaceTint should follow primary", scheme.primary, scheme.surfaceTint)
                assertEquals("$tag scrim", Color.Black, scheme.scrim)
                assertTrue(
                    "$tag inversePrimary on inverseSurface",
                    contrast(scheme.inversePrimary, scheme.inverseSurface) >= 4.5f
                )
                assertTrue(
                    "$tag inverseOnSurface on inverseSurface",
                    contrast(scheme.inverseOnSurface, scheme.inverseSurface) >= 7f
                )
                assertTrue("$tag error on errorContainer", contrast(scheme.error, scheme.errorContainer) >= 4.5f)
                assertTrue(
                    "$tag onErrorContainer on errorContainer",
                    contrast(scheme.onErrorContainer, scheme.errorContainer) >= 4.5f
                )
                assertTrue("$tag onError on error", contrast(scheme.onError, scheme.error) >= 4.5f)
            }
        }
    }

    @Test
    fun lightSchemesUseCoastalEditorialTokensAndRemainLight() {
        data class Expected(
            val background: Long,
            val primary: Long,
            val surfaceContainerHigh: Long,
            val outlineVariant: Long,
            val surfaceContainerHighest: Long,
            val surfaceContainerLowest: Long
        )

        val expected = mapOf(
            // v6 Coastal Editorial：暖燕麦纸 + 墨绿 / 冷调雾纸 + 港湾蓝 / 暖砂纸 + 赭陶。
            AppThemePalette.HAIYU_MINT to Expected(0xF4EFE4, 0x0B5D52, 0xE8E1D2, 0xCFC5B4, 0xDED6C5, 0xFFFCF5),
            AppThemePalette.DEEP_OCEAN to Expected(0xEEF2EF, 0x0F4C64, 0xE1E8E4, 0xC4D0CD, 0xD7E0DC, 0xFAFDFB),
            AppThemePalette.SUNSET_AMBER to Expected(0xF5EDDF, 0x8A3D1E, 0xE9DDCC, 0xD3C4B0, 0xDFD2BF, 0xFFFBF4)
        )

        for (palette in AppThemePalette.entries) {
            val scheme = haiYuColorScheme(palette, isDark = false)
            val want = requireNotNull(expected[palette])
            assertFalse("${palette.name}: light scheme must not be detected as dark", scheme.isDarkSurfaceScheme())
            assertEquals("${palette.name} light background", rgb(want.background), scheme.background)
            assertEquals("${palette.name} light primary", rgb(want.primary), scheme.primary)
            assertEquals("${palette.name} light containerHigh", rgb(want.surfaceContainerHigh), scheme.surfaceContainerHigh)
            assertEquals("${palette.name} light outlineVariant", rgb(want.outlineVariant), scheme.outlineVariant)
            // v6：浅色卡片层不再是纯白，而是各自纸感的最亮暖/冷纸色（对比背景约 1.10–1.13:1）。
            assertEquals("${palette.name} light editorial lowest", rgb(want.surfaceContainerLowest), scheme.surfaceContainerLowest)
            assertNotEquals("${palette.name} light lowest must not be pure white", Color.White, scheme.surfaceContainerLowest)
            assertEquals("${palette.name} light highest tinted", rgb(want.surfaceContainerHighest), scheme.surfaceContainerHighest)
            // 浅色选中胶囊用最亮纸色 surfaceContainerLowest（SettingsWorkbenches 的既有实现），
            // 压在 High@72% 轨道上仍能分辨；选中/未选中文字都保持可读。
            val tabTrack = lerp(scheme.background, scheme.surfaceContainerHigh, 0.72f)
            assertTrue(
                "${palette.name}: light soft-tab paper pill on track",
                contrast(scheme.surfaceContainerLowest, tabTrack) >= 1.15f
            )
            assertTrue(
                "${palette.name}: light selected tab text on paper pill",
                contrast(scheme.primary, scheme.surfaceContainerLowest) >= 4.5f
            )
            assertTrue(
                "${palette.name}: light unselected tab text on track",
                contrast(scheme.onSurfaceVariant, tabTrack) >= 4.5f
            )
        }
    }

    @Test
    fun toolboxGridUsesFourColumnsAtNormalFontAndTwoAtLargeFont() {
        assertEquals(1.2f, TOOLBOX_TWO_COLUMN_FONT_SCALE, 0f)
        assertEquals(4, toolboxColumnCount(1.0f))
        assertEquals(4, toolboxColumnCount(1.19f))
        assertEquals(2, toolboxColumnCount(1.2f))
        assertEquals(2, toolboxColumnCount(1.3f))
        assertEquals(2, toolboxColumnCount(2.0f))
    }

    @Test
    fun toolboxGridRowsKeepOrderAndEveryEntryAcrossFontScales() {
        val four = listOf("查空教室", "课程检索", "空课对比", "校区作息")
        assertEquals(listOf(four), toolboxGridRows(four, 1.0f))
        assertEquals(listOf(four.take(2), four.drop(2)), toolboxGridRows(four, 1.3f))
        assertEquals(four, toolboxGridRows(four, 1.3f).flatten())

        val three = listOf("手动加课", "假期调休", "同班分享")
        assertEquals(listOf(three), toolboxGridRows(three, 1.0f))
        assertEquals(listOf(three.take(2), three.drop(2)), toolboxGridRows(three, 1.3f))
        assertEquals(three, toolboxGridRows(three, 1.3f).flatten())

        assertEquals(emptyList<List<String>>(), toolboxGridRows(emptyList<String>(), 1.3f))
    }
}
