package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import java.util.UUID

/**
 * 单周调课 / 调休的本地覆盖计算结果。
 * [syncedCourses] 是扣掉被移走周次后的教务基线；[generatedCourses] 是带 [CourseItem.rescheduleMoveId]
 * 的调整后单周副本（isManual=true），[activeMoves] 只保留在当前同步结果中仍能匹配到源课程的记录。
 */
internal data class CourseWeekMoveApplication(
    val syncedCourses: List<CourseItem>,
    val generatedCourses: List<CourseItem>,
    val activeMoves: List<CourseWeekMove>
)

internal fun CourseItem.courseWeekMoveKey(): String =
    "${name.trim()}|$dayOfWeek|$startSection|$endSection"

internal fun CourseWeekMove.matchesSource(course: CourseItem): Boolean =
    course.name.trim() == sourceName.trim() &&
        course.dayOfWeek == sourceDayOfWeek &&
        course.startSection == sourceStartSection &&
        course.endSection == sourceEndSection

internal fun CourseWeekMove.sourceWeekKey(): String =
    "$sourceName|$sourceDayOfWeek|$sourceStartSection|$sourceEndSection|$sourceWeek"

/**
 * 把持久化的本地周次覆盖应用到一份全新的教务课表上。
 * 纯函数、无 Android 依赖：单测可直接验证「调课后再次同步」不会复活原课程。
 */
internal fun applyCourseWeekMoves(
    syncedCourses: List<CourseItem>,
    moves: List<CourseWeekMove>
): CourseWeekMoveApplication {
    if (syncedCourses.isEmpty() || moves.isEmpty()) {
        return CourseWeekMoveApplication(syncedCourses, emptyList(), emptyList())
    }
    // 极端情况下同一源周次若被写了多条记录，以最新一条为准，保证绝不会生成两份副本。
    val usableMoves = moves.reversed()
        .distinctBy { it.sourceWeekKey() }
        .reversed()
        .filter { move -> syncedCourses.any { move.matchesSource(it) && move.sourceWeek in it.weeks } }

    if (usableMoves.isEmpty()) {
        return CourseWeekMoveApplication(syncedCourses, emptyList(), emptyList())
    }

    val removalsByIndex = HashMap<Int, MutableSet<Int>>()
    for ((idx, course) in syncedCourses.withIndex()) {
        for (move in usableMoves) {
            if (move.matchesSource(course) && move.sourceWeek in course.weeks) {
                removalsByIndex.getOrPut(idx) { mutableSetOf() }.add(move.sourceWeek)
            }
        }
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
        val source = syncedCourses.firstOrNull { move.matchesSource(it) } ?: return@mapNotNull null
        val suffix = move.noteSuffix.trim()
        val mergedNote = when {
            suffix.isEmpty() -> source.note
            source.note.isBlank() -> suffix
            else -> "${source.note} · $suffix"
        }
        source.copy(
            id = UUID.randomUUID().toString(),
            location = move.targetLocation.trim(),
            dayOfWeek = move.targetDayOfWeek,
            startSection = move.targetStartSection,
            endSection = move.targetEndSection,
            weeks = listOf(move.targetWeek),
            note = mergedNote,
            customStartTime = null,
            customEndTime = null,
            isManual = true,
            rescheduleMoveId = move.id
        )
    }

    return CourseWeekMoveApplication(
        syncedCourses = remaining,
        generatedCourses = generated,
        activeMoves = usableMoves
    )
}

