package io.github.rex25415.haiyu.schedule.sync

import android.content.Context
import io.github.rex25415.haiyu.schedule.model.ClassroomSlotStatus
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

enum class SyncChannel(val id: String, val label: String) {
    WEBVPN("webvpn", "校外 WebVPN"),
    ON_CAMPUS("campus", "校园网直连"),
    WFW_LEGACY("wfw", "校外兼容通道 (wfw)");

    val isOffCampus: Boolean get() = this != ON_CAMPUS

    fun baseJwUrl(customOverride: String? = null): String {
        if (!customOverride.isNullOrBlank()) return customOverride.trimEnd('/')
        return when (this) {
            WEBVPN -> "https://webvpn.gdou.edu.cn/https/${GdouSyncScript.WEBVPN_JW_HEX}"
            ON_CAMPUS -> "https://jw.gdou.edu.cn"
            WFW_LEGACY -> "https://wfw.gdou.edu.cn"
        }
    }

    fun authStartUrl(): String = when (this) {
        WEBVPN -> GdouSyncScript.URL_DIRECT_CAS_WEBVPN
        ON_CAMPUS -> GdouSyncScript.URL_ON_CAMPUS
        WFW_LEGACY -> GdouSyncScript.URL_DIRECT_CAS_WFW
    }

    fun jwEntryUrl(): String = when (this) {
        WEBVPN -> GdouSyncScript.URL_WEBVPN_JW_ENTRY
        ON_CAMPUS -> GdouSyncScript.URL_ON_CAMPUS
        WFW_LEGACY -> GdouSyncScript.URL_WFW_JW_ENTRY
    }

    companion object {
        fun preferredOffCampus(preferLegacyWfw: Boolean): SyncChannel =
            if (preferLegacyWfw) WFW_LEGACY else WEBVPN
    }
}

data class DiscoveredMenuEndpoints(
    val gradeEps: List<String> = emptyList(),
    val examEps: List<String> = emptyList(),
    val levelExamEps: List<String> = emptyList(),
    val scheduleIndexEps: List<String> = emptyList(),
    val scheduleDataEps: List<String> = emptyList(),
    val dynamicLinks: List<DynamicMenuEntry> = emptyList()
)

data class DynamicMenuEntry(
    val code: String,
    val path: String,
    val title: String
)

sealed class SessionCheckResult {
    data class Ready(
        val channel: SyncChannel,
        val menuEndpoints: DiscoveredMenuEndpoints,
        val latencyMs: Long
    ) : SessionCheckResult()

    data class NeedsAuth(
        val channel: SyncChannel,
        val resumeUrl: String,
        val reason: String,
        val isMfa: Boolean = false,
        val isWebVpnDenied: Boolean = false
    ) : SessionCheckResult()

    data class NetworkError(
        val channel: SyncChannel,
        val message: String
    ) : SessionCheckResult()
}

data class SyncedCoursesNativeResult(
    val courses: List<CourseItem>,
    val practiceCourses: List<PracticeCourseItem>,
    val startDate: String?,
    val totalWeeks: Int,
    val detectedCampusId: String
)

data class SyncedGradesNativeResult(
    val grades: List<GradeItem>,
    val levelExams: List<LevelExamItem>
)

data class EmptyClassroomQueryNativeResult(
    val rooms: List<EmptyClassroomItem>,
    val summary: String
)

data class RoomDayScheduleNativeResult(
    val campusLabel: String,
    val building: String,
    val roomName: String,
    val weekNumber: Int,
    val dayOfWeek: Int,
    val seats: String,
    val roomType: String,
    val slots: List<ClassroomSlotStatus>
)

sealed class NativeCallResult<out T> {
    data class Success<T>(val data: T) : NativeCallResult<T>()
    data class AuthExpired(
        val resumeUrl: String,
        val message: String,
        val isMfa: Boolean = false,
        val isWebVpnDenied: Boolean = false
    ) : NativeCallResult<Nothing>()
    data class EvalIntercept(val message: String) : NativeCallResult<Nothing>()
    data class Failure(val message: String, val isNetworkError: Boolean = false) : NativeCallResult<Nothing>()
}

data class FullSyncNativeOutcome(
    val coursesResult: NativeCallResult<SyncedCoursesNativeResult>? = null,
    val gradesResult: NativeCallResult<SyncedGradesNativeResult>? = null,
    val examsResult: NativeCallResult<List<ExamItem>>? = null,
    val summaryText: String = "",
    val errorText: String? = null,
    val authExpired: NativeCallResult.AuthExpired? = null,
    val evalInterceptMessage: String? = null
)

data class CourseRefreshDiffSummary(
    val hasChanges: Boolean,
    val addedCount: Int = 0,
    val adjustedCount: Int = 0,
    val removedCount: Int = 0,
    val changedCourseNames: List<String> = emptyList(),
    val message: String
)

sealed class QuickRefreshNativeOutcome {
    data class Success(
        val channel: SyncChannel,
        val courses: List<CourseItem>,
        val practiceCourses: List<PracticeCourseItem>,
        val startDate: String?,
        val totalWeeks: Int,
        val termLabel: String,
        val yearCode: String,
        val semesterCode: String,
        val detectedCampusId: String,
        val summary: String
    ) : QuickRefreshNativeOutcome()

    data class NeedsLogin(
        val channel: SyncChannel,
        val resumeUrl: String,
        val reason: String,
        val isMfa: Boolean = false,
        val isWebVpnDenied: Boolean = false
    ) : QuickRefreshNativeOutcome()

    data class Error(val message: String, val isEvalIntercept: Boolean = false) : QuickRefreshNativeOutcome()
}

/**
 * 最近一次同步引擎执行的纯脱敏诊断快照（仅记录动作名、通道、耗时与错误分类，严禁含学号/姓名/Cookie）。
 */
data class SyncDiagnosticSnapshot(
    val action: String = "",
    val channelLabel: String = "",
    val durationMs: Long = 0L,
    val ok: Boolean = true,
    val detail: String = "",
    val recordedAtMs: Long = 0L
)

/**
 * 广东海洋大学纯 Kotlin 原生 HTTPS 同步引擎：
 * - 零常驻 WebView、零 374KB WebVPN main.js、零 65KB JS 字符串注入、零 Prototype.js 兼容坑。
 * - 直接共享 Android CookieManager（含 WebVPN 的 HttpOnly wengine_vpn_ticket、正方 JSESSIONID 与 CAS CASTGC），
 *   通过 Android 内置 OkHttp-backed HttpsURLConnection + Coroutines 并发直取正方教务 JSON。
 * - 支持自动无头 CAS 302 续期（仅在真遇密码表单/验证码/MFA/denied 时返回 NeedsAuth 唤醒一次性认证沙盒）。
 */
class GdouNativeSyncEngine(
    private val cookieStore: GdouCookieStore = AndroidWebViewCookieStore(),
    private val customBaseUrlOverride: String? = null,
    private val allowLoopbackForTest: Boolean = false,
    private val casLoginBaseOverride: String? = null,
    private val webVpnHostOverride: String? = null,
    private val wfwHostOverride: String? = null,
    private val warmEndpointStore: SyncWarmEndpointStore? = null,
    /** 仅单测：替代 NetworkChannelProbe.probe/probeCached（JVM 单测无法构造真实 Android 网络栈）。 */
    private val quickRefreshProbeOverrideForTest: (suspend (Context) -> NetworkProbeResult)? = null
) {

    private sealed class CasTicketMintResult {
        data class Ticket(val ticket: String, val redirectLocation: String) : CasTicketMintResult()
        data class Mfa(val mfaUrl: String) : CasTicketMintResult()
        object NeedsLogin : CasTicketMintResult()
        data class NetworkError(val message: String) : CasTicketMintResult()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val menuCache = ConcurrentHashMap<SyncChannel, DiscoveredMenuEndpoints>()
    private val termOptionsCache = ConcurrentHashMap<SyncChannel, Pair<Long, TermOptionsPayload>>()
    private val semesterInfoCache = ConcurrentHashMap<String, Pair<Long, Pair<String?, Int>>>()
    private val workingGradeEpCache = ConcurrentHashMap<SyncChannel, String>()
    private val workingExamEpCache = ConcurrentHashMap<SyncChannel, String>()
    private val emptyRoomCtxCache = ConcurrentHashMap<String, Pair<Long, EmptyRoomCtx>>()
    private val emptyRoomQueryCache = ConcurrentHashMap<String, Pair<Long, Map<String, EmptyClassroomItem>>>()
    private val lastVerifiedAt = ConcurrentHashMap<SyncChannel, Long>()
    private val lastVerifiedLatencyMs = ConcurrentHashMap<SyncChannel, Long>()
    // 会话代次：退出登录/清缓存时 +1；在途请求回来发现代次变了就不得再写回 Cookie 或继续翻页。
    private val sessionEpoch = AtomicLong(0L)
    // 单飞（共享 in-flight 结果，而不是失败后让后来者再排队重试）：同一通道的“学年学期选项 / 菜单发现 /
    // 非强制会话校验”同一时刻只让一个调用真正发包，其余并发调用（如 prefetch 与手动点击、初始校验与刷新）
    // 直接复用这同一个结果（成功或失败都共享，避免网络故障时被 mutex 串成多次超时）。
    private val optionsFlights = ConcurrentHashMap<SyncChannel, CompletableDeferred<NativeCallResult<TermOptionsPayload>>>()
    private val menuFlights = ConcurrentHashMap<SyncChannel, CompletableDeferred<DiscoveredMenuEndpoints>>()
    private val verifyFlights = ConcurrentHashMap<SyncChannel, CompletableDeferred<SessionCheckResult>>()
    // 轻量遥测：累计真实网络请求次数（含重试与 CAS 换票；供单次操作前后差值与诊断/基准使用）。
    private val httpRequestCounter = AtomicInteger(0)
    @Volatile
    var lastPerfProfile: SyncPerfProfile? = null
        private set
    @Volatile
    var lastReadyChannel: SyncChannel? = null
        private set

    fun formatLastPerfProfileBrief(): String? = formatSyncPerfProfile(lastPerfProfile)

    private fun recordPerfProfile(
        action: String,
        channel: SyncChannel,
        startMs: Long,
        requestStart: Int,
        phases: Map<String, Long>
    ) {
        val now = System.currentTimeMillis()
        lastPerfProfile = SyncPerfProfile(
            action = action,
            channelLabel = channel.label,
            totalMs = (now - startMs).coerceAtLeast(1L),
            phasesMs = phases.toMap(),
            requestCount = (httpRequestCounter.get() - requestStart).coerceAtLeast(0),
            recordedAtMs = now
        )
    }

    /**
     * 通用单飞：同通道并发调用共享一个 in-flight 结果。
     * - leader 正常完成（含失败的结果对象，如 NeedsAuth/NetworkError）→ 所有等待者拿同一结果，不会重复发包；
     * - leader 被取消或抛异常 → 等待者如果自身仍活跃，会重新尝试成为 leader 自己执行，避免被别人的取消误伤。
     */
    private suspend fun <T> singleFlight(
        flights: ConcurrentHashMap<SyncChannel, CompletableDeferred<T>>,
        channel: SyncChannel,
        block: suspend () -> T
    ): T {
        while (true) {
            val mine = CompletableDeferred<T>()
            val existing = flights.putIfAbsent(channel, mine)
            if (existing != null) {
                try {
                    return existing.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // 自身被取消：照常传播；若只是 leader 被取消（本协程仍活跃），重新抢当 leader。
                    currentCoroutineContext().ensureActive()
                    flights.remove(channel, existing)
                    continue
                } catch (_: Throwable) {
                    // leader 抛了普通异常：本轮不可复用，自己重试。
                    flights.remove(channel, existing)
                    continue
                }
            }
            try {
                val result = block()
                mine.complete(result)
                return result
            } catch (e: Throwable) {
                mine.completeExceptionally(e)
                throw e
            } finally {
                flights.remove(channel, mine)
            }
        }
    }

    /**
     * 判断指定通道的登录会话在内存缓存期内（90 秒）是否已校验就绪（0ms 同步查询，避免切页首帧闪烁）。
     */
    fun isSessionWarm(channel: SyncChannel, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (menuCache[channel] == null) return false
        val verifiedTs = lastVerifiedAt[channel] ?: return false
        return nowMs - verifiedTs < 90_000L
    }

    fun getWarmSessionLatencyMs(channel: SyncChannel): Long? = lastVerifiedLatencyMs[channel]
    @Volatile
    var lastDiagnostic: SyncDiagnosticSnapshot? = null
        private set

    private fun recordDiagnostic(action: String, channel: SyncChannel, startMs: Long, ok: Boolean, detail: String) {
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        lastDiagnostic = SyncDiagnosticSnapshot(
            action = action,
            channelLabel = channel.label,
            durationMs = elapsed,
            ok = ok,
            detail = detail.trim().take(120),
            recordedAtMs = System.currentTimeMillis()
        )
    }

    fun formatLastDiagnosticBrief(): String? {
        val snap = lastDiagnostic ?: return null
        if (snap.action.isBlank()) return null
        val statusTag = if (snap.ok) "正常" else "异常"
        return buildString {
            append("${snap.action}（${snap.channelLabel} · ${snap.durationMs}ms · $statusTag）")
            if (snap.detail.isNotBlank()) append("：${snap.detail}")
        }
    }

    private data class HttpOutcome(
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

    private data class PaginatedOutcome(
        val ok: Boolean,
        val status: Int,
        val items: List<JsonObject>,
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

    fun invalidateSessionCache(channel: SyncChannel? = null) {
        if (channel == null) {
            menuCache.clear()
            termOptionsCache.clear()
            semesterInfoCache.clear()
            workingGradeEpCache.clear()
            workingExamEpCache.clear()
            emptyRoomCtxCache.clear()
            emptyRoomQueryCache.clear()
            lastVerifiedAt.clear()
            lastVerifiedLatencyMs.clear()
            lastReadyChannel = null
            warmEndpointStore?.clear(null)
        } else {
            menuCache.remove(channel)
            termOptionsCache.remove(channel)
            workingGradeEpCache.remove(channel)
            workingExamEpCache.remove(channel)
            warmEndpointStore?.clear(channel)
            val prefix = "${channel.name}|"
            semesterInfoCache.keys.removeIf { it.startsWith(prefix) }
            emptyRoomCtxCache.keys.removeIf { it.startsWith(prefix) }
            emptyRoomQueryCache.keys.removeIf { it.startsWith(prefix) }
            lastVerifiedAt.remove(channel)
            lastVerifiedLatencyMs.remove(channel)
            if (lastReadyChannel == channel) lastReadyChannel = null
        }
    }

    fun getCachedMenuEndpoints(channel: SyncChannel): DiscoveredMenuEndpoints? = menuCache[channel]

    fun clearAllCookiesAndCache() {
        sessionEpoch.incrementAndGet()
        invalidateSessionCache()
        cookieStore.clearAll()
    }

    internal fun currentSessionEpoch(): Long = sessionEpoch.get()

    /**
     * 操作级会话代次：由顶层同步入口（syncModules / quickRefreshCourses / fetchAcademicOptions / 查空教室 等）
     * 写入协程上下文，操作内所有子协程、循环和 HTTP 调用共享同一个起始 epoch。
     * - 单次请求校验只能作废「退出时恰好已在途」的那一跳；
     * - 操作级校验保证退出登录后，同一操作后续的补发/翻页/重试/候选端点请求也立即作废，
     *   不会重新抓取新的 sessionEpoch 继续发请求、写 Cookie 或提交已算好的结果；
     * - 嵌套入口复用外层元素，不重新捕获，避免外层操作被退出后内层调用又获得新代次。
     */
    private class SyncOperationEpoch(val epoch: Long) :
        AbstractCoroutineContextElement(SyncOperationEpoch) {
        companion object Key : CoroutineContext.Key<SyncOperationEpoch>
    }

    /** 取得当前操作代次；不在 [SyncOperationEpoch] 上下文中时退化为当前会话代次（便于单测直接调用内部实现）。 */
    private suspend fun operationEpoch(): Long =
        currentCoroutineContext()[SyncOperationEpoch]?.epoch ?: sessionEpoch.get()

    /**
     * 安装/复用操作级 epoch，并在操作返回前再次确认代次未变：退出登录（clearAllCookiesAndCache）后，
     * 即使结果已经算好，也返回 [onAborted] 指定的“已取消”结果，绝不把旧账号数据交给上层落库。
     */
    private suspend fun <T> runSyncOperation(onAborted: () -> T, block: suspend () -> T): T {
        val existing = currentCoroutineContext()[SyncOperationEpoch]
        val opEpoch = existing?.epoch ?: sessionEpoch.get()
        val result = if (existing != null) {
            block()
        } else {
            withContext(SyncOperationEpoch(opEpoch)) { block() }
        }
        return if (sessionEpoch.get() != opEpoch) onAborted() else result
    }

    private fun abortedHttpOutcome(url: String): HttpOutcome =
        HttpOutcome(0, url, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")

    private fun clearEmptyRoomCaches(channel: SyncChannel? = null) {
        if (channel == null) {
            emptyRoomCtxCache.clear()
            emptyRoomQueryCache.clear()
        } else {
            val prefix = "${channel.name}|"
            emptyRoomCtxCache.keys.removeIf { it.startsWith(prefix) }
            emptyRoomQueryCache.keys.removeIf { it.startsWith(prefix) }
        }
    }

    /**
     * 已证明可用的成绩/考试端点：先查进程内缓存，再查可选的跨进程 [SyncWarmEndpointStore]。
     * 从持久存储读出的值必须先通过白名单校验（只允许该模块的相对路径，不能带 scheme/host/换行），
     * 且后续一定会被真实请求验证；验证失败会走原有 warmup + 候选探测回退并清除条目。
     */
    private fun warmGradeEndpoint(channel: SyncChannel): String? {
        workingGradeEpCache[channel]?.takeIf { it.isNotBlank() }?.let { return it }
        val stored = sanitizeWarmGradeEndpoint(warmEndpointStore?.gradeEndpoint(channel)) ?: return null
        workingGradeEpCache[channel] = stored
        return stored
    }

    private fun warmExamEndpoint(channel: SyncChannel): String? {
        workingExamEpCache[channel]?.takeIf { it.isNotBlank() }?.let { return it }
        val stored = sanitizeWarmExamEndpoint(warmEndpointStore?.examEndpoint(channel)) ?: return null
        workingExamEpCache[channel] = stored
        return stored
    }

    private fun sanitizeWarmGradeEndpoint(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.length !in 1..300) return null
        if (!s.startsWith("/cjcx/") || s.contains("djks")) return null
        if (s.contains("://") || s.contains("\\") || s.any { it.isWhitespace() || it.isISOControl() }) return null
        return s
    }

    private fun sanitizeWarmExamEndpoint(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.length !in 1..300) return null
        if (!s.startsWith("/kwgl/") || !s.contains("kscx")) return null
        if (s.contains("://") || s.contains("\\") || s.any { it.isWhitespace() || it.isISOControl() }) return null
        return s
    }

    private fun casLoginEndpoint(): String = casLoginBaseOverride?.trimEnd('/') ?: GdouSyncScript.URL_AUTH_SERVER
    private fun webVpnRootUrl(): String = webVpnHostOverride?.trimEnd('/') ?: "https://webvpn.gdou.edu.cn"
    private fun wfwRootUrl(): String = wfwHostOverride?.trimEnd('/') ?: "https://wfw.gdou.edu.cn"
    private fun casBridgeEnabled(): Boolean = customBaseUrlOverride.isNullOrBlank() || !casLoginBaseOverride.isNullOrBlank()

    fun hasDirectCasTgc(): Boolean =
        cookieStore.getCookieHeader(casLoginEndpoint()).orEmpty().contains("CASTGC=", ignoreCase = true)

    fun hasWebVpnTicketCookie(): Boolean =
        cookieStore.getCookieHeader("${webVpnRootUrl()}/").orEmpty().contains("wengine_vpn_ticket=", ignoreCase = true)

    fun hasWfwSessionCookie(): Boolean =
        cookieStore.getCookieHeader("${wfwRootUrl()}/").orEmpty().contains("WFWSESSID=", ignoreCase = true)

    fun clearStaleWebVpnTicket() {
        cookieStore.clearCookieByPrefix("${webVpnRootUrl()}/", "wengine_vpn_ticket")
    }

    private fun engineLog(warn: Boolean = false, msg: String) {
        try {
            if (warn) {
                android.util.Log.w("GdouNativeSyncEngine", msg)
            } else {
                android.util.Log.d("GdouNativeSyncEngine", msg)
            }
        } catch (_: Throwable) {
        }
    }

    private fun sanitizeUrlForLog(rawUrl: String): String {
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

    private fun cookieFlagsSummary(): String {
        val cas = hasDirectCasTgc()
        val vpn = hasWebVpnTicketCookie()
        val wfwCookies = cookieStore.getCookieHeader("${wfwRootUrl()}/").orEmpty()
        val wfwSess = wfwCookies.contains("WFWSESSID=", ignoreCase = true)
        val wfwJw = wfwCookies.contains("JSESSIONID=", ignoreCase = true)
        val jwSess = cookieStore.getCookieHeader("https://jw.gdou.edu.cn/").orEmpty()
            .contains("JSESSIONID=", ignoreCase = true)
        return "cas=$cas,vpn=$vpn,wfw=$wfwSess,wfwJw=$wfwJw,jw=$jwSess"
    }

    private fun ensureWfwJwProxyCookies() {
        cookieStore.saveResponseCookies(
            "${wfwRootUrl()}/",
            listOf(
                "urlss=\"https://jw.gdou.edu.cn/\"; Path=/; Secure",
                "urlss_jw=\"https://jw.gdou.edu.cn/\"; Path=/; Secure"
            )
        )
    }

    /**
     * 直接利用本地第一方 authserver.gdou.edu.cn 的 CASTGC 静默换取单次 CAS Service Ticket（ST-...）：
     * - 校外 4G/5G 可直连 authserver.gdou.edu.cn，无需经过 WebVPN 或 wfw 代理；
     * - 彻底绕开 wfw 代理吞掉 302 跳转并改写 service 参数的历史死循环，同时打通校园网 <-> 5G 零密码漫游！
     */
    private suspend fun mintCasServiceTicket(serviceUrl: String, timeoutMs: Int = 8_000): CasTicketMintResult {
        val reqUrl = "${casLoginEndpoint()}?service=${urlEncode(serviceUrl)}"
        val epochAtStart = operationEpoch()
        if (!isAllowedRequestUrl(reqUrl)) {
            return CasTicketMintResult.NetworkError("拦截了非官方统一认证地址")
        }
        httpRequestCounter.incrementAndGet()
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
            if (sessionEpoch.get() != epochAtStart) {
                return CasTicketMintResult.NetworkError("会话已退出，请求已作废")
            }
            val setCookies = extractSetCookieHeaders(conn)
            if (setCookies.isNotEmpty()) {
                cookieStore.saveResponseCookies(reqUrl, setCookies)
            }
            if (code in 300..399) {
                val locRaw = conn.getHeaderField("Location")?.trim().orEmpty()
                drainStreamQuietly(conn, code)
                if (locRaw.isEmpty()) {
                    engineLog(warn = true, "casMint emptyLoc svc=${sanitizeUrlForLog(serviceUrl)} code=$code")
                    return CasTicketMintResult.NeedsLogin
                }
                val resolved = normalizeGdouRedirectUrl(resolveRedirectUrl(reqUrl, locRaw), SyncChannel.ON_CAMPUS)
                if (GdouSyncScript.isMfaUrl(resolved)) {
                    engineLog(msg = "casMint MFA svc=${sanitizeUrlForLog(serviceUrl)}")
                    return CasTicketMintResult.Mfa(resolved)
                }
                val ticket = CAS_TICKET_RE.find(resolved)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (ticket.isNotEmpty()) {
                    engineLog(msg = "casMint OK svc=${sanitizeUrlForLog(serviceUrl)} -> ${sanitizeUrlForLog(resolved)}")
                    CasTicketMintResult.Ticket(ticket, resolved)
                } else {
                    engineLog(warn = true, "casMint noTicket svc=${sanitizeUrlForLog(serviceUrl)} loc=${sanitizeUrlForLog(resolved)}")
                    CasTicketMintResult.NeedsLogin
                }
            } else {
                drainStreamQuietly(conn, code)
                engineLog(warn = true, "casMint NeedsLogin svc=${sanitizeUrlForLog(serviceUrl)} code=$code")
                CasTicketMintResult.NeedsLogin
            }
        } catch (e: SocketTimeoutException) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            engineLog(warn = true, "casMint timeout svc=${sanitizeUrlForLog(serviceUrl)}: ${e.message}")
            CasTicketMintResult.NetworkError("统一认证连接超时")
        } catch (e: IOException) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            engineLog(warn = true, "casMint ioErr svc=${sanitizeUrlForLog(serviceUrl)}: ${e.javaClass.simpleName}: ${e.message}")
            CasTicketMintResult.NetworkError("统一认证网络中断：${e.message ?: e.javaClass.simpleName}")
        } catch (e: Exception) {
            try { conn?.disconnect() } catch (_: Throwable) {}
            engineLog(warn = true, "casMint err svc=${sanitizeUrlForLog(serviceUrl)}: ${e.javaClass.simpleName}: ${e.message}")
            CasTicketMintResult.NetworkError(e.message ?: "统一认证异常")
        }
    }

    private suspend fun ensureWebVpnTicketFromCas(): HttpOutcome? {
        val webVpnService = "${webVpnRootUrl()}/login?cas_login=true"
        return when (val minted = mintCasServiceTicket(webVpnService)) {
            is CasTicketMintResult.Ticket -> {
                val redeemUrl = "${webVpnRootUrl()}/login?cas_login=true&ticket=${urlEncode(minted.ticket)}"
                executeHttp(urlStr = redeemUrl, method = "GET", channel = SyncChannel.WEBVPN, timeoutMs = 8_000)
            }
            is CasTicketMintResult.Mfa -> HttpOutcome(302, minted.mfaUrl, "", "", authExpired = true, isMfa = true)
            else -> null
        }
    }

    private suspend fun redeemJwCasTicket(channel: SyncChannel, ticket: String): HttpOutcome {
        if (channel == SyncChannel.WFW_LEGACY) {
            // Clear wfw portal CAS cookies (WFWSESSID/db_agent_token/_path/urlss_file) & stale JSESSIONIDs:
            // authenticated wfw portal cookies cause wfw nginx to intercept and strip `?ticket=` before reaching jw.gdou.edu.cn!
            for (targetUrl in listOf("${wfwRootUrl()}/sso/jziotlogin", "${wfwRootUrl()}/")) {
                for (prefix in listOf("JSESSIONID", "WFWSESSID", "db_agent_token", "_path", "urlss_file")) {
                    cookieStore.clearCookieByPrefix(targetUrl, prefix)
                }
            }
            ensureWfwJwProxyCookies()
        }
        val redeemUrl = when (channel) {
            SyncChannel.WFW_LEGACY -> "${wfwRootUrl()}/sso/jziotlogin?ticket=${urlEncode(ticket)}"
            else -> "${buildJwUrl(channel, "/sso/jziotlogin")}?ticket=${urlEncode(ticket)}"
        }
        val resp = executeHttp(urlStr = redeemUrl, method = "GET", channel = channel, timeoutMs = 10_000)
        if (channel == SyncChannel.WFW_LEGACY) {
            ensureWfwJwProxyCookies()
        }
        val bodyTitle = TITLE_RE.find(resp.body)?.groupValues?.getOrNull(1)?.replace(WS_RE, " ")?.trim().orEmpty().take(40)
        engineLog(
            warn = resp.networkError || resp.authExpired || resp.statusCode !in 200..299 || channel == SyncChannel.WFW_LEGACY,
            msg = "redeemJw ch=${channel.name} code=${resp.statusCode} netErr=${resp.networkError} authExp=${resp.authExpired} final=${sanitizeUrlForLog(resp.finalUrl)} title=[$bodyTitle] len=${resp.body.length}"
        )
        return resp
    }

    private suspend fun establishWfwSessionViaCas(): SessionCheckResult.NeedsAuth? {
        ensureWfwJwProxyCookies()
        return when (val jwTicket = mintCasServiceTicket(GdouSyncScript.URL_JW_SSO_SERVICE)) {
            is CasTicketMintResult.Ticket -> {
                val redeemResp = redeemJwCasTicket(SyncChannel.WFW_LEGACY, jwTicket.ticket)
                if (redeemResp.isMfa) {
                    SessionCheckResult.NeedsAuth(
                        channel = SyncChannel.WFW_LEGACY,
                        resumeUrl = redeemResp.finalUrl,
                        reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                        isMfa = true
                    )
                } else {
                    null
                }
            }
            is CasTicketMintResult.Mfa -> SessionCheckResult.NeedsAuth(
                channel = SyncChannel.WFW_LEGACY,
                resumeUrl = jwTicket.mfaUrl,
                reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                isMfa = true
            )
            else -> null
        }
    }

    /**
     * 核心会话建立与无头 CAS 静默换票：
     * - WebView 完成第一方 authserver.gdou.edu.cn 统一认证拿到 CASTGC 后即可立刻销毁；
     * - 后台 ~150ms 通过纯 HTTP 直连 authserver 签发单次 ST 票据并核销到正方 / WebVPN / wfw；
     * - 若学号未同步至新版 WebVPN 本地用户库（/wengine-vpn/denied），自动利用已有 CASTGC 零密码无缝切至兼容通道 (wfw)！
     */
    suspend fun establishOrVerifySession(
        channel: SyncChannel,
        forceReverify: Boolean = false,
        allowAutoWfwFailover: Boolean = true
    ): SessionCheckResult {
        val run: suspend () -> SessionCheckResult = {
            runSyncOperation(
                onAborted = { SessionCheckResult.NetworkError(channel, "会话已退出，请求已作废") }
            ) {
                establishOrVerifySessionInternal(channel, forceReverify, allowAutoWfwFailover)
            }
        }
        // 非强制校验共享 in-flight 结果：首屏 LaunchedEffect 校验与「刷新课表」等几乎同时触发时只发一轮请求，
        // 失败结果也共享（不会串行多次超时）；forceReverify=true 仍独立执行。
        return if (forceReverify) run() else singleFlight(verifyFlights, channel, run)
    }

    private suspend fun establishOrVerifySessionInternal(
        channel: SyncChannel,
        forceReverify: Boolean = false,
        allowAutoWfwFailover: Boolean = true
    ): SessionCheckResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        engineLog(msg = "verifyStart ch=${channel.name} force=$forceReverify failover=$allowAutoWfwFailover ${cookieFlagsSummary()}")
        if (!forceReverify) {
            val cachedMenu = menuCache[channel]
            val verifiedTs = lastVerifiedAt[channel] ?: 0L
            if (cachedMenu != null && startMs - verifiedTs < 90_000L) {
                engineLog(msg = "verifyCacheHit ch=${channel.name} menu=${cachedMenu.dynamicLinks.size}")
                return@withContext SessionCheckResult.Ready(channel, cachedMenu, 0L)
            }
        }

        // 0-RTT fast-path & silent cross-channel CASTGC -> WebVPN / WFW ticket minting
        if (casBridgeEnabled()) {
            val hasCasTgc = hasDirectCasTgc()
            when (channel) {
                SyncChannel.WEBVPN -> {
                    val hasVpnTicket = hasWebVpnTicketCookie()
                    if (!hasVpnTicket && !hasCasTgc) {
                        invalidateSessionCache(channel)
                        return@withContext SessionCheckResult.NeedsAuth(
                            channel = channel,
                            resumeUrl = channel.authStartUrl(),
                            reason = "请完成广东海洋大学统一身份认证"
                        )
                    }
                    if (!hasVpnTicket && hasCasTgc) {
                        val ssoResp = ensureWebVpnTicketFromCas()
                        if (ssoResp?.isWebVpnDenied == true) {
                            clearStaleWebVpnTicket()
                            invalidateSessionCache(channel)
                            if (allowAutoWfwFailover && hasDirectCasTgc()) {
                                val fallback = establishOrVerifySession(
                                    channel = SyncChannel.WFW_LEGACY,
                                    forceReverify = true,
                                    allowAutoWfwFailover = false
                                )
                                if (fallback is SessionCheckResult.Ready) {
                                    return@withContext fallback
                                }
                            }
                            return@withContext SessionCheckResult.NeedsAuth(
                                channel = channel,
                                resumeUrl = ssoResp.finalUrl.ifBlank { "${webVpnRootUrl()}/wengine-vpn/denied" },
                                reason = "学校 WebVPN 提示「未在本地用户库注册」：可在校内连校园网直连刷新一次，或先试企业微信扫码 / 导入同班分享码",
                                isWebVpnDenied = true
                            )
                        }
                        if (ssoResp?.isMfa == true) {
                            invalidateSessionCache(channel)
                            return@withContext SessionCheckResult.NeedsAuth(
                                channel = channel,
                                resumeUrl = ssoResp.finalUrl,
                                reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                isMfa = true
                            )
                        }
                    }
                }
                SyncChannel.ON_CAMPUS -> {
                    val jwCookies = cookieStore.getCookieHeader("https://jw.gdou.edu.cn/").orEmpty()
                    val hasJwSession = jwCookies.contains("JSESSIONID=", ignoreCase = true) ||
                        jwCookies.contains("route=", ignoreCase = true)
                    if (!hasJwSession && !hasCasTgc) {
                        invalidateSessionCache(channel)
                        return@withContext SessionCheckResult.NeedsAuth(
                            channel = channel,
                            resumeUrl = channel.authStartUrl(),
                            reason = "请完成广东海洋大学统一身份认证"
                        )
                    }
                }
                SyncChannel.WFW_LEGACY -> {
                    ensureWfwJwProxyCookies()
                    val wfwCookies = cookieStore.getCookieHeader("${wfwRootUrl()}/").orEmpty()
                    val hasJwSession = wfwCookies.contains("JSESSIONID=", ignoreCase = true)
                    if (!hasJwSession && !hasCasTgc) {
                        invalidateSessionCache(channel)
                        return@withContext SessionCheckResult.NeedsAuth(
                            channel = channel,
                            resumeUrl = channel.authStartUrl(),
                            reason = "请完成广东海洋大学统一身份认证"
                        )
                    }
                    if (!hasJwSession && hasCasTgc) {
                        val mfaStop = establishWfwSessionViaCas()
                        if (mfaStop != null) {
                            invalidateSessionCache(channel)
                            return@withContext mfaStop
                        }
                    }
                }
            }
        }

        val url = buildJwUrl(channel, "/xtgl/index_initMenu.html?jsdm=xs")
        var resp = if (channel == SyncChannel.ON_CAMPUS) {
            executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 4_500, maxAttempts = 2)
        } else {
            executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 10_000)
        }

        // Headless CAS ST renewal if JW JSESSIONID (or outer WebVPN ticket) expired while first-party CASTGC is still valid
        val initialExpired = !resp.networkError && !resp.isMfa && !resp.isWebVpnDenied &&
            (isAuthExpiredHttpOutcome(resp) || isAuthExpiredHtml(resp.body))
        if (initialExpired && casBridgeEnabled() && hasDirectCasTgc()) {
            engineLog(msg = "verifyInitialExpired ch=${channel.name} code=${resp.statusCode} final=${sanitizeUrlForLog(resp.finalUrl)} -> casRenew")
            when (channel) {
                SyncChannel.WFW_LEGACY -> {
                    val mfaStop = establishWfwSessionViaCas()
                    if (mfaStop != null) {
                        invalidateSessionCache(channel)
                        return@withContext mfaStop
                    }
                    resp = executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 10_000)
                }
                SyncChannel.WEBVPN -> {
                    val bouncedToVpnLogin = GdouSyncScript.extractHostLower(resp.finalUrl) ==
                        GdouSyncScript.extractHostLower(webVpnRootUrl()) &&
                        try { URI(resp.finalUrl).path.orEmpty().trimEnd('/') == "/login" } catch (_: Exception) { false }
                    if (bouncedToVpnLogin || !hasWebVpnTicketCookie()) {
                        clearStaleWebVpnTicket()
                        val vpnResp = ensureWebVpnTicketFromCas()
                        if (vpnResp?.isWebVpnDenied == true) {
                            clearStaleWebVpnTicket()
                            invalidateSessionCache(channel)
                            if (allowAutoWfwFailover && hasDirectCasTgc()) {
                                val fallback = establishOrVerifySession(
                                    channel = SyncChannel.WFW_LEGACY,
                                    forceReverify = true,
                                    allowAutoWfwFailover = false
                                )
                                if (fallback is SessionCheckResult.Ready) {
                                    return@withContext fallback
                                }
                            }
                            return@withContext SessionCheckResult.NeedsAuth(
                                channel = channel,
                                resumeUrl = vpnResp.finalUrl.ifBlank { "${webVpnRootUrl()}/wengine-vpn/denied" },
                                reason = "学校 WebVPN 提示「未在本地用户库注册」：可在校内连校园网直连刷新一次，或先试企业微信扫码 / 导入同班分享码",
                                isWebVpnDenied = true
                            )
                        }
                        if (vpnResp?.isMfa == true) {
                            invalidateSessionCache(channel)
                            return@withContext SessionCheckResult.NeedsAuth(
                                channel = channel,
                                resumeUrl = vpnResp.finalUrl,
                                reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                isMfa = true
                            )
                        }
                    }
                    when (val jwTicket = mintCasServiceTicket(GdouSyncScript.URL_JW_SSO_SERVICE)) {
                        is CasTicketMintResult.Ticket -> {
                            val redeemResp = redeemJwCasTicket(SyncChannel.WEBVPN, jwTicket.ticket)
                            if (redeemResp.isMfa) {
                                invalidateSessionCache(channel)
                                return@withContext SessionCheckResult.NeedsAuth(
                                    channel = channel,
                                    resumeUrl = redeemResp.finalUrl,
                                    reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                    isMfa = true
                                )
                            }
                            resp = executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 10_000)
                        }
                        is CasTicketMintResult.Mfa -> {
                            invalidateSessionCache(channel)
                            return@withContext SessionCheckResult.NeedsAuth(
                                channel = channel,
                                resumeUrl = jwTicket.mfaUrl,
                                reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                isMfa = true
                            )
                        }
                        else -> {}
                    }
                }
                SyncChannel.ON_CAMPUS -> {
                    when (val jwTicket = mintCasServiceTicket(GdouSyncScript.URL_JW_SSO_SERVICE)) {
                        is CasTicketMintResult.Ticket -> {
                            redeemJwCasTicket(SyncChannel.ON_CAMPUS, jwTicket.ticket)
                            resp = executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 10_000)
                        }
                        is CasTicketMintResult.Mfa -> {
                            invalidateSessionCache(channel)
                            return@withContext SessionCheckResult.NeedsAuth(
                                channel = channel,
                                resumeUrl = jwTicket.mfaUrl,
                                reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                isMfa = true
                            )
                        }
                        else -> {}
                    }
                }
            }
        }

        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

        if (resp.networkError) {
            val errMsg = resp.errorDetail.ifBlank { "暂未连通学校教务服务器，请检查网络或切换通道" }
            recordDiagnostic("校验连接", channel, startMs, false, errMsg)
            engineLog(warn = true, msg = "verifyEnd ch=${channel.name} NetworkError(${elapsed}ms): ${resp.errorDetail}")
            return@withContext SessionCheckResult.NetworkError(
                channel = channel,
                message = errMsg
            )
        }
        if (resp.isWebVpnDenied) {
            clearStaleWebVpnTicket()
            invalidateSessionCache(channel)
            if (allowAutoWfwFailover && casBridgeEnabled() && hasDirectCasTgc()) {
                val fallback = establishOrVerifySession(
                    channel = SyncChannel.WFW_LEGACY,
                    forceReverify = true,
                    allowAutoWfwFailover = false
                )
                if (fallback is SessionCheckResult.Ready) {
                    return@withContext fallback
                }
            }
            recordDiagnostic("校验连接", channel, startMs, false, "WebVPN 提示未在本地用户库注册")
            engineLog(warn = true, msg = "verifyEnd ch=${channel.name} NeedsAuth(WebVPN denied, ${elapsed}ms)")
            return@withContext SessionCheckResult.NeedsAuth(
                channel = channel,
                resumeUrl = resp.finalUrl.ifBlank { "${webVpnRootUrl()}/wengine-vpn/denied" },
                reason = "学校 WebVPN 提示「未在本地用户库注册」：可在校内连校园网直连刷新一次，或先试企业微信扫码 / 导入同班分享码",
                isWebVpnDenied = true
            )
        }
        if (resp.isMfa) {
            invalidateSessionCache(channel)
            engineLog(msg = "verifyEnd ch=${channel.name} NeedsAuth(MFA, ${elapsed}ms) final=${sanitizeUrlForLog(resp.finalUrl)}")
            return@withContext SessionCheckResult.NeedsAuth(
                channel = channel,
                resumeUrl = resp.finalUrl,
                reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                isMfa = true
            )
        }
        if (isAuthExpiredHttpOutcome(resp) || isAuthExpiredHtml(resp.body)) {
            if (channel == SyncChannel.WEBVPN) {
                val vpnHost = GdouSyncScript.extractHostLower(webVpnRootUrl())
                val finalHost = GdouSyncScript.extractHostLower(resp.finalUrl)
                val lowerFinal = resp.finalUrl.lowercase(Locale.US)
                val finalPath = try { URI(resp.finalUrl).path.orEmpty().trimEnd('/') } catch (_: Exception) { "" }
                val proxiedVpnAuthServer = finalHost == vpnHost && lowerFinal.contains("/authserver/")
                val bouncedToVpnGate = finalHost == vpnHost && (
                    finalPath == "/login" ||
                        lowerFinal.contains("/wengine-vpn/denied") ||
                        lowerFinal.contains("/wengine-vpn/failed")
                    )
                // Keep a valid Enterprise WeChat WebVPN ticket when WebVPN proxies jw's /authserver/ gate;
                // only clear wengine_vpn_ticket when bounced back to WebVPN /login / denied / failed or non-proxied auth.
                if (!proxiedVpnAuthServer && (bouncedToVpnGate || !hasDirectCasTgc() || finalHost == vpnHost)) {
                    clearStaleWebVpnTicket()
                }
            }
            invalidateSessionCache(channel)
            val resume = resolveInteractiveResumeUrl(channel, resp.finalUrl)
            engineLog(
                warn = true,
                msg = "verifyEnd ch=${channel.name} NeedsAuth(${elapsed}ms) code=${resp.statusCode} final=${sanitizeUrlForLog(resp.finalUrl)} resume=${sanitizeUrlForLog(resume)} ${cookieFlagsSummary()}"
            )
            return@withContext SessionCheckResult.NeedsAuth(
                channel = channel,
                resumeUrl = resume,
                reason = "请完成广东海洋大学统一身份认证后即可高速同步"
            )
        }
        if (resp.statusCode in 200..299 && resp.body.isNotBlank()) {
            val discovered = parseMenuEndpoints(resp.body)
            if (discovered.dynamicLinks.isEmpty()) {
                val hasClick = resp.body.contains("clickMenu", ignoreCase = true)
                val menuAttrSamples = Regex("""(?:onclick|href|data-[a-z0-9-]+)\s*=\s*["'][^"']*(?:kbcx|cjcx|kwgl|cdjy|gnmkdm|Menu|\.html)[^"']*["']""", RegexOption.IGNORE_CASE)
                    .findAll(resp.body)
                    .map { it.value.replace(Regex("[\\u4e00-\\u9fa5]"), "*").take(90) }
                    .distinct()
                    .take(4)
                    .joinToString(" | ")
                engineLog(
                    warn = true,
                    msg = "initMenuZeroLinks ch=${channel.name} len=${resp.body.length} clickMenu=$hasClick attrs=[$menuAttrSamples]"
                )
            } else {
                engineLog(msg = "initMenuParsed ch=${channel.name} links=${discovered.dynamicLinks.size}")
            }
            menuCache[channel] = discovered
            lastVerifiedAt[channel] = System.currentTimeMillis()
            lastVerifiedLatencyMs[channel] = elapsed
            lastReadyChannel = channel
            cookieStore.flushAsync()
            recordDiagnostic("校验连接", channel, startMs, true, "菜单 ${discovered.dynamicLinks.size} 项")
            engineLog(msg = "verifyEnd ch=${channel.name} Ready(${elapsed}ms) links=${discovered.dynamicLinks.size} ${cookieFlagsSummary()}")
            return@withContext SessionCheckResult.Ready(channel, discovered, elapsed)
        }
        recordDiagnostic("校验连接", channel, startMs, false, "HTTP ${resp.statusCode}")
        engineLog(warn = true, msg = "verifyEnd ch=${channel.name} HTTP_${resp.statusCode}(${elapsed}ms) bodyLen=${resp.body.length}")
        SessionCheckResult.NetworkError(
            channel = channel,
            message = "教务服务响应异常（HTTP ${resp.statusCode}），请稍后重试"
        )
    }

    private suspend fun trySilentCasRenew(channel: SyncChannel): SessionCheckResult? {
        if (!casBridgeEnabled() || !hasDirectCasTgc()) return null
        engineLog(msg = "silentCasRenew start ch=${channel.name}")
        invalidateSessionCache(channel)
        return establishOrVerifySession(channel, forceReverify = true, allowAutoWfwFailover = false)
    }

    private suspend fun <T> withSilentCasRetry(
        channel: SyncChannel,
        isRetryableAuthExpired: (T) -> Boolean,
        mapRenewNeedsAuth: ((SessionCheckResult.NeedsAuth) -> T)? = null,
        block: suspend () -> T
    ): T {
        val first = block()
        if (!isRetryableAuthExpired(first)) return first
        val renewed = trySilentCasRenew(channel) ?: return first
        return when (renewed) {
            is SessionCheckResult.Ready -> block()
            // 静默续期如果被 MFA / WebVPN denied 挡住，要把标记和最终 URL 原样交给 UI，而不是丢掉后只报普通过期
            is SessionCheckResult.NeedsAuth -> mapRenewNeedsAuth?.invoke(renewed) ?: first
            else -> first
        }
    }

    internal fun renewalNeedsAuthToNative(
        channel: SyncChannel,
        needs: SessionCheckResult.NeedsAuth
    ): NativeCallResult.AuthExpired = NativeCallResult.AuthExpired(
        resumeUrl = resolveInteractiveResumeUrl(channel, needs.resumeUrl),
        message = when {
            needs.isWebVpnDenied -> "学校 WebVPN 提示未在本地用户库注册"
            needs.isMfa -> "需要完成统一认证二次验证"
            needs.reason.isNotBlank() -> needs.reason
            else -> "教务登录态已过期，请重新登录后同步"
        },
        isMfa = needs.isMfa,
        isWebVpnDenied = needs.isWebVpnDenied
    )

    private fun renewalNeedsAuthToFullSync(
        channel: SyncChannel,
        needs: SessionCheckResult.NeedsAuth
    ): FullSyncNativeOutcome {
        val auth = renewalNeedsAuthToNative(channel, needs)
        return FullSyncNativeOutcome(errorText = auth.message, authExpired = auth)
    }

    /**
     * 拉取正方可选学年与学期列表（零网页渲染 + 10 分钟内存缓存，二次点击 0ms 瞬弹！）
     */
    suspend fun fetchAcademicOptions(
        channel: SyncChannel,
        forceRefresh: Boolean = false
    ): NativeCallResult<TermOptionsPayload> {
        val run: suspend () -> NativeCallResult<TermOptionsPayload> = {
            runSyncOperation(
                onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
            ) {
                fetchAcademicOptionsInternal(channel, forceRefresh)
            }
        }
        // 非强制调用共享 in-flight 结果：prefetch 与用户手动点击同时进入时只发一轮请求（失败也共享，
        // 不会串行多次超时）。forceRefresh=true 保持独立执行，始终绕过缓存重新获取。
        return if (forceRefresh) run() else singleFlight(optionsFlights, channel, run)
    }

    private suspend fun fetchAcademicOptionsInternal(
        channel: SyncChannel,
        forceRefresh: Boolean = false
    ): NativeCallResult<TermOptionsPayload> = withSilentCasRetry(
        channel = channel,
        isRetryableAuthExpired = { res ->
            res is NativeCallResult.AuthExpired && !res.isMfa && !res.isWebVpnDenied
        },
        mapRenewNeedsAuth = { renewalNeedsAuthToNative(channel, it) }
    ) {
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                val cached = termOptionsCache[channel]
                if (cached != null && !cached.second.isFallback && System.currentTimeMillis() - cached.first < 10 * 60_000L) {
                    return@withContext NativeCallResult.Success(cached.second)
                }
            }
            val menu = ensureMenuEndpoints(channel)
            val eps = LinkedHashSet<String>().apply {
                add("/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default")
                addAll(menu.scheduleIndexEps)
            }
            var authOutcome: NativeCallResult.AuthExpired? = null
            var evalHint: String? = null
            var sawNetworkError = false
            var sawHttpFailure = false
            var httpFailureHint = ""

            for (ep in eps) {
                currentCoroutineContext().ensureActive()
                val resp = executeHttp(buildJwUrl(channel, ep), "GET", channel)
                if (resp.networkError) {
                    sawNetworkError = true
                    continue
                }
                if (isAuthExpiredHttpOutcome(resp)) {
                    invalidateSessionCache(channel)
                    authOutcome = NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = if (resp.isWebVpnDenied) "学校 WebVPN 提示未在本地用户库注册"
                        else if (resp.isMfa) "需要完成统一认证二次验证"
                        else "教务登录态已过期，请重新登录后同步",
                        isMfa = resp.isMfa,
                        isWebVpnDenied = resp.isWebVpnDenied
                    )
                    continue
                }
                if (resp.statusCode !in 200..299) {
                    // 403/404 等非认证失败是端点级错误：继续试下一个候选，不能当登录过期清会话缓存，
                    // 全部候选都失败时再把“未开放/无权限”等映射结果交给 UI，而不是误报 fallback 成功。
                    sawHttpFailure = true
                    if (httpFailureHint.isEmpty()) {
                        httpFailureHint = classifyNonJsonHtml(
                            resp.body,
                            "教务服务响应异常（HTTP ${resp.statusCode}），请稍后重试"
                        )
                    }
                    continue
                }
                if (resp.body.isBlank()) {
                    sawHttpFailure = true
                    if (httpFailureHint.isEmpty()) {
                        httpFailureHint = classifyNonJsonHtml(resp.body, "教务返回了空页面，请稍后重试")
                    }
                    continue
                }
                if (resp.body.isNotBlank() && isEvalInterceptHtml(resp.body)) {
                    evalHint = classifyNonJsonHtml(resp.body, "")
                    continue
                }
                if (resp.body.isNotBlank() && isAuthExpiredHtml(resp.body)) {
                    invalidateSessionCache(channel)
                    authOutcome = NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = "教务登录态已过期，请重新登录后同步"
                    )
                    continue
                }
                if (resp.statusCode in 200..299 && resp.body.isNotBlank()) {
                    val yearSel = parseSelectOptionsFromHtml(resp.body, "xnm")
                    val semSel = parseSelectOptionsFromHtml(resp.body, "xqm")
                    if (yearSel.options.isNotEmpty() && semSel.options.isNotEmpty()) {
                        val idx = yearSel.defaultIndex.coerceIn(0, yearSel.options.lastIndex)
                        val start = (idx - 3).coerceAtLeast(0)
                        val end = (idx + 3).coerceAtMost(yearSel.options.size)
                        val slicedYears = yearSel.options.subList(start, end)
                        val prettySems = semSel.options.map { opt ->
                            TermOption(opt.value, formatSemesterText(opt.value, opt.text))
                        }
                        lastVerifiedAt[channel] = System.currentTimeMillis()
                        val payload = TermOptionsPayload(
                            yearOptions = slicedYears,
                            semesterOptions = prettySems,
                            defaultYearIndex = (idx - start).coerceIn(0, (slicedYears.size - 1).coerceAtLeast(0)),
                            defaultSemesterIndex = semSel.defaultIndex.coerceIn(0, (prettySems.size - 1).coerceAtLeast(0)),
                            isFallback = false
                        )
                        termOptionsCache[channel] = System.currentTimeMillis() to payload
                        return@withContext NativeCallResult.Success(payload)
                    }
                }
            }

            if (evalHint != null) return@withContext NativeCallResult.EvalIntercept(evalHint)
            if (authOutcome != null) return@withContext authOutcome
            if (sawNetworkError) {
                return@withContext NativeCallResult.Failure("网络波动或暂未连通学校教务，请检查网络或切换通道", isNetworkError = true)
            }
            if (sawHttpFailure) {
                return@withContext NativeCallResult.Failure(
                    httpFailureHint.ifBlank { "教务服务响应异常，请稍后重试" }
                )
            }
            // Fallback heuristic options if server omitted select dropdowns while authenticated
            val defY = getDefaultAcademicYear()
            val isFirst = isDefaultFirstSemester()
            NativeCallResult.Success(
                TermOptionsPayload(
                    yearOptions = listOf(
                        TermOption(defY.toString(), "$defY-${defY + 1}"),
                        TermOption((defY - 1).toString(), "${defY - 1}-$defY"),
                        TermOption((defY - 2).toString(), "${defY - 2}-${defY - 1}")
                    ),
                    semesterOptions = listOf(
                        TermOption("3", "第一学期"),
                        TermOption("12", "第二学期")
                    ),
                    defaultYearIndex = 0,
                    defaultSemesterIndex = if (isFirst) 0 else 1,
                    isFallback = true
                )
            )
        }
    }

    /**
     * 后台静默预热学年学期选项，点击「一键全同步」时 0ms 瞬开学期选择器
     */
    suspend fun prefetchAcademicOptionsQuietly(channel: SyncChannel) {
        val cached = termOptionsCache[channel]
        if (cached != null && !cached.second.isFallback && System.currentTimeMillis() - cached.first < 10 * 60_000L) return
        try {
            fetchAcademicOptions(channel, forceRefresh = false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {}
    }

    /**
     * 并发全量同步（课表 + 校历 + 全部历史成绩/等级考 + 考试安排）
     */
    suspend fun syncModules(
        channel: SyncChannel,
        mode: String,
        academicYear: String,
        semesterCode: String,
        termLabel: String,
        onProgress: (String) -> Unit = {}
    ): FullSyncNativeOutcome {
        val perfStartMs = System.currentTimeMillis()
        val perfReqStart = httpRequestCounter.get()
        val perfPhases = ConcurrentHashMap<String, Long>()
        val outcome = runSyncOperation(
            onAborted = { FullSyncNativeOutcome(errorText = "会话已退出，本次同步已取消") }
        ) {
            syncModulesInternal(channel, mode, academicYear, semesterCode, termLabel, onProgress, perfPhases)
        }
        recordPerfProfile(
            if (mode == "all") "一键全同步" else "单模块同步($mode)",
            channel, perfStartMs, perfReqStart, perfPhases
        )
        return outcome
    }

    private suspend fun syncModulesInternal(
        channel: SyncChannel,
        mode: String,
        academicYear: String,
        semesterCode: String,
        termLabel: String,
        onProgress: (String) -> Unit = {},
        perfPhases: MutableMap<String, Long> = ConcurrentHashMap()
    ): FullSyncNativeOutcome = withSilentCasRetry(
        channel = channel,
        isRetryableAuthExpired = { out ->
            val expired = out.authExpired
            expired != null && !expired.isMfa && !expired.isWebVpnDenied
        },
        mapRenewNeedsAuth = { renewalNeedsAuthToFullSync(channel, it) }
    ) {
        withContext(Dispatchers.IO) {
        if (mode == "all") {
            onProgress("正在并发同步课表、成绩与考试...")
            // 不再在启动三模块前串行等待菜单发现：课表模块不需要菜单；成绩/等级考/考试模块会各自调用
            // ensureMenuEndpoints，由单飞 singleFlight 保证只 GET 一次并与其他模块的课表/成绩请求并行。
            val (cRes, gRes, eRes) = coroutineScope {
                val cDef = async {
                    val t0 = System.currentTimeMillis()
                    val r = syncCoursesAndCalendar(channel, academicYear, semesterCode)
                    perfPhases["courses"] = System.currentTimeMillis() - t0
                    r
                }
                val gDef = async {
                    val t0 = System.currentTimeMillis()
                    val r = syncGradesAndLevelExams(channel)
                    perfPhases["grades"] = System.currentTimeMillis() - t0
                    r
                }
                val eDef = async {
                    val t0 = System.currentTimeMillis()
                    val r = syncExams(channel, academicYear, semesterCode)
                    perfPhases["exams"] = System.currentTimeMillis() - t0
                    r
                }
                Triple(cDef.await(), gDef.await(), eDef.await())
            }
            val summary = mutableListOf<String>()
            val failures = mutableListOf<String>()
            var okModules = 0
            var authExpired: NativeCallResult.AuthExpired? = null
            var evalMsg: String? = null

            when (cRes) {
                is NativeCallResult.Success -> {
                    okModules++
                    val pCount = cRes.data.practiceCourses.size
                    summary.add("课表 ${cRes.data.courses.size} 条" + if (pCount > 0) "(含实践 $pCount 门)" else "")
                }
                is NativeCallResult.AuthExpired -> {
                    authExpired = cRes
                    failures.add(cRes.message)
                    summary.add("课表未获取到(${cRes.message})")
                }
                is NativeCallResult.EvalIntercept -> {
                    evalMsg = cRes.message
                    failures.add(cRes.message)
                    summary.add("课表未获取到(${cRes.message})")
                }
                is NativeCallResult.Failure -> {
                    failures.add(cRes.message)
                    summary.add("课表未获取到(${cRes.message})")
                }
            }

            when (gRes) {
                is NativeCallResult.Success -> {
                    okModules++
                    val lvCount = gRes.data.levelExams.size
                    summary.add("成绩 ${gRes.data.grades.size} 门" + if (lvCount > 0) " · 等级考 $lvCount 项" else "")
                }
                is NativeCallResult.AuthExpired -> {
                    if (authExpired == null) authExpired = gRes
                    failures.add(gRes.message)
                    summary.add("成绩跳过(${gRes.message})")
                }
                is NativeCallResult.EvalIntercept -> {
                    if (evalMsg == null) evalMsg = gRes.message
                    failures.add(gRes.message)
                    summary.add("成绩跳过(${gRes.message})")
                }
                is NativeCallResult.Failure -> {
                    failures.add(gRes.message)
                    summary.add("成绩跳过(${gRes.message})")
                }
            }

            when (eRes) {
                is NativeCallResult.Success -> {
                    okModules++
                    summary.add("考试 ${eRes.data.size} 场")
                }
                is NativeCallResult.AuthExpired -> {
                    if (authExpired == null) authExpired = eRes
                    failures.add(eRes.message)
                    summary.add("考试跳过(${eRes.message})")
                }
                is NativeCallResult.EvalIntercept -> {
                    if (evalMsg == null) evalMsg = eRes.message
                    failures.add(eRes.message)
                    summary.add("考试跳过(${eRes.message})")
                }
                is NativeCallResult.Failure -> {
                    failures.add(eRes.message)
                    summary.add("考试跳过(${eRes.message})")
                }
            }

            cookieStore.flushAsync()
            return@withContext if (okModules == 0) {
                FullSyncNativeOutcome(
                    coursesResult = cRes,
                    gradesResult = gRes,
                    examsResult = eRes,
                    errorText = failures.firstOrNull() ?: "未获取到教务数据，请确认已完成登录或教学评价后重试",
                    authExpired = authExpired,
                    evalInterceptMessage = evalMsg
                )
            } else {
                FullSyncNativeOutcome(
                    coursesResult = cRes,
                    gradesResult = gRes,
                    examsResult = eRes,
                    summaryText = "同步完成：" + summary.joinToString(" · "),
                    errorText = if (authExpired != null) failures.firstOrNull() else null,
                    authExpired = authExpired,
                    evalInterceptMessage = evalMsg
                )
            }
        }

        // Single-module sync modes
        when (mode) {
            "courses" -> {
                onProgress("正在同步课表与校历...")
                when (val cRes = syncCoursesAndCalendar(channel, academicYear, semesterCode)) {
                    is NativeCallResult.Success -> {
                        cookieStore.flushAsync()
                        val pCount = cRes.data.practiceCourses.size
                        FullSyncNativeOutcome(
                            coursesResult = cRes,
                            summaryText = "同步完成：课表 ${cRes.data.courses.size} 条" + if (pCount > 0) "(含实践 $pCount 门)" else ""
                        )
                    }
                    is NativeCallResult.AuthExpired -> FullSyncNativeOutcome(coursesResult = cRes, errorText = cRes.message, authExpired = cRes)
                    is NativeCallResult.EvalIntercept -> FullSyncNativeOutcome(coursesResult = cRes, errorText = cRes.message, evalInterceptMessage = cRes.message)
                    is NativeCallResult.Failure -> FullSyncNativeOutcome(coursesResult = cRes, errorText = cRes.message)
                }
            }
            "grades" -> {
                onProgress("正在同步全部历史成绩与绩点...")
                when (val gRes = syncGradesAndLevelExams(channel)) {
                    is NativeCallResult.Success -> {
                        cookieStore.flushAsync()
                        val lvCount = gRes.data.levelExams.size
                        FullSyncNativeOutcome(
                            gradesResult = gRes,
                            summaryText = "同步完成：成绩 ${gRes.data.grades.size} 门" + if (lvCount > 0) " · 等级考 $lvCount 项" else ""
                        )
                    }
                    is NativeCallResult.AuthExpired -> FullSyncNativeOutcome(gradesResult = gRes, errorText = gRes.message, authExpired = gRes)
                    is NativeCallResult.EvalIntercept -> FullSyncNativeOutcome(gradesResult = gRes, errorText = gRes.message, evalInterceptMessage = gRes.message)
                    is NativeCallResult.Failure -> FullSyncNativeOutcome(gradesResult = gRes, errorText = gRes.message)
                }
            }
            else -> {
                onProgress("正在同步考试时间与考场座位...")
                when (val eRes = syncExams(channel, academicYear, semesterCode)) {
                    is NativeCallResult.Success -> {
                        cookieStore.flushAsync()
                        FullSyncNativeOutcome(
                            examsResult = eRes,
                            summaryText = "同步完成：考试 ${eRes.data.size} 场"
                        )
                    }
                    is NativeCallResult.AuthExpired -> FullSyncNativeOutcome(examsResult = eRes, errorText = eRes.message, authExpired = eRes)
                    is NativeCallResult.EvalIntercept -> FullSyncNativeOutcome(examsResult = eRes, errorText = eRes.message, evalInterceptMessage = eRes.message)
                    is NativeCallResult.Failure -> FullSyncNativeOutcome(examsResult = eRes, errorText = eRes.message)
                }
            }
        }
        }
    }

    /**
     * 首页「刷新课表 · 检查调课」纯原生引擎入口：
     * 0 WebView 启动！0 主线程卡顿！纯蜂窝流量 0ms 秒切校外通道，校园网不通自动无缝探切 WebVPN；
     * 会话过期自动纯 HTTP 跟 CAS 302 静默续期。
     */
    suspend fun quickRefreshCourses(
        context: Context?,
        preferredChannel: SyncChannel,
        savedYear: String,
        savedSem: String,
        savedTermLabel: String,
        preferLegacyWfw: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): QuickRefreshNativeOutcome {
        val perfStartMs = System.currentTimeMillis()
        val perfReqStart = httpRequestCounter.get()
        val perfPhases = ConcurrentHashMap<String, Long>()
        val outcome = runSyncOperation(
            onAborted = { QuickRefreshNativeOutcome.Error("会话已退出，本次刷新已取消") }
        ) {
            quickRefreshCoursesInternal(
                context, preferredChannel, savedYear, savedSem, savedTermLabel, preferLegacyWfw, onProgress, perfPhases
            )
        }
        val perfChannel = when (outcome) {
            is QuickRefreshNativeOutcome.Success -> outcome.channel
            is QuickRefreshNativeOutcome.NeedsLogin -> outcome.channel
            else -> preferredChannel
        }
        recordPerfProfile("一键刷新", perfChannel, perfStartMs, perfReqStart, perfPhases)
        return outcome
    }

    private suspend fun quickRefreshCoursesInternal(
        context: Context?,
        preferredChannel: SyncChannel,
        savedYear: String,
        savedSem: String,
        savedTermLabel: String,
        preferLegacyWfw: Boolean = false,
        onProgress: (String) -> Unit = {},
        perfPhases: MutableMap<String, Long> = ConcurrentHashMap()
    ): QuickRefreshNativeOutcome = withContext(Dispatchers.IO) {
        val verifyStartMs = System.currentTimeMillis()
        val offCampusTarget = SyncChannel.preferredOffCampus(preferLegacyWfw)
        var activeChannel = when {
            preferredChannel == SyncChannel.WEBVPN && preferLegacyWfw -> SyncChannel.WFW_LEGACY
            preferredChannel == SyncChannel.ON_CAMPUS &&
                context != null &&
                customBaseUrlOverride.isNullOrBlank() &&
                NetworkChannelProbe.shouldPreferOffCampusImmediately(context) -> offCampusTarget
            else -> preferredChannel
        }
        // ---- 乐观快路径（仅 quickRefresh，且仅本地已有明确会话 cookie 时启用）----
        // 有 jw JSESSIONID/route（或 WebVPN ticket / wfw 会话）时，不再先串行等 establishOrVerifySession 的
        // initMenu GET，而是直接跑 options+课表并行；options 内部的 ensureMenuEndpoints 自己会发唯一一次
        // initMenu GET（单飞）并与课表 POST 重叠，把原来串行的 verify RTT 隐藏掉。
        // 无 cookie / saved 学期缺失 / 无 context 时，完全走下面的原路径。
        val optimisticEligible = context != null &&
            savedYear.trim().isNotEmpty() && savedSem.trim().isNotEmpty() &&
            optimisticSessionCookiePresent(activeChannel)
        if (optimisticEligible) {
            if (activeChannel == SyncChannel.WFW_LEGACY) ensureWfwJwProxyCookies()
            onProgress("正在刷新课表...")
            val optimisticOutcome: QuickRefreshNativeOutcome? = try {
                runQuickRefreshAttempt(activeChannel, savedYear, savedSem, savedTermLabel, onProgress, perfPhases)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null // 无法确定的异常：回退原 verify 路径
            }
            if (optimisticOutcome is QuickRefreshNativeOutcome.Success) {
                // 乐观路径成功同样证明会话有效：把 options 内部拿到的菜单缓存标成刚校验，避免后续 warm
                // 一键全同步因 lastVerifiedAt 缺失又串行 GET 一次 initMenu。menuCache 不存在时不伪造新鲜度。
                val readyChannel = optimisticOutcome.channel
                if (menuCache[readyChannel] != null) {
                    lastVerifiedAt[readyChannel] = System.currentTimeMillis()
                    lastReadyChannel = readyChannel
                    cookieStore.flushAsync()
                }
                perfPhases["verify"] = 0L
                return@withContext optimisticOutcome
            }
            if (optimisticOutcome is QuickRefreshNativeOutcome.NeedsLogin) {
                if (optimisticOutcome.isMfa || optimisticOutcome.isWebVpnDenied) {
                    perfPhases["verify"] = 0L
                    return@withContext optimisticOutcome
                }
                // cookie 过期但可能可静默续期：强制校验（会走 CAS 静默续期/通道切换），Ready 后重试一次完整流程
                onProgress("登录状态可能已过期，正在校验并续期...")
                val forceStartMs = System.currentTimeMillis()
                val forcedSession = establishOrVerifySession(activeChannel, forceReverify = true)
                val resolved = resolveQuickRefreshSession(forcedSession, activeChannel, offCampusTarget, context, onProgress)
                perfPhases["verify"] = System.currentTimeMillis() - forceStartMs
                return@withContext when (resolved) {
                    is QuickRefreshSessionResult.Finished -> resolved.outcome
                    is QuickRefreshSessionResult.Ready -> runQuickRefreshAttempt(
                        resolved.channel, savedYear, savedSem, savedTermLabel, onProgress, perfPhases
                    )
                }
            }
            // 其它失败（NetworkError / EvalIntercept / 未知）：回退原 establishOrVerifySession 串行路径，只回退一次。
        }

        onProgress("正在校验教务连接...")
        val session = establishOrVerifySession(activeChannel, forceReverify = false)
        val resolved = resolveQuickRefreshSession(session, activeChannel, offCampusTarget, context, onProgress)
        perfPhases["verify"] = System.currentTimeMillis() - verifyStartMs
        return@withContext when (resolved) {
            is QuickRefreshSessionResult.Finished -> resolved.outcome
            is QuickRefreshSessionResult.Ready -> runQuickRefreshAttempt(
                resolved.channel, savedYear, savedSem, savedTermLabel, onProgress, perfPhases
            )
        }
    }

    /**
     * [quickRefreshCoursesInternal] 在 verify 完成（或乐观快路径）后的公共尾部：options 与 saved 学期课表并行。
     * 原路径与乐观路径共用这一份，避免复制两套 options/新学期/失败语义。
     */
    private suspend fun runQuickRefreshAttempt(
        activeChannel: SyncChannel,
        savedYear: String,
        savedSem: String,
        savedTermLabel: String,
        onProgress: (String) -> Unit,
        perfPhases: MutableMap<String, Long>
    ): QuickRefreshNativeOutcome {
        var targetYear = savedYear.trim()
        var targetSem = savedSem.trim()
        var targetLabel = savedTermLabel.trim()
        val savedTermYear = targetYear
        val savedTermSem = targetSem
        val canPrefetchSavedTerm = savedTermYear.isNotEmpty() && savedTermSem.isNotEmpty()
        var optionsSucceeded = false
        // 每次快刷都确认一次「教务当前默认学年学期」（有 10 分钟缓存，命中 0 请求）：
        // 不能一直沿用上次同步保存的旧代码，否则新学期点「刷新课表」仍刷新上学期。
        //
        // 性能优化：本地已有 savedYear/savedSem 时，把「按 saved 学期拉课表」与「探测当前学期」并行：
        // 正常情况下两者同时返回，省掉 options 这一整跳串行 RTT；若 options 真正解析出不同学期，再取消并
        // 等待 saved 学期结果收尾，然后按新学期重新拉取（见下方 target 比较分支），绝不返回旧学期结果。
        onProgress("正在确认当前学年学期...")
        var savedCourseResult: NativeCallResult<SyncedCoursesNativeResult>? = null
        var earlyOutcome: QuickRefreshNativeOutcome? = null
        coroutineScope {
            val savedCourseJob = if (canPrefetchSavedTerm) {
                async {
                    val t0 = System.currentTimeMillis()
                    val r = syncCoursesAndCalendar(activeChannel, savedTermYear, savedTermSem)
                    perfPhases["courses"] = System.currentTimeMillis() - t0
                    r
                }
            } else {
                null
            }
            val optionsStartMs = System.currentTimeMillis()
            val opts = fetchAcademicOptions(activeChannel)
            perfPhases["options"] = System.currentTimeMillis() - optionsStartMs
            when (opts) {
                is NativeCallResult.Success -> {
                    optionsSucceeded = true
                    val data = opts.data
                    val yOpt = data.yearOptions.getOrNull(data.defaultYearIndex) ?: data.yearOptions.firstOrNull()
                    val sOpt = data.semesterOptions.getOrNull(data.defaultSemesterIndex) ?: data.semesterOptions.firstOrNull()
                    if (yOpt != null && sOpt != null && (!data.isFallback || targetYear.isEmpty() || targetSem.isEmpty())) {
                        if (!data.isFallback && targetYear.isNotEmpty() && targetSem.isNotEmpty() &&
                            (targetYear != yOpt.value || targetSem != sOpt.value)
                        ) {
                            onProgress("已识别新学期：${yOpt.text} ${sOpt.text}，改为刷新当前学期")
                        }
                        targetYear = yOpt.value
                        targetSem = sOpt.value
                        targetLabel = "${yOpt.text} ${sOpt.text}"
                    }
                }
                is NativeCallResult.AuthExpired -> {
                    earlyOutcome = QuickRefreshNativeOutcome.NeedsLogin(
                        channel = activeChannel,
                        resumeUrl = opts.resumeUrl,
                        reason = opts.message,
                        isMfa = opts.isMfa,
                        isWebVpnDenied = opts.isWebVpnDenied
                    )
                }
                is NativeCallResult.EvalIntercept -> {
                    earlyOutcome = QuickRefreshNativeOutcome.Error(opts.message, isEvalIntercept = true)
                }
                is NativeCallResult.Failure -> {
                    if (targetYear.isEmpty() || targetSem.isEmpty()) {
                        val defY = getDefaultAcademicYear()
                        val isFirst = isDefaultFirstSemester()
                        targetYear = defY.toString()
                        targetSem = if (isFirst) "3" else "12"
                        targetLabel = "$defY-${defY + 1} " + if (isFirst) "第一学期" else "第二学期"
                    }
                }
            }
            if (savedCourseJob != null) {
                if (earlyOutcome == null && targetYear == savedTermYear && targetSem == savedTermSem) {
                    // 正常情况：options 与 saved 学期一致（或 options fallback/失败但 saved 仍可用），
                    // 直接复用并行拉到的课表，不再重复 POST。
                    savedCourseResult = savedCourseJob.await()
                } else {
                    // 新学期或 options 要求先登录/评教：取消 saved 学期任务并等它收尾（阻塞 IO 不会立刻响应取消），
                    // 避免旧学期课表请求与新学期请求同时打在同一个 Struts 会话上。
                    savedCourseJob.cancel()
                    savedCourseJob.join()
                }
            }
        }
        if (earlyOutcome != null) return earlyOutcome

        onProgress("正在极速拉取最新课表与校历...")
        val cachedCourse = savedCourseResult
        val cRes: NativeCallResult<SyncedCoursesNativeResult> = if (cachedCourse != null) {
            if (optionsSucceeded && cachedCourse is NativeCallResult.AuthExpired &&
                !cachedCourse.isMfa && !cachedCourse.isWebVpnDenied
            ) {
                // options 在并行分支里可能刚完成静默 CAS 续期（原串行顺序是先 options 后课表），
                // 此时 saved 课表拿到的是续期前的过期结果：按原语义再试一次课表。
                val t0 = System.currentTimeMillis()
                val retried = syncCoursesAndCalendar(activeChannel, targetYear, targetSem)
                perfPhases["courses"] = System.currentTimeMillis() - t0
                retried
            } else {
                cachedCourse
            }
        } else {
            val t0 = System.currentTimeMillis()
            val fetched = syncCoursesAndCalendar(activeChannel, targetYear, targetSem)
            perfPhases["courses"] = System.currentTimeMillis() - t0
            fetched
        }
        return when (cRes) {
            is NativeCallResult.Success -> {
                cookieStore.flushAsync()
                QuickRefreshNativeOutcome.Success(
                    channel = activeChannel,
                    courses = cRes.data.courses,
                    practiceCourses = cRes.data.practiceCourses,
                    startDate = cRes.data.startDate,
                    totalWeeks = cRes.data.totalWeeks,
                    termLabel = targetLabel,
                    yearCode = targetYear,
                    semesterCode = targetSem,
                    detectedCampusId = cRes.data.detectedCampusId,
                    summary = "课表已刷新：最新 ${cRes.data.courses.size} 条课程（已自动保留手动调课）"
                )
            }
            is NativeCallResult.AuthExpired -> {
                QuickRefreshNativeOutcome.NeedsLogin(
                    channel = activeChannel,
                    resumeUrl = cRes.resumeUrl,
                    reason = cRes.message,
                    isMfa = cRes.isMfa,
                    isWebVpnDenied = cRes.isWebVpnDenied
                )
            }
            is NativeCallResult.EvalIntercept -> QuickRefreshNativeOutcome.Error(cRes.message, isEvalIntercept = true)
            is NativeCallResult.Failure -> QuickRefreshNativeOutcome.Error(cRes.message)
        }
    }

    /**
     * 乐观快刷的启用条件（只看本地已有 cookie，不发请求；仅 quickRefresh 调用）：
     * - ON_CAMPUS：jw 域已有 JSESSIONID 或 route（即本地明确存在教务会话）；
     * - WEBVPN：已有 webvpn ticket（外层会话）；若只有 CASTGC 而没有 ticket，仍走原 verify 由它静默换 ticket；
     * - WFW_LEGACY：已有 WFWSESSID 且有 wfw 域 JSESSIONID。
     * 测试环境用 customBaseUrlOverride 作为 jw cookie 域，生产为 https://jw.gdou.edu.cn/。
     */
    private fun optimisticSessionCookiePresent(channel: SyncChannel): Boolean = when (channel) {
        SyncChannel.ON_CAMPUS -> {
            val jwBase = customBaseUrlOverride?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
                ?: "https://jw.gdou.edu.cn"
            val jwCookies = cookieStore.getCookieHeader("$jwBase/").orEmpty()
            jwCookies.contains("JSESSIONID=", ignoreCase = true) || jwCookies.contains("route=", ignoreCase = true)
        }
        SyncChannel.WEBVPN -> hasWebVpnTicketCookie()
        SyncChannel.WFW_LEGACY -> {
            val wfwCookies = cookieStore.getCookieHeader("${wfwRootUrl()}/").orEmpty()
            hasWfwSessionCookie() && wfwCookies.contains("JSESSIONID=", ignoreCase = true)
        }
    }

    private sealed class QuickRefreshSessionResult {
        data class Ready(val channel: SyncChannel) : QuickRefreshSessionResult()
        data class Finished(val outcome: QuickRefreshNativeOutcome) : QuickRefreshSessionResult()
    }

    private suspend fun quickRefreshProbe(context: Context, cached: Boolean): NetworkProbeResult =
        quickRefreshProbeOverrideForTest?.invoke(context)
            ?: if (cached) NetworkChannelProbe.probeCached(context) else NetworkChannelProbe.probe(context)

    /**
     * verify 之后到「可以开始拉课表」之间的原有逻辑（ON_CAMPUS 网络错换通道、校外 Wi-Fi 不弹死登录页、
     * NeedsAuth/NetworkError 映射）。原串行路径与乐观快路径的强制续期回退共用，保证切通道行为一致。
     */
    private suspend fun resolveQuickRefreshSession(
        initialSession: SessionCheckResult,
        initialChannel: SyncChannel,
        offCampusTarget: SyncChannel,
        context: Context?,
        onProgress: (String) -> Unit
    ): QuickRefreshSessionResult {
        var session = initialSession
        var activeChannel = initialChannel

        // If on-campus direct failed due to network error, probe and seamlessly switch off-campus
        if (session is SessionCheckResult.NetworkError && activeChannel == SyncChannel.ON_CAMPUS && context != null) {
            onProgress("直连受限，正在切至校外通道...")
            val probe = quickRefreshProbe(context, cached = false)
            if (probe.state == CampusNetworkState.OFF_CAMPUS_ONLY) {
                activeChannel = offCampusTarget
                session = establishOrVerifySession(activeChannel, forceReverify = true)
            } else if (probe.state == CampusNetworkState.OFFLINE_OR_BLOCKED) {
                return QuickRefreshSessionResult.Finished(
                    QuickRefreshNativeOutcome.Error("当前网络暂未连通学校服务器，请检查流量或先连接校园网")
                )
            }
        }

        // Prevent popping dead ON_CAMPUS login sheet on external non-campus Wi-Fi / VPN when cookies are empty
        if (
            session is SessionCheckResult.NeedsAuth &&
            session.channel == SyncChannel.ON_CAMPUS &&
            context != null &&
            customBaseUrlOverride.isNullOrBlank()
        ) {
            val probe = quickRefreshProbe(context, cached = true)
            if (probe.state == CampusNetworkState.OFF_CAMPUS_ONLY) {
                onProgress("已识别校外网络，正在切换至 WebVPN 通道...")
                activeChannel = offCampusTarget
                session = establishOrVerifySession(activeChannel, forceReverify = false)
            } else if (probe.state == CampusNetworkState.OFFLINE_OR_BLOCKED) {
                return QuickRefreshSessionResult.Finished(
                    QuickRefreshNativeOutcome.Error("当前网络暂未连通学校服务器，请检查流量或先连接校园网")
                )
            }
        }

        return when (session) {
            is SessionCheckResult.NeedsAuth -> QuickRefreshSessionResult.Finished(
                QuickRefreshNativeOutcome.NeedsLogin(
                    channel = session.channel,
                    resumeUrl = session.resumeUrl,
                    reason = session.reason,
                    isMfa = session.isMfa,
                    isWebVpnDenied = session.isWebVpnDenied
                )
            )
            is SessionCheckResult.NetworkError -> QuickRefreshSessionResult.Finished(
                QuickRefreshNativeOutcome.Error(session.message)
            )
            is SessionCheckResult.Ready -> QuickRefreshSessionResult.Ready(session.channel)
        }
    }

    suspend fun syncCoursesAndCalendar(
        channel: SyncChannel,
        academicYear: String,
        semesterCode: String
    ): NativeCallResult<SyncedCoursesNativeResult> = runSyncOperation(
        onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
    ) {
        syncCoursesAndCalendarInternal(channel, academicYear, semesterCode)
    }

    private suspend fun syncCoursesAndCalendarInternal(
        channel: SyncChannel,
        academicYear: String,
        semesterCode: String
    ): NativeCallResult<SyncedCoursesNativeResult> = withContext(Dispatchers.IO) {
        val formBody = "xnm=${urlEncode(academicYear)}&xqm=${urlEncode(semesterCode)}&kzlx=ck&xsdm=&kclbdm="
        var (kbResp, semInfo) = coroutineScope {
            val kbDef = async {
                executeHttp(
                    urlStr = buildJwUrl(channel, "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"),
                    method = "POST",
                    channel = channel,
                    formBody = formBody,
                    expectJson = true
                )
            }
            val semDef = async { fetchSemesterInfo(channel, academicYear, semesterCode) }
            kbDef.await() to semDef.await()
        }

        val kbTrimmed = kbResp.body.trim()
        val kbIsJson = kbResp.statusCode in 200..299 && (kbTrimmed.startsWith("{") || kbTrimmed.startsWith("["))
        if (!kbIsJson && !kbResp.authExpired && !kbResp.isMfa && !kbResp.isWebVpnDenied && !kbResp.networkError) {
            // Pre-warm schedule index once and retry discovered endpoints
            executeHttp(buildJwUrl(channel, "/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"), "GET", channel)
            val discovered = ensureMenuEndpoints(channel)
            val retryEps = LinkedHashSet<String>().apply {
                add("/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151")
                addAll(discovered.scheduleDataEps)
            }
            for (ep in retryEps) {
                currentCoroutineContext().ensureActive()
                val retried = executeHttp(buildJwUrl(channel, ep), "POST", channel, formBody = formBody, expectJson = true)
                val t = retried.body.trim()
                if ((retried.statusCode in 200..299 && (t.startsWith("{") || t.startsWith("["))) ||
                    retried.authExpired || retried.isMfa || retried.isWebVpnDenied
                ) {
                    kbResp = retried
                    break
                }
            }
        }

        if (isAuthExpiredHttpOutcome(kbResp)) {
            invalidateSessionCache(channel)
            return@withContext NativeCallResult.AuthExpired(
                resumeUrl = resolveInteractiveResumeUrl(channel, kbResp.finalUrl),
                message = if (kbResp.isMfa) "需要完成二次安全验证" else "教务登录态已失效，请重新登录",
                isMfa = kbResp.isMfa,
                isWebVpnDenied = kbResp.isWebVpnDenied
            )
        }
        if (kbResp.networkError) {
            return@withContext NativeCallResult.Failure("网络波动或暂未连通教务，请检查网络后重试", isNetworkError = true)
        }
        val raw = kbResp.body
        val trimmed = raw.trim()
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) {
            if (isEvalInterceptHtml(raw)) {
                return@withContext NativeCallResult.EvalIntercept(classifyNonJsonHtml(raw, ""))
            }
            if (isAuthExpiredHtml(raw)) {
                invalidateSessionCache(channel)
                return@withContext NativeCallResult.AuthExpired(
                    resumeUrl = resolveInteractiveResumeUrl(channel, kbResp.finalUrl),
                    message = "登录状态已过期，请重新登录"
                )
            }
            return@withContext NativeCallResult.Failure(
                classifyNonJsonHtml(raw, "教务当前未返回课表数据，请确认已完成登录或评教后重试")
            )
        }

        val root = try {
            json.parseToJsonElement(trimmed) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return@withContext NativeCallResult.Failure("教务课表数据格式异常，请稍后重试")

        val kbList = (root["kbList"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val sjkList = (root["sjkList"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

        val rawCourses = mutableListOf<CourseItem>()
        for (item in kbList) {
            val kcmc = item.str("kcmc")
            val xqj = item.str("xqj")
            val jcs = item.str("jcs")
            val zcd = item.str("zcd")
            if (kcmc.isEmpty() || xqj.isEmpty() || jcs.isEmpty() || zcd.isEmpty()) continue
            val weeks = parseWeeks(zcd)
            val sec = parseSectionRange(jcs) ?: continue
            val day = parseDayOfWeek(xqj) ?: continue
            if (weeks.isEmpty()) continue
            rawCourses.add(
                CourseItem(
                    name = normalizeCourseName(kcmc),
                    teacher = item.str("xm"),
                    location = item.str("cdmc"),
                    dayOfWeek = day,
                    startSection = sec.first,
                    endSection = sec.second,
                    weeks = weeks,
                    credit = item.str("xf"),
                    courseType = item.str("kcxzmc"),
                    examMethod = item.str("khfsmc"),
                    classGroup = item.str("jxbmc"),
                    totalHours = item.str("zxs"),
                    note = normalizeCourseRemark(item.str("xkbz")),
                    isManual = false
                )
            )
        }

        val practiceCourses = mutableListOf<PracticeCourseItem>()
        for (item in sjkList) {
            val pName = normalizeCourseName(item.str("kcmc").ifEmpty { item.str("sjkcgs") })
            if (pName.isEmpty()) continue
            val wTxt = item.str("qsjsz").ifEmpty { item.str("zcd") }
            val noteParts = mutableListOf<String>()
            if (item.str("sjkcgs").isNotEmpty() && item.str("kcmc").isNotEmpty()) {
                val desc = normalizeCourseRemark(item.str("sjkcgs"))
                if (desc.isNotEmpty()) noteParts.add(desc)
            }
            val pLoc = normalizeCourseRemark(item.str("cdmc"))
            if (pLoc.isNotEmpty()) noteParts.add("地点:$pLoc")
            val pHours = normalizeCourseRemark(item.str("zxs"))
            if (pHours.isNotEmpty()) noteParts.add("${pHours}学时")
            practiceCourses.add(
                PracticeCourseItem(
                    name = pName,
                    teacher = item.str("jsxm").ifEmpty { item.str("xm") },
                    weeksText = wTxt,
                    weeks = parseWeeks(wTxt),
                    credit = item.str("xf"),
                    courseType = item.str("kcxzmc").ifEmpty { "实践环节" },
                    note = noteParts.joinToString(" · ")
                )
            )
        }

        val merged = mergeAndDistinctCourses(rawCourses)
        if (merged.isEmpty() && practiceCourses.isEmpty()) {
            return@withContext NativeCallResult.Failure("该学年学期未查询到课程，请核对学年学期选择")
        }
        // 校历与课表是两路请求：校历失败时若还返回成功，上层 replaceSyncedCourses 会沿用旧学期起点，
        // 新课程被算到旧的周次上（20 周后直接整张课表为空）。这里必须 fail-closed。
        if (semInfo?.first.isNullOrBlank()) {
            return@withContext NativeCallResult.Failure(
                "教务校历未返回本学期开学日期，已取消本次课表更新以免沿用旧学期起点，请稍后重试"
            )
        }
        val maxWeek = merged.flatMap { it.weeks }.maxOrNull() ?: 16
        val totalWeeks = maxOf(maxWeek, semInfo?.second ?: 20)
        lastVerifiedAt[channel] = System.currentTimeMillis()
        // 课程同步成功即视为确认了（可能已变化的）当前学年学期：清空空教室上下文/结果缓存，
        // 避免开学换学期后仍用旧 xnm/xqm 的上下文和旧空闲教室结果。
        clearEmptyRoomCaches(channel)
        NativeCallResult.Success(
            SyncedCoursesNativeResult(
                courses = merged,
                practiceCourses = practiceCourses,
                startDate = semInfo?.first,
                totalWeeks = totalWeeks,
                detectedCampusId = detectCampusFromKbList(kbList)
            )
        )
    }

    suspend fun syncGradesAndLevelExams(channel: SyncChannel): NativeCallResult<SyncedGradesNativeResult> =
        runSyncOperation(onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }) {
            syncGradesAndLevelExamsInternal(channel)
        }

    private suspend fun syncGradesAndLevelExamsInternal(channel: SyncChannel): NativeCallResult<SyncedGradesNativeResult> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                suspend fun queryGradesOnce(ep: String, xnmVal: String, xqmVal: String): PaginatedOutcome {
                    return fetchPaginatedJwItems(
                        channel = channel,
                        ep = ep,
                        buildFormForPage = { pageNo ->
                            "xnm=${urlEncode(xnmVal)}&xqm=${urlEncode(xqmVal)}&kcbj=&_search=false&nd=${System.currentTimeMillis()}" +
                                "&queryModel.showCount=200&queryModel.currentPage=$pageNo&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
                        },
                        maxPages = 10,
                        fallbackHint = "需先在教务页确认通知或完成评教"
                    )
                }

                // Start level-exam query in parallel so it NEVER blocks starting the main grade query!
                val lvDef = async { syncLevelExamsGentle(channel) }

                // Fast path: reuse last proven grade endpoint to skip heavy HTML warmup & sequential probing!
                val cachedEp = warmGradeEndpoint(channel)
                if (!cachedEp.isNullOrBlank()) {
                    val fastRes = queryGradesOnce(cachedEp, "", "")
                    if (fastRes.ok) {
                        val mapped = mapGradeItems(fastRes.items)
                        if (mapped.isNotEmpty()) {
                            return@coroutineScope NativeCallResult.Success(SyncedGradesNativeResult(mapped, lvDef.await()))
                        }
                    } else if (fastRes.authExpired || fastRes.isMfa || fastRes.isWebVpnDenied) {
                        lvDef.cancel()
                        invalidateSessionCache(channel)
                        return@coroutineScope NativeCallResult.AuthExpired(
                            resumeUrl = resolveInteractiveResumeUrl(channel, fastRes.resumeUrl),
                            message = if (fastRes.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                            isMfa = fastRes.isMfa,
                            isWebVpnDenied = fastRes.isWebVpnDenied
                        )
                    } else {
                        workingGradeEpCache.remove(channel)
                        warmEndpointStore?.removeGradeEndpoint(channel)
                    }
                }

                val wDef = async {
                    executeHttp(buildJwUrl(channel, "/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005&layout=default"), "GET", channel)
                }
                val mDef = async { ensureMenuEndpoints(channel) }
                val warmResp = wDef.await()
                val discovered = mDef.await()

                val pageDiscovered = mutableListOf<String>()
                if (warmResp.statusCode in 200..299 && warmResp.body.isNotBlank()) {
                    val epRe = Regex("""(/cjcx/cjcx_cx[A-Za-z0-9_]+\.html(?:\?[^'"\s)]*)?)""")
                    epRe.findAll(warmResp.body).forEach { m ->
                        val rawEp = stripProxyPrefix(m.groupValues[1])
                        if (!rawEp.contains("djkscx")) {
                            val sep = if (rawEp.contains("?")) "&" else "?"
                            pageDiscovered.add(if (rawEp.contains("doType=query")) rawEp else "$rawEp${sep}doType=query&gnmkdm=N305005")
                        }
                    }
                }

                val endpoints = LinkedHashSet<String>().apply {
                    addAll(discovered.gradeEps)
                    addAll(pageDiscovered)
                    add("/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305005")
                    add("/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005")
                    add("/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005")
                    add("/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305007")
                    add("/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305007")
                    add("/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305007")
                }

                val workingEps = mutableListOf<String>()
                var confirmedZeroTotal = false
                var lastHttpError = 0
                var htmlHint = ""
                var evalIntercept = false
                var authOutcome: NativeCallResult.AuthExpired? = null

                for (ep in endpoints) {
                    currentCoroutineContext().ensureActive()
                    val res = queryGradesOnce(ep, "", "")
                    if (!res.ok) {
                        if (res.authExpired || res.isMfa || res.isWebVpnDenied) {
                            authOutcome = NativeCallResult.AuthExpired(
                                resumeUrl = resolveInteractiveResumeUrl(channel, res.resumeUrl),
                                message = if (res.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                                isMfa = res.isMfa,
                                isWebVpnDenied = res.isWebVpnDenied
                            )
                            break
                        }
                        if (res.status >= 400) lastHttpError = res.status
                        if (res.isEvalIntercept) evalIntercept = true
                        if (htmlHint.isEmpty() && res.htmlHint.isNotEmpty()) htmlHint = res.htmlHint
                        continue
                    }
                    workingEps.add(ep)
                    if (res.hasTotalResult && res.totalResult == 0) {
                        confirmedZeroTotal = true
                    }
                    val mapped = mapGradeItems(res.items)
                    if (mapped.isNotEmpty()) {
                        workingGradeEpCache[channel] = ep
                        warmEndpointStore?.saveGradeEndpoint(channel, ep)
                        return@coroutineScope NativeCallResult.Success(SyncedGradesNativeResult(mapped, lvDef.await()))
                    }
                }

                if (authOutcome != null) {
                    lvDef.cancel()
                    invalidateSessionCache(channel)
                    return@coroutineScope authOutcome
                }

                if (workingEps.isNotEmpty() && !confirmedZeroTotal) {
                    val curY = getDefaultAcademicYear()
                    val ep = workingEps.first()
                    val yearResults = (0 until 6).map { offset ->
                        async { queryGradesOnce(ep, (curY - offset).toString(), "") }
                    }.awaitAll()
                    var yearAuthOutcome: NativeCallResult.AuthExpired? = null
                    var yearFailureHint = ""
                    var yearFailed = false
                    val seen = HashSet<String>()
                    val collected = mutableListOf<GradeItem>()
                    for (r in yearResults) {
                        currentCoroutineContext().ensureActive()
                        if (!r.ok) {
                            // 近 6 学年是并行补查：任何一年失败都不能当“该年无成绩”静默跳过，否则残缺列表会被当成
                            // 全量成功提交，上层 replaceSyncedGrades 会据此覆盖并丢弃本地缺失年份的历史成绩。
                            if (r.authExpired || r.isMfa || r.isWebVpnDenied) {
                                if (yearAuthOutcome == null) {
                                    yearAuthOutcome = NativeCallResult.AuthExpired(
                                        resumeUrl = resolveInteractiveResumeUrl(channel, r.resumeUrl),
                                        message = if (r.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                                        isMfa = r.isMfa,
                                        isWebVpnDenied = r.isWebVpnDenied
                                    )
                                }
                            } else {
                                yearFailed = true
                                if (yearFailureHint.isEmpty()) {
                                    yearFailureHint = when {
                                        r.isEvalIntercept && r.htmlHint.isNotBlank() -> r.htmlHint
                                        r.status > 0 -> "HTTP ${r.status}"
                                        r.networkError -> "网络中断"
                                        else -> "教务返回异常"
                                    }
                                }
                            }
                            continue
                        }
                        if (r.items.isNotEmpty()) {
                            for (g in mapGradeItems(r.items)) {
                                val key = "${g.academicYear}|${g.semester}|${g.courseName}|${g.score}|${g.examNature}"
                                if (seen.add(key)) collected.add(g)
                            }
                        }
                    }
                    if (yearAuthOutcome != null) {
                        lvDef.cancel()
                        invalidateSessionCache(channel)
                        return@coroutineScope yearAuthOutcome
                    }
                    if (yearFailed) {
                        lvDef.cancel()
                        return@coroutineScope NativeCallResult.Failure(
                            "近 6 学年成绩查询有年份未成功（$yearFailureHint），已取消本次成绩更新以免覆盖历史成绩，请稍后重试"
                        )
                    }
                    if (collected.isNotEmpty()) {
                        return@coroutineScope NativeCallResult.Success(SyncedGradesNativeResult(collected, lvDef.await()))
                    }
                }

                lvDef.cancel()
                if (evalIntercept && htmlHint.isNotEmpty()) return@coroutineScope NativeCallResult.EvalIntercept(htmlHint)
                if (htmlHint.isNotEmpty()) return@coroutineScope NativeCallResult.Failure(htmlHint)
                if (lastHttpError >= 400) {
                    return@coroutineScope NativeCallResult.Failure("成绩接口请求失败(HTTP $lastHttpError)，请刷新后重试")
                }
                NativeCallResult.Failure("暂未获取到成绩（可能当前未出分或需先在教务页确认学业通知）")
            }
        }

    suspend fun syncExams(
        channel: SyncChannel,
        academicYear: String,
        semesterCode: String
    ): NativeCallResult<List<ExamItem>> = runSyncOperation(
        onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
    ) {
        syncExamsInternal(channel, academicYear, semesterCode)
    }

    private suspend fun syncExamsInternal(
        channel: SyncChannel,
        academicYear: String,
        semesterCode: String
    ): NativeCallResult<List<ExamItem>> = withContext(Dispatchers.IO) {
        suspend fun queryExamsOnce(ep: String, qXnm: String, qXqm: String): Pair<PaginatedOutcome, List<ExamItem>> {
            val res = fetchPaginatedJwItems(
                channel = channel,
                ep = ep,
                buildFormForPage = { pageNo ->
                    "xnm=${urlEncode(qXnm)}&xqm=${urlEncode(qXqm)}&ksmcdmb_id=&kch=&kc=&ksrq=&kkbm_id=&_search=false&nd=${System.currentTimeMillis()}" +
                        "&queryModel.showCount=200&queryModel.currentPage=$pageNo&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
                },
                maxPages = 10,
                fallbackHint = "需先在教务页确认通知或完成评教"
            )
            if (!res.ok) return res to emptyList()
            val mapped = mutableListOf<ExamItem>()
            val seen = HashSet<String>()
            for (it in res.items) {
                val courseName = it.str("kcmc")
                if (courseName.isEmpty()) continue
                val yr = it.str("xnmc").ifEmpty { qXnm.ifEmpty { academicYear } }
                val sem = resolveSemesterLabel(it.str("xqmmc"), it.str("xqm"), qXqm, "")
                val timeRaw = it.str("kssj")
                val seat = it.str("zwh")
                val key = "$yr|$sem|$courseName|$timeRaw|$seat"
                if (!seen.add(key)) continue
                val ksmc = it.str("ksmc")
                val mode = it.str("ksfs").ifEmpty { it.str("khfs") }
                val examType = when {
                    ksmc.isNotEmpty() && mode.isNotEmpty() && !ksmc.contains(mode) -> "$ksmc · $mode"
                    ksmc.isNotEmpty() -> ksmc
                    mode.isNotEmpty() -> mode
                    else -> "期末考试"
                }
                mapped.add(
                    ExamItem(
                        academicYear = yr,
                        semester = sem,
                        courseName = courseName,
                        examTimeRaw = timeRaw,
                        location = it.str("cdmc").ifEmpty { ksmc },
                        seatNumber = seat,
                        examType = examType,
                        campus = it.str("cdxqmc"),
                        isManual = false
                    )
                )
            }
            return res to mapped
        }

        // Fast path: reuse last proven exam endpoint to skip heavy HTML warmup GET
        val cachedExamEp = warmExamEndpoint(channel)
        if (!cachedExamEp.isNullOrBlank()) {
            val (fastRes, fastExams) = queryExamsOnce(cachedExamEp, academicYear, semesterCode)
            if (fastRes.ok && fastExams.isNotEmpty()) {
                return@withContext NativeCallResult.Success(fastExams)
            } else if (fastRes.authExpired || fastRes.isMfa || fastRes.isWebVpnDenied) {
                invalidateSessionCache(channel)
                return@withContext NativeCallResult.AuthExpired(
                    resumeUrl = resolveInteractiveResumeUrl(channel, fastRes.resumeUrl),
                    message = if (fastRes.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                    isMfa = fastRes.isMfa,
                    isWebVpnDenied = fastRes.isWebVpnDenied
                )
            } else if (!fastRes.ok) {
                workingExamEpCache.remove(channel)
                warmEndpointStore?.removeExamEndpoint(channel)
            }
        }

        val (_, discovered) = coroutineScope {
            val wDef = async {
                executeHttp(buildJwUrl(channel, "/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105&layout=default"), "GET", channel)
            }
            val mDef = async { ensureMenuEndpoints(channel) }
            wDef.await() to mDef.await()
        }

        val endpoints = LinkedHashSet<String>().apply {
            addAll(discovered.examEps)
            add("/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105")
            add("/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358110")
        }

        var workingEp: String? = null
        var lastHttpError = 0
        var htmlHint = ""
        var evalIntercept = false
        var authOutcome: NativeCallResult.AuthExpired? = null

        for (ep in endpoints) {
            currentCoroutineContext().ensureActive()
            val (res, exams) = queryExamsOnce(ep, academicYear, semesterCode)
            if (!res.ok) {
                if (res.authExpired || res.isMfa || res.isWebVpnDenied) {
                    authOutcome = NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, res.resumeUrl),
                        message = if (res.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                        isMfa = res.isMfa,
                        isWebVpnDenied = res.isWebVpnDenied
                    )
                    break
                }
                if (res.status >= 400) lastHttpError = res.status
                if (res.isEvalIntercept) evalIntercept = true
                if (htmlHint.isEmpty() && res.htmlHint.isNotEmpty()) htmlHint = res.htmlHint
                continue
            }
            if (workingEp == null) workingEp = ep
            if (exams.isNotEmpty()) {
                workingExamEpCache[channel] = ep
                warmEndpointStore?.saveExamEndpoint(channel, ep)
                return@withContext NativeCallResult.Success(exams)
            }
        }

        if (authOutcome != null) {
            invalidateSessionCache(channel)
            return@withContext authOutcome
        }

        if (workingEp != null && semesterCode.isNotEmpty()) {
            val (yearRes, yearExams) = queryExamsOnce(workingEp, academicYear, "")
            if (yearRes.ok && yearExams.isNotEmpty()) return@withContext NativeCallResult.Success(yearExams)
        }
        if (workingEp != null) {
            val (allRes, allExams) = queryExamsOnce(workingEp, "", "")
            if (allRes.ok && allExams.isNotEmpty()) return@withContext NativeCallResult.Success(allExams)
            return@withContext NativeCallResult.Failure("教务已联通，当前学期暂未公布考场安排")
        }
        if (evalIntercept && htmlHint.isNotEmpty()) return@withContext NativeCallResult.EvalIntercept(htmlHint)
        if (htmlHint.isNotEmpty()) return@withContext NativeCallResult.Failure(htmlHint)
        NativeCallResult.Failure(
            if (lastHttpError >= 400) "考试接口请求失败(HTTP $lastHttpError)，请稍后重试"
            else "考试接口暂不可达，请检查网络后重试"
        )
    }

    /**
     * 原生纯 HTTP 自习空教室全量查询（0 WebView！）
     */
    suspend fun queryEmptyClassrooms(
        channel: SyncChannel,
        campusKeyword: String,
        weekNumber: Int,
        dayOfWeek: Int,
        startSection: Int,
        endSection: Int,
        buildingKeyword: String,
        fallbackAcademicYear: String = "",
        fallbackSemesterCode: String = ""
    ): NativeCallResult<EmptyClassroomQueryNativeResult> {
        val perfStartMs = System.currentTimeMillis()
        val perfReqStart = httpRequestCounter.get()
        val outcome = runSyncOperation(
            onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
        ) {
            queryEmptyClassroomsInternal(
                channel, campusKeyword, weekNumber, dayOfWeek, startSection, endSection,
                buildingKeyword, fallbackAcademicYear, fallbackSemesterCode
            )
        }
        recordPerfProfile("查空教室", channel, perfStartMs, perfReqStart, emptyMap())
        return outcome
    }

    private suspend fun queryEmptyClassroomsInternal(
        channel: SyncChannel,
        campusKeyword: String,
        weekNumber: Int,
        dayOfWeek: Int,
        startSection: Int,
        endSection: Int,
        buildingKeyword: String,
        fallbackAcademicYear: String = "",
        fallbackSemesterCode: String = ""
    ): NativeCallResult<EmptyClassroomQueryNativeResult> = withSilentCasRetry(
        channel = channel,
        isRetryableAuthExpired = { res ->
            res is NativeCallResult.AuthExpired && !res.isMfa && !res.isWebVpnDenied
        },
        mapRenewNeedsAuth = { renewalNeedsAuthToNative(channel, it) }
    ) {
        withContext(Dispatchers.IO) {
        val queryStartMs = System.currentTimeMillis()
        val w = weekNumber.coerceIn(1, 25)
        val d = dayOfWeek.coerceIn(1, 7)
        val s1 = startSection.coerceIn(1, 12)
        val s2 = endSection.coerceIn(s1, 12)
        val bKw = buildingKeyword.trim()

        fun formatRoomResult(allMatchedMap: Map<String, EmptyClassroomItem>, fromCache: Boolean): NativeCallResult.Success<EmptyClassroomQueryNativeResult> {
            val rooms = if (bKw.isEmpty()) {
                allMatchedMap.values.toList()
            } else {
                allMatchedMap.values.filter { it.roomName.contains(bKw) || it.building.contains(bKw) }
            }
            val primeCount = rooms.count { r ->
                !NON_PRIME_ROOM_RE.containsMatchIn(r.roomName) &&
                    !NON_PRIME_TYPE_RE.containsMatchIn(r.roomType) &&
                    !NON_PRIME_BLD_RE.containsMatchIn(r.building)
            }
            val buildingCount = rooms.map { it.building }.toSet().size
            recordDiagnostic(
                action = "查空教室",
                channel = channel,
                startMs = queryStartMs,
                ok = true,
                detail = if (fromCache) "命中缓存 · ${rooms.size} 间" else "直取 ${rooms.size} 间"
            )
            return NativeCallResult.Success(
                EmptyClassroomQueryNativeResult(
                    rooms = rooms,
                    summary = "${campusKeyword}校区 · 共 $primeCount 间自习教室（全校区共 ${rooms.size} 间 · 覆盖 $buildingCount 栋教学楼）"
                )
            )
        }

        val ctxRes = resolveEmptyRoomQueryContext(channel, campusKeyword, fallbackAcademicYear, fallbackSemesterCode)
        val ctx = when (ctxRes) {
            is NativeCallResult.Success -> ctxRes.data
            is NativeCallResult.AuthExpired -> return@withContext ctxRes
            is NativeCallResult.EvalIntercept -> return@withContext ctxRes
            is NativeCallResult.Failure -> {
                recordDiagnostic("查空教室", channel, queryStartMs, false, ctxRes.message)
                return@withContext ctxRes
            }
        }
        // 结果缓存必须绑定实际解析出的学年/学期/校区上下文：只按周次/星期/节次做 key 会把上学期
        // （或旧 fallback 上下文）下算出的空闲教室复用给新学期。
        val queryCacheKey = "${channel.name}|${campusKeyword.trim()}|${ctx.xnm}|${ctx.xqm}|${ctx.xqhId}|$w|$d|$s1|$s2"
        val cachedRooms = emptyRoomQueryCache[queryCacheKey]
        if (cachedRooms != null && System.currentTimeMillis() - cachedRooms.first < 3 * 60_000L) {
            return@withContext formatRoomResult(cachedRooms.second, fromCache = true)
        }

        val zcdMask = 1L shl (w - 1)
        val blocks = mutableListOf<Pair<Int, Int>>()
        if (s2 - s1 >= 2) {
            var cur = s1
            while (cur <= s2) {
                blocks.add(cur to minOf(cur + 1, s2))
                cur += 2
            }
        } else {
            blocks.add(s1 to s2)
        }

        // Sequential per-block fetch avoids Struts2 session clash on cdjy_cxKxcdlb when intersecting 1-4 / 5-8
        val blockResults = mutableListOf<List<JsonObject>>()
        for ((bs, be) in blocks) {
            currentCoroutineContext().ensureActive()
            val res = fetchEmptyRoomBlock(channel, ctx, zcdMask, d, bs, be, "")
            if (!res.ok) {
                if (res.authExpired || res.isMfa || res.isWebVpnDenied) {
                    invalidateSessionCache(channel)
                    return@withContext NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, res.resumeUrl),
                        message = "教务登录态已过期，请重新登录后再查询空教室",
                        isMfa = res.isMfa,
                        isWebVpnDenied = res.isWebVpnDenied
                    )
                }
                val errHint = res.htmlHint.ifBlank { "空教室接口暂未返回数据，请稍后重试" }
                recordDiagnostic("查空教室", channel, queryStartMs, false, errHint)
                return@withContext NativeCallResult.Failure(
                    errHint,
                    isNetworkError = res.networkError
                )
            }
            blockResults.add(res.items)
        }

        val firstMap = normalizeEmptyRooms(blockResults.first(), campusKeyword)
        val otherMaps = blockResults.drop(1).map { normalizeEmptyRooms(it, campusKeyword) }
        val intersected = LinkedHashMap<String, EmptyClassroomItem>()
        for ((key, item) in firstMap) {
            if (otherMaps.any { !it.containsKey(key) }) continue
            intersected[key] = item
        }
        if (emptyRoomQueryCache.size >= 16) {
            emptyRoomQueryCache.clear()
        }
        emptyRoomQueryCache[queryCacheKey] = System.currentTimeMillis() to intersected
        formatRoomResult(intersected, fromCache = false)
        }
    }

    /**
     * 原生纯 HTTP 单间教室全天（1-10节共5大节）空闲时间轴探测（0 WebView！）
     */
    suspend fun inspectRoomDaySchedule(
        channel: SyncChannel,
        campusKeyword: String,
        weekNumber: Int,
        dayOfWeek: Int,
        buildingName: String,
        roomName: String,
        fallbackAcademicYear: String = "",
        fallbackSemesterCode: String = ""
    ): NativeCallResult<RoomDayScheduleNativeResult> = runSyncOperation(
        onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
    ) {
        inspectRoomDayScheduleInternal(
            channel, campusKeyword, weekNumber, dayOfWeek, buildingName, roomName,
            fallbackAcademicYear, fallbackSemesterCode
        )
    }

    private suspend fun inspectRoomDayScheduleInternal(
        channel: SyncChannel,
        campusKeyword: String,
        weekNumber: Int,
        dayOfWeek: Int,
        buildingName: String,
        roomName: String,
        fallbackAcademicYear: String = "",
        fallbackSemesterCode: String = ""
    ): NativeCallResult<RoomDayScheduleNativeResult> = withSilentCasRetry(
        channel = channel,
        isRetryableAuthExpired = { res ->
            res is NativeCallResult.AuthExpired && !res.isMfa && !res.isWebVpnDenied
        },
        mapRenewNeedsAuth = { renewalNeedsAuthToNative(channel, it) }
    ) {
        withContext(Dispatchers.IO) {
        val w = weekNumber.coerceIn(1, 25)
        val d = dayOfWeek.coerceIn(1, 7)
        val targetRaw = roomName.trim()
        val targetCore = targetRaw.replace(Regex("[（(][^）)]*[）)]$"), "").trim()
        val targetBld = buildingName.trim()
        val shortNoBld = if (targetBld.isNotEmpty() && targetCore.startsWith(targetBld)) {
            targetCore.removePrefix(targetBld).trimStart('-', '—', ' ')
        } else targetCore
        val qKw = (if (shortNoBld.length >= 2) shortNoBld else targetCore).ifEmpty { targetRaw }

        val ctxRes = resolveEmptyRoomQueryContext(channel, campusKeyword, fallbackAcademicYear, fallbackSemesterCode)
        val ctx = when (ctxRes) {
            is NativeCallResult.Success -> ctxRes.data
            is NativeCallResult.AuthExpired -> return@withContext ctxRes
            is NativeCallResult.EvalIntercept -> return@withContext ctxRes
            is NativeCallResult.Failure -> return@withContext ctxRes
        }

        val zcdMask = 1L shl (w - 1)
        val dayBlocks = listOf(1 to 2, 3 to 4, 5 to 6, 7 to 8, 9 to 10)
        val results = arrayOfNulls<List<JsonObject>>(dayBlocks.size)
        var activeKw = qKw
        var switchedToFull = false

        for ((idx, pair) in dayBlocks.withIndex()) {
            currentCoroutineContext().ensureActive()
            var res = fetchEmptyRoomBlock(channel, ctx, zcdMask, d, pair.first, pair.second, activeKw)
            if (!res.ok && activeKw.isNotEmpty()) {
                activeKw = ""
                switchedToFull = true
                res = fetchEmptyRoomBlock(channel, ctx, zcdMask, d, pair.first, pair.second, "")
            }
            if (res.authExpired || res.isMfa || res.isWebVpnDenied) {
                invalidateSessionCache(channel)
                return@withContext NativeCallResult.AuthExpired(
                    resumeUrl = resolveInteractiveResumeUrl(channel, res.resumeUrl),
                    message = "教务登录态已过期，请重新登录",
                    isMfa = res.isMfa,
                    isWebVpnDenied = res.isWebVpnDenied
                )
            }
            results[idx] = if (res.ok) res.items else null
        }

        if (activeKw.isNotEmpty() && !switchedToFull && results.all { it != null && it.isEmpty() }) {
            for ((idx, pair) in dayBlocks.withIndex()) {
                currentCoroutineContext().ensureActive()
                val res = fetchEmptyRoomBlock(channel, ctx, zcdMask, d, pair.first, pair.second, "")
                if (res.authExpired || res.isMfa || res.isWebVpnDenied) {
                    invalidateSessionCache(channel)
                    return@withContext NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, res.resumeUrl),
                        message = "教务登录态已过期，请重新登录",
                        isMfa = res.isMfa,
                        isWebVpnDenied = res.isWebVpnDenied
                    )
                }
                results[idx] = if (res.ok) res.items else null
            }
        }
        // 任一大节查询失败都不能当作「没有查到该教室」→ 被误判为有课；缺失时段时整次失败重试。
        if (results.any { it == null }) {
            return@withContext NativeCallResult.Failure("部分时段空教室查询失败，未能确认该教室是否空闲，请稍后重试")
        }

        var resolvedName = targetRaw
        var resolvedBuilding = targetBld
        var resolvedSeats = ""
        var resolvedType = ""
        val bCore = targetBld.removeSuffix("楼")

        val slots = dayBlocks.mapIndexed { idx, pair ->
            val items = results[idx].orEmpty()
            var matched: JsonObject? = null
            for (it in items) {
                val mc = it.str("cdmc")
                val b = it.str("jxlmc").ifEmpty { it.str("lh") }
                val bOk = targetBld.isEmpty() || if (b.isNotEmpty()) (b == targetBld || b.contains(bCore)) else (mc.contains(bCore) || mc == targetRaw)
                val rOk = mc == targetRaw || mc == targetCore ||
                    mc.replace(Regex("[（(][^）)]*[）)]$"), "").trim() == targetCore ||
                    (items.size == 1 && mc.contains(qKw))
                if (bOk && rOk) {
                    matched = it
                    break
                }
            }
            if (matched == null && targetBld.isEmpty() && items.size == 1) {
                matched = items.first()
            }
            if (matched != null) {
                resolvedName = matched.str("cdmc").ifEmpty { targetRaw }
                if (resolvedBuilding.isEmpty()) resolvedBuilding = matched.str("jxlmc").ifEmpty { matched.str("lh") }
                if (resolvedSeats.isEmpty()) resolvedSeats = matched.str("kwzws").ifEmpty { matched.str("zws") }
                if (resolvedType.isEmpty()) resolvedType = matched.str("cdlbmc")
            }
            ClassroomSlotStatus(
                startSection = pair.first,
                endSection = pair.second,
                isFree = matched != null,
                matchedRoomName = matched?.str("cdmc").orEmpty(),
                seats = matched?.let { it.str("kwzws").ifEmpty { it.str("zws") } }.orEmpty(),
                roomType = matched?.str("cdlbmc").orEmpty()
            )
        }

        NativeCallResult.Success(
            RoomDayScheduleNativeResult(
                campusLabel = campusKeyword,
                building = resolvedBuilding,
                roomName = resolvedName,
                weekNumber = w,
                dayOfWeek = d,
                seats = resolvedSeats,
                roomType = resolvedType,
                slots = slots
            )
        )
        }
    }

    // ==================== 内部协议实现与解析 ====================

    private data class EmptyRoomCtx(val xnm: String, val xqm: String, val xqhId: String)

    private suspend fun resolveEmptyRoomQueryContext(
        channel: SyncChannel,
        campusKeyword: String,
        fallbackYear: String,
        fallbackSem: String
    ): NativeCallResult<EmptyRoomCtx> {
        val cacheKey = "${channel.name}|${campusKeyword.trim()}|${fallbackYear.trim()}|${fallbackSem.trim()}"
        val cached = emptyRoomCtxCache[cacheKey]
        if (cached != null && System.currentTimeMillis() - cached.first < 10 * 60_000L) {
            return NativeCallResult.Success(cached.second)
        }
        var xnm = fallbackYear.ifBlank { getDefaultAcademicYear().toString() }
        var xqm = fallbackSem.ifBlank { if (isDefaultFirstSemester()) "3" else "12" }
        var xqhId = when {
            campusKeyword.contains("湖光") -> "1"
            campusKeyword.contains("海滨") -> "2"
            campusKeyword.contains("阳江") -> "BBF8A51ACEA2144EE053768926D2788B"
            campusKeyword.contains("霞山") -> "3"
            else -> ""
        }
        val resp = executeHttp(buildJwUrl(channel, "/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default"), "GET", channel)
        if (isAuthExpiredHttpOutcome(resp)) {
            invalidateSessionCache(channel)
            return NativeCallResult.AuthExpired(
                resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                message = "请先完成教务登录后再查询空教室",
                isMfa = resp.isMfa,
                isWebVpnDenied = resp.isWebVpnDenied
            )
        }
        // 不允许网络失败/非 2xx/空页/被网关改写的未知页沿用旧 fallback 学年学期继续查：
        // 那会得到空或错误学期的教室列表并缓存下来，用户只看到“共 0 间”却没有任何错误提示。
        if (resp.networkError) {
            return NativeCallResult.Failure(
                "网络波动或暂未连通学校教务，未能确认空教室查询的学年学期，请检查网络后重试",
                isNetworkError = true
            )
        }
        if (resp.statusCode !in 200..299) {
            return NativeCallResult.Failure(
                "空教室查询页请求失败（HTTP ${resp.statusCode}），未能确认学年学期，请稍后重试",
                isNetworkError = true
            )
        }
        if (resp.body.isBlank()) {
            return NativeCallResult.Failure(
                "空教室查询页返回为空，未能确认学年学期，请稍后重试",
                isNetworkError = true
            )
        }
        if (isAuthExpiredHtml(resp.body)) {
            invalidateSessionCache(channel)
            return NativeCallResult.AuthExpired(
                resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                message = "教务登录态已过期，请重新登录后再查询空教室"
            )
        }
        val html = resp.body
        var termSignal = false
        val dmCx = parseSelectOptionsFromHtml(html, "dm_cx")
        val dmVal = dmCx.selectedValue
        if (dmVal.contains("-")) {
            val parts = dmVal.split("-")
            if (parts[0].isNotBlank()) {
                xnm = parts[0].trim()
                termSignal = true
            }
            if (parts.getOrNull(1)?.isNotBlank() == true) {
                xqm = parts[1].trim()
                termSignal = true
            }
        }
        val xnmSel = parseSelectOptionsFromHtml(html, "xnm").selectedValue
        val xqmSel = parseSelectOptionsFromHtml(html, "xqm").selectedValue
        if (xnmSel.isNotBlank()) {
            xnm = xnmSel
            termSignal = true
        }
        if (xqmSel.isNotBlank()) {
            xqm = xqmSel
            termSignal = true
        }
        val xqSel = parseSelectOptionsFromHtml(html, "xqh_id")
        if (xqSel.options.isNotEmpty()) {
            val matched = xqSel.options.firstOrNull { campusKeyword.isNotBlank() && it.text.contains(campusKeyword) }
            if (matched != null) xqhId = matched.value
            else if (xqhId.isEmpty()) xqhId = xqSel.options.first().value
        }
        if (!termSignal && xqSel.options.isEmpty()) {
            // 200 但既没有认证提示也没有任何预期选择器：不能拿本地 fallback 上下文当“成功”去查。
            return NativeCallResult.Failure(
                classifyNonJsonHtml(resp.body, "空教室查询页未返回可用的学年学期信息，请稍后重试")
            )
        }
        val resolved = EmptyRoomCtx(xnm, xqm, xqhId)
        // 只有页面显式给出学年/学期才缓存上下文；fallback 值（可能来自旧 settings）不再被缓存 10 分钟。
        if (termSignal) {
            emptyRoomCtxCache[cacheKey] = System.currentTimeMillis() to resolved
        }
        return NativeCallResult.Success(resolved)
    }

    private suspend fun fetchEmptyRoomBlock(
        channel: SyncChannel,
        ctx: EmptyRoomCtx,
        zcdMask: Long,
        dow: Int,
        secStart: Int,
        secEnd: Int,
        roomKeyword: String
    ): PaginatedOutcome {
        var jcdMask = 0L
        for (sec in secStart..secEnd) {
            jcdMask += 1L shl (sec - 1)
        }
        return fetchPaginatedJwItems(
            channel = channel,
            ep = "/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155",
            buildFormForPage = { pageNo ->
                "fwzt=cx&xqh_id=${urlEncode(ctx.xqhId)}&xnm=${urlEncode(ctx.xnm)}&xqm=${urlEncode(ctx.xqm)}" +
                    "&cdlb_id=&cdejlb_id=&qszws=&jszws=&cdmc=${urlEncode(roomKeyword)}" +
                    "&lh=&jyfs=0&cdjylx=&zcd=$zcdMask&xqj=$dow&jcd=$jcdMask" +
                    "&_search=false&nd=${System.currentTimeMillis() + secStart}" +
                    "&queryModel.showCount=1000&queryModel.currentPage=$pageNo&queryModel.sortName=cdbh&queryModel.sortOrder=asc&time=0"
            },
            maxPages = 10,
            fallbackHint = ""
        )
    }

    private suspend fun syncLevelExamsGentle(channel: SyncChannel): List<LevelExamItem> {
        val discovered = ensureMenuEndpoints(channel)
        val eps = LinkedHashSet<String>().apply {
            addAll(discovered.levelExamEps)
            add("/cjcx/djkscx_cxXsDjksxxIndex.html?doType=query&gnmkdm=N305010")
            add("/cjcx/djkscx_cxXsDjksxxIndex.html?doType=query&gnmkdm=N358115")
        }
        for (ep in eps) {
            currentCoroutineContext().ensureActive()
            val res = fetchPaginatedJwItems(
                channel = channel,
                ep = ep,
                buildFormForPage = { pageNo ->
                    "_search=false&nd=${System.currentTimeMillis()}&queryModel.showCount=200&queryModel.currentPage=$pageNo&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
                },
                maxPages = 5,
                fallbackHint = ""
            )
            if (!res.ok) continue
            val mapped = mutableListOf<LevelExamItem>()
            val seen = HashSet<String>()
            for (it in res.items) {
                val examName = it.str("djksmc").ifEmpty { it.str("ksmc") }
                val score = it.str("cj").ifEmpty { it.str("zcj").ifEmpty { it.str("dj") } }
                if (examName.isEmpty() || score.isEmpty()) continue
                val date = it.str("ksrq").ifEmpty { it.str("xnmc") }
                val detail = formatLevelExamDetail(it)
                val key = "$examName|$score|$date"
                if (seen.add(key)) {
                    mapped.add(LevelExamItem(examName = examName, score = score, examDate = date, detail = detail))
                }
            }
            if (mapped.isNotEmpty()) return mapped
        }
        return emptyList()
    }

    private suspend fun fetchSemesterInfo(channel: SyncChannel, xnm: String, xqm: String): Pair<String?, Int>? {
        val cacheKey = "${channel.name}|$xnm|$xqm"
        val cached = semesterInfoCache[cacheKey]
        if (cached != null && System.currentTimeMillis() - cached.first < 30 * 60_000L) {
            return cached.second
        }
        val resp = executeHttp(
            urlStr = buildJwUrl(channel, "/kbcx/xskbcxZccx_cxZcByXnxq.html?gnmkdm=N2154"),
            method = "POST",
            channel = channel,
            formBody = "xnm=${urlEncode(xnm)}&xqm=${urlEncode(xqm)}",
            expectJson = true
        )
        if (resp.statusCode !in 200..299) return null
        val trimmed = resp.body.trim()
        if (!trimmed.startsWith("[")) return null
        val arr = try { json.parseToJsonElement(trimmed) as? JsonArray } catch (_: Exception) { null } ?: return null
        if (arr.isEmpty()) return null
        var maxWeekNo = 0
        for (el in arr) {
            val n = (el as? JsonObject)?.get("zs")?.let { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            if (n != null && n in 1..30 && n > maxWeekNo) maxWeekNo = n
        }
        val startDate = findSemesterStartDate(arr)
        // 无法解析开学日期时不写 30 分钟负缓存，否则一次解析失败会被缓存半小时
        if (startDate.isNullOrBlank()) return null
        val result = startDate to (if (maxWeekNo > 0) maxWeekNo else arr.size)
        semesterInfoCache[cacheKey] = System.currentTimeMillis() to result
        return result
    }

    private suspend fun ensureMenuEndpoints(channel: SyncChannel): DiscoveredMenuEndpoints {
        menuCache[channel]?.let { return it }
        // 单飞菜单发现：成绩/等级考/考试模块并发启动时只会真正 GET 一次 index_initMenu；等待者共享这一次
        // 的成功或失败（空结果）——失败后不会被串行放大成多轮超时。
        return singleFlight(menuFlights, channel) {
            menuCache[channel]?.let { return@singleFlight it }
            val resp = executeHttp(buildJwUrl(channel, "/xtgl/index_initMenu.html?jsdm=xs"), "GET", channel)
            if (resp.statusCode in 200..299 && resp.body.isNotBlank() && !isAuthExpiredHtml(resp.body)) {
                val parsed = parseMenuEndpoints(resp.body)
                menuCache[channel] = parsed
                parsed
            } else {
                DiscoveredMenuEndpoints()
            }
        }
    }

    private suspend fun fetchPaginatedJwItems(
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
        if (isAuthExpiredHttpOutcome(resp1)) {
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
        val trimmed1 = resp1.body.trim()
        if (resp1.statusCode !in 200..299 || !(trimmed1.startsWith("{") || trimmed1.startsWith("["))) {
            val eval = trimmed1.isNotEmpty() && isEvalInterceptHtml(resp1.body)
            val exp = !eval && trimmed1.isNotEmpty() && isAuthExpiredHtml(resp1.body)
            return PaginatedOutcome(
                ok = false,
                status = resp1.statusCode,
                items = emptyList(),
                totalResult = 0,
                hasTotalResult = false,
                authExpired = exp,
                resumeUrl = resp1.finalUrl,
                isEvalIntercept = eval,
                htmlHint = if (trimmed1.isNotEmpty()) classifyNonJsonHtml(resp1.body, fallbackHint) else ""
            )
        }

        val parsed1 = try { json.parseToJsonElement(trimmed1) } catch (_: Exception) { null }
            ?: return PaginatedOutcome(false, resp1.statusCode, emptyList(), 0, false, htmlHint = classifyNonJsonHtml(resp1.body, fallbackHint))

        val (firstItems, totalPage, totalResult, hasTotalResult) = extractJsonPageMeta(parsed1)
        val allItems = firstItems.toMutableList()
        if (totalPage > 1) {
            val limit = minOf(totalPage, cap)
            for (pageNo in 2..limit) {
                currentCoroutineContext().ensureActive()
                val respN = executeHttp(
                    urlStr = buildJwUrl(channel, ep),
                    method = "POST",
                    channel = channel,
                    formBody = buildFormForPage(pageNo),
                    expectJson = true
                )
                if (isAuthExpiredHttpOutcome(respN)) {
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
                val tN = respN.body.trim()
                if (respN.statusCode !in 200..299 || !(tN.startsWith("{") || tN.startsWith("["))) {
                    val evalN = tN.isNotEmpty() && isEvalInterceptHtml(respN.body)
                    val expN = !evalN && tN.isNotEmpty() && isAuthExpiredHtml(respN.body)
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
                            evalN -> classifyNonJsonHtml(respN.body, fallbackHint)
                            expN -> "登录状态已过期，请重新登录"
                            respN.statusCode !in 200..299 ->
                                "分页数据获取失败（HTTP ${respN.statusCode}），本次未覆盖本地数据，请稍后重试"
                            tN.isNotEmpty() -> classifyNonJsonHtml(respN.body, fallbackHint)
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
                        htmlHint = classifyNonJsonHtml(respN.body, fallbackHint)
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
                if (allItems.size >= totalResult) break
            }
        }
        // 任何一页失败都不允许以 ok=true 返回「半套数据」，否则调用方会用不完整列表整体覆盖本地历史成绩/考试。
        if (allItems.size < totalResult) {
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

    private data class PageMeta(
        val first: List<JsonObject>,
        val totalPage: Int,
        val totalResult: Int,
        val hasTotalResult: Boolean
    )

    private fun extractJsonPageMeta(element: JsonElement): PageMeta {
        return when (element) {
            is JsonArray -> {
                val list = element.mapNotNull { it as? JsonObject }
                PageMeta(list, 1, list.size, false)
            }
            is JsonObject -> {
                val items = (element["items"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
                val totalPage = (element["totalPage"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 1
                val rawTotal = (element["totalResult"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                PageMeta(items, totalPage, rawTotal ?: items.size, rawTotal != null)
            }
            else -> PageMeta(emptyList(), 1, 0, false)
        }
    }

    /**
     * 登录态过期判定（统一入口）：
     * - 重定向/最终页已确认落到 CAS 登录、MFA、WebVPN denied，或 401/901 时，直接算过期；
     * - 403 不再一律算过期：只有响应体出现认证表单/强认证提示，或最终 URL 落在 authserver/cas/login/
     *   二次验证路径（风控/统一认证）等可靠证据时才判过期。
     * - 其余 403（模块未开放、无权限、猜测端点不存在）是端点级业务错误，交给 classifyNonJsonHtml 映射，
     *   并应继续探测下一个候选端点，不能清空会话缓存或逼用户重复登录。
     */
    private fun isAuthExpiredHttpOutcome(resp: HttpOutcome): Boolean {
        if (resp.authExpired || resp.isMfa || resp.isWebVpnDenied) return true
        if (isAuthExpiredStatus(resp.statusCode)) return true
        if (resp.statusCode != 403) return false
        if (resp.body.isNotBlank() && isAuthExpiredHtml(resp.body)) return true
        val lower = resp.finalUrl.lowercase(Locale.US)
        if (lower.contains("/authserver/") || lower.contains("/cas/login")) return true
        return GdouSyncScript.isMfaUrl(lower)
    }

    /**
     * 核心原生 HTTP 执行器：
     * - 手动跟随 302 重定向以精确保存/传递每一跳 Cookie
     * - 自动处理 http 广海域名 -> https 升级与 WebVPN /http/<auth_hex>/ -> /https/<auth_hex>/
     * - 自动识别 MFA / WebVPN denied / 认证表单终止重定向
     * - 对 502/503/504 与 jw 负载均衡断连自动清 ADCCookie 退避重试
     */
    private suspend fun executeHttp(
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
        val opEpoch = operationEpoch()
        for (attempt in 0 until cap) {
            currentCoroutineContext().ensureActive()
            if (sessionEpoch.get() != opEpoch) return abortedHttpOutcome(urlStr)
            httpRequestCounter.incrementAndGet()
            val outcome = executeHttpOnce(urlStr, method, channel, formBody, expectJson, timeoutMs, opEpoch)
            lastOutcome = outcome
            if (sessionEpoch.get() != opEpoch) return abortedHttpOutcome(urlStr)
            val transient5xx = outcome.statusCode in listOf(502, 503, 504) ||
                (outcome.statusCode == 500 && urlStr.contains("/sso/jziotlogin", ignoreCase = true))
            if (!transient5xx && !outcome.networkError) return outcome
            if (outcome.nonRetriableNetwork) {
                engineLog(warn = true, msg = "httpAbortNonRetriable ch=${channel.name} url=${sanitizeUrlForLog(urlStr)} err=${outcome.errorDetail}")
                return outcome
            }
            // Off-campus / VPN blackhole: TCP SYN never reached campus gateway within 3.5s, fail fast instead of looping 30s
            if (channel == SyncChannel.ON_CAMPUS && outcome.tcpConnectTimedOut) {
                engineLog(warn = true, msg = "httpFailFastConnectTimeout ch=${channel.name} url=${sanitizeUrlForLog(urlStr)}")
                return outcome
            }
            if (attempt < cap - 1) {
                engineLog(warn = true, msg = "httpRetry#${attempt + 1} ch=${channel.name} code=${outcome.statusCode} url=${sanitizeUrlForLog(urlStr)} err=${outcome.errorDetail}")
                if (channel == SyncChannel.ON_CAMPUS) {
                    cookieStore.clearCookieByPrefix("https://jw.gdou.edu.cn/", "ADCCookie")
                } else if (channel == SyncChannel.WFW_LEGACY) {
                    cookieStore.clearCookieByPrefix("${wfwRootUrl()}/", "ADCCookie")
                }
                delay(280L * (attempt + 1))
            }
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

        data class HopCookie(val host: String, val path: String, val name: String, val value: String)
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
            for (i in 1 until parts.size) {
                val attr = parts[i].trim()
                if (attr.startsWith("path=", ignoreCase = true)) {
                    val p = attr.substringAfter("=").trim()
                    if (p.isNotEmpty()) cookiePath = p
                }
            }
            return HopCookie(host, cookiePath, name, value)
        }

        fun pathMatchesCookie(reqPath: String, cookiePath: String): Boolean {
            if (cookiePath == "/") return true
            if (!reqPath.startsWith(cookiePath)) return false
            if (reqPath.length == cookiePath.length || cookiePath.endsWith("/")) return true
            return reqPath[cookiePath.length] == '/'
        }

        for (hop in 0 until 12) {
            currentCoroutineContext().ensureActive()
            if (sessionEpoch.get() != opEpoch) {
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")
            }
            if (!isAllowedRequestUrl(currentUrl)) {
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "拦截了非广海官方域名的跳转")
            }
            var conn: HttpURLConnection? = null
            var connectCompleted = false
            var sentCookieNames = ""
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
                    val matchingHops = hopCookies
                        .filter { it.host == curHost && pathMatchesCookie(curPath, it.path) }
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
                    sentCookieNames = effectivePairs.joinToString(",") { it.substringBefore("=").trim() }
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
                if (sessionEpoch.get() != opEpoch) {
                    return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")
                }
                val setCookies = extractSetCookieHeaders(conn)
                if (setCookies.isNotEmpty()) {
                    cookieStore.saveResponseCookies(currentUrl, setCookies)
                    for (raw in setCookies) {
                        parseSetCookieToHop(currentUrl, raw)?.let { hc ->
                            hopCookies.removeAll { it.host == hc.host && it.path == hc.path && it.name.equals(hc.name, ignoreCase = true) }
                            hopCookies.add(hc)
                        }
                    }
                    // Keep wfw's urlss pinned to jw.gdou.edu.cn so redirects don't hijack proxy target to file.gdou.edu.cn
                    if (channel == SyncChannel.WFW_LEGACY &&
                        !isWfwRootTicketFlow &&
                        setCookies.any { it.startsWith("urlss=", ignoreCase = true) && !it.contains("jw.gdou.edu.cn", ignoreCase = true) }
                    ) {
                        ensureWfwJwProxyCookies()
                    }
                }
                val recvCookieSummary = setCookies.joinToString(",") { raw ->
                    val parsed = parseSetCookieToHop(currentUrl, raw)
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
                    engineLog(
                        warn = channel == SyncChannel.WFW_LEGACY,
                        msg = "httpHop#$hop ch=${channel.name} $code ${sanitizeUrlForLog(currentUrl)} -> ${sanitizeUrlForLog(nextUrl)} sent=[$sentCookieNames] recv=[$recvCookieSummary]"
                    )

                    val lowerNext = nextUrl.lowercase(Locale.US)
                    if (lowerNext.contains("/wengine-vpn/denied") || lowerNext.contains("/wengine-vpn/failed")) {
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
                    val finalTitle = TITLE_RE.find(body)?.groupValues?.getOrNull(1)?.replace(WS_RE, " ")?.trim().orEmpty().take(40)
                    engineLog(
                        warn = true,
                        msg = "httpFinal#$hop ch=WFW_LEGACY $code ${sanitizeUrlForLog(currentUrl)} sent=[$sentCookieNames] recv=[$recvCookieSummary] title=[$finalTitle] len=${body.length}"
                    )
                }

                val lowerFinal = currentUrl.lowercase(Locale.US)
                if (lowerFinal.contains("/wengine-vpn/denied") || lowerFinal.contains("/wengine-vpn/failed") ||
                    body.contains("未在本地用户库注册") || body.contains("没有权限访问该资源")
                ) {
                    return HttpOutcome(code, currentUrl, body, ct, authExpired = true, isWebVpnDenied = true)
                }
                if (GdouSyncScript.isMfaUrl(currentUrl)) {
                    return HttpOutcome(code, currentUrl, body, ct, authExpired = true, isMfa = true)
                }
                val landedOnAuthGate = (lowerFinal.contains("/authserver/") ||
                    lowerFinal.contains("/cas/login") ||
                    (GdouSyncScript.extractHostLower(currentUrl) == GdouSyncScript.extractHostLower(webVpnRootUrl()) &&
                        URI(currentUrl).path.orEmpty().trimEnd('/') == "/login"))
                if (landedOnAuthGate && (hasAuthFormDom(body) || isStrongAuthExpiredHtml(body))) {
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
            } catch (e: Exception) {
                try { conn?.disconnect() } catch (_: Throwable) {}
                return HttpOutcome(0, currentUrl, "", "", networkError = true, errorDetail = e.message ?: "请求异常")
            }
        }
        return HttpOutcome(0, currentUrl, "", "", authExpired = true, errorDetail = "重定向次数过多，请重新登录")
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
        val stream = if (isGzip) GZIPInputStream(rawStream) else rawStream
        val bos = ByteArrayOutputStream()
        stream.use { input ->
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
        return bos.toString(Charsets.UTF_8.name())
    }

    private fun isAllowedRequestUrl(urlStr: String): Boolean {
        if (allowLoopbackForTest) {
            val h = GdouSyncScript.extractHostLower(urlStr)
            if (h == "127.0.0.1" || h == "localhost") return true
        }
        return GdouJsBridge.isTrustedGdouOrigin(urlStr)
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
        val authHttpPrefix = "${webVpnRootUrl()}/http/${GdouSyncScript.WEBVPN_AUTH_HEX}/"
        if (upgraded.startsWith(authHttpPrefix, ignoreCase = true)) {
            return "${webVpnRootUrl()}/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/" +
                upgraded.substring(authHttpPrefix.length)
        }
        if (channel == SyncChannel.WEBVPN) {
            val jwPrefix = "https://jw.gdou.edu.cn"
            if (upgraded.equals(jwPrefix, ignoreCase = true)) {
                return "${webVpnRootUrl()}/https/${GdouSyncScript.WEBVPN_JW_HEX}/"
            }
            if (upgraded.startsWith("$jwPrefix/", ignoreCase = true)) {
                return "${webVpnRootUrl()}/https/${GdouSyncScript.WEBVPN_JW_HEX}" + upgraded.substring(jwPrefix.length)
            }
        }
        // 3. On WFW_LEGACY, keep every jw.gdou.edu.cn redirect inside wfw root so Path=/sso & Path=/ JSESSIONID cookies stay valid off-campus!
        if (channel == SyncChannel.WFW_LEGACY) {
            val jwPrefix = "https://jw.gdou.edu.cn"
            if (upgraded.equals(jwPrefix, ignoreCase = true)) {
                return "${wfwRootUrl()}/"
            }
            if (upgraded.startsWith("$jwPrefix/", ignoreCase = true)) {
                return wfwRootUrl() + upgraded.substring(jwPrefix.length)
            }
            val wfwNestedPrefix = "${wfwRootUrl()}/https://jw.gdou.edu.cn"
            if (upgraded.startsWith("$wfwNestedPrefix/", ignoreCase = true)) {
                return wfwRootUrl() + upgraded.substring(wfwNestedPrefix.length)
            }
        }
        return upgraded
    }

    private fun resolveInteractiveResumeUrl(channel: SyncChannel, finalUrl: String): String {
        val trimmed = finalUrl.trim()
        if (trimmed.isNotEmpty() && isAllowedRequestUrl(trimmed)) {
            val lower = trimmed.lowercase(Locale.US)
            val isProxiedWebVpnAuth = channel == SyncChannel.WEBVPN &&
                GdouSyncScript.extractHostLower(trimmed) == GdouSyncScript.extractHostLower(webVpnRootUrl()) &&
                lower.contains("/authserver/")
            if (GdouSyncScript.isMfaUrl(lower) ||
                lower.contains("/wengine-vpn/denied") ||
                lower.contains("/wengine-vpn/failed") ||
                isProxiedWebVpnAuth
            ) {
                return trimmed
            }
        }
        return channel.authStartUrl()
    }

    private fun buildJwUrl(channel: SyncChannel, relativePath: String): String {
        val clean = stripProxyPrefix(relativePath)
        val base = when {
            !customBaseUrlOverride.isNullOrBlank() -> customBaseUrlOverride.trimEnd('/')
            channel == SyncChannel.WEBVPN && !webVpnHostOverride.isNullOrBlank() ->
                "${webVpnHostOverride.trimEnd('/')}/https/${GdouSyncScript.WEBVPN_JW_HEX}"
            channel == SyncChannel.WFW_LEGACY && !wfwHostOverride.isNullOrBlank() ->
                wfwHostOverride.trimEnd('/')
            else -> channel.baseJwUrl(null)
        }
        return base + clean
    }

    private fun mapGradeItems(items: List<JsonObject>): List<GradeItem> {
        val out = mutableListOf<GradeItem>()
        val seen = HashSet<String>()
        for (it in items) {
            val courseName = it.str("kcmc")
            if (courseName.isEmpty()) continue
            val xnmRaw = it.str("xnm")
            val xnmText = it.str("xnmmc").ifEmpty {
                xnmRaw.toIntOrNull()?.let { y -> "$y-${y + 1}" } ?: "未知学年"
            }
            val semText = resolveSemesterLabel(it.str("xqmmc"), it.str("xqm"), "", "第一学期")
            val jd = it.doubleVal("jd")
            val xf = it.doubleVal("xf")
            val subParts = mutableListOf<String>()
            it.str("pscj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("平时:$s") }
            it.str("qzcj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("期中:$s") }
            it.str("sycj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("实验:$s") }
            it.str("qmcj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("期末:$s") }
            val score = it.str("cj").ifEmpty { it.str("bfzcj") }
            val examNature = resolveGradeExamNature(it.str("ksxz"), it.str("cxbj"), it.str("kcbj"))
            val key = "$xnmText|$semText|$courseName|$score|$examNature"
            if (!seen.add(key)) continue
            out.add(
                GradeItem(
                    academicYear = xnmText,
                    semester = semText,
                    courseName = courseName,
                    score = score,
                    gradePoint = jd,
                    credit = xf,
                    courseType = it.str("kcxzmc").ifEmpty { it.str("kclbmc") },
                    examNature = examNature,
                    teacher = it.str("jsxm").ifEmpty { it.str("rkjs") },
                    breakdown = subParts.joinToString(" · "),
                    isSimulated = false
                )
            )
        }
        return out
    }

    private fun normalizeEmptyRooms(rawItems: List<JsonObject>, fallbackCampus: String): LinkedHashMap<String, EmptyClassroomItem> {
        val map = LinkedHashMap<String, EmptyClassroomItem>()
        for (it in rawItems) {
            val roomName = it.str("cdmc").ifEmpty { it.str("cdbh") }
            if (roomName.isEmpty()) continue
            var building = it.str("jxlmc").ifEmpty { it.str("lh") }
            val roomType = it.str("cdlbmc").ifEmpty { "普通教室" }
            if (NON_STUDY_BLD_RE.containsMatchIn(building) ||
                NON_STUDY_TYPE_RE.containsMatchIn(roomType) ||
                NON_STUDY_ROOM_RE.containsMatchIn(roomName)
            ) {
                continue
            }
            if (building.isEmpty()) {
                building = BUILDING_PREFIX_RE.find(roomName)?.groupValues?.getOrNull(1) ?: "综合教学区"
            }
            val key = "$building|$roomName"
            if (!map.containsKey(key)) {
                map[key] = EmptyClassroomItem(
                    roomName = roomName,
                    building = building,
                    roomType = roomType,
                    seats = it.str("kwzws").ifEmpty { it.str("zws") },
                    campus = it.str("xqmc").ifEmpty { fallbackCampus }
                )
            }
        }
        return map
    }

    private fun JsonObject.str(key: String): String {
        val p = this[key] as? JsonPrimitive ?: return ""
        val raw = p.contentOrNull ?: return ""
        return if (raw == "null") "" else raw.trim()
    }

    private fun JsonObject.doubleVal(key: String): Double {
        val p = this[key] as? JsonPrimitive ?: return 0.0
        return p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull() ?: 0.0
    }

    companion object {
        private const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

        private val CAS_TICKET_RE = Regex("""[?&]ticket=([^&#\s]+)""", RegexOption.IGNORE_CASE)
        private val TITLE_RE = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
        private val HEAD_RE = Regex("""<head\b[^>]*>[\s\S]*?</head>""", RegexOption.IGNORE_CASE)
        private val COMMENT_RE = Regex("""<!--[\s\S]*?-->""")
        private val SCRIPT_RE = Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
        private val STYLE_RE = Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
        private val NOSCRIPT_RE = Regex("""<noscript\b[^>]*>[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE)
        private val TAG_RE = Regex("""<[^>]+>""")
        private val WS_RE = Regex("""\s+""")

        private val JW_MODULE_DOM_RE = Regex(
            """id\s*=\s*["'](?:xnm|xqm|xqh_id|cdNav|yhxx|tabGrid|ajaxForm)["']|clickMenu\s*\(""",
            RegexOption.IGNORE_CASE
        )
        private val AUTH_FORM_DOM_RE = Regex(
            """id\s*=\s*["']?(?:loginFromId|pwdFromId|phoneFromId|pwdEncryptSalt|cas-login|yhm)["']?|name\s*=\s*["']mm["']|wengine-vpn/js/css/login\.css|action\s*=\s*["'][^"']*/authserver/login|/wengine-vpn/(?:denied|failed)|cas_login=true""",
            RegexOption.IGNORE_CASE
        )
        private val STRONG_AUTH_TITLE_RE = Regex(
            """统一身份认证|web\s*vpn|webvpn|用户登录|访问被拒绝|访问出错|多因子|cas\s*login|登录""",
            RegexOption.IGNORE_CASE
        )
        private val STRONG_AUTH_BODY_RE = Regex(
            """统一身份认证平台|请先登录|登录超时|会话超时|会话已过期|会话已失效|重新登录|未在本地用户库注册|您没有权限访问该资源|该网站无法访问""",
            RegexOption.IGNORE_CASE
        )
        private val SHORT_AUTH_RAW_RE = Regex(
            """login_slogin|login_tickit|authserver/login|cas/login|请先登录|登录超时|会话超时|会话已过期|重新登录""",
            RegexOption.IGNORE_CASE
        )
        private val WEAK_AUTH_BODY_RE = Regex(
            """统一身份认证|用户登录|web\s*vpn|webvpn|统一认证""",
            RegexOption.IGNORE_CASE
        )
        private val WEAK_AUTH_RAW_RE = Regex(
            """cas_login|wengine-vpn/denied|wengine-vpn/failed""",
            RegexOption.IGNORE_CASE
        )
        private val EVAL_INTERCEPT_RE = Regex(
            """(?:完成|未通过|未完成|请先)[^<\n]{0,16}(?:教学评价|评教|问卷)|(?:教学评价|问卷调查|课程未通过)[^<\n]{0,20}(?:未通过|确认后方可|未完成)|确认后方可(?:进行|查询|进入|使用|操作)|你有课程未通过|未通过.*(?:评价|评教)|(?:评价|评教).*未通过"""
        )

        private val CLICK_MENU_RE = Regex("""clickMenu\(\s*['"]([A-Za-z0-9_]+)['"]\s*,\s*['"]([^'"]+)['"](?:\s*,\s*['"]([^'"]*)['"])?""")
        private val OPTION_RE = Regex("""<option\b([^>]*)>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
        private val VALUE_ATTR_RE = Regex("""value\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
        private val SELECTED_ATTR_RE = Regex("""\bselected\b""", RegexOption.IGNORE_CASE)

        private val NON_STUDY_BLD_RE = Regex("""线上教学|无楼号|体育课场地|田径运动场|体育场|体育馆|动物科学基地|动物医院|林学后山基地|林果楼|^工厂$""")
        private val NON_STUDY_TYPE_RE = Regex("""网络教室|运动场|操场|录像""")
        private val NON_STUDY_ROOM_RE = Regex("""网络教学平台|腾讯会议|钉钉直播|微信直播|超星平台|腾讯课堂|线上教学|^校外$|足球场|篮球场|排球场|网球场|羽毛球|游泳池|校道|田径运动场|台球室|乒乓球室|健身室|牛舍|鸡舍|羊舍|动物房|室外基地|后山基地|气象观测场|大厅前空地""")
        private val BUILDING_PREFIX_RE = Regex("""^(第二实验综合楼|轮机实验楼|水产科技楼|海科楼一|艺海楼[ABC]?|广学楼|明德楼|钟海楼|博文楼|兴教楼|兴海楼|兴农楼|望海楼|图海楼|海科楼|海博楼|海驰楼|海润楼|慎思楼|厚为楼|博学楼|明辨楼|海纳楼|海行楼|济航楼|厚德楼|铭德楼|海阳馆|济海楼|电教楼|实验楼|教学楼)""")
        private val NON_PRIME_ROOM_RE = Regex("""实验室|实训|机房|语音|画室|琴房|多功能厅|咖啡|活动中心""")
        private val NON_PRIME_TYPE_RE = Regex("""语音室|计算机房|多功能计算机房|设计教室|画室|绘图教室|艺术类|声乐|键盘|琴房|舞蹈|实验剧场""")
        private val NON_PRIME_BLD_RE = Regex("""工程训练中心|轮机实验楼|水产科技楼|第二实验综合楼|智能制造""")

        /**
         * 1x1 透明 PNG（用于认证 WebView 拦截 3.23MB one1.png / 492KB login_bg.png 等纯装饰背景图，大幅加速登录页打开）
         */
        val TRANSPARENT_1X1_PNG: ByteArray = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
            0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
            0x42, 0x60, 0x82.toByte()
        )

        /**
         * 判断认证页静态请求是否为纯装饰超大背景图（绝不拦截验证码、二维码、校徽、CSS/JS）。
         */
        fun isHeavyDecorativeAuthAsset(url: String?): Boolean {
            val lower = url.orEmpty().lowercase(Locale.US)
            if (lower.isBlank()) return false
            return lower.contains("/gdouthemedz/static/dzimages/one") ||
                lower.contains("/gdouthemedz/static/web/images/login_bg") ||
                lower.contains("/gdouthemedz/static/dzimages/goleft") ||
                lower.contains("/gdouthemedz/static/dzimages/goright") ||
                lower.contains("/shiyongbanzhu.html")
        }

        internal data class HtmlParts(val raw: String, val title: String, val visibleText: String)

        internal fun extractHtmlParts(rawText: String?): HtmlParts {
            val raw = rawText.orEmpty()
            val title = TITLE_RE.find(raw)?.groupValues?.getOrNull(1)?.replace(WS_RE, " ")?.trim().orEmpty()
            val noHead = HEAD_RE.replace(raw, " ")
            val noScripts = NOSCRIPT_RE.replace(
                STYLE_RE.replace(
                    SCRIPT_RE.replace(
                        COMMENT_RE.replace(noHead, " "),
                        " "
                    ),
                    " "
                ),
                " "
            )
            val visible = TAG_RE.replace(noScripts, " ").replace(WS_RE, " ").trim()
            return HtmlParts(raw, title, visible)
        }

        fun hasJwModuleDom(rawText: String?): Boolean = JW_MODULE_DOM_RE.containsMatchIn(rawText.orEmpty())

        fun hasAuthFormDom(rawText: String?): Boolean = AUTH_FORM_DOM_RE.containsMatchIn(rawText.orEmpty())

        fun isStrongAuthExpiredHtml(rawText: String?): Boolean {
            val p = extractHtmlParts(rawText)
            val hasJw = hasJwModuleDom(p.raw)
            if (hasAuthFormDom(p.raw) && !hasJw) return true
            if (STRONG_AUTH_TITLE_RE.containsMatchIn(p.title) && !hasJw) return true
            if (STRONG_AUTH_BODY_RE.containsMatchIn(p.visibleText) && !hasJw) return true
            if (!hasJw && p.visibleText.length < 80 && SHORT_AUTH_RAW_RE.containsMatchIn(p.raw)) return true
            return false
        }

        fun isEvalInterceptHtml(rawText: String?): Boolean {
            if (isStrongAuthExpiredHtml(rawText)) return false
            val p = extractHtmlParts(rawText)
            return EVAL_INTERCEPT_RE.containsMatchIn(p.visibleText)
        }

        /**
         * 401/901 是明确的未认证/会话失效；403 还可能是模块级无权限，必须由 [isAuthExpiredHttpOutcome]
         * 结合响应体（认证表单/强认证提示）或最终 URL（authserver / cas/login / MFA）再判断。
         */
        fun isAuthExpiredStatus(status: Int): Boolean = status == 401 || status == 901

        fun isAuthExpiredHtml(rawText: String?): Boolean {
            if (isStrongAuthExpiredHtml(rawText)) return true
            val p = extractHtmlParts(rawText)
            if (hasJwModuleDom(p.raw)) return false
            return WEAK_AUTH_BODY_RE.containsMatchIn(p.visibleText) || WEAK_AUTH_RAW_RE.containsMatchIn(p.raw)
        }

        fun classifyNonJsonHtml(rawText: String?, fallbackMsg: String): String {
            val t = rawText.orEmpty()
            if (isEvalInterceptHtml(t)) {
                return "需先在正方教务页确认通知或完成教学评价后再同步"
            }
            if (isAuthExpiredHtml(t)) {
                return "登录状态已过期，请重新登录"
            }
            if (Regex("无操作权限|无权限|未开放|非查询时间").containsMatchIn(t)) {
                return "教务当前暂未开放该查询入口"
            }
            return fallbackMsg.ifBlank { "教务返回了非数据页，请稍后重试" }
        }

        fun stripProxyPrefix(rawPath: String?): String {
            var s = rawPath.orEmpty().trim()
            if (s.isEmpty()) return "/"
            s = s.replace(Regex("""^https?://[^/]+""", RegexOption.IGNORE_CASE), "")
            s = s.replace(Regex("""^/https?://[^/]+""", RegexOption.IGNORE_CASE), "")
            s = s.replace(Regex("""^/(?:http|https|https-\d+|http-\d+)/[0-9a-f]{16,}""", RegexOption.IGNORE_CASE), "")
            return if (s.startsWith("/")) s else "/$s"
        }

        fun parseMenuEndpoints(html: String): DiscoveredMenuEndpoints {
            val gradeEps = LinkedHashSet<String>()
            val examEps = LinkedHashSet<String>()
            val levelExamEps = LinkedHashSet<String>()
            val scheduleIndexEps = LinkedHashSet<String>()
            val scheduleDataEps = LinkedHashSet<String>()
            val dynamicLinks = mutableListOf<DynamicMenuEntry>()
            val seenDynamic = HashSet<String>()

            CLICK_MENU_RE.findAll(html).forEach { m ->
                val code = m.groupValues[1]
                val path = stripProxyPrefix(m.groupValues[2])
                val title = m.groupValues.getOrNull(3).orEmpty().trim()
                val sep = if (path.contains("?")) "&" else "?"
                if (path.contains("djkscx")) {
                    levelExamEps.add("$path${sep}doType=query&gnmkdm=$code")
                } else if (path.contains("/cjcx/")) {
                    gradeEps.add("$path${sep}doType=query&gnmkdm=$code")
                }
                if (path.contains("/kwgl/") && path.contains("kscx")) {
                    examEps.add("$path${sep}doType=query&gnmkdm=$code")
                }
                if (path.contains("/kbcx/") && path.contains("xskbcx")) {
                    val hasGm = path.contains("gnmkdm=")
                    scheduleIndexEps.add(if (hasGm) path else "$path${sep}gnmkdm=$code&layout=default")
                    scheduleDataEps.add("/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=$code")
                }
                if (title.isNotEmpty() && seenDynamic.add("$code|$path")) {
                    val navPath = if (path.contains("gnmkdm=")) path else "$path${sep}gnmkdm=$code&layout=default"
                    dynamicLinks.add(DynamicMenuEntry(code, navPath, title))
                }
            }
            return DiscoveredMenuEndpoints(
                gradeEps = gradeEps.toList(),
                examEps = examEps.toList(),
                levelExamEps = levelExamEps.toList(),
                scheduleIndexEps = scheduleIndexEps.toList(),
                scheduleDataEps = scheduleDataEps.toList(),
                dynamicLinks = dynamicLinks
            )
        }

        data class ParsedSelectOptions(
            val options: List<TermOption>,
            val defaultIndex: Int,
            val selectedValue: String
        )

        fun parseSelectOptionsFromHtml(html: String, idOrName: String): ParsedSelectOptions {
            val selectRe = Regex(
                """<select\b[^>]*(?:id|name)\s*=\s*["']${Regex.escape(idOrName)}["'][^>]*>([\s\S]*?)</select>""",
                RegexOption.IGNORE_CASE
            )
            val match = selectRe.find(html) ?: return ParsedSelectOptions(emptyList(), 0, "")
            val inner = match.groupValues[1]
            val opts = mutableListOf<TermOption>()
            var defIdx = 0
            OPTION_RE.findAll(inner).forEach { om ->
                val attrs = om.groupValues[1]
                val vm = VALUE_ATTR_RE.find(attrs)
                val value = (vm?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: "").trim()
                if (value.isEmpty()) return@forEach
                val text = TAG_RE.replace(om.groupValues[2], "").replace("&nbsp;", " ").replace(WS_RE, " ").trim().ifEmpty { value }
                if (SELECTED_ATTR_RE.containsMatchIn(attrs)) {
                    defIdx = opts.size
                }
                opts.add(TermOption(value, text))
            }
            val selectedVal = opts.getOrNull(defIdx)?.value.orEmpty()
            return ParsedSelectOptions(opts, defIdx, selectedVal)
        }

        fun formatSemesterText(rawVal: String, rawText: String): String {
            val v = rawVal.trim()
            val t = rawText.trim()
            if (v == "3" || t == "1") return "第一学期"
            if (v == "12" || t == "2") return "第二学期"
            if (v == "16" || t == "3") return "第三学期"
            return t.ifEmpty { v }
        }

        fun parseWeeks(weekStr: String): List<Int> {
            if (weekStr.isBlank()) return emptyList()
            val groups = weekStr.replace(Regex("[，、;；]"), ",").split(",")
            val weeks = sortedSetOf<Int>()
            val rangeRe = Regex("""第?(\d+)\s*[-~～]\s*(\d+)\s*周?""")
            val singleRe = Regex("""第?(\d+)\s*周?""")
            for (g in groups) {
                val item = g.trim()
                val rm = rangeRe.find(item)
                val sm = if (rm == null) singleRe.find(item) else null
                val s: Int
                val e: Int
                if (rm != null) {
                    s = rm.groupValues[1].toIntOrNull() ?: continue
                    e = rm.groupValues[2].toIntOrNull() ?: continue
                } else if (sm != null) {
                    val n = sm.groupValues[1].toIntOrNull() ?: continue
                    s = n
                    e = n
                } else continue
                if (s < 1 || e < s || e > 40) continue
                val oddOnly = item.contains("(单)") || item.contains("（单）") || item.contains("单周")
                val evenOnly = item.contains("(双)") || item.contains("（双）") || item.contains("双周")
                for (w in s..e) {
                    if (oddOnly && w % 2 == 0) continue
                    if (evenOnly && w % 2 != 0) continue
                    weeks.add(w)
                }
            }
            return weeks.toList()
        }

        fun parseSectionRange(sectionStr: String): Pair<Int, Int>? {
            val m = Regex("""(\d+)\s*(?:[-~～]\s*(\d+))?""").find(sectionStr) ?: return null
            val s = m.groupValues[1].toIntOrNull() ?: return null
            val e = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: s
            if (s < 1 || e < s) return null
            return s to e
        }

        fun parseDayOfWeek(raw: String): Int? {
            raw.trim().toIntOrNull()?.takeIf { it in 1..7 }?.let { return it }
            val s = raw.trim()
            return when {
                s.contains("一") || s.contains("1") -> 1
                s.contains("二") || s.contains("2") -> 2
                s.contains("三") || s.contains("3") -> 3
                s.contains("四") || s.contains("4") -> 4
                s.contains("五") || s.contains("5") -> 5
                s.contains("六") || s.contains("6") -> 6
                s.contains("日") || s.contains("天") || s.contains("7") -> 7
                else -> null
            }
        }

        fun normalizeCourseName(rawName: String): String {
            val name = rawName.trim()
            val m = Regex("""^[（(]([^（）()]+)[）)]\s*""").find(name) ?: return name
            val rest = name.substring(m.range.last + 1)
            return if (rest.isNotEmpty()) "$rest(${m.groupValues[1]})" else name
        }

        fun normalizeCourseRemark(raw: String): String {
            val s = raw.replace(Regex("""[\u00a0\s]+"""), " ").trim()
            return if (s.isEmpty() || s == "无" || s == "-" || s == "--" || s == "null") "" else s
        }

        private fun mergeNoteText(a: String, b: String): String {
            val na = a.trim()
            val nb = b.trim()
            if (na.isEmpty()) return nb
            if (nb.isEmpty() || na.contains(nb)) return na
            if (nb.contains(na)) return nb
            return "$na · $nb"
        }

        fun mergeAndDistinctCourses(courses: List<CourseItem>): List<CourseItem> {
            if (courses.size <= 1) return courses
            val list = courses.map { it.copy(weeks = it.weeks.distinct().sorted()) }
                .sortedWith(
                    compareBy<CourseItem> { it.name }
                        .thenBy { it.teacher }
                        .thenBy { it.location }
                        .thenBy { it.dayOfWeek }
                        .thenBy { it.weeks.joinToString(",") }
                        .thenBy { it.startSection }
                )
            val step1 = mutableListOf<CourseItem>()
            var cur = list.first()
            for (i in 1 until list.size) {
                val nxt = list[i]
                val sameMeta = cur.name == nxt.name &&
                    cur.teacher == nxt.teacher &&
                    cur.location == nxt.location &&
                    cur.dayOfWeek == nxt.dayOfWeek &&
                    cur.weeks == nxt.weeks
                if (sameMeta && cur.endSection + 1 == nxt.startSection) {
                    cur = cur.copy(endSection = nxt.endSection, note = mergeNoteText(cur.note, nxt.note))
                } else if (sameMeta && cur.startSection == nxt.startSection && cur.endSection == nxt.endSection) {
                    cur = cur.copy(note = mergeNoteText(cur.note, nxt.note))
                } else {
                    step1.add(cur)
                    cur = nxt
                }
            }
            step1.add(cur)

            val sorted2 = step1.sortedWith(
                compareBy<CourseItem> { it.name }
                    .thenBy { it.teacher }
                    .thenBy { it.location }
                    .thenBy { it.dayOfWeek }
                    .thenBy { it.startSection }
                    .thenBy { it.endSection }
            )
            val step2 = mutableListOf<CourseItem>()
            cur = sorted2.first()
            for (i in 1 until sorted2.size) {
                val nxt = sorted2[i]
                val sameSlot = cur.name == nxt.name &&
                    cur.teacher == nxt.teacher &&
                    cur.location == nxt.location &&
                    cur.dayOfWeek == nxt.dayOfWeek &&
                    cur.startSection == nxt.startSection &&
                    cur.endSection == nxt.endSection
                if (sameSlot) {
                    cur = cur.copy(
                        weeks = (cur.weeks + nxt.weeks).distinct().sorted(),
                        note = mergeNoteText(cur.note, nxt.note)
                    )
                } else {
                    step2.add(cur)
                    cur = nxt
                }
            }
            step2.add(cur)
            return step2
        }

        private fun normalizeDate(raw: String): String? {
            val m = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})""").find(raw) ?: return null
            return "${m.groupValues[1]}-${m.groupValues[2].padStart(2, '0')}-${m.groupValues[3].padStart(2, '0')}"
        }

        private fun findSemesterStartDate(el: JsonElement?): String? {
            if (el == null) return null
            when (el) {
                is JsonPrimitive -> return normalizeDate(el.contentOrNull.orEmpty())
                is JsonArray -> {
                    val w1 = el.firstOrNull { item ->
                        val o = item as? JsonObject ?: return@firstOrNull false
                        val zs = (o["zs"] as? JsonPrimitive)?.contentOrNull
                        val zsmc = (o["zsmc"] as? JsonPrimitive)?.contentOrNull
                        zs == "1" || zsmc == "1"
                    } ?: el.firstOrNull()
                    findSemesterStartDate(w1)?.let { return it }
                    for (item in el) {
                        findSemesterStartDate(item)?.let { return it }
                    }
                    return null
                }
                is JsonObject -> {
                    for (f in listOf("zrq", "zcrq", "rq", "ksrq")) {
                        (el[f] as? JsonPrimitive)?.contentOrNull?.let { s ->
                            normalizeDate(s)?.let { return it }
                        }
                    }
                    for (v in el.values) {
                        findSemesterStartDate(v)?.let { return it }
                    }
                    return null
                }
            }
        }

        private fun detectCampusFromKbList(kbList: List<JsonObject>): String {
            var huguang = 0
            var haibin = 0
            var yangjiang = 0
            val hgRe = Regex("""广学楼|明德楼|钟海楼|博文楼|兴海楼|兴教楼|兴农楼|望海楼|图海楼|艺海楼|海科楼|海博楼|水产科技楼|第二实验综合楼|主楼|科技楼""")
            val yjRe = Regex("""慎思楼|海纳楼|厚为楼|博学楼|明辨楼|海科楼一|海行楼|济航楼|海阳馆|海驰楼|海润楼|厚德楼|铭德楼""")
            val hbRe = Regex("""^实\d|海滨|轮机实验楼|电教楼|济海楼""")
            for (raw in kbList) {
                val xq = ((raw["xqmc"] as? JsonPrimitive)?.contentOrNull ?: (raw["cdxqmc"] as? JsonPrimitive)?.contentOrNull).orEmpty()
                val loc = (raw["cdmc"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                when {
                    xq.contains("湖光") -> huguang += 3
                    xq.contains("海滨") -> haibin += 3
                    xq.contains("阳江") -> yangjiang += 3
                }
                when {
                    hgRe.containsMatchIn(loc) -> huguang += 1
                    yjRe.containsMatchIn(loc) -> yangjiang += 1
                    hbRe.containsMatchIn(loc) -> haibin += 1
                }
            }
            val best = listOf("huguang" to huguang, "haibin" to haibin, "yangjiang" to yangjiang).maxByOrNull { it.second }
            return if (best != null && best.second > 0) best.first else ""
        }

        fun resolveSemesterLabel(xqmmc: String, xqm: String, fallbackXqm: String, defaultLabel: String): String {
            val xq = xqmmc.trim()
            if (xq == "1" || xq == "第一学期") return "第一学期"
            if (xq == "2" || xq == "第二学期") return "第二学期"
            if (xq == "3" || xq == "第三学期") return "第三学期"
            if (xq.isNotEmpty()) return xq
            val code = xqm.trim().ifEmpty { fallbackXqm.trim() }
            return when (code) {
                "3" -> "第一学期"
                "12" -> "第二学期"
                "16" -> "第三学期"
                else -> defaultLabel
            }
        }

        fun resolveGradeExamNature(ksxz: String, cxbj: String, kcbj: String): String {
            val rawKsxz = ksxz.trim()
            val rawCxbj = cxbj.trim()
            val rawKcbj = kcbj.trim()
            val isRetake = rawCxbj == "1" || rawCxbj == "是" || rawCxbj.contains("重修") || rawKcbj.contains("重修")
            if (isRetake && (rawKsxz.isEmpty() || rawKsxz == "正常考试" || rawKsxz == "初修")) return "重修"
            if (rawKcbj.isNotEmpty() && rawKcbj != "主修" && (rawKsxz.isEmpty() || rawKsxz == "正常考试")) return rawKcbj
            return rawKsxz.ifEmpty { "正常考试" }
        }

        private fun formatLevelExamDetail(it: JsonObject): String {
            fun s(k: String): String = (it[k] as? JsonPrimitive)?.contentOrNull?.takeUnless { v -> v == "null" }?.trim().orEmpty()
            val parts = mutableListOf<String>()
            s("tlcj").takeIf { it.isNotEmpty() }?.let { parts.add("听力:$it") }
            s("ydcj").takeIf { it.isNotEmpty() }?.let { parts.add("阅读:$it") }
            s("xzcj").takeIf { it.isNotEmpty() }?.let { parts.add("写作:$it") }
            s("zhcj").takeIf { it.isNotEmpty() }?.let { parts.add("综合:$it") }
            s("bscj").takeIf { it.isNotEmpty() }?.let { parts.add("笔试:$it") }
            s("kscj").takeIf { it.isNotEmpty() }?.let { parts.add("口/机试:$it") }
            val ksfs = s("ksfs")
            if (ksfs.isNotEmpty() && parts.none { it.contains(ksfs) }) parts.add(ksfs)
            return parts.joinToString(" · ")
        }

        fun getDefaultAcademicYear(today: LocalDate = LocalDate.now()): Int {
            return if (today.monthValue >= 8) today.year else today.year - 1
        }

        fun isDefaultFirstSemester(today: LocalDate = LocalDate.now()): Boolean {
            return today.monthValue >= 8 || today.monthValue == 1
        }

        private data class CourseSlotFingerprint(
            val name: String,
            val dayOfWeek: Int,
            val startSection: Int,
            val endSection: Int,
            val weeks: List<Int>,
            val location: String
        )

        /**
         * 轻量纯本地调课变动比对：仅比对教务同步课程（忽略用户手动加课），
         * 让「刷新课表 · 检查调课」可直接告诉学生是否发生换教室/调时间/增删课。
         */
        fun summarizeCourseRefreshDiff(
            previousCourses: List<CourseItem>,
            nextCourses: List<CourseItem>,
            practiceCount: Int = 0
        ): CourseRefreshDiffSummary {
            val prevSynced = previousCourses.filter { !it.isManual }
            val nextSynced = nextCourses.filter { !it.isManual }
            val practiceTag = if (practiceCount > 0) "（含实践 ${practiceCount} 门）" else ""

            if (prevSynced.isEmpty()) {
                return CourseRefreshDiffSummary(
                    hasChanges = nextSynced.isNotEmpty(),
                    addedCount = nextSynced.size,
                    message = "课表已同步：共 ${nextSynced.size} 条课程$practiceTag"
                )
            }

            fun toFp(c: CourseItem) = CourseSlotFingerprint(
                name = c.name.trim(),
                dayOfWeek = c.dayOfWeek,
                startSection = c.startSection,
                endSection = c.endSection,
                weeks = c.weeks.distinct().sorted(),
                location = c.location.trim()
            )

            val prevCounts = LinkedHashMap<CourseSlotFingerprint, Int>()
            for (c in prevSynced) {
                val fp = toFp(c)
                prevCounts[fp] = (prevCounts[fp] ?: 0) + 1
            }
            val nextCounts = LinkedHashMap<CourseSlotFingerprint, Int>()
            for (c in nextSynced) {
                val fp = toFp(c)
                nextCounts[fp] = (nextCounts[fp] ?: 0) + 1
            }

            val added = mutableListOf<CourseSlotFingerprint>()
            val removed = mutableListOf<CourseSlotFingerprint>()
            for ((fp, cnt) in nextCounts) {
                val diff = cnt - (prevCounts[fp] ?: 0)
                repeat(diff.coerceAtLeast(0)) { added.add(fp) }
            }
            for ((fp, cnt) in prevCounts) {
                val diff = cnt - (nextCounts[fp] ?: 0)
                repeat(diff.coerceAtLeast(0)) { removed.add(fp) }
            }

            if (added.isEmpty() && removed.isEmpty()) {
                return CourseRefreshDiffSummary(
                    hasChanges = false,
                    message = "课表已是最新，暂无调课或教室变动（共 ${nextSynced.size} 条）"
                )
            }

            // Pair up added & removed slots sharing the same course name as schedule/room adjustments
            val remByName = LinkedHashMap<String, MutableList<CourseSlotFingerprint>>()
            for (fp in removed) {
                remByName.getOrPut(fp.name) { mutableListOf() }.add(fp)
            }
            val pureAdded = mutableListOf<CourseSlotFingerprint>()
            val adjustedNames = LinkedHashSet<String>()
            var adjustedCount = 0
            for (fp in added) {
                val bucket = remByName[fp.name]
                if (bucket != null && bucket.isNotEmpty()) {
                    bucket.removeAt(0)
                    adjustedCount++
                    if (fp.name.isNotEmpty()) adjustedNames.add(fp.name)
                } else {
                    pureAdded.add(fp)
                }
            }
            val pureRemoved = remByName.values.flatten()

            val changedNames = LinkedHashSet<String>().apply {
                addAll(adjustedNames)
                pureAdded.forEach { if (it.name.isNotEmpty()) add(it.name) }
                pureRemoved.forEach { if (it.name.isNotEmpty()) add(it.name) }
            }.toList()

            val parts = mutableListOf<String>()
            if (adjustedCount > 0) parts.add("调整 ${adjustedCount} 处")
            if (pureAdded.isNotEmpty()) parts.add("新增 ${pureAdded.size} 条")
            if (pureRemoved.isNotEmpty()) parts.add("减少 ${pureRemoved.size} 条")

            val sampleText = when {
                changedNames.isEmpty() -> ""
                changedNames.size == 1 -> "（《${changedNames[0]}》）"
                else -> "（《${changedNames[0]}》等 ${changedNames.size} 门）"
            }

            return CourseRefreshDiffSummary(
                hasChanges = true,
                addedCount = pureAdded.size,
                adjustedCount = adjustedCount,
                removedCount = pureRemoved.size,
                changedCourseNames = changedNames,
                message = "发现调课变动：${parts.joinToString("、")}$sampleText，已更新并保留手动调课"
            )
        }

        private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}
