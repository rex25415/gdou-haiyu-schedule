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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
                    val res = engine.establishOrVerifySession(channel, forceReverify = true)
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
