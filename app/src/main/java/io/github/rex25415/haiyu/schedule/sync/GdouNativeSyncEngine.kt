package io.github.rex25415.haiyu.schedule.sync

import android.content.Context
import io.github.rex25415.haiyu.schedule.model.ClassroomSlotStatus
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** 成绩成功但等级考未确认完成且结果为空时，追加到同步摘要里的注意项短提示（弹窗按「未获取」识别并标为注意项）。 */
internal const val LEVEL_EXAMS_NOT_FETCHED_HINT = "等级考未获取（旧记录保留）"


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

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val sessionGuard = SyncSessionGuard()
    private val cacheRepo = SyncCacheRepository(warmEndpointStore)
    // 轻量遥测：累计真实网络请求次数（含重试与 CAS 换票；供单次操作前后差值与诊断/基准使用）。
    private val httpRequestCounter = AtomicInteger(0)
    private val transport = SyncHttpTransport(
        cookieStore = cookieStore,
        sessionGuard = sessionGuard,
        requestCounter = httpRequestCounter,
        customBaseUrlOverride = customBaseUrlOverride,
        casLoginBaseOverride = casLoginBaseOverride,
        allowLoopbackForTest = allowLoopbackForTest,
        webVpnRootUrl = webVpnRootUrl(),
        wfwRootUrl = wfwRootUrl(),
        log = ::engineLog
    )
    // 缓存表归 [SyncCacheRepository] 所有；这里保留只读别名，调用点不必改，且始终与仓库同源。
    private val menuCache get() = cacheRepo.menuCache
    private val termOptionsCache get() = cacheRepo.termOptionsCache
    private val semesterInfoCache get() = cacheRepo.semesterInfoCache
    private val workingGradeEpCache get() = cacheRepo.workingGradeEpCache
    private val workingExamEpCache get() = cacheRepo.workingExamEpCache
    private val emptyRoomCtxCache get() = cacheRepo.emptyRoomCtxCache
    private val emptyRoomQueryCache get() = cacheRepo.emptyRoomQueryCache
    private val lastVerifiedAt get() = cacheRepo.lastVerifiedAt
    private val lastVerifiedLatencyMs get() = cacheRepo.lastVerifiedLatencyMs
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
     * 判断指定通道的登录会话在内存缓存期内（90 秒）是否已校验就绪（0ms 同步查询，避免切页首帧闪烁）。
     *
     * 只以 [lastVerifiedAt] 为准：options 默认端点直连成功、课表同步成功或 verify 成功都会刷新它
     * （三种都是对同一 JW 会话的实时有效证明）。不再额外要求 menuCache 非空——否则“默认端点直连成功、
     * 从未发过 initMenu”的会话会被误判为未校验，进而在后续操作里白白多发一次菜单 GET。
     */
    fun isSessionWarm(channel: SyncChannel, nowMs: Long = System.currentTimeMillis()): Boolean {
        return cacheRepo.isVerifiedFresh(channel, nowMs)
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

    fun invalidateSessionCache(channel: SyncChannel? = null) {
        sessionGuard.withCommitLock {
            cacheRepo.invalidateSessionCache(channel)
            if (channel == null) {
                lastReadyChannel = null
            } else if (lastReadyChannel == channel) {
                lastReadyChannel = null
            }
        }
    }

    fun getCachedMenuEndpoints(channel: SyncChannel): DiscoveredMenuEndpoints? = menuCache[channel]

    fun clearAllCookiesAndCache() {
        // 与 Cookie/缓存提交共用同一把锁：先递增 epoch 并清空三张 singleFlight 表，再清空缓存与 Cookie。
        // 与提交路径严格二选一（提交先发生则随后被清掉；退出先发生则提交看到新 epoch 而跳过）。
        sessionGuard.withCommitLock {
            sessionGuard.bumpEpochAndClearFlightsLocked()
            invalidateSessionCache()
            cookieStore.clearAll()
        }
    }

    /**
     * 退出登录/清缓存的挂起入口（CA-02）：
     * - 在 [sessionGuard.withCommitLock] 内仅推进一次 epoch 并清空缓存（不持锁挂起，避免死锁）；
     * - 若等待前代次未再次推进，仅调用一次注入的 [cookieStore.clearAllAndAwait]，绝不二次发起 `removeAllCookies`，
     *   也绝不绕过注入的 [GdouCookieStore] 触碰 Android `CookieManager`。
     */
    suspend fun clearAllCookiesAndCacheAndAwait(timeoutMs: Long = 1_500L) {
        val clearEpoch = sessionGuard.withCommitLock {
            sessionGuard.bumpEpochAndClearFlightsLocked()
            invalidateSessionCache()
            sessionGuard.currentEpoch()
        }
        if (sessionGuard.currentEpoch() != clearEpoch) return
        cookieStore.clearAllAndAwait(timeoutMs)
    }

    internal fun currentSessionEpoch(): Long = sessionGuard.currentEpoch()

    /**
     * 操作级会话代次：由顶层同步入口（syncModules / quickRefreshCourses / fetchAcademicOptions / 查空教室 等）
     * 写入协程上下文，操作内所有子协程、循环和 HTTP 调用共享同一个起始 epoch。
     * - 单次请求校验只能作废「退出时恰好已在途」的那一跳；
     * - 操作级校验保证退出登录后，同一操作后续的补发/翻页/重试/候选端点请求也立即作废，
     *   不会重新抓取新的 sessionEpoch 继续发请求、写 Cookie 或提交已算好的结果；
     * - 嵌套入口复用外层元素，不重新捕获，避免外层操作被退出后内层调用又获得新代次。
     */
    /** 取得当前操作代次；实现见 [SyncSessionGuard.operationEpoch]。 */
    private suspend fun operationEpoch(): Long = sessionGuard.operationEpoch()

    /**
     * 安装/复用操作级 epoch，并在操作返回前再次确认代次未变：退出登录（clearAllCookiesAndCache）后，
     * 即使结果已经算好，也返回 [onAborted] 指定的“已取消”结果，绝不把旧账号数据交给上层落库。
     */
    private suspend fun <T> runSyncOperation(onAborted: () -> T, block: suspend () -> T): T =
        sessionGuard.runSyncOperation(onAborted, block)

    private fun abortedHttpOutcome(url: String): HttpOutcome =
        HttpOutcome(0, url, "", "", networkError = true, errorDetail = "会话已退出，请求已作废")

    private fun clearEmptyRoomCaches(channel: SyncChannel? = null) = cacheRepo.clearEmptyRoomCaches(channel)

    /**
     * 已证明可用的成绩/考试端点：先查进程内缓存，再查可选的跨进程 [SyncWarmEndpointStore]。
     * 从持久存储读出的值必须先通过白名单校验（只允许该模块的相对路径，不能带 scheme/host/换行），
     * 且后续一定会被真实请求验证；验证失败会走原有 warmup + 候选探测回退并清除条目。
     */
    private fun warmGradeEndpoint(channel: SyncChannel): String? = cacheRepo.warmGradeEndpoint(channel)

    private fun warmExamEndpoint(channel: SyncChannel): String? = cacheRepo.warmExamEndpoint(channel)

    private fun casLoginEndpoint(): String = casLoginBaseOverride?.trimEnd('/') ?: GdouSyncScript.URL_AUTH_SERVER
    private fun webVpnRootUrl(): String = webVpnHostOverride?.trimEnd('/') ?: "https://webvpn.gdou.edu.cn"
    private fun wfwRootUrl(): String = wfwHostOverride?.trimEnd('/') ?: "https://wfw.gdou.edu.cn"
    private fun casBridgeEnabled(): Boolean = customBaseUrlOverride.isNullOrBlank() || !casLoginBaseOverride.isNullOrBlank()

    fun hasDirectCasTgc(): Boolean =
        GdouSyncScript.hasDirectCasTgcInCookieHeader(cookieStore.getCookieHeader(casLoginEndpoint()))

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

    private suspend fun ensureWfwJwProxyCookies() {
        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
            cookieStore.saveResponseCookies(
                "${wfwRootUrl()}/",
                listOf(
                    "urlss=\"https://jw.gdou.edu.cn/\"; Path=/; Secure",
                    "urlss_jw=\"https://jw.gdou.edu.cn/\"; Path=/; Secure"
                )
            )
        }
    }

    private suspend fun mintCasServiceTicket(serviceUrl: String, timeoutMs: Int = 8_000): CasTicketMintResult =
        transport.mintCasServiceTicket(serviceUrl, timeoutMs)

    private sealed class WebVpnTicketEnsureResult {
        data class Redeemed(val outcome: HttpOutcome) : WebVpnTicketEnsureResult()
        data class Mfa(val mfaUrl: String) : WebVpnTicketEnsureResult()
        data class NeedsLogin(val reason: String = "请完成广东海洋大学统一身份认证") : WebVpnTicketEnsureResult()
        data class NetworkError(val message: String) : WebVpnTicketEnsureResult()
    }

    private fun htmlHintWithFallback(page: GdouSyncHtmlParser.HtmlPageAnalysis, fallbackMsg: String): String = when {
        page.evalIntercept -> "需先在正方教务页确认通知或完成教学评价后再同步"
        page.authExpired -> "登录状态已过期，请重新登录"
        page.permissionHint -> "教务当前暂未开放该查询入口"
        else -> fallbackMsg.ifBlank { "教务返回了非数据页，请稍后重试" }
    }

    private suspend fun ensureWebVpnTicketFromCas(): WebVpnTicketEnsureResult {
        val webVpnService = "${webVpnRootUrl()}/login?cas_login=true"
        return when (val minted = mintCasServiceTicket(webVpnService)) {
            is CasTicketMintResult.Ticket -> {
                val redeemUrl = "${webVpnRootUrl()}/login?cas_login=true&ticket=${urlEncode(minted.ticket)}"
                val resp = executeHttp(urlStr = redeemUrl, method = "GET", channel = SyncChannel.WEBVPN, timeoutMs = 8_000)
                when {
                    resp.isMfa -> WebVpnTicketEnsureResult.Mfa(resp.finalUrl)
                    resp.networkError -> WebVpnTicketEnsureResult.NetworkError(
                        resp.errorDetail.ifBlank { "暂未连通学校 WebVPN，请检查网络或切换通道" }
                    )
                    else -> WebVpnTicketEnsureResult.Redeemed(resp)
                }
            }
            is CasTicketMintResult.Mfa -> WebVpnTicketEnsureResult.Mfa(minted.mfaUrl)
            CasTicketMintResult.NeedsLogin -> WebVpnTicketEnsureResult.NeedsLogin()
            is CasTicketMintResult.NetworkError -> WebVpnTicketEnsureResult.NetworkError(minted.message)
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
        val bodyTitle = TITLE_RE.find(resp.body.take(8192))?.groupValues?.getOrNull(1)?.replace(WS_RE, " ")?.trim().orEmpty().take(40)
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
     * - 后台 ~150ms 通过纯 HTTP 直连 authserver 签发单次 ST 票据并核销到正方 / WebVPN；
     * - N7：生产默认关闭 WebVPN denied -> WFW 自动回退（allowAutoWfwFailover=false），仅保留显式 opt-in 实验入口；
     *   真实拒绝时返回 NeedsAuth(isWebVpnDenied=true) 与准确权限说明。
     * - F3（Critic A）：收到 WFW_LEGACY 时只有显式实验 allowLegacyWfw=true 才真正走 wfw；
     *   生产默认（旧版持久化 preferLegacyWfw=true 经 flow 选路传入）回落 WEBVPN 并返回 WEBVPN 通道，
     *   调用方据此自愈到正常校外 WebVPN，不再默认进入已停用的实验兼容通道。
     */
    suspend fun establishOrVerifySession(
        channel: SyncChannel,
        forceReverify: Boolean = false,
        allowAutoWfwFailover: Boolean = false,
        allowLegacyWfw: Boolean = false
    ): SessionCheckResult {
        val effectiveChannel = productionChannel(channel, allowLegacyWfw)
        val run: suspend () -> SessionCheckResult = {
            runSyncOperation(
                onAborted = { SessionCheckResult.NetworkError(effectiveChannel, "会话已退出，请求已作废") }
            ) {
                establishOrVerifySessionInternal(effectiveChannel, forceReverify, allowAutoWfwFailover)
            }
        }
        // 非强制校验共享 in-flight 结果：首屏 LaunchedEffect 校验与「刷新课表」等几乎同时触发时只发一轮请求，
        // 失败结果也共享（不会串行多次超时）；forceReverify=true 仍独立执行。
        return if (forceReverify) run() else sessionGuard.verifyFlight(effectiveChannel, run)
    }

    /**
     * 生产默认不接受直接指定 WFW_LEGACY（含旧设置反序列化后被 flow 选路带入的情况）；
     * 仅显式 allowLegacyWfw=true 的实验入口保留 WFW。回落 WEBVPN 是安全默认，不产生 WFW 请求。
     */
    private fun productionChannel(channel: SyncChannel, allowLegacyWfw: Boolean): SyncChannel {
        if (channel != SyncChannel.WFW_LEGACY || allowLegacyWfw) return channel
        engineLog(warn = true, msg = "legacyWfwChannelIgnored requested=WFW_LEGACY effective=WEBVPN")
        return SyncChannel.WEBVPN
    }

    private suspend fun establishOrVerifySessionInternal(
        channel: SyncChannel,
        forceReverify: Boolean = false,
        allowAutoWfwFailover: Boolean = false
    ): SessionCheckResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        engineLog(msg = "verifyStart ch=${channel.name} force=$forceReverify failover=$allowAutoWfwFailover ${cookieFlagsSummary()}")
        if (!forceReverify && cacheRepo.isVerifiedFresh(channel, startMs)) {
            // 会话刚被实时证明有效：options 直连/课表同步成功时可能从未发过 initMenu，此时返回空菜单
            // （不伪造菜单内容），但依然是 Ready——后续真正需要菜单的模块会按需再拉取。
            val cachedMenu = menuCache[channel] ?: DiscoveredMenuEndpoints()
            engineLog(msg = "verifyCacheHit ch=${channel.name} menu=${cachedMenu.dynamicLinks.size}")
            return@withContext SessionCheckResult.Ready(channel, cachedMenu, 0L)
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
                        when (val vpnEnsure = ensureWebVpnTicketFromCas()) {
                            is WebVpnTicketEnsureResult.Redeemed -> {
                                val ssoResp = vpnEnsure.outcome
                                if (ssoResp.isWebVpnDenied) {
                                    clearStaleWebVpnTicket()
                                    invalidateSessionCache(channel)
                                    if (channel == SyncChannel.WEBVPN && allowAutoWfwFailover && hasDirectCasTgc()) {
                                        val fallback = establishOrVerifySession(
                                            channel = SyncChannel.WFW_LEGACY,
                                            forceReverify = true,
                                            allowAutoWfwFailover = false,
                                            allowLegacyWfw = true
                                        )
                                        if (fallback is SessionCheckResult.Ready) {
                                            return@withContext fallback
                                        }
                                    }
                                    return@withContext SessionCheckResult.NeedsAuth(
                                        channel = channel,
                                        resumeUrl = ssoResp.finalUrl.ifBlank { "${webVpnRootUrl()}/wengine-vpn/denied" },
                                        reason = OffCampusLoginCopy.WEBVPN_DENIED_REASON,
                                        isWebVpnDenied = true
                                    )
                                }
                                if (ssoResp.authExpired && !hasWebVpnTicketCookie()) {
                                    invalidateSessionCache(channel)
                                    return@withContext SessionCheckResult.NeedsAuth(
                                        channel = channel,
                                        resumeUrl = resolveInteractiveResumeUrl(channel, ssoResp.finalUrl),
                                        reason = "请完成广东海洋大学统一身份认证"
                                    )
                                }
                            }
                            is WebVpnTicketEnsureResult.Mfa -> {
                                invalidateSessionCache(channel)
                                return@withContext SessionCheckResult.NeedsAuth(
                                    channel = channel,
                                    resumeUrl = vpnEnsure.mfaUrl,
                                    reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                    isMfa = true
                                )
                            }
                            is WebVpnTicketEnsureResult.NeedsLogin -> {
                                invalidateSessionCache(channel)
                                recordDiagnostic("校验连接", channel, startMs, false, vpnEnsure.reason)
                                return@withContext SessionCheckResult.NeedsAuth(
                                    channel = channel,
                                    resumeUrl = channel.authStartUrl(),
                                    reason = vpnEnsure.reason
                                )
                            }
                            is WebVpnTicketEnsureResult.NetworkError -> {
                                recordDiagnostic("校验连接", channel, startMs, false, vpnEnsure.message)
                                return@withContext SessionCheckResult.NetworkError(
                                    channel = channel,
                                    message = vpnEnsure.message
                                )
                            }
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

        val url = buildJwUrl(channel, GdouSyncEndpoints.MENU)
        var resp = if (channel == SyncChannel.ON_CAMPUS) {
            executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 4_500, maxAttempts = 2)
        } else {
            executeHttp(urlStr = url, method = "GET", channel = channel, timeoutMs = 10_000)
        }

        var analyzedResp: HttpOutcome? = null
        var respPageAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
        fun currentRespAnalysis(): GdouSyncHtmlParser.HtmlPageAnalysis {
            val cur = resp
            if (analyzedResp === cur && respPageAnalysis != null) return respPageAnalysis!!
            return GdouSyncHtmlParser.analyzeHtmlPage(
                cur.body,
                "教务返回了无法识别的页面，请稍后重试"
            ).also {
                analyzedResp = cur
                respPageAnalysis = it
            }
        }

        // Headless CAS ST renewal if JW JSESSIONID (or outer WebVPN ticket) expired while first-party CASTGC is still valid
        val initialExpired = !resp.networkError && !resp.isMfa && !resp.isWebVpnDenied &&
            (isAuthExpiredHttpOutcome(resp) { currentRespAnalysis() } || (resp.body.isNotBlank() && currentRespAnalysis().authExpired))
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
                        when (val vpnEnsure = ensureWebVpnTicketFromCas()) {
                            is WebVpnTicketEnsureResult.Redeemed -> {
                                val vpnResp = vpnEnsure.outcome
                                if (vpnResp.isWebVpnDenied) {
                                    clearStaleWebVpnTicket()
                                    invalidateSessionCache(channel)
                                    if (channel == SyncChannel.WEBVPN && allowAutoWfwFailover && hasDirectCasTgc()) {
                                        val fallback = establishOrVerifySession(
                                            channel = SyncChannel.WFW_LEGACY,
                                            forceReverify = true,
                                            allowAutoWfwFailover = false,
                                            allowLegacyWfw = true
                                        )
                                        if (fallback is SessionCheckResult.Ready) {
                                            return@withContext fallback
                                        }
                                    }
                                    return@withContext SessionCheckResult.NeedsAuth(
                                        channel = channel,
                                        resumeUrl = vpnResp.finalUrl.ifBlank { "${webVpnRootUrl()}/wengine-vpn/denied" },
                                        reason = OffCampusLoginCopy.WEBVPN_DENIED_REASON,
                                        isWebVpnDenied = true
                                    )
                                }
                            }
                            is WebVpnTicketEnsureResult.Mfa -> {
                                invalidateSessionCache(channel)
                                return@withContext SessionCheckResult.NeedsAuth(
                                    channel = channel,
                                    resumeUrl = vpnEnsure.mfaUrl,
                                    reason = "学校统一认证需要完成二次安全验证（企业微信/短信）",
                                    isMfa = true
                                )
                            }
                            is WebVpnTicketEnsureResult.NeedsLogin -> {
                                invalidateSessionCache(channel)
                                recordDiagnostic("校验连接", channel, startMs, false, vpnEnsure.reason)
                                return@withContext SessionCheckResult.NeedsAuth(
                                    channel = channel,
                                    resumeUrl = channel.authStartUrl(),
                                    reason = vpnEnsure.reason
                                )
                            }
                            is WebVpnTicketEnsureResult.NetworkError -> {
                                recordDiagnostic("校验连接", channel, startMs, false, vpnEnsure.message)
                                return@withContext SessionCheckResult.NetworkError(
                                    channel = channel,
                                    message = vpnEnsure.message
                                )
                            }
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
        if (resp.isWebVpnDenied && channel == SyncChannel.WEBVPN) {
            clearStaleWebVpnTicket()
            invalidateSessionCache(channel)
            if (allowAutoWfwFailover && casBridgeEnabled() && hasDirectCasTgc()) {
                val fallback = establishOrVerifySession(
                    channel = SyncChannel.WFW_LEGACY,
                    forceReverify = true,
                    allowAutoWfwFailover = false,
                    allowLegacyWfw = true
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
                reason = OffCampusLoginCopy.WEBVPN_DENIED_REASON,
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
        if (isAuthExpiredHttpOutcome(resp) { currentRespAnalysis() } || (resp.body.isNotBlank() && currentRespAnalysis().authExpired)) {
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
            // 正向 JW 证据：菜单页至少要有 JW 模块 DOM（cdNav/xnm/xqm/ajaxForm/clickMenu 等）或动态菜单链接；
            // 真机实测（2026-12-20）`index_initMenu.html` 会返回正方「教学管理信息服务平台」的评教/通知确认页：
            // 它没有 cdNav 菜单，但属于已认证会话下的已知 JW 页面，此时其它教务端点仍可正常同步。
            // 因此把已知评教拦截页视为「会话有效（降级 Ready）」；只有完全无法识别的 200（系统维护/空壳等）
            // 才 fail-closed，不写 warm（SYNC-03 按真机证据修订）。
            val page = currentRespAnalysis()
            val isKnownEvalGatePage = page.evalIntercept
            val hasJwEvidence = page.hasJw || discovered.dynamicLinks.isNotEmpty() || isKnownEvalGatePage
            if (!hasJwEvidence) {
                val hint = htmlHintWithFallback(page, "教务返回了无法识别的页面，请稍后重试")
                recordDiagnostic("校验连接", channel, startMs, false, hint)
                engineLog(
                    warn = true,
                    msg = "verifyEnd ch=${channel.name} UnrecognizedHttp200(${elapsed}ms) len=${resp.body.length} hint=$hint"
                )
                return@withContext SessionCheckResult.NetworkError(channel, hint)
            }
            if (isKnownEvalGatePage && discovered.dynamicLinks.isEmpty() && !page.hasJw) {
                engineLog(
                    warn = true,
                    msg = "verifyEvalGateAccepted ch=${channel.name} len=${resp.body.length} hint=${
                        htmlHintWithFallback(page, "")
                    }"
                )
            }
            if (discovered.dynamicLinks.isEmpty()) {
                val hasClick = resp.body.contains("clickMenu", ignoreCase = true)
                val menuAttrSamples = MENU_ATTR_SAMPLE_RE
                    .findAll(resp.body)
                    .map { it.value.replace(CJK_RE, "*").take(90) }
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
            val opEpoch = sessionGuard.operationEpoch()
            val committed = sessionGuard.commitIfActive(opEpoch) {
                menuCache[channel] = discovered
                cacheRepo.markVerified(channel, elapsed)
                lastReadyChannel = channel
            }
            if (!committed) {
                return@withContext SessionCheckResult.NetworkError(channel, "会话已退出，请求已作废")
            }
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

    /**
     * 按需只读查询单门成绩的「平时 / 实验 / 期中 / 期末」分项成绩及比例（仅在用户点开某门成绩主动点击时调用，绝不批量扫库）。
     * 若旧版缓存的 GradeItem 尚未保存 jxbId，则自动按该学期单页补查一次该课程的 jxb_id 再查分项，无缝兼容老用户。
     */
    suspend fun fetchGradeScoreBreakdown(
        channel: SyncChannel,
        grade: GradeItem
    ): NativeCallResult<GradeBreakdownResult> = runSyncOperation(
        onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
    ) {
        withSilentCasRetry(
            channel = channel,
            isRetryableAuthExpired = { res ->
                res is NativeCallResult.AuthExpired && !res.isMfa && !res.isWebVpnDenied
            },
            mapRenewNeedsAuth = { renewalNeedsAuthToNative(channel, it) }
        ) {
            withContext(Dispatchers.IO) {
                var xnm = grade.xnmCode.trim().ifEmpty {
                    Regex("""^(\d{4})""").find(grade.academicYear.trim())?.groupValues?.getOrNull(1).orEmpty()
                }
                var xqm = grade.xqmCode.trim().ifEmpty {
                    when {
                        grade.semester.contains("一") -> "3"
                        grade.semester.contains("二") -> "12"
                        grade.semester.contains("三") -> "16"
                        else -> ""
                    }
                }
                var jxbId = grade.jxbId.trim()
                if (jxbId.isEmpty()) {
                    // 老数据缺少 jxb_id 时按学期单页补查一次（优先复用已暖成绩端点或 GRADE_SECONDARY）
                    val lookupEps = listOfNotNull(
                        warmGradeEndpoint(channel),
                        GdouSyncEndpoints.GRADE_SECONDARY,
                        GdouSyncEndpoints.GRADE_PRIMARY
                    ).distinct()
                    for (ep in lookupEps) {
                        val lookup = fetchPaginatedJwItems(
                            channel = channel,
                            ep = ep,
                            buildFormForPage = { pageNo ->
                                "xnm=${urlEncode(xnm)}&xqm=${urlEncode(xqm)}&kcbj=&_search=false&nd=${System.currentTimeMillis()}" +
                                    "&queryModel.showCount=200&queryModel.currentPage=$pageNo&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
                            },
                            maxPages = 3,
                            fallbackHint = ""
                        )
                        if (!lookup.ok) {
                            if (lookup.authExpired || lookup.isMfa || lookup.isWebVpnDenied) {
                                invalidateSessionCache(channel)
                                return@withContext NativeCallResult.AuthExpired(
                                    resumeUrl = resolveInteractiveResumeUrl(channel, lookup.resumeUrl),
                                    message = if (lookup.isMfa) "需要完成二次验证" else "教务登录态已过期，请重新登录后查看分项成绩",
                                    isMfa = lookup.isMfa,
                                    isWebVpnDenied = lookup.isWebVpnDenied
                                )
                            }
                            continue
                        }
                        val matched = lookup.items.firstOrNull { obj ->
                            obj.str("kcmc").trim() == grade.courseName.trim() &&
                                (grade.score.isBlank() || obj.str("cj") == grade.score.trim() || obj.str("bfzcj") == grade.score.trim())
                        } ?: lookup.items.firstOrNull { obj ->
                            obj.str("kcmc").trim() == grade.courseName.trim()
                        }
                        if (matched != null) {
                            jxbId = matched.str("jxb_id")
                            if (xnm.isEmpty()) xnm = matched.str("xnm")
                            if (xqm.isEmpty()) xqm = matched.str("xqm")
                            break
                        }
                    }
                }
                if (jxbId.isEmpty()) {
                    return@withContext NativeCallResult.Failure("暂未找到该课程的教学班编号，请先重新同步一次成绩后再试")
                }
                val formBody = "xnm=${urlEncode(xnm)}&xqm=${urlEncode(xqm)}&jxb_id=${urlEncode(jxbId)}&kcmc=${urlEncode(grade.courseName)}"
                val resp = executeHttp(
                    urlStr = buildJwUrl(channel, GdouSyncEndpoints.GRADE_BREAKDOWN),
                    method = "POST",
                    channel = channel,
                    formBody = formBody,
                    expectJson = false
                )
                if (resp.networkError) {
                    return@withContext NativeCallResult.Failure("网络波动，未能读取平时/期末分项成绩，请稍后重试", isNetworkError = true)
                }
                var pageAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
                fun analysis() = pageAnalysis ?: GdouSyncHtmlParser.analyzeHtmlPage(resp.body).also { pageAnalysis = it }
                if (isAuthExpiredHttpOutcome(resp, ::analysis) || (resp.body.isNotBlank() && analysis().authExpired)) {
                    invalidateSessionCache(channel)
                    return@withContext NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = if (resp.isMfa) "需要完成二次安全验证" else "教务登录态已过期，请重新登录后查看分项成绩",
                        isMfa = resp.isMfa,
                        isWebVpnDenied = resp.isWebVpnDenied
                    )
                }
                if (resp.statusCode !in 200..299 || resp.body.isBlank()) {
                    return@withContext NativeCallResult.Failure("教务分项接口暂未返回数据（HTTP ${resp.statusCode}）")
                }
                val page = analysis()
                if (page.evalIntercept) {
                    return@withContext NativeCallResult.EvalIntercept(page.hint)
                }
                val parsed = parseGradeBreakdownHtml(resp.body)
                if (parsed.components.isEmpty()) {
                    return@withContext NativeCallResult.Failure("该门课程教务暂未公布平时/期末分项明细")
                }
                NativeCallResult.Success(parsed)
            }
        }
    }

    /**
     * 按需只读查询官方「学生学业情况 / 培养方案毕业学分进度」（`/xsxy/xsxyqk_cxXsxyqkIndex.html`）。
     */
    suspend fun fetchOfficialAcademicAudit(
        channel: SyncChannel
    ): NativeCallResult<io.github.rex25415.haiyu.schedule.model.OfficialCreditAuditSnapshot> = runSyncOperation(
        onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
    ) {
        withSilentCasRetry(
            channel = channel,
            isRetryableAuthExpired = { res ->
                res is NativeCallResult.AuthExpired && !res.isMfa && !res.isWebVpnDenied
            },
            mapRenewNeedsAuth = { renewalNeedsAuthToNative(channel, it) }
        ) {
            withContext(Dispatchers.IO) {
                val resp = executeHttp(
                    urlStr = buildJwUrl(channel, GdouSyncEndpoints.ACADEMIC_AUDIT),
                    method = "GET",
                    channel = channel,
                    timeoutMs = 15_000
                )
                if (resp.networkError) {
                    return@withContext NativeCallResult.Failure("网络波动，未能拉取官方培养方案进度，请稍后重试", isNetworkError = true)
                }
                var pageAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
                fun analysis() = pageAnalysis ?: GdouSyncHtmlParser.analyzeHtmlPage(resp.body).also { pageAnalysis = it }
                if (isAuthExpiredHttpOutcome(resp, ::analysis) || (resp.body.isNotBlank() && analysis().authExpired)) {
                    invalidateSessionCache(channel)
                    return@withContext NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = if (resp.isMfa) "需要完成二次安全验证" else "教务登录态已过期，请先在教务页登录后再同步培养方案",
                        isMfa = resp.isMfa,
                        isWebVpnDenied = resp.isWebVpnDenied
                    )
                }
                if (resp.statusCode !in 200..299 || resp.body.isBlank()) {
                    return@withContext NativeCallResult.Failure("官方培养方案接口暂不可用（HTTP ${resp.statusCode}）")
                }
                val page = analysis()
                if (page.evalIntercept) {
                    return@withContext NativeCallResult.EvalIntercept(page.hint)
                }
                val modules = parseOfficialAcademicAuditHtml(resp.body)
                if (modules.isEmpty()) {
                    return@withContext NativeCallResult.Failure("暂未解析到官方培养方案学分节点，请稍后重试或前往正方官网查看")
                }
                NativeCallResult.Success(
                    io.github.rex25415.haiyu.schedule.model.OfficialCreditAuditSnapshot(
                        fetchedAtMs = System.currentTimeMillis(),
                        modules = modules
                    )
                )
            }
        }
    }

    /**
     * 按需只读查询正方站内消息提醒（`/xtgl/index_cxDbsy.html?doType=query`）。
     */
    suspend fun fetchPortalMessages(
        channel: SyncChannel
    ): NativeCallResult<List<PortalMessageItem>> = runSyncOperation(
        onAborted = { NativeCallResult.Failure("会话已退出，请求已作废") }
    ) {
        withSilentCasRetry(
            channel = channel,
            isRetryableAuthExpired = { res ->
                res is NativeCallResult.AuthExpired && !res.isMfa && !res.isWebVpnDenied
            },
            mapRenewNeedsAuth = { renewalNeedsAuthToNative(channel, it) }
        ) {
            withContext(Dispatchers.IO) {
                val resp = executeHttp(
                    urlStr = buildJwUrl(channel, GdouSyncEndpoints.PORTAL_MESSAGES),
                    method = "POST",
                    channel = channel,
                    formBody = "queryModel.showCount=30&queryModel.currentPage=1&queryModel.sortName=cjsj&queryModel.sortOrder=desc",
                    expectJson = true
                )
                if (resp.networkError) {
                    return@withContext NativeCallResult.Failure("网络波动，暂未拉取到正方站内消息", isNetworkError = true)
                }
                val trimmed = resp.body.trim()
                var pageAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
                fun analysis() = pageAnalysis ?: GdouSyncHtmlParser.analyzeHtmlPage(resp.body).also { pageAnalysis = it }
                if (isAuthExpiredHttpOutcome(resp, ::analysis)) {
                    invalidateSessionCache(channel)
                    return@withContext NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = if (resp.isMfa) "需要完成二次安全验证" else "教务登录态已过期，请重新登录",
                        isMfa = resp.isMfa,
                        isWebVpnDenied = resp.isWebVpnDenied
                    )
                }
                if (resp.statusCode !in 200..299 || !(trimmed.startsWith("{") || trimmed.startsWith("["))) {
                    val page = analysis()
                    if (page.evalIntercept) return@withContext NativeCallResult.EvalIntercept(page.hint)
                    if (page.authExpired) {
                        invalidateSessionCache(channel)
                        return@withContext NativeCallResult.AuthExpired(
                            resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                            message = "教务登录态已过期，请重新登录"
                        )
                    }
                    return@withContext NativeCallResult.Failure(page.hint.ifBlank { "暂未获取到正方站内消息" })
                }
                val el = try { json.parseToJsonElement(trimmed) } catch (_: Exception) { null }
                    ?: return@withContext NativeCallResult.Failure("站内消息数据格式异常")
                NativeCallResult.Success(parsePortalMessagesJson(el))
            }
        }
    }

    private suspend fun trySilentCasRenew(channel: SyncChannel): SessionCheckResult? {
        if (!casBridgeEnabled() || !hasDirectCasTgc()) return null
        engineLog(msg = "silentCasRenew start ch=${channel.name}")
        invalidateSessionCache(channel)
        return establishOrVerifySession(
            channel,
            forceReverify = true,
            allowAutoWfwFailover = false,
            allowLegacyWfw = channel == SyncChannel.WFW_LEGACY
        )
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
            needs.isWebVpnDenied -> OffCampusLoginCopy.WEBVPN_DENIED_REASON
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
        return if (forceRefresh) run() else sessionGuard.optionsFlight(channel, run)
    }

    /**
     * 默认 options 端点直连命中的判定（纯响应判定，不发请求、不改任何缓存）：
     * 只有 2xx、非空、非认证/评教页面且能解析出 xnm/xqm 两个 select 时才返回 payload。
     * 其余一切情况返回 null，由调用方回退到旧的「菜单发现 + 多候选」流程并沿用原有错误语义。
     */
    private fun parseDirectTermOptionsPayload(
        resp: HttpOutcome,
        analysis: () -> GdouSyncHtmlParser.HtmlPageAnalysis
    ): TermOptionsPayload? {
        if (resp.networkError || isAuthExpiredHttpOutcome(resp, analysis)) return null
        if (resp.statusCode !in 200..299 || resp.body.isBlank()) return null
        val page = analysis()
        if (page.evalIntercept || page.authExpired) return null
        return GdouSyncHtmlParser.buildTermOptionsPayload(resp.body)
    }

    private suspend fun markTermOptionsVerified(channel: SyncChannel, payload: TermOptionsPayload) {
        val opEpoch = sessionGuard.operationEpoch()
        // 只有“代次未变”才提交 lastVerifiedAt/termOptions/持久化，避免退出后旧响应把缓存标回 warm（SYNC-01）。
        sessionGuard.commitIfActive(opEpoch) {
            cacheRepo.markTermOptionsVerified(channel, payload)
        }
    }

    /**
     * 读取跨进程持久化的 term options（与内存缓存同 TTL、同“非 fallback”规则）。
     * 过期 / 时间为未来（时钟回拨）/ 结构非法 / 异常一律返回 null，由调用方回退网络；
     * 命中只写回内存缓存，**不会**刷新 [lastVerifiedAt]（持久缓存不构成实时会话校验）。
     */
    private fun loadValidPersistedTermOptions(
        channel: SyncChannel,
        nowMs: Long = System.currentTimeMillis()
    ): PersistedTermOptions? = cacheRepo.loadValidPersistedTermOptions(channel, nowMs)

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
                val now = System.currentTimeMillis()
                if (cached != null && !cached.second.isFallback && isFresh(cached.first, TERM_OPTIONS_TTL_MS, now)) {
                    return@withContext NativeCallResult.Success(cached.second)
                }
                // 进程重启后的 10 分钟暖缓存：直接把上次真实解析的选项写回内存并返回，跳过默认端点 GET。
                // 时间戳沿用原保存时刻（TTL 不从命中时重新起算）。
                val persisted = loadValidPersistedTermOptions(channel, now)
                if (persisted != null) {
                    sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                        termOptionsCache[channel] = persisted.savedAtMs to persisted.payload
                    }
                    return@withContext NativeCallResult.Success(persisted.payload)
                }
            }
            // v4：默认 options 端点直连优先。默认地址是正方固定的学生课表查询入口，不需要先拿菜单才知道；
            // 以前先 await ensureMenuEndpoints 再 GET xskbcxIndex，白付一次串行 initMenu 往返。
            // 命中有效 options 就直接返回；任何非成功/无效页面（HTTP 错误、空响应、认证/MFA/WebVPN、
            // 评教拦截、无 select 的页面、网络错误）都原样回退下面的旧流程，由它给出与旧版一致的错误语义。
            val directResp = executeHttp(buildJwUrl(channel, GdouSyncEndpoints.TERM_OPTIONS), "GET", channel)
            var directAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
            fun directPageAnalysis(): GdouSyncHtmlParser.HtmlPageAnalysis =
                directAnalysis ?: GdouSyncHtmlParser.analyzeHtmlPage(directResp.body).also { directAnalysis = it }
            val directPayload = parseDirectTermOptionsPayload(directResp, ::directPageAnalysis)
            if (directPayload != null) {
                markTermOptionsVerified(channel, directPayload)
                return@withContext NativeCallResult.Success(directPayload)
            }
            // 回退：先做菜单发现（旧流程的顺序），并把刚才直连的响应及已缓存分析结果作为第一候选的预取结果消费，
            // 不重复请求同一默认端点也不重复提取 HTML。
            val menu = ensureMenuEndpoints(channel)
            val eps = LinkedHashSet<String>().apply {
                add(GdouSyncEndpoints.TERM_OPTIONS)
                addAll(menu.scheduleIndexEps)
            }
            var prefetchedDefaultResp: Pair<HttpOutcome, GdouSyncHtmlParser.HtmlPageAnalysis?>? = directResp to directAnalysis
            var authOutcome: NativeCallResult.AuthExpired? = null
            var evalHint: String? = null
            var sawNetworkError = false
            var sawHttpFailure = false
            var sawJwPage = false
            var httpFailureHint = ""

            for (ep in eps) {
                currentCoroutineContext().ensureActive()
                val (resp, preAnalysis) = if (prefetchedDefaultResp != null) {
                    val prefetched = prefetchedDefaultResp
                    prefetchedDefaultResp = null
                    prefetched
                } else {
                    executeHttp(buildJwUrl(channel, ep), "GET", channel) to null
                }
                var respAnalysis = preAnalysis
                fun pageAnalysis(): GdouSyncHtmlParser.HtmlPageAnalysis =
                    respAnalysis ?: GdouSyncHtmlParser.analyzeHtmlPage(resp.body).also { respAnalysis = it }
                if (resp.networkError) {
                    sawNetworkError = true
                    continue
                }
                if (isAuthExpiredHttpOutcome(resp) { pageAnalysis() }) {
                    invalidateSessionCache(channel)
                    authOutcome = NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = if (resp.isWebVpnDenied) OffCampusLoginCopy.WEBVPN_DENIED_REASON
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
                        httpFailureHint = htmlHintWithFallback(
                            pageAnalysis(),
                            "教务服务响应异常（HTTP ${resp.statusCode}），请稍后重试"
                        )
                    }
                    continue
                }
                if (resp.body.isBlank()) {
                    sawHttpFailure = true
                    if (httpFailureHint.isEmpty()) {
                        httpFailureHint = "教务返回了空页面，请稍后重试"
                    }
                    continue
                }
                val page = pageAnalysis()
                if (page.evalIntercept) {
                    evalHint = htmlHintWithFallback(page, "")
                    continue
                }
                if (page.authExpired) {
                    invalidateSessionCache(channel)
                    authOutcome = NativeCallResult.AuthExpired(
                        resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                        message = "教务登录态已过期，请重新登录后同步"
                    )
                    continue
                }
                val payload = GdouSyncHtmlParser.buildTermOptionsPayload(resp.body)
                if (payload != null) {
                    markTermOptionsVerified(channel, payload)
                    return@withContext NativeCallResult.Success(payload)
                }
                // 只有确认是已登录 JW 页面（含 cdNav/xnm/xqm/clickMenu 等模块 DOM）但服务端省略了 select 时，
                // 才允许落到下面的启发式 fallback；未知 200 页（维护页/改版页/空壳）必须 fail-closed（SYNC-06）。
                if (page.hasJw) {
                    sawJwPage = true
                } else {
                    sawHttpFailure = true
                    if (httpFailureHint.isEmpty()) {
                        httpFailureHint = htmlHintWithFallback(
                            page,
                            "教务返回了无法识别的学年学期页面，请稍后重试"
                        )
                    }
                }
            }

            if (evalHint != null) return@withContext NativeCallResult.EvalIntercept(evalHint)
            if (authOutcome != null) return@withContext authOutcome
            if (sawNetworkError) {
                return@withContext NativeCallResult.Failure("网络波动或暂未连通学校教务，请检查网络或切换通道", isNetworkError = true)
            }
            if (sawHttpFailure && !sawJwPage) {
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
        if (cached != null && !cached.second.isFallback && isFresh(cached.first, TERM_OPTIONS_TTL_MS)) return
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
                    // O1：成绩成功但等级考未确认完成且结果为空 → 明确提示旧等级考保留，避免静默吞掉失败；
                    // 若全部默认端点返回 404/910 且菜单无此入口（notDeployed=true），仅静默保留旧值，不再误报。
                    if (lvCount == 0 && !gRes.data.levelExamsAuthoritative && !gRes.data.levelExamsNotDeployed) {
                        summary.add(LEVEL_EXAMS_NOT_FETCHED_HINT)
                    }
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
                            summaryText = "同步完成：成绩 ${gRes.data.grades.size} 门" +
                                if (lvCount > 0) {
                                    " · 等级考 $lvCount 项"
                                } else if (!gRes.data.levelExamsAuthoritative && !gRes.data.levelExamsNotDeployed) {
                                    " · $LEVEL_EXAMS_NOT_FETCHED_HINT"
                                } else {
                                    ""
                                }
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
        // F3：preferLegacyWfw=true 是显式实验 opt-in；默认（含 flow 从旧设置选出的 WFW_LEGACY）回落 WEBVPN。
        val effectivePreferred = productionChannel(preferredChannel, allowLegacyWfw = preferLegacyWfw)
        var activeChannel = when {
            effectivePreferred == SyncChannel.WEBVPN && preferLegacyWfw -> SyncChannel.WFW_LEGACY
            effectivePreferred == SyncChannel.ON_CAMPUS &&
                context != null &&
                customBaseUrlOverride.isNullOrBlank() &&
                NetworkChannelProbe.shouldPreferOffCampusImmediately(context) -> offCampusTarget
            else -> effectivePreferred
        }
        // ---- 乐观快路径（仅 quickRefresh，且仅本地已有明确会话 cookie 时启用）----
        // 有 jw JSESSIONID/route（或 WebVPN ticket / wfw 会话）时，不再先串行等 establishOrVerifySession 的
        // initMenu GET，而是直接跑 options+课表并行；v4 起 options 默认端点直连成功就完全不发 initMenu，
        // 只有默认端点失败需要回退菜单发现时才会发唯一一次 initMenu GET（单飞），并与课表 POST 重叠。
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
                // 乐观路径成功同样证明会话有效（options 默认端点直连成功或课表实时拉取成功）：
                // 刷新 lastVerifiedAt，避免后续 warm 操作因缺少新鲜度标记又串行 GET 一次 initMenu。
                // v4 起 options 直连成功不必再有 menuCache；isSessionWarm / verify 缓存只看 lastVerifiedAt。
                val readyChannel = optimisticOutcome.channel
                sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                    cacheRepo.markVerified(readyChannel)
                    lastReadyChannel = readyChannel
                }
                cookieStore.flushAsync()
                perfPhases["verify"] = 0L
                return@withContext optimisticOutcome
            }
            if (optimisticOutcome is QuickRefreshNativeOutcome.NeedsLogin) {
                // L11：旧 wengine_vpn_ticket + savedYear/savedSem 时，乐观路径收到真正的网关 denied 不得把残票
                // 原样留下后永久返回同一失败：先清旧票并失效该通道缓存，下一次会走正常校验（有 CASTGC 时也会先静默换票）。
                // N7 默认不回退 WFW，因此这里仍原样返回 denied 交给 UI 展示准确权限说明。
                if (optimisticOutcome.isWebVpnDenied) {
                    if (optimisticOutcome.channel == SyncChannel.WEBVPN) clearStaleWebVpnTicket()
                    invalidateSessionCache(optimisticOutcome.channel)
                    perfPhases["verify"] = 0L
                    return@withContext optimisticOutcome
                }
                if (optimisticOutcome.isMfa) {
                    perfPhases["verify"] = 0L
                    return@withContext optimisticOutcome
                }
                // cookie 过期但可能可静默续期：强制校验（会走 CAS 静默续期/通道切换），Ready 后重试一次完整流程
                onProgress("登录状态可能已过期，正在校验并续期...")
                val forceStartMs = System.currentTimeMillis()
                val forcedSession = establishOrVerifySession(activeChannel, forceReverify = true, allowLegacyWfw = preferLegacyWfw)
                val resolved = resolveQuickRefreshSession(forcedSession, activeChannel, offCampusTarget, context, onProgress, allowLegacyWfw = preferLegacyWfw)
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
        val session = establishOrVerifySession(activeChannel, forceReverify = false, allowLegacyWfw = preferLegacyWfw)
        val resolved = resolveQuickRefreshSession(session, activeChannel, offCampusTarget, context, onProgress, allowLegacyWfw = preferLegacyWfw)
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
        var refreshedFromEmptyNextTermFallback = false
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
            // 期末周防踩坑：学校教务常在当前学期期末周提前把下拉框翻到“下一学期”，而下学期课表尚未公布（0 门课）。
            // 若新学期查到空课表且本地已有在读学期，则自动保底回退刷新本学期，避免快刷在整个期末周必挂。
            val isEmptyNewTerm = fetched is NativeCallResult.Failure &&
                !fetched.isNetworkError &&
                fetched.message.contains("未查询到课程")
            if (isEmptyNewTerm && canPrefetchSavedTerm && (targetYear != savedTermYear || targetSem != savedTermSem)) {
                onProgress("下学期课表暂未公布，正在改为刷新本学期...")
                val fallbackRes = syncCoursesAndCalendar(activeChannel, savedTermYear, savedTermSem)
                if (fallbackRes is NativeCallResult.Success) {
                    targetYear = savedTermYear
                    targetSem = savedTermSem
                    targetLabel = savedTermLabel.ifBlank {
                        val yNum = savedTermYear.toIntOrNull()
                        val yTxt = if (yNum != null) "$yNum-${yNum + 1}" else savedTermYear
                        "$yTxt ${GdouSyncCourseParsing.formatSemesterText(savedTermSem, "")}"
                    }
                    refreshedFromEmptyNextTermFallback = true
                    fallbackRes
                } else {
                    fetched
                }
            } else {
                fetched
            }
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
                    summary = if (refreshedFromEmptyNextTermFallback) {
                        "下学期暂未排课，已为你刷新本学期：最新 ${cRes.data.courses.size} 条课程（已自动保留手动调课）"
                    } else {
                        "课表已刷新：最新 ${cRes.data.courses.size} 条课程（已自动保留手动调课）"
                    }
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
        onProgress: (String) -> Unit,
        allowLegacyWfw: Boolean = false
    ): QuickRefreshSessionResult {
        var session = initialSession
        var activeChannel = initialChannel

        // If on-campus direct failed due to network error, probe and seamlessly switch off-campus
        if (session is SessionCheckResult.NetworkError && activeChannel == SyncChannel.ON_CAMPUS && context != null) {
            onProgress("直连受限，正在切至校外通道...")
            val probe = quickRefreshProbe(context, cached = false)
            if (probe.state == CampusNetworkState.OFF_CAMPUS_ONLY) {
                activeChannel = offCampusTarget
                session = establishOrVerifySession(activeChannel, forceReverify = true, allowLegacyWfw = allowLegacyWfw)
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
                session = establishOrVerifySession(activeChannel, forceReverify = false, allowLegacyWfw = allowLegacyWfw)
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

        var analyzedKbResp: HttpOutcome? = null
        var kbAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
        fun kbPageAnalysis(): GdouSyncHtmlParser.HtmlPageAnalysis {
            val cur = kbResp
            if (analyzedKbResp === cur && kbAnalysis != null) return kbAnalysis!!
            return GdouSyncHtmlParser.analyzeHtmlPage(
                cur.body,
                "教务当前未返回课表数据，请确认已完成登录或评教后重试"
            ).also {
                analyzedKbResp = cur
                kbAnalysis = it
            }
        }
        val kbTrimmed = kbResp.body.trim()
        val kbIsJson = kbResp.statusCode in 200..299 && (kbTrimmed.startsWith("{") || kbTrimmed.startsWith("["))
        if (!kbIsJson && !kbResp.networkError) {
            val initialKbExpired = isAuthExpiredHttpOutcome(kbResp) { kbPageAnalysis() } ||
                (kbTrimmed.isNotEmpty() && kbPageAnalysis().authExpired)
            val initialKbEval = !initialKbExpired && kbTrimmed.isNotEmpty() && kbPageAnalysis().evalIntercept
            if (!initialKbExpired && !initialKbEval) {
                // Pre-warm schedule index once and retry discovered endpoints
                executeHttp(buildJwUrl(channel, GdouSyncEndpoints.TERM_OPTIONS), "GET", channel)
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
        }

        val raw = kbResp.body
        val trimmed = raw.trim()
        if (isAuthExpiredHttpOutcome(kbResp) { kbPageAnalysis() }) {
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
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) {
            val page = kbPageAnalysis()
            if (page.evalIntercept) {
                return@withContext NativeCallResult.EvalIntercept(page.hint)
            }
            if (page.authExpired) {
                invalidateSessionCache(channel)
                return@withContext NativeCallResult.AuthExpired(
                    resumeUrl = resolveInteractiveResumeUrl(channel, kbResp.finalUrl),
                    message = "登录状态已过期，请重新登录"
                )
            }
            return@withContext NativeCallResult.Failure(page.hint)
        }

        val root = try {
            json.parseToJsonElement(trimmed) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return@withContext NativeCallResult.Failure("教务课表数据格式异常，请稍后重试")

        val kbList = (root["kbList"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val sjkList = (root["sjkList"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

        val mappedCourses = mapCourseItems(kbList, sjkList)
        val practiceCourses = mappedCourses.practiceCourses
        val merged = mergeAndDistinctCourses(mappedCourses.courses)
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
        // 课程同步成功即视为确认了（可能已变化的）当前学年学期：清空空教室上下文/结果缓存，
        // 避免开学换学期后仍用旧 xnm/xqm 的上下文和旧空闲教室结果。
        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
            cacheRepo.markVerified(channel)
            cacheRepo.clearEmptyRoomCaches(channel)
        }
        NativeCallResult.Success(
            SyncedCoursesNativeResult(
                courses = merged,
                practiceCourses = practiceCourses,
                startDate = semInfo?.first,
                totalWeeks = totalWeeks,
                detectedCampusId = GdouSyncCourseParsing.detectCampusFromKbList(kbList)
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
                var warmProbeOutcome: PaginatedOutcome? = null
                val cachedEp = warmGradeEndpoint(channel)
                if (!cachedEp.isNullOrBlank()) {
                    val fastRes = queryGradesOnce(cachedEp, "", "")
                    warmProbeOutcome = fastRes
                    if (fastRes.ok) {
                        val mapped = mapGradeItems(fastRes.items)
                        if (mapped.isNotEmpty()) {
                            val lv = lvDef.await()
                            return@coroutineScope NativeCallResult.Success(
                                SyncedGradesNativeResult(mapped, lv.items, lv.authoritative, lv.notDeployed)
                            )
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
                        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                            cacheRepo.workingGradeEpCache.remove(channel)
                            warmEndpointStore?.removeGradeEndpoint(channel)
                        }
                    }
                }

                // v4/v4.1：默认成绩端点直连优先；若主端点返回 910（广海正方 V9 实测 cxDcListByXs 返回 910、
                // cxXsgrcj 直通 200），在进入重型 HTML 预热前顺带直试一次 GRADE_SECONDARY。
                val prefetchedGradeOutcomes = HashMap<String, PaginatedOutcome>()
                var primaryStatus = 0
                for (directGradeEp in listOf(GdouSyncEndpoints.GRADE_PRIMARY, GdouSyncEndpoints.GRADE_SECONDARY)) {
                    if (directGradeEp == GdouSyncEndpoints.GRADE_SECONDARY && (primaryStatus != 910 || cachedEp == directGradeEp)) {
                        break
                    }
                    // warm 端点恰好就是默认端点且刚刚查过（空结果/失败）：直接复用那次结果，别再打同一端点一次。
                    val directGradeOutcome = if (cachedEp == directGradeEp && warmProbeOutcome != null) {
                        warmProbeOutcome
                    } else {
                        queryGradesOnce(directGradeEp, "", "")
                    }
                    prefetchedGradeOutcomes[directGradeEp] = directGradeOutcome
                    if (directGradeEp == GdouSyncEndpoints.GRADE_PRIMARY) primaryStatus = directGradeOutcome.status
                    if (directGradeOutcome.ok) {
                        val directMapped = mapGradeItems(directGradeOutcome.items)
                        if (directMapped.isNotEmpty()) {
                            sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                                cacheRepo.workingGradeEpCache[channel] = directGradeEp
                                warmEndpointStore?.saveGradeEndpoint(channel, directGradeEp)
                            }
                            val lv = lvDef.await()
                            return@coroutineScope NativeCallResult.Success(
                                SyncedGradesNativeResult(directMapped, lv.items, lv.authoritative, lv.notDeployed)
                            )
                        }
                    } else if (directGradeOutcome.authExpired || directGradeOutcome.isMfa || directGradeOutcome.isWebVpnDenied) {
                        lvDef.cancel()
                        invalidateSessionCache(channel)
                        return@coroutineScope NativeCallResult.AuthExpired(
                            resumeUrl = resolveInteractiveResumeUrl(channel, directGradeOutcome.resumeUrl),
                            message = if (directGradeOutcome.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                            isMfa = directGradeOutcome.isMfa,
                            isWebVpnDenied = directGradeOutcome.isWebVpnDenied
                        )
                    }
                }

                val wDef = async {
                    executeHttp(buildJwUrl(channel, GdouSyncEndpoints.GRADE_WARMUP_PAGE), "GET", channel)
                }
                val mDef = async { ensureMenuEndpoints(channel) }
                val warmResp = wDef.await()
                val discovered = mDef.await()

                val pageDiscovered = mutableListOf<String>()
                if (warmResp.statusCode in 200..299 && warmResp.body.isNotBlank()) {
                    GRADE_PAGE_EP_RE.findAll(warmResp.body).forEach { m ->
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
                    addAll(GdouSyncEndpoints.defaultGradeEndpoints)
                }

                val workingEps = mutableListOf<String>()
                var confirmedZeroTotal = false
                var lastHttpError = 0
                var htmlHint = ""
                var evalIntercept = false
                var authOutcome: NativeCallResult.AuthExpired? = null

                for (ep in endpoints) {
                    currentCoroutineContext().ensureActive()
                    val res = prefetchedGradeOutcomes.remove(ep) ?: queryGradesOnce(ep, "", "")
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
                        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                            cacheRepo.workingGradeEpCache[channel] = ep
                            warmEndpointStore?.saveGradeEndpoint(channel, ep)
                        }
                        val lv = lvDef.await()
                        return@coroutineScope NativeCallResult.Success(
                            SyncedGradesNativeResult(mapped, lv.items, lv.authoritative, lv.notDeployed)
                        )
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
                        val lv = lvDef.await()
                        return@coroutineScope NativeCallResult.Success(
                            SyncedGradesNativeResult(collected, lv.items, lv.authoritative, lv.notDeployed)
                        )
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
            return res to mapExamItems(res.items, qXnm, qXqm, academicYear)
        }

        // Fast path: reuse last proven exam endpoint to skip heavy HTML warmup GET
        var warmExamResult: Pair<PaginatedOutcome, List<ExamItem>>? = null
        val cachedExamEp = warmExamEndpoint(channel)
        if (!cachedExamEp.isNullOrBlank()) {
            val fastResult = queryExamsOnce(cachedExamEp, academicYear, semesterCode)
            warmExamResult = fastResult
            val (fastRes, fastExams) = fastResult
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
                sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                    cacheRepo.workingExamEpCache.remove(channel)
                    warmEndpointStore?.removeExamEndpoint(channel)
                }
            }
        }

        // v4：默认考试端点直连优先。命中非空考试立即返回并写入 warm 端点缓存，不再先并发
        // 考试页 HTML 预热 + initMenu；空/失败/无权限/评教/认证结果保持旧探测流程（预取结果复用）。
        val prefetchedExamOutcomes = HashMap<String, Pair<PaginatedOutcome, List<ExamItem>>>()
        val directExamEp = GdouSyncEndpoints.EXAM_PRIMARY
        // warm 端点恰好就是默认端点且刚刚查过（空结果/失败）：直接复用那次结果，别再打同一端点一次。
        val directExamResult = if (cachedExamEp == directExamEp && warmExamResult != null) {
            warmExamResult
        } else {
            queryExamsOnce(directExamEp, academicYear, semesterCode)
        }
        prefetchedExamOutcomes[directExamEp] = directExamResult
        val (directExamOutcome, directExams) = directExamResult
        if (directExamOutcome.ok && directExams.isNotEmpty()) {
            sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                cacheRepo.workingExamEpCache[channel] = directExamEp
                warmEndpointStore?.saveExamEndpoint(channel, directExamEp)
            }
            return@withContext NativeCallResult.Success(directExams)
        }
        if (!directExamOutcome.ok &&
            (directExamOutcome.authExpired || directExamOutcome.isMfa || directExamOutcome.isWebVpnDenied)
        ) {
            invalidateSessionCache(channel)
            return@withContext NativeCallResult.AuthExpired(
                resumeUrl = resolveInteractiveResumeUrl(channel, directExamOutcome.resumeUrl),
                message = if (directExamOutcome.isMfa) "需要完成二次验证" else "登录状态已过期，请重新登录",
                isMfa = directExamOutcome.isMfa,
                isWebVpnDenied = directExamOutcome.isWebVpnDenied
            )
        }

        val (_, discovered) = coroutineScope {
            val wDef = async {
                executeHttp(buildJwUrl(channel, GdouSyncEndpoints.EXAM_WARMUP_PAGE), "GET", channel)
            }
            val mDef = async { ensureMenuEndpoints(channel) }
            wDef.await() to mDef.await()
        }

        val endpoints = LinkedHashSet<String>().apply {
            addAll(discovered.examEps)
            addAll(GdouSyncEndpoints.defaultExamEndpoints)
        }

        var workingEp: String? = null
        var lastHttpError = 0
        var htmlHint = ""
        var evalIntercept = false
        var authOutcome: NativeCallResult.AuthExpired? = null

        for (ep in endpoints) {
            currentCoroutineContext().ensureActive()
            val (res, exams) = prefetchedExamOutcomes.remove(ep) ?: queryExamsOnce(ep, academicYear, semesterCode)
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
                sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                    cacheRepo.workingExamEpCache[channel] = ep
                    warmEndpointStore?.saveExamEndpoint(channel, ep)
                }
                return@withContext NativeCallResult.Success(exams)
            }
        }

        if (authOutcome != null) {
            invalidateSessionCache(channel)
            return@withContext authOutcome
        }

        if (workingEp != null && semesterCode.isNotEmpty()) {
            val (yearRes, yearExams) = queryExamsOnce(workingEp, academicYear, "")
            if (yearRes.ok && yearExams.isNotEmpty()) {
                sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                    cacheRepo.workingExamEpCache[channel] = workingEp
                    warmEndpointStore?.saveExamEndpoint(channel, workingEp)
                }
                return@withContext NativeCallResult.Success(yearExams)
            }
        }
        if (workingEp != null) {
            val (allRes, allExams) = queryExamsOnce(workingEp, "", "")
            if (allRes.ok && allExams.isNotEmpty()) {
                sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                    cacheRepo.workingExamEpCache[channel] = workingEp
                    warmEndpointStore?.saveExamEndpoint(channel, workingEp)
                }
                return@withContext NativeCallResult.Success(allExams)
            }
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
        val w = weekNumber.coerceIn(1, 30)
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
            val primeCount = rooms.count { r -> isPrimeStudyRoom(r) }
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
        if (cachedRooms != null && isFresh(cachedRooms.first, EMPTY_ROOM_QUERY_TTL_MS)) {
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
        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
            val nowMs = System.currentTimeMillis()
            evictEmptyRoomQueryCacheIfNeeded(emptyRoomQueryCache, queryCacheKey, nowMs)
            emptyRoomQueryCache[queryCacheKey] = nowMs to intersected
        }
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
        val w = weekNumber.coerceIn(1, 30)
        val d = dayOfWeek.coerceIn(1, 7)
        val targetRaw = roomName.trim()
        val targetCore = targetRaw.replace(TRAILING_BRACKET_RE, "").trim()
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
                    mc.replace(TRAILING_BRACKET_RE, "").trim() == targetCore ||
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

    /**
     * 读取跨进程持久化的空教室查询上下文（10 分钟 TTL，与内存缓存一致）。
     * 必须同时匹配当前调用方的 channel + 校区关键字 + fallback 学年/学期绑定；过期/不匹配/损坏/异常一律 null 回退 GET。
     * 命中只写回内存缓存，不刷新会话校验状态。
     */
    private fun loadValidPersistedEmptyRoomCtx(
        channel: SyncChannel,
        campusKeyword: String,
        fallbackYear: String,
        fallbackSem: String,
        nowMs: Long = System.currentTimeMillis()
    ): PersistedEmptyRoomContext? =
        cacheRepo.loadValidPersistedEmptyRoomCtx(channel, campusKeyword, fallbackYear, fallbackSem, nowMs)

    private suspend fun resolveEmptyRoomQueryContext(
        channel: SyncChannel,
        campusKeyword: String,
        fallbackYear: String,
        fallbackSem: String
    ): NativeCallResult<EmptyRoomCtx> {
        val cacheKey = "${channel.name}|${campusKeyword.trim()}|${fallbackYear.trim()}|${fallbackSem.trim()}"
        val now = System.currentTimeMillis()
        val cached = emptyRoomCtxCache[cacheKey]
        if (cached != null && isFresh(cached.first, EMPTY_ROOM_CTX_TTL_MS, now)) {
            return NativeCallResult.Success(cached.second)
        }
        // 冷启动命中持久上下文：少发一次上下文 GET；TTL 沿用原保存时刻。
        val persisted = loadValidPersistedEmptyRoomCtx(channel, campusKeyword, fallbackYear, fallbackSem, now)
        if (persisted != null) {
            val ctx = EmptyRoomCtx(persisted.xnm, persisted.xqm, persisted.xqhId)
            sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                emptyRoomCtxCache[cacheKey] = persisted.savedAtMs to ctx
            }
            return NativeCallResult.Success(ctx)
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
        var respAnalysis: GdouSyncHtmlParser.HtmlPageAnalysis? = null
        fun pageAnalysis(): GdouSyncHtmlParser.HtmlPageAnalysis =
            respAnalysis ?: GdouSyncHtmlParser.analyzeHtmlPage(
                resp.body,
                "空教室查询页未返回可用的学年学期信息，请稍后重试"
            ).also { respAnalysis = it }
        if (isAuthExpiredHttpOutcome(resp) { pageAnalysis() }) {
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
        val page = pageAnalysis()
        if (page.evalIntercept) {
            return NativeCallResult.EvalIntercept(page.hint)
        }
        if (page.authExpired) {
            invalidateSessionCache(channel)
            return NativeCallResult.AuthExpired(
                resumeUrl = resolveInteractiveResumeUrl(channel, resp.finalUrl),
                message = "教务登录态已过期，请重新登录后再查询空教室"
            )
        }
        val html = resp.body
        var yearSignal = false
        var semSignal = false
        val dmCx = parseSelectOptionsFromHtml(html, "dm_cx")
        val dmVal = dmCx.selectedValue
        if (dmVal.contains("-")) {
            val parts = dmVal.split("-")
            if (parts[0].isNotBlank()) {
                xnm = parts[0].trim()
                yearSignal = true
            }
            if (parts.getOrNull(1)?.isNotBlank() == true) {
                xqm = parts[1].trim()
                semSignal = true
            }
        }
        val xnmSel = parseSelectOptionsFromHtml(html, "xnm").selectedValue
        val xqmSel = parseSelectOptionsFromHtml(html, "xqm").selectedValue
        if (xnmSel.isNotBlank()) {
            xnm = xnmSel
            yearSignal = true
        }
        if (xqmSel.isNotBlank()) {
            xqm = xqmSel
            semSignal = true
        }
        val xqSel = parseSelectOptionsFromHtml(html, "xqh_id")
        if (xqSel.options.isNotEmpty()) {
            val matched = xqSel.options.firstOrNull { campusKeyword.isNotBlank() && it.text.contains(campusKeyword) }
            if (matched != null) xqhId = matched.value
            else if (xqhId.isEmpty()) xqhId = xqSel.options.first().value
        }
        if (!yearSignal || !semSignal) {
            // 200 但学年/学期任一未被页面显式确认：不能拿本地 fallback/旧 settings 当“成功”去查，更不能缓存（SYNC-07）。
            // 即使 xqh_id 下拉存在、或只给了 xnm/xqm 其中一个字段，也一样 fail-closed。
            return NativeCallResult.Failure(page.hint)
        }
        val resolved = EmptyRoomCtx(xnm, xqm, xqhId)
        // 只有页面显式给出学年/学期才缓存上下文；fallback 值（可能来自旧 settings）不再被缓存 10 分钟。
        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
            val savedAt = System.currentTimeMillis()
            emptyRoomCtxCache[cacheKey] = savedAt to resolved
            try {
                warmEndpointStore?.saveEmptyRoomContext(
                    channel,
                    PersistedEmptyRoomContext(
                        savedAtMs = savedAt,
                        campusKeyword = campusKeyword.trim(),
                        fallbackYear = fallbackYear.trim(),
                        fallbackSemester = fallbackSem.trim(),
                        xnm = resolved.xnm,
                        xqm = resolved.xqm,
                        xqhId = resolved.xqhId
                    )
                )
            } catch (_: Throwable) {
                // 持久化失败不影响本次查询
            }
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

    private suspend fun queryLevelExamPage(channel: SyncChannel, ep: String): PaginatedOutcome =
        fetchPaginatedJwItems(
            channel = channel,
            ep = ep,
            buildFormForPage = { pageNo ->
                "_search=false&nd=${System.currentTimeMillis()}&queryModel.showCount=200&queryModel.currentPage=$pageNo&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
            },
            maxPages = 5,
            fallbackHint = ""
        )

    /**
     * 等级考：默认端点直连先行。
     * - 任一默认端点返回非空等级考 → 直接返回，不再发 initMenu（因此 warm 成绩端点命中时不会并发菜单 GET），authoritative=true；
     * - 两个默认端点都成功且都带显式 totalResult 但为空 → 确认无等级考（authoritative=true），同样不再为“可能同路径”的菜单端点白跑 initMenu；
     * - 任一默认端点非成功（HTTP/网络/评教/认证），或 200 的 {} / [] 空壳（hasTotalResult=false）→ 回退旧“菜单发现 + 候选探测”逻辑；
     *   legacy 拿到非空 → authoritative=true（非空结果本就会覆盖）；legacy 最终仍为空 → authoritative=false，上层不得清空旧等级考。
     */
    private suspend fun syncLevelExamsGentle(channel: SyncChannel): LevelExamsFetchResult {
        val prefetched = HashMap<String, PaginatedOutcome>()
        var sawExplicitZero = false
        var sawUnexpectedFailure = false
        var allNotDeployed404Or910 = true
        for (ep in GdouSyncEndpoints.defaultLevelExamEndpoints) {
            currentCoroutineContext().ensureActive()
            val res = queryLevelExamPage(channel, ep)
            prefetched[ep] = res
            if (res.ok) {
                allNotDeployed404Or910 = false
                val mapped = mapLevelExamItems(res.items)
                if (mapped.isNotEmpty()) return LevelExamsFetchResult(mapped, authoritative = true)
                // 只有服务端明确给出 totalResult（如 {"items":[],"totalResult":0}）才算“确认无等级考”；
                // 200 的 {} / [] 这类无法确认的空壳响应仍回退旧探测，避免把异常空壳当权威空结果。
                if (res.hasTotalResult) {
                    sawExplicitZero = true
                } else {
                    sawUnexpectedFailure = true
                }
                continue
            }
            if (res.status != 404 && res.status != 910) {
                allNotDeployed404Or910 = false
                sawUnexpectedFailure = true
            }
        }
        // 至少一个默认端点明确返回 totalResult=0，且其余默认端点要么同样显式 0 要么返回 404/910（未部署）：
        // 直接确认无等级考（authoritative=true），不再因另一个无效 gnmkdm 404 丢弃前一个权威空结果。
        if (sawExplicitZero && !sawUnexpectedFailure) {
            return LevelExamsFetchResult(emptyList(), authoritative = true)
        }
        val (legacy, legacyAllNotDeployed) = syncLevelExamsLegacyWithStatus(channel, prefetched)
        if (legacy.isNotEmpty()) {
            return LevelExamsFetchResult(legacy, authoritative = true)
        }
        // 若全部默认端点及菜单探测结果均为 404/910（如广海正方未部署独立 djkscx 接口），
        // 保持 authoritative=false 以保护本地旧记录，同时标记 notDeployed=true 避免每次同步误警。
        return LevelExamsFetchResult(
            items = emptyList(),
            authoritative = false,
            notDeployed = allNotDeployed404Or910 && legacyAllNotDeployed
        )
    }

    private suspend fun syncLevelExamsLegacyWithStatus(
        channel: SyncChannel,
        prefetched: Map<String, PaginatedOutcome>
    ): Pair<List<LevelExamItem>, Boolean> {
        val discovered = ensureMenuEndpoints(channel)
        val eps = LinkedHashSet<String>().apply {
            addAll(discovered.levelExamEps)
            addAll(GdouSyncEndpoints.defaultLevelExamEndpoints)
        }
        var allNotDeployed = true
        for (ep in eps) {
            currentCoroutineContext().ensureActive()
            val res = prefetched[ep] ?: queryLevelExamPage(channel, ep)
            if (!res.ok) {
                if (res.status != 404 && res.status != 910) allNotDeployed = false
                continue
            }
            allNotDeployed = false
            val mapped = mapLevelExamItems(res.items)
            if (mapped.isNotEmpty()) return mapped to false
        }
        return emptyList<LevelExamItem>() to allNotDeployed
    }

    /**
     * 读取跨进程持久化的校历信息（与内存缓存同 30 分钟 TTL；绑定的 xnm/xqm 必须与请求一致）。
     * 过期 / 未来时间戳 / 结构非法 / 异常 → null，调用方回退真实 POST。
     */
    private fun loadValidPersistedSemesterInfo(
        channel: SyncChannel,
        xnm: String,
        xqm: String,
        nowMs: Long = System.currentTimeMillis()
    ): PersistedSemesterInfo? = cacheRepo.loadValidPersistedSemesterInfo(channel, xnm, xqm, nowMs)

    private suspend fun fetchSemesterInfo(channel: SyncChannel, xnm: String, xqm: String): Pair<String?, Int>? {
        val cacheKey = "${channel.name}|$xnm|$xqm"
        val now = System.currentTimeMillis()
        val cached = semesterInfoCache[cacheKey]
        if (cached != null && isFresh(cached.first, SEMESTER_INFO_TTL_MS, now)) {
            return cached.second
        }
        // 冷启动命中持久校历：少发一次 POST；TTL 沿用原保存时刻，不刷新 lastVerifiedAt。
        val persisted = loadValidPersistedSemesterInfo(channel, xnm, xqm, now)
        if (persisted != null) {
            val pair = persisted.startDate to persisted.totalWeeks
            sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                semesterInfoCache[cacheKey] = persisted.savedAtMs to pair
            }
            return pair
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
        val startDate = GdouSyncCourseParsing.findSemesterStartDate(arr)
        // 无法解析开学日期时不写 30 分钟负缓存，否则一次解析失败会被缓存半小时
        val startDateText = startDate?.takeIf { it.isNotBlank() } ?: return null
        val result = startDateText to (if (maxWeekNo > 0) maxWeekNo else arr.size)
        val savedAt = System.currentTimeMillis()
        sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
            semesterInfoCache[cacheKey] = savedAt to result
            try {
                warmEndpointStore?.saveSemesterInfo(
                    channel,
                    PersistedSemesterInfo(savedAt, xnm.trim(), xqm.trim(), startDateText, result.second)
                )
            } catch (_: Throwable) {
                // 持久化失败不影响本次校历结果
            }
        }
        return result
    }

    private suspend fun ensureMenuEndpoints(channel: SyncChannel): DiscoveredMenuEndpoints {
        menuCache[channel]?.let { return it }
        // 单飞菜单发现：成绩/等级考/考试模块并发启动时只会真正 GET 一次 index_initMenu；等待者共享这一次
        // 的成功或失败（空结果）——失败后不会被串行放大成多轮超时。
        return sessionGuard.menuFlight(channel) {
            menuCache[channel]?.let { return@menuFlight it }
            val resp = executeHttp(buildJwUrl(channel, GdouSyncEndpoints.MENU), "GET", channel)
            if (resp.statusCode in 200..299 && resp.body.isNotBlank() && !isAuthExpiredHtml(resp.body)) {
                val parsed = parseMenuEndpoints(resp.body)
                sessionGuard.commitIfActive(sessionGuard.operationEpoch()) {
                    menuCache[channel] = parsed
                }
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
    ): PaginatedOutcome = transport.fetchPaginatedJwItems(channel, ep, buildFormForPage, maxPages, fallbackHint)

    private suspend fun executeHttp(
        urlStr: String,
        method: String,
        channel: SyncChannel,
        formBody: String? = null,
        expectJson: Boolean = false,
        timeoutMs: Int = 11_000,
        maxAttempts: Int = 3
    ): HttpOutcome = transport.executeHttp(urlStr, method, channel, formBody, expectJson, timeoutMs, maxAttempts)


    private fun resolveInteractiveResumeUrl(channel: SyncChannel, finalUrl: String): String {
        val trimmed = finalUrl.trim()
        if (trimmed.isNotEmpty() && isAllowedRequestUrl(trimmed, allowLoopbackForTest)) {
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

    private fun buildJwUrl(channel: SyncChannel, relativePath: String): String =
        transport.buildJwUrl(channel, relativePath)

    companion object {
        private val TITLE_RE = GdouSyncHtmlParser.TITLE_RE
        private val WS_RE = GdouSyncHtmlParser.WS_RE
        private val GRADE_PAGE_EP_RE = Regex("""(/cjcx/cjcx_cx[A-Za-z0-9_]+\.html(?:\?[^'"\s)]*)?)""")
        private val TRAILING_BRACKET_RE = Regex("""[（(][^）)]*[）)]$""")
        private val MENU_ATTR_SAMPLE_RE = Regex("""(?:onclick|href|data-[a-z0-9-]+)\s*=\s*["'][^"']*(?:kbcx|cjcx|kwgl|cdjy|gnmkdm|Menu|\.html)[^"']*["']""", RegexOption.IGNORE_CASE)
        private val CJK_RE = Regex("[\\u4e00-\\u9fa5]")

        internal fun evictEmptyRoomQueryCacheIfNeeded(
            cache: MutableMap<String, Pair<Long, Map<String, EmptyClassroomItem>>>,
            keyToInsert: String,
            nowMs: Long,
            maxEntries: Int = 16,
            ttlMs: Long = EMPTY_ROOM_QUERY_TTL_MS
        ) {
            if (cache.containsKey(keyToInsert) || cache.size < maxEntries) return
            cache.entries.removeIf { (_, v) -> !isFresh(v.first, ttlMs, nowMs) }
            while (cache.size >= maxEntries) {
                val oldestKey = cache.entries.minByOrNull { it.value.first }?.key ?: break
                cache.remove(oldestKey)
            }
        }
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

        // ---- 以下公开静态入口保留原签名，实现已抽到 GdouSyncHtmlParser / GdouSyncCourseParsing；行为不变 ----

        fun isHeavyDecorativeAuthAsset(url: String?): Boolean =
            GdouSyncHtmlParser.isHeavyDecorativeAuthAsset(url)

        internal fun extractHtmlParts(rawText: String?): GdouSyncHtmlParser.HtmlParts =
            GdouSyncHtmlParser.extractHtmlParts(rawText)

        fun hasJwModuleDom(rawText: String?): Boolean = GdouSyncHtmlParser.hasJwModuleDom(rawText)

        fun hasAuthFormDom(rawText: String?): Boolean = GdouSyncHtmlParser.hasAuthFormDom(rawText)

        fun isStrongAuthExpiredHtml(rawText: String?): Boolean = GdouSyncHtmlParser.isStrongAuthExpiredHtml(rawText)

        fun isEvalInterceptHtml(rawText: String?): Boolean = GdouSyncHtmlParser.isEvalInterceptHtml(rawText)

        fun isAuthExpiredStatus(status: Int): Boolean = GdouSyncHtmlParser.isAuthExpiredStatus(status)

        fun isAuthExpiredHtml(rawText: String?): Boolean = GdouSyncHtmlParser.isAuthExpiredHtml(rawText)

        fun classifyNonJsonHtml(rawText: String?, fallbackMsg: String): String =
            GdouSyncHtmlParser.classifyNonJsonHtml(rawText, fallbackMsg)

        fun stripProxyPrefix(rawPath: String?): String = GdouSyncHtmlParser.stripProxyPrefix(rawPath)

        fun parseMenuEndpoints(html: String): DiscoveredMenuEndpoints = GdouSyncHtmlParser.parseMenuEndpoints(html)

        data class ParsedSelectOptions(
            val options: List<TermOption>,
            val defaultIndex: Int,
            val selectedValue: String
        )

        fun parseSelectOptionsFromHtml(html: String, idOrName: String): ParsedSelectOptions {
            val r = GdouSyncHtmlParser.parseSelectOptionsFromHtml(html, idOrName)
            return ParsedSelectOptions(r.options, r.defaultIndex, r.selectedValue)
        }

        fun formatSemesterText(rawVal: String, rawText: String): String =
            GdouSyncCourseParsing.formatSemesterText(rawVal, rawText)

        fun parseWeeks(weekStr: String): List<Int> = GdouSyncCourseParsing.parseWeeks(weekStr)

        fun parseSectionRange(sectionStr: String): Pair<Int, Int>? =
            GdouSyncCourseParsing.parseSectionRange(sectionStr)

        fun parseDayOfWeek(raw: String): Int? = GdouSyncCourseParsing.parseDayOfWeek(raw)

        fun normalizeCourseName(rawName: String): String = GdouSyncCourseParsing.normalizeCourseName(rawName)

        fun normalizeCourseRemark(raw: String): String = GdouSyncCourseParsing.normalizeCourseRemark(raw)

        fun mergeAndDistinctCourses(courses: List<CourseItem>): List<CourseItem> =
            GdouSyncCourseParsing.mergeAndDistinctCourses(courses)

        fun resolveSemesterLabel(xqmmc: String, xqm: String, fallbackXqm: String, defaultLabel: String): String =
            GdouSyncCourseParsing.resolveSemesterLabel(xqmmc, xqm, fallbackXqm, defaultLabel)

        fun resolveGradeExamNature(ksxz: String, cxbj: String, kcbj: String): String =
            GdouSyncCourseParsing.resolveGradeExamNature(ksxz, cxbj, kcbj)

        fun getDefaultAcademicYear(today: LocalDate = LocalDate.now()): Int =
            GdouSyncCourseParsing.getDefaultAcademicYear(today)

        fun isDefaultFirstSemester(today: LocalDate = LocalDate.now()): Boolean =
            GdouSyncCourseParsing.isDefaultFirstSemester(today)

        /**
         * 轻量纯本地调课变动比对：仅比对教务同步课程（忽略用户手动加课），
         * 让「刷新课表 · 检查调课」可直接告诉学生是否发生换教室/调时间/增删课。
         */
        fun summarizeCourseRefreshDiff(
            previousCourses: List<CourseItem>,
            nextCourses: List<CourseItem>,
            practiceCount: Int = 0
        ): CourseRefreshDiffSummary =
            GdouSyncCourseParsing.summarizeCourseRefreshDiff(previousCourses, nextCourses, practiceCount)
    }
}
