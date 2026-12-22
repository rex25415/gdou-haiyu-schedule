package io.github.rex25415.haiyu.schedule.ui.screens

import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.reminder.formatDailyBriefingTimeLabel

/**
 * v5 设置一屏目录的 5 个分组，顺序按「日常高频在前、低频在后」排列：
 * 课表显示 → 提醒与简报 → 应用锁与隐私保护 → 学期与校区 → 外观、备份与关于。
 *
 * 首页默认全部折叠，点整行才展开该组原有全部控件；一次只展开一组（手风琴）。
 * 本文件只放纯逻辑（枚举、展开键、折叠摘要），不引用 Android / Compose 运行时，
 * 可在 JVM 单元测试中直接验证。
 */
enum class SettingsCategory(
    val storageKey: String,
    val title: String
) {
    SCHEDULE_DISPLAY("schedule_display", "课表显示"),
    REMINDERS("reminders", "提醒与简报"),
    // 目录行标题刻意不与 SecuritySettingsCard 自带的「隐私与安全」标题重名：
    // 展开后组内依次是「成绩隐私遮罩」与卡内「隐私与安全」（应用锁/防截屏/锁屏隐私/小组件跟随），
    // 读屏不会读到一个页面两个同名 heading（审查 L-3）。
    PRIVACY_SECURITY("privacy_security", "应用锁与隐私保护"),
    CAMPUS_TERM("campus_term", "学期与校区"),
    APPEARANCE_BACKUP_ABOUT("appearance_backup_about", "外观、备份与关于");

    companion object {
        fun fromStorageKeyOrNull(key: String?): SettingsCategory? =
            entries.firstOrNull { it.storageKey == key }
    }
}

/** 首屏初始状态：不展开任何分组（全部 5 行目录都处于折叠态）。 */
val DEFAULT_EXPANDED_SETTINGS_CATEGORY_KEY: String? = null

/**
 * 点某一组目录行后的展开键：点已展开的组 → 收起（null）；点其他组 → 只展开被点的那组。
 * 用 String? 存储是为了让 [androidx.compose.runtime.saveable.rememberSaveable] 直接保存，
 * 切 tab 回来 / 进程重建后仍能恢复展开状态。
 */
fun toggledSettingsCategoryKey(currentExpandedKey: String?, tapped: SettingsCategory): String? =
    if (currentExpandedKey == tapped.storageKey) null else tapped.storageKey

/** 当前展开的分组；null 或未知键（例如旧版本恢复的脏数据）一律视为全部折叠。 */
fun expandedSettingsCategory(currentExpandedKey: String?): SettingsCategory? =
    SettingsCategory.fromStorageKeyOrNull(currentExpandedKey)

/** 某一组当前是否展开。 */
fun isSettingsCategoryExpanded(currentExpandedKey: String?, category: SettingsCategory): Boolean =
    expandedSettingsCategory(currentExpandedKey) == category

/**
 * 折叠态目录行摘要：只读现有 [AppSettings] 与已有派生值（[autoBackupCount]），不新增回调。
 * 每次重组按最新 settings 重新计算，所以开关/滑块/预设一变摘要立刻更新。
 * 关键数字（周数、提前分钟、简报时刻、快照份数、开学日期）都放进摘要，折叠时也能一眼看到。
 */
fun settingsCategorySummary(
    category: SettingsCategory,
    settings: AppSettings,
    autoBackupCount: Int = 0,
    deviceLockSecure: Boolean = true
): String = when (category) {
    SettingsCategory.SCHEDULE_DISPLAY -> scheduleDisplaySummary(settings)
    SettingsCategory.REMINDERS -> remindersSummary(settings)
    SettingsCategory.PRIVACY_SECURITY -> privacySecuritySummaryForDisplay(settings, deviceLockSecure)
    SettingsCategory.CAMPUS_TERM -> campusTermSummary(settings)
    SettingsCategory.APPEARANCE_BACKUP_ABOUT -> appearanceBackupAboutSummary(settings, autoBackupCount)
}

/** 课表显示：其他周次/周末/考试三项开关 + 行高密度。范围摘要与首页胶囊一致（仅本周 / 全部周）。 */
internal fun scheduleDisplaySummary(settings: AppSettings): String {
    val otherWeeks = if (settings.showNonCurrentWeekCourses) "全部周" else "仅本周"
    val weekend = if (settings.showWeekend) "含周末" else "仅工作日"
    val exams = if (settings.showExamsOnTimetable) "显示考试" else "隐藏考试"
    return "$otherWeeks · ${settings.gridRowDensity.label} · $weekend · $exams"
}

/** 提醒与简报：课前提醒开关 + 提前分钟数；每日简报开关 + 预设时刻。 */
internal fun remindersSummary(settings: AppSettings): String {
    val reminder = if (settings.reminderEnabled) {
        "课前提醒开 · 提前 ${settings.reminderMinutesBefore} 分钟"
    } else {
        "课前提醒关"
    }
    val briefingTime = formatDailyBriefingTimeLabel(settings.dailyBriefingMinuteOfDay)
    val briefing = if (settings.dailyBriefingEnabled) {
        "每日简报 $briefingTime"
    } else {
        "每日简报 $briefingTime（关）"
    }
    return "$reminder · $briefing"
}

/**
 * 应用锁与隐私保护：应用锁（含宽限）/桌面小组件状态/防截屏/锁屏通知隐私 + 成绩隐私遮罩。
 * 锁屏隐私三态：显式开启→`锁屏隐私开`；仅应用锁开启→`锁屏已保护`（通知同样自动脱敏，不能写「关」）；
 * 两者都关→`锁屏隐私关`。用 5 字短 token 保持 1.3× 两行预算。
 *
 * 1.3× 两行预算（≤28em，见 SettingsCategorySummaryTest 的 worstCase 用例）下没有空间再加一个
 * 第五个独立 token，因此把小组件状态与“应用锁开”折叠进同一段：
 * - 应用锁开：`应用锁开5分钟·组件隐藏`（跟随开关打开，桌面小组件不显示详情）/ `…·组件常显`（用户显式关闭跟随）；
 *   宽限 0 与卡内文案一致写 `应用锁每次验证·组件隐藏/常显`；
 * - 应用锁关：`应用锁关 · 小组件跟随`（跟随开关打开，等开锁后生效）/ `应用锁关 · 小组件常显`。
 * 这样最坏组合（开锁+宽限5+防截屏+锁屏隐私+成绩遮罩）约 27.84em，仍在 28em 预算内。
 */
internal fun privacySecuritySummary(settings: AppSettings): String {
    val appLock = if (settings.appLockEnabled) {
        val widgetWhenLocked = if (settings.widgetFollowsAppLock) "组件隐藏" else "组件常显"
        val grace = if (settings.appLockGraceMinutes == 0) "每次验证" else "开${settings.appLockGraceMinutes}分钟"
        "应用锁$grace·$widgetWhenLocked"
    } else {
        val widgetWhenUnlocked = if (settings.widgetFollowsAppLock) "小组件跟随" else "小组件常显"
        "应用锁关 · $widgetWhenUnlocked"
    }
    val capture = if (settings.screenCaptureProtected) "防截屏开" else "防截屏关"
    val lockScreen = when {
        settings.lockScreenPrivacy -> "锁屏隐私开"
        settings.appLockEnabled -> "锁屏已保护"
        else -> "锁屏隐私关"
    }
    val grades = if (settings.privacyShieldGrades) "成绩遮罩开" else "成绩遮罩关"
    return "$appLock · $capture · $lockScreen · $grades"
}

/**
 * 折叠态隐私摘要（带设备锁屏安全状态）：
 * [privacySecuritySummary] 只读 settings，无法知道系统锁屏是否已被移除；而应用锁开启但设备没有
 * 安全锁屏时实际处于 fail-open（不拦截进入，见 SecuritySettingsCard）。折叠摘要必须如实写
 * 「应用锁待恢复（系统锁屏已移除）」，不能继续写「应用锁开」；宽限 0 与卡内「每次验证」统一口径。
 * 其余 token（防截屏/锁屏隐私/成绩遮罩等）原样沿用 [privacySecuritySummary] 的结果。
 */
internal fun privacySecuritySummaryForDisplay(
    settings: AppSettings,
    deviceLockSecure: Boolean = true
): String {
    val base = privacySecuritySummary(settings)
    if (!settings.appLockEnabled || deviceLockSecure) return base
    // fail-open：应用锁已开启但系统锁屏被移除 → 不拦截进入。首 token 换成醒目告警，
    // 并把小组件状态（组件隐藏/常显）保留在告警之后；其余 token 原样保留。
    val widgetWhenLocked = if (settings.widgetFollowsAppLock) "组件隐藏" else "组件常显"
    val rest = base.substringAfter(" · ", "")
    return if (rest.isBlank()) {
        "应用锁待恢复（系统锁屏已移除） · $widgetWhenLocked"
    } else {
        "应用锁待恢复（系统锁屏已移除） · $widgetWhenLocked · $rest"
    }
}

/** 学期与校区：校区 + 学期名称 + 总周数 + 开学第一周星期一（mm-dd）。 */
internal fun campusTermSummary(settings: AppSettings): String {
    val startDate = settings.semesterStartDate
    val monthDay = if (startDate.length >= 10) startDate.substring(5, 10) else startDate
    // 目录行已位于「学期与校区」分组下，“海滨校区”简为“海滨”可避免 1.0× 393dp 下最后一个“学”字孤行。
    val campusShort = settings.campus.label.removeSuffix("校区")
    return "$campusShort · ${settings.academicYearLabel} · ${settings.totalWeeks}周 · $monthDay 开学"
}

/** 外观、备份与关于：自动快照份数（数据安全状态最重要，放最前）+ 主题色 + 深浅模式 + 是否自定义壁纸。 */
internal fun appearanceBackupAboutSummary(settings: AppSettings, autoBackupCount: Int): String {
    val wallpaper = if (settings.scheduleBgFileName.isNotBlank()) "自定义壁纸" else "默认背景"
    return "${autoBackupCount.coerceAtLeast(0)} 份自动快照 · ${settings.themePalette.label} · ${settings.darkMode.label} · $wallpaper"
}

// ---------------------------------------------------------------------------
// 提醒 / 简报被系统阻止的纯判定与文案（F4）
// ---------------------------------------------------------------------------

/**
 * 系统层面对某类提醒的阻止原因：
 * - [NONE]：未被阻止（App 内开关本身关闭，或应用通知与对应通知频道都可用）；
 * - [APP_NOTIFICATIONS_OFF]：应用级通知权限未开启（`areNotificationsEnabled() == false`）；
 * - [CHANNEL_OFF]：对应通知频道被单独关闭（`importance == IMPORTANCE_NONE`）。
 *
 * 应用级关闭优先于频道级：先让用户打开「海屿空间」的通知总开关，再谈具体类别。
 */
internal enum class ReminderNotificationBlock {
    NONE,
    APP_NOTIFICATIONS_OFF,
    CHANNEL_OFF
}

/**
 * 与 Android `NotificationManager.IMPORTANCE_NONE` 数值一致（0）。
 * 本文件只放纯 JVM 逻辑（不引用 Android 运行时），单测可直接覆盖完整矩阵。
 */
internal const val REMINDER_NOTIFICATION_IMPORTANCE_NONE = 0

/**
 * 判定某类提醒当前是否会被系统静默丢弃。纯函数：
 * - App 内开关关闭 → 不提示（[ReminderNotificationBlock.NONE]），避免在用户主动关闭时仍报红；
 * - 应用级通知关闭 → [ReminderNotificationBlock.APP_NOTIFICATIONS_OFF]；
 * - 对应频道 importance == IMPORTANCE_NONE → [ReminderNotificationBlock.CHANNEL_OFF]；
 * - 频道尚未创建 / [channelImportance] 为 null、或 importance 为其它值（MIN/LOW/DEFAULT/HIGH）→ 不阻止。
 */
internal fun reminderNotificationBlock(
    enabled: Boolean,
    appNotificationsEnabled: Boolean,
    channelImportance: Int?
): ReminderNotificationBlock = when {
    !enabled -> ReminderNotificationBlock.NONE
    !appNotificationsEnabled -> ReminderNotificationBlock.APP_NOTIFICATIONS_OFF
    channelImportance == REMINDER_NOTIFICATION_IMPORTANCE_NONE -> ReminderNotificationBlock.CHANNEL_OFF
    else -> ReminderNotificationBlock.NONE
}

/** 主提醒（上课 / 考试 / DDL）是否被系统阻止；[classChannelImportance] 取 `ClassReminderScheduler.CHANNEL_ID` 对应频道。 */
internal fun classReminderNotificationBlock(
    reminderEnabled: Boolean,
    appNotificationsEnabled: Boolean,
    classChannelImportance: Int?
): ReminderNotificationBlock =
    reminderNotificationBlock(reminderEnabled, appNotificationsEnabled, classChannelImportance)

/** 每日简报是否被系统阻止；[briefingChannelImportance] 取 `DAILY_BRIEFING_CHANNEL_ID` 对应频道。 */
internal fun dailyBriefingNotificationBlock(
    dailyBriefingEnabled: Boolean,
    appNotificationsEnabled: Boolean,
    briefingChannelImportance: Int?
): ReminderNotificationBlock =
    reminderNotificationBlock(dailyBriefingEnabled, appNotificationsEnabled, briefingChannelImportance)

/** 与 `ClassReminderScheduler.ensureChannel` / `ensureDailyBriefingChannel` 里的频道名称保持一致（源码护栏锁定）。 */
internal const val CLASS_REMINDER_NOTIFICATION_CHANNEL_LABEL = "上课、考试与作业 DDL 提醒"
internal const val DAILY_BRIEFING_NOTIFICATION_CHANNEL_LABEL = "每日课程简报"

/**
 * 主提醒被系统阻止时在「课前提醒」区展示的红字；未被阻止（含开关关闭）返回 null。
 * 文案明确区分「系统通知权限未开启」（应用级）与「通知类别被关闭」（频道级）。
 */
internal fun classReminderBlockedWarning(
    reminderEnabled: Boolean,
    appNotificationsEnabled: Boolean,
    classChannelImportance: Int?
): String? = when (classReminderNotificationBlock(reminderEnabled, appNotificationsEnabled, classChannelImportance)) {
    ReminderNotificationBlock.NONE -> null
    ReminderNotificationBlock.APP_NOTIFICATIONS_OFF ->
        "系统通知权限未开启，上课、考试与 DDL 提醒目前不会显示；请到系统设置允许「海屿空间」发送通知后重试。"
    ReminderNotificationBlock.CHANNEL_OFF ->
        "通知类别被关闭（「$CLASS_REMINDER_NOTIFICATION_CHANNEL_LABEL」），上课、考试与 DDL 提醒目前不会显示；" +
            "请到系统设置的「海屿空间」通知页重新开启该类别后重试。"
}

/**
 * 每日简报被系统阻止时在「每日课程简报」区展示的红字；未被阻止（含开关关闭）返回 null。
 * 应用级文案沿用既有措辞；频道级文案明确指出被关闭的通知类别。
 */
internal fun dailyBriefingBlockedWarning(
    dailyBriefingEnabled: Boolean,
    appNotificationsEnabled: Boolean,
    briefingChannelImportance: Int?
): String? = when (dailyBriefingNotificationBlock(dailyBriefingEnabled, appNotificationsEnabled, briefingChannelImportance)) {
    ReminderNotificationBlock.NONE -> null
    ReminderNotificationBlock.APP_NOTIFICATIONS_OFF ->
        "系统通知权限未开启，每日课程简报目前不会显示；请到系统设置允许「海屿空间」发送通知后重试。"
    ReminderNotificationBlock.CHANNEL_OFF ->
        "通知类别被关闭（「$DAILY_BRIEFING_NOTIFICATION_CHANNEL_LABEL」），每日课程简报目前不会显示；" +
            "请到系统设置的「海屿空间」通知页重新开启该类别后重试。"
}
