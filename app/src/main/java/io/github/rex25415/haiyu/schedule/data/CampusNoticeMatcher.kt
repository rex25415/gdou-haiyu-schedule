package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import java.text.Normalizer
import java.util.Locale

/**
 * 「教务公告标题 ↔ 我的课程」相关性匹配（纯 JVM 逻辑，无 Android 依赖，可单测）。
 *
 * **只匹配标题**：[CampusNoticeItem] 只有标题/日期/链接，没有正文；因此结果只是“标题线索”，
 * 不代表公告正文一定与某门课有关，也不会假装读取了全文。
 *
 * 结果分三级，避免把“通用事务通知”伪装成“直接提到我的课”：
 * - [Relevance.DIRECT]：标题直接包含用户的课程名（含规范化变体）、授课教师姓名或教学班名；
 * - [Relevance.POSSIBLE]：标题命中「考试/考核、选课/重修、成绩/学籍、校历/调休」等通用事务关键词，
 *   且用户当前确有对应的课表/考试数据；文案上始终写“可能相关”；
 * - [Relevance.NONE]：其余情况。用户没有任何课程/考试/实践数据时，全部返回 NONE（不显示相关性）。
 *
 * 规范化顺序：NFKC（全角→半角、兼容字符）→ 罗马数字 I..X 统一成阿拉伯数字 → 小写 →
 * 仅保留字母/数字/中文及 `+`、`#`（忽略空格、括号、标点、下划线等）。因此
 * `信号与系统II`、`信号与系统Ⅱ`、`信号与系统 2` 可以互相命中；`Ｃ语言程序设计` 也可命中。
 *
 * 防误报：
 * - 课程名规范化后至少 [MIN_COURSE_NAME_LENGTH] 个字符才参与直接匹配；教师名至少 2 个汉字（纯英文至少 4 个字符）；
 * - 「大学英语」「体育」「高等数学」等超短/高频通用名进入黑名单，不参与直接课程名匹配，
 *   避免标题里出现“英语/数学/体育”就把整屏公告标成“与你相关”；这类课表仍可通过
 *   [Relevance.POSSIBLE] 收到通用事务的“可能相关”提示；
 * - 教学班名至少 [MIN_CLASS_GROUP_LENGTH] 个字符才参与直接匹配；
 * - 通用事务必须命中具体的类别词才给 POSSIBLE，普通“教学工作/会议/比赛/招聘”等广谱或教职工通知不会命中。
 */
object CampusNoticeMatcher {

    enum class Relevance { NONE, POSSIBLE, DIRECT }

    data class MatchResult(
        val relevance: Relevance = Relevance.NONE,
        val matchedCourseNames: List<String> = emptyList(),
        val matchedKeywords: List<String> = emptyList(),
        val reason: String = ""
    ) {
        val related: Boolean get() = relevance != Relevance.NONE

        /**
         * 给 UI 的纯文本标签：直接命中显示命中的课程名（不暴露教师姓名）；
         * 通用事务显示“可能相关 · 类别”。永远同时用文字表达级别，不仅依赖颜色。
         */
        val badgeText: String?
            get() = when (relevance) {
                Relevance.DIRECT -> {
                    val first = matchedCourseNames.firstOrNull()
                    when {
                        first == null -> "与你相关"
                        matchedCourseNames.size > 1 -> "与你相关 · $first 等${matchedCourseNames.size}门"
                        else -> "与你相关 · $first"
                    }
                }
                Relevance.POSSIBLE -> matchedKeywords.firstOrNull()?.let { "可能相关 · $it" } ?: "可能相关"
                Relevance.NONE -> null
            }
    }

    /**
     * 由当前课表/考试/实践数据构建的一次性匹配索引；同一批数据可复用于所有公告标题，
     * UI 应将它 `remember(courses, exams, practiceCourses)`，避免每次重组重建索引。
     */
    class MatchProfile internal constructor(
        internal val nameAliases: List<NameAlias>,
        internal val teacherAliases: List<TeacherAlias>,
        val hasCourses: Boolean,
        val hasExams: Boolean,
        val hasPracticeCourses: Boolean
    ) {
        val hasAnyData: Boolean get() = hasCourses || hasExams || hasPracticeCourses
    }

    internal data class NameAlias(
        val key: String,
        val displayName: String,
        val isClassGroup: Boolean
    )

    internal data class TeacherAlias(
        val key: String,
        val displayName: String
    )

    private enum class GenericTopic(val label: String, val pattern: Regex) {
        EXAM("考试/考核", Regex("""考核|考试|考场|巡查|重考|补考|缓考|四六级|等级考|监考|期末|期中|考查""")),
        SELECTION("选课/重修", Regex("""选课|预选|任选|公选|辅修|重修|退选|改选|补选|免修|学分认定|课程替代|跟班修读""")),
        GRADE("成绩/学籍", Regex("""成绩|绩点|学籍|转专业|毕业|学位|结业|肄业|学业预警|成绩单|学历""")),
        CALENDAR("校历/调休", Regex("""校历|放假|调休|停课|调课|补课|开学|报到|返校|教学周|上课时间|调停课"""))
    }

    private const val MIN_COURSE_NAME_LENGTH = 4
    private const val MIN_CLASS_GROUP_LENGTH = 6
    private const val MAX_MATCHED_COURSE_NAMES = 5

    private val ROMAN_TOKEN_RE = Regex("""(?<![A-Za-z])([IVX]{1,5})(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val ROMAN_VALUES = mapOf(
        "I" to "1", "II" to "2", "III" to "3", "IV" to "4", "V" to "5",
        "VI" to "6", "VII" to "7", "VIII" to "8", "IX" to "9", "X" to "10"
    )
    private val TEACHER_SPLIT_RE = Regex("""[、,，;；/|\\\s]+""")
    private val TEACHER_PAREN_RE = Regex("""[（(][^）)]*[）)]""")

    /** 明显面向教职工/师资事务的标题：即使含“考试/教学竞赛”等词也不对学生做“可能相关”猜测。 */
    private val STAFF_ONLY_HINT_RE = Regex(
        """授课观摩|教学名师|教学创新大赛|教学竞赛|青年教师|师资培训|职称评审|岗位聘用|人才招聘|教职工|教工"""
    )

    private val GENERIC_COURSE_KEYS: Set<String> = setOf(
        "大学英语", "大学体育", "大学物理", "大学数学", "大学化学", "高等数学", "高数", "线性代数",
        "概率论", "概率统计", "英语", "体育", "数学", "物理", "化学", "语文", "思政", "思政课",
        "体育课", "英语课", "数学课", "物理课", "计算机", "计算机基础", "大学计算机基础", "军事理论",
        "劳动教育", "安全教育", "就业指导", "专业导论", "入学教育", "心理健康教育", "职业生涯规划",
        "english", "collegeenglish", "mathematics", "calculus", "linearalgebra", "physics", "chemistry", "pe"
    ).map(::normalizeForMatch).toSet()

    private val GENERIC_TEACHER_KEYS: Set<String> = setOf(
        "教师", "老师", "教授", "副教授", "讲师", "助教", "待定", "未知", "无", "外教", "团队",
        "课程组", "教研室", "教师组", "课程团队", "任课教师", "教师团队"
    ).map(::normalizeForMatch).toSet()

    /**
     * 从用户当前数据构建匹配索引。重复调用是纯函数；UI 应缓存 [MatchProfile]。
     */
    fun buildProfile(
        courses: List<CourseItem>,
        exams: List<ExamItem>,
        practiceCourses: List<PracticeCourseItem> = emptyList()
    ): MatchProfile {
        val names = LinkedHashMap<String, NameAlias>()
        val teachers = LinkedHashMap<String, LinkedHashSet<String>>()

        fun addName(rawName: String, rawClassGroup: String, rawTeacher: String) {
            val displayName = rawName.trim()
            if (displayName.isEmpty()) return
            val key = normalizeForMatch(displayName)
            if (key.length >= MIN_COURSE_NAME_LENGTH && key !in GENERIC_COURSE_KEYS) {
                names.putIfAbsent(key, NameAlias(key = key, displayName = displayName, isClassGroup = false))
            }
            val classGroupKey = normalizeForMatch(rawClassGroup)
            if (classGroupKey.length >= MIN_CLASS_GROUP_LENGTH && classGroupKey !in GENERIC_COURSE_KEYS) {
                names.putIfAbsent(
                    classGroupKey,
                    NameAlias(key = classGroupKey, displayName = displayName, isClassGroup = true)
                )
            }
            for (teacherKey in splitTeacherKeys(rawTeacher)) {
                teachers.getOrPut(teacherKey) { LinkedHashSet() }.add(displayName)
            }
        }

        for (course in courses) addName(course.name, course.classGroup, course.teacher)
        for (practice in practiceCourses) addName(practice.name, "", practice.teacher)
        for (exam in exams) addName(exam.courseName, "", "")

        val sortedNameAliases = names.values.sortedWith(
            compareByDescending<NameAlias> { it.key.length }.thenBy { it.displayName }.thenBy { it.key }
        )
        val teacherAliases = teachers.entries
            .sortedWith(compareByDescending<Map.Entry<String, LinkedHashSet<String>>> { it.key.length }.thenBy { it.key })
            .map { (key, displayNames) ->
                TeacherAlias(key = key, displayName = displayNames.first())
            }

        return MatchProfile(
            nameAliases = sortedNameAliases,
            teacherAliases = teacherAliases,
            hasCourses = courses.isNotEmpty(),
            hasExams = exams.isNotEmpty(),
            hasPracticeCourses = practiceCourses.isNotEmpty()
        )
    }

    /**
     * 便捷单条匹配：内部构建一次临时 profile。批量公告请复用 [buildProfile] + [matchAll]。
     */
    fun match(
        notice: CampusNoticeItem,
        courses: List<CourseItem>,
        exams: List<ExamItem>,
        practiceCourses: List<PracticeCourseItem> = emptyList()
    ): MatchResult = matchTitle(notice.title, buildProfile(courses, exams, practiceCourses))

    fun match(notice: CampusNoticeItem, profile: MatchProfile): MatchResult = matchTitle(notice.title, profile)

    /** 纯核心：对标题做匹配；不访问任何 Android/用户设备外部状态。 */
    fun matchTitle(title: String, profile: MatchProfile): MatchResult {
        if (!profile.hasAnyData) return MatchResult()
        val rawTitle = title.trim()
        if (rawTitle.isEmpty()) return MatchResult()
        val titleKey = normalizeForMatch(rawTitle)
        if (titleKey.isEmpty()) return MatchResult()

        val matchedNames = LinkedHashSet<String>()
        var courseNameHit = false
        var classGroupHit = false
        for (alias in profile.nameAliases) {
            if (titleKey.contains(alias.key)) {
                matchedNames.add(alias.displayName)
                if (alias.isClassGroup) classGroupHit = true else courseNameHit = true
            }
        }
        var teacherHit = false
        for (alias in profile.teacherAliases) {
            if (titleKey.contains(alias.key)) {
                teacherHit = true
                matchedNames.add(alias.displayName)
            }
        }

        val matchedTopics = GenericTopic.entries.filter { it.pattern.containsMatchIn(titleKey) }
        val hasDirectHit = courseNameHit || classGroupHit || teacherHit
        if (hasDirectHit) {
            val reason = when {
                courseNameHit && teacherHit -> "标题提到你的课程名和授课教师"
                courseNameHit -> "标题提到你的课程名"
                classGroupHit && teacherHit -> "标题提到你的教学班和授课教师"
                classGroupHit -> "标题提到你的教学班"
                else -> "标题提到你的授课教师"
            }
            return MatchResult(
                relevance = Relevance.DIRECT,
                matchedCourseNames = matchedNames.take(MAX_MATCHED_COURSE_NAMES),
                matchedKeywords = matchedTopics.map { it.label },
                reason = reason
            )
        }

        if (STAFF_ONLY_HINT_RE.containsMatchIn(titleKey)) return MatchResult()

        val eligibleTopics = matchedTopics.filter { topic -> hasDataFor(topic, profile) }
        if (eligibleTopics.isNotEmpty()) {
            val labels = eligibleTopics.map { it.label }
            return MatchResult(
                relevance = Relevance.POSSIBLE,
                matchedKeywords = labels,
                reason = "通用${labels.joinToString("/")}通知；你当前有对应的课程/考试数据"
            )
        }
        return MatchResult()
    }

    /**
     * 批量匹配（返回 `notice.url -> MatchResult`，包含 NONE 结果）。
     * 复杂度约为 O(公告数 × 索引内别名数)；公告列表最多 24 条，且调用方应缓存在 remember 中。
     */
    fun matchAll(notices: List<CampusNoticeItem>, profile: MatchProfile): Map<String, MatchResult> {
        if (notices.isEmpty()) return emptyMap()
        val out = HashMap<String, MatchResult>(notices.size)
        for (notice in notices) {
            out[notice.url] = matchTitle(notice.title, profile)
        }
        return out
    }

    private fun hasDataFor(topic: GenericTopic, profile: MatchProfile): Boolean = when (topic) {
        GenericTopic.EXAM -> profile.hasExams || profile.hasCourses || profile.hasPracticeCourses
        GenericTopic.SELECTION -> profile.hasCourses
        GenericTopic.GRADE -> profile.hasCourses
        GenericTopic.CALENDAR -> profile.hasCourses || profile.hasPracticeCourses
    }

    private fun splitTeacherKeys(rawTeacher: String): List<String> {
        if (rawTeacher.isBlank()) return emptyList()
        val withoutParens = TEACHER_PAREN_RE.replace(rawTeacher, " ")
        return withoutParens
            .split(TEACHER_SPLIT_RE)
            .map(::normalizeForMatch)
            .filter { key -> key.isNotBlank() && key !in GENERIC_TEACHER_KEYS && isMeaningfulTeacherKey(key) }
            .distinct()
    }

    private fun isMeaningfulTeacherKey(key: String): Boolean {
        val hasCjk = key.any { it in '\u4e00'..'\u9fff' }
        return if (hasCjk) key.length >= 2 else key.length >= 4
    }

    /**
     * 规范化用于标题包含匹配的文本。
     * 注意：不能只做 `trim()`，否则“海洋 遥感导论”“海洋遥感导论（实践）”“信号与系统Ⅱ”等常见变体会漏配。
     */
    internal fun normalizeForMatch(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val romanNormalized = ROMAN_TOKEN_RE.replace(nfkc) { match ->
            ROMAN_VALUES[match.groupValues[1].uppercase(Locale.US)] ?: match.value
        }
        val lowered = romanNormalized.lowercase(Locale.US)
        val out = StringBuilder(lowered.length)
        for (ch in lowered) {
            if (ch.isLetterOrDigit() || ch == '+' || ch == '#') out.append(ch)
        }
        return out.toString()
    }
}
