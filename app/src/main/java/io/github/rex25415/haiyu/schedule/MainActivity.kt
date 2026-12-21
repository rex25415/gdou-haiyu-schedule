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

class MainActivity : ComponentActivity() {

    private var pendingNotificationPermissionResult: ((Boolean) -> Unit)? = null
    // 桌面长按快捷方式带来的待消费路由；由 HaiyuApp 消费后立即清空，避免重组/重建时重复执行。
    private var pendingShortcut by mutableStateOf<AppShortcut?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // P1-1：权限弹窗期间进程可能被回收；Activity 重建后结果会在 AppStartup Ready 之前回到这里。
            // 此时不得在主线程取仓库（getInstance 会 fail-fast）。未就绪时交给 Ready 后 HaiyuApp 的
            // 冷启 housekeeping 幂等补排，这里只处理已就绪的常规路径。
            if (AppStartup.readyOrNull() != null) {
                ClassReminderScheduler.rescheduleNextReminder(applicationContext)
            }
            val callback = pendingNotificationPermissionResult
            pendingNotificationPermissionResult = null
            callback?.invoke(granted)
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
                    onRequestNotificationPermission = { onResult ->
                        requestNotificationPermissionIfNeeded(onResult)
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
        // 生命周期栅栏：离开前台前等待最后一次状态快照落盘（单次写失败已由 PersistQueue 有界退避重试）。
        // 写入仍在独立 IO 线程执行；返回 false 时快照保留在待写队列并由 persistError 继续提示，不会丢失。
        super.onStop()
        AppStartup.readyOrNull()?.flushBlocking(2000L)
    }

    private fun requestNotificationPermissionIfNeeded(onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onResult(true)
            } else {
                pendingNotificationPermissionResult = onResult
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            onResult(true)
        }
    }
}

/**
 * Ready 后的根：HaiyuTheme 提到 AppLockGuard 外层（锁屏遮罩同享 Coastal Editorial 主题，不再用 M3 默认浅底紫）；
 * AppLockGuard/HaiyuApp 内部仍通过仓库单例访问，此时单例已在 Ready 前安装完成，主线程调用安全。
 */
@Composable
private fun HaiyuReadyContent(
    repository: AppRepository,
    freshLaunch: Boolean,
    shortcutRequest: AppShortcut?,
    onShortcutConsumed: () -> Unit,
    onRequestNotificationPermission: ((Boolean) -> Unit) -> Unit,
    onSystemBarThemeChanged: (Boolean) -> Unit,
    onExitApp: () -> Unit
) {
    val snapshot by repository.state.collectAsStateWithLifecycle()
    HaiyuTheme(
        palette = snapshot.settings.themePalette,
        darkModeOption = snapshot.settings.darkMode
    ) {
        AppLockGuard(
            freshLaunch = freshLaunch,
            onExitApp = onExitApp
        ) { isLocked ->
            HaiyuApp(
                isAppLocked = isLocked,
                shortcutRequest = shortcutRequest,
                onShortcutConsumed = onShortcutConsumed,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onSystemBarThemeChanged = onSystemBarThemeChanged
            )
        }
    }
}
