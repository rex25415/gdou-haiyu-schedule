package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.sync.GdouSyncCourseParsing
import io.github.rex25415.haiyu.schedule.sync.GdouSyncEndpoints
import io.github.rex25415.haiyu.schedule.sync.GdouSyncHtmlParser
import io.github.rex25415.haiyu.schedule.sync.extractJsonPageMeta
import io.github.rex25415.haiyu.schedule.sync.isPrimeStudyRoom
import io.github.rex25415.haiyu.schedule.sync.mapCourseItems
import io.github.rex25415.haiyu.schedule.sync.mapExamItems
import io.github.rex25415.haiyu.schedule.sync.mapGradeItems
import io.github.rex25415.haiyu.schedule.sync.mapLevelExamItems
import io.github.rex25415.haiyu.schedule.sync.normalizeEmptyRooms
import io.github.rex25415.haiyu.schedule.sync.sanitizeWarmExamEndpoint
import io.github.rex25415.haiyu.schedule.sync.sanitizeWarmGradeEndpoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * v4 拆分后的纯解析/映射层独立 JVM 单测：不启 HTTP、不构造引擎，直接验证
 * GdouSyncHtmlParser / GdouSyncCourseParsing / GdouSyncJsonMapping / GdouSyncEndpoints 的行为。
 */
class GdouSyncParserMappingTest {

    private fun obj(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject

    @Test
    fun termOptionsMapperBuildsSlicedYearsAndPrettySemesters() {
        val html = """
            <html><body>
            <select id="xnm">
                <option value="2019">2019-2020</option><option value="2020">2020-2021</option>
                <option value="2021">2021-2022</option><option value="2022">2022-2023</option>
                <option value="2023">2023-2024</option><option value="2024">2024-2025</option>
                <option value="2025">2025-2026</option><option value="2026" selected="selected">2026-2027</option>
            </select>
            <select id="xqm"><option value="12">2</option><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val payload = GdouSyncHtmlParser.buildTermOptionsPayload(html)
        assertTrue("valid options page must produce a payload", payload != null)
        // 默认年 index=7 → 前后各 3 年切片，但前面只有 7 个 → start=4 → [2023,2024,2025,2026]
        assertEquals(listOf("2023", "2024", "2025", "2026"), payload!!.yearOptions.map { it.value })
        assertEquals(3, payload.defaultYearIndex)
        assertEquals("2026", payload.yearOptions[payload.defaultYearIndex].value)
        assertEquals(listOf("12", "3"), payload.semesterOptions.map { it.value })
        assertEquals(listOf("第二学期", "第一学期"), payload.semesterOptions.map { it.text })
        assertEquals(1, payload.defaultSemesterIndex)
        assertFalse(payload.isFallback)

        // 缺少任一 select 时必须返回 null，交由调用方回退，绝不伪造 fallback 选项
        assertNull(GdouSyncHtmlParser.buildTermOptionsPayload("<html><body>no selects</body></html>"))
        assertNull(
            GdouSyncHtmlParser.buildTermOptionsPayload(
                """<select id="xnm"><option value="2026">2026-2027</option></select>"""
            )
        )
    }

    @Test
    fun menuParserExtractsAllModuleEndpointFamiliesAndDynamicLinks() {
        val html = """
            <html><body><div id="cdNav"></div>
            <a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','个人课表查询')">课表</a>
            <a onclick="clickMenu('N305005','/cjcx/cjcx_cxDgXscj.html','学生成绩查询')">成绩</a>
            <a onclick="clickMenu('N305010','/cjcx/djkscx_cxXsDjksxxIndex.html','等级考试成绩查询')">等级考</a>
            <a onclick="clickMenu('N358105','/kwgl/kscx_cxXsksxxIndex.html','考试信息查询')">考试</a>
            <a onclick="clickMenu('N401605','/xspjgl/xspj_cxXspjIndex.html','学生评价')">评价</a>
            </body></html>
        """.trimIndent()
        val menu = GdouSyncHtmlParser.parseMenuEndpoints(html)
        assertTrue(menu.scheduleIndexEps.contains("/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"))
        assertTrue(menu.scheduleDataEps.contains("/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"))
        assertTrue(menu.gradeEps.contains("/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005"))
        assertTrue(menu.levelExamEps.contains("/cjcx/djkscx_cxXsDjksxxIndex.html?doType=query&gnmkdm=N305010"))
        assertTrue(menu.examEps.contains("/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"))
        assertTrue(menu.dynamicLinks.any { it.title.contains("评价") && it.code == "N401605" })
        assertEquals(5, menu.dynamicLinks.size)

        assertEquals("/cjcx/cjcx_cxDgXscj.html", GdouSyncHtmlParser.stripProxyPrefix("https://jw.gdou.edu.cn/cjcx/cjcx_cxDgXscj.html"))
        assertEquals(
            "/cjcx/cjcx_cxDgXscj.html",
            GdouSyncHtmlParser.stripProxyPrefix("/https/0123456789abcdef0123/cjcx/cjcx_cxDgXscj.html")
        )
        assertEquals("/kbcx/x.html", GdouSyncHtmlParser.stripProxyPrefix("kbcx/x.html"))
    }

    @Test
    fun htmlClassifierSeparatesEvalAuthAndJwWrappedPages() {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        assertTrue(GdouSyncHtmlParser.isAuthExpiredHtml(loginForm))
        assertFalse(GdouSyncHtmlParser.isEvalInterceptHtml(loginForm))
        assertTrue(GdouSyncHtmlParser.hasAuthFormDom(loginForm))

        val evalHtml = "<html><title>提示</title></head><body><p>你有课程未通过，请点击查看详情并确认后方可进行后续操作</p></body></html>"
        assertTrue(GdouSyncHtmlParser.isEvalInterceptHtml(evalHtml))
        assertFalse(GdouSyncHtmlParser.isAuthExpiredHtml(evalHtml))

        val jwPage = """
            <html><head><title>学生课表查询</title></head><body>
            <div id="cdNav"></div>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <script>function timeout(){ alert("会话已过期，请重新登录"); }</script>
            </body></html>
        """.trimIndent()
        assertTrue(GdouSyncHtmlParser.hasJwModuleDom(jwPage))
        assertFalse(GdouSyncHtmlParser.isAuthExpiredHtml(jwPage))
        assertFalse(GdouSyncHtmlParser.isEvalInterceptHtml(jwPage))

        assertTrue(GdouSyncHtmlParser.classifyNonJsonHtml("<p>无操作权限</p>", "x").contains("暂未开放"))
        assertEquals("x", GdouSyncHtmlParser.classifyNonJsonHtml("<p>nothing</p>", "x"))
    }

    @Test
    fun courseParsingRulesPreserveWeekSectionDayAndNameBehavior() {
        assertEquals(listOf(1, 3, 5, 7, 8), GdouSyncCourseParsing.parseWeeks("1-8周(单),8周"))
        assertEquals(listOf(1, 2, 3, 4, 9, 10), GdouSyncCourseParsing.parseWeeks("1-4，9-10"))
        assertEquals(listOf(2, 4, 6), GdouSyncCourseParsing.parseWeeks("2-6周(双)"))
        assertTrue(GdouSyncCourseParsing.parseWeeks("无").isEmpty())
        assertEquals(1 to 4, GdouSyncCourseParsing.parseSectionRange("1-4"))
        assertEquals(3 to 3, GdouSyncCourseParsing.parseSectionRange("第3节"))
        assertNull(GdouSyncCourseParsing.parseSectionRange("0-2"))
        assertEquals(4, GdouSyncCourseParsing.parseDayOfWeek("星期四"))
        assertEquals(2, GdouSyncCourseParsing.parseDayOfWeek("2"))
        assertNull(GdouSyncCourseParsing.parseDayOfWeek("星期八"))
        assertEquals("海洋科学导论(必修)", GdouSyncCourseParsing.normalizeCourseName("(必修)海洋科学导论"))
        assertEquals("高等数学", GdouSyncCourseParsing.normalizeCourseName("高等数学"))
        assertEquals("正常的备注", GdouSyncCourseParsing.normalizeCourseRemark(" 正常的备注 "))
        assertEquals("", GdouSyncCourseParsing.normalizeCourseRemark("无"))
        assertEquals(2026, GdouSyncCourseParsing.getDefaultAcademicYear(LocalDate.of(2026, 8, 31)))
        assertEquals(2025, GdouSyncCourseParsing.getDefaultAcademicYear(LocalDate.of(2026, 7, 31)))
        assertTrue(GdouSyncCourseParsing.isDefaultFirstSemester(LocalDate.of(2026, 8, 31)))
        assertTrue(GdouSyncCourseParsing.isDefaultFirstSemester(LocalDate.of(2026, 1, 15)))
        assertFalse(GdouSyncCourseParsing.isDefaultFirstSemester(LocalDate.of(2026, 3, 1)))
    }

    @Test
    fun jsonMappersPreserveCourseGradeExamAndLevelExamFields() {
        val root = obj(
            """
            {
              "kbList": [
                {"kcmc":"(必修)海洋科学导论","xm":"张教授","cdmc":"钟海楼0203","xqj":"星期二","jcs":"1-2","zcd":"1-16周(单)","xf":"3.0","kcxzmc":"专业课","khfsmc":"考试","jxbmc":"1班","zxs":"32","xkbz":"无"},
                {"kcmc":"(必修)海洋科学导论","xm":"张教授","cdmc":"钟海楼0203","xqj":"2","jcs":"3-4","zcd":"1-16周(单)","xf":"3.0"},
                {"kcmc":"","xqj":"1","jcs":"1-2","zcd":"1-16周"}
              ],
              "sjkList": [
                {"kcmc":"海洋认识实习","jsxm":"王老师","qsjsz":"第17-18周","xf":"1.5","zxs":"2周","cdmc":"实习基地"}
              ]
            }
            """.trimIndent()
        )
        val kbList = (root["kbList"] as JsonArray).map { it as JsonObject }
        val sjkList = (root["sjkList"] as JsonArray).map { it as JsonObject }
        val mapped = mapCourseItems(kbList, sjkList)
        assertEquals(2, mapped.courses.size)
        assertEquals("海洋科学导论(必修)", mapped.courses[0].name)
        assertEquals("钟海楼0203", mapped.courses[0].location)
        assertEquals(1, mapped.courses[0].startSection)
        assertEquals(2, mapped.courses[0].endSection)
        assertEquals("", mapped.courses[0].note)
        assertEquals(1, mapped.practiceCourses.size)
        val practice = mapped.practiceCourses[0]
        assertEquals("海洋认识实习", practice.name)
        assertEquals("第17-18周", practice.weeksText)
        assertEquals(listOf(17, 18), practice.weeks)
        assertEquals("实践环节", practice.courseType)
        assertTrue(practice.note.contains("地点:实习基地"))
        assertTrue(practice.note.contains("2周学时"))
        val merged = GdouSyncCourseParsing.mergeAndDistinctCourses(mapped.courses)
        assertEquals(1, merged.size)
        assertEquals(1, merged[0].startSection)
        assertEquals(4, merged[0].endSection)

        val grade = mapGradeItems(
            listOf(
                obj(
                    """{"kcmc":"高等数学A","xnmmc":"2025-2026","xqmmc":"1","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试","pscj":"80","kcxzmc":"公共基础课","jsxm":"李老师"}"""
                ),
                obj("""{"kcmc":"高等数学A","xnmmc":"2025-2026","xqmmc":"1","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试","pscj":"80"}"""),
                obj("""{"kcmc":""}""")
            )
        )
        assertEquals("duplicate grade keys must be deduplicated", 1, grade.size)
        assertEquals("高等数学A", grade[0].courseName)
        assertEquals("第一学期", grade[0].semester)
        assertEquals("92", grade[0].score)
        assertEquals(4.2, grade[0].gradePoint, 0.0001)
        assertEquals(5.0, grade[0].credit, 0.0001)
        assertEquals("平时:80", grade[0].breakdown)
        assertEquals("公共基础课", grade[0].courseType)
        assertEquals("李老师", grade[0].teacher)
        assertFalse(grade[0].isSimulated)

        val exams = mapExamItems(
            listOf(obj("""{"kcmc":"大学物理","xnmc":"2026-2027","xqmmc":"1","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区","ksmc":"期末考试","ksfs":"闭卷"}""")),
            "2026", "3", "2026"
        )
        assertEquals(1, exams.size)
        assertEquals("2026-2027", exams[0].academicYear)
        assertEquals("第一学期", exams[0].semester)
        assertEquals("期末考试 · 闭卷", exams[0].examType)
        assertEquals("实验楼306", exams[0].location)
        assertEquals("12", exams[0].seatNumber)
        assertEquals("湖光校区", exams[0].campus)
        assertFalse(exams[0].isManual)

        val levels = mapLevelExamItems(
            listOf(
                obj("""{"djksmc":"大学英语四级","cj":"542","ksrq":"2026-06","tlcj":"200","ydcj":"190"}"""),
                obj("""{"djksmc":"大学英语四级","cj":"542","ksrq":"2026-06"}"""),
                obj("""{"djksmc":"","cj":"1"}""")
            )
        )
        assertEquals("duplicate level-exam keys must be deduplicated", 1, levels.size)
        assertEquals("大学英语四级", levels[0].examName)
        assertEquals("542", levels[0].score)
        assertEquals("2026-06", levels[0].examDate)
        assertTrue(levels[0].detail.contains("听力:200"))
        assertTrue(levels[0].detail.contains("阅读:190"))
    }

    @Test
    fun jsonPageMetaAndEmptyRoomMappersKeepExistingFilters() {
        val meta = extractJsonPageMeta(obj("""{"items":[{"a":1}],"totalPage":3,"totalResult":5}"""))
        assertEquals(1, meta.first.size)
        assertEquals(3, meta.totalPage)
        assertEquals(5, meta.totalResult)
        assertTrue(meta.hasTotalResult)
        val arr = extractJsonPageMeta(Json.parseToJsonElement("""[{"a":1},{"a":2}]"""))
        assertEquals(2, arr.first.size)
        assertEquals(2, arr.totalResult)
        assertFalse(arr.hasTotalResult)
        val empty = extractJsonPageMeta(Json.parseToJsonElement("{}"))
        assertEquals(0, empty.totalResult)
        assertEquals(1, empty.totalPage)

        val rooms = normalizeEmptyRooms(
            listOf(
                obj("""{"cdmc":"钟海楼0203","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"}"""),
                obj("""{"cdmc":"线上教学平台","jxlmc":"线上教学","cdlbmc":"网络教室"}"""),
                obj("""{"cdmc":"语音室101","jxlmc":"实验楼","cdlbmc":"语音室"}"""),
                obj("""{"cdmc":"钟海楼0301","cdlbmc":"普通教室","zws":"60"}""")
            ),
            "湖光"
        )
        assertEquals("non-study rooms (线上教学/网络教室) must be filtered; non-prime rooms remain listed", 3, rooms.size)
        val first = rooms.values.first()
        assertEquals("钟海楼0203", first.roomName)
        assertEquals("钟海楼", first.building)
        assertEquals("多媒体教室", first.roomType)
        assertEquals("120", first.seats)
        assertEquals("湖光校区", first.campus)
        val prefixed = rooms.values.last()
        assertEquals("钟海楼", prefixed.building)
        assertEquals("湖光", prefixed.campus)
        assertTrue(isPrimeStudyRoom(first))
        val nonPrimeRoom = rooms.values.first { it.roomName == "语音室101" }
        assertEquals("实验楼", nonPrimeRoom.building)
        assertFalse("语音室 stays in the room list but must not be counted as a prime study room", isPrimeStudyRoom(nonPrimeRoom))
        assertFalse(
            isPrimeStudyRoom(
                EmptyClassroomItem(roomName = "语音室101", building = "实验楼", roomType = "语音室", seats = "40", campus = "湖光")
            )
        )
        assertFalse(
            isPrimeStudyRoom(
                EmptyClassroomItem(roomName = "钟海楼0203", building = "工程训练中心", roomType = "普通教室", seats = "40", campus = "湖光")
            )
        )
    }

    @Test
    fun warmEndpointSanitizersAcceptOnlyWhitelistedRelativeModulePaths() {
        val grade = "/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305005"
        val exam = "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"
        assertEquals(grade, sanitizeWarmGradeEndpoint(grade))
        assertEquals(exam, sanitizeWarmExamEndpoint(exam))
        assertNull(sanitizeWarmGradeEndpoint("https://evil.example/cjcx/x.html"))
        assertNull(sanitizeWarmGradeEndpoint("/cjcx/cjcx_cx.html\nX-Evil: 1"))
        assertNull(sanitizeWarmGradeEndpoint("/cjcx/djkscx_cxXsDjksxxIndex.html?doType=query&gnmkdm=N305010"))
        assertNull(sanitizeWarmGradeEndpoint("/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"))
        assertNull(sanitizeWarmGradeEndpoint(" /cjcx/cjcx_cx.html\\evil"))
        assertNull(sanitizeWarmExamEndpoint("/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005"))
        assertNull(sanitizeWarmExamEndpoint("//evil.example/kwgl/kscx_x.html"))
        assertNull(sanitizeWarmExamEndpoint("/kwgl/kscx/a b.html"))

        assertEquals("/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default", GdouSyncEndpoints.TERM_OPTIONS)
        assertEquals("/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305005", GdouSyncEndpoints.GRADE_PRIMARY)
        assertEquals("/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105", GdouSyncEndpoints.EXAM_PRIMARY)
        assertEquals(6, GdouSyncEndpoints.defaultGradeEndpoints.size)
        assertEquals(2, GdouSyncEndpoints.defaultExamEndpoints.size)
        assertEquals(2, GdouSyncEndpoints.defaultLevelExamEndpoints.size)
        assertEquals(GdouSyncEndpoints.GRADE_PRIMARY, GdouSyncEndpoints.defaultGradeEndpoints.first())
        assertEquals(GdouSyncEndpoints.EXAM_PRIMARY, GdouSyncEndpoints.defaultExamEndpoints.first())
        assertEquals(GdouSyncEndpoints.LEVEL_EXAM_PRIMARY, GdouSyncEndpoints.defaultLevelExamEndpoints.first())
    }
}
