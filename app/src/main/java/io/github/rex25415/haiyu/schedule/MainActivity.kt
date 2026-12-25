package io.github.rex25415.haiyu.schedule

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rex25415.haiyu.schedule.data.AppBootState
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.AppStartup
import io.github.rex25415.haiyu.schedule.data.BootPrefs
import io.github.rex25415.haiyu.schedule.data.BootPrefsSnapshot
import io.github.rex25415.haiyu.schedule.data.resolveBootDarkMode
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.ui.AppShortcut
import io.github.rex25415.haiyu.schedule.ui.AppLockGuard
import io.github.rex25415.haiyu.schedule.ui.HaiyuApp
import io.github.rex25415.haiyu.schedule.ui.HaiyuBootErrorShell
import io.github.rex25415.haiyu.schedule.ui.HaiyuBootShell
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTheme
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import io.github.rex25415.haiyu.schedule.util.CrashLog

/**
 * 可存入 `savedInstanceState` 的通知权限请求意图（D12-3 / K-03）：
 * 避免在 Activity 内存持有 lambda，防止系统权限弹窗期间重建或进程回收后丢失开关/提示回调。
 */
enum class NotificationPermissionAction {
    ENABLE_REMINDER,
    ENABLE_DAILY_BRIEFING,
    SEND_TEST;

    companion object {
        const val STATE_KEY = "pending_notification_permission_action"

        fun fromName(name: String?): NotificationPermissionAction? =
            entries.firstOrNull { it.name == name }
    }
}

/** 单次通知权限结果载荷（带递增 token，保证连续触发同一动作也会被 LaunchedEffect 消费一次）。 */
data class NotificationPermissionOutcome(
    val action: NotificationPermissionAction,
    val granted: Boolean,
    val token: Long
)

/** 纯结果分发决策，供 [HaiyuAppActions] 执行及 JVM 单测直接覆盖。 */
internal data class NotificationPermissionDispatchResult(
    val updateReminderEnabled: Boolean? = null,
    val updateDailyBriefingEnabled: Boolean? = null,
    val rescheduleReminders: Boolean = false,
    val refreshEffects: Boolean = false,
    val sendTestNotification: Boolean = false,
    val toastMessage: String
)

internal fun resolveNotificationPermissionDispatch(
    action: NotificationPermissionAction,
    granted: Boolean
): NotificationPermissionDispatchResult = when (action) {
    NotificationPermissionAction.ENABLE_REMINDER -> NotificationPermissionDispatchResult(
        updateReminderEnabled = granted,
        rescheduleReminders = true,
        toastMessage = if (granted) {
            "已开启课前与考前精准提醒"
        } else {
            "未授予通知权限，无法开启提醒；请在系统设置中允许「海屿空间」发送通知后重试"
        }
    )
    NotificationPermissionAction.ENABLE_DAILY_BRIEFING -> NotificationPermissionDispatchResult(
        updateDailyBriefingEnabled = granted,
        refreshEffects = true,
        toastMessage = if (granted) {
            "已开启每日课程简报，将按设置的时间推送今日安排"
        } else {
            "未授予通知权限，无法开启每日课程简报"
        }
    )
    NotificationPermissionAction.SEND_TEST -> NotificationPermissionDispatchResult(
        sendTestNotification = granted,
        toastMessage = if (granted) {
            "已发送测试通知，请查看手机通知栏"
        } else {
            "未授予通知权限，无法发送测试通知"
        }
    )
}

class MainActivity : ComponentActivity() {

    private var pendingNotificationPermissionAction: NotificationPermissionAction? = null
    private var nextNotificationOutcomeToken: Long = 0L
    private var pendingNotificationPermissionOutcome by mutableStateOf<NotificationPermissionOutcome?>(null)
    // 桌面长按快捷方式带来的待消费路由；由 HaiyuApp 消费后立即清空，避免重组/重建时重复执行。
    private var pendingShortcut by mutableStateOf<AppShortcut?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // P1-1 / D12-3 / CA-05：权限弹窗期间进程可能被回收；Activity 重建后结果会在 AppStartup Ready 之前回到这里。
            // 此时不得在主线程取仓库（getInstance 会 fail-fast），将恢复出的枚举动作与结果挂起并写入 savedInstanceState，
            // 统一交由 HaiyuApp 在 Ready 且解锁后消费一次（避免前置冗余重排提醒）。
            val action = pendingNotificationPermissionAction
            pendingNotificationPermissionAction = null
            if (action != null) {
                nextNotificationOutcomeToken++
                pendingNotificationPermissionOutcome = NotificationPermissionOutcome(
                    action = action,
                    granted = granted,
                    token = nextNotificationOutcomeToken
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        // IR-02：Application.onCreate 已在 IO 启动加载；这里再调一次是 manifest 漏配时的兜底（幂等，主线程零 IO）。
        AppStartup.start(applicationContext)
        // 首帧前只读 5 个标量的设置镜像（独立小 SP）：窗口底色 / 系统栏 icon 明暗 / FLAG_SECURE / 壳主题。
        val bootPrefs = BootPrefs.read(applicationContext)
        val bootDark = resolveBootDarkMode(
            darkMode = bootPrefs.darkMode,
            systemInNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        )
        applyBootWindowChrome(bootPrefs, bootDark)
        ClassReminderScheduler.ensureChannel(this)
        if (savedInstanceState == null) {
            pendingShortcut = AppShortcut.fromIntentKey(intent?.getStringExtra(AppShortcut.EXTRA_KEY))
        } else {
            pendingNotificationPermissionAction = NotificationPermissionAction.fromName(
                savedInstanceState.getString(NotificationPermissionAction.STATE_KEY)
            )
            val savedOutcomeAction = NotificationPermissionAction.fromName(
                savedInstanceState.getString("pending_notif_outcome_action")
            )
            if (savedOutcomeAction != null && savedInstanceState.containsKey("pending_notif_outcome_granted")) {
                val restoredToken = savedInstanceState.getLong("pending_notif_outcome_token", 1L).coerceAtLeast(1L)
                nextNotificationOutcomeToken = maxOf(nextNotificationOutcomeToken, restoredToken)
                pendingNotificationPermissionOutcome = NotificationPermissionOutcome(
                    action = savedOutcomeAction,
                    granted = savedInstanceState.getBoolean("pending_notif_outcome_granted"),
                    token = restoredToken
                )
            }
        }

        setContent {
            val bootState by AppStartup.bootState.collectAsStateWithLifecycle()
            when (val state = bootState) {
                // 壳阶段：零用户数据、不组合 AppLockGuard / HaiyuApp，任何路径都拿不到空/默认快照。
                is AppBootState.Loading -> HaiyuBootShell(prefs = bootPrefs)
                is AppBootState.Failed -> HaiyuBootErrorShell(
                    prefs = bootPrefs,
                    onRetry = { AppStartup.retry(applicationContext) },
                    onExit = { finish() }
                )
                // Ready 之后才组合应用锁与首页：AppLockSession 用真实加载出的 appLockEnabled 求值。
                is AppBootState.Ready -> HaiyuReadyContent(
                    repository = state.repository,
                    freshLaunch = savedInstanceState == null,
                    shortcutRequest = pendingShortcut,
                    onShortcutConsumed = { pendingShortcut = null },
                    notificationPermissionOutcome = pendingNotificationPermissionOutcome,
                    onNotificationPermissionOutcomeConsumed = { pendingNotificationPermissionOutcome = null },
                    onRequestNotificationPermission = { action ->
                        requestNotificationPermissionIfNeeded(action)
                    },
                    onSystemBarThemeChanged = { isDark ->
                        enableEdgeToEdge(
                            statusBarStyle = if (isDark) {
                                SystemBarStyle.dark(Color.TRANSPARENT)
                            } else {
                                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                            },
                            navigationBarStyle = if (isDark) {
                                SystemBarStyle.dark(Color.TRANSPARENT)
                            } else {
                                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                            }
                        )
                    },
                    onExitApp = { finish() }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingNotificationPermissionAction?.let { action ->
            outState.putString(NotificationPermissionAction.STATE_KEY, action.name)
        }
        pendingNotificationPermissionOutcome?.let { outcome ->
            outState.putString("pending_notif_outcome_action", outcome.action.name)
            outState.putBoolean("pending_notif_outcome_granted", outcome.granted)
            outState.putLong("pending_notif_outcome_token", outcome.token)
        }
    }

    /**
     * 首帧前 chrome：
     * - 窗口底色 = 启动主题的 paper 背景（消除默认浅灰在深色主题/启动窗的白闪；系统启动窗/Android 12+ 闪屏
     *   由 theme 的 windowBackground/windowSplashScreenBackground 决定，见 res 下各 values theme 资源）；
     * - screenCaptureProtected（BootPrefs 镜像）为真时立刻 FLAG_SECURE，比原来的 Ready 后设置更早；
     * - 系统栏 icon 明暗先按启动主题设置，Ready 后由 HaiyuApp 的 onSystemBarThemeChanged 校正。
     */
    private fun applyBootWindowChrome(prefs: BootPrefsSnapshot, bootDark: Boolean) {
        enableEdgeToEdge(
            statusBarStyle = if (bootDark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (bootDark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
        )
        try {
            val paper = haiYuColorScheme(prefs.themePalette, bootDark).background
            window.setBackgroundDrawable(paper.toArgb().toDrawable())
        } catch (_: Throwable) {
        }
        try {
            if (prefs.screenCaptureProtected) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShortcut = AppShortcut.fromIntentKey(intent.getStringExtra(AppShortcut.EXTRA_KEY))
    }

    override fun onStart() {
        super.onStart()
        // 回到前台：若上次落盘失败仍保留着待写快照（例如用户刚清理了存储空间），主动补写一次。
        // 启动壳阶段（尚未 Ready）不存在待写快照，且绝不能在这里强制同步初始化仓库。
        AppStartup.readyOrNull()?.retryPersistNow()
    }

    override fun onStop() {
        // 生命周期栅栏：离开前台前等待单次正常 fsync 落盘（K-10 / CA-04：waitForRetry=false 首次失败立即返回，
        // 700ms 上限覆盖繁忙闪存正常单次写盘且远低于 ANR 阈值；pending 快照仍保留由 IO 线程继续退避与 onStart 补写）。
        super.onStop()
        AppStartup.readyOrNull()?.flushBlocking(700L, waitForRetry = false)
    }

    private fun requestNotificationPermissionIfNeeded(action: NotificationPermissionAction) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                nextNotificationOutcomeToken++
                pendingNotificationPermissionOutcome = NotificationPermissionOutcome(
                    action = action,
                    granted = true,
                    token = nextNotificationOutcomeToken
                )
            } else {
                pendingNotificationPermissionAction = action
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            nextNotificationOutcomeToken++
            pendingNotificationPermissionOutcome = NotificationPermissionOutcome(
                action = action,
                granted = true,
                token = nextNotificationOutcomeToken
            )
        }
    }
}

/**
 * Ready 后的根：单层 HaiyuTheme 包住 AppLockGuard 与 HaiyuApp（避免双重主题与重复 SideEffect）；
 * AppLockGuard/HaiyuApp 内部仍通过仓库单例访问，此时单例已在 Ready 前安装完成，主线程调用安全。
 */
@Composable
private fun HaiyuReadyContent(
    repository: AppRepository,
    freshLaunch: Boolean,
    shortcutRequest: AppShortcut?,
    onShortcutConsumed: () -> Unit,
    notificationPermissionOutcome: NotificationPermissionOutcome?,
    onNotificationPermissionOutcomeConsumed: () -> Unit,
    onRequestNotificationPermission: (NotificationPermissionAction) -> Unit,
    onSystemBarThemeChanged: (Boolean) -> Unit,
    onExitApp: () -> Unit
) {
    val snapshot by repository.state.collectAsStateWithLifecycle()
    HaiyuTheme(
        palette = snapshot.settings.themePalette,
        darkModeOption = snapshot.settings.darkMode
    ) { isDark ->
        AppLockGuard(
            freshLaunch = freshLaunch,
            onExitApp = onExitApp
        ) { isLocked ->
            HaiyuApp(
                isDark = isDark,
                isAppLocked = isLocked,
                shortcutRequest = shortcutRequest,
                onShortcutConsumed = onShortcutConsumed,
                notificationPermissionOutcome = notificationPermissionOutcome,
                onNotificationPermissionOutcomeConsumed = onNotificationPermissionOutcomeConsumed,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onSystemBarThemeChanged = onSystemBarThemeChanged
            )
        }
    }
}
