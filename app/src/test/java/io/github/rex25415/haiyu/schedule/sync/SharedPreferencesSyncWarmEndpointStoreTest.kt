package io.github.rex25415.haiyu.schedule.sync

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 生产用 [SharedPreferencesSyncWarmEndpointStore] 的 JVM 单测：用内存 SharedPreferences 替身验证
 * 键空间隔离、分通道清理、损坏/版本不符值忽略并删除，不依赖 Android 运行时。
 */
class SharedPreferencesSyncWarmEndpointStoreTest {

    private class InMemorySharedPreferences : SharedPreferences {
        val data = LinkedHashMap<String, Any?>()

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor {
                pending[key] = values
                return this
            }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun remove(key: String): SharedPreferences.Editor {
                removals.add(key)
                pending.remove(key)
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                pending.clear()
                removals.clear()
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { data[it.key] = it.value }
            }
        }

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String, defValue: String?): String? = (data[key] as? String) ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    private fun optionsSnapshot(savedAt: Long = 1_700_000_000_000L) = PersistedTermOptions(
        savedAtMs = savedAt,
        payload = TermOptionsPayload(
            yearOptions = listOf(TermOption("2025", "2025-2026"), TermOption("2026", "2026-2027")),
            semesterOptions = listOf(TermOption("3", "第一学期"), TermOption("12", "第二学期")),
            defaultYearIndex = 1,
            defaultSemesterIndex = 0,
            isFallback = false
        )
    )

    private fun semesterSnapshot() = PersistedSemesterInfo(
        savedAtMs = 1_700_000_000_000L,
        xnm = "2026",
        xqm = "3",
        startDate = "2026-08-31",
        totalWeeks = 20
    )

    private fun ctxSnapshot() = PersistedEmptyRoomContext(
        savedAtMs = 1_700_000_000_000L,
        campusKeyword = "湖光",
        fallbackYear = "2026",
        fallbackSemester = "3",
        xnm = "2026",
        xqm = "3",
        xqhId = "1"
    )

    @Test
    fun roundTripsAcrossStoreInstancesAndClearsPerChannelWithoutTouchingOtherChannels() {
        val prefs = InMemorySharedPreferences()
        val store = SharedPreferencesSyncWarmEndpointStore(prefs)
        val reopenedStore = SharedPreferencesSyncWarmEndpointStore(prefs)

        val options = optionsSnapshot()
        val semester = semesterSnapshot()
        val ctx = ctxSnapshot()
        store.saveTermOptions(SyncChannel.ON_CAMPUS, options)
        store.saveSemesterInfo(SyncChannel.ON_CAMPUS, semester)
        store.saveEmptyRoomContext(SyncChannel.ON_CAMPUS, ctx)

        // 模拟进程重启：新 store 实例读同一 SharedPreferences
        assertEquals(options, reopenedStore.loadTermOptions(SyncChannel.ON_CAMPUS))
        assertNull("options must be isolated per channel", reopenedStore.loadTermOptions(SyncChannel.WEBVPN))
        assertEquals(semester, reopenedStore.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026", "3"))
        assertNull("semester info must be bound to xnm/xqm", reopenedStore.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026", "12"))
        assertNull("semester info must be isolated per channel", reopenedStore.loadSemesterInfo(SyncChannel.WEBVPN, "2026", "3"))
        assertEquals(ctx, reopenedStore.loadEmptyRoomContext(SyncChannel.ON_CAMPUS))
        assertNull("empty-room context must be isolated per channel", reopenedStore.loadEmptyRoomContext(SyncChannel.WEBVPN))
        assertTrue(prefs.data.containsKey("term_options_campus"))
        assertTrue(prefs.data.containsKey("semester_campus_2026_3"))
        assertTrue(prefs.data.containsKey("empty_room_ctx_campus"))
        val allRaw = prefs.data.values.joinToString("|") { it.toString() }
        assertFalse("warm store must never contain URLs", allRaw.contains("http", ignoreCase = true))
        assertFalse(allRaw.contains("cookie", ignoreCase = true))
        assertFalse(allRaw.contains("JSESSIONID", ignoreCase = true))
        assertFalse(allRaw.contains("gnmkdm", ignoreCase = true))

        // 只清空教室上下文：options / 校历持久条目必须保留
        store.clearEmptyRoomContext(SyncChannel.ON_CAMPUS)
        assertNull(reopenedStore.loadEmptyRoomContext(SyncChannel.ON_CAMPUS))
        assertEquals(options, reopenedStore.loadTermOptions(SyncChannel.ON_CAMPUS))
        assertEquals(semester, reopenedStore.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026", "3"))

        // 另一通道的数据不受 ON_CAMPUS 清理影响
        val webvpnOptions = optionsSnapshot(savedAt = 1_700_000_000_001L)
        store.saveTermOptions(SyncChannel.WEBVPN, webvpnOptions)
        store.saveSemesterInfo(SyncChannel.WEBVPN, semester)
        store.saveEmptyRoomContext(SyncChannel.WEBVPN, ctx)
        store.clear(SyncChannel.ON_CAMPUS)
        assertNull(reopenedStore.loadTermOptions(SyncChannel.ON_CAMPUS))
        assertNull(reopenedStore.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026", "3"))
        assertNull(reopenedStore.loadEmptyRoomContext(SyncChannel.ON_CAMPUS))
        assertEquals(webvpnOptions, reopenedStore.loadTermOptions(SyncChannel.WEBVPN))
        assertEquals(semester, reopenedStore.loadSemesterInfo(SyncChannel.WEBVPN, "2026", "3"))
        assertEquals(ctx, reopenedStore.loadEmptyRoomContext(SyncChannel.WEBVPN))
        assertTrue(
            "channel clear must not wipe other channel's semester keys",
            prefs.data.keys.any { it.startsWith("semester_webvpn_") }
        )

        // 全量清空（退出登录/清缓存）：所有通道与所有暖缓存键一起失效
        store.clear(null)
        assertTrue("clear(null) must wipe every warm key", prefs.data.isEmpty())
    }

    @Test
    fun corruptOrVersionMismatchedPersistedValuesAreIgnoredAndRemoved() {
        val prefs = InMemorySharedPreferences()
        val store = SharedPreferencesSyncWarmEndpointStore(prefs)

        prefs.data["term_options_campus"] = "{broken-json"
        assertNull("corrupt options JSON must be ignored", store.loadTermOptions(SyncChannel.ON_CAMPUS))
        assertFalse("corrupt options JSON should be removed", prefs.data.containsKey("term_options_campus"))

        prefs.data["term_options_campus"] = SyncWarmCacheCodec.encodeTermOptions(optionsSnapshot())!!
            .replace("\"v\":1", "\"v\":99")
        assertNull("version-mismatched options must be ignored", store.loadTermOptions(SyncChannel.ON_CAMPUS))
        assertFalse("version-mismatched options should be removed", prefs.data.containsKey("term_options_campus"))

        prefs.data["semester_campus_2026_3"] = "not-json"
        assertNull("corrupt semester JSON must be ignored", store.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026", "3"))
        assertFalse(prefs.data.containsKey("semester_campus_2026_3"))

        val semesterRaw = SyncWarmCacheCodec.encodeSemesterInfo(semesterSnapshot())!!
        prefs.data["semester_campus_2026_3"] = semesterRaw.replace("\"xnm\":\"2026\"", "\"xnm\":\"2027\"")
        assertNull("semester key/value binding mismatch must be ignored", store.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026", "3"))
        assertFalse("binding-mismatched semester entry should be removed", prefs.data.containsKey("semester_campus_2026_3"))

        prefs.data["empty_room_ctx_campus"] = "[]"
        assertNull("corrupt empty-room context must be ignored", store.loadEmptyRoomContext(SyncChannel.ON_CAMPUS))
        assertFalse(prefs.data.containsKey("empty_room_ctx_campus"))

        // 错误基础类型不得抛异常：忽略并回退网络
        prefs.data["term_options_campus"] = 42
        prefs.data["empty_room_ctx_campus"] = listOf("x")
        assertNull(store.loadTermOptions(SyncChannel.ON_CAMPUS))
        assertNull(store.loadEmptyRoomContext(SyncChannel.ON_CAMPUS))

        // 非法 term code 不落盘、不命中（避免怪异 SharedPreferences key）
        store.saveSemesterInfo(SyncChannel.ON_CAMPUS, semesterSnapshot().copy(xnm = "2026/3"))
        assertTrue(prefs.data.keys.none { it.startsWith("semester_campus_2026/3") })
        assertNull(store.loadSemesterInfo(SyncChannel.ON_CAMPUS, "2026/3", "3"))
    }
}
