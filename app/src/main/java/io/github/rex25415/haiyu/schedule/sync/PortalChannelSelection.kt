package io.github.rex25415.haiyu.schedule.sync

/**
 * 教务页通道选路 / 探针自动恢复的纯决策函数（不依赖 Android / Compose，方便 JVM 单测）。
 *
 * 背景：`AppSettings.preferOffCampusChannel` 的默认值是 `true`（新装 / 清数据 / 旧 JSON 缺省），
 * 它只表示"默认值"，不代表用户明确选择了校外 WebVPN。旧实现把默认偏好直接当用户选择，
 * 导致新装在校园网 Wi-Fi 里（探针已确认 `ON_CAMPUS_DIRECT_READY`）仍先选 WEBVPN 并弹出认证层。
 */
object PortalChannelSelection {

    /**
     * C3：进程内共享的「用户本次会话显式手选校外 WebVPN」状态。
     * 仅由 SyncPortalScreen 在 `manualChannelSelected / preferOffCampusChannel` 变化时同步；
     * 首页快刷（HaiyuAppSync）读取它以免把用户手选的 WebVPN 改回校园网直连。
     * 自动降级 / 自动恢复会清除手选标记；进程退出即清空，不写盘、不新增持久字段。
     */
    @Volatile
    var manualOffCampusSelected: Boolean = false
        private set

    /** 同步手选状态：只有「手动选过」且「偏好为校外」同时成立才算手选校外 WebVPN。 */
    fun updateManualSelection(manualChannelSelected: Boolean, preferOffCampusChannel: Boolean) {
        manualOffCampusSelected = manualChannelSelected && preferOffCampusChannel
    }

    /** 仅供单测隔离全局状态使用。 */
    fun resetManualSelectionForTests() {
        manualOffCampusSelected = false
    }

    /**
     * 首次进入教务页 / 首页快刷时解析应优先尝试的通道。
     *
     * 判定顺序（越靠前优先级越高）：
     * 1. 本次会话用户手动选了校外通道 → 保留校外 WebVPN（探针 / 默认偏好都不得覆盖）；
     * 2. 纯蜂窝（`cellularOnly`）→ 校外通道（物理上无法直连校园网）；
     * 3. 新鲜探针明确 `ON_CAMPUS_DIRECT_READY` → 永远 `ON_CAMPUS`（不会被默认 `preferOffCampusChannel=true`、
     *    空的 Cookie 缓存或"上次成功通道"改走 WebVPN）；
     * 4. 探针确认 `OFF_CAMPUS_ONLY` → 上次已是 WEBVPN 则沿用，否则默认 WEBVPN；
     * 5. 其余（Wi-Fi 上探针尚无结果 / 探测中 / 不可达）：有上次成功通道记录则沿用（旧 `WFW_LEGACY`
     *    记录按默认关闭降级为 WEBVPN），没有历史则不因默认偏好先弹 WebVPN，落到 `ON_CAMPUS`，
     *    之后由探针返回 `OFF_CAMPUS_ONLY` 时自动降级到 WEBVPN。
     *
     * F3：生产选路一律不选 `WFW_LEGACY`（N7 默认关闭自动 WFW 回退，旧持久化 `preferLegacyWfw=true`
     * 不再影响选路）。[experimentalAllowLegacyWfw] 仅保留给显式实验/单测，生产调用点不得传 true。
     *
     * @param preferOffCampusChannel 仅为兼容调用方签名保留；单独为 true 不足以选 WEBVPN。
     * @param freshProbeState 45 秒内且同网络指纹的新鲜探针结果；null 表示尚无新鲜结果。
     */
    fun resolveInitialChannel(
        lastReadyChannel: SyncChannel?,
        preferOffCampusChannel: Boolean,
        freshProbeState: CampusNetworkState?,
        cellularOnly: Boolean,
        manualOffCampusSelected: Boolean = false,
        experimentalAllowLegacyWfw: Boolean = false
    ): SyncChannel {
        val legacyWfwEnabled = experimentalAllowLegacyWfw && preferOffCampusChannel
        val offCampus = if (legacyWfwEnabled) SyncChannel.WFW_LEGACY else SyncChannel.WEBVPN
        if (manualOffCampusSelected) return offCampus
        if (cellularOnly) return offCampus
        if (freshProbeState == CampusNetworkState.ON_CAMPUS_DIRECT_READY) return SyncChannel.ON_CAMPUS
        if (freshProbeState == CampusNetworkState.OFF_CAMPUS_ONLY) {
            return when (lastReadyChannel) {
                SyncChannel.WEBVPN -> SyncChannel.WEBVPN
                SyncChannel.WFW_LEGACY -> if (legacyWfwEnabled) SyncChannel.WFW_LEGACY else SyncChannel.WEBVPN
                else -> offCampus
            }
        }
        return when (lastReadyChannel) {
            null -> SyncChannel.ON_CAMPUS
            SyncChannel.WFW_LEGACY -> offCampus
            else -> lastReadyChannel
        }
    }

    /**
     * F1：autoStart 首帧是否需要等待真实探针后再 verify/openAuthSheet。
     * 只有自动进入、无 45s 新鲜探针、非用户手选、且不是外部认证触发时才等待；
     * 普通入口（autoStart=false）与手动选 WebVPN 不等待、不重复弹层。
     */
    fun shouldAwaitProbeBeforeAutoStart(
        autoStartSyncOnEnter: Boolean,
        hasFreshProbe: Boolean,
        manualChannelSelected: Boolean,
        externalAuthTriggerNonce: Int
    ): Boolean = autoStartSyncOnEnter &&
        !hasFreshProbe &&
        !manualChannelSelected &&
        externalAuthTriggerNonce == 0

    /** 探针结果驱动的自动改道（降级 / 恢复）。返回 null 表示保持当前通道不动。 */
    data class ProbeTransition(
        val nextChannel: SyncChannel,
        val clearWebVpnDenied: Boolean
    )

    /**
     * C4：把探针回调里的自动降级 / 自动恢复收口为一个纯函数。
     * 调用方在返回非 null 时必须同时把 `manualChannelSelected` 复位为 false（自动改道不是手选），
     * 并关闭此前自动打开的认证弹层、清理拒绝状态（当 [ProbeTransition.clearWebVpnDenied] 为 true）。
     */
    fun onProbeResult(
        probeState: CampusNetworkState,
        activeChannel: SyncChannel,
        manualChannelSelected: Boolean,
        sessionReady: Boolean,
        lastWebVpnDenied: Boolean = false
    ): ProbeTransition? {
        if (sessionReady) return null
        if (NetworkChannelProbe.shouldAutoFallbackToOffCampus(activeChannel.isOffCampus, probeState)) {
            return ProbeTransition(nextChannel = SyncChannel.WEBVPN, clearWebVpnDenied = false)
        }
        if (
            shouldAutoRestoreToCampus(
                probeState = probeState,
                currentlyOffCampus = activeChannel.isOffCampus,
                manualChannelSelected = manualChannelSelected,
                sessionReady = sessionReady,
                lastWebVpnDenied = lastWebVpnDenied
            )
        ) {
            return ProbeTransition(nextChannel = SyncChannel.ON_CAMPUS, clearWebVpnDenied = lastWebVpnDenied)
        }
        return null
    }

    /**
     * 探针确认校园网直连可用、当前却是校外通道且未登录时，是否应自动恢复 `ON_CAMPUS`。
     *
     * - 用户本次会话手动选择的通道（`manualChannelSelected`）必须保留，不自动切走；
     * - 刚被 WebVPN 拒绝（`lastWebVpnDenied=true`）**不是**阻挡条件：人在校园网里、探针确认
     *   `jw.gdou.edu.cn` 可直连时，切回校园网直连恰好是未订阅账号的正确出路；调用方切换时应清理拒绝状态；
     * - 已连接（`sessionReady`）时不在探针回调里强制重验，避免打断当前会话。
     */
    fun shouldAutoRestoreToCampus(
        probeState: CampusNetworkState?,
        currentlyOffCampus: Boolean,
        manualChannelSelected: Boolean,
        sessionReady: Boolean,
        @Suppress("UNUSED_PARAMETER") lastWebVpnDenied: Boolean = false
    ): Boolean = probeState == CampusNetworkState.ON_CAMPUS_DIRECT_READY &&
        currentlyOffCampus &&
        !manualChannelSelected &&
        !sessionReady

    /** 主登录 CTA 实际打开认证弹层时的通道与起始 URL（两者必须同属一个通道）。 */
    data class PortalAuthTarget(
        val channel: SyncChannel,
        val resumeUrl: String
    )

    /**
     * L4：未登录主 CTA 不再把通道压成「非校园网即 WEBVPN」的二元：
     * 目标通道直接沿用当前 [activeChannel]，起始 URL 跟随该通道已有的续登地址；
     * 续登地址为空时退回该通道的认证起点。
     */
    fun primaryAuthTarget(activeChannel: SyncChannel, lastAuthResumeUrl: String): PortalAuthTarget =
        PortalAuthTarget(
            channel = activeChannel,
            resumeUrl = lastAuthResumeUrl.ifBlank { activeChannel.authStartUrl() }
        )

    /** L4：清除登录缓存后，续登地址随当前 [activeChannel] 重算，避免通道与 URL 错配。 */
    fun resumeUrlAfterClearingAuthCache(activeChannel: SyncChannel): String =
        activeChannel.authStartUrl()
}
