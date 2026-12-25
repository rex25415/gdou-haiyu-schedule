package io.github.rex25415.haiyu.schedule.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

internal data class HttpOutcome(
    val statusCode: Int,
    val finalUrl: String,
    val body: String,
    val contentType: String,
    val authExpired: Boolean = false,
    val isMfa: Boolean = false,
    val isWebVpnDenied: Boolean = false,
    val networkError: Boolean = false,
    val errorDetail: String = "",
    val tcpConnectTimedOut: Boolean = false,
    val nonRetriableNetwork: Boolean = false
)

internal data class PaginatedOutcome(
    val ok: Boolean,
    val status: Int,
    val items: List<kotlinx.serialization.json.JsonObject>,
    val totalResult: Int,
    val hasTotalResult: Boolean,
    val authExpired: Boolean = false,
    val isMfa: Boolean = false,
    val isWebVpnDenied: Boolean = false,
    val resumeUrl: String = "",
    val htmlHint: String = "",
    val isEvalIntercept: Boolean = false,
    val networkError: Boolean = false
)

/** 直接利用本地第一方 authserver.gdou.edu.cn 的 CASTGC 静默换取单次 CAS Service Ticket（ST-...）。 */
internal sealed class CasTicketMintResult {
    data class Ticket(val ticket: String, val redirectLocation: String) : CasTicketMintResult()
    data class Mfa(val mfaUrl: String) : CasTicketMintResult()
    object NeedsLogin : CasTicketMintResult()
    data class NetworkError(val message: String) : CasTicketMintResult()
}

internal fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

/** 只保留 host / path / query 的 key 名；不记录 query 的值（ticket/service 等可能含票据）。 */
internal fun sanitizeUrlForLog(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        val u = URI(trimmed)
        val host = u.host.orEmpty()
        val path = u.rawPath.orEmpty().ifEmpty { "/" }
        val queryKeys = u.rawQuery.orEmpty()
            .split("&")
            .mapNotNull { it.substringBefore("=").takeIf { k -> k.isNotBlank() } }
            .distinct()
            .joinToString(",")
        if (queryKeys.isEmpty()) "$host$path" else "$host$path?$queryKeys"
    } catch (_: Exception) {
        trimmed.substringBefore("?").take(96)
    }
}

internal fun isAllowedRequestUrl(urlStr: String, allowLoopbackForTest: Boolean = false): Boolean {
    if (allowLoopbackForTest) {
        val h = GdouSyncScript.extractHostLower(urlStr)
        if (h == "127.0.0.1" || h == "localhost") return true
    }
    return GdouJsBridge.isTrustedGdouOrigin(urlStr)
}

/**
 * 登录态过期判定（统一入口）：
 * - 重定向/最终页已确认落到 CAS 登录、MFA、WebVPN denied，或 401/901 时，直接算过期；
 * - 403 不再一律算过期：只有响应体出现认证表单/强认证提示，或最终 URL 落在 authserver/cas/login/
 *   二次验证路径（风控/统一认证）等可靠证据时才判过期；
 * - 其余 403（模块未开放、无权限、猜测端点不存在）是端点级业务错误，交给 classifyNonJsonHtml 映射，
 *   并应继续探测下一个候选端点，不能清空会话缓存或逼用户重复登录。
 */
internal fun isAuthExpiredHttpOutcome(
    resp: HttpOutcome,
    analysis: (() -> GdouSyncHtmlParser.HtmlPageAnalysis)? = null
): Boolean {
    if (resp.authExpired || resp.isMfa || resp.isWebVpnDenied) return true
    if (GdouSyncHtmlParser.isAuthExpiredStatus(resp.statusCode)) return true
    if (resp.statusCode != 403) return false
    if (resp.body.isNotBlank()) {
        val page = analysis?.invoke()
        val expired = if (page != null) page.authExpired else GdouSyncHtmlParser.isAuthExpiredHtml(resp.body)
        if (expired) return true
    }
    val lower = resp.finalUrl.lowercase(Locale.US)
    if (lower.contains("/authserver/") || lower.contains("/cas/login")) return true
    return GdouSyncScript.isMfaUrl(lower)
}

internal fun shouldRetryHttp(
    channel: SyncChannel,
    attempt: Int,
    cap: Int,
    outcome: HttpOutcome,
    urlStr: String = ""
): Boolean {
    if (attempt >= cap - 1) return false
    val transient5xx = outcome.statusCode == 502 || outcome.statusCode == 503 || outcome.statusCode == 504 ||
        (outcome.statusCode == 500 && urlStr.contains("/sso/jziotlogin", ignoreCase = true))
    if (!transient5xx && !outcome.networkError) return false
    if (outcome.nonRetriableNetwork) return false
    // Any channel TCP SYN connect timeout fails fast after 1 attempt instead of waiting 3x.
    if (outcome.tcpConnectTimedOut) return false
    return true
}

/**
 * 原生 HTTP 传输层：手动跟随 302（逐跳 allowlist + 逐跳 Cookie）、超时/重试、gzip/4MB 上限、
 * CAS 单跳换票、以及统一分页抓取（fail-closed）。
 *
 * 不持有会话缓存/业务解析；只依赖 CookieJar、[SyncSessionGuard] 的代次/提交锁与纯解析工具。
 */
internal class SyncHttpTransport(
    private val cookieStore: GdouCookieStore,
    private val sessionGuard: SyncSessionGuard,
    private val requestCounter: AtomicInteger,
    private val customBaseUrlOverride: String? = null,
    private val casLoginBaseOverride: String? = null,
    private val allowLoopbackForTest: Boolean = false,
    private val webVpnRootUrl: String = "https://webvpn.gdou.edu.cn",
    private val wfwRootUrl: String = "https://wfw.gdou.edu.cn",
    private val log: (warn: Boolean, msg: String) -> Unit = { _, _ -> }
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun buildJwUrl(channel: SyncChannel, relativePath: String): String {
        val clean = stripProxyPrefix(relativePath)
        val base = when {
            !customBaseUrlOverride.isNullOrBlank() -> customBaseUrlOverride.trimEnd('/')
            channel == SyncChannel.WEBVPN && webVpnRootUrl.isNotBlank() ->
                "$webVpnRootUrl/https/${GdouSyncScript.WEBVPN_JW_HEX}"
            channel == SyncChannel.WFW_LEGACY && wfwRootUrl.isNotBlank() ->
                wfwRootUrl.trimEnd('/')
            else -> channel.baseJwUrl(null)
        }
        return base + clean
    }

    private fun stripProxyPrefix(rawPath: String?): String = GdouSyncHtmlParser.stripProxyPrefix(rawPath)

    private fun abortedHttpOutcome(url: String): HttpOutcome =
        HttpOutcome(0, url, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")

    /**
     * 核心原生 HTTP 执行器：
     * - 手动跟随 302 重定向以精确保存/传递每一跳 Cookie
     * - 自动处理 http 广海域名 -> https 升级与 WebVPN /http/<auth_hex>/ -> /https/<auth_hex>/
     * - 自动识别 MFA / WebVPN denied / 认证表单终止重定向
     * - 对 502/503/504 与 jw 负载均衡断连自动清 ADCCookie 退避重试
     */
    suspend fun executeHttp(
        urlStr: String,
        method: String,
        channel: SyncChannel,
        formBody: String? = null,
        expectJson: Boolean = false,
        timeoutMs: Int = 11_000,
        maxAttempts: Int = 3
    ): HttpOutcome {
        var lastOutcome: HttpOutcome? = null
        val cap = maxAttempts.coerceIn(1, 3)
        val opEpoch = sessionGuard.operationEpoch()
        for (attempt in 0 until cap) {
            currentCoroutineContext().ensureActive()
            if (!sessionGuard.isCurrent(opEpoch)) return abortedHttpOutcome(urlStr)
            requestCounter.incrementAndGet()
            val outcome = executeHttpOnce(urlStr, method, channel, formBody, expectJson, timeoutMs, opEpoch)
            // N4：阻塞 IO 返回后本协程若已被取消/切走，立即停止——不把响应交给上层，也不进入重试或提交。
            currentCoroutineContext().ensureActive()
            lastOutcome = outcome
            if (!sessionGuard.isCurrent(opEpoch)) return abortedHttpOutcome(urlStr)
            if (!shouldRetryHttp(channel, attempt, cap, outcome, urlStr)) {
                if (outcome.nonRetriableNetwork) {
                    log(true, "httpAbortNonRetriable ch=${channel.name} url=${sanitizeUrlForLog(urlStr)} err=${outcome.errorDetail}")
                } else if (outcome.tcpConnectTimedOut) {
                    log(true, "httpFailFastConnectTimeout ch=${channel.name} url=${sanitizeUrlForLog(urlStr)}")
                }
                return outcome
            }
            log(true, "httpRetry#${attempt + 1} ch=${channel.name} code=${outcome.statusCode} url=${sanitizeUrlForLog(urlStr)} err=${outcome.errorDetail}")
            if (channel == SyncChannel.ON_CAMPUS) {
                cookieStore.clearCookieByPrefix("https://jw.gdou.edu.cn/", "ADCCookie")
            } else if (channel == SyncChannel.WFW_LEGACY) {
                cookieStore.clearCookieByPrefix("$wfwRootUrl/", "ADCCookie")
            }
            kotlinx.coroutines.delay(280L * (attempt + 1))
        }
        return lastOutcome ?: HttpOutcome(0, urlStr, "", "", networkError = true, errorDetail = "网络请求失败")
    }

    private suspend fun executeHttpOnce(
        startUrl: String,
        initialMethod: String,
        channel: SyncChannel,
        formBody: String?,
        expectJson: Boolean,
        timeoutMs: Int,
        opEpoch: Long
    ): HttpOutcome {
        var currentUrl = startUrl
        var currentMethod = initialMethod
        var currentBody = formBody
        val isWfwRootTicketFlow = channel == SyncChannel.WFW_LEGACY && startUrl.contains("/?ticket=")
        val effectiveConnectTimeoutMs = if (channel == SyncChannel.ON_CAMPUS) minOf(timeoutMs, 3_500) else timeoutMs

        data class HopCookie(
            val domain: String,
            val hostOnly: Boolean,
            val path: String,
            val name: String,
            val value: String,
            val secure: Boolean,
            val expired: Boolean
        )
        val hopCookies = mutableListOf<HopCookie>()

        fun parseSetCookieToHop(urlStr: String, raw: String): HopCookie? {
            val parts = raw.split(";")
            val nv = parts.firstOrNull()?.trim() ?: return null
            val eq = nv.indexOf('=')
            if (eq <= 0) return null
            val name = nv.substring(0, eq).trim()
            val value = nv.substring(eq + 1).trim()
            val uri = try { URI(urlStr) } catch (_: Exception) { return null }
            val host = uri.host?.lowercase(Locale.US) ?: return null
            val reqPath = uri.rawPath.orEmpty().ifEmpty { "/" }
            var cookiePath = if (reqPath.endsWith("/")) reqPath else reqPath.substringBeforeLast("/", "") + "/"
            var domain = host
            var hostOnly = true
            var secure = false
            var maxAgeSecs: Long? = null
            var expiresAtMs: Long? = null
            for (i in 1 until parts.size) {
                val attr = parts[i].trim()
                when {
                    attr.startsWith("path=", ignoreCase = true) -> {
                        val p = attr.substringAfter("=").trim()
                        if (p.isNotEmpty()) cookiePath = p
                    }
                    attr.startsWith("max-age=", ignoreCase = true) -> {
                        attr.substringAfter("=").trim().toLongOrNull()?.let { maxAgeSecs = it }
                    }
                    attr.startsWith("expires=", ignoreCase = true) -> {
                        parseCookieExpiresAtMs(attr.substringAfter("=").trim())?.let { expiresAtMs = it }
                    }
                    attr.startsWith("domain=", ignoreCase = true) -> {
                        val d = attr.substringAfter("=").trim().trimStart('.').lowercase(Locale.US)
                        val gdouOk = d == "gdou.edu.cn" || d.endsWith(".gdou.edu.cn")
                        val domainMatches = d.isNotEmpty() && (host == d || host.endsWith(".$d"))
                        if (gdouOk && domainMatches) {
                            domain = d
                            hostOnly = false
                        }
                    }
                    attr.equals("secure", ignoreCase = true) -> secure = true
                }
            }
            val now = System.currentTimeMillis()
            val effectiveExpiresAt = when {
                maxAgeSecs != null -> now + (maxAgeSecs ?: 0L) * 1000L
                else -> expiresAtMs
            }
            val expired = effectiveExpiresAt != null && effectiveExpiresAt <= now
            return HopCookie(domain, hostOnly, cookiePath, name, value, secure, expired)
        }

        fun pathMatchesCookie(reqPath: String, cookiePath: String): Boolean {
            if (cookiePath == "/") return true
            if (!reqPath.startsWith(cookiePath)) return false
            if (reqPath.length == cookiePath.length || cookiePath.endsWith("/")) return true
            return reqPath[cookiePath.length] == '/'
        }

        fun hopDomainMatches(cookie: HopCookie, reqHost: String): Boolean =
            if (cookie.hostOnly) reqHost == cookie.domain
            else reqHost == cookie.domain || reqHost.endsWith(".${cookie.domain}")

        fun hopDomainRelated(a: String, b: String): Boolean =
            a == b || a.endsWith(".$b") || b.endsWith(".$a")

        for (hop in 0 until 12) {
            currentCoroutineContext().ensureActive()
            if (!sessionGuard.isCurrent(opEpoch)) {
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")
            }
            if (!isAllowedRequestUrl(currentUrl, allowLoopbackForTest)) {
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "拦截了非广海官方域名的跳转")
            }
            var conn: HttpURLConnection? = null
            var connectCompleted = false
            var sentPairs: List<String> = emptyList()
            fun sentCookieNames(): String = sentPairs.joinToString(",") { it.substringBefore("=").trim() }
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = currentMethod
                    instanceFollowRedirects = false
                    connectTimeout = effectiveConnectTimeoutMs
                    readTimeout = timeoutMs
                    useCaches = false
                    setRequestProperty("User-Agent", MOBILE_CHROME_UA)
                    setRequestProperty(
                        "Accept",
                        if (expectJson) "application/json, text/javascript, */*; q=0.01"
                        else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                    )
                    setRequestProperty("Accept-Encoding", "gzip")
                    if (expectJson) {
                        setRequestProperty("X-Requested-With", "XMLHttpRequest")
                    }
                    val baseCookieHeader = cookieStore.getCookieHeader(currentUrl).orEmpty()
                    val curUri = try { URI(currentUrl) } catch (_: Exception) { null }
                    val curHost = curUri?.host?.lowercase(Locale.US).orEmpty()
                    val curPath = curUri?.rawPath.orEmpty().ifEmpty { "/" }
                    val curScheme = curUri?.scheme?.lowercase(Locale.US).orEmpty()
                    val matchingHops = hopCookies
                        .filter { !it.expired && hopDomainMatches(it, curHost) && pathMatchesCookie(curPath, it.path) }
                        .filter { !it.secure || curScheme == "https" }
                        .sortedByDescending { it.path.length }
                    val effectivePairs = mutableListOf<String>()
                    val seenHopKeys = HashSet<String>()
                    for (hc in matchingHops) {
                        val k = hc.name.lowercase(Locale.US)
                        if (seenHopKeys.add(k)) {
                            effectivePairs.add("${hc.name}=${hc.value}")
                        }
                    }
                    val isWfwPreSeed = channel == SyncChannel.WFW_LEGACY && startUrl.contains("/xtgl/login_getPublicKey.html")
                    val isWfwCasRedeem = channel == SyncChannel.WFW_LEGACY && startUrl.contains("/sso/jziotlogin")
                    if (baseCookieHeader.isNotBlank()) {
                        baseCookieHeader.split(";").forEach { part ->
                            val trimmed = part.trim()
                            val k = trimmed.substringBefore("=").trim().lowercase(Locale.US)
                            val skipWfwStale = channel == SyncChannel.WFW_LEGACY && (
                                k == "urlss_file" ||
                                    (k == "urlss" && !trimmed.contains("jw.gdou.edu.cn", ignoreCase = true)) ||
                                    (isWfwPreSeed && k in setOf("wfwsessid", "db_agent_token", "_path", "jsessionid")) ||
                                    (isWfwCasRedeem && k in setOf("db_agent_token", "_path"))
                                )
                            if (trimmed.isNotEmpty() && !seenHopKeys.contains(k) && !skipWfwStale) {
                                effectivePairs.add(trimmed)
                            }
                        }
                    }
                    val mergedCookieHeader = effectivePairs.joinToString("; ")
                    sentPairs = effectivePairs
                    if (mergedCookieHeader.isNotBlank()) {
                        setRequestProperty("Cookie", mergedCookieHeader)
                    }
                    if (currentMethod == "POST" && currentBody != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                        val bytes = currentBody.toByteArray(Charsets.UTF_8)
                        setFixedLengthStreamingMode(bytes.size)
                        outputStream.use { it.write(bytes) }
                    }
                }
                conn.connect()
                connectCompleted = true

                val code = conn.responseCode
                if (!sessionGuard.isCurrent(opEpoch)) {
                    try { conn.disconnect() } catch (_: Throwable) {}
                    return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")
                }
                val setCookies = extractSetCookieHeaders(conn)
                val parsedHops = if (setCookies.isNotEmpty()) {
                    setCookies.map { raw -> raw to parseSetCookieToHop(currentUrl, raw) }
                } else {
                    emptyList()
                }
                if (setCookies.isNotEmpty()) {
                    val committed = sessionGuard.commitIfActive(opEpoch) {
                        cookieStore.saveResponseCookies(currentUrl, setCookies)
                        for ((_, hc) in parsedHops) {
                            if (hc == null) continue
                            hopCookies.removeAll { old ->
                                old.name.equals(hc.name, ignoreCase = true) &&
                                    old.path == hc.path &&
                                    hopDomainRelated(old.domain, hc.domain)
                            }
                            if (!hc.expired) hopCookies.add(hc)
                        }
                        // Keep wfw's urlss pinned to jw.gdou.edu.cn so redirects don't hijack proxy target to file.gdou.edu.cn
                        if (channel == SyncChannel.WFW_LEGACY &&
                            !isWfwRootTicketFlow &&
                            setCookies.any { it.startsWith("urlss=", ignoreCase = true) && !it.contains("jw.gdou.edu.cn", ignoreCase = true) }
                        ) {
                            ensureWfwJwProxyCookies()
                        }
                    }
                    if (!committed) {
                        try { conn.disconnect() } catch (_: Throwable) {}
                        return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")
                    }
                }
                fun recvCookieSummary(): String = parsedHops.joinToString(",") { (raw, parsed) ->
                    if (parsed != null) "${parsed.name}(${parsed.path})" else raw.substringBefore("=").trim()
                }

                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                    // Drain tiny redirect stream without calling disconnect() so OkHttp returns the TLS socket to Keep-Alive pool!
                    drainStreamQuietly(conn, code)
                    if (loc.isEmpty()) {
                        return HttpOutcome(code, currentUrl, "", "", authExpired = true)
                    }
                    var nextUrl = resolveRedirectUrl(currentUrl, loc)
                    nextUrl = normalizeGdouRedirectUrl(nextUrl, channel)
                    log(
                        channel == SyncChannel.WFW_LEGACY,
                        "httpHop#$hop ch=${channel.name} $code ${sanitizeUrlForLog(currentUrl)} -> ${sanitizeUrlForLog(nextUrl)} sent=[${sentCookieNames()}] recv=[${recvCookieSummary()}]"
                    )

                    if (LoginTruthPolicy.isWebVpnGatewayDeniedRedirect(channel, nextUrl, webVpnRootUrl)) {
                        return HttpOutcome(code, nextUrl, "", "", authExpired = true, isWebVpnDenied = true)
                    }
                    if (GdouSyncScript.isMfaUrl(nextUrl)) {
                        return HttpOutcome(code, nextUrl, "", "", authExpired = true, isMfa = true)
                    }
                    // On POST -> 301/302/303, follow as GET per RFC / browser convention
                    if (code != 307 && code != 308 && currentMethod == "POST") {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    currentUrl = nextUrl
                    continue
                }

                val body = readResponseBody(conn, code)
                val ct = conn.contentType.orEmpty()
                if (channel == SyncChannel.WFW_LEGACY) {
                    val finalTitle = TITLE_RE.find(body.take(8192))?.groupValues?.getOrNull(1)?.replace(WS_RE, " ")?.trim().orEmpty().take(40)
                    log(
                        true,
                        "httpFinal#$hop ch=WFW_LEGACY $code ${sanitizeUrlForLog(currentUrl)} sent=[${sentCookieNames()}] recv=[${recvCookieSummary()}] title=[$finalTitle] len=${body.length}"
                    )
                }

                // N1：仅 WEBVPN 网关自身（denied/failed 路径或网关专属“未在本地用户库注册”页）才算 WebVPN 拒绝；
                // 正方模块权限页（含“没有权限访问该资源”）是端点级业务错误，保留会话/票并由分类器给出准确说明。
                if (LoginTruthPolicy.isWebVpnGatewayDeniedPage(channel, currentUrl, body, webVpnRootUrl)) {
                    return HttpOutcome(code, currentUrl, body, ct, authExpired = true, isWebVpnDenied = true)
                }
                val lowerFinal = currentUrl.lowercase(Locale.US)
                if (GdouSyncScript.isMfaUrl(currentUrl)) {
                    return HttpOutcome(code, currentUrl, body, ct, authExpired = true, isMfa = true)
                }
                val landedOnAuthGate = (lowerFinal.contains("/authserver/") ||
                    lowerFinal.contains("/cas/login") ||
                    (GdouSyncScript.extractHostLower(currentUrl) == GdouSyncScript.extractHostLower(webVpnRootUrl) &&
                        URI(currentUrl).path.orEmpty().trimEnd('/') == "/login"))
                if (landedOnAuthGate && (GdouSyncHtmlParser.hasAuthFormDom(body) || GdouSyncHtmlParser.isStrongAuthExpiredHtml(body))) {
                    return HttpOutcome(code, currentUrl, body, ct, authExpired = true)
                }
                return HttpOutcome(code, currentUrl, body, ct)
            } catch (e: UnknownHostException) {
                try { conn?.disconnect() } catch (_: Throwable) {}
                return HttpOutcome(
                    0, currentUrl, "", "",
                    networkError = true,
                    errorDetail = "域名解析失败：${e.message ?: "UnknownHost"}",
                    nonRetriableNetwork = true
                )
            } catch (e: SocketTimeoutException) {
                try { conn?.disconnect() } catch (_: Throwable) {}
                return HttpOutcome(
                    0, currentUrl, "", "",
                    networkError = true,
                    errorDetail = if (connectCompleted) "服务器响应超时，请检查网络或切换通道" else "连接超时，请检查网络或切换通道",
                    tcpConnectTimedOut = !connectCompleted
                )
            } catch (e: IOException) {
                try { conn?.disconnect() } catch (_: Throwable) {}
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "网络中断：${e.message ?: e.javaClass.simpleName}")
            } catch (e: CancellationException) {
                try { conn?.disconnect() } catch (_: Throwable) {}
                throw e
            } catch (e: Exception) {
                try { conn?.disconnect() } catch (_: Throwable) {}
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = e.message ?: "请求异常")
            }
        }
        return HttpOutcome(0, currentUrl, "", "", authExpired = true, errorDetail = "重定向次数过多，请重新登录")
    }

    /**
     * 直接利用本地第一方 authserver.gdou.edu.cn 的 CASTGC 静默换取单次 CAS Service Ticket（ST-...）：
     * - 校外 4G/5G 可直连 authserver.gdou.edu.cn，无需经过 WebVPN 或 wfw 代理；
     * - 彻底绕开 wfw 代理吞掉 302 跳转并改写 service 参数的历史死循环，同时打通校园网 <-> 5G 零密码漫游！
     */
    suspend fun mintCasServiceTicket(serviceUrl: String, timeoutMs: Int = 8_000): CasTicketMintResult {
        currentCoroutineContext().ensureActive()
        val reqUrl = "$casLoginEndpoint?service=${urlEncode(serviceUrl)}"
        val epochAtStart = sessionGuard.operationEpoch()
        if (!isAllowedRequestUrl(reqUrl, allowLoopbackForTest)) {
            return CasTicketMintResult.NetworkError("拦截了非官方统一认证地址")
        }
        requestCounter.incrementAndGet()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(reqUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                setRequestProperty("User-Agent", MOBILE_CHROME_UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                setRequestProperty("Accept-Encoding", "gzip")
                val cookieHeader = cookieStore.getCookieHeader(reqUrl)
                if (!cookieHeader.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookieHeader)
                }
            }
            val code = conn.responseCode
            if (!sessionGuard.isCurrent(epochAtStart)) {
                try { conn.disconnect() } catch (_: Throwable) {}
                return CasTicketMintResult.NetworkError("会话已退出，请求已作废")
            }
            val setCookies = extractSetCookieHeaders(conn)
            if (setCookies.isNotEmpty()) {
                val saved = sessionGuard.commitIfActive(epochAtStart) {
                    cookieStore.saveResponseCookies(reqUrl, setCookies)
                }
                if (!saved) {
                    try { conn.disconnect() } catch (_: Throwable) {}
                    return CasTicketMintResult.NetworkError("会话已退出，请求已作废")
                }
            }
            if (code in 300..399) {
                val locRaw = conn.getHeaderField("Location")?.trim().orEmpty()
                drainStreamQuietly(conn, code)
                if (locRaw.isEmpty()) {
                    log(true, "casMint emptyLoc svc=${sanitizeUrlForLog(serviceUrl)} code=$code")
                    return CasTicketMintResult.NetworkError("统一认证跳转异常（缺少 Location）")
                }
                val resolved = normalizeGdouRedirectUrl(resolveRedirectUrl(reqUrl, locRaw), SyncChannel.ON_CAMPUS)
                if (GdouSyncScript.isMfaUrl(resolved)) {
                    log(false, "casMint MFA svc=${sanitizeUrlForLog(serviceUrl)}")
                    return CasTicketMintResult.Mfa(resolved)
                }
                val ticket = CAS_TICKET_RE.find(resolved)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (ticket.isNotEmpty()) {
                    log(false, "casMint OK svc=${sanitizeUrlForLog(serviceUrl)} -> ${sanitizeUrlForLog(resolved)}")
                    CasTicketMintResult.Ticket(ticket, resolved)
                } else if (isCasLoginRedirect(resolved)) {
                    log(true, "casMint NeedsLogin svc=${sanitizeUrlForLog(serviceUrl)} loc=${sanitizeUrlForLog(resolved)}")
                    CasTicketMintResult.NeedsLogin
                } else {
                    log(true, "casMint unexpectedRedirect svc=${sanitizeUrlForLog(serviceUrl)} loc=${sanitizeUrlForLog(resolved)}")
                    CasTicketMintResult.NetworkError("统一认证返回了异常跳转地址，请稍后重试")
                }
            } else if (code == 401) {
                drainStreamQuietly(conn, code)
                log(true, "casMint NeedsLogin svc=${sanitizeUrlForLog(serviceUrl)} code=$code")
                CasTicketMintResult.NeedsLogin
            } else if (code == 200) {
                val body = readResponseBody(conn, code)
                val page = GdouSyncHtmlParser.analyzeHtmlPage(body)
                if (page.hasAuthForm || page.strongExpired) {
                    log(true, "casMint NeedsLogin svc=${sanitizeUrlForLog(serviceUrl)} code=200 authPage=true")
                    CasTicketMintResult.NeedsLogin
                } else {
                    log(true, "casMint unrecognized200 svc=${sanitizeUrlForLog(serviceUrl)} len=${body.length}")
                    CasTicketMintResult.NetworkError("统一认证返回了无法识别的页面，请稍后重试")
                }
            } else {
                drainStreamQuietly(conn, code)
                log(true, "casMint httpErr svc=${sanitizeUrlForLog(serviceUrl)} code=$code")
                CasTicketMintResult.NetworkError("统一认证服务暂不可用（HTTP $code），请稍后重试")
            }
        } catch (e: SocketTimeoutException) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            log(true, "casMint timeout svc=${sanitizeUrlForLog(serviceUrl)}: ${e.message}")
            CasTicketMintResult.NetworkError("统一认证连接超时")
        } catch (e: IOException) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            log(true, "casMint ioErr svc=${sanitizeUrlForLog(serviceUrl)}: ${e.javaClass.simpleName}: ${e.message}")
            CasTicketMintResult.NetworkError("统一认证网络中断：${e.message ?: e.javaClass.simpleName}")
        } catch (e: CancellationException) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            throw e
        } catch (e: Exception) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            log(true, "casMint err svc=${sanitizeUrlForLog(serviceUrl)}: ${e.javaClass.simpleName}: ${e.message}")
            CasTicketMintResult.NetworkError(e.message ?: "统一认证异常")
        }
    }

    private fun isCasLoginRedirect(url: String): Boolean {
        val path = LoginTruthPolicy.pathOf(url).lowercase(Locale.US).trimEnd('/')
        return path == "/authserver/login" || path.endsWith("/authserver/login") ||
            path == "/cas/login" || path.endsWith("/cas/login")
    }

    private val casLoginEndpoint: String
        get() = casLoginBaseOverride?.trimEnd('/') ?: GdouSyncScript.URL_AUTH_SERVER

    private fun ensureWfwJwProxyCookies() {
        cookieStore.saveResponseCookies(
            "$wfwRootUrl/",
            listOf(
                "urlss=\"https://jw.gdou.edu.cn/\"; Path=/; Secure",
                "urlss_jw=\"https://jw.gdou.edu.cn/\"; Path=/; Secure"
            )
        )
    }

    /**
     * 统一分页抓取（fail-closed）：
     * - 后续页失败/空页/非 JSON → Failure，绝不返回半套；
     * - 缺少 totalResult 时不得拿首页条数当总数提前 break；必须按 totalPage 抓满，且 totalPage 超过 cap 视为不完整；
     * - totalResult 与已返回条数矛盾（首页就超过、翻页中超过、最终不等）→ Failure。
     * 既有测试契约：失败消息含“分页数据”，正常单页（totalResult=0 或 items=[]）、数组响应保持成功。
     */
    suspend fun fetchPaginatedJwItems(
        channel: SyncChannel,
        ep: String,
        buildFormForPage: (Int) -> String,
        maxPages: Int,
        fallbackHint: String
    ): PaginatedOutcome {
        val cap = maxPages.coerceIn(1, 20)
        val resp1 = executeHttp(
            urlStr = buildJwUrl(channel, ep),
            method = "POST",
            channel = channel,
            formBody = buildFormForPage(1),
            expectJson = true
        )
        val trimmed1 = resp1.body.trim()
        var analysis1: GdouSyncHtmlParser.HtmlPageAnalysis? = null
        fun pageAnalysis1(): GdouSyncHtmlParser.HtmlPageAnalysis =
            analysis1 ?: GdouSyncHtmlParser.analyzeHtmlPage(resp1.body, fallbackHint).also { analysis1 = it }
        if (isAuthExpiredHttpOutcome(resp1) { pageAnalysis1() }) {
            return PaginatedOutcome(
                ok = false,
                status = resp1.statusCode,
                items = emptyList(),
                totalResult = 0,
                hasTotalResult = false,
                authExpired = true,
                isMfa = resp1.isMfa,
                isWebVpnDenied = resp1.isWebVpnDenied,
                resumeUrl = resp1.finalUrl,
                htmlHint = "登录状态已过期，请重新登录"
            )
        }
        if (resp1.networkError) {
            return PaginatedOutcome(
                ok = false,
                status = 0,
                items = emptyList(),
                totalResult = 0,
                hasTotalResult = false,
                networkError = true
            )
        }
        if (resp1.statusCode !in 200..299 || !(trimmed1.startsWith("{") || trimmed1.startsWith("["))) {
            val page = if (trimmed1.isNotEmpty()) pageAnalysis1() else null
            val eval = page?.evalIntercept == true
            val exp = !eval && page?.authExpired == true
            return PaginatedOutcome(
                ok = false,
                status = resp1.statusCode,
                items = emptyList(),
                totalResult = 0,
                hasTotalResult = false,
                authExpired = exp,
                resumeUrl = resp1.finalUrl,
                isEvalIntercept = eval,
                htmlHint = page?.hint.orEmpty()
            )
        }

        val parsed1 = try { json.parseToJsonElement(trimmed1) } catch (_: Exception) { null }
            ?: return PaginatedOutcome(false, resp1.statusCode, emptyList(), 0, false, htmlHint = pageAnalysis1().hint)

        val meta1 = extractJsonPageMeta(parsed1)
        val firstItems = meta1.first
        val totalPage = meta1.totalPage
        val totalResult = meta1.totalResult
        val hasTotalResult = meta1.hasTotalResult
        val allItems = firstItems.toMutableList()

        fun failPagination(message: String): PaginatedOutcome = PaginatedOutcome(
            ok = false,
            status = resp1.statusCode,
            items = emptyList(),
            totalResult = totalResult,
            hasTotalResult = hasTotalResult,
            htmlHint = message
        )

        // 顶层数组就是一份完整列表（既有契约），不要求分页字段。
        if (meta1.isBareArray) {
            return PaginatedOutcome(
                ok = true,
                status = resp1.statusCode,
                items = allItems,
                totalResult = allItems.size,
                hasTotalResult = false
            )
        }
        // 对象既没有 totalResult 也没有 totalPage，却返回了非空 items：无法证明只有这一页，
        // 不能把未知页面当成完整全量（SYNC-05 的第二道缺口）。
        if (!hasTotalResult && !meta1.hasTotalPage && firstItems.isNotEmpty()) {
            return failPagination("分页数据不完整（响应缺少 totalPage/totalResult，无法确认分页完整性），本次未覆盖本地数据，请稍后重试")
        }
        if (totalPage > cap) {
            return failPagination("分页数据不完整（共 $totalPage 页，超过单次上限 $cap 页），本次未覆盖本地数据，请稍后重试")
        }
        if (hasTotalResult && totalResult < 0) {
            return failPagination("分页数据异常（totalResult 为负），本次未覆盖本地数据，请稍后重试")
        }
        if (hasTotalResult && totalResult < allItems.size) {
            return failPagination("分页数据异常（totalResult=$totalResult 小于已返回 ${allItems.size} 条），本次未覆盖本地数据，请稍后重试")
        }
        if (hasTotalResult && totalPage > 1 && totalResult == 0) {
            return failPagination("分页数据异常（totalPage=$totalPage 但 totalResult=0），本次未覆盖本地数据，请稍后重试")
        }
        if (totalPage > 1) {
            for (pageNo in 2..totalPage) {
                currentCoroutineContext().ensureActive()
                val respN = executeHttp(
                    urlStr = buildJwUrl(channel, ep),
                    method = "POST",
                    channel = channel,
                    formBody = buildFormForPage(pageNo),
                    expectJson = true
                )
                val tN = respN.body.trim()
                var analysisN: GdouSyncHtmlParser.HtmlPageAnalysis? = null
                fun pageAnalysisN(): GdouSyncHtmlParser.HtmlPageAnalysis =
                    analysisN ?: GdouSyncHtmlParser.analyzeHtmlPage(respN.body, fallbackHint).also { analysisN = it }
                if (isAuthExpiredHttpOutcome(respN) { pageAnalysisN() }) {
                    return PaginatedOutcome(
                        ok = false,
                        status = respN.statusCode,
                        items = emptyList(),
                        totalResult = totalResult,
                        hasTotalResult = hasTotalResult,
                        authExpired = true,
                        isMfa = respN.isMfa,
                        isWebVpnDenied = respN.isWebVpnDenied,
                        resumeUrl = respN.finalUrl,
                        htmlHint = "登录状态已过期，请重新登录"
                    )
                }
                if (respN.networkError) {
                    return PaginatedOutcome(
                        ok = false,
                        status = 0,
                        items = emptyList(),
                        totalResult = totalResult,
                        hasTotalResult = hasTotalResult,
                        networkError = true,
                        htmlHint = "分页数据获取中断，请稍后重试"
                    )
                }
                if (respN.statusCode !in 200..299 || !(tN.startsWith("{") || tN.startsWith("["))) {
                    val page = if (tN.isNotEmpty()) pageAnalysisN() else null
                    val evalN = page?.evalIntercept == true
                    val expN = !evalN && page?.authExpired == true
                    return PaginatedOutcome(
                        ok = false,
                        status = respN.statusCode,
                        items = emptyList(),
                        totalResult = totalResult,
                        hasTotalResult = hasTotalResult,
                        authExpired = expN,
                        isMfa = respN.isMfa,
                        isWebVpnDenied = respN.isWebVpnDenied,
                        resumeUrl = respN.finalUrl,
                        isEvalIntercept = evalN,
                        htmlHint = when {
                            evalN -> page?.hint.orEmpty()
                            expN -> "登录状态已过期，请重新登录"
                            respN.statusCode !in 200..299 ->
                                "分页数据获取失败（HTTP ${respN.statusCode}），本次未覆盖本地数据，请稍后重试"
                            tN.isNotEmpty() -> page?.hint.orEmpty()
                            else -> "分页数据为空"
                        }
                    )
                }
                val parsedN = try { json.parseToJsonElement(tN) } catch (_: Exception) { null }
                    ?: return PaginatedOutcome(
                        ok = false,
                        status = respN.statusCode,
                        items = emptyList(),
                        totalResult = totalResult,
                        hasTotalResult = hasTotalResult,
                        htmlHint = pageAnalysisN().hint
                    )
                val pageItems = extractJsonPageMeta(parsedN).first
                if (pageItems.isEmpty()) {
                    return PaginatedOutcome(
                        ok = false,
                        status = respN.statusCode,
                        items = emptyList(),
                        totalResult = totalResult,
                        hasTotalResult = hasTotalResult,
                        htmlHint = "分页数据不完整（已获取 ${allItems.size}/$totalResult 条），本次未覆盖本地数据"
                    )
                }
                allItems.addAll(pageItems)
                if (hasTotalResult) {
                    if (allItems.size > totalResult) {
                        return failPagination(
                            "分页数据异常（已获取 ${allItems.size} 条，超过 totalResult=$totalResult），本次未覆盖本地数据，请稍后重试"
                        )
                    }
                    if (allItems.size == totalResult) break
                }
            }
        }
        // 任何一页失败/缺页/总数矛盾都不允许以 ok=true 返回「半套数据」，否则调用方会用不完整列表整体覆盖本地历史成绩/考试。
        if (hasTotalResult && allItems.size != totalResult) {
            return PaginatedOutcome(
                ok = false,
                status = resp1.statusCode,
                items = emptyList(),
                totalResult = totalResult,
                hasTotalResult = hasTotalResult,
                htmlHint = "分页数据不完整（已获取 ${allItems.size}/$totalResult 条），本次未覆盖本地数据，请稍后重试"
            )
        }
        return PaginatedOutcome(
            ok = true,
            status = resp1.statusCode,
            items = allItems,
            totalResult = totalResult,
            hasTotalResult = hasTotalResult
        )
    }

    private fun drainStreamQuietly(conn: HttpURLConnection, statusCode: Int) {
        try {
            val s = if (statusCode in 200..399) conn.inputStream else conn.errorStream
            s?.use { input ->
                val buf = ByteArray(1024)
                var readTotal = 0
                while (readTotal < 16_384) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    readTotal += n
                }
            }
        } catch (_: Throwable) {}
    }

    private fun extractSetCookieHeaders(conn: HttpURLConnection): List<String> {
        val out = mutableListOf<String>()
        conn.headerFields?.forEach { (k, vals) ->
            if (k != null && k.equals("Set-Cookie", ignoreCase = true) && vals != null) {
                out.addAll(vals)
            }
        }
        return out
    }

    private fun readResponseBody(conn: HttpURLConnection, statusCode: Int): String {
        val rawStream = try {
            if (statusCode in 200..399) conn.inputStream else conn.errorStream
        } catch (_: Exception) {
            null
        } ?: return ""
        val isGzip = conn.contentEncoding.orEmpty().equals("gzip", ignoreCase = true)
        val bos = ByteArrayOutputStream()
        rawStream.use { raw ->
            val readFrom: (java.io.InputStream) -> Unit = { input ->
                val buf = ByteArray(8192)
                var total = 0
                val maxBytes = 4 * 1024 * 1024
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) break
                    bos.write(buf, 0, n)
                }
            }
            if (isGzip) GZIPInputStream(raw).use(readFrom) else readFrom(raw)
        }
        return bos.toString(Charsets.UTF_8.name())
    }

    private fun resolveRedirectUrl(baseUrl: String, location: String): String {
        return try {
            URI(baseUrl).resolve(location).toString()
        } catch (_: Exception) {
            location
        }
    }

    private fun normalizeGdouRedirectUrl(url: String, channel: SyncChannel): String {
        // 1. Upgrade cleartext http://*.gdou.edu.cn -> https://*.gdou.edu.cn
        val upgraded = GdouJsBridge.upgradeGdouHttpToHttps(url) ?: url
        // 2. Normalize WebVPN /http/<auth_hex>/authserver/ -> /https/<auth_hex>/authserver/ and keep bare jw redirects inside WebVPN
        val authHttpPrefix = "$webVpnRootUrl/http/${GdouSyncScript.WEBVPN_AUTH_HEX}/"
        if (upgraded.startsWith(authHttpPrefix, ignoreCase = true)) {
            return "$webVpnRootUrl/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/" +
                upgraded.substring(authHttpPrefix.length)
        }
        if (channel == SyncChannel.WEBVPN) {
            val jwPrefix = "https://jw.gdou.edu.cn"
            if (upgraded.equals(jwPrefix, ignoreCase = true)) {
                return "$webVpnRootUrl/https/${GdouSyncScript.WEBVPN_JW_HEX}/"
            }
            if (upgraded.startsWith("$jwPrefix/", ignoreCase = true)) {
                return "$webVpnRootUrl/https/${GdouSyncScript.WEBVPN_JW_HEX}" + upgraded.substring(jwPrefix.length)
            }
        }
        // 3. On WFW_LEGACY, keep every jw.gdou.edu.cn redirect inside wfw root so Path=/sso & Path=/ JSESSIONID cookies stay valid off-campus!
        if (channel == SyncChannel.WFW_LEGACY) {
            val jwPrefix = "https://jw.gdou.edu.cn"
            if (upgraded.equals(jwPrefix, ignoreCase = true)) {
                return "$wfwRootUrl/"
            }
            if (upgraded.startsWith("$jwPrefix/", ignoreCase = true)) {
                return wfwRootUrl + upgraded.substring(jwPrefix.length)
            }
            val wfwNestedPrefix = "$wfwRootUrl/https://jw.gdou.edu.cn"
            if (upgraded.startsWith("$wfwNestedPrefix/", ignoreCase = true)) {
                return wfwRootUrl + upgraded.substring(wfwNestedPrefix.length)
            }
        }
        return upgraded
    }

    companion object {
        const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
        private val TITLE_RE = GdouSyncHtmlParser.TITLE_RE
        private val WS_RE = GdouSyncHtmlParser.WS_RE
        private val CAS_TICKET_RE = Regex("""[?&]ticket=([^&#\s]+)""", RegexOption.IGNORE_CASE)
    }
}
