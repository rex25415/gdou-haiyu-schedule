package io.github.rex25415.haiyu.schedule.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * v3.9.2 同步引擎缺陷修复回归（WP4 / task-27）：
 * - SYNC-01 epoch 提交门控（BlockingCookieStore 确定性复现退出/写入竞态）
 * - SYNC-02 登出清 singleFlight，重登后不复用旧 flight
 * - SYNC-03 verify 对评教/维护/空壳 200 fail-closed，保留含 cdNav 的空菜单 Ready
 * - SYNC-04 isFresh 负年龄/边界
 * - SYNC-05 分页缺 totalResult / totalPage>cap / 矛盾 totalResult fail-closed
 * - SYNC-06 options 未知 200 页不返回 fallback Success
 * - SYNC-07 空教室上下文缺字段不用旧 fallback 查询
 * - SYNC-08 重定向 hop cookie 的 Max-Age 删除
 * - SYNC-09 InMemory cookie store 的 Domain 删除 / Expires / Secure
 * - SYNC-11 海科楼一归阳江
 */
class GdouSyncHardeningTest {

    private data class MiniReq(
        val method: String,
        val pathWithQuery: String,
        val headers: Map<String, String>,
        val body: String
    ) {
        val path: String get() = pathWithQuery.substringBefore("?")
        val query: String get() = pathWithQuery.substringAfter("?", "")
    }

    private data class MiniResp(
        val status: Int,
        val body: String = "",
        val headers: List<Pair<String, String>> = emptyList()
    )

    private class MiniHttpServer(
        private val handler: (MiniReq) -> MiniResp
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val pool = Executors.newCachedThreadPool()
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
                            val firstParts = lines[0].split(" ")
                            if (firstParts.size < 2) return@use
                            val method = firstParts[0].trim()
                            val pathWithQuery = firstParts[1].trim()
                            val headers = LinkedHashMap<String, String>()
                            for (i in 1 until lines.size) {
                                val idx = lines[i].indexOf(':')
                                if (idx > 0) {
                                    val k = lines[i].substring(0, idx).trim().lowercase(Locale.US)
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
                            val resp = handler(
                                MiniReq(method, pathWithQuery, headers, bodyBytes.toString(Charsets.UTF_8))
                            )
                            val payload = resp.body.toByteArray(Charsets.UTF_8)
                            val statusText = when (resp.status) {
                                200 -> "OK"
                                302 -> "Found"
                                404 -> "Not Found"
                                else -> "Status"
                            }
                            val sb = StringBuilder()
                            sb.append("HTTP/1.1 ${resp.status} $statusText\r\n")
                            for ((k, v) in resp.headers) sb.append("$k: $v\r\n")
                            sb.append("Content-Length: ${payload.size}\r\n")
                            sb.append("Connection: close\r\n\r\n")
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

    private fun newEngine(
        server: MiniHttpServer,
        cookieStore: GdouCookieStore = InMemoryGdouCookieStore()
    ): GdouNativeSyncEngine = GdouNativeSyncEngine(
        cookieStore = cookieStore,
        customBaseUrlOverride = server.baseUrl,
        allowLoopbackForTest = true
    )

    private fun newTransport(server: MiniHttpServer): SyncHttpTransport = SyncHttpTransport(
        cookieStore = InMemoryGdouCookieStore(),
        sessionGuard = SyncSessionGuard(),
        requestCounter = AtomicInteger(0),
        customBaseUrlOverride = server.baseUrl,
        allowLoopbackForTest = true
    )

    // ---------------- SYNC-04 ----------------

    @Test
    fun sessionGuardCommitIfEpochRejectsWritesAfterLogout() {
        val guard = SyncSessionGuard()
        val before = guard.currentEpoch()
        var writes = 0
        assertTrue("same-epoch commit must be allowed", guard.commitIfEpoch(before) { writes++ })
        guard.withCommitLock { guard.bumpEpochAndClearFlightsLocked() }
        assertFalse("old-epoch cache/cookie commit must be rejected", guard.commitIfEpoch(before) { writes++ })
        assertEquals(1, writes)
        assertFalse(guard.isCurrent(before))
        assertTrue(guard.isCurrent(guard.currentEpoch()))
    }

    @Test
    fun isFreshRejectsClockRollbackAndHonorsTtlBoundaries() {
        val savedAt = 1_000_000L
        val ttl = 90_000L
        assertFalse("timestamp in the future must not be fresh", isFresh(savedAt, ttl, savedAt - 1L))
        assertFalse("timestamp 1ms in the future must not be fresh", isFresh(savedAt + 1L, ttl, savedAt))
        assertTrue("age=0 must be fresh", isFresh(savedAt, ttl, savedAt))
        assertTrue("age=ttl-1 must be fresh", isFresh(savedAt, ttl, savedAt + ttl - 1L))
        assertFalse("age=ttl must be stale", isFresh(savedAt, ttl, savedAt + ttl))
        assertFalse("age>ttl must be stale", isFresh(savedAt, ttl, savedAt + ttl + 1L))
    }

    // ---------------- SYNC-09 ----------------

    @Test
    fun inMemoryCookieStoreDeletesDomainCookiesAndHonorsExpiresAndSecure() {
        val store = InMemoryGdouCookieStore()
        val loginUrl = "https://authserver.gdou.edu.cn/authserver/login"
        store.saveResponseCookies(
            loginUrl,
            listOf("CASTGC=T; Domain=.gdou.edu.cn; Path=/authserver; HttpOnly")
        )
        val before = store.getCookieHeader(loginUrl).orEmpty()
        assertTrue("domain cookie should be visible on matching subdomain: $before", before.contains("CASTGC=T"))

        // 常见删除：不带 Domain 的 Max-Age=0 也要清掉同 name/path 且 domain-match 的旧条目。
        store.saveResponseCookies(loginUrl, listOf("CASTGC=; Max-Age=0; Path=/authserver"))
        assertNull(
            "deleting a Domain cookie without repeating Domain must remove it",
            store.getCookieHeader(loginUrl)
        )

        store.saveResponseCookies(loginUrl, listOf("EXP=1; Path=/"))
        store.saveResponseCookies(
            loginUrl,
            listOf("EXP=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
        )
        assertFalse(
            "Expires-in-the-past deletion must remove the cookie",
            store.getCookieHeader(loginUrl).orEmpty().contains("EXP=")
        )

        val jw = "https://jw.gdou.edu.cn/"
        store.saveResponseCookies(jw, listOf("SEC=1; Path=/; Secure"))
        assertNull("Secure cookie must not be sent over plain http", store.getCookieHeader("http://jw.gdou.edu.cn/"))
        assertTrue(store.getCookieHeader(jw).orEmpty().contains("SEC=1"))
    }

    // ---------------- SYNC-08 ----------------

    @Test
    fun redirectHopCookieMaxAgeDeletionIsNotSentAsEmptySessionCookie() = runBlocking {
        val seenAtC = AtomicReference("__unset__")
        MiniHttpServer { req ->
            when (req.path) {
                "/a" -> MiniResp(
                    302,
                    headers = listOf(
                        "Set-Cookie" to "JSESSIONID=OLD; Path=/",
                        "Location" to "/b"
                    )
                )
                "/b" -> MiniResp(
                    302,
                    headers = listOf(
                        "Set-Cookie" to "JSESSIONID=; Max-Age=0; Path=/",
                        "Location" to "/c"
                    )
                )
                "/c" -> {
                    seenAtC.set(req.headers["cookie"].orEmpty())
                    MiniResp(200, body = "ok")
                }
                else -> MiniResp(404)
            }
        }.use { server ->
            val transport = newTransport(server)
            val out = transport.executeHttp(
                urlStr = "${server.baseUrl}/a",
                method = "GET",
                channel = SyncChannel.ON_CAMPUS,
                timeoutMs = 3_000
            )
            assertEquals(200, out.statusCode)
            assertTrue("final hop should have been reached", seenAtC.get() != "__unset__")
            assertFalse(
                "expired hop cookie must not be forwarded as an empty value, got: ${seenAtC.get()}",
                seenAtC.get().contains("JSESSIONID=", ignoreCase = true)
            )
        }
    }

    // ---------------- SYNC-05 ----------------

    @Test
    fun paginationWithoutTotalResultFetchesAllPagesAndDoesNotStopAfterSecondPage() = runBlocking {
        val requested = ConcurrentHashMap.newKeySet<Int>()
        MiniHttpServer { req ->
            val page = Regex("page=(\\d+)").find(req.body)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            requested.add(page)
            MiniResp(
                200,
                headers = listOf("Content-Type" to "application/json"),
                body = """{"items":[{"p":$page}],"totalPage":3}"""
            )
        }.use { server ->
            val res = newTransport(server).fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertTrue("all 3 pages should be fetched when totalResult is absent: $res", res.ok)
            assertEquals(3, res.items.size)
            assertEquals(setOf(1, 2, 3), requested)
            assertFalse("totalResult absent must be reported as hasTotalResult=false", res.hasTotalResult)
        }
    }

    @Test
    fun paginationWithoutTotalResultFailsClosedWhenLaterPageFails() = runBlocking {
        MiniHttpServer { req ->
            val page = Regex("page=(\\d+)").find(req.body)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            if (page >= 3) {
                MiniResp(500, body = "server error")
            } else {
                MiniResp(
                    200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"items":[{"p":$page}],"totalPage":3}"""
                )
            }
        }.use { server ->
            val res = newTransport(server).fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertFalse("missing totalResult + failed page 3 must not return half data: $res", res.ok)
            assertTrue("failure message should mention 分页数据: ${res.htmlHint}", res.htmlHint.contains("分页数据"))
        }
    }

    @Test
    fun paginationFailsClosedWhenTotalPageExceedsCapOrTotalResultIsContradictory() = runBlocking {
        val bodyRef = AtomicReference("")
        val requests = AtomicInteger(0)
        MiniHttpServer { req ->
            requests.incrementAndGet()
            val page = Regex("page=(\\d+)").find(req.body)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            MiniResp(
                200,
                headers = listOf("Content-Type" to "application/json"),
                body = when (bodyRef.get()) {
                    "CAP" -> """{"items":[{"p":$page}],"totalPage":11,"totalResult":10}"""
                    "CONTRADICTION" -> """{"items":[{"a":1},{"a":2},{"a":3}],"totalPage":1,"totalResult":2}"""
                    else -> """{"items":[{"a":1}],"totalPage":1,"totalResult":1}"""
                }
            )
        }.use { server ->
            val transport = newTransport(server)

            bodyRef.set("CAP")
            val capRes = transport.fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertFalse("totalPage > cap must fail closed: $capRes", capRes.ok)
            assertTrue(capRes.htmlHint.contains("分页数据"))
            assertEquals("totalPage>cap should fail before fetching page 2", 1, requests.get())

            bodyRef.set("CONTRADICTION")
            val badRes = transport.fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertFalse("totalResult < returned items must fail closed: $badRes", badRes.ok)
            assertTrue(badRes.htmlHint.contains("分页数据"))

            bodyRef.set("NORMAL")
            val okRes = transport.fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertTrue("normal single page with matching totalResult must stay ok", okRes.ok)
            assertEquals(1, okRes.items.size)
        }
    }

    @Test
    fun paginationFailsClosedWhenBothMetadataFieldsAreMissingButBareArrayStillSucceeds() = runBlocking {
        val bodyRef = AtomicReference("""{"items":[{"a":1}]}""")
        MiniHttpServer { _ ->
            MiniResp(200, headers = listOf("Content-Type" to "application/json"), body = bodyRef.get())
        }.use { server ->
            val transport = newTransport(server)
            val missing = transport.fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertFalse("non-empty items without totalPage/totalResult cannot prove completeness: $missing", missing.ok)
            assertTrue("failure message should mention 分页数据: ${missing.htmlHint}", missing.htmlHint.contains("分页数据"))

            bodyRef.set("""[{"a":1},{"a":2}]""")
            val arrayRes = transport.fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertTrue("bare JSON array remains a complete list: $arrayRes", arrayRes.ok)
            assertEquals(2, arrayRes.items.size)

            bodyRef.set("""{"items":[]}""")
            val emptyRes = transport.fetchPaginatedJwItems(
                channel = SyncChannel.ON_CAMPUS,
                ep = "/cjcx/paging.html",
                buildFormForPage = { "page=$it" },
                maxPages = 10,
                fallbackHint = "hint"
            )
            assertTrue("empty items without metadata remains ok: $emptyRes", emptyRes.ok)
            assertTrue(emptyRes.items.isEmpty())
        }
    }

    // ---------------- SYNC-03 / SYNC-04 (engine warm) ----------------

    @Test
    fun verifyRejectsUnknown200PagesWithoutMarkingWarmButKeepsCdNavReadyContract() = runBlocking {
        val body = AtomicReference("""<html><body><div id='cdNav'></div></body></html>""")
        MiniHttpServer { _ -> MiniResp(200, body = body.get()) }.use { server ->
            val engine = newEngine(server)
            val ready = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
            assertTrue("menu page with cdNav must remain Ready: $ready", ready is SessionCheckResult.Ready)
            assertTrue(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            assertFalse(
                "clock rollback must not make the session warm",
                engine.isSessionWarm(SyncChannel.ON_CAMPUS, nowMs = 1L)
            )

            // 真机实测：`index_initMenu.html` 会返回正方「教学管理信息服务平台」的评教/通知确认页（无 cdNav 菜单），
            // 但会话有效且其它端点仍可同步；按旧行为视为降级 Ready，而不是把已登录用户误报为未连通。
            body.set("<html><body><p>你有课程未通过，请点击查看详情并确认后方可进行后续操作</p></body></html>")
            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            val evalGate = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
            assertTrue("known eval/notice gate page should remain Ready (real-device evidence): $evalGate", evalGate is SessionCheckResult.Ready)
            assertTrue("known eval gate page proves the session is live", engine.isSessionWarm(SyncChannel.ON_CAMPUS))

            val badPages = listOf(
                "<html><body>系统维护中</body></html>",
                "{}"
            )
            for (bad in badPages) {
                body.set(bad)
                engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
                val res = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
                assertFalse("unknown 200 page must not be Ready: $bad -> $res", res is SessionCheckResult.Ready)
                assertFalse("unknown 200 page must not mark warm: $bad", engine.isSessionWarm(SyncChannel.ON_CAMPUS))
                assertNull("unknown 200 page must not cache menu: $bad", engine.getCachedMenuEndpoints(SyncChannel.ON_CAMPUS))
            }
        }
    }

    // ---------------- SYNC-02 ----------------

    @Test
    fun logoutClearsInFlightSingleFlightSoReloginVerifyStartsFreshRequest() = runBlocking {
        val hits = AtomicInteger(0)
        val firstEntered = CountDownLatch(1)
        val secondEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        MiniHttpServer { req ->
            if (req.path == "/xtgl/index_initMenu.html") {
                val n = hits.incrementAndGet()
                if (n == 1) {
                    firstEntered.countDown()
                    releaseFirst.await(3, TimeUnit.SECONDS)
                } else if (n == 2) {
                    secondEntered.countDown()
                }
                MiniResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
            } else {
                MiniResp(404)
            }
        }.use { server ->
            val engine = newEngine(server)
            val first = async(Dispatchers.Default) {
                engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = false)
            }
            assertTrue("first verify should hit the server", firstEntered.await(5, TimeUnit.SECONDS))
            engine.clearAllCookiesAndCache()
            val second = async(Dispatchers.Default) {
                engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = false)
            }
            // 有 latch 证明“重登后的第二次校验已真正发出新请求”，不再靠固定 sleep 猜调度时序。
            assertTrue(
                "new verify must start its own network request instead of joining the old-epoch flight",
                secondEntered.await(5, TimeUnit.SECONDS)
            )
            releaseFirst.countDown()
            val (r1, r2) = withTimeout(5_000) { first.await() to second.await() }
            assertFalse("old in-flight verify must be aborted after logout: $r1", r1 is SessionCheckResult.Ready)
            assertTrue("relogin verify must start a fresh flight and succeed: $r2", r2 is SessionCheckResult.Ready)
            assertEquals("relogin verify must not join the old-epoch flight", 2, hits.get())
        }
    }

    // ---------------- SYNC-01 ----------------

    @Test
    fun logoutDuringInFlightCookieCommitLeavesNoStaleCookieAndNoWarmFlag() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val logoutEntered = CountDownLatch(1)
        val logoutClearStarted = CountDownLatch(1)
        val delegate = InMemoryGdouCookieStore()
        val blocking = object : GdouCookieStore by delegate {
            override fun saveResponseCookies(url: String, setCookieHeaders: List<String>) {
                if (setCookieHeaders.any { it.contains("STALE=1") }) {
                    entered.countDown()
                    release.await(3, TimeUnit.SECONDS)
                }
                delegate.saveResponseCookies(url, setCookieHeaders)
            }

            override fun clearAll() {
                logoutClearStarted.countDown()
                delegate.clearAll()
            }
        }
        MiniHttpServer { _ ->
            MiniResp(
                200,
                body = "<html><body><div id='cdNav'></div></body></html>",
                headers = listOf("Set-Cookie" to "STALE=1; Path=/")
            )
        }.use { server ->
            val engine = newEngine(server, blocking)
            val verify = async(Dispatchers.Default) {
                engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
            }
            assertTrue("response commit should enter saveResponseCookies", entered.await(5, TimeUnit.SECONDS))
            val logout = async(Dispatchers.Default) {
                logoutEntered.countDown()
                engine.clearAllCookiesAndCache()
            }
            assertTrue("logout coroutine should start", logoutEntered.await(5, TimeUnit.SECONDS))
            // 退出必须先拿到同一把提交锁，因此在在途 Cookie 提交被释放前不可能进入 clearAll；
            // 旧的无锁实现会立即调用 clearAll（latch 立刻触发）导致本断言失败。
            assertFalse(
                "logout must wait for the in-flight commit lock before clearing cookies",
                logoutClearStarted.await(300, TimeUnit.MILLISECONDS)
            )
            release.countDown()
            withTimeout(5_000) {
                verify.await()
                logout.await()
            }
            val cookie = delegate.getCookieHeader(server.baseUrl).orEmpty()
            assertFalse("logout must win over an in-flight cookie commit; got: $cookie", cookie.contains("STALE="))
            assertFalse("stale in-flight verify must not leave session warm", engine.isSessionWarm(SyncChannel.ON_CAMPUS))
        }
    }

    // ---------------- SYNC-06 ----------------

    @Test
    fun optionsUnknown200PageFailsClosedInsteadOfHeuristicSuccess() = runBlocking {
        val maintenance = "<html><body>系统维护中</body></html>"
        MiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXskbcxIndex.html", "/xtgl/index_initMenu.html" -> MiniResp(200, body = maintenance)
                else -> MiniResp(404)
            }
        }.use { server ->
            val engine = newEngine(server)
            val res = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("unknown 200 page must not become heuristic Success: $res", res is NativeCallResult.Failure)
            assertFalse("unknown 200 page must not mark the session warm", engine.isSessionWarm(SyncChannel.ON_CAMPUS))
        }
    }

    // ---------------- SYNC-07 ----------------

    @Test
    fun emptyRoomContextWithOnlyCampusSelectFailsClosedAndNeverQueriesWithOldTerm() = runBlocking {
        val queryPosts = AtomicInteger(0)
        MiniHttpServer { req ->
            when {
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && !req.query.contains("doType=query") -> MiniResp(
                    200,
                    body = """<html><body><select id="xqh_id"><option value="1" selected>湖光校区</option></select></body></html>"""
                )
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.query.contains("doType=query") -> {
                    queryPosts.incrementAndGet()
                    MiniResp(
                        200,
                        headers = listOf("Content-Type" to "application/json"),
                        body = """{"items":[],"totalPage":1,"totalResult":0}"""
                    )
                }
                else -> MiniResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = newEngine(server)
            val res = engine.queryEmptyClassrooms(
                SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 2, "",
                fallbackAcademicYear = "2024",
                fallbackSemesterCode = "12"
            )
            assertTrue("partial context page must fail, not query old fallback term: $res", res is NativeCallResult.Failure)
            assertEquals("must not POST room query with stale fallback term", 0, queryPosts.get())
        }
    }

    // ---------------- SYNC-11 ----------------

    @Test
    fun campusDetectionCountsHaikelouOneAsYangjiang() {
        fun rows(vararg json: String): List<JsonObject> =
            (Json.parseToJsonElement("[" + json.joinToString(",") + "]") as JsonArray).map { it as JsonObject }

        assertEquals(
            "海科楼一 is a Yangjiang building even though 海科楼 is a Huguang pattern",
            "yangjiang",
            GdouSyncCourseParsing.detectCampusFromKbList(rows("""{"cdmc":"海科楼一101"}""", """{"cdmc":"海科楼一202"}"""))
        )
        assertEquals(
            "plain 海科楼 must still map to huguang",
            "huguang",
            GdouSyncCourseParsing.detectCampusFromKbList(rows("""{"cdmc":"海科楼101"}"""))
        )
        assertEquals(
            "explicit 湖光校区 still outweighs one 海科楼一 room",
            "huguang",
            GdouSyncCourseParsing.detectCampusFromKbList(rows("""{"xqmc":"湖光校区","cdmc":"海科楼一101"}"""))
        )
        assertEquals(
            "explicit 阳江校区 still wins",
            "yangjiang",
            GdouSyncCourseParsing.detectCampusFromKbList(rows("""{"xqmc":"阳江校区","cdmc":"海科楼一101"}"""))
        )
    }
}
