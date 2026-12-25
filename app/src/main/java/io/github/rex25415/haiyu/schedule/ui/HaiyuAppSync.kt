package io.github.rex25415.haiyu.schedule.ui

import android.content.Context
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.sync.OffCampusAccessGuide
import io.github.rex25415.haiyu.schedule.sync.PortalChannelSelection
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.ui.screens.ExternalAuthTrigger
import io.github.rex25415.haiyu.schedule.ui.screens.UiRequestGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * 进程内共享的「通道意图代次」（纯 Kotlin，JVM 可测）。
 *
 * 用户在教务页手动切换通道、重新探测、认证完成，或首页快刷在途时改选通道，都会调用 [next]
 * 让旧代次立即失效。异步任务（门户 verify / 快速刷新 / 全量同步 / 首页快刷）开始时用
 * [current] 捕获代次，收尾写回通道/会话/偏好或弹认证层前用 [isCurrent] 校验：
 * - 旧任务仍可把已拿到的课表/成绩等数据落库并提示；
 * - 但绝不能覆盖新意图的 activeChannel、preferOffCampusChannel、sessionState，也不能用旧通道
 *   打开 WebSheet 或写 externalAuthTrigger。
 * 必须是进程级对象（不能 remember）：host scope 的长同步可跨 Tab 存活，门户组合重建后仍要作废旧任务。
 */
internal object ChannelIntent {
    private val epoch = AtomicLong(0L)

    fun current(): Long = epoch.get()

    /** 声明新的通道意图；返回新代次，旧代次立即失效。 */
    fun next(): Long = epoch.incrementAndGet()

    fun isCurrent(token: Long): Boolean = token == epoch.get()

    /** 退出登录/清缓存等终止场景：作废全部在途任务。 */
    fun invalidate() {
        epoch.incrementAndGet()
    }

    /** 仅测试用：代次归零，避免用例间互相污染。 */
    internal fun resetForTests() {
        epoch.set(0L)
    }
}

/**
 * 异步任务收尾写回策略（纯函数，JVM 可测）：只有仍持有最新通道意图代次的任务，才可写回
 * 通道/会话/偏好、触发认证层或 externalAuthTrigger；数据落库与结果提示始终允许。
 */
internal data class ChannelWriteBackPolicy(
    val applyChannelState: Boolean,
    val applyPreferences: Boolean,
    val allowAuthSheet: Boolean,
    val allowExternalAuthTrigger: Boolean,
    val applyData: Boolean
)

internal fun channelWriteBackPolicy(
    taskIntentToken: Long,
    currentIntentToken: Long = ChannelIntent.current()
): ChannelWriteBackPolicy {
    val fresh = taskIntentToken == currentIntentToken
    return ChannelWriteBackPolicy(
        applyChannelState = fresh,
        applyPreferences = fresh,
        allowAuthSheet = fresh,
        allowExternalAuthTrigger = fresh,
        applyData = true
    )
}

/**
 * 根同步协调器：持有「单飞 + generation 保护」的同步 lease，并承载快捷刷新的整段编排。
 *
 * 在 HaiyuApp 根层通过 `remember` 复用实例，所有易变状态都经 `rememberUpdatedState` 实时读写回调访问，
 * 避免无谓对象分配并保持回调触发时读取到的都是最新状态（K-12 / CA-08）。
 *
 * @param isSyncingProvider 实时读取 root 的 isJwSyncing
 * @param onSyncingChange 写回 root 的 isJwSyncing
 * @param activeJobProvider 实时读取 root 的 activeSyncJob
 * @param onActiveJobChange 写回 root 的 activeSyncJob
 * @param externalAuthTriggerProvider 实时读取 root 的 externalAuthTrigger
 * @param onExternalAuthTriggerChange 写回 root 的 externalAuthTrigger
 * @param onSyncRequestedModeChange 写回 root 的 syncRequestedMode
 * @param onSyncModeNonceIncrement 自增 root 的 syncModeNonce
 * @param onTabChange 切换 root 的 currentTab
 * @param onLoginStateChange 写回 root 的 isJwLoggedIn
 */
internal class HaiyuSyncController(
    private val context: Context,
    private val repo: AppRepository,
    private val nativeEngine: GdouNativeSyncEngine,
    private val scope: CoroutineScope,
    private val syncRequestGate: UiRequestGate,
    private val snapshotProvider: () -> AppDataSnapshot,
    private val isSyncingProvider: () -> Boolean,
    private val onSyncingChange: (Boolean) -> Unit,
    private val activeJobProvider: () -> Job?,
    private val onActiveJobChange: (Job?) -> Unit,
    private val externalAuthTriggerProvider: () -> ExternalAuthTrigger,
    private val onExternalAuthTriggerChange: (ExternalAuthTrigger) -> Unit,
    private val onSyncRequestedModeChange: (Int) -> Unit,
    private val onSyncModeNonceIncrement: () -> Unit,
    private val onTabChange: (Int) -> Unit,
    private val onLoginStateChange: (Boolean) -> Unit,
    private val onRefreshEffects: () -> Unit,
    private val showToast: (String) -> Unit
) {
    // Root-owned sync lease: survives tab switches, is single-flight and generation-safe.
    fun beginHostSync(): Int? {
        // 批量学业数据操作（加载示例/清空/导入分享码）在 IO 线程执行期间，禁止任何同步开始：
        // 否则导入提交后，在途同步的旧结果可能反手覆盖刚导入的数据（IR-01）。
        // 这些操作开始前已 cancelHostSync()，结束时（finally 释放标记）才允许新的同步。
        if (HaiyuAppActions.bulkAcademicOpInFlight.get()) return null
        if (isSyncingProvider()) return null
        onSyncingChange(true)
        return syncRequestGate.next()
    }

    fun endHostSync(token: Int) {
        if (!syncRequestGate.isCurrent(token)) return
        onSyncingChange(false)
        onActiveJobChange(null)
    }

    fun cancelHostSync() {
        syncRequestGate.invalidate()
        onSyncingChange(false)
        activeJobProvider()?.cancel()
        onActiveJobChange(null)
    }

    // Zero-WebView Native Background Quick Refresh (0ms UI jank, ~0MB extra RAM!)
    fun triggerQuickRefreshSchedule() {
        val syncToken = beginHostSync() ?: return
        // 捕获发起时的通道意图代次：收尾时若用户已在教务页改选通道，旧代次不得写回通道/偏好/触发认证。
        val intentToken = ChannelIntent.current()
        showToast("正在快速刷新课表...")
        val snap = snapshotProvider()
        // L7：首页快刷同样先读新鲜探针再选路；探针确认校园网可直连时不因默认偏好或空缓存先走 WebVPN。
        val freshProbe = NetworkChannelProbe.getFreshCachedProbe(context, maxAgeMs = 45_000L)
        val preferred = PortalChannelSelection.resolveInitialChannel(
            lastReadyChannel = nativeEngine.lastReadyChannel,
            preferOffCampusChannel = snap.settings.preferOffCampusChannel,
            freshProbeState = freshProbe?.state,
            cellularOnly = NetworkChannelProbe.isCellularOnly(context),
            // C3：读取教务页同步的进程内手选状态；手选校外 WebVPN 后首页快刷不得改走校园网直连。
            manualOffCampusSelected = PortalChannelSelection.manualOffCampusSelected
        )
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = nativeEngine.quickRefreshCourses(
                    context = context,
                    preferredChannel = preferred,
                    savedYear = snap.settings.lastSyncYearCode,
                    savedSem = snap.settings.lastSyncSemesterCode,
                    savedTermLabel = snap.settings.academicYearLabel,
                    preferLegacyWfw = false
                )
                val writeBack = channelWriteBackPolicy(intentToken)
                when (outcome) {
                    is QuickRefreshNativeOutcome.Success -> {
                        if (writeBack.applyChannelState) {
                            onLoginStateChange(true)
                            if (outcome.channel == SyncChannel.WEBVPN && (!snap.settings.preferOffCampusChannel || snap.settings.preferLegacyWfw)) {
                                if (writeBack.applyPreferences) {
                                    repo.updateSettings { it.copy(preferOffCampusChannel = true, preferLegacyWfw = false) }
                                }
                            }
                        }
                        val diff = GdouNativeSyncEngine.summarizeCourseRefreshDiff(
                            previousCourses = snap.courses,
                            nextCourses = outcome.courses,
                            practiceCount = outcome.practiceCourses.size
                        )
                        val detected = repo.replaceSyncedCourses(
                            courses = outcome.courses,
                            semesterStartDate = outcome.startDate,
                            totalWeeks = outcome.totalWeeks,
                            academicYearLabel = outcome.termLabel,
                            yearCode = outcome.yearCode,
                            semesterCode = outcome.semesterCode,
                            detectedCampusId = outcome.detectedCampusId,
                            practiceCourses = outcome.practiceCourses
                        )
                        onRefreshEffects()
                        val campusChanged = detected != null && detected != snap.settings.campus
                        showToast(
                            if (campusChanged) "${diff.message} · 已切换「${detected!!.label}」作息"
                            else diff.message
                        )
                    }
                    is QuickRefreshNativeOutcome.NeedsLogin -> {
                        // 旧通道的「需要登录」不能覆盖用户刚选的通道，也不能用旧通道拉起认证层/切走 Tab；交由新意图的校验收敛。
                        if (!writeBack.allowExternalAuthTrigger) return@launch
                        onLoginStateChange(false)
                        if (outcome.isWebVpnDenied && writeBack.applyPreferences) {
                            repo.updateSettings { it.copy(preferOffCampusChannel = true, preferLegacyWfw = false) }
                        }
                        val trigger = externalAuthTriggerProvider()
                        onExternalAuthTriggerChange(
                            ExternalAuthTrigger(
                                nonce = trigger.nonce + 1,
                                channel = outcome.channel,
                                resumeUrl = outcome.resumeUrl,
                                reason = outcome.reason,
                                isMfa = outcome.isMfa,
                                isWebVpnDenied = outcome.isWebVpnDenied,
                                autoQuickRefreshAfterLogin = true
                            )
                        )
                        onSyncRequestedModeChange(0)
                        onSyncModeNonceIncrement()
                        onTabChange(1)
                        // L14：首页快刷先弹的 toast 与教务页同口径（被拒时用资格说明，不再先推荐企微扫码）。
                        showToast(OffCampusAccessGuide.deniedReason(outcome.reason, outcome.isWebVpnDenied))
                    }
                    is QuickRefreshNativeOutcome.Error -> {
                        showToast(outcome.message)
                    }
                }
            } finally {
                endHostSync(syncToken)
            }
        }
        onActiveJobChange(job)
        job.start()
    }
}
