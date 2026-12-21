package io.github.rex25415.haiyu.schedule.sync

/** 校外访问资格说明的一节（标题 + 正文），纯数据，便于单测与 UI 复用。 */
data class OffCampusGuideSection(
    val title: String,
    val body: String
)

/**
 * 「校外访问资格」纯文案/判定助手（不依赖 Android，方便 JVM 单测与多处复用）。
 *
 * 内容依据学校公开说明整理，并以学校网关实际行为校正：
 * - 教务系统不再支持校外直接访问；已开通校园网的用户在校内连「海大校园网」/GDOU.NET；
 * - 校外 WebVPN 是否可用，以学校网关是否收录该学号 / 账号权限为准，不能仅凭是否订阅校园网推断；
 *   未订阅校园网也可以先直接尝试统一认证，但不承诺一定可用；
 * - 若网关提示「未在本地用户库注册」，说明该账号当前未获 WebVPN 校外访问权限；
 *   可回校连校园网同步后离线查看、导入同班分享码，也可按学校最新说明咨询 / 办理适用的 VPN 服务
 *   （是否收费、如何办理以学校为准）；
 * - 官方指引另列有图书馆电子阅览室、教学区域授权等校内路径。
 */
object OffCampusAccessGuide {

    const val TITLE = "校外访问资格自查"
    const val SERVICE_PHONE = "0759-8203599"
    const val WEBVPN_LOGIN_URL = "https://webvpn.gdou.edu.cn/login"
    const val WEBVPN_CAS_LOGIN_URL = "https://webvpn.gdou.edu.cn/login?cas_login=true"
    const val OFFICIAL_SITE_URL = "https://www.gdou.edu.cn/"

    /** 必须随公开说明一起出现，避免把整理后的说明当成学校最新承诺。 */
    const val DISCLAIMER = "根据学校公开说明整理，具体以学校 / 海大校园网最新通知为准。"

    /**
     * WebVPN 提示「未在本地用户库注册」时的统一解释。
     * 注意：不是学号/密码错误，也不是网络波动；不要让人反复重试密码。
     */
    const val DENIED_REASON =
        "学校 WebVPN 提示「未在本地用户库注册」：说明这个账号当前未获 WebVPN 校外访问权限，不是学号密码错误，也不是网络波动。"

    const val DENIED_SHORT_REASON =
        "WebVPN 提示「未在本地用户库注册」：说明该账号当前未获 WebVPN 校外访问权限，不是密码错误。可查看「校外访问资格」自查。"

    /** 校外访问资格说明各节；[hasLocalData] 只影响“暂时没有权限”一节的离线提示措辞。 */
    fun sections(hasLocalData: Boolean = false): List<OffCampusGuideSection> = listOf(
        OffCampusGuideSection(
            "账号是同一个，能否校外访问看网关权限",
            "校内校外都用学工号 + 密码的统一身份认证账号；校外 WebVPN 是否可用，以学校网关是否收录该学号 / 账号权限为准。" +
                "登录页提示「未在本地用户库注册」说明这个账号当前未获 WebVPN 校外访问权限，不是密码错，也不是网络波动。"
        ),
        OffCampusGuideSection(
            "我在校园网内",
            "连接「海大校园网」或 GDOU.NET 后，直接使用 App 的「校园网直连」即可。" +
                "学校公开说明：教务系统已不再支持校外直接访问，校外请走 WebVPN。"
        ),
        OffCampusGuideSection(
            "我在校外，想用 WebVPN",
            "未订阅校园网也可以先直接尝试统一认证：用学工号 + 密码或企业微信扫码登录 webvpn.gdou.edu.cn。" +
                "是否可用以学校网关是否收录该学号 / 账号权限为准，不保证一定可用；可用后通过 App 的「校外 WebVPN」通道同步。"
        ),
        OffCampusGuideSection(
            "校外 WebVPN 提示未获访问权限",
            "若提示「未在本地用户库注册」，说明该账号当前未获 WebVPN 校外访问权限。可回校连一次校园网用「校园网直连」同步后离线查看，" +
                "或导入同班分享码；也可按学校最新说明（如微信公众号「海大校园网」）咨询 / 办理适用的 VPN 服务（是否收费、如何办理以学校为准）。" +
                "学校公开指引另列有图书馆电子阅览室、教学区域授权等校内路径，具体以最新通知为准。"
        ),
        OffCampusGuideSection(
            "暂时没有校外权限",
            if (hasLocalData) {
                "本地已保存的数据不会消失：断网或校外也能离线查看课表、成绩与考试；需要更新时回校连一次校园网用「校园网直连」同步即可，" +
                    "或让同班同学发「海屿分享码」导入。"
            } else {
                "回校连一次校园网用「校园网直连」同步后，数据会保存在本机，之后断网或校外也能离线查看；" +
                    "也可以让同班同学发「海屿分享码」免登录导入课表。"
            }
        ),
        OffCampusGuideSection(
            "咨询与入口",
            "服务电话：$SERVICE_PHONE（复制即可，App 不会自动拨号）· 微信公众号「海大校园网」· WebVPN 登录页：$WEBVPN_LOGIN_URL"
        )
    )

    /** 把引擎给出的过期原因替换为更准确的 WebVPN 被拒解释；非被拒场景保持原文。 */
    fun deniedReason(original: String, isWebVpnDenied: Boolean): String =
        if (isWebVpnDenied) DENIED_SHORT_REASON else original

    /**
     * 被 WebVPN 拒绝时，后续“重新登录”的起点应是统一认证入口（账号获校外访问权限后可直接重登），
     * 而不是停在 `wengine-vpn/denied` 提示页反复看拒绝结果。非被拒场景保持引擎给的原始 URL。
     */
    fun resumeUrlFor(isWebVpnDenied: Boolean, originalUrl: String): String =
        if (isWebVpnDenied) SyncChannel.WEBVPN.authStartUrl() else originalUrl

    /** `lastWebVpnDenied` 内联告警的正文：可行动、不指责用户、不承诺免费/永久。 */
    fun deniedNotice(hasLocalData: Boolean = false): String = buildString {
        appendLine(DENIED_REASON)
        appendLine("• 这不是学号密码或网络问题，重复登录通常不会改变结果；若账号刚获校外访问权限，可稍后重新登录再试。")
        appendLine("• 可回校连一次校园网用「校园网直连」同步后离线查看，或导入同班分享码；也可按学校最新说明（如微信公众号「海大校园网」）咨询 / 办理适用的 VPN 服务（是否收费、如何办理以学校为准）。")
        append(
            if (hasLocalData) {
                "• 本地已保存的数据不受影响，断网也能查看；需要更新时回校连一次校园网同步，或找同学发「海屿分享码」导入。"
            } else {
                "• 暂时没有校外权限：回校连一次校园网同步后即可离线查看，或找同学发「海屿分享码」导入。"
            }
        )
        appendLine()
        append("（$DISCLAIMER）")
    }

    /** 当前网络链路的通俗描述，用于诊断与资格自查弹窗。 */
    fun linkTypeLabel(isOnWifi: Boolean, cellularOnly: Boolean): String = when {
        isOnWifi -> "Wi-Fi / 有线"
        cellularOnly -> "蜂窝移动网络（无 Wi-Fi / VPN）"
        else -> "其他 / 未知"
    }

    /** 探针状态 + 链路的一句话解释，放在资格自查弹窗顶部。 */
    fun networkStatusLabel(state: CampusNetworkState, isOnWifi: Boolean, cellularOnly: Boolean): String {
        val link = linkTypeLabel(isOnWifi, cellularOnly)
        val stateText = when (state) {
            CampusNetworkState.PROBING -> "正在探测学校服务…"
            CampusNetworkState.ON_CAMPUS_DIRECT_READY -> "校园网直连可用（教务可直连），建议用「校园网直连」"
            CampusNetworkState.OFF_CAMPUS_ONLY -> "当前是校外网络：教务不可直连，可尝试「校外 WebVPN」（是否可用以学校网关为准）"
            CampusNetworkState.OFFLINE_OR_BLOCKED -> "暂未探测到学校服务：请检查网络；校园网用户请先完成校园网认证"
        }
        return "当前链路：$link · $stateText"
    }

    /** 诊断弹窗“怎么办”的行动建议；按探针状态与“是否被 WebVPN 拒绝”变化。 */
    fun diagnosticAdvice(
        state: CampusNetworkState,
        sessionReady: Boolean,
        lastWebVpnDenied: Boolean
    ): List<String> = buildList {
        if (lastWebVpnDenied) {
            add(
                "上次 WebVPN 提示「未在本地用户库注册」：说明该账号当前未获 WebVPN 校外访问权限，不是密码错误；" +
                    "是否可用以学校网关为准，可点「校外访问资格自查」查看说明。"
            )
        }
        when (state) {
            CampusNetworkState.PROBING ->
                add("正在探测网络，稍候重试即可。")
            CampusNetworkState.ON_CAMPUS_DIRECT_READY ->
                add("当前探测到校园网：优先用「校园网直连」；同步一次后数据会保存在本机，断网也能查看。")
            CampusNetworkState.OFF_CAMPUS_ONLY -> add(
                if (lastWebVpnDenied) {
                    "当前为校外网络：这个账号的 WebVPN 访问被学校网关拒绝，请按上面的资格说明处理，不必反复重试密码。"
                } else {
                    "当前为校外网络：教务系统不再支持校外直接访问。可尝试「校外 WebVPN」（统一认证或企业微信扫码）；未订阅校园网也可以先直接尝试统一认证，是否可用以学校网关是否收录该账号为准。"
                }
            )
            CampusNetworkState.OFFLINE_OR_BLOCKED ->
                add("暂未连通学校服务：请检查流量 / Wi-Fi 是否可用；校园网用户请先完成校园网认证。校外网络可尝试 WebVPN，未订阅校园网也可以先直接尝试统一认证，是否可用以学校网关为准。")
        }
        if (!sessionReady && state == CampusNetworkState.OFF_CAMPUS_ONLY && !lastWebVpnDenied) {
            add("若提示「未在本地用户库注册」，说明该账号当前未获 WebVPN 校外访问权限，不是密码错误，不必反复重试密码；是否可用以学校网关为准。")
        }
    }

    /**
     * 生成脱敏的网络与引擎诊断文本：只含通道、状态、延迟、学期与最近诊断摘要，
     * 不包含学号、姓名、Cookie、密码等任何个人凭据。
     */
    fun buildDiagnosticText(
        channelLabel: String,
        sessionStateLabel: String,
        sessionLatencyMs: Long?,
        probe: NetworkProbeResult,
        cellularOnly: Boolean,
        termLabel: String,
        yearCode: String,
        semesterCode: String,
        freshness: String,
        cachedMenuCount: Int,
        lastDiagnosticBrief: String?,
        lastWebVpnDenied: Boolean,
        sessionReady: Boolean
    ): String = buildString {
        appendLine("同步架构：纯 Kotlin 原生 HTTPS 并发引擎（0 常驻 WebView）")
        appendLine("当前通道：$channelLabel")
        appendLine("会话状态：$sessionStateLabel（${sessionLatencyMs?.let { "${it}ms" } ?: "-"}）")
        appendLine("网络链路：${linkTypeLabel(probe.isOnWifi, cellularOnly)}")
        val probeText = when (probe.state) {
            CampusNetworkState.PROBING -> "探测中"
            CampusNetworkState.ON_CAMPUS_DIRECT_READY -> "校园网直连可用"
            CampusNetworkState.OFF_CAMPUS_ONLY -> "校外 WebVPN 入口可达（账号是否可用以学校网关为准）"
            CampusNetworkState.OFFLINE_OR_BLOCKED -> "暂未连通"
        }
        appendLine(
            "网络探测：$probeText（jw ${probe.jwLatencyMs ?: "-"}ms · auth ${probe.authLatencyMs ?: "-"}ms · " +
                "WebVPN ${probe.wfwLatencyMs ?: "-"}ms）"
        )
        appendLine("当前学期：$termLabel（$yearCode/$semesterCode）")
        appendLine("数据新鲜度：$freshness")
        appendLine("已缓存菜单数：$cachedMenuCount")
        lastDiagnosticBrief?.let { appendLine("最近同步：$it") }
        appendLine()
        appendLine("怎么办：")
        diagnosticAdvice(probe.state, sessionReady, lastWebVpnDenied).forEach { appendLine("• $it") }
        append(DISCLAIMER)
    }
}
