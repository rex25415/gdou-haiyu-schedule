package io.github.rex25415.haiyu.schedule

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import io.github.rex25415.haiyu.schedule.reminder.ClassReminderScheduler
import io.github.rex25415.haiyu.schedule.ui.HaiyuApp

class MainActivity : ComponentActivity() {

    private var pendingAfterNotificationPermission: (() -> Unit)? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            ClassReminderScheduler.rescheduleNextReminder(this)
            if (granted) {
                pendingAfterNotificationPermission?.invoke()
                pendingAfterNotificationPermission = null
            } else if (pendingAfterNotificationPermission != null) {
                pendingAfterNotificationPermission = null
                Toast.makeText(this, "未授予通知权限，无法发送测试通知", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ClassReminderScheduler.ensureChannel(this)

        setContent {
            HaiyuApp(
                onRequestNotificationPermission = { afterGranted ->
                    requestNotificationPermissionIfNeeded(afterGranted)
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

    private fun requestNotificationPermissionIfNeeded(afterGranted: (() -> Unit)? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                afterGranted?.invoke()
            } else {
                pendingAfterNotificationPermission = afterGranted
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            afterGranted?.invoke()
        }
    }
}
