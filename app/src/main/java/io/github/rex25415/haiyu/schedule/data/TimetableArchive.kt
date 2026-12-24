package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.ArchivedTimetable
import java.time.DayOfWeek
import java.time.LocalDate

/** 最多保留的历史学期数量；超出时淘汰 savedAtMs 最旧的档案。 */
internal const val MAX_ARCHIVED_TIMETABLES = 16

/**
 * 旧快照是否包含值得留存的历史学期内容：
 * - 至少有一门教务基线课程、或实践环节、或非示例的教务考试（纯手工课/纯手工考试不算）；
 * - 示例课表（仅以持久化标记 `demoDataActive` 判定，与 r11 C1/C2 的 `HaiyuAppSupport.isDemoSchedule` 一致）
 *   一律不档案。`academicYearLabel` 是用户可编辑字段，不再由「…示例课表」文本推断示例态：真实用户把学期改名
 *   含该文本时仍照常归档。权衡：旧版没有 `demoDataActive` 字段的示例快照升级后不再被标签抑制（只影响
 *   历史课表归档/调课动态这类非破坏性记录，不会删除或清空任何数据；与 C5/r11 政策一致，属有意取舍）；
 * - 分享码导入的同班课表基线（D1：`importedShareBaseline`）不是本机旧学期教务数据，一律不档案。
 */
internal fun AppDataSnapshot.hasArchivableTimetable(): Boolean {
    if (settings.demoDataActive) return false
    if (settings.importedShareBaseline) return false
    val hasSyncedCourse = courses.any { !it.isManual }
    val hasPractice = practiceCourses.isNotEmpty()
    val hasSyncedExam = exams.any { !it.isManual && !it.isDemo }
    return hasSyncedCourse || hasPractice || hasSyncedExam
}

private fun normalizeArchiveAnchor(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        LocalDate.parse(trimmed).with(DayOfWeek.MONDAY).toString()
    } catch (_: Exception) {
        trimmed
    }
}

/**
 * 判断两个历史档案是否指向同一学期（用于去重）：
 * - 两边都有学年/学期代码时以代码为准（最可靠）；
 * - 否则回退比较学年学期标签（两边都非空时）；
 * - 标签也不足时再回退比较开学日期（归一化到周一）。
 * 这样旧数据（没有 yearCode/semesterCode）与后来带代码的同一学期档案可以正确合并。
 */
internal fun sameArchivedSemester(a: ArchivedTimetable, b: ArchivedTimetable): Boolean {
    val aHasCodes = a.yearCode.isNotBlank() && a.semesterCode.isNotBlank()
    val bHasCodes = b.yearCode.isNotBlank() && b.semesterCode.isNotBlank()
    if (aHasCodes && bHasCodes) {
        return a.yearCode.trim() == b.yearCode.trim() && a.semesterCode.trim() == b.semesterCode.trim()
    }
    if (a.academicYearLabel.isNotBlank() && b.academicYearLabel.isNotBlank() &&
        a.academicYearLabel.trim() == b.academicYearLabel.trim()
    ) {
        return true
    }
    val aAnchor = normalizeArchiveAnchor(a.semesterStartDate)
    val bAnchor = normalizeArchiveAnchor(b.semesterStartDate)
    return aAnchor.isNotEmpty() && aAnchor == bAnchor
}

/**
 * 纯函数：如果这次课表同步是一次真实的学期切换，并且旧快照里有可留存的历史课表/实践/考试，
 * 就为**旧学期**生成一份只读档案（在替换课表之前调用）。
 *
 * - 首次同步（旧数据为空）、示例课表、仅有手工课/手工考试的旧数据：返回 null；
 * - 档案的 `courses` 是旧学期提交前的 effective 课表（已包含单周调课/调休的应用结果），
 *   同时保留旧 `courseWeekMoves`、`practiceCourses`、`exams`、校区、开学日、总周数、lastSyncTime；
 * - 档案时间使用调用方传入的 `nowMs`（与同步时间一致，便于测试）。
 */
internal fun buildArchiveOnTermSwitch(
    previous: AppDataSnapshot,
    nextSettings: AppSettings,
    nowMs: Long
): ArchivedTimetable? {
    if (nowMs <= 0L) return null
    if (!didTermSwitch(previous.settings, nextSettings)) return null
    if (!previous.hasArchivableTimetable()) return null
    val old = previous.settings
    return ArchivedTimetable(
        id = "archive-$nowMs",
        yearCode = old.lastSyncYearCode.trim(),
        semesterCode = old.lastSyncSemesterCode.trim(),
        academicYearLabel = old.academicYearLabel.trim(),
        savedAtMs = nowMs,
        lastSyncTime = old.lastSyncTime,
        semesterStartDate = old.semesterStartDate,
        totalWeeks = old.totalWeeks.coerceIn(1, 30),
        campus = old.campus,
        courses = previous.courses,
        practiceCourses = previous.practiceCourses,
        exams = previous.exams,
        courseWeekMoves = old.courseWeekMoves
    )
}

/**
 * 纯函数：把新档案并入历史列表。
 * - 与 archive 同一学期的旧档案被替换（同一学期 key 不重复），新档案置前；
 * - 结果按 savedAtMs 倒序（时间相同则新档案在前），并清理已有列表里的同学期重复项；
 * - 最多保留 [maxCount] 个学期，超出时淘汰最旧的。
 */
internal fun upsertArchivedTimetable(
    existing: List<ArchivedTimetable>,
    archive: ArchivedTimetable,
    maxCount: Int = MAX_ARCHIVED_TIMETABLES
): List<ArchivedTimetable> {
    if (maxCount <= 0) return emptyList()
    val withoutSame = existing.filterNot { sameArchivedSemester(it, archive) }
    val ordered = (listOf(archive) + withoutSame).sortedByDescending { it.savedAtMs }
    val kept = ArrayList<ArchivedTimetable>(ordered.size)
    for (item in ordered) {
        if (kept.size >= maxCount) break
        // 顺便清理旧列表里可能残留的同学期重复项（保留 savedAtMs 最新的一条）
        if (kept.none { sameArchivedSemester(it, item) }) kept.add(item)
    }
    return kept
}

/**
 * 纯函数：恢复全量备份时如何对待历史档案。
 * 旧版本备份没有 `archivedTimetables` 字段（解码为空列表）：保留本机已有档案，不清空；
 * 备份里带有档案：采用备份里的档案（跟随备份恢复到迁移时的状态）。
 */
internal fun resolveArchivedTimetablesForRestore(
    currentArchives: List<ArchivedTimetable>,
    backupArchives: List<ArchivedTimetable>
): List<ArchivedTimetable> = if (backupArchives.isNotEmpty()) backupArchives else currentArchives

/**
 * 档案展示用学期标签：优先 academicYearLabel；缺省时用学年/学期代码拼；再缺省用开学日；最后兜底「未命名学期」。
 */
internal fun ArchivedTimetable.archiveTermDisplayLabel(): String {
    val label = academicYearLabel.trim()
    if (label.isNotEmpty()) return label
    val year = yearCode.trim()
    val sem = semesterCode.trim()
    if (year.isNotEmpty() || sem.isNotEmpty()) {
        val semText = if (sem.isNotEmpty()) {
            if (sem.all { it.isDigit() }) "第${sem}学期" else sem
        } else ""
        return listOf(year, semText).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    val start = semesterStartDate.trim()
    if (start.isNotEmpty()) return "$start 开学"
    return "未命名学期"
}
