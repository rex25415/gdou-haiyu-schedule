package io.github.rex25415.haiyu.schedule.sync

import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 抽象 Cookie 存储接口：
 * - 生产环境通过 [AndroidWebViewCookieStore] 直接与 Android WebView [CookieManager] 共享全部会话（含 HttpOnly 票据），
 *   并且仅在后台 IO 线程触发 CookieManager 懒加载，彻底避免阻塞 UI 主线程。
 * - 单元测试环境使用 [InMemoryGdouCookieStore]，支持纯 JVM 端到端 HTTP 协议与重定向测试。
 */
interface GdouCookieStore {
    fun getCookieHeader(url: String): String?
    fun saveResponseCookies(url: String, setCookieHeaders: List<String>)
    fun clearCookieByPrefix(url: String, namePrefix: String)
    fun clearAll()
    suspend fun clearAllAndAwait(timeoutMs: Long = 1_500L) {
        clearAll()
    }
    fun flushAsync(minIntervalMs: Long = 5_000L)
}

/**
 * 进程级共享单线程 Cookie 落盘执行器，避免引擎重建或 WebSheet 反复创建守护线程。
 */
internal object SharedCookieFlushExecutor {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "haiyu-cookie-flush").apply { isDaemon = true }
    }

    fun execute(block: () -> Unit) {
        executor.execute(block)
    }

    fun flushWebViewCookiesAsync() {
        execute {
            try {
                CookieManager.getInstance().apply { setAcceptCookie(true) }.flush()
            } catch (_: Throwable) {
            }
        }
    }
}

internal fun flushWebViewCookiesAsync() = SharedCookieFlushExecutor.flushWebViewCookiesAsync()

/** 等待异步 Cookie 清理回调完成，并在超时后兜底返回（不吞 [CancellationException]）。 */
internal suspend fun awaitClearCookies(
    timeoutMs: Long = 1_500L,
    removeAction: (onDone: () -> Unit) -> Unit
): Boolean {
    val done = CompletableDeferred<Unit>()
    return try {
        removeAction { done.complete(Unit) }
        withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
            done.await()
            true
        } ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }
}

/** 解析 Set-Cookie 的 Expires（RFC 1123 以及常见 `EEE, dd-MMM-yyyy HH:mm:ss z` 变体）。 */
internal fun parseCookieExpiresAtMs(raw: String): Long? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return try {
        ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: Exception) {
        try {
            ZonedDateTime.parse(
                text,
                DateTimeFormatter.ofPattern("EEE, dd-MMM-yyyy HH:mm:ss z", Locale.US)
            ).toInstant().toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }
}

class AndroidWebViewCookieStore : GdouCookieStore {

    private val lastFlushMs = AtomicLong(0L)

    private fun managerOrNull(): CookieManager? = try {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
        }
    } catch (_: Throwable) {
        null
    }

    override fun getCookieHeader(url: String): String? {
        return try {
            managerOrNull()?.getCookie(url)?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    override fun saveResponseCookies(url: String, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val cm = managerOrNull() ?: return
        for (raw in setCookieHeaders) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            try {
                cm.setCookie(url, trimmed)
            } catch (_: Throwable) {
            }
        }
    }

    override fun clearCookieByPrefix(url: String, namePrefix: String) {
        val cm = managerOrNull() ?: return
        try {
            val existing = cm.getCookie(url).orEmpty()
            if (existing.isBlank()) return
            existing.split(";").forEach { part ->
                val cname = part.trim().substringBefore("=").trim()
                if (cname.startsWith(namePrefix, ignoreCase = true)) {
                    for (p in listOf("/", "/sso", "/sso/")) {
                        cm.setCookie(url, "$cname=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=$p")
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    override fun clearAll() {
        val cm = managerOrNull() ?: return
        try {
            cm.removeAllCookies {
                flushAsync(0L)
            }
        } catch (_: Throwable) {
        }
    }

    override suspend fun clearAllAndAwait(timeoutMs: Long) {
        val cm = managerOrNull() ?: return
        awaitClearCookies(timeoutMs) { onDone ->
            cm.removeAllCookies {
                flushAsync(0L)
                onDone()
            }
        }
    }

    override fun flushAsync(minIntervalMs: Long) {
        val now = System.currentTimeMillis()
        val prev = lastFlushMs.get()
        if (minIntervalMs > 0L && now - prev < minIntervalMs) return
        if (!lastFlushMs.compareAndSet(prev, now)) return
        SharedCookieFlushExecutor.execute {
            try {
                managerOrNull()?.flush()
            } catch (_: Throwable) {
            }
        }
    }
}

/**
 * 纯 JVM 内存 Cookie 桶（用于 JUnit 端到端协议测试及无 WebView 降级场景），支持 Domain/Path/Max-Age 匹配。
 */
class InMemoryGdouCookieStore : GdouCookieStore {

    private data class StoredCookie(
        val name: String,
        val value: String,
        val domain: String,
        val path: String,
        val hostOnly: Boolean,
        val secure: Boolean = false,
        val expiresAtMs: Long? = null
    )

    // key = "$domain|$path|$name"
    private val store = ConcurrentHashMap<String, StoredCookie>()

    override fun getCookieHeader(url: String): String? {
        val uri = try { URI(url) } catch (_: Exception) { return null }
        val reqHost = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return null
        val reqScheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        // 测试/本地 loopback 以 http 运行（等价于浏览器 trustworthy origin），否则只允许 https 发送 Secure cookie。
        val loopbackHost = reqHost == "127.0.0.1" || reqHost == "localhost"
        val reqPath = uri.path?.takeIf { it.isNotBlank() } ?: "/"
        val now = System.currentTimeMillis()
        val matched = store.values
            .filter { c ->
                if (c.secure && reqScheme != "https" && !loopbackHost) return@filter false
                val expiresAt = c.expiresAtMs
                if (expiresAt != null && expiresAt <= now) return@filter false
                val domainOk = if (c.hostOnly) {
                    reqHost == c.domain
                } else {
                    reqHost == c.domain || reqHost.endsWith(".${c.domain}")
                }
                val pathOk = reqPath == c.path ||
                    (c.path == "/") ||
                    (reqPath.startsWith(c.path) && (c.path.endsWith("/") || reqPath.getOrNull(c.path.length) == '/'))
                domainOk && pathOk
            }
            .sortedByDescending { it.path.length }
        if (matched.isEmpty()) return null
        val dedup = LinkedHashMap<String, String>()
        for (c in matched) {
            dedup.putIfAbsent(c.name, c.value)
        }
        return dedup.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /**
     * 删除同名、同路径且 domain-match 的旧 cookie（包括带 Domain 的旧条目）。
     * 服务端常见的 `name=; Max-Age=0; Path=/` 不一定重复带 Domain；如果这里按“新 cookie 的 domain 精确等于旧 key”
     * 删除，带 Domain 的旧条目会残留并继续被发送。
     */
    private fun removeMatching(name: String, domain: String, path: String) {
        val keys = store.entries.filter { (_, c) ->
            c.name == name && c.path == path &&
                (c.domain == domain || domain.endsWith(".${c.domain}") || c.domain.endsWith(".$domain"))
        }.map { it.key }
        keys.forEach { store.remove(it) }
    }

    override fun saveResponseCookies(url: String, setCookieHeaders: List<String>) {
        val uri = try { URI(url) } catch (_: Exception) { return }
        val reqHost = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return
        val defaultPath = uri.path?.let { p ->
            val idx = p.lastIndexOf('/')
            if (idx > 0) p.substring(0, idx) else "/"
        } ?: "/"

        for (raw in setCookieHeaders) {
            val parts = raw.split(";").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            val nv = parts[0]
            val eqIdx = nv.indexOf('=')
            if (eqIdx <= 0) continue
            val name = nv.substring(0, eqIdx).trim()
            val value = nv.substring(eqIdx + 1).trim()
            var domain = reqHost
            var hostOnly = true
            var path = defaultPath
            var secure = false
            var maxAgeSecs: Long? = null
            var expiresAtMs: Long? = null
            for (i in 1 until parts.size) {
                val attr = parts[i]
                val aEq = attr.indexOf('=')
                val k = (if (aEq >= 0) attr.substring(0, aEq) else attr).trim().lowercase(Locale.US)
                val v = if (aEq >= 0) attr.substring(aEq + 1).trim() else ""
                when (k) {
                    "domain" -> {
                        val cleaned = v.trimStart('.').lowercase(Locale.US)
                        if (cleaned.isNotEmpty() && (reqHost == cleaned || reqHost.endsWith(".$cleaned"))) {
                            domain = cleaned
                            hostOnly = false
                        }
                    }
                    "path" -> if (v.startsWith("/")) path = v
                    "max-age" -> {
                        v.toLongOrNull()?.let { maxAgeSecs = it }
                    }
                    "expires" -> {
                        parseCookieExpiresAtMs(v)?.let { expiresAtMs = it }
                    }
                    "secure" -> secure = true
                }
            }
            val now = System.currentTimeMillis()
            // RFC 6265：Max-Age 优先于 Expires；两者都没有则视为会话 cookie。
            val effectiveExpiresAt = when {
                maxAgeSecs != null -> now + (maxAgeSecs ?: 0L) * 1000L
                else -> expiresAtMs
            }
            val expired = effectiveExpiresAt != null && effectiveExpiresAt <= now
            if (expired) {
                removeMatching(name, domain, path)
            } else {
                val key = "$domain|$path|$name"
                // 同一 name/path 的旧条目（可能是 host-only 或带 Domain）先清掉，避免同一个 name 同时命中多条旧 cookie。
                removeMatching(name, domain, path)
                store[key] = StoredCookie(name, value, domain, path, hostOnly, secure, effectiveExpiresAt)
            }
        }
    }

    override fun clearCookieByPrefix(url: String, namePrefix: String) {
        val uri = try { URI(url) } catch (_: Exception) { return }
        val reqHost = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return
        val keys = store.entries
            .filter { (_, c) ->
                (c.domain == reqHost || reqHost.endsWith(".${c.domain}")) &&
                    c.name.startsWith(namePrefix, ignoreCase = true)
            }
            .map { it.key }
        keys.forEach { store.remove(it) }
    }

    override fun clearAll() {
        store.clear()
    }

    override fun flushAsync(minIntervalMs: Long) {
        // In-memory store needs no disk flush
    }
}
