package io.github.rex25415.haiyu.schedule.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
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
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GridRowDensity
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_TIME_PRESET_MINUTES
import io.github.rex25415.haiyu.schedule.reminder.BriefingPreviewNoteKind
import io.github.rex25415.haiyu.schedule.reminder.DailyBriefingPreview
import io.github.rex25415.haiyu.schedule.reminder.buildDailyBriefingPreview
import io.github.rex25415.haiyu.schedule.reminder.formatDailyBriefingTimeLabel
import io.github.rex25415.haiyu.schedule.ui.components.HaiyuCompactSegmentButton
import io.github.rex25415.haiyu.schedule.ui.components.SecuritySettingsCard
import io.github.rex25415.haiyu.schedule.ui.components.SettingSwitchRow
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import kotlinx.coroutines.delay

/** 设置页所有分段器组统一间距；分段器本身一律复用 HaiyuCompactSegmentButton（36dp 高 / 10dp 圆角 / 12sp）。 */
internal val SETTINGS_SEGMENT_SPACING = 6.dp

/** 开关关闭时仍可预先点选的分段组统一弱化透明度（保持可读，又明确“尚未生效”）。 */
internal const val INACTIVE_SEGMENT_ALPHA = 0.68f

/** 字体缩放超过该阈值（含 1.3× 档）时，并排等宽按钮改为上下堆叠，避免中文按钮文案被挤成省略号或溢出。 */
private const val STACK_BUTTONS_FONT_SCALE_THRESHOLD = 1.1f

/** 目录卡片圆角：与 Coastal Editorial 的纸面卡一致（18dp）。 */
internal val SETTINGS_DIRECTORY_CARD_SHAPE = RoundedCornerShape(HaiyuEditorial.CardRadius)

/**
 * 目录行摘要的排版层微调（不改 [settingsCategorySummary] 的纯函数输出 / 测试期望）：
 * V-15：保留 `settingsSummaryForDisplay(summary)` 供摘要规范与测试引用；
 * 实际渲染交由 [EditorialSummaryTokenFlow] 按词元换行，避免任何行尾挂孤立「·」或行首落「·」。
 */
private fun settingsSummaryForDisplay(summary: String): String = summary.replace(" · ", "\u00A0· ")

@Composable
private fun EditorialSummaryTokenFlow(
    formattedSummary: String,
    maxLines: Int,
    modifier: Modifier = Modifier
) {
    val tokens = remember(formattedSummary) {
        formattedSummary.split("\u00A0· ", " · ").map { it.trim() }.filter { it.isNotEmpty() }
    }
    if (tokens.isEmpty()) return
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val textStyle = HaiyuEditorial.Meta
    Layout(
        modifier = modifier,
        content = {
            tokens.forEachIndexed { idx, token ->
                if (idx > 0) {
                    Text(
                        text = " · ",
                        style = textStyle,
                        color = textColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = token,
                    style = textStyle,
                    color = textColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val maxW = constraints.maxWidth
        val lineGapPx = 2.dp.roundToPx()
        data class Positioned(val p: Placeable, val x: Int, val y: Int)
        val positioned = mutableListOf<Positioned>()
        var lineIndex = 0
        var cursorX = 0
        var cursorY = 0
        var lineH = 0
        var tokenIdx = 0
        var mIdx = 0
        while (mIdx < placeables.size && lineIndex < maxLines) {
            val sep = if (tokenIdx > 0) placeables[mIdx++] else null
            val tok = placeables[mIdx++]
            val needSepWidth = sep?.width ?: 0
            if (cursorX == 0) {
                positioned.add(Positioned(tok, 0, cursorY))
                cursorX = tok.width.coerceAtMost(maxW)
                lineH = maxOf(lineH, tok.height)
            } else if (cursorX + needSepWidth + tok.width <= maxW) {
                if (sep != null) {
                    positioned.add(Positioned(sep, cursorX, cursorY))
                    cursorX += sep.width
                    lineH = maxOf(lineH, sep.height)
                }
                positioned.add(Positioned(tok, cursorX, cursorY))
                cursorX += tok.width
                lineH = maxOf(lineH, tok.height)
            } else {
                lineIndex += 1
                if (lineIndex >= maxLines) break
                cursorY += lineH + lineGapPx
                cursorX = 0
                lineH = 0
                positioned.add(Positioned(tok, 0, cursorY))
                cursorX = tok.width.coerceAtMost(maxW)
                lineH = maxOf(lineH, tok.height)
            }
            tokenIdx += 1
        }
        val totalH = (cursorY + lineH).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, totalH) {
            positioned.forEach { it.p.placeRelative(it.x, it.y) }
        }
    }
}

/**
 * 一屏目录的单个分组行：Coastal Editorial contents 行的排版——左侧 serif 大号序号 01–05
 * （primary，收起时压低透明度）、serif 标题 + sans Meta 摘要、右侧细线圆环 chevron。
 * 整行 56dp 以上可点，Role.Button。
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
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
        },
        label = "settingsCategoryChevron"
    )
    val indexLabel = (category.ordinal + 1).toString().padStart(2, '0')
    // 2.0× 字号下原 2 行会把「锁屏隐私/成绩遮罩/简报时刻」等尾部状态省略；超大字号放宽到 3 行。
    val summaryMaxLines = if (LocalDensity.current.fontScale >= 1.6f) 3 else 2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .background(if (expanded) colorScheme.primary.copy(alpha = 0.04f) else Color.Transparent)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .clickable(
                onClickLabel = if (expanded) "收起${category.title}" else "展开${category.title}",
                role = Role.Button,
                onClick = onToggle
            )
            .padding(
                start = 16.dp,
                end = 14.dp,
                top = if (expanded) 12.dp else 10.dp,
                bottom = if (expanded) 12.dp else 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = indexLabel,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 24.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.sp
            ),
            color = colorScheme.primary.copy(alpha = if (expanded) 1f else 0.68f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.widthIn(min = 36.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = if (expanded) colorScheme.primary else colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // Round 12：仅收起时显示父级摘要；展开后由子项/工作台副标题承担细节，避免同一串
            // 配色/模式/背景状态在父行与首个子项连续重复两遍。
            if (shouldRenderSettingsDirectorySummary(expanded)) {
                Spacer(modifier = Modifier.height(2.dp))
                EditorialSummaryTokenFlow(
                    formattedSummary = settingsSummaryForDisplay(summary),
                    maxLines = summaryMaxLines,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        // 克制的展开控件：28dp 细线圆环里只放一枚 17dp chevron，展开时环与箭头染成墨绿。
        Surface(
            color = if (expanded) colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent,
            shape = CircleShape,
            border = BorderStroke(
                HaiyuEditorial.Hairline,
                if (expanded) {
                    colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    colorScheme.outlineVariant.copy(alpha = 0.9f)
                }
            ),
            modifier = Modifier.size(28.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (expanded) colorScheme.primary else colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(17.dp)
                        .rotate(chevronRotation)
                )
            }
        }
    }
}

/** 目录行摘要只在收起态渲染；展开态由子项承担细节（纯函数，便于 JVM 行为测试）。 */
internal fun shouldRenderSettingsDirectorySummary(expanded: Boolean): Boolean = !expanded

internal const val SETTINGS_UNDO_TITLE = "可撤销上次批量覆盖"
internal const val SETTINGS_UNDO_BODY = "上次批量操作前的快照仍可恢复"
internal const val SETTINGS_UNDO_ACTION = "去撤销"

/** 展开态「桌面小组件与数据备份」行的固定能力说明；自动快照份数置前，避免 1.3× 换行时数字被尾部省略。 */
internal const val BACKUP_DIRECTORY_FEATURES = "4 款小组件 · .ics 日历 · 全量备份"

/**
 * 展开态备份目录行副标题：把自动快照份数放最前（与折叠摘要“N 份自动快照”一致），
 * 负数钳到 0；0 份时明确显示“0 份自动快照”而非隐藏或负数。
 * 副标题在 [WorkbenchDirectoryRow] 中 `maxLines = 2`：1.0× 约 2 行、1.3× 仍可 2 行容纳全句。
 */
internal fun backupDirectorySubtitle(autoBackupCount: Int): String =
    "${autoBackupCount.coerceAtLeast(0)} 份自动快照 · $BACKUP_DIRECTORY_FEATURES"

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

/** 展开区顶部 / 分节用的发丝线（不套卡，让纸面一通到底）。 */
@Composable
private fun SettingsSectionRule(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
) {
    EditorialHairline(modifier = modifier, color = color)
}

/** 展开区内的小节眉题：sans overline，像目录条目下的栏目小标。 */
@Composable
private fun SettingsSectionOverline(text: String) {
    EditorialOverline(
        text = text,
        color = MaterialTheme.colorScheme.primary
    )
}

/** 相邻开关行之间的极轻发丝线：比小节线更淡，只负责把纸面列表串起来。 */
@Composable
private fun SettingsSwitchRowRule() {
    EditorialHairline(
        modifier = Modifier.padding(horizontal = 2.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)
    )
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
            .padding(start = 16.dp, end = 14.dp, bottom = 16.dp)
    ) {
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionOverline("周次与考试")
        Spacer(modifier = Modifier.height(2.dp))
        SettingSwitchRow(
            title = "显示非本周课程",
            subtitle = "其他周的课程以虚线条目预览，仅显示课名",
            checked = settings.showNonCurrentWeekCourses,
            onCheckedChange = { v -> onUpdateSettings { it.copy(showNonCurrentWeekCourses = v) } }
        )
        SettingsSwitchRowRule()
        SettingSwitchRow(
            title = "每周固定显示周一至周日（含周末）",
            subtitle = "关闭时若整学期周末均无排课则显示周一至周五",
            checked = settings.showWeekend,
            onCheckedChange = { v -> onUpdateSettings { it.copy(showWeekend = v) } }
        )
        SettingsSwitchRowRule()
        SettingSwitchRow(
            title = "在周课表中显示考试安排",
            subtitle = "期末周把已同步考试卡片投影到对应周",
            checked = settings.showExamsOnTimetable,
            onCheckedChange = { v -> onUpdateSettings { it.copy(showExamsOnTimetable = v) } }
        )
        Spacer(modifier = Modifier.height(8.dp))
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionOverline("课表行高密度")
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
    snapshot: AppDataSnapshot,
    settings: AppSettings = snapshot.settings,
    exactAlarmGranted: Boolean,
    notificationsEnabled: Boolean,
    classReminderChannelImportance: Int? = null,
    dailyBriefingChannelImportance: Int? = null,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onToggleDailyBriefing: (Boolean) -> Unit,
    onTestNotification: () -> Unit,
    onOpenOemGuide: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // 下次简报的「今天/明天」与预览内容只在「提醒与简报」展开时按 30 秒粒度对齐时钟，
    // 跨过设定时刻或午夜后标签自动切换；退后台（非 RESUMED）暂停、回前台立即对齐一次，
    // 该协程随本组收起或页面离开 RESUMED 而取消，不是后台轮询。
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            nowMs = System.currentTimeMillis()
            while (true) {
                delay(30_000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }
    var showBriefingPreview by remember { mutableStateOf(false) }
    val dailyBriefingPreview = remember(
        snapshot,
        nowMs,
        notificationsEnabled,
        dailyBriefingChannelImportance
    ) {
        buildDailyBriefingPreview(
            snapshot = snapshot,
            nowMs = nowMs,
            appNotificationsEnabled = notificationsEnabled,
            briefingChannelImportance = dailyBriefingChannelImportance
        )
    }
    // F4：主提醒与每日简报各自判断「应用级通知关闭 / 对应通知频道被单独关闭」，只展示红字提示，
    // 不改变开关、权限申请或测试通知的行为。
    val classReminderBlockedWarningText = classReminderBlockedWarning(
        reminderEnabled = settings.reminderEnabled,
        appNotificationsEnabled = notificationsEnabled,
        classChannelImportance = classReminderChannelImportance
    )
    val dailyBriefingBlockedWarningText = dailyBriefingBlockedWarning(
        dailyBriefingEnabled = settings.dailyBriefingEnabled,
        appNotificationsEnabled = notificationsEnabled,
        briefingChannelImportance = dailyBriefingChannelImportance
    )
    val fontScale = LocalDensity.current.fontScale
    // 1.3× 大字号下 4 个「10分钟/15分钟…」并排会被选中的对勾挤到省略；改为 2×2 两行两列。
    val reminderMinuteChunkSize = if (fontScale > STACK_BUTTONS_FONT_SCALE_THRESHOLD) 2 else 4
    val useSingleRowBriefingTimes = fontScale <= STACK_BUTTONS_FONT_SCALE_THRESHOLD
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 14.dp, bottom = 16.dp)
    ) {
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionOverline("课前提醒")
        Spacer(modifier = Modifier.height(2.dp))
        SettingSwitchRow(
            title = "开启上课与考试前自动提醒",
            subtitle = "按所在校区错峰时间推送教室提醒，考前 1 小时同步推送考场与座号",
            checked = settings.reminderEnabled,
            onCheckedChange = onToggleReminder
        )
        if (classReminderBlockedWarningText != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = classReminderBlockedWarningText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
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
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                border = BorderStroke(
                    HaiyuEditorial.Hairline,
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .size(16.dp)
                            .align(Alignment.Top)
                            .padding(top = 2.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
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
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionOverline("每日课程简报")
        Spacer(modifier = Modifier.height(2.dp))
        SettingSwitchRow(
            title = "开启定时简报",
            subtitle = if (settings.dailyBriefingEnabled) {
                "每日 ${formatDailyBriefingTimeLabel(settings.dailyBriefingMinuteOfDay)} 推送今日课程、考试与 DDL 摘要"
            } else {
                "默认关闭；开启后不影响上课、考试与 DDL 提醒"
            },
            checked = settings.dailyBriefingEnabled,
            onCheckedChange = onToggleDailyBriefing
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dailyBriefingPreview.scheduleStatusText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (settings.dailyBriefingEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            )
            TextButton(
                onClick = { showBriefingPreview = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("预览下次简报", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        if (dailyBriefingBlockedWarningText != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = dailyBriefingBlockedWarningText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "推送时间",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (!settings.dailyBriefingEnabled) {
                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(
                        HaiyuEditorial.Hairline,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                    )
                ) {
                    Text(
                        text = "开启后生效",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (useSingleRowBriefingTimes) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .alpha(if (settings.dailyBriefingEnabled) 1f else INACTIVE_SEGMENT_ALPHA)
            ) {
                DAILY_BRIEFING_TIME_PRESET_MINUTES.forEach { minuteOfDay ->
                    val selected = settings.dailyBriefingMinuteOfDay == minuteOfDay
                    BriefingTimeCompactChip(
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
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    // 放大字号下 5 个简报时刻预设分 3+2 两行展示，单选组挂在外层 Column 上（1/5），不按行拆组。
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
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (settings.dailyBriefingEnabled) {
                "选择后保存并重排；关闭后不再发送。"
            } else {
                "选择后保存；开启后按所选时间发送。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(12.dp))
        SettingsResponsiveButtonRow(
            firstWeight = 1f,
            secondWeight = 1.25f,
            first = { buttonModifier ->
                OutlinedButton(
                    onClick = onTestNotification,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Text("发一条测试提醒", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            second = { buttonModifier ->
                OutlinedButton(
                    onClick = onOpenOemGuide,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Icon(Icons.Rounded.BatterySaver, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("防杀后台保活指南", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }
    if (showBriefingPreview) {
        DailyBriefingPreviewDialog(
            preview = dailyBriefingPreview,
            onDismiss = { showBriefingPreview = false }
        )
    }
}

/**
 * 「预览下次简报」弹窗：展示与真实定时通知同源的标题 + 正文（buildDailyBriefing），
 * 以及下次发送时间/状态说明（已关闭、示例态、通知被阻止）。正文最长 500 字，
 * 整块内容纵向可滚动；1.3× / 小屏下标题、正文与状态说明都不会被裁掉。
 */
@Composable
internal fun DailyBriefingPreviewDialog(
    preview: DailyBriefingPreview,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialDialogShape,
        tonalElevation = 0.dp,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "下次简报预览",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = preview.scheduleStatusText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (preview.enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        preview.statusNotes.forEach { note ->
                            Text(
                                text = note.text,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (note.kind) {
                                    BriefingPreviewNoteKind.NOTIFICATION_BLOCKED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        HaiyuEditorial.Hairline,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = preview.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(HaiyuEditorial.Hairline)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        )
                        Text(
                            text = preview.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 21.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

// ---------------------------------------------------------------------------
// ③ 应用锁与隐私保护（成绩隐私遮罩 + 改为纸面细线小节的 SecuritySettingsCard）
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
                .padding(start = 16.dp, end = 14.dp, bottom = 14.dp)
        ) {
            SettingsSectionRule()
            Spacer(modifier = Modifier.height(10.dp))
            SettingsSectionOverline("成绩隐私遮罩")
            Spacer(modifier = Modifier.height(2.dp))
            SettingSwitchRow(
                title = "进入学业页时隐藏成绩与 GPA",
                subtitle = "打开「学业 → 成绩」时先隐藏，点「本次显示」临时查看；离开或回后台后自动恢复。",
                checked = settings.privacyShieldGrades,
                onCheckedChange = { v ->
                    onUpdateSettings { it.copy(privacyShieldGrades = v) }
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "仅界面遮罩而非加密，截图录屏或投屏时请自行注意。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // 不再套第二层圆角卡：SecuritySettingsCard 自带发丝线小节，直接续在同一张纸面上。
        SecuritySettingsCard(
            settings = settings,
            onUpdateSettings = onUpdateSettings,
            modifier = Modifier.padding(start = 16.dp, end = 14.dp, bottom = 16.dp)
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
            .padding(start = 16.dp, end = 14.dp, bottom = 16.dp)
    ) {
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionOverline("所在校区")
        Spacer(modifier = Modifier.height(6.dp))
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
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = formatCampusDescTwoLines(settings.campus),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                .clickable(
                    role = Role.Button,
                    onClickLabel = "选择开学第一周星期一",
                    onClick = onOpenDatePicker
                )
                .padding(start = 2.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "开学第一周星期一",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "${settings.semesterStartDate}（自动从日历对齐周一）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text("选日期", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
        SettingsSwitchRowRule()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                .clickable(
                    role = Role.Button,
                    onClickLabel = "编辑学期名称与总周数",
                    onClick = onOpenTermMeta
                )
                .padding(start = 2.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "学期名称与总周数",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "${settings.academicYearLabel} · 共 ${settings.totalWeeks} 周",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text("编辑", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsResponsiveButtonRow(
            first = { buttonModifier ->
                OutlinedButton(
                    onClick = onOpenBellRef,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("三校区作息表", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            second = { buttonModifier ->
                OutlinedButton(
                    onClick = onOpenCampusServices,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = buttonModifier,
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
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
    onOpenFeedback: () -> Unit,
    autoBackupCount: Int = 0
) {
    val colorScheme = MaterialTheme.colorScheme
    val darkSurface = colorScheme.isDarkSurfaceScheme()
    val previewScheme = remember(settings.themePalette, darkSurface) {
        haiYuColorScheme(settings.themePalette, isDark = darkSurface)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 14.dp, bottom = 16.dp)
    ) {
        SettingsSectionRule()
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSectionOverline("外观与工具")
        Spacer(modifier = Modifier.height(4.dp))
        val hasBg = settings.scheduleBgFileName.isNotBlank()
        WorkbenchDirectoryRow(
            icon = Icons.Outlined.Palette,
            title = "主题装扮与课表壁纸",
            subtitle = "${settings.themePalette.label} · ${settings.darkMode.label} · ${if (hasBg) "已设自定义壁纸" else "默认背景"}",
            showBadge = false,
            trailingPreview = {
                ThemePaletteDotTriplet(
                    background = previewScheme.background,
                    primary = previewScheme.primary,
                    tertiary = previewScheme.tertiary,
                    ringColor = colorScheme.surfaceContainerLowest
                )
            },
            onClick = onOpenAppearance
        )
        SettingsSwitchRowRule()
        WorkbenchDirectoryRow(
            icon = Icons.Outlined.Widgets,
            title = "桌面小组件与数据备份",
            subtitle = backupDirectorySubtitle(autoBackupCount),
            showBadge = false,
            onClick = onOpenWidgetsBackup
        )
        SettingsSwitchRowRule()
        WorkbenchDirectoryRow(
            icon = Icons.Outlined.SystemUpdate,
            title = "应用更新、分享与开源合规",
            subtitle = if (availableUpdate != null) {
                "发现新版本 v${availableUpdate.versionName} · 点击升级"
            } else {
                "v${BuildConfig.VERSION_NAME} · 签名验真 · PolyForm 开源"
            },
            showBadge = availableUpdate != null,
            onClick = onOpenAboutUpdate
        )
        SettingsSwitchRowRule()
        WorkbenchDirectoryRow(
            icon = Icons.Rounded.ChatBubbleOutline,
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
        // Round 12：改为中性纸面提示条（不再用桃色 tertiaryContainer 像告警），副文案只留一句
        // “上次批量操作前的快照仍可恢复”；六类明细计数继续在备份 sheet 的「撤销上次批量覆盖 · …」展示。
        if (!safetySnapshotSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                border = BorderStroke(
                    HaiyuEditorial.Hairline,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                    .clickable(
                        onClickLabel = "去撤销上次批量覆盖",
                        role = Role.Button,
                        onClick = onOpenWidgetsBackup
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = SETTINGS_UNDO_TITLE,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = SETTINGS_UNDO_BODY,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = SETTINGS_UNDO_ACTION,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * 外观/备份/关于 4 个目录入口行（弹 sheet 的行为保持原样）。
 * Coastal Editorial 纸面细线列表：去掉薄荷方形图标底块，只留一枚墨绿细线图标、
 * 标题/摘要双行与细 chevron；不再用彩色方块抢目录行的视觉重心。
 * 1.3× 下副标题允许 2 行完整显示；整行最小 56dp 便于点按。
 */
@Composable
internal fun WorkbenchDirectoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showBadge: Boolean,
    trailingPreview: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
            .clickable(
                role = Role.Button,
                onClickLabel = title,
                onClick = onClick
            )
            .padding(start = 2.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (showBadge) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingPreview != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingPreview()
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            modifier = Modifier.size(17.dp)
        )
    }
}

/** SM-07：1.0× 单行放下 5 个简报预设时刻，选中态用底部 2dp 墨绿微条替代对勾，消除 3+2 右侧空洞。 */
@Composable
private fun BriefingTimeCompactChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val darkSurface = colorScheme.isDarkSurfaceScheme()
    val reducedMotion = LocalReducedMotion.current
    val shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    val targetBg = when {
        selected && darkSurface -> colorScheme.primaryContainer
        selected -> colorScheme.primary.copy(alpha = 0.12f)
        else -> colorScheme.surfaceContainerLow
    }
    val targetFg = when {
        selected && darkSurface -> colorScheme.onPrimaryContainer
        selected -> colorScheme.primary
        else -> colorScheme.onSurface
    }
    val bgColor by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (reducedMotion) snap() else tween(160, easing = HaiyuMotion.TideEaseOut),
        label = "briefingChipBg"
    )
    val fgColor by animateColorAsState(
        targetValue = targetFg,
        animationSpec = if (reducedMotion) snap() else tween(160, easing = HaiyuMotion.TideEaseOut),
        label = "briefingChipFg"
    )
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = bgColor,
            shape = shape,
            border = BorderStroke(
                if (selected) 1.dp else 0.7.dp,
                if (selected) colorScheme.primary.copy(alpha = if (darkSurface) 0.9f else 0.55f)
                else colorScheme.outlineVariant.copy(alpha = 0.75f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fgColor,
                    maxLines = 1,
                    softWrap = false
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 3.dp)
                            .width(16.dp)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(colorScheme.primary)
                    )
                }
            }
        }
    }
}

/** SM-10：3 个重叠的 10dp 当前配色预览微点（纸底 + 主色 + 赭陶/第三强调色）。 */
@Composable
private fun ThemePaletteDotTriplet(
    background: Color,
    primary: Color,
    tertiary: Color,
    ringColor: Color
) {
    Box(
        modifier = Modifier
            .width(24.dp)
            .height(12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(background)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), CircleShape)
        )
        Box(
            modifier = Modifier
                .offset(x = 7.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(primary)
                .border(1.dp, ringColor, CircleShape)
        )
        Box(
            modifier = Modifier
                .offset(x = 14.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(tertiary)
                .border(1.dp, ringColor, CircleShape)
        )
    }
}

/** SM-09：校区错峰作息显式分为 2 行，避免「3-4节」与具体时刻被自动换行劈开。 */
private fun formatCampusDescTwoLines(campus: GdouCampus): String = when (campus) {
    GdouCampus.HUGUANG -> "广学楼 / 明德楼（其余教学楼按常规作息）\n错峰：3-4 节 10:05–11:35 · 7-8 节 16:25–17:50"
    GdouCampus.HAIBIN -> "实验楼 / 实+房号 / 球场与方位场地\n错峰：3-4 节 10:05–11:35 · 7-8 节 16:25–17:50"
    GdouCampus.YANGJIANG -> "慎思楼 3-4 节 10:25–12:00 · 非慎思楼 10:10–11:40\n错峰：全校区 7-8 节 16:20–17:55"
}
