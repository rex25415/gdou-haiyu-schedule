package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GridRowDensity
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_TIME_PRESET_MINUTES
import io.github.rex25415.haiyu.schedule.reminder.formatDailyBriefingTimeLabel
import io.github.rex25415.haiyu.schedule.ui.components.HaiyuCompactSegmentButton
import io.github.rex25415.haiyu.schedule.ui.components.SecuritySettingsCard
import io.github.rex25415.haiyu.schedule.ui.components.SettingSwitchRow
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager

/** 设置页所有分段器组统一间距；分段器本身一律复用 HaiyuCompactSegmentButton（36dp 高 / 10dp 圆角 / 12sp）。 */
internal val SETTINGS_SEGMENT_SPACING = 6.dp

/** 开关关闭时仍可预先点选的分段组统一弱化透明度（保持可读，又明确“尚未生效”）。 */
internal const val INACTIVE_SEGMENT_ALPHA = 0.68f

/** 字体缩放超过该阈值（含 1.3× 档）时，并排等宽按钮改为上下堆叠，避免中文按钮文案被挤成省略号或溢出。 */
private const val STACK_BUTTONS_FONT_SCALE_THRESHOLD = 1.1f

/** 目录卡片圆角：与全站柔和卡片一致。 */
internal val SETTINGS_DIRECTORY_CARD_SHAPE = RoundedCornerShape(20.dp)

/**
 * 一屏目录的单个分组行：整行 48dp 以上可点，Role.Button。
 * 语义：stateDescription = “已展开 / 已收起”，onClickLabel = “展开 / 收起 + 组名”；
 * 点击只切换展开键，不请求焦点。标题/摘要最多 2 行，1.3× 字号下不硬裁关键数字。
 */
@Composable
internal fun SettingsCategoryDirectoryRow(
    category: SettingsCategory,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "settingsCategoryChevron"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .clickable(
                onClickLabel = if (expanded) "收起${category.title}" else "展开${category.title}",
                role = Role.Button,
                onClick = onToggle
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = settingsCategoryIcon(category),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(22.dp)
                .rotate(chevronRotation)
        )
    }
}

private fun settingsCategoryIcon(category: SettingsCategory): ImageVector = when (category) {
    SettingsCategory.SCHEDULE_DISPLAY -> Icons.Rounded.CalendarMonth
    SettingsCategory.REMINDERS -> Icons.Rounded.NotificationsActive
    SettingsCategory.PRIVACY_SECURITY -> Icons.Rounded.Lock
    SettingsCategory.CAMPUS_TERM -> Icons.Rounded.School
    SettingsCategory.APPEARANCE_BACKUP_ABOUT -> Icons.Rounded.Tune
}

/**
 * 大字号自适应的并排按钮行：默认两列等宽并排；字体缩放超过阈值（含 1.3×）时改为上下堆叠、
 * 每个按钮占满整行，保证「三校区作息表 / 官网校历与公告 / 防杀后台保活指南 / 前往卸载旧版」
 * 这类中文按钮在 1.3× 下完整显示。
 */
@Composable
internal fun SettingsResponsiveButtonRow(
    modifier: Modifier = Modifier,
    firstWeight: Float = 1f,
    secondWeight: Float = 1f,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    val stackVertically = LocalDensity.current.fontScale > STACK_BUTTONS_FONT_SCALE_THRESHOLD
    if (stackVertically) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            first(Modifier.weight(firstWeight))
            second(Modifier.weight(secondWeight))
        }
    }
}

/** 展开区里的子小节标题（目前只有隐私组内的「成绩隐私遮罩」需要，避免与目录行标题重复）。 */
@Composable
private fun SettingsSubSectionHeader(
    icon: ImageVector,
    title: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// ---------------------------------------------------------------------------
// ① 课表显示（原「课表视图与行高密度」整卡）
// ---------------------------------------------------------------------------

@Composable
internal fun ScheduleDisplayCategoryBody(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
    ) {
        SettingSwitchRow(
            title = "显示非本周课程",
            subtitle = "空闲时段以安静虚线卡片预览其他周次排课（仅显示课名）",
            checked = settings.showNonCurrentWeekCourses,
            onCheckedChange = { v -> onUpdateSettings { it.copy(showNonCurrentWeekCourses = v) } }
        )
        SettingSwitchRow(
            title = "每周固定显示周一至周日（含周末）",
            subtitle = "关闭时若整学期周末均无排课则显示周一至周五",
            checked = settings.showWeekend,
            onCheckedChange = { v -> onUpdateSettings { it.copy(showWeekend = v) } }
        )
        SettingSwitchRow(
            title = "在周课表中显示考试安排",
            subtitle = "期末周自动把已同步考试以醒目卡片投影到对应周",
            checked = settings.showExamsOnTimetable,
            onCheckedChange = { v -> onUpdateSettings { it.copy(showExamsOnTimetable = v) } }
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        Text("课表行高密度", style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = when (settings.gridRowDensity) {
                GridRowDensity.COMPACT -> "当前已选「紧凑一屏」：按手机实际屏幕高度自适应铺满 1–10 节，一眼看全少滑动。"
                GridRowDensity.STANDARD -> "当前已选「标准舒适」：字号与行高均衡，适合日常浏览。"
                GridRowDensity.COMFORTABLE -> "当前已选「宽松大字」：加大格子行高并同步放大课表文字，阅读更省眼。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(SETTINGS_SEGMENT_SPACING),
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
        ) {
            GridRowDensity.entries.forEach { density ->
                HaiyuCompactSegmentButton(
                    label = density.label,
                    selected = settings.gridRowDensity == density,
                    modifier = Modifier.weight(1f),
                    onClick = { onUpdateSettings { it.copy(gridRowDensity = density) } }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// ② 提醒与简报（原「课前与考前精准提醒」整卡）
// ---------------------------------------------------------------------------

@Composable
internal fun RemindersCategoryBody(
    settings: AppSettings,
    exactAlarmGranted: Boolean,
    notificationsEnabled: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onToggleDailyBriefing: (Boolean) -> Unit,
    onTestNotification: () -> Unit,
    onOpenOemGuide: () -> Unit
) {
    val context = LocalContext.current
    // 1.3× 大字号下 4 个「10分钟/15分钟…」并排会被选中的对勾挤到省略；改为 2×2 两行两列。
    val reminderMinuteChunkSize = if (LocalDensity.current.fontScale > STACK_BUTTONS_FONT_SCALE_THRESHOLD) 2 else 4
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
    ) {
        SettingSwitchRow(
            title = "开启上课与考试前自动提醒",
            subtitle = "按所在校区错峰时间推送教室提醒，考前 1 小时同步推送考场与座号",
            checked = settings.reminderEnabled,
            onCheckedChange = onToggleReminder
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(SETTINGS_SEGMENT_SPACING),
            modifier = Modifier
                .fillMaxWidth()
                // 唯一的 selectableGroup：1.3× 拆成 2×2 两行时 4 个分钟档仍是同一单选组（1/4）。
                .selectableGroup()
                .then(if (!settings.reminderEnabled) Modifier.alpha(INACTIVE_SEGMENT_ALPHA) else Modifier)
        ) {
            listOf(10, 15, 20, 30).chunked(reminderMinuteChunkSize).forEach { rowMinutes ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(SETTINGS_SEGMENT_SPACING),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowMinutes.forEach { mins ->
                        HaiyuCompactSegmentButton(
                            label = "${mins}分钟",
                            selected = settings.reminderMinutesBefore == mins,
                            modifier = Modifier.weight(1f),
                            onClick = { onUpdateSettings { it.copy(reminderMinutesBefore = mins) } }
                        )
                    }
                    repeat(reminderMinuteChunkSize - rowMinutes.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        if (!settings.reminderEnabled) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "开启后按所选提前 ${settings.reminderMinutesBefore} 分钟推送提醒",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if ((settings.reminderEnabled || settings.dailyBriefingEnabled) && !exactAlarmGranted) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "未开启系统「精准闹钟」权限",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = "Android 12+ 可能延迟闹钟；开启后课表、考试、DDL 与简报提醒可按设定时间准点送达。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    TextButton(
                        onClick = { ClassReminderScheduler.openExactAlarmPermissionSettings(context) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("去开启", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 10.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        SettingSwitchRow(
            title = "每日课程简报（${formatDailyBriefingTimeLabel(settings.dailyBriefingMinuteOfDay)}）",
            subtitle = if (settings.dailyBriefingEnabled) {
                "已开启：每天 ${formatDailyBriefingTimeLabel(settings.dailyBriefingMinuteOfDay)} 推送今日课程、考试与 DDL 摘要；关闭后不影响上课、考试与 DDL 提醒"
            } else {
                "默认关闭；开启后每天 ${formatDailyBriefingTimeLabel(settings.dailyBriefingMinuteOfDay)} 推送今日课程、考试与 DDL 摘要，不影响上课、考试与 DDL 提醒"
            },
            checked = settings.dailyBriefingEnabled,
            onCheckedChange = onToggleDailyBriefing
        )
        if (settings.dailyBriefingEnabled && !notificationsEnabled) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "系统通知权限未开启，每日课程简报目前不会显示；请到系统设置允许「海屿空间」发送通知后重试。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "每日课程简报时间",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (!settings.dailyBriefingEnabled) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "开启后生效",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                // 5 个简报时刻预设分 3+2 两行展示，单选组挂在外层 Column 上（1/5），不按行拆组。
                .selectableGroup()
                .alpha(if (settings.dailyBriefingEnabled) 1f else INACTIVE_SEGMENT_ALPHA)
        ) {
            DAILY_BRIEFING_TIME_PRESET_MINUTES.chunked(3).forEach { rowPresets ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(SETTINGS_SEGMENT_SPACING),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowPresets.forEach { minuteOfDay ->
                        val selected = settings.dailyBriefingMinuteOfDay == minuteOfDay
                        HaiyuCompactSegmentButton(
                            label = formatDailyBriefingTimeLabel(minuteOfDay),
                            selected = selected,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!selected) {
                                    onUpdateSettings { it.copy(dailyBriefingMinuteOfDay = minuteOfDay) }
                                }
                            }
                        )
                    }
                    repeat(3 - rowPresets.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (settings.dailyBriefingEnabled) {
                "选择后保存并重排下一次简报；关闭每日课程简报后不会发送。"
            } else {
                "选择后保存；开启每日课程简报后按所选时间发送。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        SettingsResponsiveButtonRow(
            firstWeight = 1f,
            secondWeight = 1.25f,
            first = { buttonModifier ->
                OutlinedButton(
                    onClick = onTestNotification,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("发一条测试提醒", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            second = { buttonModifier ->
                FilledTonalButton(
                    onClick = onOpenOemGuide,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.BatterySaver, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("防杀后台保活指南", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// ③ 应用锁与隐私保护（成绩隐私遮罩 + 原样复用 SecuritySettingsCard）
// 目录行标题用「应用锁与隐私保护」，避免与卡内自带的「隐私与安全」标题重名（审查 L-3）。
// ---------------------------------------------------------------------------

@Composable
internal fun PrivacySecurityCategoryBody(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(2.dp))
            SettingsSubSectionHeader(
                icon = Icons.Rounded.VisibilityOff,
                title = "成绩隐私遮罩"
            )
            Spacer(modifier = Modifier.height(2.dp))
            SettingSwitchRow(
                title = "进入学业页时隐藏成绩与 GPA",
                subtitle = "开启后打开「学业 → 成绩」会先显示“成绩已隐藏”，点「本次显示」才临时展示；离开成绩页、切到后台或重新打开后会自动恢复隐藏。",
                checked = settings.privacyShieldGrades,
                onCheckedChange = { v ->
                    onUpdateSettings { it.copy(privacyShieldGrades = v) }
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(14.dp)
                            .padding(top = 1.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "仅本机界面遮罩，不是加密：适合教室、地铁等公共场合快速挡一下；截图、录屏、分享或投屏仍请自行注意。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        // 用一条分隔线明确切到下一子节；SecuritySettingsCard 组件本体与回调保持原样（无标题/容器参数可隐藏内层头）。
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        SecuritySettingsCard(
            settings = settings,
            onUpdateSettings = onUpdateSettings
        )
    }
}

// ---------------------------------------------------------------------------
// ④ 学期与校区（原「广海校区与学期校历」整卡）
// ---------------------------------------------------------------------------

@Composable
internal fun CampusTermCategoryBody(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenDatePicker: () -> Unit,
    onOpenTermMeta: () -> Unit,
    onOpenBellRef: () -> Unit,
    onOpenCampusServices: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(SETTINGS_SEGMENT_SPACING),
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
        ) {
            GdouCampus.entries.forEach { campus ->
                HaiyuCompactSegmentButton(
                    label = campus.label.removeSuffix("校区"),
                    selected = settings.campus == campus,
                    modifier = Modifier.weight(1f),
                    onClick = { onUpdateSettings { it.copy(campus = campus) } }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "${settings.campus.label}：${settings.campus.shortDesc}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onOpenDatePicker() }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("开学第一周星期一", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "${settings.semesterStartDate}（自动从日历对齐周一）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text("选日期", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onOpenTermMeta() }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("学期名称与总周数", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "${settings.academicYearLabel} · 共 ${settings.totalWeeks} 周",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text("编辑", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(modifier = Modifier.height(6.dp))
        SettingsResponsiveButtonRow(
            first = { buttonModifier ->
                OutlinedButton(
                    onClick = onOpenBellRef,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("三校区作息表", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            second = { buttonModifier ->
                FilledTonalButton(
                    onClick = onOpenCampusServices,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("官网校历与公告", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// ⑤ 外观、备份与关于（原 4 个 WorkbenchDirectoryRow 入口 + 可撤销快照提示）
// ---------------------------------------------------------------------------

@Composable
internal fun AppearanceBackupAboutCategoryBody(
    settings: AppSettings,
    availableUpdate: AppReleaseInfo?,
    safetySnapshotSummary: String?,
    onOpenAppearance: () -> Unit,
    onOpenWidgetsBackup: () -> Unit,
    onOpenAboutUpdate: () -> Unit,
    onOpenFeedback: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
    ) {
        val hasBg = settings.scheduleBgFileName.isNotBlank()
        WorkbenchDirectoryRow(
            icon = Icons.Rounded.Palette,
            title = "主题装扮与课表壁纸",
            subtitle = "${settings.themePalette.label} · ${settings.darkMode.label} · ${if (hasBg) "已设自定义壁纸" else "默认背景"}",
            showBadge = false,
            onClick = onOpenAppearance
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        WorkbenchDirectoryRow(
            icon = Icons.Rounded.Widgets,
            title = "桌面小组件与数据备份",
            subtitle = "4 款桌面小组件 · .ics 日历 · 全量备份",
            showBadge = false,
            onClick = onOpenWidgetsBackup
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        WorkbenchDirectoryRow(
            icon = Icons.Rounded.SystemUpdate,
            title = "应用更新、分享与开源合规",
            subtitle = if (availableUpdate != null) {
                "发现新版本 v${availableUpdate.versionName} · 点击升级"
            } else {
                "v${BuildConfig.VERSION_NAME} · 签名验真 · PolyForm 开源"
            },
            showBadge = availableUpdate != null,
            onClick = onOpenAboutUpdate
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        WorkbenchDirectoryRow(
            icon = Icons.Rounded.BugReport,
            title = "问题反馈、诊断与建议",
            subtitle = if (AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER.isNotBlank()) {
                "QQ 交流群 ${AppUpdateManager.FEEDBACK_QQ_GROUP_NUMBER} · 闲聊、诊断与建议"
            } else {
                "一键复制脱敏模板 · 报异常自动预填环境"
            },
            showBadge = false,
            onClick = onOpenFeedback
        )
        // 可撤销快照提示：折叠时摘要已显示快照份数；存在可撤销的操作前快照时在展开区常驻提示，
        // 点击回到「桌面小组件与数据备份」弹 sheet 里执行撤销（原撤销流程不变）。
        if (!safetySnapshotSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        onClickLabel = "去撤销上次批量覆盖",
                        role = Role.Button,
                        onClick = onOpenWidgetsBackup
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "可撤销上次批量覆盖",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = safetySnapshotSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "去撤销",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * 外观/备份/关于 4 个目录入口行（弹 sheet 的行为保持原样）。
 * 1.3× 下副标题允许 2 行完整显示；整行最小 56dp 便于点按。
 */
@Composable
internal fun WorkbenchDirectoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showBadge: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (showBadge) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0E9F6E))
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}
