package io.github.rex25415.haiyu.schedule.sync

import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import java.util.concurrent.ConcurrentHashMap

internal const val TERM_OPTIONS_TTL_MS = 10 * 60_000L
internal const val SEMESTER_INFO_TTL_MS = 30 * 60_000L
internal const val EMPTY_ROOM_CTX_TTL_MS = 10 * 60_000L
internal const val EMPTY_ROOM_QUERY_TTL_MS = 3 * 60_000L

/** 空教室查询解析出的学年/学期/校区上下文（私有模型，跨缓存/服务使用）。 */
internal data class EmptyRoomCtx(val xnm: String, val xqm: String, val xqhId: String)

/**
 * 引擎全部内存暖缓存与跨进程暖缓存读写（menu / term options / semester info / working grade&exam endpoints /
 * empty room ctx & query / lastVerifiedAt & latency）。
 *
 * - 只负责“存什么、TTL 是否新鲜、失效清哪些键”，不负责 epoch/singleFlight（由 [SyncSessionGuard] 负责）。
 * - 所有 TTL 判断走 [isFresh]（拒绝未来时间戳，修复时钟回拨）；持久化读取沿用相同 TTL 并拒绝损坏/绑定不匹配。
 * - 失效清理由 [invalidateSessionCache] / [clearEmptyRoomCaches] / [clearAllEmptyRoomCaches] 完成；
 *   调用方负责在提交锁内调用以与退出登录串行化。
 */
internal class SyncCacheRepository(
    private val warmEndpointStore: SyncWarmEndpointStore?,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    internal val menuCache = ConcurrentHashMap<SyncChannel, DiscoveredMenuEndpoints>()
    internal val termOptionsCache = ConcurrentHashMap<SyncChannel, Pair<Long, TermOptionsPayload>>()
    internal val semesterInfoCache = ConcurrentHashMap<String, Pair<Long, Pair<String?, Int>>>()
    internal val workingGradeEpCache = ConcurrentHashMap<SyncChannel, String>()
    internal val workingExamEpCache = ConcurrentHashMap<SyncChannel, String>()
    internal val emptyRoomCtxCache = ConcurrentHashMap<String, Pair<Long, EmptyRoomCtx>>()
    internal val emptyRoomQueryCache = ConcurrentHashMap<String, Pair<Long, Map<String, EmptyClassroomItem>>>()
    internal val lastVerifiedAt = ConcurrentHashMap<SyncChannel, Long>()
    internal val lastVerifiedLatencyMs = ConcurrentHashMap<SyncChannel, Long>()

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
        }
    }

    fun clearEmptyRoomCaches(channel: SyncChannel? = null) {
        if (channel == null) {
            emptyRoomCtxCache.clear()
            emptyRoomQueryCache.clear()
        } else {
            val prefix = "${channel.name}|"
            emptyRoomCtxCache.keys.removeIf { it.startsWith(prefix) }
            emptyRoomQueryCache.keys.removeIf { it.startsWith(prefix) }
        }
        // 只清空教室上下文持久条目，不动同一暖存储里的 options / 校历 / 端点缓存。
        try {
            warmEndpointStore?.clearEmptyRoomContext(channel)
        } catch (_: Throwable) {
        }
    }

    /**
     * 已证明可用的成绩/考试端点：先查进程内缓存，再查可选的跨进程 [SyncWarmEndpointStore]。
     * 从持久存储读出的值必须先通过白名单校验（只允许该模块的相对路径，不能带 scheme/host/换行），
     * 且后续一定会被真实请求验证；验证失败会走原有 warmup + 候选探测回退并清除条目。
     */
    fun warmGradeEndpoint(channel: SyncChannel): String? {
        workingGradeEpCache[channel]?.takeIf { it.isNotBlank() }?.let { return it }
        val stored = sanitizeWarmGradeEndpoint(warmEndpointStore?.gradeEndpoint(channel)) ?: return null
        workingGradeEpCache[channel] = stored
        return stored
    }

    fun warmExamEndpoint(channel: SyncChannel): String? {
        workingExamEpCache[channel]?.takeIf { it.isNotBlank() }?.let { return it }
        val stored = sanitizeWarmExamEndpoint(warmEndpointStore?.examEndpoint(channel)) ?: return null
        workingExamEpCache[channel] = stored
        return stored
    }

    fun markVerified(channel: SyncChannel, latencyMs: Long? = null) {
        lastVerifiedAt[channel] = clock()
        if (latencyMs != null) lastVerifiedLatencyMs[channel] = latencyMs
    }

    fun isVerifiedFresh(channel: SyncChannel, nowMs: Long = clock()): Boolean {
        val verifiedTs = lastVerifiedAt[channel] ?: return false
        return isFresh(verifiedTs, SESSION_WARM_TTL_MS, nowMs)
    }

    fun markTermOptionsVerified(channel: SyncChannel, payload: TermOptionsPayload) {
        val now = clock()
        lastVerifiedAt[channel] = now
        termOptionsCache[channel] = now to payload
        // 只有真实解析出的非 fallback options 才落盘（fallback 启发式永不持久化）。
        if (!payload.isFallback) {
            try {
                warmEndpointStore?.saveTermOptions(channel, PersistedTermOptions(now, payload))
            } catch (_: Throwable) {
                // 持久化失败不影响本次同步结果
            }
        }
    }

    /**
     * 读取跨进程持久化的 term options（与内存缓存同 TTL、同“非 fallback”规则）。
     * 过期 / 时间为未来（时钟回拨）/ 结构非法 / 异常一律返回 null，由调用方回退网络；
     * 命中只写回内存缓存，**不会**刷新 lastVerifiedAt（持久缓存不构成实时会话校验）。
     */
    fun loadValidPersistedTermOptions(
        channel: SyncChannel,
        nowMs: Long = clock()
    ): PersistedTermOptions? {
        val store = warmEndpointStore ?: return null
        val snapshot = try {
            store.loadTermOptions(channel)
        } catch (_: Throwable) {
            null
        } ?: return null
        if (!isFresh(snapshot.savedAtMs, TERM_OPTIONS_TTL_MS, nowMs)) return null
        if (!SyncWarmCacheCodec.isValidTermOptions(snapshot)) return null
        return snapshot
    }

    /**
     * 读取跨进程持久化的空教室查询上下文（10 分钟 TTL，与内存缓存一致）。
     * 必须同时匹配当前调用方的 channel + 校区关键字 + fallback 学年/学期绑定；过期/不匹配/损坏/异常一律 null 回退 GET。
     * 命中只写回内存缓存，不刷新会话校验状态。
     */
    fun loadValidPersistedEmptyRoomCtx(
        channel: SyncChannel,
        campusKeyword: String,
        fallbackYear: String,
        fallbackSem: String,
        nowMs: Long = clock()
    ): PersistedEmptyRoomContext? {
        val store = warmEndpointStore ?: return null
        val snapshot = try {
            store.loadEmptyRoomContext(channel)
        } catch (_: Throwable) {
            null
        } ?: return null
        if (snapshot.campusKeyword != campusKeyword.trim() ||
            snapshot.fallbackYear != fallbackYear.trim() ||
            snapshot.fallbackSemester != fallbackSem.trim()
        ) return null
        if (!isFresh(snapshot.savedAtMs, EMPTY_ROOM_CTX_TTL_MS, nowMs)) return null
        if (!SyncWarmCacheCodec.isValidEmptyRoomContext(snapshot)) return null
        return snapshot
    }

    /**
     * 读取跨进程持久化的校历信息（与内存缓存同 30 分钟 TTL；绑定的 xnm/xqm 必须与请求一致）。
     * 过期 / 未来时间戳 / 结构非法 / 异常 → null，调用方回退真实 POST。
     */
    fun loadValidPersistedSemesterInfo(
        channel: SyncChannel,
        xnm: String,
        xqm: String,
        nowMs: Long = clock()
    ): PersistedSemesterInfo? {
        val store = warmEndpointStore ?: return null
        val snapshot = try {
            store.loadSemesterInfo(channel, xnm, xqm)
        } catch (_: Throwable) {
            null
        } ?: return null
        if (snapshot.xnm != xnm.trim() || snapshot.xqm != xqm.trim()) return null
        if (!isFresh(snapshot.savedAtMs, SEMESTER_INFO_TTL_MS, nowMs)) return null
        if (!SyncWarmCacheCodec.isValidSemesterInfo(snapshot)) return null
        return snapshot
    }
}
