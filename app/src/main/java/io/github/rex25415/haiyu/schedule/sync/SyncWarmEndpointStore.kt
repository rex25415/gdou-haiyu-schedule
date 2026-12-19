package io.github.rex25415.haiyu.schedule.sync

/**
 * 可选的「跨进程暖缓存」存储（只含相对端点路径、学年学期选项的 value/text/默认下标、校历开学日期/总周数、
 * 空教室查询的校区/学年学期上下文；不含 Cookie / 学号 / 姓名 / 任何 URL 查询串）。
 *
 * - 成绩/考试端点：引擎读取后仍会发一次真实请求验证，成功才继续快路径；失败（非鉴权原因）会移除条目并回退
 *   到 HTML 预热 + 候选探测；鉴权失败/退出登录会整体清掉，绝不会把陈旧端点当成功结果。
 * - term options / 校历 / 空教室上下文：仅作为冷启动减少重复请求的缓存，读取后仍按与进程内缓存相同的 TTL
 *   （10 分钟 / 30 分钟 / 10 分钟）与结构校验；过期、损坏、版本不符、上下文不匹配一律忽略并回退网络。
 *   其中 options 只接受真实解析出的非 fallback 结果，fallback 启发式永不落盘。
 * - 默认不启用：`GdouNativeSyncEngine(warmEndpointStore = null)` 时行为与仅进程内缓存一致。
 *   新增的持久化方法均带默认 no-op 实现，旧的第三方/测试实现无需改动即可编译。
 * - 接入：在构造引擎处传入 `SharedPreferencesSyncWarmEndpointStore(context)` 即可。
 */
interface SyncWarmEndpointStore {
    fun gradeEndpoint(channel: SyncChannel): String?
    fun examEndpoint(channel: SyncChannel): String?
    fun saveGradeEndpoint(channel: SyncChannel, endpoint: String)
    fun saveExamEndpoint(channel: SyncChannel, endpoint: String)
    fun removeGradeEndpoint(channel: SyncChannel)
    fun removeExamEndpoint(channel: SyncChannel)

    // ---- v4.1 跨进程暖缓存：默认 no-op，未接入持久存储时完全退回进程内缓存 ----

    /** 读取持久化的 term options 快照；调用方负责 TTL / 结构 / fallback 校验。 */
    fun loadTermOptions(channel: SyncChannel): PersistedTermOptions? = null

    /** 仅在真实解析出非 fallback 的 options 成功时调用。 */
    fun saveTermOptions(channel: SyncChannel, snapshot: PersistedTermOptions) {}

    /** 读取持久化的校历信息（绑定 xnm/xqm）；调用方负责 TTL / 结构校验。 */
    fun loadSemesterInfo(channel: SyncChannel, xnm: String, xqm: String): PersistedSemesterInfo? = null

    /** 仅在真实请求解析出开学日期后调用。 */
    fun saveSemesterInfo(channel: SyncChannel, info: PersistedSemesterInfo) {}

    /** 读取最近一次成功的空教室查询上下文；调用方负责 TTL / 结构与 channel/campus/fallback 绑定校验。 */
    fun loadEmptyRoomContext(channel: SyncChannel): PersistedEmptyRoomContext? = null

    /** 仅在页面显式给出学年/学期（termSignal）时调用；fallback 值不落盘。 */
    fun saveEmptyRoomContext(channel: SyncChannel, snapshot: PersistedEmptyRoomContext) {}

    /** 课表同步成功可能换学期时只清空教室上下文持久条目，不影响 options/校历/端点缓存。 */
    fun clearEmptyRoomContext(channel: SyncChannel? = null) {}

    /** [channel] 为 null 时清空全部通道（退出登录 / 清缓存），包括上面所有持久暖缓存。 */
    fun clear(channel: SyncChannel? = null)
}

/**
 * 基于 SharedPreferences 的默认持久实现，供主程序一行接入：
 * `GdouNativeSyncEngine(warmEndpointStore = SharedPreferencesSyncWarmEndpointStore(applicationContext))`
 *
 * 存储极小（每通道若干短字符串/小 JSON），读写异步 `apply()`，不会阻塞同步主流程。
 * 任何损坏/版本不符的持久值在读取时都被忽略并顺手删除，绝不抛异常影响同步。
 */
class SharedPreferencesSyncWarmEndpointStore internal constructor(
    private val prefs: android.content.SharedPreferences
) : SyncWarmEndpointStore {
    /** 主程序入口：`SharedPreferencesSyncWarmEndpointStore(applicationContext)`。 */
    constructor(context: android.content.Context) : this(
        context.applicationContext.getSharedPreferences(
            "haiyu_sync_warm_endpoints",
            android.content.Context.MODE_PRIVATE
        )
    )

    private fun key(kind: String, channel: SyncChannel): String = "${kind}_${channel.id}"

    private fun termOptionsKey(channel: SyncChannel): String = key("term_options", channel)

    private fun semesterInfoKey(channel: SyncChannel, xnm: String, xqm: String): String =
        "semester_${channel.id}_${xnm}_${xqm}"

    private fun emptyRoomContextKey(channel: SyncChannel): String = key("empty_room_ctx", channel)

    override fun gradeEndpoint(channel: SyncChannel): String? =
        prefs.getString(key("grade", channel), null)

    override fun examEndpoint(channel: SyncChannel): String? =
        prefs.getString(key("exam", channel), null)

    override fun saveGradeEndpoint(channel: SyncChannel, endpoint: String) {
        prefs.edit().putString(key("grade", channel), endpoint).apply()
    }

    override fun saveExamEndpoint(channel: SyncChannel, endpoint: String) {
        prefs.edit().putString(key("exam", channel), endpoint).apply()
    }

    override fun removeGradeEndpoint(channel: SyncChannel) {
        prefs.edit().remove(key("grade", channel)).apply()
    }

    override fun removeExamEndpoint(channel: SyncChannel) {
        prefs.edit().remove(key("exam", channel)).apply()
    }

    override fun loadTermOptions(channel: SyncChannel): PersistedTermOptions? {
        val k = termOptionsKey(channel)
        val raw = try { prefs.getString(k, null) } catch (_: Throwable) { return null } ?: return null
        val decoded = SyncWarmCacheCodec.decodeTermOptions(raw)
        if (decoded == null) {
            // 损坏/版本不符：删除后回退网络，避免每次冷启动都重复解坏数据
            try { prefs.edit().remove(k).apply() } catch (_: Throwable) {}
        }
        return decoded
    }

    override fun saveTermOptions(channel: SyncChannel, snapshot: PersistedTermOptions) {
        val raw = SyncWarmCacheCodec.encodeTermOptions(snapshot) ?: return
        try { prefs.edit().putString(termOptionsKey(channel), raw).apply() } catch (_: Throwable) {}
    }

    override fun loadSemesterInfo(channel: SyncChannel, xnm: String, xqm: String): PersistedSemesterInfo? {
        val y = xnm.trim()
        val s = xqm.trim()
        if (!SyncWarmCacheCodec.isSafeTermCode(y) || !SyncWarmCacheCodec.isSafeTermCode(s)) return null
        val k = semesterInfoKey(channel, y, s)
        val raw = try { prefs.getString(k, null) } catch (_: Throwable) { return null } ?: return null
        val decoded = SyncWarmCacheCodec.decodeSemesterInfo(raw)
        if (decoded == null || decoded.xnm != y || decoded.xqm != s) {
            try { prefs.edit().remove(k).apply() } catch (_: Throwable) {}
            return null
        }
        return decoded
    }

    override fun saveSemesterInfo(channel: SyncChannel, info: PersistedSemesterInfo) {
        val y = info.xnm.trim()
        val s = info.xqm.trim()
        if (!SyncWarmCacheCodec.isSafeTermCode(y) || !SyncWarmCacheCodec.isSafeTermCode(s)) return
        val raw = SyncWarmCacheCodec.encodeSemesterInfo(info.copy(xnm = y, xqm = s)) ?: return
        try { prefs.edit().putString(semesterInfoKey(channel, y, s), raw).apply() } catch (_: Throwable) {}
    }

    override fun loadEmptyRoomContext(channel: SyncChannel): PersistedEmptyRoomContext? {
        val k = emptyRoomContextKey(channel)
        val raw = try { prefs.getString(k, null) } catch (_: Throwable) { return null } ?: return null
        val decoded = SyncWarmCacheCodec.decodeEmptyRoomContext(raw)
        if (decoded == null) {
            try { prefs.edit().remove(k).apply() } catch (_: Throwable) {}
        }
        return decoded
    }

    override fun saveEmptyRoomContext(channel: SyncChannel, snapshot: PersistedEmptyRoomContext) {
        val raw = SyncWarmCacheCodec.encodeEmptyRoomContext(snapshot) ?: return
        try { prefs.edit().putString(emptyRoomContextKey(channel), raw).apply() } catch (_: Throwable) {}
    }

    override fun clearEmptyRoomContext(channel: SyncChannel?) {
        try {
            val editor = prefs.edit()
            if (channel == null) {
                prefs.all.keys.filter { it.startsWith("empty_room_ctx_") }.forEach { editor.remove(it) }
            } else {
                editor.remove(emptyRoomContextKey(channel))
            }
            editor.apply()
        } catch (_: Throwable) {}
    }

    override fun clear(channel: SyncChannel?) {
        try {
            val editor = prefs.edit()
            if (channel == null) {
                editor.clear()
            } else {
                editor.remove(key("grade", channel))
                    .remove(key("exam", channel))
                    .remove(termOptionsKey(channel))
                    .remove(emptyRoomContextKey(channel))
                prefs.all.keys.filter { it.startsWith("semester_${channel.id}_") }.forEach { editor.remove(it) }
            }
            editor.apply()
        } catch (_: Throwable) {}
    }
}
