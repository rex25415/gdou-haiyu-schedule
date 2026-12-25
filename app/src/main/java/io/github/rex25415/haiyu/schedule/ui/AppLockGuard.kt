package io.github.rex25415.haiyu.schedule.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rex25415.haiyu.schedule.R
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class AppLockGuardSettings(
    val appLockEnabled: Boolean,
    val appLockGraceMinutes: Int,
    val screenCaptureProtected: Boolean
)

internal enum class AppLockConfigEffect {
    NONE,

    /** 首次开启应用锁或设备刚变得安全：立即进入锁定，并安排一次系统验证。 */
    LOCKED,

    /** 已开启但设备没有安全锁屏：fail-open 并提示一次，避免把用户永久锁在门外。 */
    INSECURE_FAIL_OPEN_NOTICE
}

internal enum class AppLockStartEffect { NONE, LOCKED }

/**
 * 应用锁的纯状态机（不持有 Activity / Handler，可 JVM 单测）：
 * - 冷启动（进程内首次会话）且开启应用锁 → 锁定并自动请求系统验证；
 * - ON_STOP 记录后台时刻；ON_START 时若距后台 >= 宽限分钟数 → 锁定并自动请求验证（0 表示每次都锁）；
 * - 验证 Activity 自身引起的 ON_STOP/ON_START 通过 [promptInFlight] 忽略，避免取消后立即重弹的死循环；
 * - 取消系统验证 → 保持锁定遮罩，`autoPromptPending=false`，等用户手动点「重新验证」；
 * - 关闭应用锁 → 立即解除锁定，不产生任何额外锁屏；设备移除安全锁屏 → fail-open 并只提示一次。
 */
internal class AppLockSession(
    enabled: Boolean,
    graceMinutes: Int,
    deviceSecure: Boolean
) {
    var enabled: Boolean = enabled
        private set
    var graceMinutes: Int = graceMinutes.coerceAtLeast(0)
        private set
    var deviceSecure: Boolean = deviceSecure
        private set
    var locked: Boolean = enabled && deviceSecure
        private set
    var autoPromptPending: Boolean = enabled && deviceSecure
        private set
    var promptInFlight: Boolean = false
        private set
    var backgroundAtElapsedMs: Long? = null
        private set
    private var insecureNoticeShown: Boolean = false
    private var unavailableNoticeShown: Boolean = false

    /** 锁定时自动弹系统验证，或用户点「重新验证」前调用。 */
    val shouldAutoPrompt: Boolean
        get() = locked && autoPromptPending && !promptInFlight

    /** 当前是否允许发起系统验证（避免验证 Activity 在途时重复 launch）。 */
    val canLaunchPrompt: Boolean
        get() = locked && enabled && deviceSecure && !promptInFlight

    /** 设置变化或系统安全锁屏状态变化时调用；返回是否产生了需要 UI 响应的事件。 */
    fun syncConfig(enabled: Boolean, graceMinutes: Int, deviceSecure: Boolean): AppLockConfigEffect {
        val previousEffective = this.enabled && this.deviceSecure
        this.enabled = enabled
        this.graceMinutes = graceMinutes.coerceAtLeast(0)
        this.deviceSecure = deviceSecure
        val effective = enabled && deviceSecure
        if (!effective) {
            locked = false
            autoPromptPending = false
            backgroundAtElapsedMs = null
            if (enabled && !deviceSecure && !insecureNoticeShown) {
                insecureNoticeShown = true
                return AppLockConfigEffect.INSECURE_FAIL_OPEN_NOTICE
            }
            return AppLockConfigEffect.NONE
        }
        if (!previousEffective) {
            // 首次开启，或设备此前没有安全锁屏如今已设置：立即锁上并自动验证一次。
            locked = true
            autoPromptPending = true
            backgroundAtElapsedMs = null
            return AppLockConfigEffect.LOCKED
        }
        return AppLockConfigEffect.NONE
    }

    /** App 进入后台。验证 Activity 自身引起的 ON_STOP、或已经锁定时不重新计时。 */
    fun onStop(nowElapsedMs: Long) {
        if (!enabled || !deviceSecure || locked) return
        if (promptInFlight) return
        backgroundAtElapsedMs = nowElapsedMs
    }

    /** App 回到前台。若超出宽限期则锁定；宽限期 0 表示每次从后台回来都锁。 */
    fun onStart(nowElapsedMs: Long): AppLockStartEffect {
        if (!enabled || !deviceSecure) {
            backgroundAtElapsedMs = null
            return AppLockStartEffect.NONE
        }
        if (promptInFlight) return AppLockStartEffect.NONE
        val stoppedAt = backgroundAtElapsedMs ?: return AppLockStartEffect.NONE
        backgroundAtElapsedMs = null
        if (locked) return AppLockStartEffect.NONE
        val graceMs = graceMinutes.coerceAtLeast(0) * 60_000L
        return if (nowElapsedMs - stoppedAt >= graceMs) {
            locked = true
            autoPromptPending = true
            AppLockStartEffect.LOCKED
        } else {
            AppLockStartEffect.NONE
        }
    }

    /** 登记一次系统验证启动；在途期间不再重复弹。 */
    fun beginPrompt(): Boolean {
        if (!canLaunchPrompt) return false
        promptInFlight = true
        autoPromptPending = false
        backgroundAtElapsedMs = null
        return true
    }

    /** 系统验证返回：成功即解锁；取消则保持锁定，且不自动重弹。 */
    fun onPromptResult(success: Boolean) {
        promptInFlight = false
        autoPromptPending = false
        backgroundAtElapsedMs = null
        if (success || !enabled || !deviceSecure) {
            locked = false
        }
    }

    /** 启动验证 Activity 抛异常（非取消）：保持锁定遮罩，可手动重试。 */
    fun onPromptLaunchFailed() {
        promptInFlight = false
        autoPromptPending = false
    }

    /** Activity 配置变化重建后复用进程内会话：旧 ActivityResultLauncher 已失效，丢失在途标记。 */
    fun attachToNewActivity() {
        if (promptInFlight) {
            promptInFlight = false
            if (locked && enabled && deviceSecure) autoPromptPending = true
        }
    }

    /**
     * 设备仍被判定为安全锁定、但系统凭据 Intent 创建失败时的兜底：
     * fail-open 并只在本次会话提示一次，不把用户永久困在锁屏遮罩。
     */
    fun failOpenCredentialUnavailable(): Boolean {
        if (!locked) return false
        locked = false
        autoPromptPending = false
        backgroundAtElapsedMs = null
        val firstNotice = !unavailableNoticeShown
        unavailableNoticeShown = true
        return firstNotice
    }
}

/** 进程内会话持有者：进程死亡自动清空（重新锁定）；Activity 配置重建复用同一个会话避免重复弹窗。 */
internal object AppLockProcessSessionHolder {
    var session: AppLockSession? = null
}

internal fun isDeviceSecureNow(context: Context): Boolean {
    return try {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        km?.isDeviceSecure == true
    } catch (_: Throwable) {
        false
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Suppress("DEPRECATION") // 需求明确使用 KeyguardManager 系统凭据页，不引入 biometric 库
private fun createCredentialIntent(context: Context): Intent? {
    return try {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km == null || !km.isDeviceSecure) {
            null
        } else {
            km.createConfirmDeviceCredentialIntent(
                "海屿空间已锁定",
                "使用系统锁屏或生物识别解锁"
            )
        }
    } catch (_: Throwable) {
        null
    }
}

private fun showSecurityToast(context: Context, message: String) {
    try {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    } catch (_: Throwable) {
    }
}

/**
 * 包住整个 HaiyuApp 的应用锁 / 防截屏保护层。
 *
 * 不改 HaiyuApp 签名：直接观察 AppRepository.state，用全屏不透明遮罩盖住内容，
 * 并叠加一个全屏无取消 Dialog，防止已有的 ModalBottomSheet / AlertDialog 独立窗口
 * 在锁定时仍浮在 Activity 内容之上泄露信息。
 *
 * @param freshLaunch MainActivity 传入 `savedInstanceState == null`：新的启动（含 finish 后同进程重开）
 *   会重建会话并重新锁定；配置变化重建传 false 复用进程内会话，避免反复弹验证。
 * @param onExitApp 遮罩上的「退出应用」按钮回调（MainActivity 传 finish()）。
 */
@Composable
fun AppLockGuard(
    freshLaunch: Boolean = false,
    onExitApp: () -> Unit,
    content: @Composable (isLocked: Boolean) -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val repo = remember(context) { AppRepository.getInstance(context) }
    val lockSettingsFlow = remember(repo) {
        repo.state.map {
            AppLockGuardSettings(
                appLockEnabled = it.settings.appLockEnabled,
                appLockGraceMinutes = it.settings.appLockGraceMinutes,
                screenCaptureProtected = it.settings.screenCaptureProtected
            )
        }.distinctUntilChanged()
    }
    val initialLockSettings = remember(repo) {
        val s = repo.state.value.settings
        AppLockGuardSettings(
            appLockEnabled = s.appLockEnabled,
            appLockGraceMinutes = s.appLockGraceMinutes,
            screenCaptureProtected = s.screenCaptureProtected
        )
    }
    val lockSettings by lockSettingsFlow.collectAsStateWithLifecycle(initialValue = initialLockSettings)
    val appLockEnabled = lockSettings.appLockEnabled
    val graceMinutes = lockSettings.appLockGraceMinutes
    val screenCaptureProtected = lockSettings.screenCaptureProtected

    // 进程内会话：进程创建/新的启动 → 重新锁定；配置变化重建 → 复用已解锁状态。
    val session = remember {
        val existing = AppLockProcessSessionHolder.session
        if (freshLaunch || existing == null) {
            AppLockSession(
                enabled = appLockEnabled,
                graceMinutes = graceMinutes,
                deviceSecure = isDeviceSecureNow(appContext)
            ).also {
                AppLockProcessSessionHolder.session = it
            }
        } else {
            existing.also { it.attachToNewActivity() }
        }
    }
    var isLocked by remember { mutableStateOf(session.locked) }
    var promptInFlightMirror by remember { mutableStateOf(session.promptInFlight) }

    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        session.onPromptResult(result.resultCode == Activity.RESULT_OK)
        isLocked = session.locked
        promptInFlightMirror = session.promptInFlight
    }

    fun requestCredentialPrompt() {
        if (!session.canLaunchPrompt) return
        val intent = createCredentialIntent(appContext)
        if (intent == null) {
            val showNotice = session.failOpenCredentialUnavailable()
            isLocked = session.locked
            if (showNotice) {
                showSecurityToast(
                    appContext,
                    "系统锁屏验证暂不可用，应用锁已暂时放行；请确认系统已设置锁屏密码或指纹"
                )
            }
            return
        }
        if (!session.beginPrompt()) return
        promptInFlightMirror = session.promptInFlight
        try {
            credentialLauncher.launch(intent)
        } catch (_: Throwable) {
            session.onPromptLaunchFailed()
            promptInFlightMirror = session.promptInFlight
            isLocked = session.locked
            showSecurityToast(appContext, "无法打开系统验证，请稍后重试或退出应用")
        }
    }

    // 供生命周期观察者/异步回调读取最新组合的请求函数，避免闭包捕获旧状态。
    val currentRequestCredential by rememberUpdatedState(newValue = { requestCredentialPrompt() })

    // 跟随设置：开关应用锁、修改宽限期、系统锁屏状态变化。
    LaunchedEffect(appLockEnabled, graceMinutes, session) {
        val secureNow = isDeviceSecureNow(appContext)
        val effect = session.syncConfig(appLockEnabled, graceMinutes, secureNow)
        isLocked = session.locked
        promptInFlightMirror = session.promptInFlight
        if (effect == AppLockConfigEffect.INSECURE_FAIL_OPEN_NOTICE) {
            showSecurityToast(
                appContext,
                "当前设备未设置安全锁屏，应用锁已暂时停用；请先在系统设置中设置锁屏密码或指纹"
            )
        }
        if (session.shouldAutoPrompt && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            currentRequestCredential()
        }
    }

    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    // 屏幕旋转/字体等配置变化导致的 Activity 重建不算真正进入后台（grace=0 时也不应误锁）。
                    if (activity?.isChangingConfigurations != true) {
                        session.onStop(SystemClock.elapsedRealtime())
                    }
                    promptInFlightMirror = session.promptInFlight
                }
                Lifecycle.Event.ON_START -> {
                    val secureNow = isDeviceSecureNow(appContext)
                    val effect = session.syncConfig(session.enabled, session.graceMinutes, secureNow)
                    isLocked = session.locked
                    if (effect == AppLockConfigEffect.INSECURE_FAIL_OPEN_NOTICE) {
                        showSecurityToast(
                            appContext,
                            "系统锁屏已移除，应用锁已暂时停用；请重新设置锁屏密码或指纹"
                        )
                    }
                    session.onStart(SystemClock.elapsedRealtime())
                    isLocked = session.locked
                    promptInFlightMirror = session.promptInFlight
                }
                Lifecycle.Event.ON_RESUME -> {
                    val secureNow = isDeviceSecureNow(appContext)
                    val effect = session.syncConfig(session.enabled, session.graceMinutes, secureNow)
                    isLocked = session.locked
                    if (effect == AppLockConfigEffect.INSECURE_FAIL_OPEN_NOTICE) {
                        showSecurityToast(
                            appContext,
                            "系统锁屏已移除，应用锁已暂时停用；请重新设置锁屏密码或指纹"
                        )
                    }
                    if (session.shouldAutoPrompt) {
                        currentRequestCredential()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 防截屏 / 最近任务预览保护：仅由 screenCaptureProtected 控制；Bitmap/File 的导出分享不受影响。
    DisposableEffect(activity, screenCaptureProtected) {
        if (activity == null) return@DisposableEffect onDispose {}
        val window = activity.window
        if (screenCaptureProtected) {
            try {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } catch (_: Throwable) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    activity.setRecentsScreenshotEnabled(false)
                } catch (_: Throwable) {
                }
            }
        } else {
            try {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } catch (_: Throwable) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    activity.setRecentsScreenshotEnabled(true)
                } catch (_: Throwable) {
                }
            }
        }
        onDispose {
            try {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } catch (_: Throwable) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    activity.setRecentsScreenshotEnabled(true)
                } catch (_: Throwable) {
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 把当前锁定状态交给根入口：快捷方式等一次性动作必须等解锁后才允许执行，
        // 避免在遮罩下发起同步写入/会话校验/认证 WebView。
        content(isLocked)
        if (isLocked) {
            // 在 content 之后注册：锁定期间后注册的 BackHandler 优先消费返回键，
            // 避免底层页面的 BackHandler（关闭弹窗/返回上一页）抢先生效。
            BackHandler { /* 保持锁定，仅允许显式重新验证或退出应用 */ }
            // 主窗口底层仅铺纯色背景并消费触摸，阻断内容闪烁且消除双重 AppLockOverlay 绘制；
            // 完整锁屏 UI 只渲染在顶层不可取消的全屏 Dialog 中。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
            )
            // 已有的 ModalBottomSheet / AlertDialog 是独立窗口，仅靠 Activity 内容里的 Box 盖不住；
            // 锁定时再叠一个全屏且不可取消的 Dialog，确保弹窗内容也不会在锁屏遮罩上露出。
            Dialog(
                onDismissRequest = { /* 锁定遮罩不允许点外部/返回关闭 */ },
                properties = DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false,
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                AppLockOverlay(
                    onRetry = { currentRequestCredential() },
                    onExit = onExitApp,
                    retryEnabled = !promptInFlightMirror,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun AppLockOverlay(
    onRetry: () -> Unit,
    onExit: () -> Unit,
    retryEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            // 全屏消费所有触摸，确保遮罩不可点穿到下面的课表/成绩/弹窗。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
            )
            Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                val isDark = MaterialTheme.colorScheme.isDarkSurfaceScheme()
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Transparent,
                    shadowElevation = 0.dp,
                    border = if (isDark) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    } else {
                        null
                    },
                    modifier = Modifier.size(92.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        // 双层叠加自适应图标的矢量背景与前景，避免浅色模式下纸字撞纸底隐形。
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_background),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                            contentDescription = "海屿空间应用图标",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "海屿空间已锁定",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "使用系统锁屏或生物识别解锁",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onRetry,
                    enabled = retryEnabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("重新验证", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onExit,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("退出应用", fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "验证通过后将回到当前页面",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
