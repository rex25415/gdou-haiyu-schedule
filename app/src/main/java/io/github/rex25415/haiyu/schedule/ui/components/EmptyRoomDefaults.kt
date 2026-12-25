package io.github.rex25415.haiyu.schedule.ui.components

import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import java.time.LocalDate

/**
 * 「查空教室」里会随时间 / 设置自动对齐的三个默认筛选维度：校区、周次、星期。
 *
 * 纯数据 + 纯函数，不读写系统时间、不持有状态，便于 JVM 单测覆盖跨天 / 跨周 / 换校区边界。
 */
internal data class EmptyRoomDefaultSelection(
    val campus: GdouCampus,
    val week: Int,
    val dayOfWeek: Int
)

/** 以指定日期为「今天」计算默认筛选：校区取设置、周次取当前教学周（夹逼 1..totalWeeks）、星期取当天。 */
internal fun emptyRoomDefaultsFor(
    campus: GdouCampus,
    semesterStartDate: String,
    totalWeeks: Int,
    today: LocalDate
): EmptyRoomDefaultSelection = EmptyRoomDefaultSelection(
    campus = campus,
    week = GdouTimeRules.calculateCurrentWeek(semesterStartDate, totalWeeks, today),
    dayOfWeek = today.dayOfWeek.value
)

/**
 * 默认值变化（跨天 / 跨周 / 设置里换校区 / 改学期起点）后对齐当前筛选：
 * 每个维度**只有当前值仍等于该维度的旧默认值**（说明用户没手动改过这一维）才跟随到新默认；
 * 用户手动选过的维度保持原值，不被覆盖。
 */
internal fun realignEmptyRoomDefaults(
    selected: EmptyRoomDefaultSelection,
    previousDefaults: EmptyRoomDefaultSelection,
    newDefaults: EmptyRoomDefaultSelection
): EmptyRoomDefaultSelection = EmptyRoomDefaultSelection(
    campus = if (selected.campus == previousDefaults.campus) newDefaults.campus else selected.campus,
    week = if (selected.week == previousDefaults.week) newDefaults.week else selected.week,
    dayOfWeek = if (selected.dayOfWeek == previousDefaults.dayOfWeek) newDefaults.dayOfWeek else selected.dayOfWeek
)

/**
 * P-01：从共同空课 / 课程详情一键预填并查询空教室的瞬态请求载荷。
 * [requestId] 单调递增，用于消费一次并防止重复自动查询。
 */
data class EmptyRoomLaunchRequest(
    val campus: GdouCampus,
    val weekNumber: Int,
    val dayOfWeek: Int,
    val startSection: Int,
    val endSection: Int,
    val buildingKeyword: String = "",
    val requestId: Int
)

/**
 * 将共同空课矩阵的 `(week, dayOfWeek, blockIndex)` 映射为空教室预填请求。
 * - `blockIndex in 0..4` → `(b*2+1)..(b*2+2)` 节（1-2 / 3-4 / 5-6 / 7-8 / 9-10）
 * - `dayOfWeek` 须在 `1..7`、`week` 须在 `1..totalWeeks`（且 `totalWeeks >= 1`）、`requestId > 0`
 * 非法输入返回 `null`。
 */
fun jointFreeSlotToEmptyRoomRequest(
    campus: GdouCampus,
    week: Int,
    dayOfWeek: Int,
    blockIndex: Int,
    totalWeeks: Int,
    requestId: Int,
    buildingKeyword: String = ""
): EmptyRoomLaunchRequest? {
    if (requestId <= 0 || totalWeeks < 1) return null
    if (week !in 1..totalWeeks) return null
    if (dayOfWeek !in 1..7) return null
    if (blockIndex !in 0..4) return null
    val startSection = blockIndex * 2 + 1
    val endSection = startSection + 1
    return EmptyRoomLaunchRequest(
        campus = campus,
        weekNumber = week,
        dayOfWeek = dayOfWeek,
        startSection = startSection,
        endSection = endSection,
        buildingKeyword = buildingKeyword.trim(),
        requestId = requestId
    )
}

/** 仅当存在新鲜且未消费的 [launchRequest] 时返回 true。 */
internal fun shouldApplyEmptyRoomLaunchRequest(
    launchRequest: EmptyRoomLaunchRequest?,
    lastAppliedRequestId: Int
): Boolean = launchRequest != null && launchRequest.requestId > 0 && launchRequest.requestId != lastAppliedRequestId

/** CB-03：区分「预填但保留待查」「预填并立即查询消费」「已预填后登录就绪触发查询并消费」。 */
internal enum class EmptyRoomLaunchAction {
    NONE,
    PREFILL_ONLY,
    PREFILL_AND_QUERY_CONSUME,
    QUERY_AND_CONSUME_ONLY
}

internal fun planEmptyRoomLaunchAction(
    launchRequest: EmptyRoomLaunchRequest?,
    lastAppliedRequestId: Int,
    lastConsumedRequestId: Int,
    isLoggedIntoJw: Boolean
): EmptyRoomLaunchAction {
    val req = launchRequest ?: return EmptyRoomLaunchAction.NONE
    if (req.requestId <= 0) return EmptyRoomLaunchAction.NONE
    val needsPrefill = req.requestId != lastAppliedRequestId
    val needsConsumeQuery = req.requestId != lastConsumedRequestId
    return when {
        !isLoggedIntoJw && needsPrefill -> EmptyRoomLaunchAction.PREFILL_ONLY
        !isLoggedIntoJw -> EmptyRoomLaunchAction.NONE
        needsPrefill && needsConsumeQuery -> EmptyRoomLaunchAction.PREFILL_AND_QUERY_CONSUME
        needsConsumeQuery -> EmptyRoomLaunchAction.QUERY_AND_CONSUME_ONLY
        else -> EmptyRoomLaunchAction.NONE
    }
}

/**
 * P-10：从课程详情一键跳转到「同教学楼空教室查询」。
 * 自动选取该课程当前或紧邻下一大节（晚课 9–12 节回落本课时段），并校验教学楼可识别且参数合法。
 */
fun courseDetailToEmptyRoomRequest(
    campus: GdouCampus,
    location: String,
    week: Int,
    dayOfWeek: Int,
    courseStartSection: Int,
    courseEndSection: Int,
    totalWeeks: Int,
    requestId: Int
): EmptyRoomLaunchRequest? {
    if (requestId <= 0 || totalWeeks < 1) return null
    if (week !in 1..totalWeeks || dayOfWeek !in 1..7) return null
    val building = GdouTimeRules.extractBuildingAndFloor(location, campus)?.first?.trim().orEmpty()
    if (building.isEmpty()) return null
    val safeStart = courseStartSection.coerceIn(1, 12)
    val safeEnd = courseEndSection.coerceIn(safeStart, 12)
    val targetStart = when {
        safeEnd <= 2 -> 3
        safeEnd <= 4 -> 5
        safeEnd <= 6 -> 7
        safeEnd <= 8 -> 9
        else -> safeStart
    }
    val targetEnd = (targetStart + 1).coerceAtMost(12)
    return EmptyRoomLaunchRequest(
        campus = campus,
        weekNumber = week,
        dayOfWeek = dayOfWeek,
        startSection = targetStart,
        endSection = targetEnd,
        buildingKeyword = building,
        requestId = requestId
    )
}
