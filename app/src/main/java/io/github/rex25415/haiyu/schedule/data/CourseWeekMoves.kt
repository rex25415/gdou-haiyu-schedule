package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

/**
 * 单周调课 / 调休的本地覆盖计算结果。
 * [syncedCourses] 是扣掉被移走周次后的教务基线；[generatedCourses] 是带 [CourseItem.rescheduleMoveId]
 * 的调整后单周副本（isManual=true）。
 * [activeMoves] 是本次同步实际匹配到源课程、被应用的记录；[inactiveMoves] 是仍属于当前学期但暂时匹配不到
 * 源课程的记录（例如教务临时返回缺页、课名微调），保留不删，待下次同步继续生效。
 */
internal data class CourseWeekMoveApplication(
    val syncedCourses: List<CourseItem>,
    val generatedCourses: List<CourseItem>,
    val activeMoves: List<CourseWeekMove>,
    val inactiveMoves: List<CourseWeekMove> = emptyList()
)

internal data class CourseTermScope(
    val yearCode: String = "",
    val semesterCode: String = "",
    val startDate: String = ""
)

internal fun AppSettings.termScope(): CourseTermScope = CourseTermScope(
    yearCode = lastSyncYearCode.trim(),
    semesterCode = lastSyncSemesterCode.trim(),
    startDate = semesterStartDate.trim()
)

internal fun CourseWeekMove.hasTermScope(): Boolean =
    scopeYearCode.isNotBlank() || scopeSemesterCode.isNotBlank() || scopeSemesterStartDate.isNotBlank()

    /**
     * 为覆盖记录补齐缺失的学期作用域字段（逐字段）。
     *
     * 分享码导入等场景可能只带日期锚点而没有学年/学期代码；旧实现见任一字段非空就完全不补，
     * 导致之后开学日修正（或同步返回不同 startDate）时记录被误判为“其他学期”而失效（IR-09）。
     * 已有字段始终保留，只补空白项。
     */
    internal fun CourseWeekMove.withTermScope(scope: CourseTermScope): CourseWeekMove {
        if (!hasTermScope()) return copy(
            scopeYearCode = scope.yearCode,
            scopeSemesterCode = scope.semesterCode,
            scopeSemesterStartDate = scope.startDate
        )
        return copy(
            scopeYearCode = scopeYearCode.ifBlank { scope.yearCode },
            scopeSemesterCode = scopeSemesterCode.ifBlank { scope.semesterCode },
            scopeSemesterStartDate = scopeSemesterStartDate.ifBlank { scope.startDate }
        )
    }

private fun normalizeSemesterAnchor(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        LocalDate.parse(trimmed).with(DayOfWeek.MONDAY).toString()
    } catch (_: Exception) {
        trimmed
    }
}

/**
 * 判断记录是否属于 [scope] 所描述的学期。
 * - 没有任何作用域字段的旧记录视为属于当前学期（迁移时会补齐作用域）；
 * - 两边都有学年/学期代码时按代码匹配，否则按学期起始周一日期匹配（分享码没有学期代码）。
 */
internal fun CourseWeekMove.belongsToTerm(scope: CourseTermScope): Boolean {
    if (!hasTermScope()) return true
    val moveHasCodes = scopeYearCode.isNotBlank() && scopeSemesterCode.isNotBlank()
    val scopeHasCodes = scope.yearCode.isNotBlank() && scope.semesterCode.isNotBlank()
    if (moveHasCodes && scopeHasCodes &&
        scopeYearCode.trim() == scope.yearCode.trim() &&
        scopeSemesterCode.trim() == scope.semesterCode.trim()
    ) {
        return true
    }
    val moveAnchor = normalizeSemesterAnchor(scopeSemesterStartDate)
    val targetAnchor = normalizeSemesterAnchor(scope.startDate)
    return moveAnchor.isNotEmpty() && moveAnchor == targetAnchor
}

/**
 * 把全部覆盖记录拆成「当前学期适用（旧数据顺手补上作用域）」与「其他学期保留」两组。
 * 其他学期的记录绝不参与本次应用，也不会被同步裁剪掉。
 */
internal fun partitionCourseWeekMovesForTerm(
    moves: List<CourseWeekMove>,
    scope: CourseTermScope
): Pair<List<CourseWeekMove>, List<CourseWeekMove>> {
    val applicable = ArrayList<CourseWeekMove>()
    val otherTerms = ArrayList<CourseWeekMove>()
    for (move in moves) {
        if (move.belongsToTerm(scope)) applicable.add(move.withTermScope(scope)) else otherTerms.add(move)
    }
    return applicable to otherTerms
}

internal fun CourseItem.courseWeekMoveKey(): String =
    "${name.trim()}|$dayOfWeek|$startSection|$endSection"

internal fun CourseWeekMove.matchKey(): String =
    "${sourceName.trim()}|$sourceDayOfWeek|$sourceStartSection|$sourceEndSection"

internal fun CourseWeekMove.matchesSource(course: CourseItem): Boolean =
    course.name.trim() == sourceName.trim() &&
        course.dayOfWeek == sourceDayOfWeek &&
        course.startSection == sourceStartSection &&
        course.endSection == sourceEndSection

internal fun CourseWeekMove.sourceWeekKey(): String =
    "$sourceName|$sourceDayOfWeek|$sourceStartSection|$sourceEndSection|$sourceWeek"

private fun dedupeMoves(moves: List<CourseWeekMove>): List<CourseWeekMove> =
    moves.reversed().distinctBy { it.sourceWeekKey() }.reversed()

internal fun appendMoveNote(existing: String, extra: String): String = when {
    extra.isBlank() -> existing
    existing.isBlank() -> extra
    else -> "$existing · $extra"
}

/**
 * 把持久化的本地周次覆盖应用到一份全新的教务课表上。
 * 纯函数、无 Android 依赖：单测可直接验证「调课后再次同步」不会复活原课程。
 */
internal fun applyCourseWeekMoves(
    syncedCourses: List<CourseItem>,
    moves: List<CourseWeekMove>
): CourseWeekMoveApplication {
    if (moves.isEmpty()) {
        return CourseWeekMoveApplication(syncedCourses, emptyList(), emptyList(), emptyList())
    }
    val dedupedMoves = dedupeMoves(moves)
    if (syncedCourses.isEmpty()) {
        return CourseWeekMoveApplication(syncedCourses, emptyList(), emptyList(), dedupedMoves)
    }
    // 极端情况下同一源周次若被写了多条记录，以最新一条为准，保证绝不会生成两份副本。
    // B-13：按 courseWeekMoveKey 建索引，将原本 O(M×C) 的嵌套扫描降为 O(C+M)。
    val coursesByKey = HashMap<String, MutableList<Pair<Int, CourseItem>>>(syncedCourses.size * 2)
    syncedCourses.forEachIndexed { idx, course ->
        coursesByKey.getOrPut(course.courseWeekMoveKey()) { ArrayList(2) }.add(idx to course)
    }

    val usableMoves = ArrayList<CourseWeekMove>(dedupedMoves.size)
    val unmatchedMoves = ArrayList<CourseWeekMove>()
    val removalsByIndex = HashMap<Int, MutableSet<Int>>()
    for (move in dedupedMoves) {
        val candidates = coursesByKey[move.matchKey()]
        var matchedAny = false
        if (candidates != null) {
            for ((idx, course) in candidates) {
                if (move.sourceWeek in course.weeks) {
                    matchedAny = true
                    removalsByIndex.getOrPut(idx) { mutableSetOf() }.add(move.sourceWeek)
                }
            }
        }
        if (matchedAny) usableMoves.add(move) else unmatchedMoves.add(move)
    }
    val usableIds = usableMoves.mapTo(HashSet(usableMoves.size)) { it.id }
    val inactiveMoves = unmatchedMoves.filterNot { it.id in usableIds }

    if (usableMoves.isEmpty()) {
        return CourseWeekMoveApplication(syncedCourses, emptyList(), emptyList(), inactiveMoves)
    }

    val remaining = syncedCourses.mapIndexedNotNull { idx, course ->
        val removed = removalsByIndex[idx]
        if (removed.isNullOrEmpty()) {
            course
        } else {
            val weeksLeft = course.weeks.filterNot { it in removed }
            if (weeksLeft.isEmpty()) null else course.copy(weeks = weeksLeft)
        }
    }

    val generated = usableMoves.mapNotNull { move ->
        val source = coursesByKey[move.matchKey()]?.firstOrNull()?.second ?: return@mapNotNull null
        val suffix = move.noteSuffix.trim()
        val mergedNote = when {
            suffix.isEmpty() -> source.note
            source.note.isBlank() -> suffix
            else -> "${source.note} · $suffix"
        }
        source.copy(
            id = UUID.randomUUID().toString(),
            // targetName/targetTeacher/targetNote 是副本自己的本地覆盖：保存过就优先使用
            name = move.targetName.trim().ifBlank { source.name },
            teacher = move.targetTeacher.trim().ifBlank { source.teacher },
            location = move.targetLocation.trim(),
            dayOfWeek = move.targetDayOfWeek,
            startSection = move.targetStartSection,
            endSection = move.targetEndSection,
            weeks = listOf(move.targetWeek),
            note = move.targetNote ?: mergedNote,
            customStartTime = null,
            customEndTime = null,
            isManual = true,
            rescheduleMoveId = move.id
        )
    }

    return CourseWeekMoveApplication(
        syncedCourses = remaining,
        generatedCourses = generated,
        activeMoves = usableMoves,
        inactiveMoves = inactiveMoves
    )
}

internal data class HolidayShiftPlan(
    val matchedCount: Int,
    val courses: List<CourseItem>,
    val moves: List<CourseWeekMove>
)

/**
 * 节假日调休的纯计算部分：把 sourceWeek/sourceDay 当天的课整体搬到 targetWeek/targetDay。
 *
 * 关键不变量：对于由单周调课/调休生成的副本（rescheduleMoveId 非空且对应 move 存在），
 * 移动模式必须改写它所属的 move 的目标，而不是删掉副本再新建一条没有 move 的手工课——
 * 否则旧 move 留在 settings 里，下次同步会把旧目标上的副本重新生成出来，造成同一周两份课。
 */
internal fun planHolidayShift(
    courses: List<CourseItem>,
    moves: List<CourseWeekMove>,
    sourceWeek: Int,
    sourceDay: Int,
    targetWeek: Int,
    targetDay: Int,
    moveInsteadOfCopy: Boolean,
    newMoveScope: CourseTermScope
): HolidayShiftPlan {
    if (sourceWeek == targetWeek && sourceDay == targetDay) {
        return HolidayShiftPlan(0, courses, moves)
    }
    val matched = courses.filter { it.dayOfWeek == sourceDay && sourceWeek in it.weeks }
    if (matched.isEmpty()) return HolidayShiftPlan(0, courses, moves)

    val holidayNote = "调休自第${sourceWeek}周${GdouTimeRules.dayOfWeekLabel(sourceDay)}"
    val updated = courses.toMutableList()
    val newMoves = mutableListOf<CourseWeekMove>()
    val retargetedMoves = HashMap<String, CourseWeekMove>()
    val moveIdBySourceId = HashMap<String, String>()
    val retargetedCopyIds = HashSet<String>()

    if (moveInsteadOfCopy) {
        for (src in matched) {
            val existingMoveId = src.rescheduleMoveId
            if (existingMoveId.isNotBlank()) {
                val linked = moves.firstOrNull { it.id == existingMoveId }
                if (linked != null) {
                    val overriddenNote = linked.targetNote
                    val movedNote = if (overriddenNote != null) {
                        appendMoveNote(overriddenNote, holidayNote)
                    } else {
                        appendMoveNote(src.note, holidayNote)
                    }
                    retargetedMoves[linked.id] = linked.copy(
                        targetWeek = targetWeek,
                        targetDayOfWeek = targetDay,
                        targetStartSection = src.startSection,
                        targetEndSection = src.endSection,
                        targetLocation = src.location,
                        noteSuffix = appendMoveNote(linked.noteSuffix, holidayNote),
                        targetNote = if (overriddenNote != null) movedNote else null
                    )
                    retargetedCopyIds.add(src.id)
                    val idx = updated.indexOfFirst { it.id == src.id }
                    if (idx >= 0) {
                        updated[idx] = src.copy(
                            dayOfWeek = targetDay,
                            weeks = listOf(targetWeek),
                            note = movedNote
                        )
                    }
                    continue
                }
                // 悬空引用（旧分享码/旧备份）：按普通手工副本处理，下面剥周后重建并清掉无效 moveId
            }
            if (src.isManual) continue
            val newId = UUID.randomUUID().toString()
            moveIdBySourceId[src.id] = newId
            newMoves.add(
                CourseWeekMove(
                    id = newId,
                    sourceName = src.name,
                    sourceDayOfWeek = src.dayOfWeek,
                    sourceStartSection = src.startSection,
                    sourceEndSection = src.endSection,
                    sourceWeek = sourceWeek,
                    targetWeek = targetWeek,
                    targetDayOfWeek = targetDay,
                    targetStartSection = src.startSection,
                    targetEndSection = src.endSection,
                    targetLocation = src.location,
                    noteSuffix = holidayNote,
                    scopeYearCode = newMoveScope.yearCode,
                    scopeSemesterCode = newMoveScope.semesterCode,
                    scopeSemesterStartDate = newMoveScope.startDate
                )
            )
        }
        for (i in updated.indices) {
            val c = updated[i]
            if (c.id in retargetedCopyIds) continue
            if (c.dayOfWeek == sourceDay && sourceWeek in c.weeks) {
                updated[i] = c.copy(weeks = c.weeks.filter { it != sourceWeek })
            }
        }
        updated.removeAll { it.weeks.isEmpty() }
    }

    matched.forEach { src ->
        if (moveInsteadOfCopy && src.id in retargetedCopyIds) return@forEach
        updated.add(
            src.copy(
                id = UUID.randomUUID().toString(),
                dayOfWeek = targetDay,
                weeks = listOf(targetWeek),
                note = appendMoveNote(src.note, holidayNote),
                isManual = true,
                rescheduleMoveId = moveIdBySourceId[src.id].orEmpty()
            )
        )
    }

    val resultMoves = moves.map { retargetedMoves[it.id] ?: it } + newMoves
    return HolidayShiftPlan(matched.size, updated, resultMoves)
}
