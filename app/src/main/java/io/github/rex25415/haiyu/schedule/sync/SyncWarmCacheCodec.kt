package io.github.rex25415.haiyu.schedule.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate

/**
 * 跨进程“暖缓存”持久化条目（仅用于减少冷启动重复请求；任何读取都必须重新校验 TTL/结构/上下文绑定）。
 *
 * 安全约束：这些对象只包含学年学期选项的 value/text/默认下标 + 时间戳、校历的开学日期/总周数、
 * 空教室查询的校区/学年学期/校区 id 上下文；**绝不包含**账号、姓名、Cookie、端点 URL 或查询串。
 */
data class PersistedTermOptions(
    val savedAtMs: Long,
    val payload: TermOptionsPayload
)

data class PersistedSemesterInfo(
    val savedAtMs: Long,
    val xnm: String,
    val xqm: String,
    val startDate: String,
    val totalWeeks: Int
)

data class PersistedEmptyRoomContext(
    val savedAtMs: Long,
    val campusKeyword: String,
    val fallbackYear: String,
    val fallbackSemester: String,
    val xnm: String,
    val xqm: String,
    val xqhId: String
)

/**
 * [PersistedTermOptions] / [PersistedSemesterInfo] / [PersistedEmptyRoomContext] 的 JSON 编解码与结构校验。
 *
 * - 显式版本号：版本不符一律当作损坏返回 null（调用方回退网络），不会误读旧格式；
 * - 空/越界/类型不符/超长/非法日期一律返回 null；
 * - fallback heuristics 的 [TermOptionsPayload] 永不编码（也不接受解码）；
 * - 纯函数、无 Android 依赖，可直接 JVM 单测。
 */
internal object SyncWarmCacheCodec {
    private const val TERM_OPTIONS_VERSION = 1
    private const val SEMESTER_INFO_VERSION = 1
    private const val EMPTY_ROOM_CONTEXT_VERSION = 1

    private const val MAX_OPTION_ITEMS = 40
    private const val MAX_OPTION_VALUE_LEN = 40
    private const val MAX_OPTION_TEXT_LEN = 120
    private const val MAX_TERM_CODE_LEN = 16
    private const val MAX_EMPTY_CTX_STRING_LEN = 80
    private const val MAX_TOTAL_WEEKS = 60

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val isoDateRe = Regex("""^\d{4}-\d{2}-\d{2}$""")

    // ---------------- term options ----------------

    fun isValidTermOptionsPayload(payload: TermOptionsPayload): Boolean {
        if (payload.isFallback) return false
        if (payload.yearOptions.isEmpty() || payload.semesterOptions.isEmpty()) return false
        if (payload.yearOptions.size > MAX_OPTION_ITEMS || payload.semesterOptions.size > MAX_OPTION_ITEMS) return false
        if (payload.defaultYearIndex !in payload.yearOptions.indices) return false
        if (payload.defaultSemesterIndex !in payload.semesterOptions.indices) return false
        return (payload.yearOptions + payload.semesterOptions).all { opt ->
            opt.value.isNotBlank() && opt.value.length <= MAX_OPTION_VALUE_LEN &&
                opt.text.length <= MAX_OPTION_TEXT_LEN
        }
    }

    fun isValidTermOptions(snapshot: PersistedTermOptions): Boolean =
        snapshot.savedAtMs > 0L && isValidTermOptionsPayload(snapshot.payload)

    fun encodeTermOptions(snapshot: PersistedTermOptions): String? {
        if (!isValidTermOptions(snapshot)) return null
        return try {
            buildJsonObject {
                put("v", TERM_OPTIONS_VERSION)
                put("savedAt", snapshot.savedAtMs)
                put("year", encodeOptions(snapshot.payload.yearOptions))
                put("sem", encodeOptions(snapshot.payload.semesterOptions))
                put("dy", snapshot.payload.defaultYearIndex)
                put("ds", snapshot.payload.defaultSemesterIndex)
            }.toString()
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeTermOptions(raw: String?): PersistedTermOptions? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = json.parseToJsonElement(raw) as? JsonObject ?: return null
            if (o.intField("v") != TERM_OPTIONS_VERSION) return null
            val savedAt = o.longField("savedAt") ?: return null
            val year = decodeOptions(o["year"]) ?: return null
            val sem = decodeOptions(o["sem"]) ?: return null
            val dy = o.intField("dy") ?: return null
            val ds = o.intField("ds") ?: return null
            val payload = TermOptionsPayload(
                yearOptions = year,
                semesterOptions = sem,
                defaultYearIndex = dy,
                defaultSemesterIndex = ds,
                isFallback = false
            )
            val snapshot = PersistedTermOptions(savedAt, payload)
            if (!isValidTermOptions(snapshot)) return null
            snapshot
        } catch (_: Throwable) {
            null
        }
    }

    private fun encodeOptions(options: List<TermOption>): JsonArray = buildJsonArray {
        options.forEach { opt ->
            add(buildJsonArray {
                add(JsonPrimitive(opt.value))
                add(JsonPrimitive(opt.text))
            })
        }
    }

    private fun decodeOptions(element: JsonElement?): List<TermOption>? {
        val arr = element as? JsonArray ?: return null
        if (arr.isEmpty() || arr.size > MAX_OPTION_ITEMS) return null
        val out = ArrayList<TermOption>(arr.size)
        for (item in arr) {
            val pair = item as? JsonArray ?: return null
            if (pair.size != 2) return null
            val value = (pair[0] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val text = (pair[1] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            out.add(TermOption(value, text))
        }
        return out
    }

    // ---------------- semester calendar info ----------------

    fun isSafeTermCode(raw: String): Boolean {
        val s = raw.trim()
        return s.isNotEmpty() && s.length <= MAX_TERM_CODE_LEN && s.all {
            it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '-' || it == '_'
        }
    }

    fun isValidSemesterInfo(info: PersistedSemesterInfo): Boolean {
        if (info.savedAtMs <= 0L) return false
        if (!isSafeTermCode(info.xnm) || !isSafeTermCode(info.xqm)) return false
        if (info.totalWeeks !in 1..MAX_TOTAL_WEEKS) return false
        if (info.startDate.length != 10 || !isoDateRe.matches(info.startDate)) return false
        return try {
            LocalDate.parse(info.startDate)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun encodeSemesterInfo(info: PersistedSemesterInfo): String? {
        if (!isValidSemesterInfo(info)) return null
        return try {
            buildJsonObject {
                put("v", SEMESTER_INFO_VERSION)
                put("savedAt", info.savedAtMs)
                put("xnm", info.xnm)
                put("xqm", info.xqm)
                put("startDate", info.startDate)
                put("totalWeeks", info.totalWeeks)
            }.toString()
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeSemesterInfo(raw: String?): PersistedSemesterInfo? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = json.parseToJsonElement(raw) as? JsonObject ?: return null
            if (o.intField("v") != SEMESTER_INFO_VERSION) return null
            val savedAt = o.longField("savedAt") ?: return null
            val xnm = o.stringField("xnm") ?: return null
            val xqm = o.stringField("xqm") ?: return null
            val startDate = o.stringField("startDate") ?: return null
            val totalWeeks = o.intField("totalWeeks") ?: return null
            val info = PersistedSemesterInfo(savedAt, xnm, xqm, startDate, totalWeeks)
            if (!isValidSemesterInfo(info)) return null
            info
        } catch (_: Throwable) {
            null
        }
    }

    // ---------------- empty classroom query context ----------------

    fun isValidEmptyRoomContext(snapshot: PersistedEmptyRoomContext): Boolean {
        if (snapshot.savedAtMs <= 0L) return false
        val bounded = listOf(
            snapshot.campusKeyword,
            snapshot.fallbackYear,
            snapshot.fallbackSemester,
            snapshot.xnm,
            snapshot.xqm,
            snapshot.xqhId
        ).all { it.length <= MAX_EMPTY_CTX_STRING_LEN && it.none { ch -> ch.isISOControl() } }
        if (!bounded) return false
        if (snapshot.xnm.isBlank() || snapshot.xqm.isBlank()) return false
        return true
    }

    fun encodeEmptyRoomContext(snapshot: PersistedEmptyRoomContext): String? {
        if (!isValidEmptyRoomContext(snapshot)) return null
        return try {
            buildJsonObject {
                put("v", EMPTY_ROOM_CONTEXT_VERSION)
                put("savedAt", snapshot.savedAtMs)
                put("campus", snapshot.campusKeyword)
                put("fallbackYear", snapshot.fallbackYear)
                put("fallbackSemester", snapshot.fallbackSemester)
                put("xnm", snapshot.xnm)
                put("xqm", snapshot.xqm)
                put("xqhId", snapshot.xqhId)
            }.toString()
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeEmptyRoomContext(raw: String?): PersistedEmptyRoomContext? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = json.parseToJsonElement(raw) as? JsonObject ?: return null
            if (o.intField("v") != EMPTY_ROOM_CONTEXT_VERSION) return null
            val savedAt = o.longField("savedAt") ?: return null
            val snapshot = PersistedEmptyRoomContext(
                savedAtMs = savedAt,
                campusKeyword = o.stringField("campus") ?: return null,
                fallbackYear = o.stringField("fallbackYear") ?: return null,
                fallbackSemester = o.stringField("fallbackSemester") ?: return null,
                xnm = o.stringField("xnm") ?: return null,
                xqm = o.stringField("xqm") ?: return null,
                xqhId = o.stringField("xqhId") ?: return null
            )
            if (!isValidEmptyRoomContext(snapshot)) return null
            snapshot
        } catch (_: Throwable) {
            null
        }
    }

    // ---------------- JSON primitive helpers (strict types) ----------------

    private fun JsonObject.intField(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toIntOrNull()

    private fun JsonObject.longField(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toLongOrNull()

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
