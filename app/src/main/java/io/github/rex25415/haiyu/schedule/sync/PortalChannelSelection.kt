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
     * 首次进入教务页 / 首页快刷时解析应优先尝试的通道。
     *
     * 判定顺序（越靠前优先级越高）：
     * 1. 本次会话用户手动选了校外通道 → 保留校外通道（探针 / 默认偏好都不得覆盖）；
     * 2. 纯蜂窝（`cellularOnly`）→ 校外通道（物理上无法直连校园网；`preferLegacyWfw` 且偏好校外时为兼容通道，默认关闭）；
     * 3. 新鲜探针明确 `ON_CAMPUS_DIRECT_READY` → 永远 `ON_CAMPUS`（不会被默认 `preferOffCampusChannel=true`、
     *    空的 Cookie 缓存或"上次成功通道"改走 WebVPN）；
     * 4. 探针确认 `OFF_CAMPUS_ONLY` → 上次已是校外通道（含 `WFW_LEGACY`）则沿用，否则默认 WEBVPN；
     * 5. 其余（Wi-Fi 上探针尚无结果 / 探测中 / 不可达）：有上次成功通道记录则沿用（保留 `ON_CAMPUS` / `WFW_LEGACY`），
     *    没有历史则不因默认偏好先弹 WebVPN，落到 `ON_CAMPUS`，
     *    之后由探针返回 `OFF_CAMPUS_ONLY` 时自动降级到 WEBVPN。
     *
     * @param preferOffCampusChannel 仅用于与 `preferLegacyWfw` 组合选校外通道的类型；单独为 true 不足以选 WEBVPN。
     * @param freshProbeState 45 秒内且同网络指纹的新鲜探针结果；null 表示尚无新鲜结果。
     */
    fun resolveInitialChannel(
        lastReadyChannel: SyncChannel?,
        preferOffCampusChannel: Boolean,
        freshProbeState: CampusNetworkState?,
        cellularOnly: Boolean,
        manualOffCampusSelected: Boolean = false,
        preferLegacyWfw: Boolean = false
    ): SyncChannel {
        val offCampus = SyncChannel.preferredOffCampus(
            preferLegacyWfw = preferLegacyWfw && preferOffCampusChannel
        )
        if (manualOffCampusSelected) return offCampus
        if (cellularOnly) return offCampus
        if (freshProbeState == CampusNetworkState.ON_CAMPUS_DIRECT_READY) return SyncChannel.ON_CAMPUS
        if (freshProbeState == CampusNetworkState.OFF_CAMPUS_ONLY) {
            // 探针确认校外：上次已在校外通道（含 WFW 兼容通道）则沿用，保留真实成功通道。
            return lastReadyChannel?.takeIf { it.isOffCampus } ?: offCampus
        }
        lastReadyChannel?.let { return it }
        return SyncChannel.ON_CAMPUS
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

    /** 主登录 CTA 实际打开认证弹层时的通道与起始 URL（两者必须同属一个通道，WFW 亦然）。 */
    data class PortalAuthTarget(
        val channel: SyncChannel,
        val resumeUrl: String
    )

    /**
     * L4：未登录主 CTA 不再把通道压成「非校园网即 WEBVPN」的二元：
     * 目标通道直接沿用当前 [activeChannel]（含 WFW 兼容通道），起始 URL 跟随该通道已有的续登地址；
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
