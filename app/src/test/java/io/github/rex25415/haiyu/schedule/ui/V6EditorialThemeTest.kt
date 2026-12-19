package io.github.rex25415.haiyu.schedule.ui

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuShapes
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTypography
import io.github.rex25415.haiyu.schedule.ui.theme.coursePaletteFor
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6 Coastal Editorial 主题契约的纯 JVM 回归：
 * - 六套 scheme 的背景 / 重点色 / 纸面卡片 token 落在锁定的海岸编辑色板上；
 * - display/headline 使用 serif，title/body/label 使用 sans，15 个角色字号/行高/字重齐全；
 * - Shapes 为 6 / 10 / 14 / 18 / 26 dp 阶梯；
 * - HaiyuEditorial 的间距、形状、文字样式和六套 scheme 的主要 WCAG 对比角色达标。
 */
class V6EditorialThemeTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private fun rgb(hex: Long): Color = Color(0xFF000000 or hex)

    private fun assertTextRole(
        tag: String,
        style: TextStyle,
        family: FontFamily,
        size: Float,
        lineHeight: Float,
        weight: FontWeight
    ) {
        assertEquals("$tag fontFamily", family, style.fontFamily)
        assertEquals("$tag fontSize", size.sp, style.fontSize)
        assertEquals("$tag lineHeight", lineHeight.sp, style.lineHeight)
        assertEquals("$tag fontWeight", weight, style.fontWeight)
    }

    private fun assertCornerShape(tag: String, shape: Shape, radius: Dp) {
        val rounded = shape as RoundedCornerShape
        val expected = CornerSize(radius)
        assertEquals("$tag topStart", expected, rounded.topStart)
        assertEquals("$tag topEnd", expected, rounded.topEnd)
        assertEquals("$tag bottomEnd", expected, rounded.bottomEnd)
        assertEquals("$tag bottomStart", expected, rounded.bottomStart)
    }

    @Test
    fun sixSchemesUseLockedCoastalEditorialAnchors() {
        data class Anchor(val background: Long, val primary: Long, val lowest: Long)

        val anchors = mapOf(
            (AppThemePalette.HAIYU_MINT to false) to Anchor(0xF4EFE4, 0x0B5D52, 0xFFFCF5),
            (AppThemePalette.HAIYU_MINT to true) to Anchor(0x0B1714, 0x8AD5BE, 0x172A24),
            (AppThemePalette.DEEP_OCEAN to false) to Anchor(0xEEF2EF, 0x0F4C64, 0xFAFDFB),
            (AppThemePalette.DEEP_OCEAN to true) to Anchor(0x0B1319, 0x8FD2E6, 0x192832),
            (AppThemePalette.SUNSET_AMBER to false) to Anchor(0xF5EDDF, 0x8A3D1E, 0xFFFBF4),
            (AppThemePalette.SUNSET_AMBER to true) to Anchor(0x18110D, 0xF4B383, 0x2D221A)
        )

        for (palette in AppThemePalette.entries) {
            for (dark in listOf(false, true)) {
                val scheme = haiYuColorScheme(palette, isDark = dark)
                val want = requireNotNull(anchors[palette to dark]) { "missing anchor for $palette/$dark" }
                val tag = "${palette.name}/${if (dark) "dark" else "light"}"
                assertEquals("$tag background", rgb(want.background), scheme.background)
                assertEquals("$tag surface follows background", scheme.background, scheme.surface)
                assertEquals("$tag primary", rgb(want.primary), scheme.primary)
                assertEquals("$tag surfaceTint follows primary", scheme.primary, scheme.surfaceTint)
                assertEquals("$tag editorial card layer", rgb(want.lowest), scheme.surfaceContainerLowest)
                assertEquals("$tag scrim black", Color.Black, scheme.scrim)
                // 新方向：告别纯白底 / 纯白卡片，也告别纯黑底。
                assertNotEquals("$tag background must not be pure white", Color.White, scheme.background)
                assertNotEquals("$tag card must not be pure white", Color.White, scheme.surfaceContainerLowest)
                assertNotEquals("$tag background must not be pure black", Color.Black, scheme.background)
            }
        }
    }

    @Test
    fun displayAndHeadlineRolesUseSerifWithEditorialRamp() {
        val serif = FontFamily.Serif
        val normal = FontWeight.Normal
        assertTextRole("displayLarge", HaiyuTypography.displayLarge, serif, 44f, 48f, normal)
        assertTextRole("displayMedium", HaiyuTypography.displayMedium, serif, 36f, 40f, normal)
        assertTextRole("displaySmall", HaiyuTypography.displaySmall, serif, 28f, 34f, normal)
        assertTextRole("headlineLarge", HaiyuTypography.headlineLarge, serif, 28f, 34f, normal)
        assertTextRole("headlineMedium", HaiyuTypography.headlineMedium, serif, 24f, 30f, normal)
        assertTextRole("headlineSmall", HaiyuTypography.headlineSmall, serif, 22f, 28f, normal)
        assertEquals("displayLarge letterSpacing", (-0.8).sp, HaiyuTypography.displayLarge.letterSpacing)
    }

    @Test
    fun titleBodyAndLabelRolesUseSansWithEditorialRamp() {
        val sans = FontFamily.SansSerif
        assertTextRole("titleLarge", HaiyuTypography.titleLarge, sans, 18f, 24f, FontWeight.SemiBold)
        assertTextRole("titleMedium", HaiyuTypography.titleMedium, sans, 16f, 22f, FontWeight.SemiBold)
        assertTextRole("titleSmall", HaiyuTypography.titleSmall, sans, 14f, 20f, FontWeight.SemiBold)
        assertTextRole("bodyLarge", HaiyuTypography.bodyLarge, sans, 15f, 22f, FontWeight.Normal)
        assertTextRole("bodyMedium", HaiyuTypography.bodyMedium, sans, 14f, 20f, FontWeight.Normal)
        assertTextRole("bodySmall", HaiyuTypography.bodySmall, sans, 12f, 17f, FontWeight.Normal)
        assertTextRole("labelLarge", HaiyuTypography.labelLarge, sans, 13f, 18f, FontWeight.Medium)
        assertTextRole("labelMedium", HaiyuTypography.labelMedium, sans, 12f, 16f, FontWeight.Medium)
        assertTextRole("labelSmall", HaiyuTypography.labelSmall, sans, 10.5f, 14f, FontWeight.Medium)
    }

    @Test
    fun shapesFollowQuietEditorialCornerLadder() {
        assertCornerShape("extraSmall", HaiyuShapes.extraSmall, 6.dp)
        assertCornerShape("small", HaiyuShapes.small, 10.dp)
        assertCornerShape("medium", HaiyuShapes.medium, 14.dp)
        assertCornerShape("large", HaiyuShapes.large, 18.dp)
        assertCornerShape("extraLarge", HaiyuShapes.extraLarge, 26.dp)
    }

    @Test
    fun editorialTokenObjectExposesStableSpacingAndTextStyles() {
        assertEquals(20.dp, HaiyuEditorial.PageHorizontal)
        assertEquals(6.dp, HaiyuEditorial.PageTop)
        assertEquals(20.dp, HaiyuEditorial.SectionGap)
        assertEquals(18.dp, HaiyuEditorial.CardRadius)
        assertEquals(10.dp, HaiyuEditorial.SmallRadius)
        assertEquals(999.dp, HaiyuEditorial.PillRadius)
        assertEquals(1.dp, HaiyuEditorial.Hairline)
        assertEquals(18.dp, HaiyuEditorial.CardPadding)

        val overline = HaiyuEditorial.Overline
        assertEquals(FontFamily.SansSerif, overline.fontFamily)
        assertEquals(10.5f.sp, overline.fontSize)
        assertEquals(FontWeight.SemiBold, overline.fontWeight)
        assertEquals(1.5f.sp, overline.letterSpacing)
        assertEquals(14f.sp, overline.lineHeight)

        val wordmark = HaiyuEditorial.Wordmark
        assertEquals(FontFamily.SansSerif, wordmark.fontFamily)
        assertEquals(11.5f.sp, wordmark.fontSize)
        assertEquals(FontWeight.SemiBold, wordmark.fontWeight)
        assertEquals(2.2f.sp, wordmark.letterSpacing)
        assertEquals(15f.sp, wordmark.lineHeight)

        assertTextRole("DisplayNumber", HaiyuEditorial.DisplayNumber, FontFamily.Serif, 46f, 50f, FontWeight.Normal)
        assertEquals("DisplayNumber letterSpacing", (-0.8).sp, HaiyuEditorial.DisplayNumber.letterSpacing)

        val sectionTitle = HaiyuEditorial.SectionTitle
        assertEquals(FontFamily.Serif, sectionTitle.fontFamily)
        assertEquals(21f.sp, sectionTitle.fontSize)
        assertEquals(27f.sp, sectionTitle.lineHeight)
        assertTrue(
            "SectionTitle serif weight should be a display weight",
            sectionTitle.fontWeight == FontWeight.SemiBold || sectionTitle.fontWeight == FontWeight.Medium
        )

        assertEquals(FontFamily.SansSerif, HaiyuEditorial.CardTitle.fontFamily)
        assertEquals(16f.sp, HaiyuEditorial.CardTitle.fontSize)
        assertEquals(22f.sp, HaiyuEditorial.CardTitle.lineHeight)
        assertEquals(FontWeight.SemiBold, HaiyuEditorial.CardTitle.fontWeight)

        assertEquals(FontFamily.SansSerif, HaiyuEditorial.Meta.fontFamily)
        assertEquals(11.5f.sp, HaiyuEditorial.Meta.fontSize)
        assertEquals(16f.sp, HaiyuEditorial.Meta.lineHeight)
        assertEquals(FontWeight.Medium, HaiyuEditorial.Meta.fontWeight)
    }

    @Test
    fun sixSchemesMeetEditorialContrastRoles() {
        for (palette in AppThemePalette.entries) {
            for (dark in listOf(false, true)) {
                val scheme = haiYuColorScheme(palette, isDark = dark)
                val tag = "${palette.name}/${if (dark) "dark" else "light"}"
                assertTrue("$tag primary onPrimary", contrast(scheme.primary, scheme.onPrimary) >= 4.5f)
                assertTrue("$tag onSurface on background", contrast(scheme.onSurface, scheme.background) >= 7f)
                assertTrue(
                    "$tag onSurface on editorial card",
                    contrast(scheme.onSurface, scheme.surfaceContainerLowest) >= 7f
                )
                assertTrue("$tag onSurfaceVariant on background", contrast(scheme.onSurfaceVariant, scheme.background) >= 4.5f)
                assertTrue(
                    "$tag onSurfaceVariant on editorial card",
                    contrast(scheme.onSurfaceVariant, scheme.surfaceContainerLowest) >= 4.5f
                )
                assertTrue(
                    "$tag onPrimaryContainer on primaryContainer",
                    contrast(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f
                )
                assertTrue(
                    "$tag primary as accent text on editorial card",
                    contrast(scheme.primary, scheme.surfaceContainerLowest) >= 4.5f
                )
                assertTrue("$tag secondary onSecondary", contrast(scheme.secondary, scheme.onSecondary) >= 4.5f)
                assertTrue("$tag tertiary onTertiary", contrast(scheme.tertiary, scheme.onTertiary) >= 4.5f)
                assertTrue("$tag onError on error", contrast(scheme.onError, scheme.error) >= 4.5f)
                assertTrue(
                    "$tag onErrorContainer on errorContainer",
                    contrast(scheme.onErrorContainer, scheme.errorContainer) >= 4.5f
                )
                assertTrue("$tag error on errorContainer", contrast(scheme.error, scheme.errorContainer) >= 4.5f)
                assertTrue("$tag outline on background", contrast(scheme.outline, scheme.background) >= 3f)
            }
        }
    }

    @Test
    fun twelveCoursePalettesStayEditorialAndMeetContrast() {
        val lightContainers = mutableSetOf<Color>()
        val lightAccents = mutableSetOf<Color>()
        val lightInks = mutableSetOf<Color>()
        val darkContainers = mutableSetOf<Color>()
        val darkAccents = mutableSetOf<Color>()
        val darkPapers = mutableSetOf<Color>()
        val darkBadgeInk = rgb(0x0A1614)

        for (index in 0 until 12) {
            val light = coursePaletteFor(index, isDark = false)
            val lightTag = "light course $index"
            assertTrue(
                "$lightTag onContainer on container = ${contrast(light.onContainer, light.container)}",
                contrast(light.onContainer, light.container) >= 7f
            )
            // accent 同时用于左侧细条和日视图时间/标签文字，必须达到正文 4.5:1。
            assertTrue(
                "$lightTag accent on container = ${contrast(light.accent, light.container)}",
                contrast(light.accent, light.container) >= 4.5f
            )
            // 浅色错峰/上课中 badge 用白字压 accent 底。
            assertTrue(
                "$lightTag white badge text on accent = ${contrast(Color.White, light.accent)}",
                contrast(Color.White, light.accent) >= 4.5f
            )
            assertTrue("$lightTag container stays paper-light", light.container.luminance() >= 0.70f)
            assertTrue("$lightTag accent stays deep", light.accent.luminance() <= 0.16f)
            assertTrue("$lightTag onContainer is deep ink", light.onContainer.luminance() <= 0.05f)
            assertTrue("$lightTag container is unique", lightContainers.add(light.container))
            assertTrue("$lightTag accent is unique", lightAccents.add(light.accent))
            assertTrue("$lightTag onContainer is unique", lightInks.add(light.onContainer))

            val dark = coursePaletteFor(index, isDark = true)
            val darkTag = "dark course $index"
            assertTrue(
                "$darkTag onContainer on container = ${contrast(dark.onContainer, dark.container)}",
                contrast(dark.onContainer, dark.container) >= 7f
            )
            assertTrue(
                "$darkTag accent on container = ${contrast(dark.accent, dark.container)}",
                contrast(dark.accent, dark.container) >= 4.5f
            )
            // 暗色 badge 用深墨字压 accent 底（见 ScheduleWeekGrid / ScheduleViewComponents）。
            assertTrue(
                "$darkTag deep badge text on accent = ${contrast(dark.accent, darkBadgeInk)}",
                contrast(dark.accent, darkBadgeInk) >= 4.5f
            )
            assertTrue("$darkTag container stays deep", dark.container.luminance() <= 0.05f)
            assertTrue(
                "$darkTag accent is bright but soft",
                dark.accent.luminance() in 0.35f..0.60f
            )
            assertTrue("$darkTag onContainer is light paper", dark.onContainer.luminance() >= 0.75f)
            assertTrue("$darkTag container is unique", darkContainers.add(dark.container))
            assertTrue("$darkTag accent is unique", darkAccents.add(dark.accent))
            assertTrue("$darkTag onContainer is unique", darkPapers.add(dark.onContainer))
        }

        assertEquals(12, lightContainers.size)
        assertEquals(12, lightAccents.size)
        assertEquals(12, lightInks.size)
        assertEquals(12, darkContainers.size)
        assertEquals(12, darkAccents.size)
        assertEquals(12, darkPapers.size)
        assertEquals("course palette wraps around for light", coursePaletteFor(0, false), coursePaletteFor(12, false))
        assertEquals("course palette wraps around for dark", coursePaletteFor(0, true), coursePaletteFor(24, true))
    }
}
