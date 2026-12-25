package io.github.rex25415.haiyu.schedule.sync

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 第 13 轮 Wave 1 (`pod-backend-sync`) 行为回归测试：
 * 覆盖 B-02 / B-04 / B-07 / B-08 / B-09 / B-11 / B-13 / B-14.4 / B-15 / B-16.2 / K-06 (N5)。
 */
class Round13BackendSyncTest {

    private data class Req(val method: String, val path: String, val query: String, val body: String)
    private data class Resp(
        val status: Int,
        val body: String = "",
        val headers: List<Pair<String, String>> = emptyList(),
        val rawBytes: ByteArray? = null,
        val onBeforeStatus: (() -> Unit)? = null
    )

    private class LocalServer(private val handler: (Req) -> Resp) : AutoCloseable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val pool = Executors.newCachedThreadPool()
        private val running = AtomicBoolean(true)
        val baseUrl: String = "http://127.0.0.1:${socket.localPort}"
        val requests = CopyOnWriteArrayList<Req>()

        init {
            pool.execute {
                while (running.get()) {
                    val client = try { socket.accept() } catch (_: Exception) { break }
                    pool.execute {
                        try {
                            client.use { s ->
                                s.soTimeout = 5_000
                                val input = BufferedInputStream(s.getInputStream())
                                val reqLine = readLine(input) ?: return@use
                                val parts = reqLine.split(" ")
                                val method = parts.getOrNull(0).orEmpty()
                                val target = parts.getOrNull(1).orEmpty()
                                val path = target.substringBefore('?')
                                val query = if (target.contains('?')) target.substringAfter('?') else ""
                                var contentLength = 0
                                while (true) {
                                    val line = readLine(input) ?: break
                                    if (line.isEmpty()) break
                                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                    }
                                }
                                val body = if (contentLength > 0) {
                                    val buf = ByteArray(contentLength)
                                    var off = 0
                                    while (off < contentLength) {
                                        val n = input.read(buf, off, contentLength - off)
                                        if (n <= 0) break
                                        off += n
                                    }
                                    String(buf, 0, off, Charsets.UTF_8)
                                } else ""
                                val req = Req(method, path, query, body)
                                requests.add(req)
                                val resp = handler(req)
                                resp.onBeforeStatus?.invoke()
                                val payload = resp.rawBytes ?: resp.body.toByteArray(Charsets.UTF_8)
                                val out = s.getOutputStream()
                                val header = buildString {
                                    append("HTTP/1.1 ${resp.status} OK\r\n")
                                    append("Content-Length: ${payload.size}\r\n")
                                    append("Connection: close\r\n")
                                    resp.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                                    append("\r\n")
                                }.toByteArray(Charsets.ISO_8859_1)
                                out.write(header)
                                out.write(payload)
                                out.flush()
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        private fun readLine(input: BufferedInputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val c = input.read()
                if (c == -1) return if (sb.isEmpty()) null else sb.toString()
                if (c == '\n'.code) return sb.toString().trimEnd('\r')
                sb.append(c.toChar())
            }
        }

        override fun close() {
            running.set(false)
            try { socket.close() } catch (_: Exception) {}
            pool.shutdownNow()
        }
    }

    private suspend fun <T> countExtractions(block: suspend () -> T): Pair<T, Int> {
        val count = AtomicInteger(0)
        GdouSyncHtmlParser.htmlPartsObserver = { count.incrementAndGet() }
        return try {
            block() to count.get()
        } finally {
            GdouSyncHtmlParser.htmlPartsObserver = null
        }
    }

    private fun formParam(body: String, key: String): String =
        body.split('&')
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')
            ?.let { URLDecoder.decode(it, "UTF-8") }
            .orEmpty()

    // ---------------- B-02: 单次 HTML 提取（R2 残余） ----------------

    @Test
    fun loginTruthPolicySkipsExtractionWhenGatewayTextAbsentAndStillFiltersScript() {
        val normalLogin = "<html><head><title>WebVPN</title></head><body><form id=\"loginFromId\"></form></body></html>"
        val scriptFalsePos = "<html><body><script>var s='未在本地用户库注册';</script><p>正常页</p></body></html>"
        val realDenied = "<html><body>未在本地用户库注册，请联系管理员</body></html>"

        runBlocking {
            val (r1, c1) = countExtractions {
                LoginTruthPolicy.isWebVpnGatewayDeniedPage(SyncChannel.WEBVPN, "https://webvpn.gdou.edu.cn/login", normalLogin)
            }
            assertFalse(r1)
            assertEquals("no literal denied substring -> 0 extractions", 0, c1)

            val (r2, c2) = countExtractions {
                LoginTruthPolicy.isWebVpnGatewayDeniedPage(SyncChannel.WEBVPN, "https://webvpn.gdou.edu.cn/login", scriptFalsePos)
            }
            assertFalse("script content must not count as gateway denial", r2)
            assertEquals(1, c2)

            val (r3, c3) = countExtractions {
                LoginTruthPolicy.isWebVpnGatewayDeniedPage(SyncChannel.WEBVPN, "https://webvpn.gdou.edu.cn/login", realDenied)
            }
            assertTrue(r3)
            assertEquals(1, c3)

            val (r4, c4) = countExtractions {
                LoginTruthPolicy.isWebVpnGatewayDeniedPage(
                    SyncChannel.WEBVPN,
                    "https://webvpn.gdou.edu.cn/login",
                    realDenied,
                    visibleText = "未在本地用户库注册"
                )
            }
            assertTrue(r4)
            assertEquals("caller-supplied visibleText -> 0 extractions", 0, c4)
        }
    }

    @Test
    fun verifyOptionsAndEmptyRoomContextExtractHtmlOncePerPage() = runBlocking {
        val mode = AtomicReference("perm403")
        val evalHtml = "<html><head><title>提示</title></head><body><p>你有课程未通过，请确认后方可进行后续操作</p></body></html>"
        val permHtml = "<html><head><title>提示</title></head><body>您没有权限访问该资源</body></html>"
        val unknownHtml = "<html><head><title>维护</title></head><body><p>系统维护中</p></body></html>"

        LocalServer { req ->
            val m = mode.get()
            when {
                req.path == "/xtgl/index_initMenu.html" -> when (m) {
                    "perm403" -> Resp(403, permHtml)
                    "eval200" -> Resp(200, evalHtml)
                    else -> Resp(200, unknownHtml)
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> when (m) {
                    "perm403" -> Resp(403, permHtml)
                    else -> Resp(200, unknownHtml)
                }
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "GET" -> when (m) {
                    "perm403" -> Resp(403, permHtml)
                    "eval200" -> Resp(200, evalHtml)
                    else -> Resp(200, unknownHtml)
                }
                else -> Resp(404, "")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=S1; Path=/"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )

            // establishOrVerifySession: 403 perm / 200 eval / 200 unknown -> 各 1 次
            for ((m, expectReady) in listOf("perm403" to false, "eval200" to true, "unknown200" to false)) {
                mode.set(m)
                val (res, count) = countExtractions {
                    engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
                }
                assertEquals("verify[$m] ready", expectReady, res is SessionCheckResult.Ready)
                assertEquals("verify[$m] extractHtmlParts count", 1, count)
            }

            // fetchAcademicOptions 回退：菜单已暖缓存时仅需提取 directResp 1 次（旧版可达 6-7 次）
            mode.set("perm403")
            val (optResCachedMenu, optCountCachedMenu) = countExtractions {
                engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            }
            assertTrue("options 403 perm should fail: $optResCachedMenu", optResCachedMenu is NativeCallResult.Failure)
            assertEquals("options fallback with warm menu must extract directResp exactly once", 1, optCountCachedMenu)

            // 清缓存后再测（initMenu 403 不调用 isAuthExpiredHtml）：仍仅提取 directResp 1 次
            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            val (optResColdMenu, optCountColdMenu) = countExtractions {
                engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            }
            assertTrue("options 403 perm (cold menu) should fail: $optResColdMenu", optResColdMenu is NativeCallResult.Failure)
            assertEquals("options fallback with cold 403 menu must extract directResp once", 1, optCountColdMenu)

            mode.set("unknown200")
            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            val (optUnknownRes, optUnknownCount) = countExtractions {
                engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            }
            assertTrue("options unknown200 should fail: $optUnknownRes", optUnknownRes is NativeCallResult.Failure)
            assertEquals("options unknown200 fallback must extract directResp once + initMenu once", 2, optUnknownCount)

            // resolveEmptyRoomQueryContext: 200 eval 返回 EvalIntercept（B-09）且仅提取 1 次（B-02）
            mode.set("eval200")
            val (roomEval, roomEvalCount) = countExtractions {
                engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 5, 1, 1, 2, "", "2026", "3")
            }
            assertTrue("empty room ctx eval must return EvalIntercept: $roomEval", roomEval is NativeCallResult.EvalIntercept)
            assertEquals("empty room ctx eval extractions", 1, roomEvalCount)

            mode.set("perm403")
            val (roomPerm, roomPermCount) = countExtractions {
                engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 5, 1, 1, 2, "", "2026", "3")
            }
            assertTrue("empty room ctx 403 perm should fail: $roomPerm", roomPerm is NativeCallResult.Failure)
            assertEquals("empty room ctx 403 extractions", 1, roomPermCount)

            mode.set("unknown200")
            val (roomUnknown, roomUnknownCount) = countExtractions {
                engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 5, 1, 1, 2, "", "2026", "3")
            }
            assertTrue("empty room ctx unknown should fail: $roomUnknown", roomUnknown is NativeCallResult.Failure)
            assertEquals("empty room ctx unknown extractions", 1, roomUnknownCount)
        }
    }

    // ---------------- B-09: 无票且 CAS 换票失败直接早退 ----------------

    @Test
    fun webVpnWithoutTicketStopsEarlyWhenCasMintNeedsLoginOrFails() = runBlocking {
        val casMode = AtomicReference("loginForm")
        val menuHits = AtomicInteger(0)
        LocalServer { req ->
            when {
                req.path == "/authserver/login" -> when (casMode.get()) {
                    "loginForm" -> Resp(200, "<html><form id=\"loginFromId\"></form></html>")
                    else -> Resp(302, headers = emptyList()) // no Location -> handled? No, returns NeedsLogin.
                }
                req.path.endsWith("/xtgl/index_initMenu.html") -> {
                    menuHits.incrementAndGet()
                    Resp(302, headers = listOf("Location" to "/login"))
                }
                else -> Resp(404, "")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/authserver/login", listOf("CASTGC=TGT-FAKE; Path=/authserver"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                allowLoopbackForTest = true,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                webVpnHostOverride = server.baseUrl
            )
            val needsLoginRes = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("NeedsLogin from CAS mint must return NeedsAuth: $needsLoginRes", needsLoginRes is SessionCheckResult.NeedsAuth)
            assertEquals("must not send ticketless MENU request after CAS NeedsLogin", 0, menuHits.get())
        }

        // CAS server unreachable (closed port) -> NetworkError, zero MENU hits
        val closedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        LocalServer { req ->
            if (req.path.endsWith("/xtgl/index_initMenu.html")) menuHits.incrementAndGet()
            Resp(302, headers = listOf("Location" to "/login"))
        }.use { vpnServer ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies(
                "http://127.0.0.1:$closedPort/authserver/login",
                listOf("CASTGC=TGT-FAKE; Path=/authserver")
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                allowLoopbackForTest = true,
                casLoginBaseOverride = "http://127.0.0.1:$closedPort/authserver/login",
                webVpnHostOverride = vpnServer.baseUrl
            )
            val netErrRes = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("NetworkError from CAS mint must return NetworkError: $netErrRes", netErrRes is SessionCheckResult.NetworkError)
            assertEquals("must not send ticketless MENU request after CAS NetworkError", 0, menuHits.get())
        }
    }

    // ---------------- B-08: CancellationException 重抛、坏 gzip 与代次失效早退 ----------------

    @Test
    fun syncHttpTransportRethrowsCancellationAndHandlesCorruptGzipAndEpochAbort() = runBlocking {
        LocalServer { req ->
            when (req.path) {
                "/bad-gzip" -> Resp(
                    200,
                    headers = listOf("Content-Encoding" to "gzip"),
                    rawBytes = byteArrayOf(0x1f, 0x00, 0x01, 0x02)
                )
                else -> Resp(200, "ok", headers = listOf("Set-Cookie" to "SID=1; Path=/"))
            }
        }.use { server ->
            val guard = SyncSessionGuard()
            val reqCount = AtomicInteger(0)
            val cancellingStore = object : GdouCookieStore {
                override fun getCookieHeader(url: String): String? = throw CancellationException("cancelled")
                override fun saveResponseCookies(url: String, setCookieHeaders: List<String>) {}
                override fun clearCookieByPrefix(url: String, namePrefix: String) {}
                override fun clearAll() {}
                override fun flushAsync(minIntervalMs: Long) {}
            }
            val cancelTransport = SyncHttpTransport(
                cookieStore = cancellingStore,
                sessionGuard = guard,
                requestCounter = reqCount,
                customBaseUrlOverride = server.baseUrl,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                allowLoopbackForTest = true
            )
            try {
                cancelTransport.executeHttp("${server.baseUrl}/ok", "GET", SyncChannel.ON_CAMPUS)
                fail("executeHttp must rethrow CancellationException")
            } catch (_: CancellationException) {
                // expected
            }
            try {
                cancelTransport.mintCasServiceTicket("https://jw.gdou.edu.cn/sso/jziotlogin")
                fail("mintCasServiceTicket must rethrow CancellationException")
            } catch (_: CancellationException) {
                // expected
            }

            // Corrupt gzip must not crash/hang; returns networkError cleanly
            val normalTransport = SyncHttpTransport(
                cookieStore = InMemoryGdouCookieStore(),
                sessionGuard = guard,
                requestCounter = reqCount,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val gzipOutcome = normalTransport.executeHttp(
                "${server.baseUrl}/bad-gzip",
                "GET",
                SyncChannel.ON_CAMPUS,
                maxAttempts = 1
            )
            assertTrue("corrupt gzip should surface networkError", gzipOutcome.networkError)

            // Epoch bumped while response is arriving -> aborted cleanly
            lateinit var staleGuard: SyncSessionGuard
            staleGuard = SyncSessionGuard()
            LocalServer {
                staleGuard.withCommitLock { staleGuard.bumpEpochAndClearFlightsLocked() }
                Resp(200, "secret", headers = listOf("Set-Cookie" to "LEAK=1; Path=/"))
            }.use { raceServer ->
                val jar = InMemoryGdouCookieStore()
                val staleTransport = SyncHttpTransport(
                    cookieStore = jar,
                    sessionGuard = staleGuard,
                    requestCounter = reqCount,
                    customBaseUrlOverride = raceServer.baseUrl,
                    allowLoopbackForTest = true
                )
                val aborted = staleTransport.executeHttp(
                    "${raceServer.baseUrl}/ok",
                    "GET",
                    SyncChannel.ON_CAMPUS,
                    maxAttempts = 1
                )
                assertTrue(aborted.networkError)
                assertEquals(null, jar.getCookieHeader("${raceServer.baseUrl}/"))
            }
        }
    }

    // ---------------- B-07: shouldRetryHttp 纯函数 ----------------

    @Test
    fun shouldRetryHttpFailsFastOnTcpConnectTimeoutForEveryChannel() {
        val connectTimeout = HttpOutcome(0, "https://example.test", "", "", networkError = true, tcpConnectTimedOut = true)
        val readTimeout = HttpOutcome(0, "https://example.test", "", "", networkError = true, tcpConnectTimedOut = false)
        val nonRetriable = HttpOutcome(0, "https://example.test", "", "", networkError = true, nonRetriableNetwork = true)
        val badGateway = HttpOutcome(502, "https://example.test", "", "")
        val serverErr = HttpOutcome(500, "https://example.test", "", "")
        val notFound = HttpOutcome(404, "https://example.test", "", "")

        for (ch in SyncChannel.entries) {
            assertFalse("$ch tcpConnectTimedOut must not retry", shouldRetryHttp(ch, 0, 3, connectTimeout))
            assertTrue("$ch readTimeout should retry", shouldRetryHttp(ch, 0, 3, readTimeout))
            assertFalse("$ch readTimeout stops at cap", shouldRetryHttp(ch, 2, 3, readTimeout))
            assertFalse("$ch nonRetriable must not retry", shouldRetryHttp(ch, 0, 3, nonRetriable))
            assertTrue("$ch 502 should retry", shouldRetryHttp(ch, 0, 3, badGateway))
            assertFalse("$ch 500 normal URL must not retry", shouldRetryHttp(ch, 0, 3, serverErr, "https://jw.gdou.edu.cn/x"))
            assertTrue("$ch 500 jziotlogin should retry", shouldRetryHttp(ch, 0, 3, serverErr, "https://jw.gdou.edu.cn/sso/jziotlogin"))
            assertFalse("$ch 404 must not retry", shouldRetryHttp(ch, 0, 3, notFound))
        }
    }

    // ---------------- B-15: kbResp 评教/过期跳过预热重试 + 空教室缓存淘汰 + 考试回退暖缓存 ----------------

    @Test
    fun kbEvalOrAuthExpiredSkipsWarmupRetryAndUsesSingleRequest() = runBlocking {
        val kbBody = AtomicReference("<html><title>提示</title><body><p>请完成教学评价后查询</p></body></html>")
        LocalServer {
            Resp(200, kbBody.get())
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            server.requests.clear()
            val evalRes = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(evalRes is NativeCallResult.EvalIntercept)
            assertEquals("eval kbResp must not hit TERM_OPTIONS/menu/retry", 1, server.requests.count { it.path.contains("xskbcx_cxXsgrkb") })
            assertEquals("eval kbResp must not hit TERM_OPTIONS", 0, server.requests.count { it.path.contains("XskbcxIndex") })
            assertEquals("eval kbResp must not hit initMenu", 0, server.requests.count { it.path.contains("initMenu") })

            kbBody.set("<html><title>统一身份认证</title><body><form id=\"loginFromId\"></form></body></html>")
            server.requests.clear()
            val authRes = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(authRes is NativeCallResult.AuthExpired)
            assertEquals(1, server.requests.count { it.path.contains("xskbcx_cxXsgrkb") })
            assertEquals(0, server.requests.count { it.path.contains("XskbcxIndex") })
            assertEquals(0, server.requests.count { it.path.contains("initMenu") })
        }
    }

    @Test
    fun emptyRoomCacheEvictsExpiredFirstThenOldestSingleEntry() {
        val now = 1_000_000L
        val dummy = emptyMap<String, EmptyClassroomItem>()
        val cache = LinkedHashMap<String, Pair<Long, Map<String, EmptyClassroomItem>>>()
        // 2 expired + 14 fresh = 16
        cache["exp-1"] = (now - EMPTY_ROOM_QUERY_TTL_MS - 10L) to dummy
        cache["exp-2"] = (now - EMPTY_ROOM_QUERY_TTL_MS - 1L) to dummy
        for (i in 1..14) {
            cache["fresh-$i"] = (now - (15 - i) * 1_000L) to dummy
        }
        GdouNativeSyncEngine.evictEmptyRoomQueryCacheIfNeeded(cache, "new-key", now)
        assertEquals("only expired entries should be evicted", 14, cache.size)
        assertFalse(cache.containsKey("exp-1"))
        assertFalse(cache.containsKey("exp-2"))
        assertTrue(cache.containsKey("fresh-1"))

        // Refill to 16 fresh entries -> evict only oldest single entry
        cache["fresh-15"] = (now - 500L) to dummy
        cache["fresh-16"] = (now - 100L) to dummy
        GdouNativeSyncEngine.evictEmptyRoomQueryCacheIfNeeded(cache, "new-key-2", now)
        assertEquals("only oldest single fresh entry should be evicted", 15, cache.size)
        assertFalse(cache.containsKey("fresh-1"))
        assertTrue(cache.containsKey("fresh-2"))
        assertTrue(cache.containsKey("fresh-16"))
    }

    @Test
    fun examYearFallbackWritesWorkingEndpointToWarmStore() = runBlocking {
        val savedExamEp = AtomicReference<String?>(null)
        val warmStore = object : SyncWarmEndpointStore {
            override fun gradeEndpoint(channel: SyncChannel): String? = null
            override fun examEndpoint(channel: SyncChannel): String? = savedExamEp.get()
            override fun saveGradeEndpoint(channel: SyncChannel, endpoint: String) {}
            override fun saveExamEndpoint(channel: SyncChannel, endpoint: String) { savedExamEp.set(endpoint) }
            override fun removeGradeEndpoint(channel: SyncChannel) {}
            override fun removeExamEndpoint(channel: SyncChannel) { savedExamEp.set(null) }
            override fun clear(channel: SyncChannel?) { savedExamEp.set(null) }
        }
        LocalServer { req ->
            when {
                req.path.startsWith("/kwgl/kscx_cxXsksxxIndex.html") && req.method == "POST" -> {
                    val xqm = formParam(req.body, "xqm")
                    if (xqm.isEmpty()) {
                        Resp(200, """{"items":[{"kcmc":"大学物理","kssj":"2026-12-28(09:00-11:00)","cdmc":"钟海楼0201","zwh":"1"}],"totalPage":1,"totalResult":1}""")
                    } else {
                        Resp(200, """{"items":[],"totalPage":1,"totalResult":0}""")
                    }
                }
                req.path.startsWith("/kwgl/kscx_cxXsksxxIndex.html") -> Resp(200, "<div id=\"xnm\"></div>")
                req.path == "/xtgl/index_initMenu.html" -> Resp(200, "<div id=\"cdNav\"></div>")
                else -> Resp(404, "")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = warmStore
            )
            val res = engine.syncModules(SyncChannel.ON_CAMPUS, "exams", "2026", "3", "2026-2027 第一学期")
            val examsOk = res.examsResult as? NativeCallResult.Success
            assertEquals(1, examsOk?.data?.size)
            assertEquals(GdouSyncEndpoints.EXAM_PRIMARY, savedExamEp.get())
        }
    }

    // ---------------- B-14.4: 周次上限 30 ----------------

    @Test
    fun emptyRoomAndRoomDayScheduleAllowWeeks26To30AndClampAbove30() = runBlocking {
        val observedZcd = CopyOnWriteArrayList<String>()
        LocalServer { req ->
            when {
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "GET" -> Resp(
                    200,
                    """<select id="xnm"><option value="2026" selected>2026-2027</option></select>
                       <select id="xqm"><option value="3" selected>1</option></select>
                       <select id="xqh_id"><option value="1" selected>湖光校区</option></select>"""
                )
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "POST" -> {
                    observedZcd.add(formParam(req.body, "zcd"))
                    Resp(200, """{"items":[],"totalPage":1,"totalResult":0}""")
                }
                else -> Resp(404, "")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 28, 1, 1, 2, "", "2026", "3")
            engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 35, 1, 1, 2, "", "2026", "3")
            engine.inspectRoomDaySchedule(SyncChannel.ON_CAMPUS, "湖光", 29, 1, "钟海楼", "钟海楼0201", "2026", "3")

            assertEquals((1L shl 27).toString(), observedZcd[0])
            assertEquals((1L shl 29).toString(), observedZcd[1])
            assertEquals((1L shl 28).toString(), observedZcd[2])
        }
    }

    // ---------------- B-11 & B-13 ----------------

    @Test
    fun sanitizeUrlForLogStripsTicketValuesAndMergeCoursesPrecomputesWeeksKey() {
        val leaked = "https://authserver.gdou.edu.cn/sso/callback?ticket=ST-SECRET-123&service=https%3A%2F%2Fjw.gdou.edu.cn"
        val clean = sanitizeUrlForLog(leaked)
        assertFalse(clean.contains("ST-SECRET-123"))
        assertTrue(clean.contains("ticket"))

        val merged = GdouSyncCourseParsing.mergeAndDistinctCourses(
            listOf(
                CourseItem("1", "高数", "张", "A101", 1, 1, 2, listOf(4, 2, 2)),
                CourseItem("2", "高数", "张", "A101", 1, 3, 4, listOf(2, 4)),
                CourseItem("3", "高数", "张", "A101", 1, 1, 2, listOf(1, 3))
            )
        )
        assertEquals(2, merged.size)
        assertEquals(listOf(1, 3), merged[0].weeks)
        assertEquals(1 to 2, merged[0].startSection to merged[0].endSection)
        assertEquals(listOf(2, 4), merged[1].weeks)
        assertEquals(1 to 4, merged[1].startSection to merged[1].endSection)
    }

    // ---------------- K-06 (N5): CookieStore clearAllAndAwait ----------------

    @Test
    fun awaitClearCookiesWaitsTimesOutAndRethrowsCancellation() = runBlocking {
        // 1. Waits for async callback
        var capturedDone: (() -> Unit)? = null
        val waiter = async {
            awaitClearCookies(timeoutMs = 1_500L) { onDone -> capturedDone = onDone }
        }
        delay(20)
        assertFalse("must still wait before callback", waiter.isCompleted)
        capturedDone?.invoke()
        assertTrue(waiter.await())

        // 2. Timeout returns false
        val timedOut = awaitClearCookies(timeoutMs = 40L) { /* never invoke */ }
        assertFalse(timedOut)

        // 3. Cancellation rethrown
        val cancelled = AtomicBoolean(false)
        val job = launch {
            try {
                awaitClearCookies(timeoutMs = 5_000L) { /* hang */ }
            } catch (e: CancellationException) {
                cancelled.set(true)
                throw e
            }
        }
        delay(20)
        job.cancelAndJoin()
        assertTrue("CancellationException must propagate", cancelled.get())

        // 4. Default interface delegation
        var cleared = false
        val fakeStore = object : GdouCookieStore {
            override fun getCookieHeader(url: String): String? = null
            override fun saveResponseCookies(url: String, setCookieHeaders: List<String>) {}
            override fun clearCookieByPrefix(url: String, namePrefix: String) {}
            override fun clearAll() { cleared = true }
            override fun flushAsync(minIntervalMs: Long) {}
        }
        fakeStore.clearAllAndAwait()
        assertTrue(cleared)
    }

    // ---------------- B-04 + B-16.2: AppUpdateManager 逐跳白名单 + 1MiB 上限 ----------------

    @Test
    fun updateRedirectAllowlistAndReadTextCapEnforced() {
        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://api.github.com/repos/a/b/releases/latest", AppUpdateManager::isAllowedApiHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("http://api.github.com/repos/a/b", AppUpdateManager::isAllowedApiHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("https://github.com/a/b", AppUpdateManager::isAllowedApiHost))

        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://rex25415.github.io/gdou-haiyu-schedule/latest.json", AppUpdateManager::isAllowedManifestHost))
        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://raw.githubusercontent.com/rex25415/gdou-haiyu-schedule/main/docs/latest.json", AppUpdateManager::isAllowedManifestHost))
        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://gh-proxy.com/https://raw.githubusercontent.com/x", AppUpdateManager::isAllowedManifestHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("https://evil.example/latest.json", AppUpdateManager::isAllowedManifestHost))

        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://github.com/rex25415/gdou-haiyu-schedule/releases/download/v1/a.apk", AppUpdateManager::isAllowedApkDownloadHost))
        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://objects.githubusercontent.com/github-production-release-asset-1?sig=abc", AppUpdateManager::isAllowedApkDownloadHost))
        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://release-assets.githubusercontent.com/asset?sp=r", AppUpdateManager::isAllowedApkDownloadHost))
        assertTrue(AppUpdateManager.isAllowedUpdateUrl("https://ghfast.top/https://github.com/x", AppUpdateManager::isAllowedApkDownloadHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("http://github.com/x", AppUpdateManager::isAllowedApkDownloadHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("https://github.com.evil.example/x", AppUpdateManager::isAllowedApkDownloadHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("https://evilgithubusercontent.com/x", AppUpdateManager::isAllowedApkDownloadHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("https://user:pass@github.com/x", AppUpdateManager::isAllowedApkDownloadHost))
        assertFalse(AppUpdateManager.isAllowedUpdateUrl("https://github.com:8443/x", AppUpdateManager::isAllowedApkDownloadHost))

        // openFollowingRedirects enforces allowlist on each hop
        val targetHit = AtomicBoolean(false)
        LocalServer { req ->
            when (req.path) {
                "/ok-hop" -> Resp(302, headers = listOf("Location" to "/final"))
                "/final" -> Resp(200, "reached")
                "/bad-hop" -> Resp(302, headers = listOf("Location" to "/evil"))
                "/evil" -> {
                    targetHit.set(true)
                    Resp(200, "should-not-hit")
                }
                else -> Resp(404, "")
            }
        }.use { server ->
            val okConn = AppUpdateManager.openFollowingRedirects(
                initialUrl = "${server.baseUrl}/ok-hop",
                allowedUrlPredicate = { it.startsWith("${server.baseUrl}/ok-hop") || it.startsWith("${server.baseUrl}/final") }
            )
            try {
                assertEquals(200, okConn.responseCode)
                assertEquals("reached", AppUpdateManager.readTextCapped(okConn.inputStream, 1024))
            } finally {
                okConn.disconnect()
            }

            try {
                AppUpdateManager.openFollowingRedirects(
                    initialUrl = "${server.baseUrl}/bad-hop",
                    allowedUrlPredicate = { it.startsWith("${server.baseUrl}/bad-hop") }
                )
                fail("disallowed redirect hop must throw SecurityException")
            } catch (_: SecurityException) {
                assertFalse("disallowed redirect target must never be requested", targetHit.get())
            }
        }

        // readTextCapped exact limit passes, +1 byte throws IOException
        val exact = ByteArray(1024) { 'a'.code.toByte() }
        assertEquals(1024, AppUpdateManager.readTextCapped(ByteArrayInputStream(exact), 1024).length)
        val over = ByteArray(1025) { 'a'.code.toByte() }
        try {
            AppUpdateManager.readTextCapped(ByteArrayInputStream(over), 1024)
            fail("readTextCapped must throw on oversized payload")
        } catch (_: IOException) {
            // expected
        }
    }

    // ---------------- CA-02 / CA-03 / CA-08 Wave 3 Critic 返修 ----------------

    @Test
    fun clearAllCookiesAndCacheAndAwaitBumpsEpochOnceAndCallsSingleAwaitClear() = runBlocking {
        val clearAllCalls = AtomicInteger(0)
        val clearAwaitCalls = AtomicInteger(0)
        val delegate = InMemoryGdouCookieStore()
        delegate.saveResponseCookies("https://jw.gdou.edu.cn/", listOf("JSESSIONID=OLD; Path=/"))
        val trackingStore = object : GdouCookieStore by delegate {
            override fun clearAll() {
                clearAllCalls.incrementAndGet()
                delegate.clearAll()
            }

            override suspend fun clearAllAndAwait(timeoutMs: Long) {
                clearAwaitCalls.incrementAndGet()
                delay(15)
                delegate.clearAll()
            }
        }
        val engine = GdouNativeSyncEngine(
            cookieStore = trackingStore,
            allowLoopbackForTest = true
        )
        val beforeEpoch = engine.currentSessionEpoch()
        engine.clearAllCookiesAndCacheAndAwait(timeoutMs = 500L)

        assertEquals("epoch must bump strictly once", beforeEpoch + 1L, engine.currentSessionEpoch())
        assertEquals("must not call sync clearAll() separately", 0, clearAllCalls.get())
        assertEquals("must call clearAllAndAwait() strictly once", 1, clearAwaitCalls.get())
        assertEquals(null, delegate.getCookieHeader("https://jw.gdou.edu.cn/"))
    }

    @Test
    fun mintCasServiceTicketDistinguishesTransientFailuresFromNeedsLogin() = runBlocking {
        val currentResp = AtomicReference(Resp(503, "unavailable"))
        LocalServer { currentResp.get() }.use { server ->
            val transport = SyncHttpTransport(
                cookieStore = InMemoryGdouCookieStore(),
                sessionGuard = SyncSessionGuard(),
                requestCounter = AtomicInteger(0),
                customBaseUrlOverride = server.baseUrl,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                allowLoopbackForTest = true
            )
            val svc = "https://webvpn.gdou.edu.cn/login?cas_login=true"

            for (resp in listOf(
                Resp(429, "rate limited"),
                Resp(502, "bad gateway"),
                Resp(503, "service unavailable"),
                Resp(504, "gateway timeout"),
                Resp(302, headers = emptyList()),
                Resp(302, headers = listOf("Location" to "${server.baseUrl}/error")),
                Resp(200, "<html><body>系统维护中</body></html>")
            )) {
                currentResp.set(resp)
                val out = transport.mintCasServiceTicket(svc)
                assertTrue("status=${resp.status} must be NetworkError, got $out", out is CasTicketMintResult.NetworkError)
            }

            for (resp in listOf(
                Resp(401, "unauthorized"),
                Resp(302, headers = listOf("Location" to "${server.baseUrl}/authserver/login?service=x")),
                Resp(302, headers = listOf("Location" to "${server.baseUrl}/cas/login?service=x")),
                Resp(200, "<html><form id=\"loginFromId\"></form></html>"),
                Resp(200, "<html><title>统一身份认证</title><body><p>请先登录</p></body></html>")
            )) {
                currentResp.set(resp)
                val out = transport.mintCasServiceTicket(svc)
                assertTrue("status=${resp.status} must be NeedsLogin, got $out", out is CasTicketMintResult.NeedsLogin)
            }
        }
    }

    @Test
    fun githubUserContentHostRejectsEmptyOrInvalidDnsLabels() {
        assertTrue(AppUpdateManager.isAllowedGitHubUserContentHost("objects.githubusercontent.com"))
        assertTrue(AppUpdateManager.isAllowedGitHubUserContentHost("release-assets.githubusercontent.com"))
        assertTrue(AppUpdateManager.isAllowedGitHubUserContentHost("raw.githubusercontent.com"))
        assertTrue(AppUpdateManager.isAllowedGitHubUserContentHost("a.b.githubusercontent.com"))
        assertFalse(AppUpdateManager.isAllowedGitHubUserContentHost("..githubusercontent.com"))
        assertFalse(AppUpdateManager.isAllowedGitHubUserContentHost(".githubusercontent.com"))
        assertFalse(AppUpdateManager.isAllowedGitHubUserContentHost(".raw.githubusercontent.com"))
        assertFalse(AppUpdateManager.isAllowedGitHubUserContentHost("a..b.githubusercontent.com"))
        assertFalse(AppUpdateManager.isAllowedGitHubUserContentHost("-bad.githubusercontent.com"))
        assertFalse(AppUpdateManager.isAllowedGitHubUserContentHost("bad-.githubusercontent.com"))
    }
}
