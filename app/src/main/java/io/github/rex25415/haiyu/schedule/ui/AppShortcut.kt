package io.github.rex25415.haiyu.schedule.ui

/**
 * 桌面长按图标快捷入口。由 [MainActivity] 从启动 Intent 的 extra 解析后交给 [HaiyuApp] 消费。
 *
 * 只负责“跳到哪里”，不在这里执行同步/写入，避免 Activity 重建时重复副作用。
 */
enum class AppShortcut {
    ADD_DDL,
    EMPTY_CLASSROOM,
    REFRESH_SCHEDULE;

    companion object {
        const val ACTION = "io.github.rex25415.haiyu.schedule.action.APP_SHORTCUT"
        const val EXTRA_KEY = "shortcut_destination"

        /** 接受 manifest 中定义的稳定 key；大小写与首尾空白容错，未知值直接忽略。 */
        fun fromIntentKey(key: String?): AppShortcut? = when (key?.trim()?.lowercase()) {
            "ddl" -> ADD_DDL
            "empty_classroom" -> EMPTY_CLASSROOM
            "refresh_schedule" -> REFRESH_SCHEDULE
            else -> null
        }
    }
}
