package io.github.rex25415.haiyu.schedule

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.ui.AppLockGuard
import io.github.rex25415.haiyu.schedule.ui.HaiyuApp
import io.github.rex25415.haiyu.schedule.util.CrashLog

class MainActivity : ComponentActivity() {

    private var pendingNotificationPermissionResult: ((Boolean) -> Unit)? = null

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

        setContent {
            AppLockGuard(
                freshLaunch = savedInstanceState == null,
                onExitApp = { finish() }
            ) {
                HaiyuApp(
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
