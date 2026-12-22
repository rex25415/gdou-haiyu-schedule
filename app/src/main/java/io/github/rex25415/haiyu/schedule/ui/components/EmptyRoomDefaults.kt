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
