package io.github.rex25415.haiyu.schedule.reminder

import java.time.ZoneId
import java.util.Locale

/** 需要做锁屏脱敏的通知类型。 */
internal enum class ReminderNotificationKind { CLASS, DDL, EXAM, DAILY_BRIEFING }

/** 锁屏 publicVersion 使用的固定通用文案。 */
internal data class LockScreenPublicContent(
    val title: String,
    val body: String
)

/**
 * 锁屏脱敏策略（纯函数，fail-closed）：
 * - `lockScreenPrivacy` 开启 → 脱敏；
 * - `appLockEnabled` 开启 → 同样脱敏（通知详情本身就是锁屏后的隐私面，不要求用户先手动打开锁屏隐私）；
 * - 设置未知/读取异常（[settingsKnown]=false）→ 脱敏。
 * 只有三者都不成立（已知设置、两项都关）才允许锁屏显示完整详情。
 */
internal fun shouldRedactLockScreenNotification(
    lockScreenPrivacy: Boolean,
    appLockEnabled: Boolean,
    settingsKnown: Boolean = true
): Boolean = !settingsKnown || lockScreenPrivacy || appLockEnabled

/**
 * 锁屏通知隐私的纯逻辑部分：
 * 不接收、不拼接任何课程名/教师/教室/座位号/DDL 标题/简报正文，只按类型返回固定通用文案，
 * 从结构上保证锁屏 publicVersion 不可能带入私密内容。解锁后的原通知仍由完整内容构建。
 */
internal fun lockScreenPublicContent(kind: ReminderNotificationKind): LockScreenPublicContent {
    val body = when (kind) {
        ReminderNotificationKind.CLASS -> "解锁后查看今日课程与考试提醒"
        ReminderNotificationKind.DDL -> "解锁后查看待办事项提醒"
        ReminderNotificationKind.EXAM -> "解锁后查看考试安排提醒"
        ReminderNotificationKind.DAILY_BRIEFING -> "解锁后查看今日课程与考试提醒"
    }
    return LockScreenPublicContent(title = "海屿空间提醒", body = body)
}

internal const val DEFAULT_DAILY_BRIEFING_MINUTE_OF_DAY = 420
internal const val MINUTES_PER_DAY = 24 * 60
/** 设置卡提供的每日简报时间预设：06:30 / 07:00 / 07:30 / 08:00 / 08:30。 */
internal val DAILY_BRIEFING_TIME_PRESET_MINUTES: List<Int> = listOf(390, 420, 450, 480, 510)

/** 设置值容错：任何 0..1439 之外的分钟数都 clamp，避免损坏备份/旧数据导致 Alarm 计算抛异常。 */
internal fun clampDailyBriefingMinuteOfDay(raw: Int): Int =
    raw.coerceIn(0, MINUTES_PER_DAY - 1)

internal fun dailyBriefingHourOfDay(raw: Int): Int = clampDailyBriefingMinuteOfDay(raw) / 60

internal fun dailyBriefingMinuteOfHour(raw: Int): Int = clampDailyBriefingMinuteOfDay(raw) % 60

/** UI 展示用（如 390 -> "06:30"，420 -> "07:00"），同时用于频道/提示文案避免写死 07:00。 */
internal fun formatDailyBriefingTimeLabel(raw: Int): String = String.format(
    Locale.US,
    "%02d:%02d",
    dailyBriefingHourOfDay(raw),
    dailyBriefingMinuteOfHour(raw)
)

/**
 * 按设置里的 `dailyBriefingMinuteOfDay` 计算下一次每日简报触发时刻（毫秒）。
 * 默认 420 = 07:00，与 `nextDailyBriefingTriggerMs` 的原默认行为完全一致；
 * 传入非法值会先 clamp 到 00:00..23:59，再调用原函数（原函数自身仍保留默认 7:00 参数）。
 */
internal fun nextDailyBriefingTriggerMsForMinuteOfDay(
    nowMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    minuteOfDay: Int
): Long = nextDailyBriefingTriggerMs(
    nowMs = nowMs,
    zoneId = zoneId,
    hour = dailyBriefingHourOfDay(minuteOfDay),
    minute = dailyBriefingMinuteOfHour(minuteOfDay)
)
