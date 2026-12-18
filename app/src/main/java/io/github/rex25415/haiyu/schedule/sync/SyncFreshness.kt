package io.github.rex25415.haiyu.schedule.sync

/** 本地同步时间未知时的展示文案（绝不把 epoch 0 显示成 1970）。 */
const val UNKNOWN_SYNC_FRESHNESS = "未知"

/**
 * 把“上次同步时间”格式化成用户能一眼读懂的新鲜度：
 * 刚刚 / N 分钟前 / N 小时前 / N 天前 / 未知。
 *
 * - 优先用 [lastSyncEpochMs]（毫秒时间戳）；<= 0 时视为旧数据没有写入时间戳，
 *   回退到 [lastSyncTime] 文本（例如 "12-18 16:30"），两者都没有则返回 [UNKNOWN_SYNC_FRESHNESS]。
 * - 设备时钟回拨导致的时间戳在未来时，按“刚刚”处理，不显示负数。
 * - 纯函数，不读系统时钟，便于 JVM 单测。
 */
fun formatSyncFreshness(lastSyncEpochMs: Long, lastSyncTime: String, nowMs: Long): String {
    if (lastSyncEpochMs > 0L) {
        val elapsed = (nowMs - lastSyncEpochMs).coerceAtLeast(0L)
        val minute = 60_000L
        val hour = 60L * minute
        val day = 24L * hour
        return when {
            elapsed < minute -> "刚刚"
            elapsed < hour -> "${elapsed / minute} 分钟前"
            elapsed < day -> "${elapsed / hour} 小时前"
            else -> "${elapsed / day} 天前"
        }
    }
    return lastSyncTime.trim().ifEmpty { UNKNOWN_SYNC_FRESHNESS }
}

/** 是否已有任何可展示的同步时间记录（epoch 或旧版文本）。 */
fun hasSyncFreshnessRecord(lastSyncEpochMs: Long, lastSyncTime: String): Boolean =
    lastSyncEpochMs > 0L || lastSyncTime.isNotBlank()
