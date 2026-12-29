package io.github.rex25415.haiyu.schedule.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

@Serializable
enum class GdouCampus(val id: String, val label: String, val shortDesc: String) {
    HUGUANG("huguang", "湖光校区", "广学楼/明德楼 3-4节 10:05-11:35，7-8节 16:25-17:50；其余教学楼按常规作息"),
    HAIBIN("haibin", "海滨校区", "实验楼/实+房号/球场与方位场地 3-4节 10:05-11:35，7-8节 16:25-17:50"),
    YANGJIANG("yangjiang", "阳江校区", "慎思楼 3-4节 10:25-12:00，非慎思楼 3-4节 10:10-11:40；全校区 7-8节 16:20-17:55");

    companion object {
        fun fromIdOrNull(id: String?): GdouCampus? = entries.firstOrNull {
            it.id.equals(id?.trim(), ignoreCase = true)
        }
    }
}

@Serializable
enum class AppThemePalette(val id: String, val label: String, val desc: String) {
    HAIYU_MINT("mint", "海屿薄荷青", "清爽护眼海洋薄荷绿"),
    DEEP_OCEAN("ocean", "深海蔚蓝", "广海经典海浪科技蓝"),
    SUNSET_AMBER("amber", "霞海日落", "温暖活力湛阳晚霞橙")
}

@Serializable
enum class DarkModeOption(val id: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色模式"),
    DARK("dark", "深色模式")
}

@Serializable
enum class GridRowDensity(val id: String, val label: String, val baseRowDp: Float, val breakGapDp: Float) {
    COMPACT("compact", "紧凑一屏", 48f, 14f),
    STANDARD("standard", "标准舒适", 60f, 16f),
    COMFORTABLE("comfortable", "宽松大字", 72f, 18f)
}

@Serializable
data class TimeSlot(
    val number: Int,
    val startTime: String,
    val endTime: String
)

@Serializable
data class CourseItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val dayOfWeek: Int, // 1 = Monday .. 7 = Sunday
    val startSection: Int,
    val endSection: Int,
    val weeks: List<Int>,
    val colorIndex: Int = -1,
    val credit: String = "",
    val courseType: String = "", // 必修 / 限选 / 任选
    val examMethod: String = "", // 考试 / 考查
    val classGroup: String = "", // 教学班名称
    val totalHours: String = "", // 总学时
    val note: String = "",
    val absenceCount: Int = 0,
    val bonusCount: Int = 0,
    val customStartTime: String? = null,
    val customEndTime: String? = null,
    val isManual: Boolean = false,
    // 由单周调课/调休覆盖生成的副本会带上归属的 CourseWeekMove.id；用户自己加的 manual 课保持为空
    val rescheduleMoveId: String = "",
    /** 教务课表原始学时组成（kcxszc，如「讲课:32,实验:16」）；旧快照缺省为空 */
    val hourBreakdown: String = "",
    /** 教学班选课人数（xkrs）；旧快照缺省为空 */
    val enrolledCount: String = "",
    /** 是否专业核心课（zyhxkcbj == "1" / "是"）；旧快照缺省为 false */
    val isMajorCore: Boolean = false
)

@Serializable
data class PracticeCourseItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val weeksText: String = "",
    val weeks: List<Int> = emptyList(),
    val credit: String = "",
    val courseType: String = "实践环节",
    val note: String = ""
)

@Serializable
data class GradeItem(
    val id: String = UUID.randomUUID().toString(),
    val academicYear: String, // e.g. "2025-2026"
    val semester: String,     // e.g. "第一学期" or "第二学期"
    val courseName: String,
    val score: String,        // e.g. "92" or "优秀"
    val gradePoint: Double,   // e.g. 4.2
    val credit: Double,       // e.g. 3.0
    val courseType: String = "", // 必修 / 选修 / 公选
    val examNature: String = "正常考试",
    val teacher: String = "",
    val breakdown: String = "", // 平时/实验/期末分项明细
    val userMemo: String = "", // 用户手写备注，仅本地保存，每次同步只保留/回填，不被教务分项覆盖
    val isSimulated: Boolean = false,
    val isDemo: Boolean = false,
    /**
     * 迁移期暂存：v3.7.0 及更早版本把用户手写备忘直接存进 breakdown，升级时把旧值快照到这里。
     * 下次成功同步时若 fresh.breakdown 与它不同且它不像教务生成格式，就把旧值回填进 userMemo；随后清空。
     */
    val legacyBreakdown: String = "",
    /** 教务教学班 ID（jxb_id），用于按需查询单科平时/期末分项明细与占比；旧快照缺省为空 */
    val jxbId: String = "",
    /** 教务学年代码（xnm，如 "2026"）；旧快照缺省为空 */
    val xnmCode: String = "",
    /** 教务学期代码（xqm，如 "3" / "12"）；旧快照缺省为空 */
    val xqmCode: String = "",
    /** 教务成绩提交/发布时间（tjsj）；旧快照缺省为空 */
    val submitTime: String = "",
    /** 开课学院（kkbmmc）；旧快照缺省为空 */
    val college: String = "",
    /** 考核方式（khfsmc，如「考试」/「考查」）；旧快照缺省为空 */
    val examMethod: String = ""
)

@Serializable
data class LevelExamItem(
    val id: String = UUID.randomUUID().toString(),
    val examName: String,
    val score: String,
    val examDate: String = "",
    val detail: String = ""
)

@Serializable
data class GraduationCreditTargets(
    val totalRequired: Double = 160.0,
    val compulsoryRequired: Double = 105.0,
    val electiveRequired: Double = 30.0,
    val generalRequired: Double = 10.0,
    val practiceRequired: Double = 15.0
)

/**
 * 广海正方「学生学业情况查询」（xsxyqk_cxXsxyqkIndex）解析出的官方培养方案学分模块。
 * 纯本地保存、只读展示；旧备份/快照不含此字段时按 null 安全反序列化。
 */
@Serializable
data class OfficialCreditModule(
    val id: String = "",
    val parentId: String = "",
    val name: String = "",
    val requiredCredits: Double = 0.0,
    val earnedCredits: Double = 0.0,
    val remainingCredits: Double = 0.0,
    val passed: Boolean = false
)

@Serializable
data class OfficialCreditAuditSnapshot(
    val fetchedAtMs: Long = 0L,
    val modules: List<OfficialCreditModule> = emptyList()
)

@Serializable
data class EmptyClassroomItem(
    val roomName: String,
    val building: String = "",
    val roomType: String = "",
    val seats: String = "",
    val campus: String = ""
)

data class ClassroomSlotStatus(
    val startSection: Int,
    val endSection: Int,
    val isFree: Boolean,
    val matchedRoomName: String = "",
    val seats: String = "",
    val roomType: String = ""
)

data class ClassroomDaySchedule(
    val campus: GdouCampus,
    val building: String,
    val roomName: String,
    val weekNumber: Int,
    val dayOfWeek: Int,
    val seats: String = "",
    val roomType: String = "",
    val slots: List<ClassroomSlotStatus> = emptyList(),
    val siblingEmptyRooms: List<EmptyClassroomItem> = emptyList()
)

@Serializable
data class ExamItem(
    val id: String = UUID.randomUUID().toString(),
    val academicYear: String = "",
    val semester: String = "",
    val courseName: String,
    val examTimeRaw: String,  // e.g. "2026-12-28(09:00-11:00)"
    val location: String = "",
    val seatNumber: String = "",
    val examType: String = "期末考试",
    val campus: String = "",
    val isManual: Boolean = false,
    val isDemo: Boolean = false,
    val isPinned: Boolean = false
)

@Serializable
data class TodoTaskItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val courseName: String = "",
    val dueDate: String = "", // yyyy-MM-dd
    val isDone: Boolean = false,
    val note: String = "",
    val isDemo: Boolean = false,
    /** 可选截止时间 HH:mm（24 小时制）；空串 = 旧行为，只按日期处理。 */
    val dueTime: String = "",
    /** 0 普通 / 1 重要 / 2 紧急。 */
    val priority: Int = 0,
    /**
     * -1 沿用旧默认提醒（前晚 20:00 + 当天 09:00）；-2 不提醒；
     * >=0 表示在截止日期（加有效 dueTime，空/非法时按当天 09:00）前 N 分钟提醒。
     */
    val reminderMinutesBefore: Int = -1
) {
    companion object {
        const val PRIORITY_NORMAL = 0
        const val PRIORITY_IMPORTANT = 1
        const val PRIORITY_URGENT = 2

        const val REMINDER_LEGACY_DEFAULT = -1
        const val REMINDER_NONE = -2
    }
}

/**
 * 本地单周调课 / 调休的持久化覆盖记录。
 * 教务课表始终作为 immutable 基线；applyCourseWeekMoves() 在每次同步后按这份记录
 * 抑制原周次并生成调整后的单周副本，避免「同步后原课又回来」。
 */
@Serializable
data class CourseWeekMove(
    val id: String = UUID.randomUUID().toString(),
    val sourceName: String,
    val sourceDayOfWeek: Int,
    val sourceStartSection: Int,
    val sourceEndSection: Int,
    val sourceWeek: Int,
    val targetWeek: Int = sourceWeek,
    val targetDayOfWeek: Int,
    val targetStartSection: Int,
    val targetEndSection: Int,
    val targetLocation: String = "",
    val noteSuffix: String = "",
    /** 副本显示名称覆盖；空串表示沿用教务基线课程名 */
    val targetName: String = "",
    /** 副本教师覆盖；空串表示沿用教务基线教师 */
    val targetTeacher: String = "",
    /** 副本完整备注覆盖；null 表示自动生成（基线备注 + noteSuffix），空串表示用户明确清空 */
    val targetNote: String? = null,
    /** 所属学年/学期作用域（旧数据为空，迁移时按当时 settings 补齐） */
    val scopeYearCode: String = "",
    val scopeSemesterCode: String = "",
    val scopeSemesterStartDate: String = ""
)

@Serializable
data class AppSettings(
    val campus: GdouCampus = GdouCampus.HUGUANG,
    val themePalette: AppThemePalette = AppThemePalette.HAIYU_MINT,
    val darkMode: DarkModeOption = DarkModeOption.SYSTEM,
    val semesterStartDate: String = "2026-08-31", // yyyy-MM-dd (Week 1 Monday)
    val totalWeeks: Int = 20,
    val academicYearLabel: String = "2026-2027 第一学期",
    val lastSyncYearCode: String = "",
    val lastSyncSemesterCode: String = "",
    /**
     * 是否在周网格空闲时段用安静虚线预览其他周次的课程。
     *
     * v5 "Quiet Week" 起默认 false：首页先让本周（今天）说话，只有用户主动切换为「含其他周」才显示预览。
     * 旧数据（settingsVersion < 4）由 migrateAppSnapshot 一次性迁移为 false；已经是 v4 的数据保留用户选择。
     */
    val showNonCurrentWeekCourses: Boolean = false,
    val showWeekend: Boolean = true,
    val settingsVersion: Int = 0,
    val reminderEnabled: Boolean = false,
    val reminderMinutesBefore: Int = 15,
    val lastSyncTime: String = "",
    val preferOffCampusChannel: Boolean = true,
    val preferLegacyWfw: Boolean = false,
    val preferDesktopUa: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckEpochMs: Long = 0L,
    val ignoredUpdateVersion: String = "",
    val pinnedConflictKeys: List<String> = emptyList(),
    val scheduleBgFileName: String = "",
    val courseCardAlpha: Float = 0.92f,
    val gridRowDensity: GridRowDensity = GridRowDensity.STANDARD,
    val showExamsOnTimetable: Boolean = true,
    val compactScheduleBanner: Boolean = false,
    val legacyCleanupDismissed: Boolean = false,
    val savedPartnerName: String = "",
    val savedPartnerCode: String = "",
    val creditTargets: GraduationCreditTargets = GraduationCreditTargets(),
    val favoriteBuildings: List<String> = emptyList(),
    val favoriteClassrooms: List<String> = emptyList(),
    val receiveBetaUpdates: Boolean = false,
    /**
     * 首屏小技巧引导条是否已退场。
     * 旧数据迁移到 v4 时统一置 true（旧引导条不再常驻）；新装默认 false，首次滑周/开百宝箱/手动关闭后退场。
     */
    val dismissedScheduleTips: Boolean = false,
    val courseWeekMoves: List<CourseWeekMove> = emptyList(),
    /** 成绩隐私遮罩：开启后进入学业页先隐藏成绩/GPA，点击「本次显示」才展示 */
    val privacyShieldGrades: Boolean = false,
    /**
     * 最近一次成功落库任意同步数据（课表 / 成绩 / 考试）的总同步时刻（毫秒）；0 表示旧数据尚未记录。
     * 仅成绩/考试同步也会推进它；课表新鲜度（首页陈旧提示 / 简报首行）请使用 [effectiveCourseSyncEpochMs]。
     */
    val lastSyncEpochMs: Long = 0L,
    /** 每日 07:00 的今日课程简报通知（默认关闭，需用户显式开启） */
    val dailyBriefingEnabled: Boolean = false,
    /** 应用锁：开启后进入应用需要验证系统锁屏/生物识别 */
    val appLockEnabled: Boolean = false,
    /** 应用锁重新验证的宽限时间（分钟）：0 表示每次切回都验证，允许 0/1/5 */
    val appLockGraceMinutes: Int = 1,
    /** 防截屏/最近任务缩略图保护：开启后禁止截屏并隐藏最近任务预览 */
    val screenCaptureProtected: Boolean = false,
    /** 锁屏通知隐私：开启后锁屏上的通知隐藏课程/成绩等详情 */
    val lockScreenPrivacy: Boolean = false,
    /**
     * 桌面小组件跟随应用锁：默认开启。为 true 且 appLockEnabled 为 true 时，四款桌面小组件只渲染
     * 占位布局（“详情已隐藏”），不向 RemoteViews 写入任何课程/教师/教室/考试/DDL 详情；
     * 关闭后即使开着应用锁，桌面小组件也始终显示完整详情（给“要应用锁也要小组件”的用户出口）。
     * 旧快照没有该字段时按默认 true 解析，无需迁移写回。
     */
    val widgetFollowsAppLock: Boolean = true,
    /**
     * 示例数据标记（P1-3）：仅 `loadDemoData()` 置 true；成功同步真实课表、导入分享码、清空学业数据
     * 时置 false。课表页「退出示例」入口及清空逻辑只读此持久化布尔，**绝不由用户可编辑的学期名称推断**，
     * 避免真实数据因学期名含「示例课表」被误清空。旧快照缺字段按 false；不改变任何既有数据语义。
     */
    val demoDataActive: Boolean = false,
    /**
     * 分享码导入的课表基线标记：仅 `applyScheduleShareBundle()` 成功导入时置 true；首次真实课表同步
     * （`replaceSyncedCourses` 成功落库时在同一 persist 内）、`loadDemoData()`、`clearAllAcademicData()` 等
     * 显式归 false。导入的是同学课表而不是本机教务基线：首次同步不得把「同学课表 → 自己课表」的差异写成
     * 调课动态，也不得把导入课表当作旧学期归档。旧快照缺字段按 false，无需迁移。
     */
    val importedShareBaseline: Boolean = false,
    /** 每日课程简报的发送时刻（当天分钟数）；默认 420 = 07:00 */
    val dailyBriefingMinuteOfDay: Int = 420,
    /** 已读公告的稳定键（公告已读/新公告红点标记用），只保存 key 不保存公告正文 */
    val lastSeenNoticeKeys: List<String> = emptyList(),
    /**
     * 最近一次成功同步真实课表的时刻（毫秒）；0 表示旧数据尚未单独记录，读取时回退 [lastSyncEpochMs]。
     * 与 [lastSyncEpochMs] 解耦：仅成绩/考试同步成功只推进总同步时刻，不得推进本字段；
     * 课表陈旧判定（[io.github.rex25415.haiyu.schedule.data.AgendaBuilder.shouldShowStaleSyncWarning] /
     * `daysSinceSync`、简报首行）一律经 [effectiveCourseSyncEpochMs] 读取本字段，避免过期课表被别的模块同步伪装成新鲜。
     */
    val lastCoursesSyncEpochMs: Long = 0L
)

/**
 * 课表新鲜度所依据的「最近一次课表同步时刻」：
 * - 优先 [AppSettings.lastCoursesSyncEpochMs]；
 * - 旧数据（升级前只有总同步时间，本字段为 0）回退到 [AppSettings.lastSyncEpochMs] 保持既有提示口径；
 * - 两者都未记录（<=0）时原样返回，调用方按未知同步时间处理（不提示陈旧、不报负数天）。
 *
 * 仅成绩/考试同步后总 lastSyncEpochMs 变成「刚刚」，但本函数仍返回旧的课表同步时刻，
 * 因此首页「已 N 天未同步」提示与简报首行不会因为单模块同步而消失。
 */
fun effectiveCourseSyncEpochMs(settings: AppSettings): Long = when {
    settings.lastCoursesSyncEpochMs > 0L -> settings.lastCoursesSyncEpochMs
    settings.lastSyncEpochMs > 0L -> settings.lastSyncEpochMs
    else -> 0L
}

@Serializable
data class AppDataSnapshot(
    val courses: List<CourseItem> = emptyList(),
    val practiceCourses: List<PracticeCourseItem> = emptyList(),
    val grades: List<GradeItem> = emptyList(),
    val levelExams: List<LevelExamItem> = emptyList(),
    val exams: List<ExamItem> = emptyList(),
    val tasks: List<TodoTaskItem> = emptyList(),
    val settings: AppSettings = AppSettings(),
    /**
     * 「调课动态」历史：每次成功同步后检测到的真实课表/考试变更，按 epochMs 倒序、最新在前。
     * 旧版本备份/JSON 没有该字段时按空列表解析；由 SyncChangeHistory 的纯函数裁剪，最多保留最近 30 次事件 / 200 条明细。
     */
    val syncEvents: List<SyncHistoryEvent> = emptyList(),
    /** 历史学期课表档案（切学期同步前自动留存），只读展示；旧 JSON/备份缺省为空 */
    val archivedTimetables: List<ArchivedTimetable> = emptyList(),
    /** 官方培养方案毕业学分审计快照（用户按需从正方只读同步），旧 JSON/备份缺省为 null */
    val officialCreditAudit: OfficialCreditAuditSnapshot? = null,
    /**
     * 顶层数据结构版本（与 settings.settingsVersion 分开）：
     * 0/缺省 = 旧快照；1 = 引入 appLock/防截屏/锁屏隐私/简报时间/已读公告键等字段后的结构。
     * migrateAppSnapshot 会把它升到 SNAPSHOT_SCHEMA_VERSION；旧 JSON 缺省按 0 解析。
     */
    val schemaVersion: Int = 0
)

/**
 * 一个历史学期的只读课表快照，在切换学期同步覆盖旧课表前自动留存。
 * 课程已包含调休/单周调课的 effective 结果；另保留原始周次移动供追溯。
 */
@Serializable
data class ArchivedTimetable(
    val id: String = "",
    val yearCode: String = "",
    val semesterCode: String = "",
    val academicYearLabel: String = "",
    val savedAtMs: Long = 0L,
    val lastSyncTime: String = "",
    val semesterStartDate: String = "",
    val totalWeeks: Int = 20,
    val campus: GdouCampus = GdouCampus.HUGUANG,
    val courses: List<CourseItem> = emptyList(),
    val practiceCourses: List<PracticeCourseItem> = emptyList(),
    val exams: List<ExamItem> = emptyList(),
    val courseWeekMoves: List<CourseWeekMove> = emptyList()
)

/**
 * 单条同步变化明细（课程新增/移除/地点/时间/周次/教师，考试新增/移除/时间/地点/座位，或学期切换）。
 * kind 用字符串常量而非 enum，保证旧版本读取未来新增种类的备份时不会反序列化失败。
 */
@Serializable
data class SyncHistoryChange(
    val kind: String = "",
    /** 目标类型：course / exam / term */
    val targetType: String = "",
    /** 课程名或考试名，用于明细标题 */
    val title: String = "",
    /** 单行中文变化说明，如 “上课地点：钟海楼0203 → 科技楼301” */
    val detail: String = "",
    val before: String = "",
    val after: String = ""
)

/**
 * 一次“有变化”的同步事件：课表变化、考试变化或学期切换。
 * 纯展示数据，不含任何账号/密码信息，会随全量备份一起保存。
 */
@Serializable
data class SyncHistoryEvent(
    val id: String = "",
    /** 服务端/本机完成这次同步的时刻（毫秒），UI 按它倒序展示 */
    val epochMs: Long = 0L,
    /** 来源：course / exam / term（见 SyncEventKinds） */
    val kind: String = "",
    val termLabel: String = "",
    val yearCode: String = "",
    val semesterCode: String = "",
    /** 一句话摘要，如 “发现 2 项变化：地点变更 1、新增课程 1” */
    val summary: String = "",
    val changes: List<SyncHistoryChange> = emptyList(),
    /** 明细是否因保留上限被裁剪（摘要里的总数仍是裁剪前的真实数量） */
    val truncated: Boolean = false
)

private val INFERRED_FIRST_TERM_LABEL = Regex("""^(\d{4})-(\d{4}) 第一学期$""")
private val INFERRED_SECOND_TERM_LABEL = Regex("""^(\d{4})-(\d{4}) 第二学期$""")

/**
 * 判断学期设置是否正好等于 `createFreshSnapshot(today)` 对某个 today 推导出的默认值。
 *
 * 新装默认的开学日/学年标签随安装日期变化（8 月后取当年 9 月 1 日所在周一、1 月取上一年 9 月 1 日、
 * 其余取当年 2 月 24 日所在周一），而 `AppSettings()` 里的默认值是硬编码的 2026-08-31 / 2026-2027 第一学期。
 * 因此不能直接拿整份 settings 与 `AppSettings()` 比较，否则“今天”安装的空快照会被误判为“自定义设置”。
 * 这里按推导规则反查 (开学周一, 学年标签) 是否自洽；自洽即视为默认派生值，不当作个性化设置。
 */
private fun AppSettings.isInferredDefaultTerm(): Boolean {
    val startDate = try {
        LocalDate.parse(semesterStartDate.trim())
    } catch (_: Exception) {
        return false
    }
    if (startDate.dayOfWeek != DayOfWeek.MONDAY) return false
    val label = academicYearLabel.trim()
    INFERRED_FIRST_TERM_LABEL.matchEntire(label)?.let { match ->
        val startYear = match.groupValues[1].toIntOrNull() ?: return false
        val endYear = match.groupValues[2].toIntOrNull() ?: return false
        if (endYear != startYear + 1) return false
        return startDate == LocalDate.of(startYear, 9, 1).with(DayOfWeek.MONDAY)
    }
    INFERRED_SECOND_TERM_LABEL.matchEntire(label)?.let { match ->
        val startYear = match.groupValues[1].toIntOrNull() ?: return false
        val endYear = match.groupValues[2].toIntOrNull() ?: return false
        if (endYear != startYear + 1) return false
        return startDate == LocalDate.of(endYear, 2, 24).with(DayOfWeek.MONDAY)
    }
    return false
}

/**
 * 剔除非“用户实质设置”的运行态/设备本地字段后再做默认值比较：
 * - `settingsVersion`：每次快照都会写入，不代表用户改过设置；
 * - `lastSync*`（含 `lastCoursesSyncEpochMs`）、`lastUpdateCheckEpochMs`、`ignoredUpdateVersion`、`lastSeenNoticeKeys`：
 *   同步/检查更新/已读公告自动写入的状态（新装即使没有任何学业数据，首帧自动检查更新也会写 lastUpdateCheckEpochMs）；
 * - `preferOffCampusChannel/preferLegacyWfw/preferDesktopUa`：同步通道探测/登录流程会自动调整的运行态偏好；
 * - `importedShareBaseline`：一次性的「刚导入分享码、尚未被自己真实课表同步替换」运行态标记；
 * - `scheduleBgFileName`：设备本地壁纸引用，恢复时一律保留当前值，备份里的文件名不产生恢复效果；
 * - `legacyCleanupDismissed`、`dismissedScheduleTips`：一次性引导/提示的关闭标记，不是用户实质设置。
 */
private fun AppSettings.withoutNonSubstantiveBackupFields(): AppSettings {
    val baseline = AppSettings()
    return copy(
        settingsVersion = baseline.settingsVersion,
        lastSyncYearCode = baseline.lastSyncYearCode,
        lastSyncSemesterCode = baseline.lastSyncSemesterCode,
        lastSyncTime = baseline.lastSyncTime,
        lastSyncEpochMs = baseline.lastSyncEpochMs,
        lastCoursesSyncEpochMs = baseline.lastCoursesSyncEpochMs,
        lastUpdateCheckEpochMs = baseline.lastUpdateCheckEpochMs,
        ignoredUpdateVersion = baseline.ignoredUpdateVersion,
        preferOffCampusChannel = baseline.preferOffCampusChannel,
        preferLegacyWfw = baseline.preferLegacyWfw,
        preferDesktopUa = baseline.preferDesktopUa,
        importedShareBaseline = baseline.importedShareBaseline,
        scheduleBgFileName = baseline.scheduleBgFileName,
        legacyCleanupDismissed = baseline.legacyCleanupDismissed,
        dismissedScheduleTips = baseline.dismissedScheduleTips,
        lastSeenNoticeKeys = baseline.lastSeenNoticeKeys
    )
}

/**
 * “用户实质设置”判定：刻意忽略每次快照都会写入的 settingsVersion、自动写入的运行态字段，
 * 以及可推导的默认学期字段，只比较其余用户可感知的设置（主题、提醒、收藏、应用锁、courseWeekMoves 等）。
 *
 * - 新装空快照（仅 settingsVersion=4、默认推导学期）→ false；
 * - 空快照只因自动检查更新/已读公告/同步通道自动调整而不同 → false（避免空数据再次被写“每日自动备份”）；
 * - `AppSettings(reminderEnabled = true)` → true（保持既有 settings-only 可恢复语义）；
 * - 用户确实改过开学日/学年标签且不属于任何默认推导结果 → true。
 *
 * 备份可恢复性与 BackupContentSummary 必须共用本函数，避免两处口径漂移。
 */
internal fun AppSettings.hasSignificantBackupSettings(): Boolean {
    val baseline = AppSettings()
    val normalized = withoutNonSubstantiveBackupFields()
    if (isInferredDefaultTerm()) {
        return normalized.copy(
            semesterStartDate = baseline.semesterStartDate,
            academicYearLabel = baseline.academicYearLabel
        ) != baseline
    }
    return normalized != baseline
}

/** 学业数据（含历史课表档案）是否存在；不计入仅存在于 settings 的个性化设置。 */
private fun AppDataSnapshot.hasBackupAcademicData(): Boolean =
    courses.isNotEmpty() || practiceCourses.isNotEmpty() || grades.isNotEmpty() ||
        levelExams.isNotEmpty() || exams.isNotEmpty() || tasks.isNotEmpty() ||
        archivedTimetables.isNotEmpty()

/**
 * 全量备份是否包含可恢复内容：除常规四类数据外，也认可实践课/等级考以及用户个性化设置，
 * 避免仅同步到等级考、实践环节或只调整过设置的有效备份被误判为空文件。
 *
 * 注意：仅 `settingsVersion`/schema 版本号不同、或只是默认推导出的学期日期/学年标签，不算用户实质设置，
 * 所以全新安装的空快照不是可恢复备份（不会写“每日自动备份”、也不会占用 12 份保留名额）。
 */
fun AppDataSnapshot.hasRecoverableBackupContent(): Boolean =
    hasBackupAcademicData() || settings.hasSignificantBackupSettings()

/**
 * 只读的备份内容摘要：供 UI 在覆盖本机数据前展示“备份里到底有什么”。
 * 纯数据计算，不读写磁盘、不触发迁移。
 */
data class BackupContentSummary(
    val courseCount: Int = 0,
    val practiceCourseCount: Int = 0,
    val gradeCount: Int = 0,
    val levelExamCount: Int = 0,
    val examCount: Int = 0,
    val taskCount: Int = 0,
    val courseWeekMoveCount: Int = 0,
    /** 历史学期课表档案数量 */
    val archivedTimetableCount: Int = 0,
    /** 备份不含任何课表/实践/成绩/等级考/考试/作业/历史课表档案 */
    val hasNoAcademicData: Boolean = false,
    /** 备份只剩个性化设置（无学业数据且存在用户实质设置）；恢复它会清空本机全部学业数据 */
    val isSettingsOnly: Boolean = false,
    /** 与 hasRecoverableBackupContent 一致的“可恢复”判断 */
    val isRecoverable: Boolean = false
) {
    val totalAcademicCount: Int
        get() = courseCount + practiceCourseCount + gradeCount + levelExamCount + examCount + taskCount

    /** 适合直接展示在确认弹窗里的一句摘要 */
    fun summaryText(): String {
        if (hasNoAcademicData) {
            return if (isSettingsOnly) "仅含个性化设置（无课表/实践/成绩/等级考/考试/作业）"
            else "不含任何可恢复数据"
        }
        return "课表 $courseCount 条 · 实践 $practiceCourseCount 条 · 成绩 $gradeCount 门 · " +
            "等级考 $levelExamCount 项 · 考试 $examCount 场 · 作业 $taskCount 项" +
            if (archivedTimetableCount > 0) " · 历史课表 $archivedTimetableCount 个学期" else ""
    }
}

fun AppDataSnapshot.backupContentSummary(): BackupContentSummary {
    val hasAcademic = hasBackupAcademicData()
    val hasSignificantSettings = settings.hasSignificantBackupSettings()
    return BackupContentSummary(
        courseCount = courses.size,
        practiceCourseCount = practiceCourses.size,
        gradeCount = grades.size,
        levelExamCount = levelExams.size,
        examCount = exams.size,
        taskCount = tasks.size,
        courseWeekMoveCount = settings.courseWeekMoves.size,
        archivedTimetableCount = archivedTimetables.size,
        hasNoAcademicData = !hasAcademic,
        isSettingsOnly = !hasAcademic && hasSignificantSettings,
        isRecoverable = hasAcademic || hasSignificantSettings
    )
}

@Serializable
data class ScheduleShareBundle(
    val format: String = "HAIYU_GDOU_V1",
    val campus: GdouCampus = GdouCampus.HUGUANG,
    val semesterStartDate: String = "",
    val totalWeeks: Int = 20,
    val academicYearLabel: String = "",
    val courses: List<CourseItem> = emptyList(),
    /**
     * 数据层加固起随分享码一起传递单周调课/调休记录，接收方同步自己的教务后仍能重建调课。
     * 旧分享码没有该字段，按空列表解析（兼容）。
     */
    val courseWeekMoves: List<CourseWeekMove> = emptyList()
)
