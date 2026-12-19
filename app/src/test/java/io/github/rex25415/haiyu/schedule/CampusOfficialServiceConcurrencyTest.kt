package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CampusNoticeItem
import io.github.rex25415.haiyu.schedule.data.CampusOfficialFeed
import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.OfficialFeedLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * 官方资讯抓取的并发单飞 / 缓存 TTL / 重定向白名单 / 响应体上限测试（纯 JVM，无 Android 依赖）。
 * 用本机 ServerSocket 做最小 HTTP mock，覆盖逐跳重定向与字节上限的真实网络路径。
 */
class CampusOfficialServiceConcurrencyTest {

    private val ttlMs = 15 * 60 * 1000L
    private val now = 1_700_000_000_000L

    private fun noticeFeed(fetchedAtMillis: Long) = CampusOfficialFeed(
        notices = listOf(
            CampusNoticeItem(
                title = "关于期末考试安排的通知",
                date = "2026-12-20",
                url = "https://jwc.gdou.edu.cn/info/1001/1234.htm"
            )
        ),
        fetchedAtMillis = fetchedAtMillis
    )

    private fun loader(
        fetchCount: AtomicInteger,
        started: CompletableDeferred<Unit>? = null,
        release: CompletableDeferred<Unit>? = null
    ): OfficialFeedLoader = OfficialFeedLoader(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        nowMs = { now },
        ttlMs = ttlMs
    ) { _, saveCached ->
        fetchCount.incrementAndGet()
        started?.complete(Unit)
        if (release != null) release.await()
        val feed = noticeFeed(now)
        saveCached(feed)
        Result.success(feed)
    }

    @Test
    fun concurrentForceRefreshCallsShareSingleInFlightFetch() = runBlocking {
        val fetchCount = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val loader = loader(fetchCount, started, release)

        val first = async { loader.load(existing = null, forceRefresh = true, saveCached = {}) }
        started.await()
        // UNDISPATCHED：第二个调用在当前线程立刻跑到 await，确保它已经加入同一个 in-flight 任务。
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            loader.load(existing = null, forceRefresh = true, saveCached = {})
        }
        release.complete(Unit)

        val r1 = first.await()
        val r2 = second.await()
        assertEquals("并发强制刷新只应发起一次网络抓取", 1, fetchCount.get())
        assertTrue(r1.isSuccess)
        assertTrue(r2.isSuccess)
        assertEquals("关于期末考试安排的通知", r1.getOrThrow().notices.single().title)
        assertEquals(r1.getOrThrow(), r2.getOrThrow())
    }

    @Test
    fun sequentialForceRefreshRunsAgainButFreshCacheSkipsFetch() = runBlocking {
        val fetchCount = AtomicInteger(0)
        val loader = loader(fetchCount)

        val fresh = noticeFeed(now - 60_000L)
        val cached = loader.load(existing = fresh, forceRefresh = false, saveCached = {})
        assertTrue(cached.isSuccess)
        assertEquals("TTL 内缓存不应触发网络抓取", 0, fetchCount.get())
        assertEquals("关于期末考试安排的通知", cached.getOrThrow().notices.single().title)

        val stale = noticeFeed(now - ttlMs - 1L)
        val refreshed = loader.load(existing = stale, forceRefresh = false, saveCached = {})
        assertTrue(refreshed.isSuccess)
        assertEquals("缓存过期应触发一次抓取", 1, fetchCount.get())

        val forced = loader.load(existing = noticeFeed(now), forceRefresh = true, saveCached = {})
        assertTrue(forced.isSuccess)
        assertEquals("forceRefresh 应绕过缓存再次抓取", 2, fetchCount.get())
    }

    @Test
    fun emptyNoticesAreNotTreatedAsFreshCache() = runBlocking {
        val fetchCount = AtomicInteger(0)
        val loader = loader(fetchCount)
        val empty = CampusOfficialFeed(notices = emptyList(), fetchedAtMillis = now)
        val result = loader.load(existing = empty, forceRefresh = false, saveCached = {})
        assertTrue(result.isSuccess)
        assertEquals("空公告缓存不应命中 TTL，应重新抓取", 1, fetchCount.get())
    }

    @Test
    fun futureTimestampCacheIsNotTreatedAsFreshAfterClockRollback() = runBlocking {
        val fetchCount = AtomicInteger(0)
        val loader = loader(fetchCount)
        val future = noticeFeed(now + ttlMs * 2)
        val result = loader.load(existing = future, forceRefresh = false, saveCached = {})
        assertTrue(result.isSuccess)
        assertEquals("时钟回拨产生负年龄时应重新抓取而不是长期命中旧缓存", 1, fetchCount.get())
        assertEquals(now, result.getOrThrow().fetchedAtMillis)
    }

    @Test
    fun trustedFeedUrlRequiresHttpsGdouDomain() {
        assertTrue(CampusOfficialService.isTrustedFeedUrl("https://jwc.gdou.edu.cn/jwdt/jwtz.htm"))
        assertTrue(CampusOfficialService.isTrustedFeedUrl("https://gdou.edu.cn/"))
        assertFalse(CampusOfficialService.isTrustedFeedUrl("http://jwc.gdou.edu.cn/jwdt/jwtz.htm"))
        assertFalse(CampusOfficialService.isTrustedFeedUrl("https://gdou.edu.cn.evil.com/"))
        assertFalse(CampusOfficialService.isTrustedFeedUrl("https://evilgdou.edu.cn/"))
        assertFalse(CampusOfficialService.isTrustedFeedUrl("javascript:alert(1)"))
        assertFalse(CampusOfficialService.isTrustedFeedUrl(""))
        assertFalse(CampusOfficialService.isTrustedFeedUrl(null))
    }

    @Test
    fun fetchHtmlCapsResponseBody() {
        MiniHttpServer { path ->
            if (path == "/big") "A".repeat(4096) else "<html>ok</html>"
        }.use { server ->
            val base = "http://127.0.0.1:${server.port}"
            val allowAll = { _: String -> true }
            assertEquals(
                "<html>ok</html>",
                CampusOfficialService.fetchHtmlWithPolicy("$base/small", maxBytes = 1024, isAllowedUrl = allowAll)
            )
            assertNull(
                "超过字节上限的响应必须放弃",
                CampusOfficialService.fetchHtmlWithPolicy("$base/big", maxBytes = 1024, isAllowedUrl = allowAll)
            )
        }
    }

    @Test
    fun fetchHtmlFollowsRedirectsOnlyWithinAllowlist() {
        val outsideHits = AtomicInteger(0)
        MiniHttpServer { _ ->
            outsideHits.incrementAndGet()
            "<html>outside</html>"
        }.use { outside ->
            MiniHttpServer { path ->
                when (path) {
                    "/start" -> "REDIRECT:http://127.0.0.1:${outside.port}/landing"
                    "/chain" -> "REDIRECT:/next"
                    "/next" -> "<html>done</html>"
                    else -> null
                }
            }.use { primary ->
                val onlyPrimaryAllowed = { url: String -> url.startsWith("http://127.0.0.1:${primary.port}/") }
                // 逐跳校验：跳转到白名单外的主机必须直接拒绝，且目标主机收不到请求。
                assertNull(
                    CampusOfficialService.fetchHtmlWithPolicy(
                        "http://127.0.0.1:${primary.port}/start",
                        maxBytes = 1024,
                        isAllowedUrl = onlyPrimaryAllowed
                    )
                )
                assertEquals("站外重定向目标不应被访问", 0, outsideHits.get())

                // 白名单内的重定向（含相对 Location）应正常跟随。
                assertEquals(
                    "<html>done</html>",
                    CampusOfficialService.fetchHtmlWithPolicy(
                        "http://127.0.0.1:${primary.port}/chain",
                        maxBytes = 1024,
                        isAllowedUrl = onlyPrimaryAllowed
                    )
                )
            }
        }
    }

    @Test
    fun fetchHtmlRejectsFirstHopOutsideAllowlist() {
        MiniHttpServer { _ -> "<html>should not be fetched</html>" }.use { server ->
            assertNull(
                CampusOfficialService.fetchHtmlWithPolicy(
                    "http://127.0.0.1:${server.port}/x",
                    maxBytes = 1024,
                    isAllowedUrl = { false }
                )
            )
        }
    }

    /**
     * 极简 HTTP/1.1 mock：`responder(path)` 返回 null → 404；以 "REDIRECT:" 开头 → 302 + Location；否则 200。
     */
    private class MiniHttpServer(private val responder: (String) -> String?) : Closeable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        val port: Int = socket.localPort

        private val thread = Thread {
            try {
                while (!socket.isClosed) {
                    val client = socket.accept()
                    try {
                        client.use { c ->
                            val reader = c.getInputStream().bufferedReader(Charsets.UTF_8)
                            val requestLine = reader.readLine().orEmpty()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val path = requestLine.split(' ').getOrNull(1).orEmpty()
                            val response = responder(path)
                            val out = c.getOutputStream()
                            when {
                                response == null -> {
                                    out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray(Charsets.US_ASCII))
                                }
                                response.startsWith("REDIRECT:") -> {
                                    val location = response.removePrefix("REDIRECT:")
                                    out.write(
                                        ("HTTP/1.1 302 Found\r\nLocation: $location\r\nConnection: close\r\nContent-Length: 0\r\n\r\n")
                                            .toByteArray(Charsets.US_ASCII)
                                    )
                                }
                                else -> {
                                    val body = response.toByteArray(Charsets.UTF_8)
                                    out.write(
                                        ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\nContent-Length: ${body.size}\r\n\r\n")
                                            .toByteArray(Charsets.US_ASCII)
                                    )
                                    out.write(body)
                                }
                            }
                            out.flush()
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }.apply {
            isDaemon = true
            start()
        }

        override fun close() {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }
}
