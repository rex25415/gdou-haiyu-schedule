package io.github.rex25415.haiyu.schedule

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.ui.components.SHARE_DIALOG_STACK_FONT_SCALE
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.components.filterCoursesForSearch
import io.github.rex25415.haiyu.schedule.ui.screens.examCountdownBadgeColors
import io.github.rex25415.haiyu.schedule.ui.screens.formatHeroDisplayTime
import io.github.rex25415.haiyu.schedule.ui.screens.scheduleHeaderWordmark
import io.github.rex25415.haiyu.schedule.ui.screens.splitExamDetailTitle
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 13 Wave 1 (`pod-ui-polish-a`) tests:
 * - Direct behavioral / contrast assertions for extracted production helpers & color tokens;
 * - Explicitly labeled source-semantic tripwires for Compose-only layout/wiring fixes
 *   (no Compose UI test runner in JVM unit tests).
 */
class Round13UiPolishATest {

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

    private fun sourceFile(relativeToUi: String): String {
        val rel = "app/src/main/java/io/github/rex25415/haiyu/schedule/ui/$relativeToUi"
        val candidates = listOf(
            File(rel),
            File("src/main/java/io/github/rex25415/haiyu/schedule/ui/$relativeToUi"),
            File("../$rel")
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate source $relativeToUi from ${File(".").absolutePath}")
        return file.readText()
    }

    // ---- U-01 + U-03 + Exam title splitting (ScheduleExamDialogs.kt) ----

    @Test
    fun examCountdownBadgeColors_passAaContrastInLightAndDark() {
        val (lightBg, lightFg) = examCountdownBadgeColors(isDark = false)
        val lightRatio = contrast(lightFg, lightBg)
        assertTrue("light exam badge contrast=$lightRatio", lightRatio >= 4.5f)
        // Regression guard against old white-on-#D97706 (3.19:1)
        assertTrue(contrast(Color.White, hex(0xD97706)) < 4.5f)

        val (darkBg, darkFg) = examCountdownBadgeColors(isDark = true)
        val darkRatio = contrast(darkFg, darkBg)
        assertTrue("dark exam badge contrast=$darkRatio", darkRatio >= 4.5f)
        // Regression guard against old white-on-#F59E0B (2.15:1)
        assertTrue(contrast(Color.White, hex(0xF59E0B)) < 3.0f)
    }

    @Test
    fun splitExamDetailTitle_separatesTrailingParentheticalExamType() {
        assertEquals(
            "高等数学" to "期末闭卷考试",
            splitExamDetailTitle("高等数学（期末闭卷考试）", "考试")
        )
        assertEquals(
            "数据结构" to "补考",
            splitExamDetailTitle("数据结构(补考)", "")
        )
        assertEquals(
            "大学物理" to "期末考试 · 开卷",
            splitExamDetailTitle("大学物理（开卷）", "期末考试")
        )
        assertEquals(
            "大学英语" to "期末考试",
            splitExamDetailTitle("大学英语", "期末考试")
        )
        assertEquals(
            "操作系统" to "考试",
            splitExamDetailTitle("操作系统", "  ")
        )
        assertEquals(
            "考试" to "考试",
            splitExamDetailTitle("", "")
        )
    }

    @Test
    fun examDetailDialog_dismissButtonActuallyCallsOnDismiss_tripwire() {
        val src = sourceFile("screens/ScheduleExamDialogs.kt")
        assertFalse("must not leave uninvoked lambda { onDismiss }", src.contains("Button(onClick = { onDismiss })"))
        assertTrue(src.contains("Button(onClick = onDismiss)"))
        assertTrue(src.contains("splitExamDetailTitle("))
        assertTrue(src.contains("examCountdownBadgeColors(isDark)"))
    }

    // ---- K-04 + U-04 + U-15 + K-17 + V-01/V-02/V-04 (ScheduleWeekGrid.kt) ----

    @Test
    fun weekGridConflictColor_passesAaContrastWithWhiteAndMatchesHero() {
        val conflictColor = haiyuSemanticColors(isDark = false).conflictAccent
        val ratio = contrast(Color.White, conflictColor)
        assertTrue("conflict badge contrast=$ratio", ratio >= 4.5f)
        // Regression guard against old #D94A1E (4.24:1)
        assertTrue(contrast(Color.White, hex(0xD94A1E)) < 4.5f)

        val src = sourceFile("components/ScheduleWeekGrid.kt")
        assertFalse("old #D94A1E must be removed from ScheduleWeekGrid", src.contains("0xFFD94A1E"))
        assertFalse("hard-coded #C23A12 should be migrated to haiyuSemanticColors", src.contains("0xFFC23A12"))
    }

    @Test
    fun weekGrid_removesNestedBoxWithConstraintsAndMovesTimeLineBehindCards_tripwire() {
        val src = sourceFile("components/ScheduleWeekGrid.kt")
        val count = Regex("""\bBoxWithConstraints\s*\(""").findAll(src).count()
        assertEquals("only outer BoxWithConstraints should remain (K-04)", 1, count)
        assertTrue("slotRanges must be remembered separately (K-17)", src.contains("val slotRanges = remember(slots)"))
        assertTrue(src.contains("remember(weekContainsToday, nowMinuteOfDay, slotRanges, rowHeight, breakGap)"))

        val drawBehindIdx = src.indexOf(".drawBehind {")
        val nowLineCommentIdx = src.indexOf("当前时间贯穿线画在课块层之下")
        val drawWithContentIdx = src.indexOf("Modifier.drawWithContent {")
        assertTrue(drawBehindIdx > 0 && nowLineCommentIdx > drawBehindIdx)
        assertTrue("full horizontal now line must be in drawBehind, not drawWithContent", drawWithContentIdx > nowLineCommentIdx)
        val withContentSnippet = src.substring(drawWithContentIdx, drawWithContentIdx + 500)
        assertFalse("drawWithContent must only draw left-edge dot, not full line", withContentSnippet.contains("drawLine("))
        assertTrue(withContentSnippet.contains("drawCircle("))
    }

    // ---- U-16 + U-06 + U-10 + V-03 (ScheduleTopHeader.kt) ----

    @Test
    fun scheduleHeaderWordmark_switchesBetweenWeekAndDayModes() {
        assertEquals("海屿空间 · 周历", scheduleHeaderWordmark(isDayViewMode = false))
        assertEquals("海屿空间 · 日课", scheduleHeaderWordmark(isDayViewMode = true))
    }

    @Test
    fun topHeader_usesDistinctWeekIconAndCleansDuplicateSpeech_tripwire() {
        val src = sourceFile("screens/ScheduleTopHeader.kt")
        assertTrue(src.contains("scheduleHeaderWordmark(isDayViewMode)"))
        assertTrue(src.contains("Icons.Rounded.CalendarViewWeek"))
        assertFalse("must not use GridView next to DashboardCustomize", src.contains("Icons.Rounded.GridView"))
        assertFalse("arrow icon must not duplicate onClickLabel", src.contains("contentDescription = \"切换教学周\""))
        assertFalse("clock icon must not duplicate onClickLabel", src.contains("contentDescription = \"查看作息时间\""))
        assertTrue(
            "week title row must reach 48dp",
            Regex("""\.weight\(1f\)\s*\.heightIn\(min = 48\.dp\)\s*\.clip\(RoundedCornerShape\(10\.dp\)\)""")
                .containsMatchIn(src)
        )
    }

    // ---- U-18 + V-05 + K-17 (ScheduleHomeHero.kt & ScheduleDisplayLogic.kt) ----

    @Test
    fun formatHeroDisplayTime_usesTypographicEnDash() {
        assertEquals("08:10–09:45", formatHeroDisplayTime("08:10-09:45"))
        assertEquals("10:15–11:50", formatHeroDisplayTime("10:15-11:50"))
        assertEquals("明日 周二 10:15", formatHeroDisplayTime("明日 周二 10:15"))
        assertEquals("", formatHeroDisplayTime(""))
    }

    @Test
    fun homeHeroAndDisplayLogic_clearsWatermarkAndPrecompilesRegex_tripwire() {
        val heroSrc = sourceFile("screens/ScheduleHomeHero.kt")
        assertTrue(heroSrc.contains("Alignment.BottomStart"))
        assertFalse("tide mark must not sit behind right-aligned time/location", heroSrc.contains("Alignment.CenterEnd"))
        assertTrue(heroSrc.contains("formatHeroDisplayTime(state.timeText)"))

        val logicSrc = sourceFile("screens/ScheduleDisplayLogic.kt")
        assertTrue(logicSrc.contains("private val CLASS_GROUP_TERM_PREFIX_REGEX"))
    }

    // ---- U-05 (ShareAndFeedbackDialogs.kt) & U-08 (AutoBackupSheet.kt) ----

    @Test
    fun shareDialogs_allowWrappingAndStackAtLargeFont_tripwire() {
        assertEquals(1.2f, SHARE_DIALOG_STACK_FONT_SCALE)
        val src = sourceFile("components/ShareAndFeedbackDialogs.kt")
        assertFalse("no button/badge should hard-lock softWrap = false", src.contains("softWrap = false"))
        assertTrue(src.contains("AdaptiveDialogButtonPair("))
        assertTrue(src.contains("TextOverflow.Ellipsis"))
    }

    @Test
    fun autoBackupSheet_removesMisleadingTrailingArrow_tripwire() {
        val src = sourceFile("components/AutoBackupSheet.kt")
        assertFalse("non-clickable backup card must not show KeyboardArrowRight", src.contains("KeyboardArrowRight"))
    }

    // ---- U-09 + U-10 + K-13 + U-11 ----

    @Test
    fun emptyWeekNumbers_passAaContrastAcrossAllPalettes() {
        for (palette in AppThemePalette.entries) {
            for (isDark in listOf(false, true)) {
                val scheme = haiYuColorScheme(palette, isDark)
                val paper = scheme.surfaceContainerLowest
                val fg = blend(scheme.onSurfaceVariant, paper, 0.88f)
                val ratio = contrast(fg, paper)
                assertTrue("$palette dark=$isDark empty week contrast=$ratio", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun contrastSpeechAndListKeyFixes_tripwire() {
        val bell = sourceFile("components/StudentToolboxDialogs.kt")
        assertFalse(bell.contains("onSurfaceVariant.copy(alpha = 0.65f)"))

        val picker = sourceFile("screens/ScheduleWeekPickerDialog.kt")
        assertFalse(picker.contains("subdued.copy(alpha = 0.62f)"))
        assertFalse(picker.contains("subdued.copy(alpha = 0.6f)"))
        assertTrue(picker.contains("key = { idx -> idx + 1 }"))
        assertTrue(picker.contains("contentType = { \"week_cell\" }"))

        val detail = sourceFile("screens/ScheduleCourseDetailSheet.kt")
        assertFalse("empty note hint must not use alpha 0.78f", detail.contains("onSurfaceVariant.copy(alpha = 0.78f)"))
        assertFalse("copy icon must not duplicate text label", detail.contains("contentDescription = \"复制本课信息\""))
        assertTrue("must reuse precompiled compactClassGroupLabel", detail.contains("compactClassGroupLabel("))

        val archive = sourceFile("components/TimetableArchiveSheet.kt")
        assertFalse(archive.contains("-\$index"))
        assertTrue(archive.contains("color = MaterialTheme.colorScheme.onSecondary"))
        assertTrue(archive.contains("contentType = { _, _ -> \"archive_card\" }"))
        assertTrue(archive.contains("key = { course -> \"course_\${course.id}\" }"))

        val syncCenter = sourceFile("components/SyncChangeCenterDialog.kt")
        assertFalse(syncCenter.contains("-\$index"))
        assertTrue(syncCenter.contains("contentType = { _, _ -> \"sync_event\" }"))
    }

    // ---- P-12 + K-17 (ScheduleEditorsAndDialogs.kt) ----

    @Test
    fun filterCoursesForSearch_matchesQueryWeekAndSortsDeterministically() {
        val math = CourseItem(id = "c1", name = "高等数学", teacher = "张老师", location = "教A101", dayOfWeek = 2, startSection = 3, endSection = 4, weeks = listOf(1, 2, 3))
        val eng = CourseItem(id = "c2", name = "大学英语", teacher = "李老师", location = "主楼202", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(2, 4))
        val lab = CourseItem(id = "c3", name = "物理实验", teacher = "Wang", location = "实验楼305", dayOfWeek = 1, startSection = 5, endSection = 6, weeks = listOf(1, 3, 5))
        val all = listOf(math, eng, lab)

        assertEquals(listOf("c2", "c3", "c1"), filterCoursesForSearch(all, "", null).map { it.id })
        assertEquals(listOf("c2", "c1"), filterCoursesForSearch(all, "", onlyWeek = 2).map { it.id })
        assertEquals(listOf("c1"), filterCoursesForSearch(all, "教a101", null).map { it.id })
        assertEquals(listOf("c3"), filterCoursesForSearch(all, "wang", onlyWeek = 5).map { it.id })
        assertTrue(filterCoursesForSearch(all, "wang", onlyWeek = 2).isEmpty())
    }

    @Test
    fun courseSearchSheet_addsClearWeekFilterSoftChipsAndPrecompiledRegex_tripwire() {
        val src = sourceFile("components/ScheduleEditorsAndDialogs.kt")
        assertTrue(src.contains("selectedWeek: Int? = null"))
        assertTrue(src.contains("仅看第\${selectedWeek}周"))
        assertTrue(src.contains("contentDescription = \"清空搜索\""))
        assertTrue(src.contains("gradeNatureChipColors(selected = selected, scheme = MaterialTheme.colorScheme)"))
        assertTrue(src.contains("private val WEEK_RANGE_REGEX"))
        assertTrue(src.contains("private val WEEK_SINGLE_REGEX"))
    }
}
