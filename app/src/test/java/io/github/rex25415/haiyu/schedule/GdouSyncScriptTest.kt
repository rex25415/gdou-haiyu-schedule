package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.GdouSyncScript
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GdouSyncScriptTest {

    @Test
    fun resolveJwLoginState_allowsForwardedPortalWhenDomConfirmedLoggedIn() {
        val sloginUrl = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/login_slogin.html"
        val tickitUrl = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/login_tickitLogin.html"

        assertTrue(
            GdouSyncScript.resolveJwLoginState(
                url = sloginUrl,
                pageTitle = "教学管理信息服务平台",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
        assertTrue(
            GdouSyncScript.resolveJwLoginState(
                url = tickitUrl,
                pageTitle = "教学管理信息服务平台",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = sloginUrl,
                pageTitle = "教学管理信息服务平台",
                pageErrorMsg = null,
                domConfirmedLoggedIn = false
            )
        )
    }

    @Test
    fun resolveJwLoginState_rejectsSsoMfaErrorAndLoginTitle() {
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = "https://authserver.gdou.edu.cn/authserver/login?service=https%3A%2F%2Fwfw.gdou.edu.cn%2F",
                pageTitle = "统一身份认证",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = "https://authserver.gdou.edu.cn/authserver/reauthCheck.html",
                pageTitle = "安全验证",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/login_slogin.html",
                pageTitle = "用户登录",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/index_initMenu.html",
                pageTitle = "教学管理信息服务平台",
                pageErrorMsg = "页面加载失败",
                domConfirmedLoggedIn = true
            )
        )
        assertTrue(
            GdouSyncScript.resolveJwLoginState(
                url = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/index_initMenu.html",
                pageTitle = "教学管理信息服务平台",
                pageErrorMsg = null,
                domConfirmedLoggedIn = false
            )
        )
    }

    @Test
    fun staleChannelError_filtersAbandonedChannelOnly() {
        assertEquals(
            "wfw.gdou.edu.cn",
            GdouSyncScript.extractHostLower("https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/login_slogin.html")
        )
        assertTrue(GdouSyncScript.isStaleChannelError(useOffCampus = true, requestUrl = "https://jw.gdou.edu.cn/"))
        assertFalse(
            GdouSyncScript.isStaleChannelError(
                useOffCampus = true,
                requestUrl = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/login_slogin.html"
            )
        )
        assertTrue(GdouSyncScript.isStaleChannelError(useOffCampus = false, requestUrl = "https://wfw.gdou.edu.cn/"))
        assertTrue(GdouSyncScript.isStaleChannelError(useOffCampus = false, requestUrl = "https://webvpn.gdou.edu.cn/"))
        assertFalse(GdouSyncScript.isStaleChannelError(useOffCampus = false, requestUrl = "https://jw.gdou.edu.cn/"))
    }

    @Test
    fun resolveJwLoginState_supportsOfficialWebVpnAndRejectsGateOrPortalRoot() {
        val webVpnLoginUrl = "https://webvpn.gdou.edu.cn/login"
        val webVpnCasUrl = GdouSyncScript.URL_WEBVPN_CAS_LOGIN
        val webVpnRootUrl = "https://webvpn.gdou.edu.cn/"
        val webVpnAuthProxyUrl =
            "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/authserver/login?service=https%3A%2F%2Fwebvpn.gdou.edu.cn%2Flogin%3Fcas_login%3Dtrue"
        val webVpnJwSloginUrl =
            "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/login_slogin.html"
        val webVpnJwHomeUrl =
            "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html"

        assertFalse(GdouSyncScript.resolveJwLoginState(webVpnLoginUrl, "WEB VPN", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webVpnCasUrl, "WEB VPN", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webVpnRootUrl, "WebVPN资源门户", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webVpnAuthProxyUrl, "统一身份认证平台", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webVpnJwSloginUrl, "教学管理信息服务平台", null, false))
        assertTrue(GdouSyncScript.resolveJwLoginState(webVpnJwSloginUrl, "教学管理信息服务平台", null, true))
        assertTrue(GdouSyncScript.resolveJwLoginState(webVpnJwHomeUrl, "教学管理信息服务平台", null, false))
    }

    @Test
    fun resolveJwLoginState_checksHostInsteadOfFullUrlSubstring() {
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                "https://attacker.example/?next=https://jw.gdou.edu.cn/xtgl/index_initMenu.html",
                "教学管理信息服务平台",
                null,
                true
            )
        )
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                "https://jw.gdou.edu.cn.attacker.example/xtgl/index_initMenu.html",
                "教学管理信息服务平台",
                null,
                true
            )
        )
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                "https://evil.example/webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html",
                "教学管理信息服务平台",
                null,
                true
            )
        )
        assertTrue(
            GdouSyncScript.resolveJwLoginState(
                "https://jw.gdou.edu.cn/xtgl/index_initMenu.html",
                "教学管理信息服务平台",
                null,
                false
            )
        )
    }

    @Test
    fun domPortalProbeScriptContainsLoggedInMarker() {
        assertTrue(GdouSyncScript.DOM_PORTAL_PROBE_SCRIPT.contains("hasLoggedInPortalDom"))
        assertTrue(GdouSyncScript.DOM_PORTAL_PROBE_SCRIPT.contains("LOGGED_IN"))
    }

    @Test
    fun urlClassifiersHandleAllPortalVariants() {
        assertTrue(GdouSyncScript.isMfaUrl("https://authserver.gdou.edu.cn/authserver/reauthCheck.html"))
        assertTrue(GdouSyncScript.isMfaUrl("https://authserver.gdou.edu.cn/authserver/reauthLoginView.html"))
        assertFalse(GdouSyncScript.isMfaUrl("https://jw.gdou.edu.cn/xtgl/index_initMenu.html"))

        assertTrue(GdouSyncScript.isUrlOnPortalLoginPath("https://wfw.gdou.edu.cn/https/foo/xtgl/login_slogin.html"))
        assertTrue(GdouSyncScript.isUrlOnPortalLoginPath("https://jw.gdou.edu.cn/xtgl/login_tickitLogin.html"))
        assertFalse(GdouSyncScript.isUrlOnPortalLoginPath("https://jw.gdou.edu.cn/kbcx/xskbcx_cxXskbcxIndex.html"))
    }

    @Test
    fun scrapeCurrentPageDomScriptCarriesBridgeTokenOnEveryCallback() {
        val token = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val domJs = GdouSyncScript.buildScrapeCurrentPageDomScript(token)
        assertTrue(domJs.contains("const HAIYU_BRIDGE_TOKEN = \"$token\";"))
        val bridgeCalls = Regex("""HaiyuBridge\.(on[A-Za-z]+)\(([^\n]*)""").findAll(domJs).toList()
        assertTrue(bridgeCalls.isNotEmpty())
        assertTrue(
            "Every HaiyuBridge call must pass the per-page token first, got: " +
                bridgeCalls.joinToString { it.value },
            bridgeCalls.all { it.groupValues[2].trimStart().startsWith("HAIYU_BRIDGE_TOKEN,") }
        )
        assertTrue(domJs.contains("hasLoggedInPortalDom"))
        assertTrue(domJs.contains("scrapeLevelExamsFromCurrentDom"))
        assertTrue(domJs.contains("scrapeGradesFromCurrentDom"))
        assertTrue(domJs.contains("scrapeExamsFromCurrentDom"))
        assertFalse(domJs.contains("\$COMMON"))
        // token 不放到 window / DOM，只存在于主框架 evaluateJavascript 脚本作用域内
        assertFalse(domJs.contains("window.HAIYU_BRIDGE_TOKEN"))
        assertFalse(domJs.contains("window.__haiyu"))
    }

    @Test
    fun scrapeCurrentPageDomScriptEscapesTokenBeforeJsInterpolation() {
        val hostileToken = "t\";HaiyuBridge.onSyncError('x');//"
        val domJs = GdouSyncScript.buildScrapeCurrentPageDomScript(hostileToken)
        assertTrue(
            domJs.contains("const HAIYU_BRIDGE_TOKEN = \"t\\\";HaiyuBridge.onSyncError('x');//\";")
        )
        assertFalse(domJs.contains("const HAIYU_BRIDGE_TOKEN = \"t\";HaiyuBridge.onSyncError"))
    }

    @Test
    fun ssoHandshakePathIsNeverTreatedAsLoggedInWithoutDomConfirmation() {
        val ssoUrl = "https://jw.gdou.edu.cn/sso/jziotlogin"
        assertTrue(GdouSyncScript.isUrlOnPortalLoginPath(ssoUrl))
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = ssoUrl,
                pageTitle = "广东海洋大学教务系统",
                pageErrorMsg = null,
                domConfirmedLoggedIn = false
            )
        )
    }

    @Test
    fun networkChannelProbeFiltersCaptivePortalsAndChecksAuthHealth() {
        assertFalse(NetworkChannelProbe.isValidProbeResponse(302, "http://172.16.10.1/portal/login"))
        assertFalse(NetworkChannelProbe.isValidProbeResponse(404, null))
        assertFalse(NetworkChannelProbe.isValidProbeResponse(407, null))
        assertFalse(NetworkChannelProbe.isValidProbeResponse(502, null))
        assertTrue(NetworkChannelProbe.isValidProbeResponse(302, "/xtgl/login_slogin.html"))
        assertTrue(
            NetworkChannelProbe.isValidProbeResponse(
                302,
                "http://authserver.gdou.edu.cn/authserver/login?service=https%3A%2F%2Fjw.gdou.edu.cn%2Fsso%2Fjziotlogin"
            )
        )
        assertEquals(
            CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            NetworkChannelProbe.classifyState(jwReachable = true, wfwReachable = true, authReachable = true)
        )
        assertEquals(
            CampusNetworkState.OFF_CAMPUS_ONLY,
            NetworkChannelProbe.classifyState(jwReachable = true, wfwReachable = true, authReachable = false)
        )
        assertFalse(NetworkChannelProbe.shouldRetryJw(jwTimedOut = true, wfwLatencyMs = 45L))
        assertTrue(NetworkChannelProbe.shouldRetryJw(jwTimedOut = true, wfwLatencyMs = 45L, jwTcpConnectTimedOut = false))
        assertTrue(NetworkChannelProbe.shouldRetryJw(jwTimedOut = true, wfwLatencyMs = 700L))
        assertTrue(NetworkChannelProbe.shouldRetryJw(jwTimedOut = false, wfwLatencyMs = 45L))
        assertTrue(NetworkChannelProbe.shouldRetryJw(jwTimedOut = true, wfwLatencyMs = null))

        // On-campus auto-restore only kicks in when user explicitly prefers campus direct and isn't logged in yet
        assertTrue(
            NetworkChannelProbe.shouldAutoRestoreOnCampus(
                userPrefersOffCampus = false,
                currentlyOffCampus = true,
                state = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                isLoggedIntoJw = false
            )
        )
        assertFalse(
            NetworkChannelProbe.shouldAutoRestoreOnCampus(
                userPrefersOffCampus = true,
                currentlyOffCampus = true,
                state = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                isLoggedIntoJw = false
            )
        )
        assertFalse(
            NetworkChannelProbe.shouldAutoRestoreOnCampus(
                userPrefersOffCampus = false,
                currentlyOffCampus = true,
                state = CampusNetworkState.ON_CAMPUS_DIRECT_READY,
                isLoggedIntoJw = true
            )
        )
        assertFalse(
            NetworkChannelProbe.shouldAutoRestoreOnCampus(
                userPrefersOffCampus = false,
                currentlyOffCampus = true,
                state = CampusNetworkState.OFF_CAMPUS_ONLY,
                isLoggedIntoJw = false
            )
        )
    }

    @Test
    fun interactiveLoginAndBareEntryUrlClassification() {
        assertTrue(GdouSyncScript.mightBeInteractiveLoginUrl("https://authserver.gdou.edu.cn/authserver/login?service=https%3A%2F%2Fjw.gdou.edu.cn%2Fsso%2Fjziotlogin"))
        assertTrue(GdouSyncScript.mightBeInteractiveLoginUrl("https://webvpn.gdou.edu.cn/login"))
        assertTrue(GdouSyncScript.mightBeInteractiveLoginUrl("https://jw.gdou.edu.cn/xtgl/login_slogin.html"))
        assertFalse(GdouSyncScript.mightBeInteractiveLoginUrl("https://jw.gdou.edu.cn/xtgl/index_initMenu.html?jsdm=xs"))
        assertFalse(GdouSyncScript.mightBeInteractiveLoginUrl(GdouSyncScript.URL_WEBVPN_JW_ENTRY))

        // Bare entry URLs without DOM confirmation must NOT impersonate a settled session during transition frames
        assertTrue(GdouSyncScript.isBareJwEntryUrl(GdouSyncScript.URL_ON_CAMPUS))
        assertTrue(GdouSyncScript.isBareJwEntryUrl(GdouSyncScript.URL_WEBVPN_JW_ENTRY))
        assertFalse(GdouSyncScript.isBareJwEntryUrl("https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html?jsdm=xs"))
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = GdouSyncScript.URL_WEBVPN_JW_ENTRY,
                pageTitle = "广东海洋大学教务系统",
                pageErrorMsg = null,
                domConfirmedLoggedIn = false
            )
        )
        assertTrue(
            GdouSyncScript.resolveJwLoginState(
                url = GdouSyncScript.URL_WEBVPN_JW_ENTRY,
                pageTitle = "教学管理信息服务平台",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
    }

    @Test
    fun webVpnDeniedPageIsNeverTreatedAsLoggedIn() {
        // WebVPN denied page (/wengine-vpn/denied) must never look logged in
        val deniedUrl = "https://webvpn.gdou.edu.cn/wengine-vpn/denied"
        assertFalse(
            GdouSyncScript.resolveJwLoginState(
                url = deniedUrl,
                pageTitle = "访问被拒绝",
                pageErrorMsg = null,
                domConfirmedLoggedIn = true
            )
        )
        assertTrue(GdouSyncScript.mightBeInteractiveLoginUrl(deniedUrl))
    }

    @Test
    fun gatewayErrorTitlesNeverImpersonateLoggedInAndPortalClassifiersWork() {
        // 1. 502/503/504 gateway error titles must NEVER impersonate logged-in JW state
        val webvpnJwHome = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html"
        assertFalse(GdouSyncScript.resolveJwLoginState(webvpnJwHome, "502 Bad Gateway", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webvpnJwHome, "503 Service Temporarily Unavailable", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webvpnJwHome, "504 Gateway Time-out", null, true))
        assertFalse(GdouSyncScript.resolveJwLoginState(webvpnJwHome, "访问出错", null, true))

        // 2. Authenticated WebVPN portal root URL classifier (auto-skip portal list straight to JW)
        assertTrue(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/"))
        assertTrue(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/?cas_login=true"))
        assertTrue(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/portal/#/index"))
        assertTrue(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/en"))
        assertFalse(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/login"))
        assertFalse(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/login?cas_login=true&ticket=ST-1"))
        assertFalse(GdouSyncScript.isAuthenticatedWebVpnPortalUrl("https://webvpn.gdou.edu.cn/wengine-vpn/denied"))
        assertFalse(
            GdouSyncScript.isAuthenticatedWebVpnPortalUrl(
                "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/authserver/login"
            )
        )
        assertFalse(GdouSyncScript.isAuthenticatedWebVpnPortalUrl(GdouSyncScript.URL_WEBVPN_JW_ENTRY))

        // 3. Fast off-campus WebVPN /login -> ?cas_login=true skip
        assertTrue(
            GdouSyncScript.shouldFastRedirectWebVpnLoginToCas(
                url = "https://webvpn.gdou.edu.cn/login",
                useOffCampus = true,
                preferLegacyWfw = false,
                pendingWeComTab = false,
                hasAutoTriggeredCas = false
            )
        )
        assertFalse(
            GdouSyncScript.shouldFastRedirectWebVpnLoginToCas(
                url = "https://webvpn.gdou.edu.cn/login?error=1",
                useOffCampus = true,
                preferLegacyWfw = false,
                pendingWeComTab = false,
                hasAutoTriggeredCas = false
            )
        )
        assertFalse(
            GdouSyncScript.shouldFastRedirectWebVpnLoginToCas(
                url = "https://webvpn.gdou.edu.cn/login",
                useOffCampus = true,
                preferLegacyWfw = false,
                pendingWeComTab = true,
                hasAutoTriggeredCas = false
            )
        )
        assertFalse(
            GdouSyncScript.shouldFastRedirectWebVpnLoginToCas(
                url = "https://webvpn.gdou.edu.cn/login",
                useOffCampus = true,
                preferLegacyWfw = false,
                pendingWeComTab = false,
                hasAutoTriggeredCas = true
            )
        )

        // 4. Direct CAS post-login personal portal fallback classifier
        assertTrue(GdouSyncScript.isAuthenticatedCasFallbackUrl("https://authserver.gdou.edu.cn/authserver/index.do"))
        assertTrue(GdouSyncScript.isAuthenticatedCasFallbackUrl("https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/authserver/index.do"))
        assertTrue(GdouSyncScript.isAuthenticatedCasFallbackUrl("https://i.gdou.edu.cn/index.html#/"))
        assertFalse(GdouSyncScript.isAuthenticatedCasFallbackUrl("https://authserver.gdou.edu.cn/authserver/login"))
        assertFalse(GdouSyncScript.isAuthenticatedCasFallbackUrl("https://authserver.gdou.edu.cn/authserver/reauthCheck.html"))
        assertFalse(GdouSyncScript.isAuthenticatedCasFallbackUrl("https://i.gdou.edu.cn/login"))
    }

    @Test
    fun webVpnPortalLandingActionForwardsGatewayOnlyWeComScanWithoutClosing() {
        // 1. WeCom QR unlocked WebVPN ticket only (cas=false) -> forward inside same WebView to proxied JW/CAS
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.FORWARD_TO_PROXIED_JW,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = "https://webvpn.gdou.edu.cn/",
                hasDirectCasTgc = false,
                hasWebVpnTicket = true,
                hasForwardedIntoVpnJw = false
            )
        )
        // 2. Normal CAS->WebVPN login (cas=true) -> immediate native handoff
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.HANDOFF,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = "https://webvpn.gdou.edu.cn/",
                hasDirectCasTgc = true,
                hasWebVpnTicket = true,
                hasForwardedIntoVpnJw = false
            )
        )
        // 3. After already forwarding once, avoid reload loop -> hand off cleanly
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.HANDOFF,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = "https://webvpn.gdou.edu.cn/",
                hasDirectCasTgc = false,
                hasWebVpnTicket = true,
                hasForwardedIntoVpnJw = true
            )
        )
        // 4. Proxied /https/... paths or missing ticket -> ignore
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.IGNORE,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html?jsdm=xs",
                hasDirectCasTgc = false,
                hasWebVpnTicket = true,
                hasForwardedIntoVpnJw = false
            )
        )
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.IGNORE,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = "https://webvpn.gdou.edu.cn/",
                hasDirectCasTgc = false,
                hasWebVpnTicket = false,
                hasForwardedIntoVpnJw = false
            )
        )
    }

    @Test
    fun directCasTgcProbeUsesAuthserverPathAndOnlyAcceptsRealNonEmptyCookie() {
        // WebView 的 CookieManager 查询 URL 必须匹配 CASTGC 的 Path=/authserver，不能用站点根 "/"。
        val probe = java.net.URI(GdouSyncScript.URL_AUTH_SERVER)
        assertEquals("https", probe.scheme)
        assertEquals("authserver.gdou.edu.cn", probe.host)
        assertEquals("/authserver/login", probe.path)
        assertTrue("查询路径必须位于 /authserver 下", probe.path.startsWith("/authserver"))

        assertTrue(GdouSyncScript.hasDirectCasTgcInCookieHeader("route=r; CASTGC=TGT-STUDENT-OK; JSESSIONID=j"))
        assertTrue(GdouSyncScript.hasDirectCasTgcInCookieHeader("castgc=tgt-case-insensitive"))
        assertTrue(GdouSyncScript.hasDirectCasTgcInCookieHeader("CASTGC=\"TGT-QUOTED\""))
        listOf(
            null,
            "",
            "route=r; JSESSIONID=j",
            "wengine_vpn_ticket=gateway-only",
            "CASTGC=",
            "CASTGC=   ",
            "CASTGC=\"\"",
            "XCASTGC=TGT-NOT-TGC",
            "OTHER=CASTGC=TGT-NOT-A-COOKIE-NAME",
            "CASTGC",
        ).forEach { header ->
            assertFalse("不应把空值/伪 Cookie 当 CASTGC：$header", GdouSyncScript.hasDirectCasTgcInCookieHeader(header))
        }

        // 同一落地页：真实存在非空 CASTGC 才立即交还原生引擎；仅企微网关 ticket 仍留在弹窗内转发。
        val portalUrl = "https://webvpn.gdou.edu.cn/"
        val realTgc = GdouSyncScript.hasDirectCasTgcInCookieHeader("CASTGC=TGT-REAL")
        val gatewayOnly = GdouSyncScript.hasDirectCasTgcInCookieHeader("wengine_vpn_ticket=gateway-only")
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.HANDOFF,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = portalUrl,
                hasDirectCasTgc = realTgc,
                hasWebVpnTicket = true,
                hasForwardedIntoVpnJw = false
            )
        )
        assertEquals(
            GdouSyncScript.WebVpnPortalLandingAction.FORWARD_TO_PROXIED_JW,
            GdouSyncScript.resolveWebVpnPortalLandingAction(
                url = portalUrl,
                hasDirectCasTgc = gatewayOnly,
                hasWebVpnTicket = true,
                hasForwardedIntoVpnJw = false
            )
        )
    }

    @Test
    fun probeCacheInvalidatesImmediatelyWhenNetworkSignatureChanges() {
        val campusSig = NetworkChannelProbe.formatNetworkSignature("101", hasWifiOrEthernet = true, hasCellular = false, hasVpn = false)
        val cellularSig = NetworkChannelProbe.formatNetworkSignature("102", hasWifiOrEthernet = false, hasCellular = true, hasVpn = false)
        val campusRes = io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult(
            state = io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            isOnWifi = true,
            jwLatencyMs = 35L
        )
        assertTrue(
            NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = campusRes,
                cachedAtMs = 1_000L,
                cachedSignature = campusSig,
                currentSignature = campusSig,
                nowMs = 10_000L
            )
        )
        assertFalse(
            NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = campusRes,
                cachedAtMs = 1_000L,
                cachedSignature = campusSig,
                currentSignature = cellularSig,
                nowMs = 2_000L
            )
        )
        val blockedRes = campusRes.copy(state = io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.OFFLINE_OR_BLOCKED)
        assertFalse(
            NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = blockedRes,
                cachedAtMs = 1_000L,
                cachedSignature = campusSig,
                currentSignature = campusSig,
                nowMs = 2_000L,
                ignoreBlocked = true
            )
        )
    }

    @Test
    fun probeCacheRejectsClockRollbackAndHonorsTtlBoundaries() {
        val sig = NetworkChannelProbe.formatNetworkSignature("101", hasWifiOrEthernet = true, hasCellular = false, hasVpn = false)
        val campusRes = io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult(
            state = io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            isOnWifi = true,
            jwLatencyMs = 35L
        )
        val cachedAt = 1_000_000L
        fun validAt(nowMs: Long, maxAgeMs: Long = 45_000L): Boolean =
            NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = campusRes,
                cachedAtMs = cachedAt,
                cachedSignature = sig,
                currentSignature = sig,
                nowMs = nowMs,
                maxAgeMs = maxAgeMs
            )

        // 正常 TTL 边界：写入前 1ms 视为回拨/非法（缓存尚不存在），恰在写入时刻与 TTL 内有效，
        // 到达 maxAgeMs（不再严格小于）即过期。
        assertFalse("nowMs 早于 cachedAtMs 必须判为无效（防时钟回拨）", validAt(cachedAt - 1))
        assertFalse("大幅回拨同样判为无效", validAt(cachedAt - 10 * 60_000L))
        assertTrue("nowMs == cachedAtMs 在 TTL 内（0 < maxAge）", validAt(cachedAt))
        assertTrue("回拨前仍在 TTL 内", validAt(cachedAt + 44_999L))
        assertFalse("到达 maxAgeMs 边界即过期", validAt(cachedAt + 45_000L))
        assertFalse("超过 TTL 过期", validAt(cachedAt + 90_000L))
        // 非法/负的 maxAge 不豁免回拨判定
        assertFalse(validAt(cachedAt - 1L, maxAgeMs = -1L))
        assertFalse(validAt(cachedAt, maxAgeMs = 0L))
    }

    @Test
    fun webSheetStrictLoginEvidenceOnlyTrustsPortalHomeTitleWithPortalPathOrDom() {
        val jwHome = "https://jw.gdou.edu.cn/xtgl/index_initMenu.html?jsdm=xs"
        val wvModule = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005"
        val kbcxModule = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151"
        val portalTitle = "教学管理信息服务平台"

        // 真实门户首页（标题 + 路径同时成立）保留即时交接。
        assertTrue(GdouSyncScript.isConfirmedJwPortalHomeUrl(jwHome))
        assertTrue(GdouSyncScript.hasConfirmedJwPortalTitle(portalTitle))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(jwHome, portalTitle, null, domConfirmedLoggedIn = false))

        // 模块名标题（Critic A F2 原白名单）不得在非登录模块页提前交接；应返回 false 让调用方走 DOM 探针。
        for (title in listOf("学生成绩查询", "成绩查询", "学生课表查询", "个人课表查询", "空教室查询", "考试信息查询", "选课学分", "等级考试成绩查询")) {
            assertFalse("module title '$title' must not be positive evidence", GdouSyncScript.hasConfirmedJwPortalTitle(title))
            assertFalse(
                "module URL with title '$title' must wait for DOM",
                GdouSyncScript.resolveWebSheetJwLoginState(wvModule, title, null, domConfirmedLoggedIn = false)
            )
            assertFalse(
                "module URL with title '$title' must wait for DOM",
                GdouSyncScript.resolveWebSheetJwLoginState(kbcxModule, title, null, domConfirmedLoggedIn = false)
            )
        }
        // 首页标题出现在模块路径、或标题带错误后缀，都不能绕过 DOM。
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(wvModule, portalTitle, null, domConfirmedLoggedIn = false))
        assertFalse(GdouSyncScript.hasConfirmedJwPortalTitle("$portalTitle - 访问出错"))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(wvModule, "学生成绩查询", null, domConfirmedLoggedIn = true))
        // 登录/bare 路径即使标题是门户首页也仍需 DOM。
        val loginUrl = "https://jw.gdou.edu.cn/xtgl/login_slogin.html"
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(loginUrl, portalTitle, null, domConfirmedLoggedIn = false))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(loginUrl, portalTitle, null, domConfirmedLoggedIn = true))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(GdouSyncScript.URL_ON_CAMPUS, portalTitle, null, domConfirmedLoggedIn = false))
    }
}
