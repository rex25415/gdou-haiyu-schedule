package io.github.rex25415.haiyu.schedule.sync

import io.github.rex25415.haiyu.schedule.model.CourseItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/**
 * 课表/成绩/考试领域里的纯文本与日期规则（无网络、无状态，可独立 JVM 单测）。
 *
 * 所有正则都在此预编译（此前 parseWeeks / parseSectionRange / normalizeDate / detectCampusFromKbList
 * 等热路径函数每次调用都会 new Regex），行为与原实现逐行一致。
 */
internal object GdouSyncCourseParsing {

    private val WEEK_SEP_RE = Regex("[，、;；]")
    private val WEEK_RANGE_RE = Regex("""第?(\d+)\s*[-~～]\s*(\d+)\s*周?""")
    private val WEEK_SINGLE_RE = Regex("""第?(\d+)\s*周?""")
    private val SECTION_RANGE_RE = Regex("""(\d+)\s*(?:[-~～]\s*(\d+))?""")
    private val LEADING_BRACKET_RE = Regex("""^[（(]([^（）()]+)[）)]\s*""")
    private val REMARK_SPACE_RE = Regex("""[\u00a0\s]+""")
    private val DATE_RE = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})""")
    private val CAMPUS_HG_RE = Regex("""广学楼|明德楼|钟海楼|博文楼|兴海楼|兴教楼|兴农楼|望海楼|图海楼|艺海楼|海科楼|海博楼|水产科技楼|第二实验综合楼|主楼|科技楼""")
    private val CAMPUS_YJ_RE = Regex("""慎思楼|海纳楼|厚为楼|博学楼|明辨楼|海科楼一|海行楼|济航楼|海阳馆|海驰楼|海润楼|厚德楼|铭德楼""")
    private val CAMPUS_HB_RE = Regex("""^实\d|海滨|轮机实验楼|电教楼|济海楼""")

    fun formatSemesterText(rawVal: String, rawText: String): String {
        val v = rawVal.trim()
        val t = rawText.trim()
        if (v == "3" || t == "1") return "第一学期"
        if (v == "12" || t == "2") return "第二学期"
        if (v == "16" || t == "3") return "第三学期"
        return t.ifEmpty { v }
    }

    fun parseWeeks(weekStr: String): List<Int> {
        if (weekStr.isBlank()) return emptyList()
        val groups = weekStr.replace(WEEK_SEP_RE, ",").split(",")
        val weeks = sortedSetOf<Int>()
        for (g in groups) {
            val item = g.trim()
            val rm = WEEK_RANGE_RE.find(item)
            val sm = if (rm == null) WEEK_SINGLE_RE.find(item) else null
            val s: Int
            val e: Int
            if (rm != null) {
                s = rm.groupValues[1].toIntOrNull() ?: continue
                e = rm.groupValues[2].toIntOrNull() ?: continue
            } else if (sm != null) {
                val n = sm.groupValues[1].toIntOrNull() ?: continue
                s = n
                e = n
            } else continue
            if (s < 1 || e < s || e > 40) continue
            val oddOnly = item.contains("(单)") || item.contains("（单）") || item.contains("单周")
            val evenOnly = item.contains("(双)") || item.contains("（双）") || item.contains("双周")
            for (w in s..e) {
                if (oddOnly && w % 2 == 0) continue
                if (evenOnly && w % 2 != 0) continue
                weeks.add(w)
            }
        }
        return weeks.toList()
    }

    fun parseSectionRange(sectionStr: String): Pair<Int, Int>? {
        val m = SECTION_RANGE_RE.find(sectionStr) ?: return null
        val s = m.groupValues[1].toIntOrNull() ?: return null
        val e = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: s
        if (s < 1 || e < s) return null
        return s to e
    }

    fun parseDayOfWeek(raw: String): Int? {
        raw.trim().toIntOrNull()?.takeIf { it in 1..7 }?.let { return it }
        val s = raw.trim()
        return when {
            s.contains("一") || s.contains("1") -> 1
            s.contains("二") || s.contains("2") -> 2
            s.contains("三") || s.contains("3") -> 3
            s.contains("四") || s.contains("4") -> 4
            s.contains("五") || s.contains("5") -> 5
            s.contains("六") || s.contains("6") -> 6
            s.contains("日") || s.contains("天") || s.contains("7") -> 7
            else -> null
        }
    }

    fun normalizeCourseName(rawName: String): String {
        val name = rawName.trim()
        val m = LEADING_BRACKET_RE.find(name) ?: return name
        val rest = name.substring(m.range.last + 1)
        return if (rest.isNotEmpty()) "$rest(${m.groupValues[1]})" else name
    }

    fun normalizeCourseRemark(raw: String): String {
        val s = raw.replace(REMARK_SPACE_RE, " ").trim()
        return if (s.isEmpty() || s == "无" || s == "-" || s == "--" || s == "null") "" else s
    }

    private fun mergeNoteText(a: String, b: String): String {
        val na = a.trim()
        val nb = b.trim()
        if (na.isEmpty()) return nb
        if (nb.isEmpty() || na.contains(nb)) return na
        if (nb.contains(na)) return nb
        return "$na · $nb"
    }

    private data class CourseWithWeeksKey(val course: CourseItem, val weeksKey: String)

    fun mergeAndDistinctCourses(courses: List<CourseItem>): List<CourseItem> {
        if (courses.size <= 1) return courses
        val list = courses.map {
            val normalized = it.copy(weeks = it.weeks.distinct().sorted())
            CourseWithWeeksKey(normalized, normalized.weeks.joinToString(","))
        }.sortedWith(
            compareBy<CourseWithWeeksKey> { it.course.name }
                .thenBy { it.course.teacher }
                .thenBy { it.course.location }
                .thenBy { it.course.dayOfWeek }
                .thenBy { it.weeksKey }
                .thenBy { it.course.startSection }
        ).map { it.course }
        val step1 = mutableListOf<CourseItem>()
        var cur = list.first()
        for (i in 1 until list.size) {
            val nxt = list[i]
            val sameMeta = cur.name == nxt.name &&
                cur.teacher == nxt.teacher &&
                cur.location == nxt.location &&
                cur.dayOfWeek == nxt.dayOfWeek &&
                cur.weeks == nxt.weeks
            if (sameMeta && cur.endSection + 1 == nxt.startSection) {
                cur = cur.copy(endSection = nxt.endSection, note = mergeNoteText(cur.note, nxt.note))
            } else if (sameMeta && cur.startSection == nxt.startSection && cur.endSection == nxt.endSection) {
                cur = cur.copy(note = mergeNoteText(cur.note, nxt.note))
            } else {
                step1.add(cur)
                cur = nxt
            }
        }
        step1.add(cur)

        val sorted2 = step1.sortedWith(
            compareBy<CourseItem> { it.name }
                .thenBy { it.teacher }
                .thenBy { it.location }
                .thenBy { it.dayOfWeek }
                .thenBy { it.startSection }
                .thenBy { it.endSection }
        )
        val step2 = mutableListOf<CourseItem>()
        cur = sorted2.first()
        for (i in 1 until sorted2.size) {
            val nxt = sorted2[i]
            val sameSlot = cur.name == nxt.name &&
                cur.teacher == nxt.teacher &&
                cur.location == nxt.location &&
                cur.dayOfWeek == nxt.dayOfWeek &&
                cur.startSection == nxt.startSection &&
                cur.endSection == nxt.endSection
            if (sameSlot) {
                cur = cur.copy(
                    weeks = (cur.weeks + nxt.weeks).distinct().sorted(),
                    note = mergeNoteText(cur.note, nxt.note)
                )
            } else {
                step2.add(cur)
                cur = nxt
            }
        }
        step2.add(cur)
        return step2
    }

    private fun normalizeDate(raw: String): String? {
        val m = DATE_RE.find(raw) ?: return null
        return "${m.groupValues[1]}-${m.groupValues[2].padStart(2, '0')}-${m.groupValues[3].padStart(2, '0')}"
    }

    fun findSemesterStartDate(el: JsonElement?): String? {
        if (el == null) return null
        when (el) {
            is JsonPrimitive -> return normalizeDate(el.contentOrNull.orEmpty())
            is JsonArray -> {
                val w1 = el.firstOrNull { item ->
                    val o = item as? JsonObject ?: return@firstOrNull false
                    val zs = (o["zs"] as? JsonPrimitive)?.contentOrNull
                    val zsmc = (o["zsmc"] as? JsonPrimitive)?.contentOrNull
                    zs == "1" || zsmc == "1"
                } ?: el.firstOrNull()
                findSemesterStartDate(w1)?.let { return it }
                for (item in el) {
                    findSemesterStartDate(item)?.let { return it }
                }
                return null
            }
            is JsonObject -> {
                for (f in listOf("zrq", "zcrq", "rq", "ksrq")) {
                    (el[f] as? JsonPrimitive)?.contentOrNull?.let { s ->
                        normalizeDate(s)?.let { return it }
                    }
                }
                for (v in el.values) {
                    findSemesterStartDate(v)?.let { return it }
                }
                return null
            }
            else -> return null
        }
    }

    fun detectCampusFromKbList(kbList: List<JsonObject>): String {
        var huguang = 0
        var haibin = 0
        var yangjiang = 0
        for (raw in kbList) {
            val xq = ((raw["xqmc"] as? JsonPrimitive)?.contentOrNull ?: (raw["cdxqmc"] as? JsonPrimitive)?.contentOrNull).orEmpty()
            val loc = (raw["cdmc"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            when {
                xq.contains("湖光") -> huguang += 3
                xq.contains("海滨") -> haibin += 3
                xq.contains("阳江") -> yangjiang += 3
            }
            when {
                // 先匹配“海科楼一”（阳江），否则会被 CAMPUS_HG_RE 中的“海科楼”子串抢先命中。
                CAMPUS_YJ_RE.containsMatchIn(loc) -> yangjiang += 1
                CAMPUS_HG_RE.containsMatchIn(loc) -> huguang += 1
                CAMPUS_HB_RE.containsMatchIn(loc) -> haibin += 1
            }
        }
        val best = listOf("huguang" to huguang, "haibin" to haibin, "yangjiang" to yangjiang).maxByOrNull { it.second }
        return if (best != null && best.second > 0) best.first else ""
    }

    fun resolveSemesterLabel(xqmmc: String, xqm: String, fallbackXqm: String, defaultLabel: String): String {
        val xq = xqmmc.trim()
        if (xq == "1" || xq == "第一学期") return "第一学期"
        if (xq == "2" || xq == "第二学期") return "第二学期"
        if (xq == "3" || xq == "第三学期") return "第三学期"
        if (xq.isNotEmpty()) return xq
        val code = xqm.trim().ifEmpty { fallbackXqm.trim() }
        return when (code) {
            "3" -> "第一学期"
            "12" -> "第二学期"
            "16" -> "第三学期"
            else -> defaultLabel
        }
    }

    fun resolveGradeExamNature(ksxz: String, cxbj: String, kcbj: String): String {
        val rawKsxz = ksxz.trim()
        val rawCxbj = cxbj.trim()
        val rawKcbj = kcbj.trim()
        val isRetake = rawCxbj == "1" || rawCxbj == "是" || rawCxbj.contains("重修") || rawKcbj.contains("重修")
        if (isRetake && (rawKsxz.isEmpty() || rawKsxz == "正常考试" || rawKsxz == "初修")) return "重修"
        if (rawKcbj.isNotEmpty() && rawKcbj != "主修" && (rawKsxz.isEmpty() || rawKsxz == "正常考试")) return rawKcbj
        return rawKsxz.ifEmpty { "正常考试" }
    }

    fun getDefaultAcademicYear(today: LocalDate = LocalDate.now()): Int {
        return if (today.monthValue >= 8) today.year else today.year - 1
    }

    fun isDefaultFirstSemester(today: LocalDate = LocalDate.now()): Boolean {
        return today.monthValue >= 8 || today.monthValue == 1
    }

    private data class CourseSlotFingerprint(
        val name: String,
        val dayOfWeek: Int,
        val startSection: Int,
        val endSection: Int,
        val weeks: List<Int>,
        val location: String
    )

    /**
     * 轻量纯本地调课变动比对：仅比对教务同步课程（忽略用户手动加课），
     * 让「刷新课表 · 检查调课」可直接告诉学生是否发生换教室/调时间/增删课。
     */
    fun summarizeCourseRefreshDiff(
        previousCourses: List<CourseItem>,
        nextCourses: List<CourseItem>,
        practiceCount: Int = 0
    ): CourseRefreshDiffSummary {
        val prevSynced = previousCourses.filter { !it.isManual }
        val nextSynced = nextCourses.filter { !it.isManual }
        val practiceTag = if (practiceCount > 0) "（含实践 ${practiceCount} 门）" else ""

        if (prevSynced.isEmpty()) {
            return CourseRefreshDiffSummary(
                hasChanges = nextSynced.isNotEmpty(),
                addedCount = nextSynced.size,
                message = "课表已同步：共 ${nextSynced.size} 条课程$practiceTag"
            )
        }

        fun toFp(c: CourseItem) = CourseSlotFingerprint(
            name = c.name.trim(),
            dayOfWeek = c.dayOfWeek,
            startSection = c.startSection,
            endSection = c.endSection,
            weeks = c.weeks.distinct().sorted(),
            location = c.location.trim()
        )

        val prevCounts = LinkedHashMap<CourseSlotFingerprint, Int>()
        for (c in prevSynced) {
            val fp = toFp(c)
            prevCounts[fp] = (prevCounts[fp] ?: 0) + 1
        }
        val nextCounts = LinkedHashMap<CourseSlotFingerprint, Int>()
        for (c in nextSynced) {
            val fp = toFp(c)
            nextCounts[fp] = (nextCounts[fp] ?: 0) + 1
        }

        val added = mutableListOf<CourseSlotFingerprint>()
        val removed = mutableListOf<CourseSlotFingerprint>()
        for ((fp, cnt) in nextCounts) {
            val diff = cnt - (prevCounts[fp] ?: 0)
            repeat(diff.coerceAtLeast(0)) { added.add(fp) }
        }
        for ((fp, cnt) in prevCounts) {
            val diff = cnt - (nextCounts[fp] ?: 0)
            repeat(diff.coerceAtLeast(0)) { removed.add(fp) }
        }

        if (added.isEmpty() && removed.isEmpty()) {
            return CourseRefreshDiffSummary(
                hasChanges = false,
                message = "课表已是最新，暂无调课或教室变动（共 ${nextSynced.size} 条）"
            )
        }

        // Pair up added & removed slots sharing the same course name as schedule/room adjustments
        val remByName = LinkedHashMap<String, MutableList<CourseSlotFingerprint>>()
        for (fp in removed) {
            remByName.getOrPut(fp.name) { mutableListOf() }.add(fp)
        }
        val pureAdded = mutableListOf<CourseSlotFingerprint>()
        val adjustedNames = LinkedHashSet<String>()
        var adjustedCount = 0
        for (fp in added) {
            val bucket = remByName[fp.name]
            if (bucket != null && bucket.isNotEmpty()) {
                bucket.removeAt(0)
                adjustedCount++
                if (fp.name.isNotEmpty()) adjustedNames.add(fp.name)
            } else {
                pureAdded.add(fp)
            }
        }
        val pureRemoved = remByName.values.flatten()

        val changedNames = LinkedHashSet<String>().apply {
            addAll(adjustedNames)
            pureAdded.forEach { if (it.name.isNotEmpty()) add(it.name) }
            pureRemoved.forEach { if (it.name.isNotEmpty()) add(it.name) }
        }.toList()

        val parts = mutableListOf<String>()
        if (adjustedCount > 0) parts.add("调整 ${adjustedCount} 处")
        if (pureAdded.isNotEmpty()) parts.add("新增 ${pureAdded.size} 条")
        if (pureRemoved.isNotEmpty()) parts.add("减少 ${pureRemoved.size} 条")

        val sampleText = when {
            changedNames.isEmpty() -> ""
            changedNames.size == 1 -> "（《${changedNames[0]}》）"
            else -> "（《${changedNames[0]}》等 ${changedNames.size} 门）"
        }

        return CourseRefreshDiffSummary(
            hasChanges = true,
            addedCount = pureAdded.size,
            adjustedCount = adjustedCount,
            removedCount = pureRemoved.size,
            changedCourseNames = changedNames,
            message = "发现调课变动：${parts.joinToString("、")}$sampleText，已更新并保留手动调课"
        )
    }

    /**
     * 期末周智能默认学期裁决（纯函数，JVM 可测）：
     * 广海正方常在期末周（如 12 月底）提前将下拉框默认翻到“下一学期”，但下学期课表尚未排课（0 门）。
     * - 若用户本机已有在读学期且今天仍在 [semesterStartDate, semesterStartDate + totalWeeks) 内，
     *   而教务默认已提前切到其他学期，则优先默认定位当前在读学期；
     * - 若新装用户无本地学期记录，且正值 12 月（秋季第一学期期末）而教务已提前切到第二学期（xqm=12），
     *   优先默认定位同年的第一学期（xqm=3），避免首次一键全同步直接撞上空课表。
     */
    internal data class SmartTermSelection(
        val yearIndex: Int,
        val semesterIndex: Int,
        val adjustedFromServerPreFlip: Boolean,
        val serverDefaultLabel: String = ""
    )

    internal fun resolveSmartDefaultTerm(
        termOpts: TermOptionsPayload,
        savedYearCode: String,
        savedSemesterCode: String,
        semesterStartDate: String,
        totalWeeks: Int,
        today: LocalDate = LocalDate.now()
    ): SmartTermSelection {
        val defYIdx = termOpts.defaultYearIndex.coerceIn(0, (termOpts.yearOptions.size - 1).coerceAtLeast(0))
        val defSIdx = termOpts.defaultSemesterIndex.coerceIn(0, (termOpts.semesterOptions.size - 1).coerceAtLeast(0))
        val defY = termOpts.yearOptions.getOrNull(defYIdx)
        val defS = termOpts.semesterOptions.getOrNull(defSIdx)
        val serverLabel = listOfNotNull(defY?.text, defS?.text).joinToString(" ").trim()

        val cleanSavedY = savedYearCode.trim()
        val cleanSavedS = savedSemesterCode.trim()
        if (cleanSavedY.isNotEmpty() && cleanSavedS.isNotEmpty()) {
            val start = try { LocalDate.parse(semesterStartDate.trim()) } catch (_: Exception) { null }
            val inActiveTerm = start != null && !today.isBefore(start) &&
                today.isBefore(start.plusWeeks(totalWeeks.coerceIn(1, 30).toLong()))
            if (inActiveTerm && (defY?.value != cleanSavedY || defS?.value != cleanSavedS)) {
                val matchedY = termOpts.yearOptions.indexOfFirst { it.value == cleanSavedY }
                val matchedS = termOpts.semesterOptions.indexOfFirst { it.value == cleanSavedS }
                if (matchedY >= 0 && matchedS >= 0) {
                    return SmartTermSelection(
                        yearIndex = matchedY,
                        semesterIndex = matchedS,
                        adjustedFromServerPreFlip = true,
                        serverDefaultLabel = serverLabel
                    )
                }
            }
        } else if (today.monthValue == 12 && defS?.value == "12") {
            val firstSemIdx = termOpts.semesterOptions.indexOfFirst { it.value == "3" }
            if (firstSemIdx >= 0) {
                return SmartTermSelection(
                    yearIndex = defYIdx,
                    semesterIndex = firstSemIdx,
                    adjustedFromServerPreFlip = true,
                    serverDefaultLabel = serverLabel
                )
            }
        }
        return SmartTermSelection(
            yearIndex = defYIdx,
            semesterIndex = defSIdx,
            adjustedFromServerPreFlip = false,
            serverDefaultLabel = serverLabel
        )
    }
}
