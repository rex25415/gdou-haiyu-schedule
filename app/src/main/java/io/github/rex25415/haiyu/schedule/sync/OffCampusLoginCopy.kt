package io.github.rex25415.haiyu.schedule.sync

/**
 * 第 11 轮登录核心文案（core-owned，纯字符串，JVM 单测可直接断言）：
 * 统一的 WebVPN 未在本地用户库注册说明，避免红卡/引擎/快刷 toast 再出现「永久离线保存」「校园网点」
 * 「先试企微扫码」等旧承诺或无效出路建议。
 */
internal object OffCampusLoginCopy {
    const val WEBVPN_DENIED_TITLE = "学校 WebVPN 提示「未在本地用户库注册」"

    /** 引擎 NeedsAuth / NeedsLogin 的完整原因（父页/首页 toast 先展示它）。 */
    const val WEBVPN_DENIED_REASON =
        "学校 WebVPN 提示「未在本地用户库注册」：多为账号暂未开通校园网 / VPN 校外访问权限，不代表学号密码错误；" +
            "可导入同班同学分享码免登录查看，本机已保存的数据不受影响；人在校内时连上校园网后用「校园网直连」重新同步。"

    /** WebSheet 拒绝红卡正文：只陈述权限事实与可用的替代路径，不承诺永久、不推荐无效入口。 */
    const val WEBVPN_DENIED_CARD_BODY =
        "学号密码不一定有错：学校 WebVPN 通常只对已开通校园网 / VPN 校外访问权限的账号放行。\n" +
            "• 没开通也能看课表：导入同班同学的分享码，或先看示例、手动加课；本机已保存的数据不受影响。\n" +
            "• 人在校内时，连上校园网后用「校园网直连」重新同步即可。"

    const val WEBVPN_DENIED_PRIMARY_ACTION = "免登录 · 导入同班分享码"
    const val WEBVPN_DENIED_CLOSE_ACTION = "关闭，返回教务页"

    /** 红卡主/次按钮及引擎原因不得再出现的旧词或无效引导。 */
    val FORBIDDEN_WORDS = listOf(
        "永久离线保存",
        "永久",
        "校园网点",
        "先试企微扫码",
        "试企微扫码",
        "企微扫码",
        "企业微信扫码"
    )

    fun redCardStrings(): List<String> = listOf(
        WEBVPN_DENIED_TITLE,
        WEBVPN_DENIED_CARD_BODY,
        WEBVPN_DENIED_PRIMARY_ACTION,
        WEBVPN_DENIED_CLOSE_ACTION
    )

    fun engineReasonStrings(): List<String> = listOf(WEBVPN_DENIED_TITLE, WEBVPN_DENIED_REASON)
}
