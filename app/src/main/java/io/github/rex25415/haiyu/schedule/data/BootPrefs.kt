package io.github.rex25415.haiyu.schedule.data

import android.content.Context
import androidx.core.content.edit
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.DarkModeOption

/**
 * 首帧前需要知道的「最小设置镜像」：只有 5 个标量（主题 palette / 深浅模式 / 防截屏 / 应用锁开关 / 宽限分钟）。
 * 它只服务于「snapshot 还没加载完」时的窗口底色、FLAG_SECURE 与 loading 壳主题；**权威永远是 Ready 后的
 * AppDataSnapshot.settings**，绝不能用它决定是否解锁应用锁。
 */
internal data class BootPrefsSnapshot(
    val themePalette: AppThemePalette = AppThemePalette.HAIYU_MINT,
    val darkMode: DarkModeOption = DarkModeOption.SYSTEM,
    val screenCaptureProtected: Boolean = false,
    val appLockEnabled: Boolean = false,
    val appLockGraceMinutes: Int = 1
)

/** 纯函数编码：把状态里的 5 个标量映射成 SharedPreferences 的 String 值（值类型永久是 String，损坏不会 ClassCastException）。 */
internal fun encodeBootPrefs(snapshot: AppDataSnapshot): Map<String, String> {
    val settings = snapshot.settings
    return mapOf(
        BootPrefs.KEY_THEME_PALETTE to settings.themePalette.name,
        BootPrefs.KEY_DARK_MODE to settings.darkMode.name,
        BootPrefs.KEY_SCREEN_CAPTURE_PROTECTED to if (settings.screenCaptureProtected) "1" else "0",
        BootPrefs.KEY_APP_LOCK_ENABLED to if (settings.appLockEnabled) "1" else "0",
        BootPrefs.KEY_APP_LOCK_GRACE_MINUTES to settings.appLockGraceMinutes.coerceAtLeast(0).toString()
    )
}

/** 纯函数解码：未知枚举名 / 非法数字 / 缺失键一律回退默认值，永不抛异常。 */
internal fun decodeBootPrefs(raw: Map<String, String?>): BootPrefsSnapshot {
    val palette = AppThemePalette.entries.firstOrNull { it.name == raw[BootPrefs.KEY_THEME_PALETTE] }
        ?: AppThemePalette.HAIYU_MINT
    val darkMode = DarkModeOption.entries.firstOrNull { it.name == raw[BootPrefs.KEY_DARK_MODE] }
        ?: DarkModeOption.SYSTEM
    val grace = raw[BootPrefs.KEY_APP_LOCK_GRACE_MINUTES]?.toIntOrNull()?.coerceAtLeast(0) ?: 1
    return BootPrefsSnapshot(
        themePalette = palette,
        darkMode = darkMode,
        screenCaptureProtected = raw[BootPrefs.KEY_SCREEN_CAPTURE_PROTECTED] == "1",
        appLockEnabled = raw[BootPrefs.KEY_APP_LOCK_ENABLED] == "1",
        appLockGraceMinutes = grace
    )
}

/** 纯函数：解析启动壳/窗口用的深浅模式（SYSTEM 时看系统 uiMode 是否 night）。 */
internal fun resolveBootDarkMode(darkMode: DarkModeOption, systemInNightMode: Boolean): Boolean = when (darkMode) {
    DarkModeOption.SYSTEM -> systemInNightMode
    DarkModeOption.LIGHT -> false
    DarkModeOption.DARK -> true
}

/**
 * SharedPreferences 实现（独立小文件 [PREFS_NAME]，不与同步暖缓存/官方资讯缓存混用）：
 * - 读取发生在 MainActivity.onCreate 首帧前：一次 getSharedPreferences + 5 次 getString（文件极小，亚毫秒级）；
 * - 写入只在 [AppRepository.persist] 与 Ready 自愈时发生，值未变化不写；`apply()` 异步落盘，无同步 commit。
 * - SharedPreferences 首次打开会加载整份 XML，所以复用为主不新增其它 prefs 读取。
 */
internal class BootPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 上次已确认写入的值（内存缓存，避免每次 persist 都读 5 个 key）。 */
    @Volatile
    private var lastKnown: Map<String, String>? = null

    private fun readRaw(): Map<String, String?> {
        val out = LinkedHashMap<String, String?>(KEYS.size)
        for (key in KEYS) {
            out[key] = try {
                prefs.getString(key, null)
            } catch (_: Throwable) {
                null
            }
        }
        return out
    }

    fun read(): BootPrefsSnapshot = decodeBootPrefs(readRaw())

    /** 仅在 5 个标量相对上次写入发生变化时 `apply()`；任何异常静默（镜像失败最多退化为默认 Mint/浅色+沿用现状的防截屏时机）。 */
    fun syncFrom(snapshot: AppDataSnapshot) {
        try {
            val desired = encodeBootPrefs(snapshot)
            val known = lastKnown
            val current = if (known != null) known else readRaw().mapValues { it.value.orEmpty() }
            if (current == desired) {
                lastKnown = desired
                return
            }
            prefs.edit {
                desired.forEach { (key, value) -> putString(key, value) }
            }
            lastKnown = desired
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val PREFS_NAME = "haiyu_boot_state"
        const val KEY_THEME_PALETTE = "theme_palette"
        const val KEY_DARK_MODE = "dark_mode"
        const val KEY_SCREEN_CAPTURE_PROTECTED = "screen_capture_protected"
        const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        const val KEY_APP_LOCK_GRACE_MINUTES = "app_lock_grace_minutes"
        val KEYS: List<String> = listOf(
            KEY_THEME_PALETTE,
            KEY_DARK_MODE,
            KEY_SCREEN_CAPTURE_PROTECTED,
            KEY_APP_LOCK_ENABLED,
            KEY_APP_LOCK_GRACE_MINUTES
        )

        /** 首帧前只读取镜像：文件不存在 / 任何异常 → 默认 Mint + SYSTEM（与全新安装 AppSettings 默认一致）。 */
        fun read(context: Context): BootPrefsSnapshot {
            return try {
                BootPrefs(context).read()
            } catch (_: Throwable) {
                BootPrefsSnapshot()
            }
        }
    }
}
