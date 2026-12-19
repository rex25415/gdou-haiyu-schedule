package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.LevelExamItem

/**
 * 删除课程后的新状态计划（纯数据，无 Android 依赖）。
 * [courses] / [moves] 是应提交的新状态；[restoredSourceWeek] 仅在“删除单周调课/调休副本”把被扣掉的源周次
 * 归还给基线源课程时非空。
 */
internal data class CourseDeletePlan(
    val courses: List<CourseItem>,
    val moves: List<CourseWeekMove>,
    val restoredSourceWeek: Int? = null
)

/**
 * 计算 `deleteCourse(courseId)` 的状态变换（F7）。调用方在 `stateLock` 内重读当前快照后调用并 persist。
 *
 * 1. 目标不存在：原样返回（AppRepository 仍 persist 当前快照，保持既有行为）。
 * 2. 目标是带 `rescheduleMoveId` 的副本：
 *    - 对应 move 存在：删除该 move 与副本（含同一 move 的其它副本）；若该 move 属于当前学期作用域，
 *      把 `sourceWeek` 归还给匹配的基线源课程（非 manual、[matchesSource] 匹配；weeks 排序去重；已存在不重复）。
 *      这样删除“单周调课”副本 = 撤销这次调课，原周次回到原时间，而不是整周消失到下次同步。
 *    - move 不存在（悬空 moveId，如旧分享码/旧备份）：只删副本自身，不动其它课程与 move。
 * 3. 目标是教务基线课（非 manual）：删除它，并清掉当前学期中匹配该源的 moves（其它学期的 move 不动）
 *    以及由这些被删 move 生成的孤儿副本（保持既有语义）。
 * 4. 其它手工课：只删自身，不动 moves。
 */
internal fun planDeleteCourse(
    courses: List<CourseItem>,
    moves: List<CourseWeekMove>,
    courseId: String,
    scope: CourseTermScope
): CourseDeletePlan {
    val target = courses.firstOrNull { it.id == courseId }
        ?: return CourseDeletePlan(courses, moves)

    if (target.rescheduleMoveId.isNotBlank()) {
        val linkedMove = moves.firstOrNull { it.id == target.rescheduleMoveId }
        if (linkedMove == null) {
            // 悬空 moveId：只删副本自身，避免误删其它课程或 move。
            return CourseDeletePlan(courses.filterNot { it.id == courseId }, moves)
        }
        val remainingMoves = moves.filterNot { it.id == linkedMove.id }
        val remainingCourses = courses.filterNot { c ->
            c.id == courseId || c.rescheduleMoveId == linkedMove.id
        }
        var restoredCourses = remainingCourses
        var restoredWeek: Int? = null
        if (linkedMove.belongsToTerm(scope)) {
            val sourceIdx = remainingCourses.indexOfFirst { c ->
                !c.isManual && linkedMove.matchesSource(c)
            }
            if (sourceIdx >= 0) {
                val source = remainingCourses[sourceIdx]
                if (linkedMove.sourceWeek !in source.weeks) {
                    val restoredWeeks = (source.weeks + linkedMove.sourceWeek).distinct().sorted()
                    restoredCourses = remainingCourses.mapIndexed { idx, c ->
                        if (idx == sourceIdx) c.copy(weeks = restoredWeeks) else c
                    }
                    restoredWeek = linkedMove.sourceWeek
                }
            }
        }
        return CourseDeletePlan(restoredCourses, remainingMoves, restoredSourceWeek = restoredWeek)
    }

    if (!target.isManual) {
        val removedMoves = moves.filter { it.matchesSource(target) && it.belongsToTerm(scope) }
        val removedMoveIds = removedMoves.map { it.id }.toSet()
        val remainingMoves = moves.filterNot { it.id in removedMoveIds }
        val remainingCourses = courses.filterNot { c ->
            c.id == courseId || (c.rescheduleMoveId.isNotBlank() && c.rescheduleMoveId in removedMoveIds)
        }
        return CourseDeletePlan(remainingCourses, remainingMoves)
    }

    return CourseDeletePlan(courses.filterNot { it.id == courseId }, moves)
}

/**
 * O1：决定 `replaceSyncedGrades` 提交的等级考列表。
 * - [authoritative] = true：本次同步已确认等级考拉取完成，直接采用 [incoming]（空列表表示确实没有等级考 → 清空）；
 * - [authoritative] = false：保持旧行为，仅当 [incoming] 非空时覆盖；空列表视为“本次未拉取/未知”，保留 [current]。
 *
 * 之所以默认不直接采用空列表：原生同步里等级考查询失败会静默返回空列表，网页 DOM 抓取也可能只抓到成绩表而没加载等级考表，
 * 这些“空”并不代表教务侧没有等级考；只有上层确认“已拉取成功”的调用才应传 authoritative = true。
 */
internal fun resolveSyncedLevelExams(
    current: List<LevelExamItem>,
    incoming: List<LevelExamItem>,
    authoritative: Boolean
): List<LevelExamItem> = if (authoritative || incoming.isNotEmpty()) incoming else current
