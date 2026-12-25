package io.github.rex25415.haiyu.schedule.sync

import java.net.URI
import java.util.Locale

/**
 * 登录协议真值策略（第 11 轮 N1）：
 * - 「WebVPN 未在本地用户库注册」/`wengine-vpn/denied|failed` 只能由 **WEBVPN 网关自身** 证明；
 * - 任何通道下的正方模块权限页（“您没有权限访问该资源/没有权限访问该资源”等）都是端点级业务错误，
 *   不得置 isWebVpnDenied / authExpired，不得清 wengine_vpn_ticket，也不得触发 WFW 自动回退；
 * - WebVPN 下经 `/https/<hex>/...`、`/http/<hex>/...` 代理的反代正方页面同样不算网关拒绝页。
 */
internal object LoginTruthPolicy {

    /** 仅 WebVPN 网关本地用户库拒绝页才出现的专属可见文案（不含通用“没有权限访问该资源”）。 */
    internal const val GATEWAY_REGISTRY_DENIED_TEXT = "未在本地用户库注册"

    private val PROXY_PATH_RE = Regex("""^/(?:https|http)(?:-\d+)?(?:/|$)""", RegexOption.IGNORE_CASE)
    private val GATEWAY_DENIED_PATHS = setOf("/wengine-vpn/denied", "/wengine-vpn/failed")

    fun pathOf(url: String?): String {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return try {
            URI(raw).rawPath.orEmpty().ifEmpty { "/" }
        } catch (_: Exception) {
            val afterScheme = raw.substringAfter("://", raw)
            val slash = afterScheme.indexOf('/')
            if (slash < 0) "/" else afterScheme.substring(slash).substringBefore("?").substringBefore("#").ifEmpty { "/" }
        }
    }

    fun isWebVpnProxiedPath(path: String): Boolean = PROXY_PATH_RE.containsMatchIn(path)

    /** URL 是否落在 WebVPN 网关自身页面（精确 host，且不是 `/https|http/<hex>/...` 反向代理页面）。 */
    fun isWebVpnGatewayOwnPage(url: String?, webVpnRootUrl: String = "https://webvpn.gdou.edu.cn"): Boolean {
        val host = GdouSyncScript.extractHostLower(url)
        val gatewayHost = GdouSyncScript.extractHostLower(webVpnRootUrl)
        if (host.isEmpty() || gatewayHost.isEmpty() || host != gatewayHost) return false
        val path = pathOf(url)
        return path.isNotEmpty() && !isWebVpnProxiedPath(path)
    }

    fun isWebVpnGatewayDeniedPath(url: String?): Boolean {
        val normalized = pathOf(url).lowercase(Locale.US).trimEnd('/')
        return normalized in GATEWAY_DENIED_PATHS
    }

    /** 302 目标是否就是 WebVPN 网关自身的 denied/failed 拒绝页。仅 WEBVPN 通道成立。 */
    fun isWebVpnGatewayDeniedRedirect(
        channel: SyncChannel,
        targetUrl: String?,
        webVpnRootUrl: String = "https://webvpn.gdou.edu.cn"
    ): Boolean = channel == SyncChannel.WEBVPN &&
        isWebVpnGatewayOwnPage(targetUrl, webVpnRootUrl) &&
        isWebVpnGatewayDeniedPath(targetUrl)

    /** 最终响应是否可确认为 WebVPN 网关自身的拒绝页（网关路径或网关页可见专属文案）。 */
    fun isWebVpnGatewayDeniedPage(
        channel: SyncChannel,
        finalUrl: String?,
        body: String?,
        webVpnRootUrl: String = "https://webvpn.gdou.edu.cn",
        visibleText: String? = null
    ): Boolean {
        if (channel != SyncChannel.WEBVPN) return false
        if (!isWebVpnGatewayOwnPage(finalUrl, webVpnRootUrl)) return false
        if (isWebVpnGatewayDeniedPath(finalUrl)) return true
        if (visibleText != null) return visibleText.contains(GATEWAY_REGISTRY_DENIED_TEXT)
        // extractHtmlParts 把标签/注释/脚本等均替换为空格，不含空白的专属文案不可能跨标签拼出。
        if (body.isNullOrEmpty() || !body.contains(GATEWAY_REGISTRY_DENIED_TEXT)) return false
        val visible = GdouSyncHtmlParser.extractHtmlParts(body).visibleText
        return visible.contains(GATEWAY_REGISTRY_DENIED_TEXT)
    }
}
