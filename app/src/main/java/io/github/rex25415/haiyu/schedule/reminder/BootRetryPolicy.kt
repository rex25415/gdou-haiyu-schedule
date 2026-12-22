package io.github.rex25415.haiyu.schedule.reminder

/**
 * 冷进程提醒广播的启动等待与重试策略（P1-2）。
 *
 * 背景：`ClassReminderReceiver` 的 `goAsync()` 预算约 10s；启动加载（旧 schema 迁移写回、慢存储）
 * 极端情况下可能超过 3s。已经触发的一次性闹钟不会被系统再次投递，若等待超时直接 `return`，则该次
 * 提醒既不会展示也不会续排下一次——与「旧闹钟仍在」的假设不同。因此接收器单独使用更长的等待
 * 预算（6s，留出足够余量给 finish），超时后通过 AlarmManager 重投同一条广播（保留全部 extras 与
 * retry 计数），最多重试 [MAX_RETRIES] 次、延迟逐次拉长，确保慢启动时提醒仍能送达并恢复续排链。
 *
 * 这里只放纯逻辑，便于 JVM 单测；实际的 AlarmManager 调度在 `ClassReminderReceiver`。
 */
internal object BootRetryPolicy {
    /** 单次广播在 goAsync 里等待 AppStartup Ready 的上限；低于系统 ~10s 的广播超时预算。 */
    const val RECEIVER_WAIT_MS: Long = 6_000L

    /** 首次超时后最多重投的次数（retryCount 达到该值后不再安排）。 */
    const val MAX_RETRIES: Int = 2

    /** 第 [retryCount] 次重试（1 起）的延迟：15s、30s。 */
    fun retryDelayMs(retryCount: Int): Long = 15_000L * retryCount.coerceIn(1, MAX_RETRIES)

    /** 当前广播（已带 [retryCount] 次重试标记）超时后是否还应再投一次。 */
    fun shouldRetry(retryCount: Int): Boolean = retryCount < MAX_RETRIES

    /** 重投 PendingIntent 的高位 requestCode 基址，与 [ClassReminderScheduler] 的提醒/简报 requestCode 错开。 */
    const val REQUEST_CODE_BOOT_RETRY_BASE: Int = 0x6A000000

    /**
     * 重投请求码的唯一计算规则（接收器排重投与排程器取消旧重投共用，避免两处各写一份漂移）：
     * `BASE + (action.hashCode() and 0xFFFF) * 4 + (retryCount and 0x3)`。
     * `retryCount` 为即将携带到重投广播里的次数（1..[MAX_RETRIES]）。
     */
    fun bootRetryRequestCode(action: String?, retryCount: Int): Int {
        val actionHash = (action ?: "haiyu_boot_retry").hashCode() and 0xFFFF
        return REQUEST_CODE_BOOT_RETRY_BASE + actionHash * 4 + (retryCount and 0x3)
    }

    /** [ClassReminderReceiver] 可能为 [action] 入队的全部重投请求码（重试次数 1..[MAX_RETRIES]）。 */
    fun bootRetryRequestCodes(action: String?): List<Int> =
        (1..MAX_RETRIES).map { bootRetryRequestCode(action, it) }

    /**
     * 当前设置下应取消的「启动超时重投」：只针对被门控拦住的内容类广播（课程/DDL/考试提醒需要
     * `reminderEnabled`，每日简报需要 `dailyBriefingEnabled`，示例态一律取消），返回 (action, requestCode)。
     *
     * 关闭提醒/简报后旧重投不应再唤醒应用或展示通知；而仍开启的提醒（例如只关了提醒但开着每日简报）
     * 对应重投保留，保证冷启动重试在开启时仍有效。小组件刷新等非内容广播的重投不在取消范围内。
     */
    fun bootRetriesToCancel(
        demoDataActive: Boolean,
        reminderEnabled: Boolean,
        dailyBriefingEnabled: Boolean
    ): List<Pair<String, Int>> {
        val actions = buildList {
            if (demoDataActive || !reminderEnabled) {
                add(ClassReminderScheduler.ACTION_CLASS_REMINDER)
                add(ClassReminderScheduler.ACTION_DDL_REMINDER)
                add(ClassReminderScheduler.ACTION_EXAM_REMINDER)
            }
            if (demoDataActive || !dailyBriefingEnabled) {
                add(ACTION_DAILY_BRIEFING)
            }
        }
        return actions.flatMap { action ->
            bootRetryRequestCodes(action).map { requestCode -> action to requestCode }
        }
    }
}
