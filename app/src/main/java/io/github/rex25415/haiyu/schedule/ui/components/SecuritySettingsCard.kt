package io.github.rex25415.haiyu.schedule.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.reminder.DAILY_BRIEFING_TIME_PRESET_MINUTES
import io.github.rex25415.haiyu.schedule.reminder.formatDailyBriefingTimeLabel
import io.github.rex25415.haiyu.schedule.ui.isDeviceSecureNow

private val APP_LOCK_GRACE_OPTIONS = listOf(
    0 to "每次验证",
    1 to "1 分钟",
    5 to "5 分钟"
)

/**
 * 设置页「隐私与安全」卡片（可独立编译，lead 后续接入 SettingsScreen）：
 * - 应用锁：仅使用系统锁屏/生物识别验证；开启前检查 KeyguardManager.isDeviceSecure，未设置安全锁屏时拒绝开启并提示；
 * - 应用锁宽限期：0 / 1 / 5 分钟（0 表示每次从后台切回都验证）；
 * - 防截屏/最近任务预览保护；
 * - 锁屏通知隐私；
 * - 每日课程简报时间预设（06:30 / 07:00 / 07:30 / 08:00 / 08:30）。
 *
 * 接入方式（推荐在 SettingsScreen 的「成绩隐私遮罩」卡之后插入）：
 * ```kotlin
 * item {
 *     SecuritySettingsCard(
 *         settings = snapshot.settings,
 *         onUpdateSettings = onUpdateSettings
 *     )
 * }
 * ```
 *
 * 说明：选择每日简报时间会通过 [onUpdateSettings] 写入 `dailyBriefingMinuteOfDay`。
 * 接入 SettingsScreen 时，HaiyuApp 传入的 `onUpdateSettings` 会执行 `syncWidgetsAndReminders()`，
 * 其中已调用 `ClassReminderScheduler.rescheduleNextReminder`，因此下一条简报闹钟会按新时间重排；
 * 本卡不重复调用调度器，避免并发 cancel/set 同一 PendingIntent。
 */
@Composable
fun SecuritySettingsCard(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var deviceSecure by remember { mutableStateOf(isDeviceSecureNow(context)) }

    // 用户可能点「去系统设置」设置/移除锁屏后返回，回到前台时刷新安全锁屏状态。
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                deviceSecure = isDeviceSecureNow(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun updateAppLock(enabled: Boolean) {
        if (!enabled) {
            onUpdateSettings { it.copy(appLockEnabled = false) }
            return
        }
        val secureNow = isDeviceSecureNow(context)
        deviceSecure = secureNow
        if (!secureNow) {
            showSecuritySettingsToast(context, "请先在系统设置中设置锁屏密码或指纹，再开启应用锁")
            return
        }
        onUpdateSettings { it.copy(appLockEnabled = true) }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("隐私与安全", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "应用锁直接使用系统锁屏密码/指纹/面容验证，不保存独立密码；验证通过前无法看到课表、成绩、弹窗等任何内容。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingSwitchRow(
                title = "应用锁",
                subtitle = "冷启动，或从后台切回超过下方宽限期时，需通过系统锁屏/生物识别解锁",
                checked = settings.appLockEnabled,
                onCheckedChange = { enabled -> updateAppLock(enabled) }
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "切回应用时的宽限期",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                APP_LOCK_GRACE_OPTIONS.forEach { (minutes, label) ->
                    HaiyuCompactSegmentButton(
                        label = label,
                        selected = settings.appLockGraceMinutes == minutes,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onUpdateSettings { it.copy(appLockGraceMinutes = minutes) }
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "0 分钟表示每次从后台切回都需验证；宽限期设置仅在应用锁开启时生效。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!deviceSecure) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (settings.appLockEnabled) {
                                "系统锁屏已移除，应用锁已暂时停用（不会把您锁在门外）"
                            } else {
                                "当前设备未设置锁屏密码/指纹，无法开启应用锁"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "请先在系统设置中设置锁屏密码、图案、指纹或面容。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { openSystemSecuritySettings(context) },
                                contentPadding = PaddingValues(
                                    horizontal = 8.dp,
                                    vertical = 4.dp
                                )
                            ) {
                                Text("去系统设置", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            SettingSwitchRow(
                title = "防截屏与最近任务预览保护",
                subtitle = "开启后系统截屏/录屏将受限，最近任务中隐藏应用预览；应用内导出图片、分享文件等 Bitmap/File 分享不受影响",
                checked = settings.screenCaptureProtected,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(screenCaptureProtected = enabled) }
                }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            SettingSwitchRow(
                title = "锁屏通知隐私",
                subtitle = "开启后锁屏上只显示通用提醒文案，隐藏课程名、教师、教室、座位号、DDL 标题与简报正文；解锁后仍可查看完整通知",
                checked = settings.lockScreenPrivacy,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(lockScreenPrivacy = enabled) }
                }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            Text(
                text = "每日课程简报时间",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "当前：每天 ${formatDailyBriefingTimeLabel(settings.dailyBriefingMinuteOfDay)}" +
                    if (settings.dailyBriefingEnabled) " · 已开启每日课程简报" else " · 需先开启「每日课程简报」",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            val presetRows = DAILY_BRIEFING_TIME_PRESET_MINUTES.chunked(3)
            presetRows.forEachIndexed { rowIndex, rowPresets ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowPresets.forEach { minuteOfDay ->
                        val selected = settings.dailyBriefingMinuteOfDay == minuteOfDay
                        HaiyuCompactSegmentButton(
                            label = formatDailyBriefingTimeLabel(minuteOfDay),
                            selected = selected,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (!selected) {
                                    onUpdateSettings { it.copy(dailyBriefingMinuteOfDay = minuteOfDay) }
                                }
                            }
                        )
                    }
                    repeat(3 - rowPresets.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
                if (rowIndex != presetRows.lastIndex) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "选择后保存并重排下一次简报；关闭「每日课程简报」时不会发送。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun showSecuritySettingsToast(context: Context, message: String) {
    try {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    } catch (_: Throwable) {
    }
}

private fun openSystemSecuritySettings(context: Context) {
    val opened = try {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        true
    } catch (_: Throwable) {
        false
    }
    if (!opened) {
        try {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: Throwable) {
            showSecuritySettingsToast(context, "无法打开系统设置，请手动进入「设置 → 安全 → 锁屏」")
        }
    }
}
