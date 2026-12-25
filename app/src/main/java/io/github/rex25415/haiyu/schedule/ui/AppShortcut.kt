package io.github.rex25415.haiyu.schedule.ui

/**
 * 桌面长按图标快捷入口。由 [MainActivity] 从启动 Intent 的 extra 解析后交给 [HaiyuApp] 消费。
 *
 * 只负责“跳到哪里”，不在这里执行同步/写入，避免 Activity 重建时重复副作用。
 */
enum class AppShortcut(val intentKey: String) {
    ADD_DDL("ddl"),
    EMPTY_CLASSROOM("empty_classroom"),
    REFRESH_SCHEDULE("refresh_schedule"),
    OPEN_AGENDA("agenda"),
    OPEN_DDL_LIST("ddl_list"),
    OPEN_EXAMS("exams"),
    OPEN_TODAY_SCHEDULE("schedule_today");

    companion object {
        const val ACTION = "io.github.rex25415.haiyu.schedule.action.APP_SHORTCUT"
        const val EXTRA_KEY = "shortcut_destination"

        /** 接受 manifest 与通知/小组件深链定义的稳定 key；大小写与首尾空白容错，未知值直接忽略。 */
        fun fromIntentKey(key: String?): AppShortcut? {
            val normalized = key?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.intentKey == normalized }
        }
    }
}
