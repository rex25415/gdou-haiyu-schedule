package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import java.util.UUID

/** 同步课表时按「同名同节次」优先、同名笔记/考勤兜底继承用户本地字段（笔记、考勤、课程备注等）。 */
internal fun mergeSyncedCourseMetadata(
    previousCourses: List<CourseItem>,
    syncedCourses: List<CourseItem>
): List<CourseItem> {
    val nonManualPrev = previousCourses.filterNot { it.isManual }
    val prevBySlot = nonManualPrev.associateBy {
        "${it.name.trim()}|${it.dayOfWeek}|${it.startSection}|${it.endSection}"
    }
    val prevByName = nonManualPrev
        .filter { it.note.isNotBlank() || it.absenceCount > 0 || it.bonusCount > 0 }
        .associateBy { it.name.trim() }
    return syncedCourses.map { c ->
        val matched = prevBySlot["${c.name.trim()}|${c.dayOfWeek}|${c.startSection}|${c.endSection}"]
            ?: prevByName[c.name.trim()]
        if (matched != null) {
            c.copy(
                courseType = c.courseType.ifBlank { matched.courseType },
                examMethod = c.examMethod.ifBlank { matched.examMethod },
                classGroup = c.classGroup.ifBlank { matched.classGroup },
                totalHours = c.totalHours.ifBlank { matched.totalHours },
                note = matched.note.ifBlank { c.note },
                absenceCount = if (c.absenceCount > 0) c.absenceCount else matched.absenceCount,
                bonusCount = if (c.bonusCount > 0) c.bonusCount else matched.bonusCount
            )
        } else c
    }
}

/** 同名课程使用同一色号，按首次出现顺序轮流分配 0..11。 */
internal fun assignStableCourseColors(courses: List<CourseItem>): List<CourseItem> {
    val colorMap = LinkedHashMap<String, Int>()
    var nextIdx = 0
    return courses.map { c ->
        val key = c.name.trim()
        val idx = colorMap.getOrPut(key) {
            val assigned = nextIdx % 12
            nextIdx++
            assigned
        }
        c.copy(colorIndex = idx)
    }
}

/**
 * 分享码的显式白名单：只导出课表本身（课名/教师/教室/节次/周次/学分等）与当前学期的单周调课记录。
 * 课堂笔记 note、缺勤/加分次数 absenceCount/bonusCount、自定义时间 customStartTime/customEndTime 属个人数据，
 * 一律不导出；move 上可能保存的备注覆盖 targetNote 同样清掉。
 */
internal fun AppDataSnapshot.buildShareableScheduleBundle(): ScheduleShareBundle? {
    if (courses.isEmpty()) return null
    val scope = settings.termScope()
    val shareableMoves = settings.courseWeekMoves
        .filter { it.belongsToTerm(scope) }
        .map { it.copy(targetNote = null) }
    val shareableMoveIds = shareableMoves.map { it.id }.toSet()
    return ScheduleShareBundle(
        campus = settings.campus,
        semesterStartDate = settings.semesterStartDate,
        totalWeeks = settings.totalWeeks,
        academicYearLabel = settings.academicYearLabel,
        courses = courses.map { it.toShareableCourse(shareableMoveIds) },
        courseWeekMoves = shareableMoves
    )
}

internal fun CourseItem.toShareableCourse(shareableMoveIds: Set<String>): CourseItem = CourseItem(
    id = "",
    name = name,
    teacher = teacher,
    location = location,
    dayOfWeek = dayOfWeek,
    startSection = startSection,
    endSection = endSection,
    weeks = weeks,
    colorIndex = colorIndex,
    credit = credit,
    courseType = courseType,
    examMethod = examMethod,
    classGroup = classGroup,
    totalHours = totalHours,
    // note / absenceCount / bonusCount / customStartTime / customEndTime 为个人字段，显式不导出
    isManual = isManual,
    rescheduleMoveId = rescheduleMoveId.takeIf { it.isNotBlank() && it in shareableMoveIds }.orEmpty()
)

/**
 * 导入分享码的纯状态计算：
 * - 新分享码带 courseWeekMoves：副本的 rescheduleMoveId 保留，接收方下次同步自己的教务后仍能重建调课；
 * - 旧分享码（v3.7.1 及更早）只有已应用的课程、没有 moves：悬空的 rescheduleMoveId 清空，
 *   副本按普通手工单周课保留（向后兼容，不会再被同步丢掉）；
 * - 导入整体替换课程与当前学期的覆盖记录（由 UI 在调用前确认覆盖）。
 */
internal fun applyScheduleShareBundle(
    current: AppDataSnapshot,
    bundle: ScheduleShareBundle
): AppDataSnapshot {
    val effectiveStartDate = bundle.semesterStartDate.ifBlank { current.settings.semesterStartDate }
    val importedMoves = bundle.courseWeekMoves
        .distinctBy { it.id }
        .map { move ->
            if (move.hasTermScope()) move
            else move.copy(scopeSemesterStartDate = effectiveStartDate.trim())
        }
    val validMoveIds = importedMoves.map { it.id }.toSet()
    val importedCourses = assignStableCourseColors(
        bundle.courses.map { course ->
            val validMoveId = course.rescheduleMoveId.takeIf { it.isNotBlank() && it in validMoveIds }.orEmpty()
            course.copy(id = UUID.randomUUID().toString(), rescheduleMoveId = validMoveId)
        }
    )
    return current.copy(
        courses = importedCourses,
        settings = current.settings.copy(
            campus = bundle.campus,
            semesterStartDate = effectiveStartDate,
            totalWeeks = bundle.totalWeeks.coerceIn(1, 30),
            academicYearLabel = bundle.academicYearLabel.ifBlank { current.settings.academicYearLabel },
            courseWeekMoves = importedMoves
        ),
        // 导入的是别人的课表，不是本机同步历史；清空旧的“调课动态”，避免把两段无关课表的差异混进历史
        syncEvents = emptyList()
    )
}
