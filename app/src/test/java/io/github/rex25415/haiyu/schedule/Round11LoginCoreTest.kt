package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.GdouSyncHtmlParser
import io.github.rex25415.haiyu.schedule.sync.GdouSyncScript
import io.github.rex25415.haiyu.schedule.sync.InMemoryGdouCookieStore
import io.github.rex25415.haiyu.schedule.sync.LoginTruthPolicy
import io.github.rex25415.haiyu.schedule.sync.NativeCallResult
import io.github.rex25415.haiyu.schedule.sync.OffCampusLoginCopy
import io.github.rex25415.haiyu.schedule.sync.SessionCheckResult
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 第 11 轮登录核心回归（r11-login-core）：
 * - N1：通用模块权限短语不得跨通道被当成 WebVPN 拒绝/登录过期；
 * - 真实 WebVPN 网关拒绝才清票/报 denied，且默认不触发 WFW 自动回退。
 */
class Round11LoginCoreTest {

    private data class Req(
        val method: String,
        val path: String,
        val query: String,
        val headers: Map<String, String>,
        val body: String
    )

    private data class Resp(
        val status: Int = 200,
        val body: String = "",
        val headers: List<Pair<String, String>> = emptyList()
    )

    private class MiniServer(private val handler: (Req) -> Resp) : AutoCloseable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val pool = Executors.newCachedThreadPool()
        val requests = CopyOnWriteArrayList<Req>()
        val baseUrl: String = "http://127.0.0.1:${socket.localPort}"

        init {
            pool.execute {
                while (running.get()) {
                    val client = try { socket.accept() } catch (_: Exception) { break }
                    pool.execute {
                        client.use { s ->
                            s.soTimeout = 5000
                            val input = BufferedInputStream(s.getInputStream())
                            val headerBuf = StringBuilder()
                            var contentLen = 0
                            while (true) {
                                val line = readLine(input) ?: return@use
                                if (line.isEmpty()) break
                                headerBuf.append(line).append('\n')
                            }
                            val lines = headerBuf.toString().lines().filter { it.isNotEmpty() }
                            if (lines.isEmpty()) return@use
                            val first = lines[0].split(" ")
                            if (first.size < 2) return@use
                            val headers = LinkedHashMap<String, String>()
                            for (i in 1 until lines.size) {
                                val idx = lines[i].indexOf(':')
                                if (idx > 0) {
                                    val k = lines[i].substring(0, idx).trim().lowercase()
                                    val v = lines[i].substring(idx + 1).trim()
                                    headers[k] = v
                                    if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
                                }
                            }
                            val bodyBytes = if (contentLen > 0) {
                                val buf = ByteArray(contentLen)
                                var read = 0
                                while (read < contentLen) {
                                    val n = input.read(buf, read, contentLen - read)
                                    if (n <= 0) break
                                    read += n
                                }
                                buf.copyOf(read)
                            } else ByteArray(0)
                            val target = first[1]
                            val req = Req(
                                method = first[0].trim(),
                                path = target.substringBefore("?"),
                                query = target.substringAfter("?", ""),
                                headers = headers,
                                body = bodyBytes.toString(Charsets.UTF_8)
                            )
                            requests.add(req)
                            val resp = handler(req)
                            val payload = resp.body.toByteArray(Charsets.UTF_8)
                            val sb = StringBuilder()
                            sb.append("HTTP/1.1 ${resp.status} Status\r\n")
                            for ((k, v) in resp.headers) sb.append("$k: $v\r\n")
                            sb.append("Content-Length: ${payload.size}\r\nConnection: close\r\n\r\n")
                            val out = s.getOutputStream()
                            out.write(sb.toString().toByteArray(Charsets.UTF_8))
                            if (payload.isNotEmpty()) out.write(payload)
                            out.flush()
                        }
                    }
                }
            }
        }

        private fun readLine(input: BufferedInputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) return if (sb.isEmpty()) null else sb.toString()
                if (b == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                    return sb.toString()
                }
                sb.append(b.toChar())
            }
        }

        override fun close() {
            running.set(false)
            try { socket.close() } catch (_: Exception) {}
            pool.shutdownNow()
        }
    }

    private val menuHtml =
        """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','个人课表查询')">课表</a></body></html>"""

    // ---------------- N1 ----------------

    @Test
    fun genericPermissionPhrasesAreEndpointFailuresOnEveryChannelAndPreserveTicket() = runBlocking {
        val f403a = "<html><title>提示</title><body>您没有权限访问该资源</body></html>"
        val f403b = "<html><title>提示</title><body>没有权限访问该资源</body></html>"
        val f200 = "<html><title>提示</title><body>您没有权限访问该资源，请联系管理员</body></html>"
        val cases = listOf(
            Triple(403, f403a, "您没有权限访问该资源"),
            Triple(403, f403b, "没有权限访问该资源"),
            Triple(200, f200, "200 权限页")
        )
        for (channel in SyncChannel.values()) {
            for ((status, body, label) in cases) {
                MiniServer { Resp(status = status, body = body) }.use { server ->
                    val store = InMemoryGdouCookieStore()
                    store.saveResponseCookies(
                        "${server.baseUrl}/",
                        listOf("wengine_vpn_ticket=wrdvpn1-VALID; Path=/; HttpOnly")
                    )
                    if (channel == SyncChannel.WFW_LEGACY) {
                        store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=WFW-JW-OK; Path=/; HttpOnly"))
                    } else {
                        store.saveResponseCookies(
                            "${server.baseUrl}/authserver/login",
                            listOf("CASTGC=TGT-VALID; Path=/authserver; HttpOnly")
                        )
                    }
                    val engine = GdouNativeSyncEngine(
                        cookieStore = store,
                        customBaseUrlOverride = server.baseUrl,
                        allowLoopbackForTest = true,
                        casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                        webVpnHostOverride = server.baseUrl,
                        wfwHostOverride = server.baseUrl
                    )
                    val res = engine.establishOrVerifySession(
                        channel,
                        forceReverify = true,
                        allowLegacyWfw = channel == SyncChannel.WFW_LEGACY
                    )
                    assertTrue(
                        "$channel/$status/$label: permission page must not be NeedsAuth/denied, got $res",
                        res is SessionCheckResult.NetworkError
                    )
                    assertTrue(
                        "$channel/$status/$label: valid wengine_vpn_ticket must be preserved",
                        engine.hasWebVpnTicketCookie()
                    )
                    assertTrue(
                        "$channel/$status/$label: no WFW/cross-service request may be issued: ${server.requests.map { it.path to it.query }}",
                        server.requests.none { it.path == "/sso/jziotlogin" || it.path.contains("/authserver/") }
                    )

                    val opts = engine.fetchAcademicOptions(channel, forceRefresh = true)
                    assertTrue(
                        "$channel/$status/$label: options should be endpoint Failure, got $opts",
                        opts is NativeCallResult.Failure
                    )
                    assertTrue(
                        "$channel/$status/$label: permission failure hint should be accurate, got ${(opts as NativeCallResult.Failure).message}",
                        opts.message.contains("暂未开放")
                    )
                    assertTrue(
                        "$channel/$status/$label: options failure must keep ticket",
                        engine.hasWebVpnTicketCookie()
                    )
                }
            }
        }
    }

    @Test
    fun permissionPhrasesAreNotStrongAuthEvidenceButEndpointPermissionHints() {
        val a = "<html><title>提示</title><body>您没有权限访问该资源</body></html>"
        val b = "<html><title>提示</title><body>没有权限访问该资源</body></html>"
        assertFalse(GdouSyncHtmlParser.isStrongAuthExpiredHtml(a))
        assertFalse(GdouSyncHtmlParser.isAuthExpiredHtml(a))
        assertFalse(GdouSyncHtmlParser.isStrongAuthExpiredHtml(b))
        assertFalse(GdouSyncHtmlParser.isAuthExpiredHtml(b))
        assertTrue(GdouSyncHtmlParser.classifyNonJsonHtml(a, "x").contains("暂未开放"))
        assertTrue(GdouSyncHtmlParser.classifyNonJsonHtml(b, "x").contains("暂未开放"))
    }

    @Test
    fun proxiedJwPermissionPageInsideWebVpnIsNotGatewayDenied() = runBlocking {
        val proxied = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html"
        val permissionHtml = "<html><title>提示</title><body>您没有权限访问该资源</body></html>"
        val genericPage = "<html><title>提示</title><body>没有权限访问该资源</body></html>"
        assertFalse(LoginTruthPolicy.isWebVpnGatewayDeniedPage(SyncChannel.WEBVPN, proxied, genericPage))
        assertFalse(
            LoginTruthPolicy.isWebVpnGatewayDeniedPage(
                SyncChannel.WEBVPN,
                proxied,
                "<html><body>未在本地用户库注册</body></html>"
            )
        )
        assertFalse(
            LoginTruthPolicy.isWebVpnGatewayDeniedPage(
                SyncChannel.WEBVPN,
                "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/wengine-vpn/denied",
                ""
            )
        )
        assertFalse(
            LoginTruthPolicy.isWebVpnGatewayDeniedRedirect(
                channel = SyncChannel.ON_CAMPUS,
                targetUrl = "https://webvpn.gdou.edu.cn/wengine-vpn/denied"
            )
        )
        assertFalse(
            LoginTruthPolicy.isWebVpnGatewayDeniedPage(
                SyncChannel.ON_CAMPUS,
                "https://webvpn.gdou.edu.cn/wengine-vpn/denied",
                ""
            )
        )
        assertTrue(
            LoginTruthPolicy.isWebVpnGatewayDeniedPage(
                SyncChannel.WEBVPN,
                "https://webvpn.gdou.edu.cn/wengine-vpn/denied",
                ""
            )
        )
        assertTrue(
            LoginTruthPolicy.isWebVpnGatewayDeniedRedirect(
                channel = SyncChannel.WEBVPN,
                targetUrl = "https://webvpn.gdou.edu.cn/wengine-vpn/failed"
            )
        )
        assertTrue(
            LoginTruthPolicy.isWebVpnGatewayDeniedPage(
                SyncChannel.WEBVPN,
                "https://webvpn.gdou.edu.cn/login",
                "<html><body>未在本地用户库注册，请联系管理员</body></html>"
            )
        )

        MiniServer { Resp(status = 200, body = permissionHtml) }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("wengine_vpn_ticket=wrdvpn1-VALID; Path=/; HttpOnly"))
            store.saveResponseCookies(
                "${server.baseUrl}/authserver/login",
                listOf("CASTGC=TGT-VALID; Path=/authserver; HttpOnly")
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = "${server.baseUrl}/https/${GdouSyncScript.WEBVPN_JW_HEX}",
                allowLoopbackForTest = true,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                webVpnHostOverride = server.baseUrl
            )
            val res = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("proxied JW permission page must not be WebVPN denied, got $res", res is SessionCheckResult.NetworkError)
            assertTrue("proxied permission page must keep valid WebVPN ticket", engine.hasWebVpnTicketCookie())
            assertTrue(
                "proxied permission page must not trigger WFW/CAS minting: ${server.requests.map { it.path }}",
                server.requests.none { it.path == "/sso/jziotlogin" || it.path.contains("/authserver/") }
            )
        }
    }

    @Test
    fun realWebVpnGatewayDeniedPageClearsTicketAndReportsDeniedWithoutWfwWhenUnavailable() = runBlocking {
        MiniServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> Resp(
                    status = 302,
                    headers = listOf("Location" to "/wengine-vpn/denied")
                )
                else -> Resp(status = 404, body = "not found")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("wengine_vpn_ticket=wrdvpn1-VALID; Path=/; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                webVpnHostOverride = server.baseUrl
            )
            val res = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("real gateway denied page must surface NeedsAuth, got $res", res is SessionCheckResult.NeedsAuth)
            val needs = res as SessionCheckResult.NeedsAuth
            assertTrue(needs.isWebVpnDenied)
            assertEquals(SyncChannel.WEBVPN, needs.channel)
            assertFalse("stale wengine_vpn_ticket must be cleared on real gateway denial", engine.hasWebVpnTicketCookie())
            assertTrue("no WFW request when bridge/CAS unavailable: ${server.requests.map { it.path }}", server.requests.none { it.path == "/sso/jziotlogin" })
        }
    }

    // ---------------- N2 / N3 ----------------

    @Test
    fun webSheetDeniedStateOnlyTriggersForGatewayOwnDenialPages() {
        val proxyPermission = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html"
        assertFalse(
            "proxied JW permission page must never show red card",
            GdouSyncScript.isWebSheetWebVpnDenied(proxyPermission, "访问被拒绝", null, domWebVpnDenied = true)
        )
        assertFalse(
            GdouSyncScript.isWebSheetWebVpnDenied(proxyPermission, "提示", null, domWebVpnDenied = false)
        )
        assertFalse(
            "proxy path embedded with wengine-vpn/denied is still a proxied JW page",
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/wengine-vpn/denied",
                "提示",
                null,
                domWebVpnDenied = false
            )
        )
        assertTrue(
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/wengine-vpn/denied",
                "WebVPN",
                null,
                domWebVpnDenied = false
            )
        )
        assertTrue(
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/wengine-vpn/failed",
                "WebVPN",
                null,
                domWebVpnDenied = false
            )
        )
        assertTrue(
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/",
                "提示",
                null,
                domWebVpnDenied = true
            )
        )
        assertTrue(
            "only gateway own page title 访问被拒绝 counts (non-proxy)",
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/portal/",
                "访问被拒绝",
                null,
                domWebVpnDenied = false
            )
        )
        assertFalse(
            "gateway login page with normal title is not denied",
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/login",
                "统一身份认证",
                null,
                domWebVpnDenied = false
            )
        )
        assertFalse(
            "page load error suppresses red card",
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://webvpn.gdou.edu.cn/wengine-vpn/denied",
                "访问被拒绝",
                "页面加载失败",
                domWebVpnDenied = true
            )
        )
        assertFalse(
            "substring host in path/query must not impersonate gateway",
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://evil.example/webvpn.gdou.edu.cn/wengine-vpn/denied",
                "访问被拒绝",
                null,
                domWebVpnDenied = true
            )
        )
        assertFalse(
            "other gdou subdomain is not the gateway host",
            GdouSyncScript.isWebSheetWebVpnDenied(
                "https://jw.gdou.edu.cn/webvpn.gdou.edu.cn/wengine-vpn/denied",
                "访问被拒绝",
                null,
                domWebVpnDenied = true
            )
        )
    }

    @Test
    fun webSheetLoginStateRequiresPortalHomeTitleAndPathOrDomEvidence() {
        val home = "https://jw.gdou.edu.cn/xtgl/index_initMenu.html"
        val webVpnHome = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}/xtgl/index_initMenu.html"
        val wfwHome = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/index_initMenu.html"
        val portalTitle = "教学管理信息服务平台"
        // URL-only + innocuous/module titles must NOT be treated as logged in anymore (old resolveJwLoginState returned true).
        assertTrue(GdouSyncScript.resolveJwLoginState(home, "系统提示", null, domConfirmedLoggedIn = false))
        assertFalse(
            "unknown/non-login title without DOM evidence must not hand off",
            GdouSyncScript.resolveWebSheetJwLoginState(home, "系统提示", null, domConfirmedLoggedIn = false)
        )
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(webVpnHome, "提示", null, domConfirmedLoggedIn = false))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(wfwHome, "微门户", null, domConfirmedLoggedIn = false))

        // F2：模块名标题（旧白名单过宽）出现在非登录模块页且无 DOM 证据时不得交接，必须走 DOM 探针。
        val wvBase = "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}"
        val moduleCases = listOf(
            "$wvBase/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005" to "学生成绩查询",
            "$wvBase/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005" to "成绩查询",
            "$wvBase/cjcx/djkscx_cxXsDjksxxIndex.html?gnmkdm=N305010" to "等级考试成绩查询",
            "$wvBase/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default" to "学生课表查询",
            "$wvBase/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default" to "个人课表查询",
            "$wvBase/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default" to "空教室查询",
            "$wvBase/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105" to "考试信息查询",
            "$wvBase/xspjgl/xspj_cxXspjIndex.html?gnmkdm=N401605" to "选课学分"
        )
        for ((url, moduleTitle) in moduleCases) {
            assertFalse(
                "module title '$moduleTitle' on non-login module page without DOM must wait for DOM probe",
                GdouSyncScript.resolveWebSheetJwLoginState(url, moduleTitle, null, domConfirmedLoggedIn = false)
            )
            assertFalse("module title '$moduleTitle' alone is not portal-home title", GdouSyncScript.hasConfirmedJwPortalTitle(moduleTitle))
            assertFalse("module URL is not portal home path: $url", GdouSyncScript.isConfirmedJwPortalHomeUrl(url))
        }
        // 权限页 / 评教拦截页的 HTML 没有已登录教务模块 DOM；标题为模块名也不会提前 HANDOFF。
        val permissionHtml = """<html><head><title>学生成绩查询</title></head><body>您没有权限访问该资源</body></html>"""
        val evalHtml = """<html><head><title>学生课表查询</title></head><body>你有课程未通过，请点击查看详情并确认后方可进行后续操作</body></html>"""
        assertFalse(GdouSyncHtmlParser.hasJwModuleDom(permissionHtml))
        assertFalse(GdouSyncHtmlParser.hasJwModuleDom(evalHtml))
        val gradeUrl = "$wvBase/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005"
        assertTrue("legacy resolver is title-permissive for module pages", GdouSyncScript.resolveJwLoginState(gradeUrl, "学生成绩查询", null, false))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(gradeUrl, "学生成绩查询", null, false))
        assertFalse(
            "portal-home title on a module path must not bypass DOM probe",
            GdouSyncScript.resolveWebSheetJwLoginState(gradeUrl, portalTitle, null, false)
        )
        assertFalse(
            "module title on portal-home path must not bypass DOM probe",
            GdouSyncScript.resolveWebSheetJwLoginState(home, "学生成绩查询", null, false)
        )

        // Positive title evidence: 仅「门户首页路径 + 门户首页专属标题」（含直连/WebVPN/WFW 代理首页）即时交接。
        assertTrue(GdouSyncScript.hasConfirmedJwPortalTitle(portalTitle))
        assertTrue(GdouSyncScript.hasConfirmedJwPortalTitle(" $portalTitle \n"))
        assertFalse(GdouSyncScript.hasConfirmedJwPortalTitle("$portalTitle - 访问被拒绝"))
        assertTrue(GdouSyncScript.isConfirmedJwPortalHomeUrl(home))
        assertTrue(GdouSyncScript.isConfirmedJwPortalHomeUrl(webVpnHome))
        assertTrue(GdouSyncScript.isConfirmedJwPortalHomeUrl(wfwHome))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(home, portalTitle, null, domConfirmedLoggedIn = false))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(webVpnHome, portalTitle, null, domConfirmedLoggedIn = false))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(wfwHome, portalTitle, null, domConfirmedLoggedIn = false))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(gradeUrl, "学生成绩查询", null, domConfirmedLoggedIn = true))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(home, "系统提示", null, domConfirmedLoggedIn = true))

        // Error/permission/intercept titles never hand off, even on portal-home URL or DOM claimed.
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(webVpnHome, "访问被拒绝", null, domConfirmedLoggedIn = false))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(home, "访问出错", null, domConfirmedLoggedIn = true))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(home, "502 Bad Gateway", null, domConfirmedLoggedIn = true))
        // Login/ticket forwarding and bare entry paths still require real DOM confirmation.
        val loginUrl = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/xtgl/login_slogin.html"
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(loginUrl, portalTitle, null, domConfirmedLoggedIn = false))
        assertTrue(GdouSyncScript.resolveWebSheetJwLoginState(loginUrl, portalTitle, null, domConfirmedLoggedIn = true))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(GdouSyncScript.URL_WEBVPN_JW_ENTRY, portalTitle, null, domConfirmedLoggedIn = false))
        assertFalse(GdouSyncScript.resolveWebSheetJwLoginState(home, portalTitle, "页面加载失败", domConfirmedLoggedIn = true))
    }

    @Test
    fun webSheetSourceRemovesUrlOnlyEarlyHandoffAndGenericPermissionDom() {
        val source = locateMainSource("ui/components/EphemeralGdouWebSheet.kt")
        val startedStart = source.indexOf("override fun onPageStarted(")
        val startedEnd = source.indexOf("override fun onPageCommitVisible(", startedStart)
        assertTrue("onPageStarted block not found", startedStart >= 0 && startedEnd > startedStart)
        fun codeOnly(block: String): String = block.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        val started = codeOnly(source.substring(startedStart, startedEnd))
        assertFalse("onPageStarted must not decide logged-in state", started.contains("resolveJwLoginState("))
        assertFalse("onPageStarted must not use strict finished-state handoff", started.contains("resolveWebSheetJwLoginState"))
        assertFalse(started.contains("triggerInstantAuthHandoff(view, SyncChannel.WEBVPN)"))
        assertFalse(started.contains("triggerInstantAuthHandoff(view, SyncChannel.ON_CAMPUS)"))
        assertTrue(started.contains("isWebVpnGatewayDeniedUrl"))

        val finishedStart = source.indexOf("override fun onPageFinished(")
        val finishedEnd = source.indexOf("override fun onReceivedError(", finishedStart)
        assertTrue("onPageFinished block not found", finishedStart >= 0 && finishedEnd > finishedStart)
        val finished = codeOnly(source.substring(finishedStart, finishedEnd))
        assertTrue(finished.contains("resolveWebSheetJwLoginState("))
        assertTrue(finished.contains("resolveJwLoginState(finishedUrl, titleNow, null, domConfirmedLoggedIn = true)"))
        assertTrue(finished.contains("DOM_PORTAL_PROBE_SCRIPT"))
        assertTrue(finished.contains("isWebVpnGatewayOwnPage(finishedUrl)"))
        assertFalse("generic permission phrase must be removed from DOM red-card script", finished.contains("没有权限访问该资源"))
        assertTrue(finished.contains("未在本地用户库注册"))
        assertTrue(
            "red card state must be derived through pure gateway-only function",
            source.contains("GdouSyncScript.isWebSheetWebVpnDenied(currentUrl, pageTitle, pageErrorMsg, domWebVpnDenied)")
        )
    }

    // ---------------- L6 ----------------

    @Test
    fun redCardCopyHasNoForbiddenPromisesAndOnlyKeepsShareCodeAndCloseActions() {
        val all = OffCampusLoginCopy.redCardStrings() + OffCampusLoginCopy.engineReasonStrings()
        assertTrue(all.all { it.isNotBlank() })
        for (word in OffCampusLoginCopy.FORBIDDEN_WORDS) {
            assertFalse("copy must not contain forbidden '$word': $all", all.any { it.contains(word) })
        }
        val body = OffCampusLoginCopy.WEBVPN_DENIED_CARD_BODY
        assertTrue("body must point to share code: $body", body.contains("分享码"))
        assertTrue("body must point to on-campus direct only for campus users: $body", body.contains("校园网直连"))
        assertTrue("body must say password may be fine: $body", body.contains("不代表") || body.contains("不一定"))
        assertTrue("body must reassure local data: $body", body.contains("本机已保存的数据不受影响"))
        assertTrue("primary action must be share code", OffCampusLoginCopy.WEBVPN_DENIED_PRIMARY_ACTION.contains("分享码"))

        val source = locateMainSource("ui/components/EphemeralGdouWebSheet.kt")
        val cardStart = source.indexOf("if (isWebVpnAccessDenied)")
        val cardEnd = source.indexOf("AndroidView", cardStart)
        assertTrue("red card block not found", cardStart >= 0 && cardEnd > cardStart)
        val cardBlock = source.substring(cardStart, cardEnd)
        for (word in listOf("永久离线保存", "校园网点", "试企微扫码", "先试企微扫码", "切校园网直连")) {
            assertFalse("red card block must not retain '$word'", cardBlock.contains(word))
        }
        assertFalse("red card block must not open channel switch/WebView bypass", cardBlock.contains("onSwitchRequest"))
        assertTrue("red card must use core-owned title copy", cardBlock.contains("OffCampusLoginCopy.WEBVPN_DENIED_TITLE"))
        assertTrue("red card must use core-owned body copy", cardBlock.contains("OffCampusLoginCopy.WEBVPN_DENIED_CARD_BODY"))
        assertTrue("red card must use core-owned primary copy", cardBlock.contains("OffCampusLoginCopy.WEBVPN_DENIED_PRIMARY_ACTION"))
        assertTrue("red card must use core-owned close copy", cardBlock.contains("OffCampusLoginCopy.WEBVPN_DENIED_CLOSE_ACTION"))
        assertTrue("red card primary must open share code", cardBlock.contains("onOpenShareCode()"))
        assertTrue("red card secondary must dismiss", cardBlock.contains("onClick = { onDismiss() }"))
        assertTrue("red card buttons must keep 48dp min touch height", Regex("""heightIn\(min = 48\.dp\)""").findAll(cardBlock).count() >= 2)
    }

    // ---------------- L11 ----------------

    private fun fakeQuickRefreshContext(): android.content.Context {
        // JVM 单测无 Android 运行时：用 Unsafe 分配未初始化的 ContextWrapper 仅作为「非空 context」哨兵，
        // 乐观 denied 路径不会调用 Context 的任何方法。
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val allocated = unsafeClass.getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, android.content.ContextWrapper::class.java)
        return allocated as android.content.Context
    }

    @Test
    fun optimisticQuickRefreshOnWebVpnDeniedClearsStaleTicketAndInvalidatesCacheWithoutWfw() = runBlocking {
        val menuHtml = """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div></body></html>"""
        val optionsHits = java.util.concurrent.atomic.AtomicInteger(0)
        MiniServer { req ->
            when {
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    Resp(status = 302, headers = listOf("Location" to "/wengine-vpn/denied"))
                }
                req.path == "/xtgl/index_initMenu.html" -> Resp(status = 200, body = menuHtml)
                req.path == "/authserver/login" -> Resp(status = 404, body = "unexpected CAS mint")
                else -> Resp(status = 404, body = "not found")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies(
                "${server.baseUrl}/",
                listOf("wengine_vpn_ticket=wrdvpn1-OLD-TICKET; Path=/; HttpOnly")
            )
            store.saveResponseCookies(
                "${server.baseUrl}/authserver/login",
                listOf("CASTGC=TGT-VALID; Path=/authserver; HttpOnly")
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                webVpnHostOverride = server.baseUrl,
                wfwHostOverride = server.baseUrl
            )
            assertTrue("precondition: old ticket present", engine.hasWebVpnTicketCookie())
            val outcome = engine.quickRefreshCourses(
                context = fakeQuickRefreshContext(),
                preferredChannel = SyncChannel.WEBVPN,
                savedYear = "2026",
                savedSem = "3",
                savedTermLabel = "2026-2027 第一学期",
                preferLegacyWfw = false
            )
            assertTrue("optimistic denied must surface NeedsLogin, got $outcome", outcome is QuickRefreshNativeOutcome.NeedsLogin)
            val needs = outcome as QuickRefreshNativeOutcome.NeedsLogin
            assertEquals(SyncChannel.WEBVPN, needs.channel)
            assertTrue("real gateway denial must keep isWebVpnDenied", needs.isWebVpnDenied)
            assertFalse("old wengine_vpn_ticket must be cleared after optimistic denied", engine.hasWebVpnTicketCookie())
            assertFalse("denied channel cache must be invalidated (not warm)", engine.isSessionWarm(SyncChannel.WEBVPN))
            assertTrue("optimistic attempt should hit options at least once", optionsHits.get() >= 1)
            assertTrue(
                "default must not attempt WFW/CAS minting: ${server.requests.map { it.path }}",
                server.requests.none { it.path == "/sso/jziotlogin" || it.path == "/authserver/login" }
            )
            assertFalse("denied reason must not recommend WeCom QR: ${needs.reason}", needs.reason.contains("扫码"))
        }
    }

    // ---------------- N4 ----------------

    @Test
    fun cancelledStaleVerifyCannotWriteCookiesMarkWarmOrOverwriteLastReadyChannel() = runBlocking {
        val menuHits = AtomicInteger(0)
        val staleRequestStarted = CountDownLatch(1)
        val releaseStaleResponse = CountDownLatch(1)
        MiniServer { req ->
            when (req.path) {
                "/xtgl/index_initMenu.html" -> {
                    val hit = menuHits.incrementAndGet()
                    if (hit == 1) {
                        Resp(
                            status = 200,
                            body = menuHtml,
                            headers = listOf("Set-Cookie" to "JSESSIONID=FIRST-OK; Path=/; HttpOnly")
                        )
                    } else {
                        staleRequestStarted.countDown()
                        releaseStaleResponse.await(5, TimeUnit.SECONDS)
                        Resp(
                            status = 200,
                            body = menuHtml,
                            headers = listOf("Set-Cookie" to "JSESSIONID=STALE-CANCELLED; Path=/; HttpOnly")
                        )
                    }
                }
                else -> Resp(status = 404, body = "not found")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            // 先建立一个有效的 ON_CAMPUS 会话（warm + lastReadyChannel=ON_CAMPUS + 第一方 cookie）。
            val first = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
            assertTrue("initial ON_CAMPUS verify should be Ready, got $first", first is SessionCheckResult.Ready)
            assertEquals(SyncChannel.ON_CAMPUS, engine.lastReadyChannel)
            assertTrue(engine.isSessionWarm(SyncChannel.ON_CAMPUS))

            // 第二次模拟旧通道/旧 verify 已在途，返回前被 cancel（不是 logout，epoch 不变）。
            val staleResult = AtomicReference<Any?>(null)
            val staleJob = launch(Dispatchers.Default) {
                staleResult.set(engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true))
            }
            assertTrue("stale verify request should reach the server", staleRequestStarted.await(5, TimeUnit.SECONDS))
            staleJob.cancel()
            releaseStaleResponse.countDown()
            staleJob.join()

            val cookies = store.getCookieHeader("${server.baseUrl}/").orEmpty()
            assertTrue("existing valid cookie must remain: $cookies", cookies.contains("JSESSIONID=FIRST-OK"))
            assertFalse("cancelled in-flight response must not write Set-Cookie: $cookies", cookies.contains("STALE-CANCELLED"))
            assertFalse("cancelled verify must not mark its channel warm", engine.isSessionWarm(SyncChannel.WEBVPN))
            assertEquals(
                "cancelled verify must not overwrite lastReadyChannel",
                SyncChannel.ON_CAMPUS,
                engine.lastReadyChannel
            )
            assertTrue("prior ON_CAMPUS warm session must remain intact", engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            assertEquals("only the two expected menu requests may reach server", 2, menuHits.get())
        }
    }

    // ---------------- F3 (Critic A) ----------------

    @Test
    fun legacyWfwRequestWithoutExplicitOptInUsesWebVpnAndReturnsWebVpnChannel() = runBlocking {
        MiniServer { req ->
            when (req.path) {
                "/xtgl/index_initMenu.html" -> Resp(status = 200, body = menuHtml)
                else -> Resp(status = 404, body = "not found")
            }
        }.use { server ->
            fun newEngine() = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val legacyDefault = newEngine().establishOrVerifySession(SyncChannel.WFW_LEGACY, forceReverify = true)
            assertTrue("legacy WFW request must still verify via WEBVPN, got $legacyDefault", legacyDefault is SessionCheckResult.Ready)
            assertEquals(
                "without explicit opt-in WFW_LEGACY must normalize to WEBVPN",
                SyncChannel.WEBVPN,
                (legacyDefault as SessionCheckResult.Ready).channel
            )
            val experimental = newEngine().establishOrVerifySession(
                channel = SyncChannel.WFW_LEGACY,
                forceReverify = true,
                allowLegacyWfw = true
            )
            assertTrue("explicit opt-in must keep WFW path, got $experimental", experimental is SessionCheckResult.Ready)
            assertEquals(
                "explicit experimental opt-in must retain WFW_LEGACY channel",
                SyncChannel.WFW_LEGACY,
                (experimental as SessionCheckResult.Ready).channel
            )
        }
        // 0-RTT 空 cookie 路径：默认回落 WEBVPN 的 NeedsAuth，显式 opt-in 才是 WFW_LEGACY。
        val emptyEngine = GdouNativeSyncEngine(cookieStore = InMemoryGdouCookieStore())
        val fallback = emptyEngine.establishOrVerifySession(SyncChannel.WFW_LEGACY, forceReverify = true)
        assertTrue(fallback is SessionCheckResult.NeedsAuth)
        assertEquals(SyncChannel.WEBVPN, (fallback as SessionCheckResult.NeedsAuth).channel)
        assertEquals(SyncChannel.WEBVPN.authStartUrl(), fallback.resumeUrl)
        val opted = emptyEngine.establishOrVerifySession(SyncChannel.WFW_LEGACY, forceReverify = true, allowLegacyWfw = true)
        assertTrue(opted is SessionCheckResult.NeedsAuth)
        assertEquals(SyncChannel.WFW_LEGACY, (opted as SessionCheckResult.NeedsAuth).channel)
        assertEquals(SyncChannel.WFW_LEGACY.authStartUrl(), opted.resumeUrl)
    }

    @Test
    fun quickRefreshLegacyPreferredWfwFallsBackToWebVpnUnlessExperimentalOptIn() = runBlocking {
        val engine = GdouNativeSyncEngine(cookieStore = InMemoryGdouCookieStore())
        val legacyPreference = engine.quickRefreshCourses(
            context = null,
            preferredChannel = SyncChannel.WFW_LEGACY,
            savedYear = "",
            savedSem = "",
            savedTermLabel = "",
            preferLegacyWfw = false
        )
        assertTrue("legacy WFW selection without opt-in should return NeedsLogin, got $legacyPreference", legacyPreference is QuickRefreshNativeOutcome.NeedsLogin)
        assertEquals(
            "engine must normalize legacy WFW preference to WEBVPN",
            SyncChannel.WEBVPN,
            (legacyPreference as QuickRefreshNativeOutcome.NeedsLogin).channel
        )
        val experimental = engine.quickRefreshCourses(
            context = null,
            preferredChannel = SyncChannel.WEBVPN,
            savedYear = "",
            savedSem = "",
            savedTermLabel = "",
            preferLegacyWfw = true
        )
        assertTrue("explicit experimental opt-in should keep WFW NeedsLogin, got $experimental", experimental is QuickRefreshNativeOutcome.NeedsLogin)
        assertEquals(
            "preferLegacyWfw=true remains the explicit experimental opt-in",
            SyncChannel.WFW_LEGACY,
            (experimental as QuickRefreshNativeOutcome.NeedsLogin).channel
        )
    }

    private fun locateMainSource(relative: String): String {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = java.io.File(dir, "src/main/java/io/github/rex25415/haiyu/schedule/$relative")
            if (direct.isFile) return direct.readText(Charsets.UTF_8)
            val nested = java.io.File(dir, "app/src/main/java/io/github/rex25415/haiyu/schedule/$relative")
            if (nested.isFile) return nested.readText(Charsets.UTF_8)
            dir = dir.parentFile
        }
        error("无法定位 $relative (user.dir=${System.getProperty("user.dir")})")
    }
}
