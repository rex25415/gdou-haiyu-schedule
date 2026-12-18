package io.github.rex25415.haiyu.schedule.sync

/**
 * 可选的「已证明可用候选端点」跨进程缓存（只存相对路径，不含 Cookie / 学号 / 姓名等任何凭据）。
 *
 * - 引擎读取后仍会发一次真实请求验证：成功才继续快路径；失败（非鉴权原因）会移除条目并回退
 *   到 HTML 预热 + 候选探测，鉴权失败/退出登录会整体清掉，绝不会把陈旧端点当成功结果。
 * - 默认不启用：`GdouNativeSyncEngine(warmEndpointStore = null)` 时行为与本轮前完全一致（仅进程内缓存）。
 * - 接入：在构造引擎处传入 `SharedPreferencesSyncWarmEndpointStore(context)` 即可。
 */
interface SyncWarmEndpointStore {
    fun gradeEndpoint(channel: SyncChannel): String?
    fun examEndpoint(channel: SyncChannel): String?
    fun saveGradeEndpoint(channel: SyncChannel, endpoint: String)
    fun saveExamEndpoint(channel: SyncChannel, endpoint: String)
    fun removeGradeEndpoint(channel: SyncChannel)
    fun removeExamEndpoint(channel: SyncChannel)

    /** [channel] 为 null 时清空全部通道（退出登录 / 清缓存）。 */
    fun clear(channel: SyncChannel? = null)
}

/**
 * 基于 SharedPreferences 的默认持久实现，供主程序一行接入：
 * `GdouNativeSyncEngine(warmEndpointStore = SharedPreferencesSyncWarmEndpointStore(applicationContext))`
 *
 * 存储极小（最多每通道 2 个端点字符串），读写异步 `apply()`，不会阻塞同步主流程。
 */
class SharedPreferencesSyncWarmEndpointStore(context: android.content.Context) : SyncWarmEndpointStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("haiyu_sync_warm_endpoints", android.content.Context.MODE_PRIVATE)

    private fun key(kind: String, channel: SyncChannel): String = "${kind}_${channel.id}"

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

    override fun clear(channel: SyncChannel?) {
        val editor = prefs.edit()
        if (channel == null) {
            editor.clear()
        } else {
            editor.remove(key("grade", channel)).remove(key("exam", channel))
        }
        editor.apply()
    }
}
