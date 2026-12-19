package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 导入信任边界（F8）：同班分享码与全量备份的唯一校验/规范化层。
 *
 * 所有外部 JSON 在解码后都必须先经过这里，再进入摘要（inspect）、迁移（migrateAppSnapshot）与落盘。
 * inspect / import / parse / apply 共用同一套规则，保证「看到的摘要」与「最终落盘的数据」一致。
 *
 * 规则分为两类：
 * 1. **硬拒绝**（`Result.failure`，调用方不修改任何状态，错误信息为可读中文）：
 *    - `ScheduleShareBundle.format` 不在 [SUPPORTED_SHARE_BUNDLE_FORMATS] 白名单（缺省字段按模型默认值
 *      `HAIYU_GDOU_V1` 解析，旧分享码兼容）；
 *    - `semesterStartDate` 非空但不是 `yyyy-MM-dd` 的真实日期（分享码为空时沿用旧逻辑，由
 *      `applyScheduleShareBundle` 回退到本机当前开学日；全量备份的开学日不允许为空）；
 *    - 课程的 `dayOfWeek` 不在 1..7、`startSection`/`endSection` 不在 1..12 或 `startSection > endSection`；
 *    - 课程数超过 [IMPORT_MAX_COURSES]、调课记录数超过 [IMPORT_MAX_MOVES]、全量备份其他集合数量超限；
 *    - 分享码原文超过 [IMPORT_MAX_SHARE_CODE_CHARS]、全量备份 JSON 原文超过 [IMPORT_MAX_BACKUP_JSON_CHARS]。
 * 2. **确定性规范化**（不失败，结果满足全部不变量）：
 *    - `totalWeeks` 夹逼到 1..30（仅表示教学周展示/排程范围，不用于裁剪已存在的课程数据）；
 *    - 课程 `weeks` 过滤到数据层合法域 `1..40`（与课表解析器上限一致），再去重并升序；课程原本有周次但
 *      全部非法时整门课程丢弃（分享码若因此没有任何课程，`parseScheduleShareCode` 返回失败）。
 *      注意：不按 `totalWeeks` 裁剪——用户把总周数调小后，既有第 17–20 周课程/调课仍属合法本地数据，
 *      导出再导入必须无损（ICS/界面按各自展示范围过滤）；
 *    - 字符串超长按 Unicode 码点边界截断（短字段 200、备注 2000、move 备注后缀 500、作用域代码 50）；
 *    - move 的 source/target 星期、节次、周次（合法域 1..40）任一越界即**丢弃该条 move**；重复 move id 只保留第一条，
 *      空 id 补新 UUID；课程 `rescheduleMoveId` 指向被丢弃/不存在的 move 时清空（旧分享码兼容）；
 *    - 分享码的课程 id 不被信任：`applyScheduleShareBundle` 一律重新生成 UUID（保持既有行为）；
 *      move 的学期作用域字段在分享码中清空，由 `applyScheduleShareBundle` 按导入学期补齐；
 *    - 全量备份保留合法且唯一的既有 id；空 id 或重复 id 重新生成 UUID（避免一次操作命中多条）；
 *      当前学期与历史学期的 move 都只按数据合法域 1..40 校验，不因当前 `totalWeeks` 较小而误删。
 */

internal const val SHARE_BUNDLE_FORMAT_V1 = "HAIYU_GDOU_V1"
internal val SUPPORTED_SHARE_BUNDLE_FORMATS: Set<String> = setOf(SHARE_BUNDLE_FORMAT_V1)

internal const val IMPORT_MIN_TOTAL_WEEKS = 1
internal const val IMPORT_MAX_TOTAL_WEEKS = 30
/** 课程/调课周次的数据层合法上限（与 GdouSyncCourseParsing.parseWeeks 的 1..40 一致），不随 totalWeeks 缩小。 */
internal const val IMPORT_MAX_COURSE_WEEK = 40
internal const val IMPORT_MIN_DAY_OF_WEEK = 1
internal const val IMPORT_MAX_DAY_OF_WEEK = 7
internal const val IMPORT_MIN_SECTION = 1
internal const val IMPORT_MAX_SECTION = 12
internal const val IMPORT_MAX_COURSES = 2000
internal const val IMPORT_MAX_MOVES = 2000
internal const val IMPORT_MAX_OTHER_ITEMS = 5000
internal const val IMPORT_MAX_ARCHIVED_TIMETABLES = 64
internal const val IMPORT_MAX_SYNC_EVENTS = 200

internal const val IMPORT_MAX_SHORT_TEXT = 200
internal const val IMPORT_MAX_NOTE_TEXT = 2000
internal const val IMPORT_MAX_MOVE_SUFFIX = 500
internal const val IMPORT_MAX_SCOPE_CODE = 50
internal const val IMPORT_MAX_SCOPE_DATE = 40
internal const val IMPORT_MAX_ID_TEXT = 128

internal const val IMPORT_MAX_SHARE_CODE_CHARS = 2 * 1024 * 1024
internal const val IMPORT_MAX_BACKUP_JSON_CHARS = 8 * 1024 * 1024

private val STRICT_ISO_DATE = Regex("""\d{4}-\d{2}-\d{2}""")

private fun <T> importFailure(message: String): Result<T> =
    Result.failure(IllegalArgumentException(message))

/** 可读错误里引用脏值时的短摘要，避免把整段攻击载荷回显到 UI。 */
private fun clipForMessage(raw: String, maxLength: Int = 40): String {
    val flat = raw.replace('\n', ' ').replace('\r', ' ')
    if (flat.length <= maxLength) return flat
    return clipImportText(flat, maxLength - 1) + "…"
}

/** 按 Unicode 码点边界截断，避免把代理对劈成半个字符。 */
internal fun clipImportText(raw: String, maxLength: Int): String {
    if (maxLength <= 0) return ""
    if (raw.length <= maxLength) return raw
    var end = maxLength
    if (Character.isHighSurrogate(raw[end - 1])) end -= 1
    return raw.substring(0, end)
}

internal fun clampImportTotalWeeks(value: Int): Int =
    value.coerceIn(IMPORT_MIN_TOTAL_WEEKS, IMPORT_MAX_TOTAL_WEEKS)

/**
 * 严格校验 ISO 日期：trim 后必须恰好 10 位数字 `yyyy-MM-dd` 且 `LocalDate.parse` 成功。
 * 合法时返回规范化（trim 后）的字符串，非法返回 null。
 */
internal fun normalizeStrictIsoDate(raw: String): String? {
    val candidate = raw.trim()
    if (candidate.length != 10 || !STRICT_ISO_DATE.matches(candidate)) return null
    return try {
        LocalDate.parse(candidate, DateTimeFormatter.ISO_LOCAL_DATE)
        candidate
    } catch (_: Exception) {
        null
    }
}

private fun newUniqueId(used: MutableSet<String>): String {
    while (true) {
        val candidate = UUID.randomUUID().toString()
        if (used.add(candidate)) return candidate
    }
}

/** 保留首个合法且非空的 id；空 id 或重复 id 重新生成 UUID。 */
private fun <T> normalizeUniqueIds(
    items: List<T>,
    idOf: (T) -> String,
    withId: (T, String) -> T
): List<T> {
    if (items.isEmpty()) return items
    val used = HashSet<String>(items.size * 2)
    return items.map { item ->
        val original = idOf(item)
        val trimmed = original.trim()
        val resolved = if (trimmed.isNotEmpty() && trimmed.length <= IMPORT_MAX_ID_TEXT && used.add(trimmed)) {
            trimmed
        } else {
            newUniqueId(used)
        }
        if (resolved == original) item else withId(item, resolved)
    }
}

/**
 * 课程公共校验 + 规范化（不处理 id 与 rescheduleMoveId，由调用方按分享码/备份各自策略处理）。
 * 返回 `Result.success(null)` 表示该课程原本有周次但全部非法（不在 1..40），应整门丢弃。
 */
private fun normalizeCourseCore(
    course: CourseItem,
    label: String
): Result<CourseItem?> {
    if (course.dayOfWeek !in IMPORT_MIN_DAY_OF_WEEK..IMPORT_MAX_DAY_OF_WEEK) {
        return importFailure(
            "${label}的星期无效（需在 1..7 之间，当前值 ${course.dayOfWeek}）"
        )
    }
    if (course.startSection !in IMPORT_MIN_SECTION..IMPORT_MAX_SECTION ||
        course.endSection !in IMPORT_MIN_SECTION..IMPORT_MAX_SECTION
    ) {
        return importFailure(
            "${label}的节次无效（需在 1..12 之间，当前值 ${course.startSection}-${course.endSection}）"
        )
    }
    if (course.startSection > course.endSection) {
        return importFailure(
            "${label}的节次范围无效（开始节次 ${course.startSection} 大于结束节次 ${course.endSection}）"
        )
    }
    val hadWeeks = course.weeks.isNotEmpty()
    val normalizedWeeks = course.weeks
        .asSequence()
        .filter { it in 1..IMPORT_MAX_COURSE_WEEK }
        .distinct()
        .sorted()
        .toList()
    if (hadWeeks && normalizedWeeks.isEmpty()) {
        // 所有周次都是非法数据（<=0 或 >40）：整门课程无有效上课周次，按策略丢弃。
        return Result.success(null)
    }
    return Result.success(
        course.copy(
            name = clipImportText(course.name, IMPORT_MAX_SHORT_TEXT),
            teacher = clipImportText(course.teacher, IMPORT_MAX_SHORT_TEXT),
            location = clipImportText(course.location, IMPORT_MAX_SHORT_TEXT),
            weeks = normalizedWeeks,
            credit = clipImportText(course.credit, IMPORT_MAX_SHORT_TEXT),
            courseType = clipImportText(course.courseType, IMPORT_MAX_SHORT_TEXT),
            examMethod = clipImportText(course.examMethod, IMPORT_MAX_SHORT_TEXT),
            classGroup = clipImportText(course.classGroup, IMPORT_MAX_SHORT_TEXT),
            totalHours = clipImportText(course.totalHours, IMPORT_MAX_SHORT_TEXT),
            note = clipImportText(course.note, IMPORT_MAX_NOTE_TEXT),
            customStartTime = course.customStartTime?.let { clipImportText(it, IMPORT_MAX_SHORT_TEXT) },
            customEndTime = course.customEndTime?.let { clipImportText(it, IMPORT_MAX_SHORT_TEXT) }
        )
    )
}

/**
 * 调课记录校验 + 规范化。
 * - 任一 source/target 的星期、节次、周次越界或节次 start>end → 丢弃该条 move；
 * - 空 id 补新 UUID；重复 id 只保留第一条（去重）；
 * - [preserveScope] 为 true（全量备份）时保留并截断作用域字段；为 false（分享码）时清空作用域，
 *   交给 `applyScheduleShareBundle` 按导入学期补齐；
 * - [weekRange] 为数据层合法周次域（默认 1..40）；不按当前 totalWeeks 裁剪，避免导出→导入丢合法调课。
 */
private fun normalizeMoves(
    moves: List<CourseWeekMove>,
    preserveScope: Boolean,
    weekRange: IntRange = 1..IMPORT_MAX_COURSE_WEEK
): List<CourseWeekMove> {
    if (moves.isEmpty()) return emptyList()
    val result = ArrayList<CourseWeekMove>(minOf(moves.size, IMPORT_MAX_MOVES))
    val seenIds = HashSet<String>(moves.size * 2)
    for (move in moves) {
        if (move.sourceWeek !in weekRange || move.targetWeek !in weekRange) continue
        if (move.sourceDayOfWeek !in IMPORT_MIN_DAY_OF_WEEK..IMPORT_MAX_DAY_OF_WEEK) continue
        if (move.targetDayOfWeek !in IMPORT_MIN_DAY_OF_WEEK..IMPORT_MAX_DAY_OF_WEEK) continue
        if (move.sourceStartSection !in IMPORT_MIN_SECTION..IMPORT_MAX_SECTION ||
            move.sourceEndSection !in IMPORT_MIN_SECTION..IMPORT_MAX_SECTION ||
            move.sourceStartSection > move.sourceEndSection
        ) continue
        if (move.targetStartSection !in IMPORT_MIN_SECTION..IMPORT_MAX_SECTION ||
            move.targetEndSection !in IMPORT_MIN_SECTION..IMPORT_MAX_SECTION ||
            move.targetStartSection > move.targetEndSection
        ) continue
        val trimmedId = move.id.trim()
        val usableId = trimmedId.takeIf { it.isNotEmpty() && it.length <= IMPORT_MAX_ID_TEXT }
        val resolvedId = if (usableId == null) newUniqueId(seenIds) else {
            if (!seenIds.add(usableId)) continue
            usableId
        }
        result += move.copy(
            id = resolvedId,
            sourceName = clipImportText(move.sourceName, IMPORT_MAX_SHORT_TEXT),
            targetLocation = clipImportText(move.targetLocation, IMPORT_MAX_SHORT_TEXT),
            noteSuffix = clipImportText(move.noteSuffix, IMPORT_MAX_MOVE_SUFFIX),
            targetName = clipImportText(move.targetName, IMPORT_MAX_SHORT_TEXT),
            targetTeacher = clipImportText(move.targetTeacher, IMPORT_MAX_SHORT_TEXT),
            targetNote = move.targetNote?.let { clipImportText(it, IMPORT_MAX_NOTE_TEXT) },
            scopeYearCode = if (preserveScope) clipImportText(move.scopeYearCode, IMPORT_MAX_SCOPE_CODE) else "",
            scopeSemesterCode = if (preserveScope) clipImportText(move.scopeSemesterCode, IMPORT_MAX_SCOPE_CODE) else "",
            scopeSemesterStartDate = if (preserveScope) {
                clipImportText(move.scopeSemesterStartDate, IMPORT_MAX_SCOPE_DATE)
            } else {
                ""
            }
        )
    }
    return result
}

/**
 * 校验并规范化同班分享码内容。保留的课程 id 不会被信任（apply 时重生成 UUID）。
 * 空课程列表不在这里失败（由 [parseScheduleShareCode] 给出“不包含课程数据”的专门提示）。
 */
internal fun normalizeScheduleShareBundle(bundle: ScheduleShareBundle): Result<ScheduleShareBundle> {
    if (bundle.format !in SUPPORTED_SHARE_BUNDLE_FORMATS) {
        return importFailure(
            "不支持的分享码格式：${clipForMessage(bundle.format).ifBlank { "（空）" }}，仅支持 $SHARE_BUNDLE_FORMAT_V1"
        )
    }
    val startDate = if (bundle.semesterStartDate.isBlank()) {
        ""
    } else {
        normalizeStrictIsoDate(bundle.semesterStartDate) ?: return importFailure(
            "分享码中的开学日期无效：需为 yyyy-MM-dd 格式的真实日期（当前值：${clipForMessage(bundle.semesterStartDate)}）"
        )
    }
    if (bundle.courses.size > IMPORT_MAX_COURSES) {
        return importFailure("分享码中的课程数量超过上限（最多 $IMPORT_MAX_COURSES 门）")
    }
    if (bundle.courseWeekMoves.size > IMPORT_MAX_MOVES) {
        return importFailure("分享码中的调课记录数量超过上限（最多 $IMPORT_MAX_MOVES 条）")
    }
    val totalWeeks = clampImportTotalWeeks(bundle.totalWeeks)
    val normalizedMoves = normalizeMoves(
        moves = bundle.courseWeekMoves,
        preserveScope = false
    )
    val validMoveIds = normalizedMoves.map { it.id }.toSet()
    val normalizedCourses = ArrayList<CourseItem>(bundle.courses.size)
    bundle.courses.forEachIndexed { index, course ->
        val label = "分享码第 ${index + 1} 门课程（${clipForMessage(course.name.ifBlank { "未命名" })}）"
        val normalized = normalizeCourseCore(course, label).getOrElse { error ->
            return Result.failure(error)
        } ?: return@forEachIndexed
        normalizedCourses += normalized.copy(
            rescheduleMoveId = normalized.rescheduleMoveId.trim().takeIf { it in validMoveIds }.orEmpty()
        )
    }
    return Result.success(
        bundle.copy(
            format = SHARE_BUNDLE_FORMAT_V1,
            semesterStartDate = startDate,
            totalWeeks = totalWeeks,
            academicYearLabel = clipImportText(bundle.academicYearLabel, IMPORT_MAX_SHORT_TEXT),
            courses = normalizedCourses,
            courseWeekMoves = normalizedMoves
        )
    )
}

/**
 * 校验并规范化全量备份快照。inspect 与 import 必须共用本函数（见 [decodeAndNormalizeFullBackupJson]）。
 * 对合法、干净的当前版本快照是恒等变换（不改变任何字段/id），旧字段缺省值由解码层补齐。
 */
internal fun normalizeFullBackupSnapshot(snapshot: AppDataSnapshot): Result<AppDataSnapshot> {
    val settings = snapshot.settings
    val rawStartDate = settings.semesterStartDate
    if (rawStartDate.isBlank()) {
        return importFailure("备份中的开学日期为空或无效：需为 yyyy-MM-dd 格式的真实日期")
    }
    val startDate = normalizeStrictIsoDate(rawStartDate) ?: return importFailure(
        "备份中的开学日期无效：需为 yyyy-MM-dd 格式的真实日期（当前值：${clipForMessage(rawStartDate)}）"
    )
    if (snapshot.courses.size > IMPORT_MAX_COURSES) {
        return importFailure("备份中的课程数量超过上限（最多 $IMPORT_MAX_COURSES 门）")
    }
    if (settings.courseWeekMoves.size > IMPORT_MAX_MOVES) {
        return importFailure("备份中的调课记录数量超过上限（最多 $IMPORT_MAX_MOVES 条）")
    }
    if (snapshot.practiceCourses.size > IMPORT_MAX_OTHER_ITEMS) {
        return importFailure("备份中的实践课程数量超过上限（最多 $IMPORT_MAX_OTHER_ITEMS 条）")
    }
    if (snapshot.grades.size > IMPORT_MAX_OTHER_ITEMS) {
        return importFailure("备份中的成绩数量超过上限（最多 $IMPORT_MAX_OTHER_ITEMS 门）")
    }
    if (snapshot.levelExams.size > IMPORT_MAX_OTHER_ITEMS) {
        return importFailure("备份中的等级考数量超过上限（最多 $IMPORT_MAX_OTHER_ITEMS 项）")
    }
    if (snapshot.exams.size > IMPORT_MAX_OTHER_ITEMS) {
        return importFailure("备份中的考试数量超过上限（最多 $IMPORT_MAX_OTHER_ITEMS 场）")
    }
    if (snapshot.tasks.size > IMPORT_MAX_OTHER_ITEMS) {
        return importFailure("备份中的作业数量超过上限（最多 $IMPORT_MAX_OTHER_ITEMS 项）")
    }
    if (snapshot.archivedTimetables.size > IMPORT_MAX_ARCHIVED_TIMETABLES) {
        return importFailure("备份中的历史课表档案数量超过上限（最多 $IMPORT_MAX_ARCHIVED_TIMETABLES 个）")
    }
    if (snapshot.syncEvents.size > IMPORT_MAX_SYNC_EVENTS) {
        return importFailure("备份中的调课动态数量超过上限（最多 $IMPORT_MAX_SYNC_EVENTS 条）")
    }

    val totalWeeks = clampImportTotalWeeks(settings.totalWeeks)
    val normalizedSettingsBase = settings.copy(
        semesterStartDate = startDate,
        totalWeeks = totalWeeks
    )
    val normalizedMoves = normalizeMoves(
        moves = settings.courseWeekMoves,
        preserveScope = true
    )
    val validMoveIds = normalizedMoves.map { it.id }.toSet()

    val usedCourseIds = HashSet<String>(snapshot.courses.size * 2)
    val normalizedCourses = ArrayList<CourseItem>(snapshot.courses.size)
    snapshot.courses.forEachIndexed { index, course ->
        val label = "备份第 ${index + 1} 门课程（${clipForMessage(course.name.ifBlank { "未命名" })}）"
        val normalized = normalizeCourseCore(course, label).getOrElse { error ->
            return Result.failure(error)
        } ?: return@forEachIndexed
        val trimmedId = normalized.id.trim()
        val resolvedId = if (
            trimmedId.isNotEmpty() && trimmedId.length <= IMPORT_MAX_ID_TEXT && usedCourseIds.add(trimmedId)
        ) {
            trimmedId
        } else {
            newUniqueId(usedCourseIds)
        }
        normalizedCourses += normalized.copy(
            id = resolvedId,
            rescheduleMoveId = normalized.rescheduleMoveId.trim().takeIf { it in validMoveIds }.orEmpty()
        )
    }

    val normalizedSettings = normalizedSettingsBase.copy(courseWeekMoves = normalizedMoves)
    return Result.success(
        snapshot.copy(
            courses = normalizedCourses,
            practiceCourses = normalizeUniqueIds(
                snapshot.practiceCourses,
                { it.id },
                { item, id -> item.copy(id = id) }
            ),
            grades = normalizeUniqueIds(snapshot.grades, { it.id }, { item, id -> item.copy(id = id) }),
            levelExams = normalizeUniqueIds(snapshot.levelExams, { it.id }, { item, id -> item.copy(id = id) }),
            exams = normalizeUniqueIds(snapshot.exams, { it.id }, { item, id -> item.copy(id = id) }),
            tasks = normalizeUniqueIds(snapshot.tasks, { it.id }, { item, id -> item.copy(id = id) }),
            settings = normalizedSettings,
            syncEvents = normalizeUniqueIds(snapshot.syncEvents, { it.id }, { item, id -> item.copy(id = id) }),
            archivedTimetables = normalizeUniqueIds(
                snapshot.archivedTimetables,
                { it.id },
                { item, id -> item.copy(id = id) }
            )
        )
    )
}

/**
 * 全量备份 JSON 的统一入口：原文大小限制 → trim/判空 → 解码（保留 ignoreUnknownKeys 与默认值）
 * → [normalizeFullBackupSnapshot]。`inspectFullBackupJson` 与 `importFullBackupJson` 共用本函数。
 */
internal fun decodeAndNormalizeFullBackupJson(rawJson: String): Result<AppDataSnapshot> {
    if (rawJson.length > IMPORT_MAX_BACKUP_JSON_CHARS) {
        return importFailure(
            "备份文件过大（超过 ${IMPORT_MAX_BACKUP_JSON_CHARS / (1024 * 1024)} MB 上限），已拒绝读取"
        )
    }
    val cleaned = rawJson.trim()
    if (cleaned.isEmpty()) return importFailure("备份文件为空")
    val decoded = try {
        RepositoryJson.storage.decodeFromString(AppDataSnapshot.serializer(), cleaned)
    } catch (e: Exception) {
        return importFailure("备份文件格式无效：${e.message ?: "解析失败"}")
    }
    return normalizeFullBackupSnapshot(decoded)
}
