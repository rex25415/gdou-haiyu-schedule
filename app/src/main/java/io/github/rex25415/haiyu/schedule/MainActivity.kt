package io.github.rex25415.haiyu.schedule

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.ui.AppShortcut
import io.github.rex25415.haiyu.schedule.ui.AppLockGuard
import io.github.rex25415.haiyu.schedule.ui.HaiyuApp
import io.github.rex25415.haiyu.schedule.util.CrashLog

class MainActivity : ComponentActivity() {

    private var pendingNotificationPermissionResult: ((Boolean) -> Unit)? = null
    // 桌面长按快捷方式带来的待消费路由；由 HaiyuApp 消费后立即清空，避免重组/重建时重复执行。
    private var pendingShortcut by mutableStateOf<AppShortcut?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            ClassReminderScheduler.rescheduleNextReminder(this)
            val callback = pendingNotificationPermissionResult
            pendingNotificationPermissionResult = null
            callback?.invoke(granted)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        enableEdgeToEdge()
        ClassReminderScheduler.ensureChannel(this)
        if (savedInstanceState == null) {
            pendingShortcut = AppShortcut.fromIntentKey(intent?.getStringExtra(AppShortcut.EXTRA_KEY))
        }

        setContent {
            AppLockGuard(
                freshLaunch = savedInstanceState == null,
                onExitApp = { finish() }
            ) { isLocked ->
                HaiyuApp(
                    isAppLocked = isLocked,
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
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShortcut = AppShortcut.fromIntentKey(intent.getStringExtra(AppShortcut.EXTRA_KEY))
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
