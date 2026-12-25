package io.github.rex25415.haiyu.schedule

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.ui.components.DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP
import io.github.rex25415.haiyu.schedule.ui.components.GRADE_FILTER_CHIP_MIN_TOUCH_DP
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_EXAM_BADGE_LABEL
import io.github.rex25415.haiyu.schedule.ui.components.gradeNatureChipColors
import io.github.rex25415.haiyu.schedule.ui.components.shouldShowTodayTomorrowPreview
import io.github.rex25415.haiyu.schedule.ui.components.weekGridExamBadgeParts
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_BREAK_LABEL_ALPHA
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_BREAK_LABEL_FONT_SIZE_SP
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_BREAK_LABEL_LINE_HEIGHT_SP
import io.github.rex25415.haiyu.schedule.ui.components.WEEK_GRID_TIME_END_ALPHA
import io.github.rex25415.haiyu.schedule.ui.components.shouldShowWeekGridEndTime
import io.github.rex25415.haiyu.schedule.ui.components.weekGridTimeRailSpec
import io.github.rex25415.haiyu.schedule.ui.screens.HERO_COLLAPSE_TOUCH_TARGET_DP
import io.github.rex25415.haiyu.schedule.ui.screens.HERO_COLLAPSE_VISUAL_DIAMETER_DP
import io.github.rex25415.haiyu.schedule.ui.screens.SETTINGS_UNDO_ACTION
import io.github.rex25415.haiyu.schedule.ui.screens.SETTINGS_UNDO_BODY
import io.github.rex25415.haiyu.schedule.ui.screens.SETTINGS_UNDO_TITLE
import io.github.rex25415.haiyu.schedule.ui.screens.appearanceBackupAboutSummary
import io.github.rex25415.haiyu.schedule.ui.screens.backupDirectorySubtitle
import io.github.rex25415.haiyu.schedule.ui.screens.shouldRenderSettingsDirectorySummary
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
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

    // ---- #7 Hero 折叠键 48dp 命中（ScheduleHomeHero.kt；触控无可运行断言，用常量+源码 tripwire） ----

    @Test
    fun heroCollapseButton_outerHitBoxIs48dpAndVisualCircleStays24dp_tripwire() {
        assertEquals(48, HERO_COLLAPSE_TOUCH_TARGET_DP)
        assertEquals(24, HERO_COLLAPSE_VISUAL_DIAMETER_DP)
        val src = sourceFile("screens/ScheduleHomeHero.kt")
        val start = src.indexOf("private fun HeroCollapseButton(")
        assertTrue("HeroCollapseButton not found", start >= 0)
        val block = src.substring(start)
        assertTrue(block.contains(".size(HERO_COLLAPSE_TOUCH_TARGET_DP.dp)"))
        assertTrue(block.contains(".size(HERO_COLLAPSE_VISUAL_DIAMETER_DP.dp)"))
        assertFalse("old 36/40dp outer box must be gone", block.contains("if (collapsed) 36.dp else 40.dp"))
        // Semantics and callbacks stay intact for TalkBack and existing callers.
        assertTrue(block.contains("role = Role.Button"))
        assertTrue(block.contains("onClickLabel = label"))
        assertTrue(block.contains("contentDescription = label"))
        assertTrue(block.contains("Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess"))
    }

    // ---- #3 成绩性质筛选 chip 软选中 + 48dp 命中（AcademicGradesPane.kt） ----

    @Test
    fun gradeNatureChipColors_selectedUsesPrimaryContainerNotSolidPrimaryOnAllSchemes() {
        assertEquals(48, GRADE_FILTER_CHIP_MIN_TOUCH_DP)
        for (palette in AppThemePalette.values()) {
            for (dark in listOf(false, true)) {
                val scheme = haiYuColorScheme(palette, dark)
                val tag = "$palette/dark=$dark"
                val selected = gradeNatureChipColors(selected = true, scheme = scheme)
                assertEquals(tag, scheme.primaryContainer, selected.container)
                assertEquals(tag, scheme.onPrimaryContainer, selected.content)
                assertEquals(tag, scheme.onPrimaryContainer, selected.checkTint)
                assertEquals(tag, scheme.primary.copy(alpha = 0.40f), selected.border)
                assertTrue("$tag selected must not fall back to solid primary", selected.container != scheme.primary)
                assertTrue(
                    "$tag selected content contrast=${contrast(selected.content, selected.container)}",
                    contrast(selected.content, selected.container) >= 4.5f
                )

                val normal = gradeNatureChipColors(selected = false, scheme = scheme)
                assertEquals(tag, scheme.surfaceContainerLowest, normal.container)
                assertEquals(tag, scheme.onSurfaceVariant, normal.content)
                assertEquals(tag, scheme.outlineVariant.copy(alpha = 0.75f), normal.border)
                assertTrue(
                    "$tag unselected content contrast=${contrast(normal.content, normal.container)}",
                    contrast(normal.content, normal.container) >= 4.5f
                )
                assertTrue("$tag selected state needs a hairline border", selected.border.alpha > 0f)
            }
        }
    }

    @Test
    fun gradeNatureChips_sourceUsesSoftStyleAnd48dpTouch_tripwire() {
        val src = sourceFile("components/AcademicGradesPane.kt")
        val start = src.indexOf("// 性质筛选自适应换行")
        val end = src.indexOf("if (showSearchField || searchQuery.isNotBlank())", start)
        assertTrue("chip FlowRow block not found", start >= 0 && end > start)
        val block = src.substring(start, end)
        assertTrue(block.contains("gradeNatureChipColors("))
        assertTrue(block.contains("heightIn(min = GRADE_FILTER_CHIP_MIN_TOUCH_DP.dp)"))
        assertTrue(block.contains("widthIn(min = GRADE_FILTER_CHIP_MIN_TOUCH_DP.dp)"))
        assertTrue(block.contains("horizontalArrangement = Arrangement.spacedBy(6.dp)"))
        assertTrue(block.contains("Icons.Rounded.Check"))
        assertFalse("old solid-primary selected fill must be removed", block.contains("if (sel) MaterialTheme.colorScheme.primary else"))
        assertFalse("old 40dp touch height must be removed", block.contains("heightIn(min = 40.dp)"))
    }

    // ---- Lead 新发现：1.3× 周网格考试徽标硬裁（ScheduleWeekGrid.kt） ----

    @Test
    fun examBadgeParts_keepLabelAndFullStartTimeAsAtomicTokens() {
        assertEquals("考试", WEEK_GRID_EXAM_BADGE_LABEL)
        for (time in listOf("10:10", "08:05", "00:00", "23:59")) {
            val parts = weekGridExamBadgeParts(time)
            assertEquals(listOf("考试", time), parts)
            assertEquals("full HH:mm token must stay intact", 5, parts[1].length)
        }
    }

    @Test
    fun examBadge_usesFlowRowPartsWithEllipsisFallback_tripwire() {
        val src = sourceFile("components/ScheduleWeekGrid.kt")
        val helperStart = src.indexOf("private fun WeekGridExamBadge(")
        assertTrue("WeekGridExamBadge helper not found", helperStart >= 0)
        val helperEnd = src.indexOf("@Composable", helperStart)
        val helper = src.substring(helperStart, if (helperEnd > helperStart) helperEnd else src.length)
        assertTrue("badge must use FlowRow so 考试 / 10:10 can wrap", helper.contains("FlowRow("))
        assertTrue(
            "badge must render parts from weekGridExamBadgeParts",
            helper.contains("weekGridExamBadgeParts(startTime).forEach") ||
                (helper.contains("val parts = weekGridExamBadgeParts(startTime)") && helper.contains("parts.first()") && helper.contains("parts.drop(1).forEach"))
        )
        assertTrue("every badge part must carry an ellipsis fallback", helper.contains("overflow = TextOverflow.Ellipsis"))
        assertFalse("must not hard-clip with no overflow", helper.contains("maxLines = 1,\n                    softWrap = false,\n                    modifier"))

        val oldConcatenated = "text = \"考试 \${exBlock.startTime}\""
        assertFalse("old concatenated hard-clipped badge must be gone", src.contains(oldConcatenated))
        assertTrue(
            "exam block must call the shared badge helper",
            src.contains("WeekGridExamBadge(") &&
                src.contains("startTime = exBlock.startTime,") &&
                src.contains("accent = examAccent")
        )
    }

    // ---- #5 设置展开去重 + 撤销条中性化（SettingsCategoryParts.kt） ----

    @Test
    fun settingsDirectorySummary_onlyRenderedWhenCollapsed() {
        assertTrue(shouldRenderSettingsDirectorySummary(expanded = false))
        assertFalse(shouldRenderSettingsDirectorySummary(expanded = true))
        assertEquals("可撤销上次批量覆盖", SETTINGS_UNDO_TITLE)
        assertEquals("上次批量操作前的快照仍可恢复", SETTINGS_UNDO_BODY)
        assertEquals("去撤销", SETTINGS_UNDO_ACTION)
    }

    @Test
    fun settingsUndoStrip_isNeutralAndDropsCounts_tripwire() {
        val src = sourceFile("screens/SettingsCategoryParts.kt")
        val rowStart = src.indexOf("internal fun SettingsCategoryDirectoryRow(")
        val rowEnd = src.indexOf("internal fun SettingsResponsiveButtonRow", rowStart)
        assertTrue(rowStart >= 0 && rowEnd > rowStart)
        val row = src.substring(rowStart, rowEnd)
        assertTrue(row.contains("if (shouldRenderSettingsDirectorySummary(expanded))"))
        assertTrue(row.contains("settingsSummaryForDisplay(summary)"))

        val undoStart = src.indexOf("if (!safetySnapshotSummary.isNullOrBlank()) {")
        val undoEnd = src.indexOf("internal fun WorkbenchDirectoryRow", undoStart)
        assertTrue("undo strip block not found", undoStart >= 0 && undoEnd > undoStart)
        val undo = src.substring(undoStart, undoEnd)
        assertFalse("peach tertiaryContainer surface must be gone", undo.contains("tertiaryContainer"))
        assertTrue("must use neutral paper surface", undo.contains("surfaceContainerLow"))
        assertTrue("must use hairline outlineVariant border", undo.contains("outlineVariant"))
        assertTrue("click target must be at least 48dp", undo.contains("heightIn(min = 48.dp)"))
        assertTrue(undo.contains("SETTINGS_UNDO_TITLE") && undo.contains("SETTINGS_UNDO_BODY") && undo.contains("SETTINGS_UNDO_ACTION"))
        assertFalse("counts must not be repeated inside the settings undo strip", undo.contains("text = safetySnapshotSummary"))
        assertTrue(undo.contains("role = Role.Button"))
        assertTrue(undo.contains("onClickLabel = \"去撤销上次批量覆盖\""))
    }

    // ---- #2 日视图今天预告提前露出 + 加课降级（ScheduleViewComponents.kt） ----

    @Test
    fun todayTomorrowPreview_showsForTodayWithTomorrowClassesOnly() {
        assertTrue(shouldShowTodayTomorrowPreview(isViewingToday = true, tomorrowCourseCount = 1))
        assertTrue(shouldShowTodayTomorrowPreview(isViewingToday = true, tomorrowCourseCount = 3))
        assertFalse("no tomorrow classes -> no preview", shouldShowTodayTomorrowPreview(true, 0))
        assertFalse("other days/cross-week -> no preview", shouldShowTodayTomorrowPreview(false, 2))
        assertFalse(shouldShowTodayTomorrowPreview(false, 0))
        assertFalse(shouldShowTodayTomorrowPreview(true, -1))
        assertEquals(48, DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP)
    }

    @Test
    fun dayViewTail_previewBeforeQuietTextQuickAdd_tripwire() {
        val src = sourceFile("components/ScheduleViewComponents.kt")
        assertTrue(src.contains("shouldShowTodayTomorrowPreview("))
        assertFalse("old all-classes-finished gate must be gone", src.contains("val allTodayClassesFinished"))
        val previewKey = src.indexOf("key = \"tomorrow_preview_done\"")
        val addKey = src.indexOf("item(key = \"day_quick_add_btn\")")
        assertTrue("preview item must exist", previewKey > 0)
        assertTrue("quick add item must follow tomorrow preview", addKey > previewKey)
        val block = src.substring(addKey)
        assertTrue("quick add must be a quiet TextButton", block.contains("TextButton("))
        assertFalse("outlined primary-like button must be gone", block.contains("ButtonDefaults.outlinedButtonColors"))
        assertTrue(block.contains("heightIn(min = DAY_VIEW_QUICK_ADD_MIN_TOUCH_DP.dp)"))
        assertTrue("dynamic weekday copy must be preserved", block.contains("加一节临时课") && block.contains("dayOfWeekLabel(selectedDay)"))
        assertTrue(block.contains("onQuickAddCourse(selectedDay)"))
    }

    // ---- Critic B UI-B2：展开 05 后备份目录行仍显示自动快照份数 ----

    @Test
    fun backupDirectorySubtitle_leadsWithSnapshotCountAndClampsNegative() {
        val withCount = backupDirectorySubtitle(8)
        assertEquals("8 份自动快照 · 4 款小组件 · .ics 日历 · 全量备份", withCount)
        assertTrue("count must lead so 1.3x wrapping cannot drop it", withCount.startsWith("8 份自动快照 · "))
        assertTrue(withCount.contains("4 款小组件"))
        assertTrue(withCount.contains(".ics 日历"))
        assertTrue(withCount.contains("全量备份"))

        val zero = backupDirectorySubtitle(0)
        assertTrue("zero snapshots must stay explicit", zero.startsWith("0 份自动快照 · "))
        assertFalse("zero count must not render a negative sign", zero.contains("-"))
        assertEquals("negative counts clamp to zero", zero, backupDirectorySubtitle(-3))
        assertTrue("multi-digit counts keep the full token at the front", backupDirectorySubtitle(123).startsWith("123 份自动快照 · "))

        // Folded summary is untouched and still leads with the same count wording.
        assertTrue(appearanceBackupAboutSummary(AppSettings(), 8).startsWith("8 份自动快照 · "))
        assertTrue(appearanceBackupAboutSummary(AppSettings(), 0).startsWith("0 份自动快照 · "))
    }

    @Test
    fun settingsExpandedBackupRow_receivesAutoBackupCount_tripwire() {
        val parts = sourceFile("screens/SettingsCategoryParts.kt")
        val screen = sourceFile("screens/SettingsScreen.kt")

        val fnStart = parts.indexOf("internal fun AppearanceBackupAboutCategoryBody(")
        val fnBody = parts.indexOf(") {", fnStart)
        assertTrue("AppearanceBackupAboutCategoryBody not found", fnStart >= 0 && fnBody > fnStart)
        val signature = parts.substring(fnStart, fnBody)
        assertTrue("signature must accept autoBackupCount with default", signature.contains("autoBackupCount: Int = 0"))

        val rowStart = parts.indexOf("title = \"桌面小组件与数据备份\"", fnStart)
        val rowEnd = parts.indexOf("SettingsSwitchRowRule()", rowStart)
        assertTrue("backup directory row not found", rowStart > 0 && rowEnd > rowStart)
        val backupRow = parts.substring(rowStart, rowEnd)
        assertTrue(backupRow.contains("subtitle = backupDirectorySubtitle(autoBackupCount)"))
        assertFalse(backupRow.contains("subtitle = \"4 款桌面小组件 · .ics 日历 · 全量备份\""))

        val callStart = screen.indexOf("AppearanceBackupAboutCategoryBody(")
        val callArgEnd = screen.indexOf("onOpenAppearance = { showAppearanceSheet = true }", callStart)
        assertTrue("SettingsScreen call not found", callStart >= 0 && callArgEnd > callStart)
        val call = screen.substring(callStart, callArgEnd)
        assertTrue("SettingsScreen must forward existing autoBackupCount", call.contains("autoBackupCount = autoBackupCount"))
        assertTrue(call.contains("safetySnapshotSummary = safetySnapshotSummary"))

        // Directory row allows two subtitle lines; count is led first so even tighter widths never lose it.
        val rowFnStart = parts.indexOf("internal fun WorkbenchDirectoryRow(")
        val rowFn = parts.substring(rowFnStart, parts.indexOf("internal fun ", rowFnStart + 10).let { if (it > rowFnStart) it else parts.length })
        assertTrue(rowFn.contains("maxLines = 2"))
        assertTrue(shouldRenderSettingsDirectorySummary(expanded = false))
        assertFalse(shouldRenderSettingsDirectorySummary(expanded = true))
    }
}
