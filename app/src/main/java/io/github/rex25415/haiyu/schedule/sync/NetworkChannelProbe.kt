package io.github.rex25415.haiyu.schedule.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class CampusNetworkState {
    PROBING,
    ON_CAMPUS_DIRECT_READY,   // jw.gdou.edu.cn 直接可达（校园网环境）
    OFF_CAMPUS_ONLY,          // jw.gdou.edu.cn 不可直连，wfw.gdou.edu.cn 可达（校外流量/Wi-Fi）
    OFFLINE_OR_BLOCKED        // 两者均暂不可达（断网或校园网未认证）
}

data class NetworkProbeResult(
    val state: CampusNetworkState,
    val isOnWifi: Boolean,
    val jwLatencyMs: Long? = null,
    val wfwLatencyMs: Long? = null,
    val authLatencyMs: Long? = null
)

/**
 * 纯 Kotlin 探测协调器（无 Android 依赖）：同网络指纹在途单飞 + 启动代次保护 + 原子缓存。
 *
 * - 每个真正启动的探测取得递增 generation；仅“仍是最新 generation 且结束网络指纹==开始指纹”的结果可写缓存。
 * - 另一指纹启动新探测会让旧在途失效（从可复用集合移除），因此 A→B→A 即使最终指纹相同，旧 A 也不能覆盖新 A。
 * - 上一次探测完成/异常/取消后只按实例身份清理自己的 in-flight；旧探测不会误删新探测。
 * - 等待者只 await 共享 Deferred，取消自己不会取消 leader；leader 取消/异常时等待者按自身活跃状态重试。
 */
internal class NetworkProbeCoordinator(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class CacheEntry(
        val result: NetworkProbeResult,
        val atMs: Long,
        val signature: String
    )

    private data class Flight(
        val key: String,
        val generation: Long,
        val deferred: CompletableDeferred<NetworkProbeResult> = CompletableDeferred()
    )

    private val lock = Any()
    private val generationCounter = AtomicLong(0L)
    private val cache = AtomicReference<CacheEntry?>(null)
    private var activeFlight: Flight? = null

    fun hasCache(): Boolean = cache.get() != null

    /** 仅同步读取未过期缓存，不发请求、不创建 in-flight。时间/指纹/ignored-blocked 语义与原逻辑一致。 */
    fun freshCached(key: String, maxAgeMs: Long, nowMs: Long = clock()): NetworkProbeResult? {
        val entry = cache.get() ?: return null
        return if (
            NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = entry.result,
                cachedAtMs = entry.atMs,
                cachedSignature = entry.signature,
                currentSignature = key,
                nowMs = nowMs,
                maxAgeMs = maxAgeMs,
                ignoreBlocked = true
            )
        ) {
            entry.result
        } else {
            null
        }
    }

    /** 首帧快速判断专用：允许复用 OFFLINE_OR_BLOCKED，仅在确为同指纹且 OFF_CAMPUS_ONLY 时返回结果。 */
    fun cachedOffCampus(key: String, nowMs: Long = clock()): NetworkProbeResult? {
        val entry = cache.get() ?: return null
        val valid = NetworkChannelProbe.isCacheValidForNetwork(
            cachedResult = entry.result,
            cachedAtMs = entry.atMs,
            cachedSignature = entry.signature,
            currentSignature = key,
            nowMs = nowMs,
            maxAgeMs = 45_000L,
            ignoreBlocked = false
        )
        return entry.result.takeIf { valid && it.state == CampusNetworkState.OFF_CAMPUS_ONLY }
    }

    /**
     * `probeCached` 的纯协程核心：未强制刷新且缓存新鲜时直接返回；否则按 key 加入/启动单飞。
     * `forceRefresh` 绕过已完成的新鲜缓存，但仍可加入同 key 的在途共享探测。
     */
    suspend fun probeCached(
        key: String,
        maxAgeMs: Long,
        forceRefresh: Boolean,
        probe: suspend (generation: Long) -> NetworkProbeResult,
        stillOnSameNetwork: () -> Boolean
    ): NetworkProbeResult {
        if (!forceRefresh) {
            freshCached(key, maxAgeMs, clock())?.let { return it }
        }
        return probeNow(key, probe, stillOnSameNetwork)
    }

    /** 始终要求一次新探测（等同原公开 `probe(context)`），同 key 在途时同样共享。 */
    suspend fun probeNow(
        key: String,
        probe: suspend (generation: Long) -> NetworkProbeResult,
        stillOnSameNetwork: () -> Boolean
    ): NetworkProbeResult {
        while (true) {
            currentCoroutineContext().ensureActive()
            var newLeader: Flight? = null
            val flight = synchronized(lock) {
                val existing = activeFlight
                if (existing != null && existing.key == key) {
                    existing
                } else {
                    Flight(key, generationCounter.incrementAndGet()).also { created ->
                        activeFlight = created
                        newLeader = created
                    }
                }
            }
            val leader = newLeader
            if (leader != null) return runLeader(leader, probe, stillOnSameNetwork)
            try {
                return flight.deferred.await()
            } catch (e: CancellationException) {
                // 自己已被取消则按结构化并发传播；仅共享 leader 被取消时按活跃状态重新竞选。
                currentCoroutineContext().ensureActive()
            } catch (_: Throwable) {
                // 共享 leader 抛异常；它已清理 in-flight，本等待者自行重试。
            }
        }
    }

    private suspend fun runLeader(
        flight: Flight,
        probe: suspend (generation: Long) -> NetworkProbeResult,
        stillOnSameNetwork: () -> Boolean
    ): NetworkProbeResult {
        val result = try {
            val value = probe(flight.generation)
            currentCoroutineContext().ensureActive()
            value
        } catch (t: Throwable) {
            synchronized(lock) {
                if (activeFlight === flight) activeFlight = null
            }
            flight.deferred.completeExceptionally(t)
            throw t
        }

        val stillLatest = synchronized(lock) { generationCounter.get() == flight.generation }
        val sameNetwork = stillLatest && (
            try {
                stillOnSameNetwork()
            } catch (_: Throwable) {
                false
            }
        )
        val completedAtMs = clock()
        synchronized(lock) {
            if (activeFlight === flight) activeFlight = null
            if (generationCounter.get() == flight.generation && sameNetwork) {
                cache.set(CacheEntry(result, completedAtMs, flight.key))
            }
        }
        flight.deferred.complete(result)
        return result
    }
}

/**
 * 轻量级只读网络通道探测：
 * 并发发送轻量级 GET（仅读状态码与 Location 头、不拉正文、不自动重定向）检测
 * jw.gdou.edu.cn（教务入口）、authserver.gdou.edu.cn（统一认证）与 webvpn.gdou.edu.cn（校外 WebVPN，通常需校园网 / VPN 权限）
 * 真实可达性，避开部分教务网关对 HEAD 的 403/断连限制，并过滤未认证校园 Wi-Fi 劫持跳转。
 */
object NetworkChannelProbe {

    // 结果 / 时间 / 网络指纹 / 在途代次统一由纯 Kotlin 协调器维护，Android 指纹采集只留在外层。
    private val probeCoordinator = NetworkProbeCoordinator()

    fun formatNetworkSignature(
        networkHandle: String?,
        hasWifiOrEthernet: Boolean,
        hasCellular: Boolean,
        hasVpn: Boolean
    ): String = "${networkHandle.orEmpty()}|w=$hasWifiOrEthernet|c=$hasCellular|v=$hasVpn"

    fun isCacheValidForNetwork(
        cachedResult: NetworkProbeResult?,
        cachedAtMs: Long,
        cachedSignature: String?,
        currentSignature: String,
        nowMs: Long,
        maxAgeMs: Long = 45_000L,
        ignoreBlocked: Boolean = true
    ): Boolean {
        if (cachedResult == null || cachedSignature != currentSignature) return false
        if (ignoreBlocked && cachedResult.state == CampusNetworkState.OFFLINE_OR_BLOCKED) return false
        // 时钟回拨（nowMs 早于缓存写入时刻，如手动调早时间/自动校时回拨）时绝不能把旧探测当新鲜：
        // 否则 45 秒 TTL 会变成“直到时钟追上”，期间不重探、选错初始通道且不自动恢复校园网直连。
        if (nowMs < cachedAtMs) return false
        return nowMs - cachedAtMs < maxAgeMs
    }

    /**
     * 同步读取未过期的同网络指纹探测结果（0ms，不发起网络 IO），避免切页首帧闪现「探测中」。
     */
    fun getFreshCachedProbe(
        context: Context,
        maxAgeMs: Long = 45_000L
    ): NetworkProbeResult? {
        if (!probeCoordinator.hasCache()) return null
        val currentSig = currentNetworkSignature(context)
        return probeCoordinator.freshCached(currentSig, maxAgeMs, System.currentTimeMillis())
    }

    suspend fun probeCached(
        context: Context,
        maxAgeMs: Long = 45_000L,
        forceRefresh: Boolean = false
    ): NetworkProbeResult {
        val currentSig = currentNetworkSignature(context)
        return probeCoordinator.probeCached(
            key = currentSig,
            maxAgeMs = maxAgeMs,
            forceRefresh = forceRefresh,
            probe = { probeNetworkOnce(context) },
            stillOnSameNetwork = { currentNetworkSignature(context) == currentSig }
        )
    }

    fun classifyState(
        jwReachable: Boolean,
        wfwReachable: Boolean,
        authReachable: Boolean = true
    ): CampusNetworkState = when {
        jwReachable && authReachable -> CampusNetworkState.ON_CAMPUS_DIRECT_READY
        wfwReachable -> CampusNetworkState.OFF_CAMPUS_ONLY
        else -> CampusNetworkState.OFFLINE_OR_BLOCKED
    }

    /**
     * 过滤宿舍/公共 Wi-Fi 未认证劫持页（如 302 跳转到非 gdou.edu.cn 域名或内网认证 IP）及 404/407/5xx 异常。
     */
    fun isValidProbeResponse(statusCode: Int, locationHeader: String?): Boolean {
        if (statusCode !in 200..399 && statusCode != 401 && statusCode != 403) return false
        if (statusCode in 300..399 && !locationHeader.isNullOrBlank()) {
            val loc = locationHeader.trim()
            if (loc.startsWith("http://", ignoreCase = true) || loc.startsWith("https://", ignoreCase = true)) {
                val host = GdouSyncScript.extractHostLower(loc)
                if (host.isNotEmpty() && host != "gdou.edu.cn" && !host.endsWith(".gdou.edu.cn")) {
                    return false
                }
            }
        }
        return true
    }

    /**
     * 判断是否建议自动切换通道（纯函数，便于单元测试）
     * 返回 true 表示当前「校园网直连」不可达，应自动切到「校外 WebVPN」
     */
    fun shouldAutoFallbackToOffCampus(
        currentlyOffCampus: Boolean,
        state: CampusNetworkState
    ): Boolean {
        return !currentlyOffCampus && state == CampusNetworkState.OFF_CAMPUS_ONLY
    }

    /**
     * 当用户原本偏好「校园网直连」且此前仅做过临时降级时，一旦检测到当前已回到校园网且尚未登录，
     * 应自动恢复「校园网直连」。
     */
    fun shouldAutoRestoreOnCampus(
        userPrefersOffCampus: Boolean,
        currentlyOffCampus: Boolean,
        state: CampusNetworkState,
        isLoggedIntoJw: Boolean
    ): Boolean {
        return !userPrefersOffCampus &&
            currentlyOffCampus &&
            !isLoggedIntoJw &&
            state == CampusNetworkState.ON_CAMPUS_DIRECT_READY
    }

    private data class ProbeOutcome(
        val latencyMs: Long?,
        val timedOut: Boolean,
        val tcpConnectTimedOut: Boolean = false
    )

    /**
     * 校外网络 SYN 丢包触发 TCP 建连超时且校外通道（webvpn）快速响应（<600ms）时无需二次等待，直接秒切校外；
     * 若 TCP 建连成功但读超时/连接重置（典型如学校 jw.gdou.edu.cn 负载均衡单后端节点无响应），或整体链路偏慢，
     * 必须允许带 Connection: close 复测避开坏节点，防止把校园网误判为仅校外可用。
     */
    fun shouldRetryJw(
        jwTimedOut: Boolean,
        wfwLatencyMs: Long?,
        jwTcpConnectTimedOut: Boolean = jwTimedOut
    ): Boolean {
        if (!jwTcpConnectTimedOut) return true
        return !jwTimedOut || wfwLatencyMs == null || wfwLatencyMs >= 600L
    }

    suspend fun probe(context: Context): NetworkProbeResult {
        val currentSig = currentNetworkSignature(context)
        return probeCoordinator.probeNow(
            key = currentSig,
            probe = { probeNetworkOnce(context) },
            stillOnSameNetwork = { currentNetworkSignature(context) == currentSig }
        )
    }

    /** 单次真实网络探测；不碰缓存/在途表（由 [probeCoordinator] 在外层统一提交与代次判定）。 */
    private suspend fun probeNetworkOnce(context: Context): NetworkProbeResult = withContext(Dispatchers.IO) {
        val isWifi = isWifiConnected(context)
        val cellularOnly = isCellularOnly(context)
        // On pure 4G/5G cellular (no Wi-Fi/Ethernet/VPN), jw.gdou.edu.cn cannot be reached directly:
        // skip the 1s+ TCP SYN blackhole wait entirely and probe only off-campus WebVPN + authserver!
        val jwFirstDeferred = if (cellularOnly) null else async { probeReachability(GdouSyncScript.URL_ON_CAMPUS, 1000, 1300) }
        val authFirstDeferred = async { probeReachability(GdouSyncScript.URL_AUTH_SERVER, 1100, 1400) }
        val wfwFirstDeferred = async { probeReachability(GdouSyncScript.URL_OFF_CAMPUS, 1200, 1500) }
        val jwFirst = jwFirstDeferred?.await() ?: ProbeOutcome(latencyMs = null, timedOut = true, tcpConnectTimedOut = true)
        val authFirst = authFirstDeferred.await()
        val wfwFirst = wfwFirstDeferred.await()

        val wfwRetryDeferred = if (wfwFirst.latencyMs == null) {
            async {
                probeReachability(GdouSyncScript.URL_OFF_CAMPUS, 1800, 2000).latencyMs
                    ?: probeReachability(GdouSyncScript.URL_WEBVPN_CAS_LOGIN, 1800, 2000).latencyMs
            }
        } else {
            null
        }
        val jwRetryDeferred = if (
            !cellularOnly &&
            jwFirst.latencyMs == null &&
            shouldRetryJw(jwFirst.timedOut, wfwFirst.latencyMs, jwFirst.tcpConnectTimedOut)
        ) {
            async {
                val retry1 = probeReachability(GdouSyncScript.URL_ON_CAMPUS, 1100, 1300)
                if (retry1.latencyMs != null) {
                    retry1.latencyMs
                } else if (!retry1.tcpConnectTimedOut) {
                    // TCP handshake succeeded (on campus), retry once more with a fresh socket to dodge bad ADC node
                    probeReachability(GdouSyncScript.URL_ON_CAMPUS, 1200, 1400).latencyMs
                } else {
                    null
                }
            }
        } else {
            null
        }
        val authRetryDeferred = if (
            authFirst.latencyMs == null &&
            (jwFirst.latencyMs != null || wfwFirst.latencyMs != null || !jwFirst.timedOut || !wfwFirst.timedOut)
        ) {
            async { probeReachability(GdouSyncScript.URL_AUTH_SERVER, 1500, 1800).latencyMs }
        } else {
            null
        }

        val wfwMs = wfwFirst.latencyMs ?: wfwRetryDeferred?.await()
        val jwMs = jwFirst.latencyMs ?: jwRetryDeferred?.await()
        val authMs = authFirst.latencyMs ?: authRetryDeferred?.await()

        val result = NetworkProbeResult(
            state = classifyState(
                jwReachable = jwMs != null,
                wfwReachable = wfwMs != null,
                authReachable = authMs != null
            ),
            isOnWifi = isWifi,
            jwLatencyMs = jwMs,
            wfwLatencyMs = wfwMs,
            authLatencyMs = authMs
        )
        result
    }

    /**
     * 纯蜂窝移动网络判定（仅蜂窝、无 Wi-Fi / 以太网 / VPN）：
     * 物理上绝不可能直连校内 jw.gdou.edu.cn，可直接 0 延迟切校外通道，省去 1–10s 无效超时。
     */
    fun isCellularOnly(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            classifyCellularOnly(
                hasWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            )
        } catch (_: Exception) {
            false
        }
    }

    fun classifyCellularOnly(
        hasWifiOrEthernet: Boolean,
        hasCellular: Boolean,
        hasVpn: Boolean
    ): Boolean = hasCellular && !hasWifiOrEthernet && !hasVpn

    fun shouldPreferOffCampusImmediately(context: Context): Boolean {
        if (isCellularOnly(context)) return true
        if (!probeCoordinator.hasCache()) return false
        val currentSig = currentNetworkSignature(context)
        return probeCoordinator.cachedOffCampus(currentSig, System.currentTimeMillis()) != null
    }

    private fun currentNetworkSignature(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return formatNetworkSignature(null, hasWifiOrEthernet = false, hasCellular = false, hasVpn = false)
            val activeNet = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(activeNet)
                ?: return formatNetworkSignature(activeNet?.toString(), hasWifiOrEthernet = false, hasCellular = false, hasVpn = false)
            formatNetworkSignature(
                networkHandle = activeNet?.toString(),
                hasWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            )
        } catch (_: Exception) {
            formatNetworkSignature(null, hasWifiOrEthernet = false, hasCellular = false, hasVpn = false)
        }
    }

    private fun isWifiConnected(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun probeReachability(
        urlStr: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): ProbeOutcome {
        val start = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        var connectCompleted = false
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/128.0.0.0 Mobile Safari/537.36"
                )
                setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
            }
            conn.connect()
            connectCompleted = true
            val code = conn.responseCode
            val loc = conn.getHeaderField("Location")
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val sanitizedLoc = sanitizeUrlForLog(loc.orEmpty())
            if (isValidProbeResponse(code, loc)) {
                safeLog(false, "probe ok $urlStr code=$code loc=$sanitizedLoc (${elapsed}ms)")
                ProbeOutcome(latencyMs = elapsed, timedOut = false, tcpConnectTimedOut = false)
            } else {
                safeLog(true, "probe rejected $urlStr code=$code loc=$sanitizedLoc (${elapsed}ms)")
                ProbeOutcome(latencyMs = null, timedOut = false, tcpConnectTimedOut = false)
            }
        } catch (e: SocketTimeoutException) {
            val phase = if (connectCompleted) "read" else "connect"
            safeLog(true, "probe $phase timeout $urlStr (${connectTimeoutMs}/${readTimeoutMs}ms): ${e.message}")
            ProbeOutcome(latencyMs = null, timedOut = true, tcpConnectTimedOut = !connectCompleted)
        } catch (e: Exception) {
            safeLog(true, "probe fail $urlStr (connected=$connectCompleted): ${e.javaClass.simpleName}: ${e.message}")
            ProbeOutcome(latencyMs = null, timedOut = false, tcpConnectTimedOut = false)
        } finally {
            conn?.disconnect()
        }
    }

    private fun safeLog(warn: Boolean, msg: String) {
        try {
            if (warn) {
                android.util.Log.w("NetworkChannelProbe", msg)
            } else {
                android.util.Log.d("NetworkChannelProbe", msg)
            }
        } catch (_: Throwable) {
        }
    }
}
