package io.github.rex25415.haiyu.schedule.sync

/**
 * 一次同步/刷新/空教室操作的分阶段耗时与请求数快照（只含结构化数字与通道标签，
 * 不含任何 URL 查询参数、Cookie、学号等敏感信息）。
 */
data class SyncPerfProfile(
    val action: String = "",
    val channelLabel: String = "",
    val totalMs: Long = 0L,
    val phasesMs: Map<String, Long> = emptyMap(),
    val requestCount: Int = 0,
    val recordedAtMs: Long = 0L
)

/** 把 [SyncPerfProfile] 格式化为诊断/日志可直接展示的一行；空 profile 返回 null。 */
fun formatSyncPerfProfile(profile: SyncPerfProfile?): String? {
    if (profile == null || profile.action.isBlank()) return null
    val phaseText = profile.phasesMs.entries.joinToString(" · ") { "${it.key} ${it.value}ms" }
    return buildString {
        append("${profile.action}（${profile.channelLabel} · 总计 ${profile.totalMs}ms · 请求 ${profile.requestCount} 次）")
        if (phaseText.isNotBlank()) append("：$phaseText")
    }
}
