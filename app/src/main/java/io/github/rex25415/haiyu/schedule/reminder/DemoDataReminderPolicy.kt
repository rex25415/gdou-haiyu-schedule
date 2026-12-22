package io.github.rex25415.haiyu.schedule.reminder

/**
 * 示例态（`AppSettings.demoDataActive`）下系统提醒/简报的纯门控（JVM 可直接单测）。
 *
 * 背景：加载示例课表会触发与真实同步相同的 [ClassReminderScheduler.rescheduleNextReminder]
 * 副作用。示例数据不是用户的真实课表，若照常排程/投递，用户会在示例态收到「即将上课」等
 * 真实提醒与每日简报。示例态只抑制**排程与投递**，不修改用户的 `reminderEnabled` /
 * `dailyBriefingEnabled` 开关；退出示例或同步/导入真实数据后 `demoDataActive=false`，
 * 原有开关按原值恢复生效。
 *
 * 用户主动触发的「发送测试通知」（[ClassReminderScheduler.sendTestNotification]）不经过这里：
 * 它只展示内置测试文案、不读取课表，示例态下仍应可用。
 */
internal fun shouldScheduleRealWorldReminders(demoDataActive: Boolean, reminderEnabled: Boolean): Boolean =
    reminderEnabled && !demoDataActive

internal fun shouldScheduleDailyBriefing(demoDataActive: Boolean, dailyBriefingEnabled: Boolean): Boolean =
    dailyBriefingEnabled && !demoDataActive

/**
 * 广播实际投递前的二次校验：课程/DDL/考试提醒与每日简报这四类「内容投递」action，
 * - 示例态下一律不展示；
 * - 真实数据下还要在投递瞬间复查用户开关：课程/DDL/考试提醒需要 `reminderEnabled`，
 *   每日简报需要 `dailyBriefingEnabled`。排程时已取消，这里兜住已入队在途闹钟、冷启超时重投，
 *   以及「关闭开关」与「已开始的 rescheduleNextReminder」竞态重新排上的旧闹钟。
 * 小组件午夜刷新、开机/时间变更重排、权限变更等非内容 action 不受这些开关影响（返回 true，照常处理）。
 *
 * 为什么还要在 Receiver 校验：用户可能在提醒/简报已开启并已入队之后才加载示例；排程时的取消
 * 与 250ms 合并刷新之间存在窗口，且系统时钟变更/开机广播也可能重新投递旧 PendingIntent。
 */
internal fun shouldDeliverScheduledReminder(
    action: String?,
    demoDataActive: Boolean,
    reminderEnabled: Boolean,
    dailyBriefingEnabled: Boolean
): Boolean = when (action) {
    ClassReminderScheduler.ACTION_CLASS_REMINDER,
    ClassReminderScheduler.ACTION_DDL_REMINDER,
    ClassReminderScheduler.ACTION_EXAM_REMINDER -> reminderEnabled && !demoDataActive
    ACTION_DAILY_BRIEFING -> dailyBriefingEnabled && !demoDataActive
    else -> true
}
