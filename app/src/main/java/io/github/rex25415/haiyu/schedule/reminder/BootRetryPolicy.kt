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
}
