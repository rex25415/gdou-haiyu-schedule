package io.github.rex25415.haiyu.schedule.reminder

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.ui.screens.ReminderNotificationBlock
import io.github.rex25415.haiyu.schedule.ui.screens.dailyBriefingBlockedWarning
import io.github.rex25415.haiyu.schedule.ui.screens.dailyBriefingNotificationBlock
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** 预览里状态说明的分类，UI 据此决定排版/配色（通知被阻止用 error 色）。 */
internal enum class BriefingPreviewNoteKind {
    /** 每日简报开关关闭：不会发送。 */
    DISABLED,
    /** 示例数据：示例课表不会触发真实提醒。 */
    DEMO_DATA,
    /** 开关开启但系统通知被阻止：应用级通知未开启或简报频道被单独关闭。 */
    NOTIFICATION_BLOCKED
}

/** 一条预览状态说明（例如「已关闭」「示例数据」「通知被阻止」）。 */
internal data class BriefingPreviewNote(
    val kind: BriefingPreviewNoteKind,
    val text: String
)

/**
 * 「下一次每日课程简报」的只读预览模型（纯 JVM，不触达 Android / 通知 / 闹钟）：
 *
 * - [enabled]：App 内每日简报开关当前值；关闭时仍生成预览（「开启后会发什么」），但明确说明不会发送；
 * - [demoDataActive]：示例数据态；实时排程会跳过示例数据，预览只展示内容并说明不会触发真实提醒；
 * - [notificationBlock]：系统通知阻止原因（应用级 / 简报频道级 / 未阻止），与 RemindersCategoryBody 的红字同源；
 * - [nextTriggerMs] / [nextTriggerLabel]：按 `dailyBriefingMinuteOfDay` 求出的下一次触发时刻与「今天/明天/M月D日 HH:mm」标签
 *   （即使当前关闭也会给出「开启后」的假设时刻，方便用户判断）；
 * - [title] / [body]：直接取 `buildDailyBriefing(snapshot, 触发时刻)`，与真实定时通知同一入口、同一内容（含第 9 轮陈旧提示）；
 * - [scheduleStatusText]：小节与弹窗顶部的一行主状态（「下次发送：明天 07:00」/「当前已关闭」/示例态说明）；
 * - [statusNotes]：需要补充解释的状态说明（已关闭 / 示例态 / 通知被阻止），正常排期时为空。
 */
internal data class DailyBriefingPreview(
    val enabled: Boolean,
    val demoDataActive: Boolean,
    val notificationBlock: ReminderNotificationBlock,
    val nextTriggerMs: Long,
    val nextTriggerLabel: String,
    val title: String,
    val body: String,
    val scheduleStatusText: String,
    val statusNotes: List<BriefingPreviewNote>
)

/**
 * 计算并格式化「下一次简报」的相对标签：
 * - 触发日与 [nowMs] 在 [zoneId] 下的同一天 → `今天 HH:mm`；
 * - 触发日是次日 → `明天 HH:mm`（跨月/跨年仍用「明天」，不出现「12月32日」）；
 * - 其它更远的日期（通用兜底，也便于单测覆盖）→ `M月D日 HH:mm`。
 */
internal fun formatNextDailyBriefingTriggerLabel(
    nowMs: Long,
    nextTriggerMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): String {
    val nowDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    val trigger = Instant.ofEpochMilli(nextTriggerMs).atZone(zoneId)
    val triggerDate = trigger.toLocalDate()
    val dayLabel = when (triggerDate) {
        nowDate -> "今天"
        nowDate.plusDays(1) -> "明天"
        else -> "${triggerDate.monthValue}月${triggerDate.dayOfMonth}日"
    }
    val timeLabel = String.format(Locale.US, "%02d:%02d", trigger.hour, trigger.minute)
    return "$dayLabel $timeLabel"
}

/**
 * 构建「预览下次简报」数据。纯函数：不读系统时钟、不发通知、不写任何状态。
 *
 * @param snapshot 当前本地快照（示例态、陈旧同步提示、课程/考试/DDL 都从它读取）
 * @param nowMs 当前时刻（毫秒）；与 `nextDailyBriefingTriggerMsForMinuteOfDay` 同一时钟口径
 * @param zoneId 计算「今天/明天」与触发时刻所用时区，默认系统时区（与真实排程一致）
 * @param appNotificationsEnabled 应用级通知是否开启（由 SettingsScreen 读取系统通知开关后传入）
 * @param briefingChannelImportance 每日简报频道当前 importance；null 表示频道尚未创建（不视为阻止）
 */
internal fun buildDailyBriefingPreview(
    snapshot: AppDataSnapshot,
    nowMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    appNotificationsEnabled: Boolean = true,
    briefingChannelImportance: Int? = null
): DailyBriefingPreview {
    val settings = snapshot.settings
    val enabled = settings.dailyBriefingEnabled
    val demoDataActive = settings.demoDataActive
    // 与 ClassReminderScheduler.scheduleDailyBriefingInternal 完全相同的排程入口（同一份分钟设置与容错 clamp）。
    val nextTriggerMs = nextDailyBriefingTriggerMsForMinuteOfDay(
        nowMs = nowMs,
        zoneId = zoneId,
        minuteOfDay = settings.dailyBriefingMinuteOfDay
    )
    val nextTriggerLabel = formatNextDailyBriefingTriggerLabel(nowMs, nextTriggerMs, zoneId)
    // 与 ClassReminderReceiver 在触发时刻用当时的本地时间调用 buildDailyBriefing 同源：
    // 这里用触发时刻在该时区下的本地时间，得到真实通知会展示的同一标题与正文（含陈旧同步首行提示）。
    val triggerDateTime = Instant.ofEpochMilli(nextTriggerMs).atZone(zoneId).toLocalDateTime()
    val briefing = buildDailyBriefing(snapshot, triggerDateTime)

    val notificationBlock = dailyBriefingNotificationBlock(
        dailyBriefingEnabled = enabled,
        appNotificationsEnabled = appNotificationsEnabled,
        briefingChannelImportance = briefingChannelImportance
    )
    val scheduleStatusText = when {
        !enabled -> "当前已关闭"
        demoDataActive -> "当前为示例数据，不会触发真实提醒"
        else -> "下次发送：$nextTriggerLabel"
    }
    val notes = buildList {
        if (!enabled) {
            add(
                BriefingPreviewNote(
                    kind = BriefingPreviewNoteKind.DISABLED,
                    text = "当前已关闭：不会发送每日课程简报；开启后会按此内容在 $nextTriggerLabel 发送。"
                )
            )
        }
        if (demoDataActive) {
            add(
                BriefingPreviewNote(
                    kind = BriefingPreviewNoteKind.DEMO_DATA,
                    text = "示例数据仅用于预览：示例课表不会触发真实提醒，退出示例并同步真实课表后才会按设定时间发送。"
                )
            )
        }
        dailyBriefingBlockedWarning(
            dailyBriefingEnabled = enabled,
            appNotificationsEnabled = appNotificationsEnabled,
            briefingChannelImportance = briefingChannelImportance
        )?.let { warning ->
            add(BriefingPreviewNote(kind = BriefingPreviewNoteKind.NOTIFICATION_BLOCKED, text = warning))
        }
    }
    return DailyBriefingPreview(
        enabled = enabled,
        demoDataActive = demoDataActive,
        notificationBlock = notificationBlock,
        nextTriggerMs = nextTriggerMs,
        nextTriggerLabel = nextTriggerLabel,
        title = briefing.title,
        body = briefing.body,
        scheduleStatusText = scheduleStatusText,
        statusNotes = notes
    )
}
