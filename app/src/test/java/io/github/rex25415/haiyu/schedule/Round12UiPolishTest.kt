package io.github.rex25415.haiyu.schedule

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_BREAK_LABEL_ALPHA
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_BREAK_LABEL_FONT_SIZE_SP
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_BREAK_LABEL_LINE_HEIGHT_SP
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_TIME_END_ALPHA
import io.github.rex25415.haiyu.schedule.ui.components.shouldShowWeekGridEndTime
import io.github.rex25415.haiyu.schedule.ui.components.weekGridTimeRailSpec
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 12 UI 精修的行为/契约测试（纯 JVM，无 Compose UI 测试环境）：
 * - 真实调用生产代码里抽出的纯函数、颜色 token 与对比度合成；
 * - 纯视觉、无运行时可断言的部分用“源码语义 tripwire”辅助锁定（下方逐项注明），
 *   真机 1.0×/1.3× 浅/深视觉验收仍由 Lead 复拍。
 */
class Round12UiPolishTest {

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private fun hex(value: Long): Color = Color(0xFF000000 or value)

    private fun blend(fg: Color, bg: Color, alpha: Float): Color = Color(
        red = fg.red * alpha + bg.red * (1f - alpha),
        green = fg.green * alpha + bg.green * (1f - alpha),
        blue = fg.blue * alpha + bg.blue * (1f - alpha),
        alpha = 1f
    )

    /**
     * 源码语义 tripwire（辅助，不替代行为/真机验收）：Compose 视觉未接 UI 测试环境，
     * 用生产源码中真实存在的调用结构锁定“已删除/已替换”的回归。兼容 Gradle 测试进程
     * 从 app/ 或仓库根目录启动两种工作目录。
     */
    private fun sourceFile(relativeToUi: String): String {
        val rel = "app/src/main/java/io/github/rex25415/haiyu/schedule/ui/$relativeToUi"
        val candidates = listOf(File(rel), File("src/main/java/io/github/rex25415/haiyu/schedule/ui/$relativeToUi"), File("../$rel"))
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate source $relativeToUi from ${File(".").absolutePath}")
        return file.readText()
    }

    // ---- #1 周网格时间栏可读性（ScheduleWeekGrid.kt） ----

    @Test
    fun weekGridTimeRail_nonTight_raisesFontAndEndTimeAlpha() {
        val spec = weekGridTimeRailSpec(isTightRow = false)
        assertEquals(9.5f, spec.timeFontSizeSp)
        assertEquals(11.5f, spec.timeLineHeightSp)
        assertEquals(0.90f, spec.endTimeAlpha)
        assertEquals(WEEK_GRID_TIME_END_ALPHA, spec.endTimeAlpha)
        assertEquals(9.5f, WEEK_GRID_BREAK_LABEL_FONT_SIZE_SP)
        assertEquals(10.5f, WEEK_GRID_BREAK_LABEL_LINE_HEIGHT_SP)
        assertEquals(0.85f, WEEK_GRID_BREAK_LABEL_ALPHA)
    }

    @Test
    fun weekGridTimeRail_tight_keepsLargerFontAndAlpha() {
        val spec = weekGridTimeRailSpec(isTightRow = true)
        assertEquals(9f, spec.timeFontSizeSp)
        assertEquals(10.5f, spec.timeLineHeightSp)
        assertEquals(0.90f, spec.endTimeAlpha)
    }

    @Test
    fun weekGridTimeRail_endTimeAlphaPassesAaContrastOnMintLightPaper() {
        // Theme.kt Mint Light: background #F4EFE4, onSurfaceVariant #4B5A55.
        val paper = hex(0xF4EFE4)
        val onSurfaceVariant = hex(0x4B5A55)
        val blended = blend(onSurfaceVariant, paper, WEEK_GRID_TIME_END_ALPHA)
        val ratio = contrast(blended, paper)
        assertTrue("end time on paper ratio=$ratio", ratio >= 4.5f)
        // Old alpha 0.62 must stay below 4.5 (regression guard for the fix).
        val old = blend(onSurfaceVariant, paper, 0.62f)
        assertTrue("old alpha 0.62 unexpectedly passed", contrast(old, paper) < 4.5f)
    }

    @Test
    fun weekGridTimeRail_breakLabelPassesAaContrastOnPaperAndBreakBand() {
        // Theme.kt Mint Light: primary #0B5D52; break band is surfaceContainerLow over paper (approx #F2ECE0).
        val primary = hex(0x0B5D52)
        val paper = hex(0xF4EFE4)
        val breakBand = hex(0xF2ECE0)
        val onPaper = contrast(blend(primary, paper, WEEK_GRID_BREAK_LABEL_ALPHA), paper)
        val onBand = contrast(blend(primary, breakBand, WEEK_GRID_BREAK_LABEL_ALPHA), breakBand)
        assertTrue("午/晚 on paper ratio=$onPaper", onPaper >= 4.5f)
        assertTrue("午/晚 on break band ratio=$onBand", onBand >= 4.5f)
        // Dark Mint: onSurfaceVariant #B9C7BE over #0B1714 remains readable at the new alpha.
        val darkRatio = contrast(blend(hex(0xB9C7BE), hex(0x0B1714), WEEK_GRID_TIME_END_ALPHA), hex(0x0B1714))
        assertTrue("dark end time ratio=$darkRatio", darkRatio >= 4.5f)
    }

    @Test
    fun weekGridTimeRail_showEndTimeGuardScalesForTightRows() {
        // Non-tight rows keep the original 37dp gate.
        assertFalse(shouldShowWeekGridEndTime(36.9f, isTightRow = false, fontScale = 1f))
        assertTrue(shouldShowWeekGridEndTime(37f, isTightRow = false, fontScale = 1f))
        assertTrue(shouldShowWeekGridEndTime(60f, isTightRow = false, fontScale = 1.15f))

        // Tight rows: 37dp at 1.0x, rising with local fontScale to avoid 3-line overflow.
        assertTrue(shouldShowWeekGridEndTime(37f, isTightRow = true, fontScale = 1f))
        assertFalse(shouldShowWeekGridEndTime(36.5f, isTightRow = true, fontScale = 1f))
        assertFalse(shouldShowWeekGridEndTime(42f, isTightRow = true, fontScale = 1.15f))
        assertTrue(shouldShowWeekGridEndTime(43f, isTightRow = true, fontScale = 1.15f))
    }

    // ---- #4 移除 GPA 封面潮汐水印（AcademicGradesPane.kt；视觉/源码 tripwire） ----

    @Test
    fun gpaCover_noLongerDrawsTideWatermarkOverStats_tripwire() {
        val src = sourceFile("components/AcademicGradesPane.kt")
        val heroStart = src.indexOf("val heroStart = if (isDark)")
        val heroEnd = src.indexOf("if (grades.isEmpty())", heroStart)
        assertTrue("GPA hero block not found", heroStart >= 0 && heroEnd > heroStart)
        val hero = src.substring(heroStart, heroEnd)
        assertFalse("GPA data cover must not draw HaiyuTideMark over stats", hero.contains("HaiyuTideMark"))
        assertTrue("gradient cover must be retained", hero.contains("Brush.horizontalGradient(listOf(heroStart, heroEnd))"))
        assertTrue("three KPI columns must be retained", hero.contains("StatSmallColumn(") && hero.contains("\"门数\""))
        // Tide mark stays available for non-data empty states elsewhere in the file.
        assertTrue("tide mark should remain on empty states", src.contains("HaiyuTideMark("))
    }
}
