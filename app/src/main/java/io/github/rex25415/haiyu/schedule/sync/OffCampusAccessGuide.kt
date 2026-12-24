package io.github.rex25415.haiyu.schedule.sync

/** 校外访问资格说明的一节（标题 + 正文），纯数据，便于单测与 UI 复用。 */
data class OffCampusGuideSection(
    val title: String,
    val body: String
)

/**
 * 「校外访问资格」纯文案/判定助手（不依赖 Android，方便 JVM 单测与多处复用）。
 *
 * 内容依据学校 2026-09 公开的《教学管理信息系统内网访问指引》《校园网九月开学手册》及
 * WebVPN 登录页说明整理：
 * - 教务系统不再支持校外直接访问；已开通校园网的用户在校内连「海大校园网」/GDOU.NET；
 * - 教职工用户和校园网用户可在校外访问 webvpn.gdou.edu.cn（统一认证或企业微信扫码）；
 * - 非校园网用户校外需向校园网运维方开通「VPN服务」（微信公众号「海大校园网」→ VPN服务自助程序），
 *   开通后同样用统一认证或企业微信扫码；
 * - 未开通校园网的用户也按学校规定有图书馆电子阅览室、教学区域授权等校内路径。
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
        "学校 WebVPN 提示「未在本地用户库注册」：通常是这个账号暂未开通校园网 / VPN 校外访问权限，不是学号密码错误，也不是网络波动。"

    const val DENIED_SHORT_REASON =
        "WebVPN 提示「未在本地用户库注册」：多为账号暂未开通校园网 / VPN 校外访问权限，不是密码错误。可查看「校外访问资格」自查。"

    /** 校外访问资格说明各节；[hasLocalData] 只影响“暂时没有权限”一节的离线提示措辞。 */
    fun sections(hasLocalData: Boolean = false): List<OffCampusGuideSection> = listOf(
        OffCampusGuideSection(
            "账号是同一个，区别在权限",
            "校内校外都用学工号 + 密码的统一身份认证账号；区别是这个账号是否已开通校园网 / VPN 校外访问权限。" +
                "登录页提示「未在本地用户库注册」多半是权限未开通，不是密码错，也不是网络波动。"
        ),
        OffCampusGuideSection(
            "我在校园网内",
            "连接「海大校园网」或 GDOU.NET 后，直接使用 App 的「校园网直连」即可；这条路径不依赖校外 WebVPN 权限。" +
                "即使未订阅校园网，只要人在校内能接入校园网，也可直接走「校园网直连」登录（能否接入以学校各区域网络策略为准）。" +
                "学校公开说明：教务系统已不再支持校外直接访问，校外请走 WebVPN。"
        ),
        OffCampusGuideSection(
            "我在校外，已开通校园网",
            "教职工用户和校园网用户可在校外访问 webvpn.gdou.edu.cn：用统一认证账号（学工号 + 密码）或企业微信扫码登录 WebVPN，" +
                "再通过 App 的「校外 WebVPN」通道同步。"
        ),
        OffCampusGuideSection(
            "我在校外，未开通校园网",
            "纯校外无法直接进教务：可回校连一次校园网用「校园网直连」同步后离线查看，或让同学发「海屿分享码」导入。" +
                "需要在校外实时同步时，可按学校公开说明向校园网运维方咨询 / 开通「VPN服务」（微信公众号「海大校园网」→「VPN服务」自助程序；是否收费、如何办理以学校为准）。" +
                "也可按学校规定使用图书馆电子阅览室、教学区域授权等校内路径。"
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
     * 被 WebVPN 拒绝时，后续“重新登录”的起点应是统一认证入口（开通权限后可直接重登），
     * 而不是停在 `wengine-vpn/denied` 提示页反复看拒绝结果。非被拒场景保持引擎给的原始 URL。
     */
    fun resumeUrlFor(isWebVpnDenied: Boolean, originalUrl: String): String =
        if (isWebVpnDenied) SyncChannel.WEBVPN.authStartUrl() else originalUrl

    /**
     * L12：主卡 / 诊断共用的短通道标签。WFW 兼容通道不得再被显示成「校外 WebVPN」。
     */
    fun shortChannelLabel(channel: SyncChannel): String = when (channel) {
        SyncChannel.ON_CAMPUS -> "校园网直连"
        SyncChannel.WEBVPN -> "校外 WebVPN"
        SyncChannel.WFW_LEGACY -> "校外兼容通道（自动）"
    }

    /**
     * L12：顶部断网横幅文案。旧句「校外使用无需连接校园网」只说明不用连 Wi-Fi，却让未订阅用户
     * 误以为 WebVPN 也不需要权限；新句同时说明权限前提与未开通时的免费出路（回校直连 / 分享码）。
     */
    fun offlineBannerText(isOffCampusChannel: Boolean, channelLabel: String): String =
        if (isOffCampusChannel) {
            "暂未连通$channelLabel：请检查流量 / Wi-Fi 后重测；校外无需连接校园网 Wi-Fi，但 WebVPN 仍需账号已开通校园网 / VPN 权限，未开通可回校直连或导入同班分享码"
        } else {
            "暂未连通学校服务器，请检查 Wi-Fi 或先完成校园网认证（点此重测）"
        }

    /**
     * L8：空教室未登录入口的弹层决策。
     * 已被 WebVPN 拒绝时返回 null（调用方只回同步页+提示，不再重开注定失败的认证层）；
     * 普通未登录返回沿用当前通道的续登地址（与 [resumeUrlFor] 同源，拒绝态不会走到这里）。
     */
    fun emptyClassroomLoginResumeUrl(lastWebVpnDenied: Boolean, currentResumeUrl: String): String? =
        if (lastWebVpnDenied) null else resumeUrlFor(false, currentResumeUrl)

    /** L10：资格自查弹窗的主按钮动作。被拒后主按钮改为「导入同班分享码」，WebVPN 登录降为次按钮。 */
    enum class GuidePrimaryAction { OPEN_SHARE_CODE, OPEN_WEBVPN }

    fun guidePrimaryAction(lastWebVpnDenied: Boolean): GuidePrimaryAction =
        if (lastWebVpnDenied) GuidePrimaryAction.OPEN_SHARE_CODE else GuidePrimaryAction.OPEN_WEBVPN

    /** `lastWebVpnDenied` 内联告警的正文：可行动、不指责用户、不承诺免费/永久。 */
    fun deniedNotice(hasLocalData: Boolean = false): String = buildString {
        appendLine(DENIED_REASON)
        appendLine("• 已开通校园网（教职工 / 校园网用户）：校外可直接用统一认证或企业微信扫码登录 WebVPN；")
        appendLine("• 未开通校园网：人在校内且能接入校园网时，可直接用「校园网直连」（不依赖 WebVPN 权限）；纯校外可回校直连同步一次后离线查看或导入「海屿分享码」，也可向校园网运维方咨询 / 开通「VPN服务」（微信公众号「海大校园网」→「VPN服务」自助程序；是否收费、如何办理以学校为准），或按学校规定走图书馆电子阅览室 / 教学区域授权；")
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
            CampusNetworkState.OFF_CAMPUS_ONLY -> "当前是校外网络：教务不可直连，可尝试「校外 WebVPN」（通常需已开通校园网 / VPN 权限）"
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
                "上次 WebVPN 提示「未在本地用户库注册」：先确认账号是否已开通校园网 / VPN 权限，不是密码错误；" +
                    "点「校外访问资格自查」查看开通方式。"
            )
        }
        when (state) {
            CampusNetworkState.PROBING ->
                add("正在探测网络，稍候重试即可。")
            CampusNetworkState.ON_CAMPUS_DIRECT_READY ->
                add("当前探测到校园网：优先用「校园网直连」；同步一次后数据会保存在本机，断网也能查看。")
            CampusNetworkState.OFF_CAMPUS_ONLY ->
                add("当前为校外网络：教务系统不再支持校外直接访问，请走「校外 WebVPN」（统一认证或企业微信扫码）；通常需已开通校园网 / VPN 权限，未开通可回校直连或导入分享码。")
            CampusNetworkState.OFFLINE_OR_BLOCKED ->
                add("暂未连通学校服务：请检查流量 / Wi-Fi 是否可用；校园网用户请先完成校园网认证。校外可走「校外 WebVPN」（通常需已开通校园网 / VPN 权限）。")
        }
        if (!sessionReady && state == CampusNetworkState.OFF_CAMPUS_ONLY) {
            add("若登录页提示「未在本地用户库注册」，多半是账号未开通校园网 / VPN 权限，不必反复重试密码。")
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
            CampusNetworkState.OFF_CAMPUS_ONLY -> "校外网关入口可达（账号权限另验）"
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
