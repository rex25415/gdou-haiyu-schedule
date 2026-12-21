package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.DarkModeOption
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GridRowDensity
import io.github.rex25415.haiyu.schedule.ui.screens.DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY
import io.github.rex25415.haiyu.schedule.ui.screens.SettingsCategory
import io.github.rex25415.haiyu.schedule.ui.screens.expandedSettingsCategory
import io.github.rex25415.haiyu.schedule.ui.screens.isSettingsCategoryExpanded
import io.github.rex25415.haiyu.schedule.ui.screens.settingsCategorySummary
import io.github.rex25415.haiyu.schedule.ui.screens.toggledSettingsCategoryKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5 设置一屏目录的纯逻辑测试：
 * - 5 组目录的顺序、默认全部折叠、手风琴（一次只展开一组）；
 * - 各组折叠摘要随 settings 实时变化，关键数字（周数/提前分钟/简报时刻/快照份数/开学日期）不丢；
 * - 摘要长度按 360dp × 1.3× 的两行预算估算，避免目录行把关键数字截掉。
 */
class SettingsCategorySummaryTest {

    private fun summary(
        category: SettingsCategory,
        settings: AppSettings,
        autoBackupCount: Int = 0,
        deviceLockSecure: Boolean = true
    ): String = settingsCategorySummary(category, settings, autoBackupCount, deviceLockSecure)

    // ---------------------------------------------------------------------
    // 分组顺序 / 默认折叠 / 手风琴
    // ---------------------------------------------------------------------

    @Test
    fun directory_hasFiveGroups_inDailyFirstOrder() {
        assertEquals(
            listOf("课表显示", "提醒与简报", "应用锁与隐私保护", "学期与校区", "外观、备份与关于"),
            SettingsCategory.entries.map { it.title }
        )
        assertEquals(5, SettingsCategory.entries.size)
        assertEquals(
            "分组 storageKey 必须唯一，rememberSaveable 才能稳定恢复展开状态",
            SettingsCategory.entries.size,
            SettingsCategory.entries.map { it.storageKey }.toSet().size
        )
    }

    @Test
    fun defaultState_isAllGroupsCollapsed() {
        assertNull(DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY)
        assertNull(expandedSettingsCategory(DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY))
        SettingsCategory.entries.forEach { category ->
            assertFalse(isSettingsCategoryExpanded(DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY, category))
        }
    }

    @Test
    fun privacyGroupTitle_differsFromInnerSecurityCardHeading() {
        // SecuritySettingsCard 自带「隐私与安全」标题且没有隐藏该标题的参数（组件不在本任务文件域），
        // 目录行标题必须与它区分，展开后才不会出现两个同名 heading（审查 L-3）。
        assertNotEquals("隐私与安全", SettingsCategory.PRIVACY_SECURITY.title)
        assertEquals("应用锁与隐私保护", SettingsCategory.PRIVACY_SECURITY.title)
    }

    @Test
    fun tappingGroup_expandsOnlyIt_tappingAgainCollapses() {
        var key: String? = DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY

        key = toggledSettingsCategoryKey(key, SettingsCategory.SCHEDULE_DISPLAY)
        assertEquals(SettingsCategory.SCHEDULE_DISPLAY, expandedSettingsCategory(key))
        assertTrue(isSettingsCategoryExpanded(key, SettingsCategory.SCHEDULE_DISPLAY))
        SettingsCategory.entries
            .filter { it != SettingsCategory.SCHEDULE_DISPLAY }
            .forEach { assertFalse(isSettingsCategoryExpanded(key, it)) }

        // 点另一组：旧的自动收起，只展开新组（一次最多展开一组）
        key = toggledSettingsCategoryKey(key, SettingsCategory.REMINDERS)
        assertEquals(SettingsCategory.REMINDERS, expandedSettingsCategory(key))
        assertTrue(isSettingsCategoryExpanded(key, SettingsCategory.REMINDERS))
        assertFalse(isSettingsCategoryExpanded(key, SettingsCategory.SCHEDULE_DISPLAY))

        // 再点已展开的组：全部收起
        key = toggledSettingsCategoryKey(key, SettingsCategory.REMINDERS)
        assertNull(key)
        assertNull(expandedSettingsCategory(key))
        SettingsCategory.entries.forEach { assertFalse(isSettingsCategoryExpanded(key, it)) }

        // 依次验证每一组都能被单独展开
        SettingsCategory.entries.forEach { category ->
            val onlyThis = toggledSettingsCategoryKey(DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY, category)
            assertEquals(category.storageKey, onlyThis)
            assertEquals(category, expandedSettingsCategory(onlyThis))
        }
    }

    @Test
    fun restoredState_roundTripsEveryGroup_andUnknownKeysFallBackToCollapsed() {
        SettingsCategory.entries.forEach { category ->
            val key = toggledSettingsCategoryKey(null, category)
            assertEquals(category, expandedSettingsCategory(key))
            assertEquals(category, SettingsCategory.fromStorageKeyOrNull(category.storageKey))
        }
        // 旧版本/脏数据里的未知 key、空串、null 一律视为全部折叠，不崩溃
        listOf("legacy_unknown_group", "", "   ", "SCHEDULE_DISPLAY", null).forEach { raw ->
            assertNull(expandedSettingsCategory(raw))
            SettingsCategory.entries.forEach { category ->
                assertFalse(isSettingsCategoryExpanded(raw, category))
            }
        }
    }

    // ---------------------------------------------------------------------
    // 摘要实时性：每一组的每个状态字段变化都要反映到摘要里
    // ---------------------------------------------------------------------

    @Test
    fun scheduleDisplaySummary_reflectsEveryToggleAndDensity() {
        val defaults = AppSettings()
        assertEquals(
            "仅本周 · 标准舒适 · 含周末 · 显示考试",
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults)
        )
        val withOtherWeeks = defaults.copy(showNonCurrentWeekCourses = true)
        assertEquals(
            "全部周 · 标准舒适 · 含周末 · 显示考试",
            summary(SettingsCategory.SCHEDULE_DISPLAY, withOtherWeeks)
        )

        val compactOnlyThisWeek = defaults.copy(
            showNonCurrentWeekCourses = false,
            showWeekend = false,
            showExamsOnTimetable = false,
            gridRowDensity = GridRowDensity.COMPACT
        )
        assertEquals(
            "仅本周 · 紧凑一屏 · 仅工作日 · 隐藏考试",
            summary(SettingsCategory.SCHEDULE_DISPLAY, compactOnlyThisWeek)
        )

        val comfortable = defaults.copy(
            showNonCurrentWeekCourses = false,
            gridRowDensity = GridRowDensity.COMFORTABLE
        )
        assertEquals(
            "仅本周 · 宽松大字 · 含周末 · 显示考试",
            summary(SettingsCategory.SCHEDULE_DISPLAY, comfortable)
        )

        // 每个开关单独改动都应改变摘要
        assertNotEquals(
            summary(SettingsCategory.SCHEDULE_DISPLAY, withOtherWeeks),
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults)
        )
        assertNotEquals(
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults),
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults.copy(showWeekend = false))
        )
        assertNotEquals(
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults),
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults.copy(showExamsOnTimetable = false))
        )
        assertNotEquals(
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults),
            summary(SettingsCategory.SCHEDULE_DISPLAY, defaults.copy(gridRowDensity = GridRowDensity.COMFORTABLE))
        )
    }

    @Test
    fun remindersSummary_reflectsToggles_minutesAndBriefingPresetTime() {
        val defaults = AppSettings()
        assertEquals(
            "课前提醒关 · 每日简报 07:00（关）",
            summary(SettingsCategory.REMINDERS, defaults)
        )

        val reminderOn20 = defaults.copy(reminderEnabled = true, reminderMinutesBefore = 20)
        assertEquals(
            "课前提醒开 · 提前 20 分钟 · 每日简报 07:00（关）",
            summary(SettingsCategory.REMINDERS, reminderOn20)
        )

        val bothOn = reminderOn20.copy(dailyBriefingEnabled = true, dailyBriefingMinuteOfDay = 450)
        assertEquals(
            "课前提醒开 · 提前 20 分钟 · 每日简报 07:30",
            summary(SettingsCategory.REMINDERS, bothOn)
        )

        val briefingOnly = defaults.copy(dailyBriefingEnabled = true, dailyBriefingMinuteOfDay = 390)
        assertEquals(
            "课前提醒关 · 每日简报 06:30",
            summary(SettingsCategory.REMINDERS, briefingOnly)
        )

        // 关闭简报时改预设时刻，摘要也要跟着变（设置本身已保存，摘要必须实时）
        assertNotEquals(
            summary(SettingsCategory.REMINDERS, defaults),
            summary(SettingsCategory.REMINDERS, defaults.copy(dailyBriefingMinuteOfDay = 510))
        )
        // 4 个提前分钟选项都如实显示
        listOf(10, 15, 20, 30).forEach { mins ->
            val s = summary(SettingsCategory.REMINDERS, defaults.copy(reminderEnabled = true, reminderMinutesBefore = mins))
            assertTrue("提前 $mins 分钟应出现在摘要: $s", s.contains("提前 $mins 分钟"))
        }
    }

    @Test
    fun privacySecuritySummary_reflectsAppLockGrace_widgetFollow_capture_lockScreen_andGradeShield() {
        val defaults = AppSettings()
        assertEquals(
            "应用锁关 · 小组件跟随 · 防截屏关 · 锁屏隐私关 · 成绩遮罩关",
            summary(SettingsCategory.PRIVACY_SECURITY, defaults)
        )

        val privacyShieldOn = defaults.copy(privacyShieldGrades = true)
        assertEquals(
            "应用锁关 · 小组件跟随 · 防截屏关 · 锁屏隐私关 · 成绩遮罩开",
            summary(SettingsCategory.PRIVACY_SECURITY, privacyShieldOn)
        )

        val allStrict = privacyShieldOn.copy(
            appLockEnabled = true,
            appLockGraceMinutes = 5,
            screenCaptureProtected = true,
            lockScreenPrivacy = true
        )
        assertEquals(
            "应用锁开5分钟·组件隐藏 · 防截屏开 · 锁屏隐私开 · 成绩遮罩开",
            summary(SettingsCategory.PRIVACY_SECURITY, allStrict)
        )
        // 只开应用锁、显式「锁屏通知隐私」关：四类通知实际也会脱敏（shouldRedactLockScreenNotification），
        // 摘要不得写「锁屏隐私关」误导用户；用等宽 5 字 token 保持 1.3× 两行预算。
        val lockOnlySummary = summary(
            SettingsCategory.PRIVACY_SECURITY,
            defaults.copy(appLockEnabled = true)
        )
        assertTrue("仅应用锁开启时摘要写锁屏已保护: $lockOnlySummary", lockOnlySummary.contains("锁屏已保护"))
        assertFalse("仅应用锁开启时不得写锁屏隐私关: $lockOnlySummary", lockOnlySummary.contains("锁屏隐私关"))
        assertTrue(
            "应用锁与锁屏隐私都关时才写锁屏隐私关",
            summary(SettingsCategory.PRIVACY_SECURITY, defaults).contains("锁屏隐私关")
        )

        // 桌面小组件跟随开关：默认跟随应用锁；应用锁开启时折叠为“组件隐藏/组件常显”保持 1.3× 两行预算。
        val followOff = defaults.copy(widgetFollowsAppLock = false)
        assertTrue(
            "关闭跟随后应显示小组件常显：${summary(SettingsCategory.PRIVACY_SECURITY, followOff)}",
            summary(SettingsCategory.PRIVACY_SECURITY, followOff).contains("小组件常显")
        )
        assertFalse(summary(SettingsCategory.PRIVACY_SECURITY, followOff).contains("小组件跟随"))
        val lockOnly = defaults.copy(appLockEnabled = true)
        assertTrue(
            "应用锁开启且跟随时应显示组件隐藏：${summary(SettingsCategory.PRIVACY_SECURITY, lockOnly)}",
            summary(SettingsCategory.PRIVACY_SECURITY, lockOnly).contains("组件隐藏")
        )
        assertNotEquals(
            "应用锁开启时切“跟随”开关必须改变摘要（组件隐藏 ↔ 组件常显）",
            summary(SettingsCategory.PRIVACY_SECURITY, lockOnly),
            summary(SettingsCategory.PRIVACY_SECURITY, lockOnly.copy(widgetFollowsAppLock = false))
        )
        assertTrue(
            "应用锁开启+关闭跟随时应显示组件常显：${summary(SettingsCategory.PRIVACY_SECURITY, lockOnly.copy(widgetFollowsAppLock = false))}",
            summary(SettingsCategory.PRIVACY_SECURITY, lockOnly.copy(widgetFollowsAppLock = false)).contains("组件常显")
        )
        assertNotEquals(
            "应用锁关闭时切“跟随”开关也必须改变摘要（小组件跟随 ↔ 小组件常显）",
            summary(SettingsCategory.PRIVACY_SECURITY, defaults),
            summary(SettingsCategory.PRIVACY_SECURITY, followOff)
        )

        // 宽限时间 1/5 如实反映；0 分钟与卡内口径一致写「每次验证」，不再写「宽限0分钟」
        listOf(1, 5).forEach { grace ->
            val s = summary(SettingsCategory.PRIVACY_SECURITY, defaults.copy(appLockEnabled = true, appLockGraceMinutes = grace))
            assertTrue("$grace 分钟宽限应出现在摘要: $s", s.contains("${grace}分钟"))
        }
        val everyTime = summary(
            SettingsCategory.PRIVACY_SECURITY,
            defaults.copy(appLockEnabled = true, appLockGraceMinutes = 0)
        )
        assertTrue("0 分钟应写「每次验证」: $everyTime", everyTime.startsWith("应用锁每次验证·组件隐藏"))
        assertFalse("不应再出现「宽限0分钟」: $everyTime", everyTime.contains("宽限0分钟"))

        // 每个隐私开关单独改动都应改变摘要
        assertNotEquals(
            summary(SettingsCategory.PRIVACY_SECURITY, defaults),
            summary(SettingsCategory.PRIVACY_SECURITY, defaults.copy(screenCaptureProtected = true))
        )
        assertNotEquals(
            summary(SettingsCategory.PRIVACY_SECURITY, defaults),
            summary(SettingsCategory.PRIVACY_SECURITY, defaults.copy(lockScreenPrivacy = true))
        )
        assertNotEquals(
            summary(SettingsCategory.PRIVACY_SECURITY, defaults.copy(appLockEnabled = true)),
            summary(SettingsCategory.PRIVACY_SECURITY, defaults.copy(appLockEnabled = true, appLockGraceMinutes = 5))
        )
    }

    @Test
    fun privacySummary_failOpen_neverClaimsAppLockIsOn() {
        val locked = AppSettings(
            appLockEnabled = true,
            appLockGraceMinutes = 5,
            screenCaptureProtected = true,
            lockScreenPrivacy = true,
            privacyShieldGrades = true
        )
        // 系统锁屏仍安全：维持原口径
        assertEquals(
            "应用锁开5分钟·组件隐藏 · 防截屏开 · 锁屏隐私开 · 成绩遮罩开",
            summary(SettingsCategory.PRIVACY_SECURITY, locked, deviceLockSecure = true)
        )
        // 系统锁屏已被移除：应用锁实际 fail-open（不拦截），折叠摘要绝不能继续写「应用锁开」
        val failOpen = summary(SettingsCategory.PRIVACY_SECURITY, locked, deviceLockSecure = false)
        assertEquals(
            "应用锁待恢复（系统锁屏已移除） · 组件隐藏 · 防截屏开 · 锁屏隐私开 · 成绩遮罩开",
            failOpen
        )
        assertFalse("fail-open 时不得出现『应用锁开』: $failOpen", failOpen.contains("应用锁开"))
        // 应用锁本来关闭时，摘要不因设备锁屏状态而变
        assertEquals(
            summary(SettingsCategory.PRIVACY_SECURITY, AppSettings(), deviceLockSecure = true),
            summary(SettingsCategory.PRIVACY_SECURITY, AppSettings(), deviceLockSecure = false)
        )
        // 宽限 0 + fail-open：以「待恢复」优先（宽限值此时无意义）
        val failOpenEveryTime = summary(
            SettingsCategory.PRIVACY_SECURITY,
            locked.copy(appLockGraceMinutes = 0),
            deviceLockSecure = false
        )
        assertTrue(failOpenEveryTime.startsWith("应用锁待恢复（系统锁屏已移除）"))
    }

    @Test
    fun campusTermSummary_reflectsCampus_semesterLabel_totalWeeks_andStartDate() {
        val haibin = AppSettings(
            campus = GdouCampus.HAIBIN,
            academicYearLabel = "2026-2027 第一学期",
            totalWeeks = 19,
            semesterStartDate = "2026-08-31"
        )
        assertEquals(
            "海滨 · 2026-2027 第一学期 · 19周 · 08-31 开学",
            summary(SettingsCategory.CAMPUS_TERM, haibin)
        )

        val yangjiang = haibin.copy(
            campus = GdouCampus.YANGJIANG,
            academicYearLabel = "2026-2027 第二学期",
            totalWeeks = 20,
            semesterStartDate = "2027-02-22"
        )
        assertEquals(
            "阳江 · 2026-2027 第二学期 · 20周 · 02-22 开学",
            summary(SettingsCategory.CAMPUS_TERM, yangjiang)
        )

        // 只改开学日期，摘要也必须变（日期是学期组里可编辑的字段）
        assertNotEquals(
            summary(SettingsCategory.CAMPUS_TERM, haibin),
            summary(SettingsCategory.CAMPUS_TERM, haibin.copy(semesterStartDate = "2026-09-07"))
        )
        assertNotEquals(
            summary(SettingsCategory.CAMPUS_TERM, haibin),
            summary(SettingsCategory.CAMPUS_TERM, haibin.copy(totalWeeks = 18))
        )
    }

    @Test
    fun appearanceSummary_reflectsTheme_darkMode_autoBackupCount_andWallpaper() {
        val defaults = AppSettings()
        assertEquals(
            "0 份自动快照 · 海屿薄荷青 · 跟随系统 · 默认背景",
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, defaults)
        )

        val custom = defaults.copy(
            themePalette = AppThemePalette.DEEP_OCEAN,
            darkMode = DarkModeOption.DARK,
            scheduleBgFileName = "my-wallpaper.jpg"
        )
        assertEquals(
            "3 份自动快照 · 深海蔚蓝 · 深色模式 · 自定义壁纸",
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, autoBackupCount = 3)
        )
        // 数据安全状态最重要：快照份数排在主题/深浅/壁纸之前，折叠两行时优先保留
        assertTrue(
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, autoBackupCount = 3)
                .startsWith("3 份自动快照 · ")
        )

        // 主题 / 深浅模式 / 快照份数 / 壁纸任意一项变化，摘要都实时变化
        assertNotEquals(
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, 3),
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom.copy(themePalette = AppThemePalette.SUNSET_AMBER), 3)
        )
        assertNotEquals(
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, 3),
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom.copy(darkMode = DarkModeOption.LIGHT), 3)
        )
        assertNotEquals(
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, 3),
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, 4)
        )
        assertNotEquals(
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, 3),
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom.copy(scheduleBgFileName = ""), 3)
        )
        // 异常负数快照数兜底为 0，不出现 “-1 份”
        assertTrue(
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, custom, -1).contains("0 份自动快照")
        )
    }

    @Test
    fun everyCategorySummary_isNonBlank_andSafeWhenAllFlagsFlip() {
        val defaultSettings = AppSettings()
        SettingsCategory.entries.forEach { category ->
            assertTrue("默认摘要不能为空: $category", summary(category, defaultSettings).isNotBlank())
        }
        val flipped = AppSettings(
            campus = GdouCampus.YANGJIANG,
            themePalette = AppThemePalette.SUNSET_AMBER,
            darkMode = DarkModeOption.LIGHT,
            semesterStartDate = "2027-03-01",
            totalWeeks = 18,
            academicYearLabel = "2026-2027 第二学期",
            showNonCurrentWeekCourses = false,
            showWeekend = false,
            showExamsOnTimetable = false,
            gridRowDensity = GridRowDensity.COMFORTABLE,
            reminderEnabled = true,
            reminderMinutesBefore = 30,
            dailyBriefingEnabled = true,
            dailyBriefingMinuteOfDay = 510,
            privacyShieldGrades = true,
            appLockEnabled = true,
            appLockGraceMinutes = 0,
            screenCaptureProtected = true,
            lockScreenPrivacy = true,
            scheduleBgFileName = "bg.png"
        )
        SettingsCategory.entries.forEach { category ->
            val text = summary(category, flipped, autoBackupCount = 12)
            assertTrue("翻转后摘要不能为空: $category", text.isNotBlank())
            assertTrue("摘要不应出现空段: $text", text.split(" · ").none { it.isBlank() })
        }
    }

    // ---------------------------------------------------------------------
    // 1.3× 两行预算：估算宽度不超过 360dp 屏上 2 行摘要的容量
    // ---------------------------------------------------------------------

    /**
     * 粗估摘要排版宽度（单位 em，1em = 当前字号）：
     * 目录行文字列在 360dp 屏上约 228dp 宽；bodySmall 12sp × 1.3 = 15.6dp → 每行约 14.6 个全角字符，
     * 两行约 29.2em。这里按 28.0em 做回归上限，超过即可能在 1.3× 下把末尾数字截掉。
     */
    private fun estimatedWidthEm(text: String): Float {
        var total = 0f
        text.forEach { ch ->
            total += when {
                ch == ' ' -> 0.28f
                ch == '·' -> 0.40f
                ch in '0'..'9' -> 0.56f
                ch in 'a'..'z' || ch in 'A'..'Z' -> 0.56f
                ch == ':' -> 0.30f
                ch == '-' -> 0.36f
                ch == '.' -> 0.28f
                else -> 1.0f // 中文全角字符、全角括号等
            }
        }
        return total
    }

    @Test
    fun worstCaseSummaries_fitTwoLinesAtFontScale13_on360dpScreen() {
        val worstPrivacy = AppSettings(
            appLockEnabled = true,
            appLockGraceMinutes = 5,
            screenCaptureProtected = true,
            lockScreenPrivacy = true,
            privacyShieldGrades = true
        )
        val worstReminders = AppSettings(
            reminderEnabled = true,
            reminderMinutesBefore = 30
        )
        val worstCampus = AppSettings(
            campus = GdouCampus.YANGJIANG,
            academicYearLabel = "2026-2027 第一学期",
            totalWeeks = 20,
            semesterStartDate = "2026-08-31"
        )
        val worstAppearance = AppSettings(
            themePalette = AppThemePalette.SUNSET_AMBER,
            darkMode = DarkModeOption.LIGHT,
            scheduleBgFileName = "bg.png"
        )
        val worstSchedule = AppSettings(
            showNonCurrentWeekCourses = false,
            showWeekend = false,
            showExamsOnTimetable = false,
            gridRowDensity = GridRowDensity.COMFORTABLE
        )
        val texts = listOf(
            summary(SettingsCategory.SCHEDULE_DISPLAY, worstSchedule),
            summary(SettingsCategory.REMINDERS, worstReminders),
            summary(SettingsCategory.PRIVACY_SECURITY, worstPrivacy),
            summary(SettingsCategory.CAMPUS_TERM, worstCampus),
            summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, worstAppearance, autoBackupCount = 12)
        )
        texts.forEach { text ->
            val width = estimatedWidthEm(text)
            assertTrue("1.3× 两行预算 28.0em 超限（${width}em）: $text", width <= 28.0f)
        }
    }

    @Test
    fun keyNumbersAlwaysSurvive_becauseTheyAreInTheSummaryBody() {
        val s = AppSettings(
            campus = GdouCampus.HAIBIN,
            academicYearLabel = "2026-2027 第一学期",
            totalWeeks = 19,
            semesterStartDate = "2026-08-31",
            reminderEnabled = true,
            reminderMinutesBefore = 25,
            dailyBriefingEnabled = true,
            dailyBriefingMinuteOfDay = 450
        )
        val campus = summary(SettingsCategory.CAMPUS_TERM, s)
        assertTrue(campus.contains("19周"))
        assertTrue(campus.contains("08-31"))
        val reminders = summary(SettingsCategory.REMINDERS, s)
        assertTrue(reminders.contains("25 分钟"))
        assertTrue(reminders.contains("07:30"))
        val appearance = summary(SettingsCategory.APPEARANCE_BACKUP_ABOUT, s, autoBackupCount = 7)
        assertTrue(appearance.contains("7 份自动快照"))
    }
}
