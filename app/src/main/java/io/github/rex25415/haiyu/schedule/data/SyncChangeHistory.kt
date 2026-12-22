package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.SyncHistoryChange
import io.github.rex25415.haiyu.schedule.model.SyncHistoryEvent
import java.time.DayOfWeek
import java.time.LocalDate

/** 保留的历史事件上限（只保留“有变化”的同步）。 */
internal const val MAX_SYNC_HISTORY_EVENTS = 30

/** 所有事件合计保留的明细条数上限，避免历史无限膨胀。 */
internal const val MAX_SYNC_HISTORY_CHANGES = 200

/** 单次事件最多保留的明细条数（摘要仍显示真实总数）。 */
internal const val MAX_SYNC_HISTORY_CHANGES_PER_EVENT = 60

/** 变更种类常量：用字符串而非 enum，避免未来新增种类时旧版本备份反序列化失败。 */
internal object SyncChangeKinds {
    const val COURSE_ADDED = "course_added"
    const val COURSE_REMOVED = "course_removed"
    const val COURSE_LOCATION = "course_location"
    const val COURSE_TIME = "course_time"
    const val COURSE_WEEKS = "course_weeks"
    const val COURSE_TEACHER = "course_teacher"
    const val EXAM_ADDED = "exam_added"
    const val EXAM_REMOVED = "exam_removed"
    const val EXAM_TIME = "exam_time"
    const val EXAM_LOCATION = "exam_location"
    const val EXAM_SEAT = "exam_seat"
    const val TERM_SYNCED = "term_synced"
}

/** 事件来源类型。 */
internal object SyncEventKinds {
    const val COURSE = "course"
    const val EXAM = "exam"
    const val TERM = "term"
}

internal fun syncChangeKindLabel(kind: String): String = when (kind) {
    SyncChangeKinds.COURSE_ADDED -> "新增课程"
    SyncChangeKinds.COURSE_REMOVED -> "移除课程"
    SyncChangeKinds.COURSE_LOCATION -> "地点变更"
    SyncChangeKinds.COURSE_TIME -> "时间变更"
    SyncChangeKinds.COURSE_WEEKS -> "周次变更"
    SyncChangeKinds.COURSE_TEACHER -> "教师变更"
    SyncChangeKinds.EXAM_ADDED -> "新增考试"
    SyncChangeKinds.EXAM_REMOVED -> "移除考试"
    SyncChangeKinds.EXAM_TIME -> "考试时间变更"
    SyncChangeKinds.EXAM_LOCATION -> "考试地点变更"
    SyncChangeKinds.EXAM_SEAT -> "座位号变更"
    SyncChangeKinds.TERM_SYNCED -> "学期切换"
    else -> "其他变化"
}

private val SUMMARY_KIND_ORDER = listOf(
    SyncChangeKinds.COURSE_ADDED,
    SyncChangeKinds.COURSE_REMOVED,
    SyncChangeKinds.COURSE_TIME,
    SyncChangeKinds.COURSE_WEEKS,
    SyncChangeKinds.COURSE_LOCATION,
    SyncChangeKinds.COURSE_TEACHER,
    SyncChangeKinds.EXAM_ADDED,
    SyncChangeKinds.EXAM_REMOVED,
    SyncChangeKinds.EXAM_TIME,
    SyncChangeKinds.EXAM_LOCATION,
    SyncChangeKinds.EXAM_SEAT,
    SyncChangeKinds.TERM_SYNCED
)

/** 生成事件的一句话摘要，如 “发现 3 项变化：地点变更 2、新增课程 1”。 */
internal fun summarizeSyncChanges(changes: List<SyncHistoryChange>): String {
    if (changes.isEmpty()) return ""
    val counts = changes.groupingBy { it.kind }.eachCount()
    val orderedKinds = SUMMARY_KIND_ORDER + counts.keys.filterNot { it in SUMMARY_KIND_ORDER }
    val parts = orderedKinds.mapNotNull { kind ->
        counts[kind]?.takeIf { it > 0 }?.let { "${syncChangeKindLabel(kind)} $it" }
    }
    return "发现 ${changes.size} 项变化：" + parts.joinToString("、")
}

// ==================== 课程差异检测 ====================

private fun CourseItem.courseNameKey(): String = name.trim()

private fun CourseItem.weeksKey(): String = weeks.distinct().sorted().joinToString(",")

private fun CourseItem.teacherKey(): String = teacher.trim()

private fun describeCourseSlot(course: CourseItem): String =
    "${GdouTimeRules.dayOfWeekLabel(course.dayOfWeek)} 第${course.startSection}-${course.endSection}节"

private fun describeCourseWeeks(course: CourseItem): String =
    GdouTimeRules.formatWeeksCompact(course.weeks.distinct().sorted())

private fun describeOptionalLocation(location: String): String = location.trim().ifBlank { "待定" }

private fun describeOptionalTeacher(teacher: String): String = teacher.trim().ifBlank { "待定" }

/**
 * 纯函数：比较两次同步前后的**生效课表**，返回用户能看懂的变化明细。
 *
 * 为避免噪音：
 * - 只比较教务基线课程：用户手工课（isManual）与单周调课/调休生成的副本（rescheduleMoveId 非空）
 *   不参与比较 —— 副本每次同步都会重新生成新 id，若参与会每次误报“移除 + 新增”；
 * - 先按「课名 + 星期 + 节次 + 周次」精确配对，再依次放宽到「课名 + 星期 + 节次」「课名 + 教师」「课名」，
 *   这样换教室/改周次/改时间/换教师都能归为同一门课的“变更”，而不是移除 + 新增；
 * - 一门课一次同步里多个字段都变了会拆成多条明细（UI 会归到同一个课程标题下），但不会被当成多门课。
 */
internal fun detectCourseChanges(
    previous: List<CourseItem>,
    next: List<CourseItem>
): List<SyncHistoryChange> {
    val prev = previous.filter { !it.isManual && it.rescheduleMoveId.isBlank() }
    val nextBaseline = next.filter { !it.isManual && it.rescheduleMoveId.isBlank() }
    if (prev.isEmpty() && nextBaseline.isEmpty()) return emptyList()

    val prevMatched = BooleanArray(prev.size)
    val nextMatched = BooleanArray(nextBaseline.size)
    val pairByNext = IntArray(nextBaseline.size) { -1 }

    fun matchBy(keyOf: (CourseItem) -> String) {
        val buckets = HashMap<String, ArrayDeque<Int>>()
        for (i in prev.indices) {
            if (prevMatched[i]) continue
            buckets.getOrPut(keyOf(prev[i])) { ArrayDeque() }.addLast(i)
        }
        for (j in nextBaseline.indices) {
            if (nextMatched[j]) continue
            val queue = buckets[keyOf(nextBaseline[j])] ?: continue
            val i = queue.removeFirstOrNull() ?: continue
            prevMatched[i] = true
            nextMatched[j] = true
            pairByNext[j] = i
        }
    }

    // 1) 完全相同的位置 + 周次：只需比较地点 / 教师（周次相同）
    matchBy { "${it.courseNameKey()}|${it.dayOfWeek}|${it.startSection}|${it.endSection}|${it.weeksKey()}" }
    // 2) 同一位置但周次变了
    matchBy { "${it.courseNameKey()}|${it.dayOfWeek}|${it.startSection}|${it.endSection}" }
    // 3) 同一门课同一教师但换了时间
    matchBy { "${it.courseNameKey()}|${it.teacherKey()}" }
    // 4) 同一门课（可能同时换了时间和教师）
    matchBy { it.courseNameKey() }

    val changes = ArrayList<SyncHistoryChange>()
    for (j in nextBaseline.indices) {
        val i = pairByNext[j]
        if (i >= 0) {
            changes.addAll(compareCoursePair(prev[i], nextBaseline[j]))
        } else {
            changes.add(courseAddedChange(nextBaseline[j]))
        }
    }
    for (i in prev.indices) {
        if (!prevMatched[i]) changes.add(courseRemovedChange(prev[i]))
    }
    return changes
}

private fun compareCoursePair(before: CourseItem, after: CourseItem): List<SyncHistoryChange> {
    val out = ArrayList<SyncHistoryChange>(2)
    val title = after.name.trim().ifBlank { before.name.trim() }

    val beforeSlot = describeCourseSlot(before)
    val afterSlot = describeCourseSlot(after)
    if (before.dayOfWeek != after.dayOfWeek ||
        before.startSection != after.startSection ||
        before.endSection != after.endSection
    ) {
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.COURSE_TIME,
                targetType = "course",
                title = title,
                detail = "上课时间：$beforeSlot → $afterSlot",
                before = beforeSlot,
                after = afterSlot
            )
        )
    }

    val beforeWeeks = before.weeks.distinct().sorted()
    val afterWeeks = after.weeks.distinct().sorted()
    if (beforeWeeks != afterWeeks) {
        val beforeText = describeCourseWeeks(before)
        val afterText = describeCourseWeeks(after)
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.COURSE_WEEKS,
                targetType = "course",
                title = title,
                detail = "上课周次：$beforeText → $afterText",
                before = beforeText,
                after = afterText
            )
        )
    }

    if (before.location.trim() != after.location.trim()) {
        val beforeText = describeOptionalLocation(before.location)
        val afterText = describeOptionalLocation(after.location)
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.COURSE_LOCATION,
                targetType = "course",
                title = title,
                detail = "上课地点：$beforeText → $afterText",
                before = beforeText,
                after = afterText
            )
        )
    }

    if (before.teacher.trim() != after.teacher.trim()) {
        val beforeText = describeOptionalTeacher(before.teacher)
        val afterText = describeOptionalTeacher(after.teacher)
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.COURSE_TEACHER,
                targetType = "course",
                title = title,
                detail = "任课教师：$beforeText → $afterText",
                before = beforeText,
                after = afterText
            )
        )
    }
    return out
}

private fun describeCourseBasics(course: CourseItem): String =
    "上课时间：${describeCourseSlot(course)} · 周次：${describeCourseWeeks(course)} · " +
        "教室：${describeOptionalLocation(course.location)}"

private fun courseAddedChange(course: CourseItem): SyncHistoryChange {
    val basics = describeCourseBasics(course)
    return SyncHistoryChange(
        kind = SyncChangeKinds.COURSE_ADDED,
        targetType = "course",
        title = course.name.trim(),
        detail = basics,
        after = basics
    )
}

private fun courseRemovedChange(course: CourseItem): SyncHistoryChange {
    val basics = describeCourseBasics(course)
    return SyncHistoryChange(
        kind = SyncChangeKinds.COURSE_REMOVED,
        targetType = "course",
        title = course.name.trim(),
        detail = basics,
        before = basics
    )
}

// ==================== 考试差异检测 ====================

private fun ExamItem.examNameKey(): String = courseName.trim()

private fun ExamItem.examTimeKey(): String = examTimeRaw.trim()

private fun describeExamBasics(exam: ExamItem): String = buildString {
    append(exam.examTimeRaw.trim().ifBlank { "时间待定" })
    append(" · ")
    append(exam.location.trim().ifBlank { "地点待定" })
    if (exam.seatNumber.isNotBlank()) append(" · ${exam.seatNumber.trim()}号座")
    if (exam.examType.isNotBlank()) append(" · ${exam.examType.trim()}")
}

/**
 * 纯函数：比较两次同步前后的**生效考试列表**（只比较教务来源，忽略手工考试与示例考试）。
 * 支持新增/移除考试、考试时间、考试地点、座位号变化；时间变化与地点/座位变化拆成多条明细。
 */
internal fun detectExamChanges(
    previous: List<ExamItem>,
    next: List<ExamItem>
): List<SyncHistoryChange> {
    val prev = previous.filter { !it.isManual && !it.isDemo }
    val nextSynced = next.filter { !it.isManual && !it.isDemo }
    if (prev.isEmpty() && nextSynced.isEmpty()) return emptyList()

    val prevMatched = BooleanArray(prev.size)
    val nextMatched = BooleanArray(nextSynced.size)
    val pairByNext = IntArray(nextSynced.size) { -1 }

    fun matchBy(keyOf: (ExamItem) -> String) {
        val buckets = HashMap<String, ArrayDeque<Int>>()
        for (i in prev.indices) {
            if (prevMatched[i]) continue
            buckets.getOrPut(keyOf(prev[i])) { ArrayDeque() }.addLast(i)
        }
        for (j in nextSynced.indices) {
            if (nextMatched[j]) continue
            val queue = buckets[keyOf(nextSynced[j])] ?: continue
            val i = queue.removeFirstOrNull() ?: continue
            prevMatched[i] = true
            nextMatched[j] = true
            pairByNext[j] = i
        }
    }

    // 1) 课名 + 时间 + 类型：只需比较地点 / 座位
    matchBy { "${it.examNameKey()}|${it.examTimeKey()}|${it.examType.trim()}" }
    // 2) 课名 + 时间
    matchBy { "${it.examNameKey()}|${it.examTimeKey()}" }
    // 3) 课名 + 类型（时间变了）
    matchBy { "${it.examNameKey()}|${it.examType.trim()}" }
    // 4) 课名（时间、类型都变了）
    matchBy { it.examNameKey() }

    val changes = ArrayList<SyncHistoryChange>()
    for (j in nextSynced.indices) {
        val i = pairByNext[j]
        if (i >= 0) {
            changes.addAll(compareExamPair(prev[i], nextSynced[j]))
        } else {
            changes.add(examAddedChange(nextSynced[j]))
        }
    }
    for (i in prev.indices) {
        if (!prevMatched[i]) changes.add(examRemovedChange(prev[i]))
    }
    return changes
}

private fun compareExamPair(before: ExamItem, after: ExamItem): List<SyncHistoryChange> {
    val out = ArrayList<SyncHistoryChange>(2)
    val title = after.courseName.trim().ifBlank { before.courseName.trim() }

    if (before.examTimeRaw.trim() != after.examTimeRaw.trim()) {
        val beforeText = before.examTimeRaw.trim().ifBlank { "待定" }
        val afterText = after.examTimeRaw.trim().ifBlank { "待定" }
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.EXAM_TIME,
                targetType = "exam",
                title = title,
                detail = "考试时间：$beforeText → $afterText",
                before = beforeText,
                after = afterText
            )
        )
    }
    if (before.location.trim() != after.location.trim()) {
        val beforeText = before.location.trim().ifBlank { "待定" }
        val afterText = after.location.trim().ifBlank { "待定" }
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.EXAM_LOCATION,
                targetType = "exam",
                title = title,
                detail = "考试地点：$beforeText → $afterText",
                before = beforeText,
                after = afterText
            )
        )
    }
    if (before.seatNumber.trim() != after.seatNumber.trim()) {
        val beforeText = before.seatNumber.trim().ifBlank { "待定" }
        val afterText = after.seatNumber.trim().ifBlank { "待定" }
        out.add(
            SyncHistoryChange(
                kind = SyncChangeKinds.EXAM_SEAT,
                targetType = "exam",
                title = title,
                detail = "座位号：$beforeText → $afterText",
                before = beforeText,
                after = afterText
            )
        )
    }
    return out
}

private fun examAddedChange(exam: ExamItem): SyncHistoryChange {
    val basics = describeExamBasics(exam)
    return SyncHistoryChange(
        kind = SyncChangeKinds.EXAM_ADDED,
        targetType = "exam",
        title = exam.courseName.trim(),
        detail = basics,
        after = basics
    )
}

private fun examRemovedChange(exam: ExamItem): SyncHistoryChange {
    val basics = describeExamBasics(exam)
    return SyncHistoryChange(
        kind = SyncChangeKinds.EXAM_REMOVED,
        targetType = "exam",
        title = exam.courseName.trim(),
        detail = basics,
        before = basics
    )
}

// ==================== 学期切换与首次同步判断 ====================

private fun normalizedSemesterAnchor(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        LocalDate.parse(trimmed).with(DayOfWeek.MONDAY).toString()
    } catch (_: Exception) {
        trimmed
    }
}

/**
 * 判断这次课表同步是否切换了学年/学期。
 * - 新旧 settings 都有学年/学期代码时以代码为准（最可靠）；
 * - 否则退回比较学年学期标签或开学日期（旧数据/分享码导入后代码可能为空）。
 */
internal fun didTermSwitch(previous: AppSettings, next: AppSettings): Boolean {
    val prevHasCodes = previous.lastSyncYearCode.isNotBlank() && previous.lastSyncSemesterCode.isNotBlank()
    val nextHasCodes = next.lastSyncYearCode.isNotBlank() && next.lastSyncSemesterCode.isNotBlank()
    if (prevHasCodes && nextHasCodes) {
        return previous.lastSyncYearCode.trim() != next.lastSyncYearCode.trim() ||
            previous.lastSyncSemesterCode.trim() != next.lastSyncSemesterCode.trim()
    }
    if (previous.academicYearLabel.trim() != next.academicYearLabel.trim()) return true
    val prevAnchor = normalizedSemesterAnchor(previous.semesterStartDate)
    val nextAnchor = normalizedSemesterAnchor(next.semesterStartDate)
    return prevAnchor.isNotEmpty() && nextAnchor.isNotEmpty() && prevAnchor != nextAnchor
}

/** 旧版示例课表的学年标签由 AppRepository.loadDemoData 固定写成 `…示例课表`（无 demoDataActive 字段的旧快照兜底）。 */
private fun isDemoScheduleLabel(label: String): Boolean = label.contains("示例课表")

/**
 * 示例课表判定（S1）：以持久化标记 `demoDataActive` 为准（用户可在示例中把学期名改成任意文本）；
 * 保留旧 label 兜底，兼容 v3.10 之前没有 flag 的示例快照。
 */
private fun isDemoSchedule(settings: AppSettings): Boolean =
    settings.demoDataActive || isDemoScheduleLabel(settings.academicYearLabel)

/**
 * 是否属于“首次同步 / 从示例课表切到真实课表 / 从分享码导入的同班课表基线切到自己的教务课表”：
 * 这些情况下不应把整张课表记成变更。
 * 只含手工课（没有教务基线）也视为首次获得教务课表。
 */
internal fun isFirstCourseSync(previous: AppDataSnapshot): Boolean {
    val hadSyncedBaseline = previous.courses.any { !it.isManual }
    return !hadSyncedBaseline ||
        previous.settings.importedShareBaseline ||
        isDemoSchedule(previous.settings)
}

/** 课表同步是否为一次学期切换（首次同步不算）。供仓库层决定是否抑制紧随其后的考试历史。 */
internal fun isTermSwitchForCourses(previous: AppDataSnapshot, nextSettings: AppSettings): Boolean =
    !isFirstCourseSync(previous) && didTermSwitch(previous.settings, nextSettings)

// ==================== 事件构建 ====================

/**
 * 纯函数：根据同步前的快照与同步后的生效课表，决定是否生成一条课表历史事件。
 * - 首次同步 / 仅手工课 / 示例课表切真实课表：返回 null（不记录“新增 40 门”噪音）；
 * - 学期切换：只记录一条 “已切换学期并同步课表”，不逐门列出新旧学期的差异；
 * - 否则用 [detectCourseChanges] 比较，只有真正有变化才返回事件。
 */
internal fun buildCourseSyncHistoryEvent(
    previous: AppDataSnapshot,
    nextCourses: List<CourseItem>,
    nextSettings: AppSettings,
    epochMs: Long,
    nextPracticeCount: Int = 0
): SyncHistoryEvent? {
    if (isFirstCourseSync(previous)) return null
    if (didTermSwitch(previous.settings, nextSettings)) {
        val syncedCount = nextCourses.count { !it.isManual && it.rescheduleMoveId.isBlank() }
        val detail = buildString {
            append(nextSettings.academicYearLabel.trim().ifBlank { "新学期" })
            append(" · 课表 ").append(syncedCount).append(" 条")
            if (nextPracticeCount > 0) append(" · 实践 ").append(nextPracticeCount).append(" 条")
        }
        return SyncHistoryEvent(
            id = "term-$epochMs",
            epochMs = epochMs,
            kind = SyncEventKinds.TERM,
            termLabel = nextSettings.academicYearLabel,
            yearCode = nextSettings.lastSyncYearCode,
            semesterCode = nextSettings.lastSyncSemesterCode,
            summary = "已切换学期并同步课表",
            changes = listOf(
                SyncHistoryChange(
                    kind = SyncChangeKinds.TERM_SYNCED,
                    targetType = "term",
                    title = "新学期课表已同步",
                    detail = detail,
                    after = nextSettings.academicYearLabel
                )
            )
        )
    }
    val changes = detectCourseChanges(previous.courses, nextCourses)
    if (changes.isEmpty()) return null
    return SyncHistoryEvent(
        id = "course-$epochMs",
        epochMs = epochMs,
        kind = SyncEventKinds.COURSE,
        termLabel = nextSettings.academicYearLabel,
        yearCode = nextSettings.lastSyncYearCode,
        semesterCode = nextSettings.lastSyncSemesterCode,
        summary = summarizeSyncChanges(changes),
        changes = changes
    )
}

private fun examTermTokens(exams: List<ExamItem>): Set<String> =
    exams.filter { !it.isManual && !it.isDemo && it.academicYear.isNotBlank() && it.semester.isNotBlank() }
        .map { "${it.academicYear.trim()}|${it.semester.trim()}" }
        .toSet()

/** 新考试与旧考试是否明显属于不同学期（避免切学期时把整批考试当新增/移除）。 */
private fun examsLookLikeDifferentTerm(previous: List<ExamItem>, next: List<ExamItem>): Boolean {
    val prevTokens = examTermTokens(previous)
    val nextTokens = examTermTokens(next)
    return prevTokens.isNotEmpty() && nextTokens.isNotEmpty() && prevTokens.intersect(nextTokens).isEmpty()
}

/**
 * 纯函数：根据同步前快照与同步后的生效考试列表，决定是否生成一条考试历史事件。
 * 首次有考试记录、旧考试为空、或新旧明显属于不同学期时返回 null；只有真正有变化才返回事件。
 * [suppressForTermSwitch] 由仓库层在检测到“课表同步刚切过学期”时传入，跳过旧的整批考试差异。
 */
internal fun buildExamSyncHistoryEvent(
    previous: AppDataSnapshot,
    nextExams: List<ExamItem>,
    epochMs: Long,
    suppressForTermSwitch: Boolean = false
): SyncHistoryEvent? {
    if (suppressForTermSwitch) return null
    val previousSynced = previous.exams.filter { !it.isManual && !it.isDemo }
    if (previousSynced.isEmpty()) return null
    if (examsLookLikeDifferentTerm(previousSynced, nextExams)) return null
    val changes = detectExamChanges(previous.exams, nextExams)
    if (changes.isEmpty()) return null
    return SyncHistoryEvent(
        id = "exam-$epochMs",
        epochMs = epochMs,
        kind = SyncEventKinds.EXAM,
        termLabel = previous.settings.academicYearLabel,
        yearCode = previous.settings.lastSyncYearCode,
        semesterCode = previous.settings.lastSyncSemesterCode,
        summary = summarizeSyncChanges(changes),
        changes = changes
    )
}

// ==================== 历史追加与裁剪 ====================

/**
 * 纯函数：把一条事件并入历史（新事件在前，按 epochMs 倒序）。
 * - 空事件不记录；
 * - 单条事件明细超过 [MAX_SYNC_HISTORY_CHANGES_PER_EVENT] 时截断并标 truncated；
 * - 事件总数不超过 [maxEvents]，所有事件合计明细不超过 [maxTotalChanges]；
 * - 超出上限的旧事件/旧明细被丢弃，被截断的事件标 truncated = true。
 */
internal fun appendSyncHistoryEvent(
    existing: List<SyncHistoryEvent>,
    event: SyncHistoryEvent,
    maxEvents: Int = MAX_SYNC_HISTORY_EVENTS,
    maxTotalChanges: Int = MAX_SYNC_HISTORY_CHANGES
): List<SyncHistoryEvent> {
    if (event.changes.isEmpty() || maxEvents <= 0 || maxTotalChanges <= 0) return existing
    val cappedNew = if (event.changes.size > MAX_SYNC_HISTORY_CHANGES_PER_EVENT) {
        event.copy(
            changes = event.changes.take(MAX_SYNC_HISTORY_CHANGES_PER_EVENT),
            truncated = true
        )
    } else event
    val ordered = (listOf(cappedNew) + existing).sortedByDescending { it.epochMs }
    val kept = ArrayList<SyncHistoryEvent>()
    var remainingChanges = maxTotalChanges
    for (item in ordered) {
        if (kept.size >= maxEvents || remainingChanges <= 0) break
        if (item.changes.isEmpty()) continue
        val slice = item.changes.take(remainingChanges)
        val truncated = item.truncated || slice.size < item.changes.size
        kept.add(if (truncated == item.truncated && slice.size == item.changes.size) item else item.copy(changes = slice, truncated = truncated))
        remainingChanges -= slice.size
    }
    return kept
}
