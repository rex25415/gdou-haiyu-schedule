package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle
import io.github.rex25415.haiyu.schedule.model.TodoTaskItem
import java.util.UUID

/**
 * 同步课表时按「同名同节次」优先、同名笔记/考勤兜底继承用户本地字段（笔记、考勤、课程备注等）。
 *
 * 同名兜底只在候选全局唯一时生效：同一门课一周多节（如周一 1-2 节与周三 3-4 节）在本地是两条同名
 * 非手工记录，其中一条换节次后无法判断它对应哪条旧记录；此时不猜、不回填，保留本次同步自己的字段，
 * 避免把另一节的笔记/考勤错配、覆盖或复制过来。
 */
internal fun mergeSyncedCourseMetadata(
    previousCourses: List<CourseItem>,
    syncedCourses: List<CourseItem>
): List<CourseItem> {
    val nonManualPrev = previousCourses.filterNot { it.isManual }
    val prevBySlot = nonManualPrev.associateBy {
        "${it.name.trim()}|${it.dayOfWeek}|${it.startSection}|${it.endSection}"
    }
    // 以全部非手工旧课按名分组：同名多条（无论另一条是否带过记录）都视为歧义，整组放弃按名回退；
    // 仅当同名课程全局只剩一条且它带笔记/考勤时才允许进入映射。
    val prevByName = nonManualPrev
        .groupBy { it.name.trim() }
        .mapNotNull { (name, candidates) ->
            val only = candidates.singleOrNull() ?: return@mapNotNull null
            if (only.note.isNotBlank() || only.absenceCount > 0 || only.bonusCount > 0) name to only else null
        }
        .toMap()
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
 * - 先经 [normalizeScheduleShareBundle] 再校验/规范化一次（[parseScheduleShareCode] 已校验过时是幂等的），
 *   直接以脏 bundle 调用也不会把越界周次/节次/非法日期写进状态：校验失败时原样返回 [current]（不修改任何数据）；
 * - 新分享码带 courseWeekMoves：副本的 rescheduleMoveId 保留，接收方下次同步自己的教务后仍能重建调课；
 * - 旧分享码（v3.7.1 及更早）只有已应用的课程、没有 moves：悬空的 rescheduleMoveId 清空，
 *   副本按普通手工单周课保留（向后兼容，不会再被同步丢掉）；
 * - 分享码里的课程 id 一律重新生成 UUID（不信任外部 id）；move 作用域按导入学期补齐；
 * - 导入整体替换课程与当前学期的覆盖记录（由 UI 在调用前确认覆盖）。
 */
internal fun applyScheduleShareBundle(
    current: AppDataSnapshot,
    bundle: ScheduleShareBundle
): AppDataSnapshot {
    // 校验失败的脏 bundle 不写入任何数据（生产入口 parseScheduleShareCode 已先行返回带原因的 Result.failure）。
    val normalized = normalizeScheduleShareBundle(bundle).getOrElse { return current }
    val effectiveStartDate = normalized.semesterStartDate.ifBlank { current.settings.semesterStartDate }
    // 分享码里的学期作用域字段不可信（规范化已清空）；导入后用「接收方当前学年学期代码 + 本次导入的开学日」
    // 重建作用域，这样之后同步修正开学日仍按代码归属同一学期，不会把调课误归到其他学期（IR-09）。
    val currentScope = current.settings.termScope()
    val importedMoves = normalized.courseWeekMoves
        .distinctBy { it.id }
        .map { move ->
            move.copy(
                scopeYearCode = currentScope.yearCode,
                scopeSemesterCode = currentScope.semesterCode,
                scopeSemesterStartDate = effectiveStartDate.trim()
            )
        }
    val validMoveIds = importedMoves.map { it.id }.toSet()
    val importedCourses = assignStableCourseColors(
        normalized.courses.map { course ->
            val validMoveId = course.rescheduleMoveId.takeIf { it.isNotBlank() && it in validMoveIds }.orEmpty()
            course.copy(id = UUID.randomUUID().toString(), rescheduleMoveId = validMoveId)
        }
    )
    // D2：示例态导入真实同学课表后 demoDataActive 即关闭（提醒/简报/小组件的示例抑制随之解除），
    // 若不同步清掉示例态残留的示例 DDL/成绩/考试，它们会以普通真实记录继续展示、统计并参与 DDL 提醒。
    // 只按 isDemo 标记清理示例项：示例态期间真实同步进来的非示例成绩/考试/DDL/等级考与模拟成绩全部保留。
    val wasDemoState = current.settings.demoDataActive
    return current.copy(
        courses = importedCourses,
        tasks = if (wasDemoState) current.tasks.filterNot { it.isDemo } else current.tasks,
        grades = if (wasDemoState) current.grades.filterNot { it.isDemo } else current.grades,
        exams = if (wasDemoState) current.exams.filterNot { it.isDemo } else current.exams,
        settings = current.settings.copy(
            campus = normalized.campus,
            semesterStartDate = effectiveStartDate,
            totalWeeks = normalized.totalWeeks.coerceIn(IMPORT_MIN_TOTAL_WEEKS, IMPORT_MAX_TOTAL_WEEKS),
            academicYearLabel = normalized.academicYearLabel.ifBlank { current.settings.academicYearLabel },
            courseWeekMoves = importedMoves,
            // 导入的是真实同学的课表（非示例态）；清掉任何残留的示例标记，避免出现「退出示例」误清导入数据。
            demoDataActive = false,
            // D1：导入的是别人的课表基线而非本机教务同步结果。首次真实同步时视为「首次同步」：
            // 不把「同学课表 → 自己课表」的差异记成调课动态，跨学期也不把导入课表归档；
            // 首次同步成功落库时由 replaceSyncedCourses 在同一 persist 内清回 false。
            importedShareBaseline = true
        ),
        // 导入的是别人的课表，不是本机同步历史；清空旧的“调课动态”，避免把两段无关课表的差异混进历史
        syncEvents = emptyList()
    )
}

/**
 * 批量覆盖（加载示例 / 清空学术数据）前是否应写单槽撤销快照：
 * 处于示例态时不写——保留「加载示例」之前留下的真实数据撤销槽，避免再次加载示例或「退出示例」清空时
 * 用示例数据覆盖它。非示例态保持原行为（每次批量覆盖前正常滚动写入）。
 */
internal fun shouldSaveUndoSnapshotBeforeBulkOverwrite(current: AppDataSnapshot): Boolean =
    !current.settings.demoDataActive

/** 把学期标签/开学日/总周数复位为推断默认值（退出示例与清空示例态的学期共用，避免残留「…示例课表」标签）。 */
private fun AppSettings.withDefaultTerm(
    defaultLabel: String,
    defaultStartDate: String,
    defaultTotalWeeks: Int
): AppSettings = copy(
    academicYearLabel = defaultLabel,
    semesterStartDate = defaultStartDate,
    totalWeeks = defaultTotalWeeks.coerceIn(IMPORT_MIN_TOTAL_WEEKS, IMPORT_MAX_TOTAL_WEEKS)
)

/**
 * 「退出示例课表」的纯状态迁移（[AppRepository.exitDemoData] 的状态部分，单次 persist 落库）：
 * - 只在示例态（[AppSettings.demoDataActive]）生效；真实态/已退出状态原样返回（幂等，绝不误清真实数据）；
 * - 清掉示例课程与带 `isDemo` 标记的示例成绩/考试/DDL；示例态期间通过教务「仅成绩 / 仅考试」同步落库的
 *   真实非示例成绩、考试、DDL、等级考（以及实践课）一律保留——第 10 轮 F3「部分同步保留示例态」后，
 *   真实成绩/考试可能与示例课程并存，退出示例不得把它们连带清空；
 * - 用户在示例态里手动添加的课程（`isManual` 且未带单周调课副本）也是自己的真实课表，退出示例一并保留
 *   （Critic C1：旧实现 `courses = emptyList()` 会连它一起静默删除）；
 * - 清空调课覆盖、调课动态与历史学期档案（示例态本就没有真实档案），关闭 demoDataActive / importedShareBaseline；
 * - 学期名称、开学日、总周数复位为调用方传入的推断默认值，避免空欢迎页残留「…示例课表」标签。
 */
internal fun planExitDemoData(
    current: AppDataSnapshot,
    defaultLabel: String,
    defaultStartDate: String,
    defaultTotalWeeks: Int
): AppDataSnapshot {
    if (!current.settings.demoDataActive) return current
    return current.copy(
        courses = current.courses.filter { it.isManual && it.rescheduleMoveId.isBlank() },
        grades = current.grades.filterNot { it.isDemo },
        exams = current.exams.filterNot { it.isDemo },
        tasks = current.tasks.filterNot { it.isDemo },
        settings = current.settings.copy(
            courseWeekMoves = emptyList(),
            demoDataActive = false,
            importedShareBaseline = false
        ).withDefaultTerm(defaultLabel, defaultStartDate, defaultTotalWeeks),
        syncEvents = emptyList(),
        archivedTimetables = emptyList()
    )
}

/**
 * 「清空本地学术数据」的纯状态迁移（[AppRepository.clearAllAcademicData] 的状态部分，单次 persist 落库）：
 * 清空课程/实践课/成绩/等级考/考试/DDL/调课覆盖/调课动态/历史学期档案，并关闭 demoDataActive / importedShareBaseline。
 *
 * 学期复位与退出示例统一（可选 P3）：清空前若是示例态（demoDataActive，或旧版 `…示例课表` 标签兜底），
 * 同时把学期标签/开学日/总周数复位为默认值。否则清空后 demoDataActive=false 但 label 仍残留「…示例课表」，
 * SyncChangeHistory / TimetableArchive 的旧标签兜底会把之后首次真实同步当成示例（不记动态、不归档），
 * 空欢迎页头部也会继续显示示例标签。
 * 真实态（非示例学期）保持原有行为：只清数据，不动用户自定义的学期标签/开学日/总周数。
 */
internal fun planClearAllAcademicData(
    current: AppDataSnapshot,
    defaultLabel: String,
    defaultStartDate: String,
    defaultTotalWeeks: Int
): AppDataSnapshot {
    val resetDemoTerm = current.settings.demoDataActive || isLegacyDemoScheduleLabel(current.settings.academicYearLabel)
    val clearedSettings = current.settings.copy(
        courseWeekMoves = emptyList(),
        demoDataActive = false,
        importedShareBaseline = false
    )
    return current.copy(
        courses = emptyList(),
        practiceCourses = emptyList(),
        grades = emptyList(),
        levelExams = emptyList(),
        exams = emptyList(),
        tasks = emptyList(),
        settings = if (resetDemoTerm) {
            clearedSettings.withDefaultTerm(defaultLabel, defaultStartDate, defaultTotalWeeks)
        } else {
            clearedSettings
        },
        syncEvents = emptyList(),
        // 清空学业数据时一并清掉历史学期档案与官方学分审计缓存；操作前的自动快照（saveSafetySnapshot）可撤销恢复
        archivedTimetables = emptyList(),
        officialCreditAudit = null
    )
}

/** [planReplaceSyncedCourses] 的纯计算结果：下一次快照、检测到的校区，以及是否抑制紧随其后的考试历史。 */
internal data class ReplaceSyncedCoursesPlan(
    val snapshot: AppDataSnapshot,
    val detectedCampus: GdouCampus?,
    val suppressExamHistoryForTermSwitch: Boolean
)

/**
 * 纯函数：计算一次成功课表同步后要持久化的完整快照（与 `AppRepository.replaceSyncedCourses` 的全部状态语义一致）。
 * 不读写磁盘、不读取系统时钟（`nowLabel` / `syncEpochMs` 由调用方传入），便于 JVM 单测串起
 * 「导入分享码 → 首次同步 → 第二次同步」的连续状态。
 *
 * - 调课动态 / 历史学期的判定读取 [current]（同步前状态）：导入基线后的首次同步不会产生
 *   「同学课表 → 自己课表」差异事件，也不会把导入课表归档；
 * - 本次生成的 settings 把 `demoDataActive` 与 `importedShareBaseline` 一起清为 false（同一快照/同一 persist），
 *   因此下一次同步起恢复真实的差异检测与学期归档；
 * - 手工课原样保留，单周调课副本按最新教务基线重建，示例任务/成绩/考试在真实同步后清理。
 */
internal fun planReplaceSyncedCourses(
    current: AppDataSnapshot,
    courses: List<CourseItem>,
    semesterStartDate: String?,
    totalWeeks: Int?,
    academicYearLabel: String?,
    yearCode: String?,
    semesterCode: String?,
    detectedCampusId: String?,
    practiceCourses: List<PracticeCourseItem>,
    syncEpochMs: Long,
    nowLabel: String
): ReplaceSyncedCoursesPlan {
    // 只保留用户自己添加的 manual 课；周次覆盖生成的单周副本会按最新教务基线重建
    val manualCourses = current.courses.filter { it.isManual && it.rescheduleMoveId.isBlank() }
    // Preserve user's local notes & attendance counts across re-syncs!
    val mergedCourses = mergeSyncedCourseMetadata(current.courses, courses)
    val detectedCampus = GdouCampus.fromIdOrNull(detectedCampusId)
    // 先走真实课表同步的统一设置迁移（推进总同步时间与课表新鲜度 lastCoursesSyncEpochMs、清示例态），
    // 再覆盖本次同步到的学期/校区字段，并清掉分享码导入基线标记（D1：只影响紧接着的首次同步）。
    val nextSettings = applySyncedCoursesSettings(current.settings, nowLabel, syncEpochMs).copy(
        campus = detectedCampus ?: current.settings.campus,
        semesterStartDate = semesterStartDate?.takeIf { it.isNotBlank() } ?: current.settings.semesterStartDate,
        totalWeeks = (totalWeeks ?: current.settings.totalWeeks).coerceIn(1, 30),
        academicYearLabel = academicYearLabel?.takeIf { it.isNotBlank() } ?: current.settings.academicYearLabel,
        lastSyncYearCode = yearCode?.takeIf { it.isNotBlank() } ?: current.settings.lastSyncYearCode,
        lastSyncSemesterCode = semesterCode?.takeIf { it.isNotBlank() } ?: current.settings.lastSyncSemesterCode,
        importedShareBaseline = false
    )
    // 覆盖记录绑定学年/学期：只应用当前学期的记录，其他学期的原样保留（切回去仍可重建，不再被裁剪）
    val termScope = nextSettings.termScope()
    val (applicableMoves, otherTermMoves) = partitionCourseWeekMovesForTerm(
        current.settings.courseWeekMoves,
        termScope
    )
    val moveApplied = applyCourseWeekMoves(mergedCourses, applicableMoves)
    val coloredCourses = assignStableCourseColors(moveApplied.syncedCourses + moveApplied.generatedCourses)
    val retainedMoves = otherTermMoves + moveApplied.activeMoves + moveApplied.inactiveMoves
    val nextCourses = coloredCourses + manualCourses
    // 「调课动态」：比较提交前的 effective 课表与本次提交后的新 effective 课表（覆盖副本与手工课不参与噪音检测）
    val suppressExamHistory = isTermSwitchForCourses(current, nextSettings)
    val courseHistoryEvent = buildCourseSyncHistoryEvent(
        previous = current,
        nextCourses = nextCourses,
        nextSettings = nextSettings,
        epochMs = syncEpochMs,
        nextPracticeCount = practiceCourses.size
    )
    val nextSyncEvents = if (courseHistoryEvent != null) {
        appendSyncHistoryEvent(current.syncEvents, courseHistoryEvent)
    } else current.syncEvents
    // 「历史学期课表」：真实切学期且旧课表有非示例/非纯手工内容时，先把旧学期 effective 课表留档再覆盖
    val archiveOnTermSwitch = buildArchiveOnTermSwitch(
        previous = current,
        nextSettings = nextSettings,
        nowMs = syncEpochMs
    )
    val nextArchivedTimetables = if (archiveOnTermSwitch != null) {
        upsertArchivedTimetable(current.archivedTimetables, archiveOnTermSwitch)
    } else current.archivedTimetables
    // Automatically clean up leftover demo tasks / demo grades / demo exams once real courses are synced!
    // D4/Critic C2：只有同步前 `demoDataActive=true`（用户确实加载过示例）才按旧版启发式清理残留示例项；
    // 绝不能用可被用户编辑的学期名（如改成“2026-2027 示例课表”）触发启发式删除真实 DDL/成绩/考试。
    // 显式 `isDemo` 标记（用户无法通过 UI 设置）在任何状态都只代表示例项，可安全清理。
    val wasDemoState = current.settings.demoDataActive
    val cleanedTasks = if (wasDemoState) current.tasks.filterNot { isLegacyOrFlaggedDemoTask(it) } else current.tasks.filterNot { it.isDemo }
    val cleanedGrades = if (wasDemoState) current.grades.filterNot { isLegacyOrFlaggedDemoGrade(it) } else current.grades.filterNot { it.isDemo }
    val cleanedExams = if (wasDemoState) current.exams.filterNot { isLegacyOrFlaggedDemoExam(it) } else current.exams.filterNot { it.isDemo }
    return ReplaceSyncedCoursesPlan(
        snapshot = current.copy(
            courses = nextCourses,
            practiceCourses = practiceCourses,
            tasks = cleanedTasks,
            grades = cleanedGrades,
            exams = cleanedExams,
            settings = nextSettings.copy(courseWeekMoves = retainedMoves),
            syncEvents = nextSyncEvents,
            archivedTimetables = nextArchivedTimetables
        ),
        detectedCampus = detectedCampus,
        suppressExamHistoryForTermSwitch = suppressExamHistory
    )
}

/**
 * 旧版示例课表的学年标签兜底：旧版 `loadDemoData` 固定写成 `…示例课表`（无 demoDataActive 字段的旧快照）。
 * 仅用于清空数据时复位历史学期名（非破坏性的标签清理）；**不得**用于同步清理/退示例/备份门控等
 * 会删除或拒绝用户数据的判定——`academicYearLabel` 是用户可编辑字段（Critic C2）。
 */
internal fun isLegacyDemoScheduleLabel(label: String): Boolean = label.contains("示例课表")

/** 历史兼容的示例态判定（含旧版 `…示例课表` 标签兜底）；不得作为删除/拒绝真实数据的门控（见 Critic C2）。 */
internal fun isDemoScheduleState(settings: AppSettings): Boolean =
    settings.demoDataActive || isLegacyDemoScheduleLabel(settings.academicYearLabel)

/** 真实课表同步后清理残留的示例任务（从 AppRepository 抽出为纯函数，供同步计划与单测复用）。 */
internal fun isLegacyOrFlaggedDemoTask(t: TodoTaskItem): Boolean {
    if (t.isDemo) return true
    return t.note.startsWith("示例：") ||
        (t.title == "高数第 5 章课后习题" && t.courseName == "高等数学A(上)") ||
        (t.title == "数据结构实验报告（链表与栈）" && t.courseName == "数据结构与算法实验")
}

/** 真实课表同步后清理残留的示例成绩。 */
internal fun isLegacyOrFlaggedDemoGrade(g: GradeItem): Boolean {
    if (g.isDemo) return true
    if (g.isSimulated) return false
    return (g.courseName == "线性代数" && g.teacher == "王启明" && g.score == "91") ||
        (g.courseName == "C语言程序设计" && g.teacher == "林海涛" && g.score == "95") ||
        (g.courseName == "大学物理B" && g.teacher == "赵志远" && g.score == "84")
}

/** 真实课表同步后清理残留的示例考试。 */
internal fun isLegacyOrFlaggedDemoExam(e: ExamItem): Boolean {
    if (e.isDemo) return true
    return e.courseName.contains("[示例]")
}
