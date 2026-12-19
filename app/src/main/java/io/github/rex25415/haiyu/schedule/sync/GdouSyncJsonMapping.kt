package io.github.rex25415.haiyu.schedule.sync

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.ExamItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * 正方教务 JSON → 领域模型的纯映射（无网络、无状态，可独立 JVM 单测）。
 * 从 GdouNativeSyncEngine 抽离，保持字段优先级、去重键与过滤规则与原实现一致。
 */

internal fun JsonObject.str(key: String): String {
    val p = this[key] as? JsonPrimitive ?: return ""
    val raw = p.contentOrNull ?: return ""
    return if (raw == "null") "" else raw.trim()
}

internal fun JsonObject.doubleVal(key: String): Double {
    val p = this[key] as? JsonPrimitive ?: return 0.0
    return p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull() ?: 0.0
}

internal data class MappedCourses(
    val courses: List<CourseItem>,
    val practiceCourses: List<PracticeCourseItem>
)

internal data class PageMeta(
    val first: List<JsonObject>,
    val totalPage: Int,
    val totalResult: Int,
    val hasTotalResult: Boolean,
    /** 响应对象里是否显式给出了 totalPage（缺失时 totalPage 的默认 1 不能当作“只有一页”的证据）。 */
    val hasTotalPage: Boolean = false,
    /** 顶层直接是 JSON 数组：语义上就是完整列表，不受分页完整性规则约束。 */
    val isBareArray: Boolean = false
)

private val NON_STUDY_BLD_RE = Regex("""线上教学|无楼号|体育课场地|田径运动场|体育场|体育馆|动物科学基地|动物医院|林学后山基地|林果楼|^工厂$""")
private val NON_STUDY_TYPE_RE = Regex("""网络教室|运动场|操场|录像""")
private val NON_STUDY_ROOM_RE = Regex("""网络教学平台|腾讯会议|钉钉直播|微信直播|超星平台|腾讯课堂|线上教学|^校外$|足球场|篮球场|排球场|网球场|羽毛球|游泳池|校道|田径运动场|台球室|乒乓球室|健身室|牛舍|鸡舍|羊舍|动物房|室外基地|后山基地|气象观测场|大厅前空地""")
private val BUILDING_PREFIX_RE = Regex("""^(第二实验综合楼|轮机实验楼|水产科技楼|海科楼一|艺海楼[ABC]?|广学楼|明德楼|钟海楼|博文楼|兴教楼|兴海楼|兴农楼|望海楼|图海楼|海科楼|海博楼|海驰楼|海润楼|慎思楼|厚为楼|博学楼|明辨楼|海纳楼|海行楼|济航楼|厚德楼|铭德楼|海阳馆|济海楼|电教楼|实验楼|教学楼)""")
private val NON_PRIME_ROOM_RE = Regex("""实验室|实训|机房|语音|画室|琴房|多功能厅|咖啡|活动中心""")
private val NON_PRIME_TYPE_RE = Regex("""语音室|计算机房|多功能计算机房|设计教室|画室|绘图教室|艺术类|声乐|键盘|琴房|舞蹈|实验剧场""")
private val NON_PRIME_BLD_RE = Regex("""工程训练中心|轮机实验楼|水产科技楼|第二实验综合楼|智能制造""")

/** 空教室“自习教室”口径：排除实验室/机房/艺术类场地等非自习用途。 */
internal fun isPrimeStudyRoom(room: EmptyClassroomItem): Boolean {
    return !NON_PRIME_ROOM_RE.containsMatchIn(room.roomName) &&
        !NON_PRIME_TYPE_RE.containsMatchIn(room.roomType) &&
        !NON_PRIME_BLD_RE.containsMatchIn(room.building)
}

/**
 * 课表 JSON（kbList + sjkList）→ 课程/实践课程列表。
 * 注意：未合并相邻节次（由调用方使用 [GdouSyncCourseParsing.mergeAndDistinctCourses] 完成）。
 */
internal fun mapCourseItems(kbList: List<JsonObject>, sjkList: List<JsonObject>): MappedCourses {
    val rawCourses = mutableListOf<CourseItem>()
    for (item in kbList) {
        val kcmc = item.str("kcmc")
        val xqj = item.str("xqj")
        val jcs = item.str("jcs")
        val zcd = item.str("zcd")
        if (kcmc.isEmpty() || xqj.isEmpty() || jcs.isEmpty() || zcd.isEmpty()) continue
        val weeks = GdouSyncCourseParsing.parseWeeks(zcd)
        val sec = GdouSyncCourseParsing.parseSectionRange(jcs) ?: continue
        val day = GdouSyncCourseParsing.parseDayOfWeek(xqj) ?: continue
        if (weeks.isEmpty()) continue
        rawCourses.add(
            CourseItem(
                name = GdouSyncCourseParsing.normalizeCourseName(kcmc),
                teacher = item.str("xm"),
                location = item.str("cdmc"),
                dayOfWeek = day,
                startSection = sec.first,
                endSection = sec.second,
                weeks = weeks,
                credit = item.str("xf"),
                courseType = item.str("kcxzmc"),
                examMethod = item.str("khfsmc"),
                classGroup = item.str("jxbmc"),
                totalHours = item.str("zxs"),
                note = GdouSyncCourseParsing.normalizeCourseRemark(item.str("xkbz")),
                isManual = false
            )
        )
    }

    val practiceCourses = mutableListOf<PracticeCourseItem>()
    for (item in sjkList) {
        val pName = GdouSyncCourseParsing.normalizeCourseName(item.str("kcmc").ifEmpty { item.str("sjkcgs") })
        if (pName.isEmpty()) continue
        val wTxt = item.str("qsjsz").ifEmpty { item.str("zcd") }
        val noteParts = mutableListOf<String>()
        if (item.str("sjkcgs").isNotEmpty() && item.str("kcmc").isNotEmpty()) {
            val desc = GdouSyncCourseParsing.normalizeCourseRemark(item.str("sjkcgs"))
            if (desc.isNotEmpty()) noteParts.add(desc)
        }
        val pLoc = GdouSyncCourseParsing.normalizeCourseRemark(item.str("cdmc"))
        if (pLoc.isNotEmpty()) noteParts.add("地点:$pLoc")
        val pHours = GdouSyncCourseParsing.normalizeCourseRemark(item.str("zxs"))
        if (pHours.isNotEmpty()) noteParts.add("${pHours}学时")
        practiceCourses.add(
            PracticeCourseItem(
                name = pName,
                teacher = item.str("jsxm").ifEmpty { item.str("xm") },
                weeksText = wTxt,
                weeks = GdouSyncCourseParsing.parseWeeks(wTxt),
                credit = item.str("xf"),
                courseType = item.str("kcxzmc").ifEmpty { "实践环节" },
                note = noteParts.joinToString(" · ")
            )
        )
    }
    return MappedCourses(rawCourses, practiceCourses)
}

internal fun mapGradeItems(items: List<JsonObject>): List<GradeItem> {
    val out = mutableListOf<GradeItem>()
    val seen = HashSet<String>()
    for (it in items) {
        val courseName = it.str("kcmc")
        if (courseName.isEmpty()) continue
        val xnmRaw = it.str("xnm")
        val xnmText = it.str("xnmmc").ifEmpty {
            xnmRaw.toIntOrNull()?.let { y -> "$y-${y + 1}" } ?: "未知学年"
        }
        val semText = GdouSyncCourseParsing.resolveSemesterLabel(it.str("xqmmc"), it.str("xqm"), "", "第一学期")
        val jd = it.doubleVal("jd")
        val xf = it.doubleVal("xf")
        val subParts = mutableListOf<String>()
        it.str("pscj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("平时:$s") }
        it.str("qzcj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("期中:$s") }
        it.str("sycj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("实验:$s") }
        it.str("qmcj").takeIf { s -> s.isNotEmpty() }?.let { s -> subParts.add("期末:$s") }
        val score = it.str("cj").ifEmpty { it.str("bfzcj") }
        val examNature = GdouSyncCourseParsing.resolveGradeExamNature(it.str("ksxz"), it.str("cxbj"), it.str("kcbj"))
        val key = "$xnmText|$semText|$courseName|$score|$examNature"
        if (!seen.add(key)) continue
        out.add(
            GradeItem(
                academicYear = xnmText,
                semester = semText,
                courseName = courseName,
                score = score,
                gradePoint = jd,
                credit = xf,
                courseType = it.str("kcxzmc").ifEmpty { it.str("kclbmc") },
                examNature = examNature,
                teacher = it.str("jsxm").ifEmpty { it.str("rkjs") },
                breakdown = subParts.joinToString(" · "),
                isSimulated = false
            )
        )
    }
    return out
}

internal fun normalizeEmptyRooms(rawItems: List<JsonObject>, fallbackCampus: String): LinkedHashMap<String, EmptyClassroomItem> {
    val map = LinkedHashMap<String, EmptyClassroomItem>()
    for (it in rawItems) {
        val roomName = it.str("cdmc").ifEmpty { it.str("cdbh") }
        if (roomName.isEmpty()) continue
        var building = it.str("jxlmc").ifEmpty { it.str("lh") }
        val roomType = it.str("cdlbmc").ifEmpty { "普通教室" }
        if (NON_STUDY_BLD_RE.containsMatchIn(building) ||
            NON_STUDY_TYPE_RE.containsMatchIn(roomType) ||
            NON_STUDY_ROOM_RE.containsMatchIn(roomName)
        ) {
            continue
        }
        if (building.isEmpty()) {
            building = BUILDING_PREFIX_RE.find(roomName)?.groupValues?.getOrNull(1) ?: "综合教学区"
        }
        val key = "$building|$roomName"
        if (!map.containsKey(key)) {
            map[key] = EmptyClassroomItem(
                roomName = roomName,
                building = building,
                roomType = roomType,
                seats = it.str("kwzws").ifEmpty { it.str("zws") },
                campus = it.str("xqmc").ifEmpty { fallbackCampus }
            )
        }
    }
    return map
}

internal fun mapExamItems(
    items: List<JsonObject>,
    qXnm: String,
    qXqm: String,
    academicYear: String
): List<ExamItem> {
    val mapped = mutableListOf<ExamItem>()
    val seen = HashSet<String>()
    for (it in items) {
        val courseName = it.str("kcmc")
        if (courseName.isEmpty()) continue
        val yr = it.str("xnmc").ifEmpty { qXnm.ifEmpty { academicYear } }
        val sem = GdouSyncCourseParsing.resolveSemesterLabel(it.str("xqmmc"), it.str("xqm"), qXqm, "")
        val timeRaw = it.str("kssj")
        val seat = it.str("zwh")
        val key = "$yr|$sem|$courseName|$timeRaw|$seat"
        if (!seen.add(key)) continue
        val ksmc = it.str("ksmc")
        val mode = it.str("ksfs").ifEmpty { it.str("khfs") }
        val examType = when {
            ksmc.isNotEmpty() && mode.isNotEmpty() && !ksmc.contains(mode) -> "$ksmc · $mode"
            ksmc.isNotEmpty() -> ksmc
            mode.isNotEmpty() -> mode
            else -> "期末考试"
        }
        mapped.add(
            ExamItem(
                academicYear = yr,
                semester = sem,
                courseName = courseName,
                examTimeRaw = timeRaw,
                location = it.str("cdmc").ifEmpty { ksmc },
                seatNumber = seat,
                examType = examType,
                campus = it.str("cdxqmc"),
                isManual = false
            )
        )
    }
    return mapped
}

private fun formatLevelExamDetail(it: JsonObject): String {
    fun s(k: String): String = (it[k] as? JsonPrimitive)?.contentOrNull?.takeUnless { v -> v == "null" }?.trim().orEmpty()
    val parts = mutableListOf<String>()
    s("tlcj").takeIf { it.isNotEmpty() }?.let { parts.add("听力:$it") }
    s("ydcj").takeIf { it.isNotEmpty() }?.let { parts.add("阅读:$it") }
    s("xzcj").takeIf { it.isNotEmpty() }?.let { parts.add("写作:$it") }
    s("zhcj").takeIf { it.isNotEmpty() }?.let { parts.add("综合:$it") }
    s("bscj").takeIf { it.isNotEmpty() }?.let { parts.add("笔试:$it") }
    s("kscj").takeIf { it.isNotEmpty() }?.let { parts.add("口/机试:$it") }
    val ksfs = s("ksfs")
    if (ksfs.isNotEmpty() && parts.none { it.contains(ksfs) }) parts.add(ksfs)
    return parts.joinToString(" · ")
}

internal fun mapLevelExamItems(items: List<JsonObject>): List<LevelExamItem> {
    val mapped = mutableListOf<LevelExamItem>()
    val seen = HashSet<String>()
    for (it in items) {
        val examName = it.str("djksmc").ifEmpty { it.str("ksmc") }
        val score = it.str("cj").ifEmpty { it.str("zcj").ifEmpty { it.str("dj") } }
        if (examName.isEmpty() || score.isEmpty()) continue
        val date = it.str("ksrq").ifEmpty { it.str("xnmc") }
        val detail = formatLevelExamDetail(it)
        val key = "$examName|$score|$date"
        if (seen.add(key)) {
            mapped.add(LevelExamItem(examName = examName, score = score, examDate = date, detail = detail))
        }
    }
    return mapped
}

internal fun extractJsonPageMeta(element: JsonElement): PageMeta {
    return when (element) {
        is JsonArray -> {
            val list = element.mapNotNull { it as? JsonObject }
            PageMeta(list, 1, list.size, false, hasTotalPage = false, isBareArray = true)
        }
        is JsonObject -> {
            val items = (element["items"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val rawTotalPage = (element["totalPage"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            val rawTotal = (element["totalResult"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            PageMeta(
                first = items,
                totalPage = rawTotalPage ?: 1,
                totalResult = rawTotal ?: items.size,
                hasTotalResult = rawTotal != null,
                hasTotalPage = rawTotalPage != null
            )
        }
        else -> PageMeta(emptyList(), 1, 0, false)
    }
}
