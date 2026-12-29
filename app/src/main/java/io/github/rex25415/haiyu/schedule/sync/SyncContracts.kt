package io.github.rex25415.haiyu.schedule.sync

import io.github.rex25415.haiyu.schedule.model.ClassroomSlotStatus
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem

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
        // 校园网直连直接走正方标准 CAS 入口（/sso/jziotlogin），一步直达统一身份认证（支持短信验证码并签发 CASTGC），
        // 避免落到旧版正方本地表单（无短信登录且不签发 CASTGC）。
        ON_CAMPUS -> GdouSyncScript.URL_JW_SSO_SERVICE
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
    val levelExams: List<LevelExamItem>,
    /**
     * O1：true 表示本次等级考已确认拉取完成（完整结果）。空列表时代表教务侧确实没有等级考，
     * 上层可清空本地旧等级考；false 时空列表只表示“未取到/失败/无法确认”，必须保留旧值。
     * 默认 false 保持既有构造与网页 DOM 抓取路径的保守语义。
     */
    val levelExamsAuthoritative: Boolean = false,
    /**
     * true 表示教务侧未部署或未向当前角色开放独立等级考查询接口（全部默认端点返回 404/910 且菜单无此入口）：
     * 仍保持 [levelExamsAuthoritative]=false 以保留本地旧记录，但同步完成弹窗不再重复报“等级考未获取”误警。
     */
    val levelExamsNotDeployed: Boolean = false
)

/**
 * 等级考一次查询的结果与确认标记（[syncLevelExamsGentle] 的返回类型）：
 * - [items] 非空：本次已拿到等级考数据；
 * - [items] 为空且 [authoritative]=true：默认端点均成功且带显式 totalResult，确认教务侧没有等级考；
 * - [items] 为空且 [authoritative]=false：默认端点失败/空壳回退 legacy 后仍为空，无法确认，不得清空旧值。
 */
data class LevelExamsFetchResult(
    val items: List<LevelExamItem>,
    val authoritative: Boolean,
    val notDeployed: Boolean = false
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
