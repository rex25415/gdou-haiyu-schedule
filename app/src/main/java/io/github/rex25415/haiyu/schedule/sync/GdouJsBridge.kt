package io.github.rex25415.haiyu.schedule.sync

import android.webkit.JavascriptInterface
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Serializable
data class TermOption(
    val value: String,
    val text: String
)

@Serializable
data class TermOptionsPayload(
    val yearOptions: List<TermOption> = emptyList(),
    val semesterOptions: List<TermOption> = emptyList(),
    val defaultYearIndex: Int = 0,
    val defaultSemesterIndex: Int = 0,
    val isFallback: Boolean = false
)

@Serializable
private data class SyncedGradeDto(
    val academicYear: String = "",
    val semester: String = "",
    val courseName: String = "",
    val score: String = "",
    val gradePoint: Double = 0.0,
    val credit: Double = 0.0,
    val courseType: String = "",
    val examNature: String = "正常考试",
    val teacher: String = "",
    val breakdown: String = ""
)

@Serializable
private data class SyncedLevelExamDto(
    val examName: String = "",
    val score: String = "",
    val examDate: String = "",
    val detail: String = ""
)

@Serializable
private data class SyncedGradesPayload(
    val grades: List<SyncedGradeDto> = emptyList(),
    val levelExams: List<SyncedLevelExamDto> = emptyList()
)

@Serializable
private data class SyncedExamDto(
    val academicYear: String = "",
    val semester: String = "",
    val courseName: String = "",
    val examTimeRaw: String = "",
    val location: String = "",
    val seatNumber: String = "",
    val examType: String = "期末考试",
    val campus: String = ""
)

@Serializable
private data class SyncedExamsPayload(
    val exams: List<SyncedExamDto> = emptyList()
)

/**
 * 原生桥只保留 FULL_BROWSER 下“从当前教务网页表格兜底提取成绩/考试”仍在使用的回调。
 * 旧 WebView 全量同步脚本已删除，其对应的 onCoursesSynced / onTermOptionsLoaded /
 * onEmptyClassroomsLoaded / onClassroomDayScheduleLoaded / onQuickRefreshNeedsLogin 等端点不再存在。
 */
interface GdouSyncCallback {
    fun onGradesSynced(grades: List<GradeItem>, levelExams: List<LevelExamItem> = emptyList())
    fun onExamsSynced(exams: List<ExamItem>)
    fun onComplete(summary: String)
    fun onError(errorMessage: String)
}

/**
 * 绑定到单个 FULL_BROWSER 页面生命周期的原生桥。
 *
 * 安全设计（B8）：
 * - `addJavascriptInterface` 会把桥注入页面内的所有 frame，而 `WebViewClient` 只能感知主框架 URL，
 *   因此仅凭主框架 URL 白名单无法阻止校方页面内嵌的跨域 iframe 调用桥覆盖本地成绩/考试；
 * - 因此桥的所有方法都要求第一个参数携带“当前页面 token”：token 由 [SecureRandom] 生成，
 *   在主框架每次开始新页面导航时轮换，并且只由 Kotlin 在主框架 `evaluateJavascript` 注入的
 *   表格提取脚本中作为实参携带（不写入 window / DOM / URL），跨域 iframe 既读不到也无法猜中；
 * - 同时仍校验主框架 URL 必须是可信的 HTTPS gdou.edu.cn 域名或其子域名（[isTrustedGdouOrigin]）；
 * - [revoke] 在 WebView 销毁时永久吊销 token，之后任何在途或延迟调用都会被静默丢弃。
 */
class GdouJsBridge(
    private val callback: GdouSyncCallback,
    private val currentUrlProvider: () -> String? = { null },
    private val tokenGenerator: () -> String = ::generatePageToken
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val pageToken = AtomicReference<String?>(null)
    private val revoked = AtomicBoolean(false)

    init {
        rotatePageToken()
    }

    /**
     * 主框架开始新的页面导航时调用：旧页面持有的 token 立即失效，并生成新 token。
     * 桥已吊销或生成失败时返回 null（此时任何调用都会被拒绝）。
     */
    fun rotatePageToken(): String? {
        if (revoked.get()) return null
        val next = try {
            tokenGenerator()
        } catch (_: Throwable) {
            null
        }
        if (next.isNullOrBlank()) {
            pageToken.set(null)
            return null
        }
        pageToken.set(next)
        return next
    }

    /** 当前主框架表格提取脚本应携带的 token；桥已吊销时返回 null。 */
    fun currentPageToken(): String? = if (revoked.get()) null else pageToken.get()

    /** WebView 销毁时调用：永久吊销本桥，之后所有调用都会被拒绝。 */
    fun revoke() {
        revoked.set(true)
        pageToken.set(null)
    }

    private fun isAllowedCaller(token: String?): Boolean {
        if (revoked.get()) return false
        if (!isValidPageToken(expected = pageToken.get(), provided = token)) return false
        return isTrustedGdouOrigin(currentUrlProvider())
    }

    @JavascriptInterface
    fun onGradesSynced(token: String?, payloadJson: String?) {
        if (!isAllowedCaller(token)) return
        try {
            val payload = json.decodeFromString(SyncedGradesPayload.serializer(), payloadJson.orEmpty())
            val mapped = payload.grades.map { dto ->
                GradeItem(
                    academicYear = dto.academicYear,
                    semester = dto.semester,
                    courseName = dto.courseName,
                    score = dto.score,
                    gradePoint = dto.gradePoint,
                    credit = dto.credit,
                    courseType = dto.courseType,
                    examNature = dto.examNature,
                    teacher = dto.teacher,
                    breakdown = dto.breakdown,
                    isSimulated = false
                )
            }
            val mappedLevels = payload.levelExams.mapNotNull { dto ->
                if (dto.examName.isBlank()) null
                else LevelExamItem(
                    examName = dto.examName,
                    score = dto.score,
                    examDate = dto.examDate,
                    detail = dto.detail
                )
            }
            callback.onGradesSynced(mapped, mappedLevels)
        } catch (e: Exception) {
            callback.onError("解析成绩数据失败：${e.message}")
        }
    }

    @JavascriptInterface
    fun onExamsSynced(token: String?, payloadJson: String?) {
        if (!isAllowedCaller(token)) return
        try {
            val payload = json.decodeFromString(SyncedExamsPayload.serializer(), payloadJson.orEmpty())
            val mapped = payload.exams.map { dto ->
                ExamItem(
                    academicYear = dto.academicYear,
                    semester = dto.semester,
                    courseName = dto.courseName,
                    examTimeRaw = dto.examTimeRaw,
                    location = dto.location,
                    seatNumber = dto.seatNumber,
                    examType = dto.examType,
                    campus = dto.campus,
                    isManual = false
                )
            }
            callback.onExamsSynced(mapped)
        } catch (e: Exception) {
            callback.onError("解析考试数据失败：${e.message}")
        }
    }

    @JavascriptInterface
    fun onSyncComplete(token: String?, summary: String?) {
        if (!isAllowedCaller(token)) return
        callback.onComplete(summary.orEmpty())
    }

    @JavascriptInterface
    fun onSyncError(token: String?, errorMessage: String?) {
        if (!isAllowedCaller(token)) return
        callback.onError(errorMessage.orEmpty())
    }

    companion object {
        private val SECURE_RANDOM = SecureRandom()

        /** 生成 256-bit CSPRNG 页面 token（64 位小写十六进制）。 */
        fun generatePageToken(): String {
            val bytes = ByteArray(32)
            SECURE_RANDOM.nextBytes(bytes)
            return bytes.joinToString("") { byte ->
                (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
            }
        }

        /**
         * 常量时间比较页面 token：空值一律拒绝，避免旧页面/跨域 iframe 用空参数或前缀绕过。
         * 参数顺序为 expected（桥内保存）与 provided（JS 传入）。
         */
        fun isValidPageToken(expected: String?, provided: String?): Boolean {
            if (expected.isNullOrEmpty() || provided.isNullOrEmpty()) return false
            return MessageDigest.isEqual(
                expected.toByteArray(Charsets.UTF_8),
                provided.toByteArray(Charsets.UTF_8)
            )
        }

        /**
         * 严格域名白名单校验：仅允许通过 HTTPS 访问的 gdou.edu.cn 官方域名调用原生桥接，
         * 杜绝伪造域名（如 gdou.edu.cn.evil.com）或非 HTTPS 页面触发任何回调。
         */
        fun isTrustedGdouOrigin(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            return try {
                val uri = URI(url.trim())
                val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
                val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
                scheme == "https" && (host == "gdou.edu.cn" || host.endsWith(".gdou.edu.cn"))
            } catch (_: Exception) {
                false
            }
        }

        /**
         * 广海校内直连（jw.gdou.edu.cn/sso/jziotlogin）会 302 跳转到 http://authserver.gdou.edu.cn/...，
         * 自动将其无感升级为 https://，既保证校内直连畅通，又杜绝校园网明文传密码风险！
         */
        fun upgradeGdouHttpToHttps(url: String?): String? {
            if (url.isNullOrBlank()) return null
            val trimmed = url.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true)) return null
            val upgraded = "https://" + trimmed.substring(7)
            return if (isTrustedGdouOrigin(upgraded)) upgraded else null
        }
    }
}
