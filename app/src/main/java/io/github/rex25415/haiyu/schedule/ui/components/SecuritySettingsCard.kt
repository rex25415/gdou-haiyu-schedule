package io.github.rex25415.haiyu.schedule.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.ui.isDeviceSecureNow
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial

private val APP_LOCK_GRACE_OPTIONS = listOf(
    0 to "每次验证",
    1 to "1 分钟",
    5 to "5 分钟"
)

/** 宽限期分段器复用全站 HaiyuCompactSegmentButton（36dp 高 / 10dp 圆角 / 12sp / 选中 primary + 对勾），仅统一间距。 */
private val SECURITY_SEGMENT_SPACING = 6.dp

/**
 * 应用锁相关提示的展示档位（纯状态判断，不涉及任何系统调用）：
 * - 设备已设置安全锁屏 → [NONE]；
 * - 应用锁已开启但系统锁屏被移除（fail-open）→ [FAIL_OPEN]，必须醒目告警；
 * - 用户点开关尝试开启、被安全锁屏校验拒绝 → [ENABLE_REJECTED]，展示醒目告警；
 * - 其余「应用锁关闭 + 设备未设置锁屏」→ [INLINE_HINT]，只在开关下方放紧凑行内提示，
 *   不再常驻一大块蓝色告警。
 */
internal enum class AppLockSecurityNotice {
    NONE,
    INLINE_HINT,
    ENABLE_REJECTED,
    FAIL_OPEN
}

internal fun appLockSecurityNotice(
    appLockEnabled: Boolean,
    deviceSecure: Boolean,
    enableRejected: Boolean
): AppLockSecurityNotice = when {
    deviceSecure -> AppLockSecurityNotice.NONE
    appLockEnabled -> AppLockSecurityNotice.FAIL_OPEN
    enableRejected -> AppLockSecurityNotice.ENABLE_REJECTED
    else -> AppLockSecurityNotice.INLINE_HINT
}

/**
 * 设置页「隐私与安全」卡片：
 * - 应用锁：仅使用系统锁屏/生物识别验证；开启前检查 KeyguardManager.isDeviceSecure，
 *   未设置安全锁屏时拒绝开启并提示（保留原有拒绝开启行为与 Toast，同时给出更清楚的反馈）；
 * - 应用锁宽限期：0 / 1 / 5 分钟（0 表示每次从后台切回都验证）。**仅当应用锁已开启且设备仍有
 *   安全锁屏时展示**这组三选一；应用锁关闭或设备无锁屏时整块隐藏，不再让不可用的选项全亮可点、
 *   静默写入 `appLockGraceMinutes`（已保存的旧值原样保留，待应用锁真正生效时使用）；
 * - 防截屏/最近任务预览保护；
 * - 锁屏通知隐私。
 *
 * 每日课程简报开关与时间预设已合并到 SettingsScreen 的「课前与考前精准提醒」卡内，本卡不再重复展示。
 *
 * 信息层级按「开关 → 当前状态 → 需要时再看说明」组织：
 * - 未开启应用锁且设备未设置锁屏时，只在「应用锁」副标题下方显示一行紧凑提示 + 小号「去系统设置」，
 *   仅当用户尝试开启被拒后，或应用锁已开启但系统锁屏被移除（fail-open）时才展示醒目告警；
 * - 回到前台（ON_RESUME）继续刷新 deviceSecure；一旦设备已安全，提示自动消失。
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
    // 用户点开关尝试开启、但被系统安全锁屏校验拒绝：此时才展示醒目告警，直到设备补齐安全锁屏。
    var enableRejected by remember { mutableStateOf(false) }

    // 用户可能点「去系统设置」设置/移除锁屏后返回，回到前台时刷新安全锁屏状态。
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val secureNow = isDeviceSecureNow(context)
                deviceSecure = secureNow
                if (secureNow) enableRejected = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun updateAppLock(enabled: Boolean) {
        if (!enabled) {
            enableRejected = false
            onUpdateSettings { it.copy(appLockEnabled = false) }
            return
        }
        val secureNow = isDeviceSecureNow(context)
        deviceSecure = secureNow
        if (!secureNow) {
            enableRejected = true
            showSecuritySettingsToast(context, "请先在系统设置中设置锁屏密码或指纹，再开启应用锁")
            return
        }
        enableRejected = false
        onUpdateSettings { it.copy(appLockEnabled = true) }
    }

    val notice = appLockSecurityNotice(
        appLockEnabled = settings.appLockEnabled,
        deviceSecure = deviceSecure,
        enableRejected = enableRejected
    )
    // 宽限期只在应用锁已开启且设备仍有安全锁屏时才有意义；否则整块隐藏，避免「假生效」的静默写入。
    val graceUsable = settings.appLockEnabled && deviceSecure

    // 不再自带 Card 外框：直接续在目录的纸面卡里，用一条发丝线 + serif 小节标题分节。
    Column(modifier = modifier.fillMaxWidth()) {
        EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "隐私与安全",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "应用锁使用系统锁屏/生物识别验证，不保存独立密码；验证前隐藏内容。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))

        SettingSwitchRow(
            title = "应用锁",
            subtitle = when {
                !settings.appLockEnabled -> "开启后，冷启动或切回超过宽限期需验证系统锁屏"
                !deviceSecure -> "系统锁屏已移除，应用锁暂时停用"
                else -> "冷启动或切回超过宽限期时验证系统锁屏"
            },
            checked = settings.appLockEnabled,
            onCheckedChange = { enabled -> updateAppLock(enabled) }
        )

        when (notice) {
            AppLockSecurityNotice.INLINE_HINT -> {
                Spacer(modifier = Modifier.height(6.dp))
                InlineLockSetupHint(onOpenSystemSettings = { openSystemSecuritySettings(context) })
            }
            AppLockSecurityNotice.ENABLE_REJECTED -> {
                Spacer(modifier = Modifier.height(6.dp))
                AppLockAlertCard(
                    title = "未设置安全锁屏，无法开启应用锁",
                    body = "请先在系统设置中设置锁屏密码、图案、指纹或面容。",
                    onOpenSystemSettings = { openSystemSecuritySettings(context) }
                )
            }
            AppLockSecurityNotice.FAIL_OPEN -> {
                Spacer(modifier = Modifier.height(6.dp))
                AppLockAlertCard(
                    title = "重新设置锁屏可恢复保护",
                    body = "为避免把您锁在门外，当前不会拦截进入；设置锁屏密码、图案、指纹或面容后返回即可恢复。",
                    onOpenSystemSettings = { openSystemSecuritySettings(context) }
                )
            }
            AppLockSecurityNotice.NONE -> Unit
        }

        if (graceUsable) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "切回应用时的宽限期",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(SECURITY_SEGMENT_SPACING),
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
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
                text = "0 分钟表示每次从后台切回都需验证。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SecurityDivider()

        SettingSwitchRow(
            title = "防截屏与最近任务预览保护",
            subtitle = "开启后截屏/录屏受限、最近任务隐藏预览；应用内导出与分享不受影响。",
            checked = settings.screenCaptureProtected,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(screenCaptureProtected = enabled) }
            }
        )

        SecurityDivider()

        SettingSwitchRow(
            title = "锁屏通知隐私",
            subtitle = "锁屏只显示通用提醒，隐藏课程、教师、教室、DDL 与简报；开启应用锁时同样自动生效（即使此开关关闭）；解锁后完整显示。",
            checked = settings.lockScreenPrivacy,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(lockScreenPrivacy = enabled) }
            }
        )

        SecurityDivider()

        SettingSwitchRow(
            title = "桌面小组件跟随应用锁",
            subtitle = when {
                settings.widgetFollowsAppLock && settings.appLockEnabled ->
                    "应用锁已开启：四款桌面小组件仅显示“详情已隐藏”，不显示课程、教师、教室、考试与 DDL；点按仍会要求验证。"
                settings.widgetFollowsAppLock ->
                    "开启后，应用锁开启时四款桌面小组件只显示占位，不显示课程、考试与 DDL 详情。"
                else ->
                    "已关闭：即使开启应用锁，桌面小组件仍显示课程、考试与 DDL 完整详情。"
            },
            checked = settings.widgetFollowsAppLock,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(widgetFollowsAppLock = enabled) }
            }
        )
    }
}

@Composable
private fun SecurityDivider() {
    EditorialHairline(
        modifier = Modifier.padding(vertical = 9.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )
}

/**
 * 「应用锁关闭 + 设备未设置锁屏」时的紧凑行内提示：
 * 一行小字 + 小号文字按钮，视觉重量远低于醒目告警；绝不常驻一大块蓝色告警卡。
 */
@Composable
private fun InlineLockSetupHint(onOpenSystemSettings: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "设备未设置锁屏，开启前需先设置",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onOpenSystemSettings,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(
                    text = "去系统设置",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * 仅用于两种需要用户立即处理的场景：
 * 1) 用户尝试开启应用锁但设备没有安全锁屏（被拒反馈）；
 * 2) 应用锁已开启但系统锁屏被移除，即将 fail-open。
 */
@Composable
private fun AppLockAlertCard(
    title: String,
    body: String,
    onOpenSystemSettings: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
        border = BorderStroke(
            HaiyuEditorial.Hairline,
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            TextButton(
                onClick = onOpenSystemSettings,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "去系统设置",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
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
