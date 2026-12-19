package io.github.rex25415.haiyu.schedule.data

import java.io.File

/**
 * `cache/exports` 导出文件保留策略（纯逻辑，可在普通 JVM 单测覆盖）。
 *
 * 背景：全量备份 JSON、加密备份、ICS、CSV、周课表 PNG 都写在 `cacheDir/exports`，
 * 每次导出新建一份且历史上从不清理，明文全量备份会长期滞留。
 *
 * 保守原则：
 * - 只处理本应用按固定前缀 + 固定后缀命名的导出文件，其它任何文件一律不碰；
 * - 修改时间在最近 [KEEP_WITHIN_MS] 内（或时间戳异常/未来）的文件一律保留；
 * - 其余文件再按修改时间倒序保留最新 [KEEP_LATEST_COUNT] 份，更旧的才删除。
 * 因此即使清理逻辑被误触发，最多只会删掉「既超过 24 小时又不在最新 12 份里」的本应用导出。
 */
internal object ExportRetention {

    const val KEEP_LATEST_COUNT = 12
    const val KEEP_WITHIN_MS = 24L * 60L * 60L * 1000L

    /**
     * 本应用导出文件名前缀（与各导出实现保持同步）：
     * - 海屿空间全量备份_<yyyyMMdd_HHmm>.json / 海屿空间加密备份_<yyyyMMdd_HHmm>.hyenc
     * - 海屿空间_广海_<millis>.ics
     * - 海屿空间_成绩_<millis>.csv / 海屿空间_课表_<millis>.csv
     * - 海屿空间_第<week>周_<millis>.png
     */
    private val APP_EXPORT_PREFIXES = listOf(
        "海屿空间全量备份_",
        "海屿空间加密备份_",
        "海屿空间_广海_",
        "海屿空间_成绩_",
        "海屿空间_课表_",
        "海屿空间_第"
    )

    private val APP_EXPORT_EXTENSIONS = listOf(".json", ".hyenc", ".ics", ".csv", ".png")

    /** 目录快照条目（文件名 + 修改时间），避免纯函数依赖 `java.io.File`。 */
    data class Snapshot(val name: String, val lastModifiedMs: Long)

    /** 仅「固定前缀 + 固定后缀」的文件名才算本应用导出；其它文件永远不进入候选。 */
    fun isOwnExportName(name: String): Boolean {
        if (name.isEmpty() || name.startsWith(".")) return false
        if (APP_EXPORT_EXTENSIONS.none { name.endsWith(it, ignoreCase = true) }) return false
        return APP_EXPORT_PREFIXES.any { name.startsWith(it) }
    }

    /**
     * 纯函数：返回应删除的文件名集合（无序）。
     * @param snapshots 目录内文件快照（可以包含其它文件，会被忽略）
     * @param nowMs 当前时间
     * @param keepLatest 无论多旧都保留的最新份数
     * @param keepWithinMs 无论多旧都保留的时间窗口
     */
    fun namesToDelete(
        snapshots: List<Snapshot>,
        nowMs: Long,
        keepLatest: Int = KEEP_LATEST_COUNT,
        keepWithinMs: Long = KEEP_WITHIN_MS
    ): List<String> {
        val own = snapshots.filter { isOwnExportName(it.name) }
        if (own.isEmpty()) return emptyList()
        val cutoff = nowMs - keepWithinMs.coerceAtLeast(0L)
        // 时间戳 <= 0（未知）或落在窗口内（含未来时间）一律保留，避免误删。
        val recent = own.filter { it.lastModifiedMs <= 0L || it.lastModifiedMs >= cutoff }
            .map { it.name }
            .toSet()
        // 「保留最新 N 份」只对窗口外的旧导出计数；24h 内的文件不占用这 N 个名额，
        // 否则一份刚导出的新文件会把一份本来应保留的旧备份挤出名额而误删。
        val keepNewest = own
            .filter { it.name !in recent }
            .sortedWith(
                compareByDescending<Snapshot> { it.lastModifiedMs }
                    .thenByDescending { it.name }
            )
            .take(keepLatest.coerceAtLeast(0))
            .map { it.name }
            .toSet()
        return own.map { it.name }.filter { it !in recent && it !in keepNewest }
    }

    /**
     * 在 IO 线程调用：清理 [directory] 下本应用的旧导出文件，返回删除数量。
     * 任何异常都吞掉并返回 0，绝不因清理失败影响启动流程。
     */
    fun cleanupDirectory(directory: File, nowMs: Long = System.currentTimeMillis()): Int {
        return try {
            if (!directory.isDirectory) return 0
            val files = directory.listFiles()
                ?.filter { it.isFile && isOwnExportName(it.name) }
                .orEmpty()
            if (files.isEmpty()) return 0
            val doomed = namesToDelete(
                snapshots = files.map { Snapshot(it.name, it.lastModified()) },
                nowMs = nowMs
            ).toSet()
            var removed = 0
            files.forEach { file ->
                if (file.name in doomed) {
                    try {
                        if (file.delete()) removed++
                    } catch (_: Exception) {
                    }
                }
            }
            removed
        } catch (_: Exception) {
            0
        }
    }
}
