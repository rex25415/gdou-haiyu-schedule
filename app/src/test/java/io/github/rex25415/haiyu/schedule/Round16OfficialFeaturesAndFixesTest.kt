package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.CampusOfficialService
import io.github.rex25415.haiyu.schedule.data.looksLikeServerBreakdown
import io.github.rex25415.haiyu.schedule.data.mergeSyncedGrades
import io.github.rex25415.haiyu.schedule.data.planClearAllAcademicData
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.OfficialCreditAuditSnapshot
import io.github.rex25415.haiyu.schedule.model.OfficialCreditModule
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.GdouSyncCourseParsing
import io.github.rex25415.haiyu.schedule.sync.GdouSyncHtmlParser
import io.github.rex25415.haiyu.schedule.sync.GdouSyncScript
import io.github.rex25415.haiyu.schedule.sync.InMemoryGdouCookieStore
import io.github.rex25415.haiyu.schedule.sync.NativeCallResult
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import io.github.rex25415.haiyu.schedule.sync.SessionCheckResult
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.sync.TermOption
import io.github.rex25415.haiyu.schedule.sync.TermOptionsPayload
import io.github.rex25415.haiyu.schedule.sync.mapCourseItems
import io.github.rex25415.haiyu.schedule.sync.mapGradeItems
import io.github.rex25415.haiyu.schedule.sync.parseGradeBreakdownHtml
import io.github.rex25415.haiyu.schedule.sync.parseOfficialAcademicAuditHtml
import io.github.rex25415.haiyu.schedule.sync.parsePortalMessagesJson
import io.github.rex25415.haiyu.schedule.ui.components.computeTermWorkload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Round16OfficialFeaturesAndFixesTest {

    private data class MockHttpReq(
        val method: String,
        val pathWithQuery: String,
        val headers: Map<String, String>,
        val body: String
    ) {
        val path: String get() = pathWithQuery.substringBefore("?")
        val query: String get() = pathWithQuery.substringAfter("?", "")
    }

    private data class MockHttpResp(
        val status: Int,
        val body: String = "",
        val headers: List<Pair<String, String>> = emptyList()
    )

    private class LocalMiniHttpServer(
        private val handler: (MockHttpReq) -> MockHttpResp
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val pool = Executors.newCachedThreadPool()
        val baseUrl: String = "http://127.0.0.1:${socket.localPort}"

        init {
            pool.execute {
                while (running.get()) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    pool.execute {
                        client.use { s ->
                            s.soTimeout = 5000
                            val input = BufferedInputStream(s.getInputStream())
                            val headerBuf = StringBuilder()
                            var contentLen = 0
                            while (true) {
                                val line = readAsciiLine(input) ?: return@use
                                if (line.isEmpty()) break
                                headerBuf.append(line).append('\n')
                            }
                            val lines = headerBuf.toString().lines().filter { it.isNotEmpty() }
                            if (lines.isEmpty()) return@use
                            val firstParts = lines[0].split(" ")
                            if (firstParts.size < 2) return@use
                            val method = firstParts[0].trim()
                            val pathWithQuery = firstParts[1].trim()
                            val headers = LinkedHashMap<String, String>()
                            for (i in 1 until lines.size) {
                                val idx = lines[i].indexOf(':')
                                if (idx > 0) {
                                    val k = lines[i].substring(0, idx).trim().lowercase()
                                    val v = lines[i].substring(idx + 1).trim()
                                    headers[k] = v
                                    if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
                                }
                            }
                            val bodyBytes = if (contentLen > 0) {
                                val buf = ByteArray(contentLen)
                                var read = 0
                                while (read < contentLen) {
                                    val n = input.read(buf, read, contentLen - read)
                                    if (n <= 0) break
                                    read += n
                                }
                                buf.copyOf(read)
                            } else ByteArray(0)

                            val resp = handler(
                                MockHttpReq(
                                    method = method,
                                    pathWithQuery = pathWithQuery,
                                    headers = headers,
                                    body = bodyBytes.toString(Charsets.UTF_8)
                                )
                            )
                            val payload = resp.body.toByteArray(Charsets.UTF_8)
                            val statusText = when (resp.status) {
                                200 -> "OK"
                                302 -> "Found"
                                404 -> "Not Found"
                                else -> "Status"
                            }
                            val sb = StringBuilder()
                            sb.append("HTTP/1.1 ${resp.status} $statusText\r\n")
                            for ((k, v) in resp.headers) {
                                sb.append("$k: $v\r\n")
                            }
                            sb.append("Content-Length: ${payload.size}\r\n")
                            sb.append("Connection: close\r\n\r\n")
                            val out = s.getOutputStream()
                            out.write(sb.toString().toByteArray(Charsets.UTF_8))
                            if (payload.isNotEmpty()) out.write(payload)
                            out.flush()
                        }
                    }
                }
            }
        }

        private fun readAsciiLine(input: BufferedInputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) return if (sb.isEmpty()) null else sb.toString()
                if (b == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                    return sb.toString()
                }
                sb.append(b.toChar())
            }
        }

        override fun close() {
            running.set(false)
            try { socket.close() } catch (_: Exception) {}
            pool.shutdownNow()
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // 1. P0 Bugfix: normal students without failed-course gate receive Zhengfang V9 mobile/responsive home HTML
    @Test
    fun verifySessionAcceptsZhengfangV9MobileResponsiveHomePageWhileRejectingUnknown200() = runBlocking {
        val mobileHomeHtml = """
            <html><head><title>教学管理信息服务平台</title></head><body>
            <input type="hidden" id="ydsfkqqkgn" value="1" />
            <input type="hidden" id="currentYhm" value="student" />
            <script>fetch('/xtgl/index_cxHomeList.html'); fetch('/xtgl/index_cxAllAppListNoHearder.html');</script>
            </body></html>
        """.trimIndent()
        assertTrue(GdouSyncHtmlParser.hasJwModuleDom(mobileHomeHtml))
        assertFalse(GdouSyncHtmlParser.isAuthExpiredHtml(mobileHomeHtml))

        LocalMiniHttpServer { req ->
            if (req.path == "/xtgl/index_initMenu.html") {
                MockHttpResp(200, body = mobileHomeHtml)
            } else {
                MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
            assertTrue("V9 responsive home page must be Ready, got $res", res is SessionCheckResult.Ready)
            assertTrue(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
        }
    }

    // 2. P1 Bugfix: ON_CAMPUS authStartUrl goes straight to official CAS /sso/jziotlogin
    @Test
    fun onCampusAuthStartUrlUsesDirectCasSsoService() {
        assertEquals(GdouSyncScript.URL_JW_SSO_SERVICE, SyncChannel.ON_CAMPUS.authStartUrl())
        assertTrue(GdouSyncScript.isUrlOnPortalLoginPath(SyncChannel.ON_CAMPUS.authStartUrl()))
    }

    // 3. P0 Bugfix: End-of-term quickRefresh falls back to active saved term when pre-flipped next term has 0 courses
    @Test
    fun quickRefreshFallsBackToActiveTermWhenServerPreFlippedToEmptyNextTerm() = runBlocking {
        val optionsHtml = """
            <html><body><div id="cdNav"></div>
            <select id="xnm"><option value="2026" selected>2026-2027</option><option value="2025">2025-2026</option></select>
            <select id="xqm"><option value="3">1</option><option value="12" selected>2</option></select>
            </body></html>
        """.trimIndent()
        val term1CoursesJson = """
            {"kbList":[{"kcmc":"数据结构","xm":"林老师","cdmc":"广学楼201","xqj":"1","jcs":"1-2","zcd":"1-16周","xf":"4.0","khfsmc":"考试","kcxszc":"讲课:48,实验:16","xkrs":"62","zyhxkcbj":"1","xqmc":"湖光校区"}],"sjkList":[]}
        """.trimIndent()
        val emptyTerm2Json = """{"kbList":[],"sjkList":[]}"""
        val calJson = """[{"zs":"1","qsrq":"2026-08-31"},{"zs":"19","qsrq":"2027-01-04"}]"""
        val jsonHeaders = listOf("Content-Type" to "application/json")

        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> MockHttpResp(200, body = optionsHtml)
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(200, headers = jsonHeaders, body = calJson)
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    if (req.body.contains("xqm=12")) MockHttpResp(200, headers = jsonHeaders, body = emptyTerm2Json)
                    else MockHttpResp(200, headers = jsonHeaders, body = term1CoursesJson)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(
                context = null,
                preferredChannel = SyncChannel.ON_CAMPUS,
                savedYear = "2026",
                savedSem = "3",
                savedTermLabel = "2026-2027 第一学期"
            )
            assertTrue("should fall back cleanly to Term 1 instead of failing: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            val ok = outcome as QuickRefreshNativeOutcome.Success
            assertEquals("2026", ok.yearCode)
            assertEquals("3", ok.semesterCode)
            assertEquals("2026-2027 第一学期", ok.termLabel)
            assertEquals(1, ok.courses.size)
            assertTrue(ok.courses[0].isMajorCore)
            assertEquals("讲课:48,实验:16", ok.courses[0].hourBreakdown)
            assertEquals("62", ok.courses[0].enrolledCount)
            assertTrue(ok.summary.contains("下学期暂未排课"))
        }
    }

    // 4. Smart term picker default during finals week
    @Test
    fun smartDefaultTermKeepsActiveTermWhenServerPreFlipsDuringFinals() {
        val opts = TermOptionsPayload(
            yearOptions = listOf(TermOption("2026", "2026-2027"), TermOption("2025", "2025-2026")),
            semesterOptions = listOf(TermOption("3", "第一学期"), TermOption("12", "第二学期")),
            defaultYearIndex = 0,
            defaultSemesterIndex = 1 // server pre-flipped to Term 2
        )
        // Existing synced student in Week 18 (2026-12-29)
        val activeSel = GdouSyncCourseParsing.resolveSmartDefaultTerm(
            termOpts = opts,
            savedYearCode = "2026",
            savedSemesterCode = "3",
            semesterStartDate = "2026-08-31",
            totalWeeks = 19,
            today = LocalDate.of(2026, 12, 29)
        )
        assertEquals(0, activeSel.yearIndex)
        assertEquals(0, activeSel.semesterIndex)
        assertTrue(activeSel.adjustedFromServerPreFlip)

        // Fresh install in December with no saved term
        val freshDecSel = GdouSyncCourseParsing.resolveSmartDefaultTerm(
            termOpts = opts,
            savedYearCode = "",
            savedSemesterCode = "",
            semesterStartDate = "2026-08-31",
            totalWeeks = 19,
            today = LocalDate.of(2026, 12, 29)
        )
        assertEquals(0, freshDecSel.semesterIndex)
        assertTrue(freshDecSel.adjustedFromServerPreFlip)

        // After semester ends (2027-02-25), trust server default Term 2!
        val nextTermSel = GdouSyncCourseParsing.resolveSmartDefaultTerm(
            termOpts = opts,
            savedYearCode = "2026",
            savedSemesterCode = "3",
            semesterStartDate = "2026-08-31",
            totalWeeks = 19,
            today = LocalDate.of(2027, 2, 25)
        )
        assertEquals(1, nextTermSel.semesterIndex)
        assertFalse(nextTermSel.adjustedFromServerPreFlip)
    }

    // 5. Bugfix: Grade primary 910 seamlessly hits GRADE_SECONDARY without warmup, and 404 level exam does not spam false alarm
    @Test
    fun gradePrimary910FastPathsToSecondaryAnd404LevelExamSuppressesFalseAlarm() = runBlocking {
        val warmupHits = AtomicInteger(0)
        val gradeBody = """
            {"items":[{"kcmc":"高等数学","xnm":"2026","xnmmc":"2026-2027","xqm":"3","xqmmc":"1","cj":"88","jd":"3.8","xf":"4.5","kcxzmc":"必修","ksxz":"正常考试","jsxm":"王老师","jxb_id":"JXB_001","tjsj":"2026-12-28 10:00","kkbmmc":"数学与计算机学院","khfsmc":"考试"}],"totalPage":1,"totalResult":1}
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")

        LocalMiniHttpServer { req ->
            when {
                req.path == "/cjcx/cjcx_cxDcListByXs.html" -> MockHttpResp(910, body = "no permission")
                req.path == "/cjcx/cjcx_cxXsgrcj.html" && req.query.contains("doType=query") ->
                    MockHttpResp(200, headers = jsonHeaders, body = gradeBody)
                req.path == "/cjcx/cjcx_cxDgXscj.html" -> {
                    warmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = "<div id='currentYhm'></div>")
                else -> MockHttpResp(404, body = "<title>系统维护页面</title>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.syncModules(SyncChannel.ON_CAMPUS, "grades", "2026", "3", "2026-2027 第一学期")
            assertTrue("grades should succeed via GRADE_SECONDARY: ${outcome.gradesResult}", outcome.gradesResult is NativeCallResult.Success)
            assertEquals("should skip heavy HTML warmup on 910->GRADE_SECONDARY hit", 0, warmupHits.get())
            val data = (outcome.gradesResult as NativeCallResult.Success).data
            assertEquals(1, data.grades.size)
            assertEquals("JXB_001", data.grades[0].jxbId)
            assertEquals("2026-12-28 10:00", data.grades[0].submitTime)
            assertEquals("数学与计算机学院", data.grades[0].college)
            assertEquals("考试", data.grades[0].examMethod)
            assertFalse("notDeployed keeps authoritative=false so old local records stay safe", data.levelExamsAuthoritative)
            assertTrue("all 404 level exams marked notDeployed", data.levelExamsNotDeployed)
            assertFalse("summary must not spam false alarm on 404: ${outcome.summaryText}", outcome.summaryText.contains("等级考未获取"))
        }
    }

    // 6. On-demand grade score breakdown parsing, server-format detection, and live HTTP fallback lookup
    @Test
    fun gradeBreakdownHtmlParserAndOnDemandEngineWorkIncludingBlankJxbIdFallback() = runBlocking {
        val sampleHtml = """
            <table>
              <tr><th>成绩分项</th><th>成绩分项比例</th><th>成绩</th></tr>
              <tr><td>【 平时 】</td><td>40%</td><td>92</td></tr>
              <tr><td>【 期末 】</td><td>60%</td><td>86</td></tr>
              <tr><td>【 总评 】</td><td>&nbsp;</td><td>88</td></tr>
            </table>
        """.trimIndent()
        val parsed = parseGradeBreakdownHtml(sampleHtml)
        assertEquals(3, parsed.components.size)
        assertEquals("平时(40%):92 · 期末(60%):86", parsed.formattedSummary)
        assertTrue("weighted breakdown must be recognized as server breakdown", looksLikeServerBreakdown(parsed.formattedSummary))

        // Verify mergeSyncedGrades retains cached weighted breakdown when next list sync returns empty breakdown
        val cachedGrade = GradeItem(
            academicYear = "2026-2027", semester = "第一学期", courseName = "高等数学",
            score = "88", gradePoint = 3.8, credit = 4.5, breakdown = parsed.formattedSummary, userMemo = "重点复习"
        )
        val freshListGrade = cachedGrade.copy(id = "new-id", breakdown = "", userMemo = "", jxbId = "JXB_001")
        val merged = mergeSyncedGrades(listOf(cachedGrade), listOf(freshListGrade))
        assertEquals(parsed.formattedSummary, merged[0].breakdown)
        assertEquals("重点复习", merged[0].userMemo)
        assertEquals("JXB_001", merged[0].jxbId)

        // End-to-end engine test when grade.jxbId is blank (legacy user data!)
        val gradeLookupBody = """
            {"items":[{"kcmc":"高等数学","xnm":"2026","xqm":"3","cj":"88","jxb_id":"JXB_AUTO_99"}],"totalPage":1,"totalResult":1}
        """.trimIndent()
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cjcx/cjcx_cxXsgrcj.html" -> MockHttpResp(200, body = gradeLookupBody)
                req.path == "/cjcx/cjcx_cxCjxqGjh.html" && req.body.contains("jxb_id=JXB_AUTO_99") ->
                    MockHttpResp(200, body = sampleHtml)
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val legacyGrade = cachedGrade.copy(breakdown = "", jxbId = "")
            val res = engine.fetchGradeScoreBreakdown(SyncChannel.ON_CAMPUS, legacyGrade)
            assertTrue("should auto-resolve jxb_id and return breakdown: $res", res is NativeCallResult.Success)
            assertEquals("平时(40%):92 · 期末(60%):86", (res as NativeCallResult.Success).data.formattedSummary)
        }
    }

    // 7. Official graduation credit audit HTML parser & engine
    @Test
    fun officialAcademicAuditHtmlParserAndEngineExtractCreditTree() = runBlocking {
        val sampleXsxyHtml = """
            <script>
            var html = "<li id='liROOT01' class='' fxfyqjd_id='' xfyqzjdgx=''>" +
                "<div class='title' xfyqjd_id='ROOT01'><p class='title1' id='pROOT01' yxxf='68.5' yqzdxf='160' sftg='0'>" +
                "主修&nbsp;" + $.i18n.get('yqxf')/* 要求学分 */ + ":160&nbsp;" + $.i18n.get('hdxf')/* 获得学分 */ + ":68.5&nbsp;&nbsp;" + $.i18n.get('whdxf')/* 未获得学分 */ + ":91.5</p></div></li>" +
                "<li id='liMOD02' class='' fxfyqjd_id='ROOT01' xfyqzjdgx=''>" +
                "<div class='title' xfyqjd_id='MOD02'><p class='title1' id='pMOD02' yxxf='32' yqzdxf='32' sftg='1'>" +
                "通识教育必修&nbsp;" + $.i18n.get('yqxf')/* 要求学分 */ + ":32&nbsp;" + $.i18n.get('hdxf')/* 获得学分 */ + ":32&nbsp;&nbsp;" + $.i18n.get('whdxf')/* 未获得学分 */ + ":0</p></div></li>" +
                "<li id='liMOD02DUP' class='' fxfyqjd_id='MOD02' xfyqzjdgx=''>" +
                "<div class='title' xfyqjd_id='MOD02DUP'><p class='title1' id='pMOD02DUP' yxxf='32' yqzdxf='32' sftg='1'>" +
                "通识教育必修&nbsp;" + $.i18n.get('yqxf')/* 要求学分 */ + ":32&nbsp;" + $.i18n.get('hdxf')/* 获得学分 */ + ":32&nbsp;&nbsp;" + $.i18n.get('whdxf')/* 未获得学分 */ + ":0</p></div></li>";
            </script>
        """.trimIndent()
        val parsed = parseOfficialAcademicAuditHtml(sampleXsxyHtml)
        assertEquals("redundant identical parent-child wrapper must be collapsed", 2, parsed.size)
        assertEquals("主修", parsed[0].name)
        assertEquals("", parsed[0].parentId)
        assertEquals(160.0, parsed[0].requiredCredits, 0.01)
        assertEquals(68.5, parsed[0].earnedCredits, 0.01)
        assertEquals(91.5, parsed[0].remainingCredits, 0.01)
        assertFalse(parsed[0].passed)
        assertEquals("通识教育必修", parsed[1].name)
        assertEquals("ROOT01", parsed[1].parentId)
        assertTrue(parsed[1].passed)

        LocalMiniHttpServer { req ->
            if (req.path == "/xsxy/xsxyqk_cxXsxyqkIndex.html") MockHttpResp(200, body = sampleXsxyHtml)
            else MockHttpResp(404)
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.fetchOfficialAcademicAudit(SyncChannel.ON_CAMPUS)
            assertTrue("audit fetch should succeed: $res", res is NativeCallResult.Success)
            assertEquals(2, (res as NativeCallResult.Success).data.modules.size)
        }
    }

    // 8. Portal messages JSON parser + JWC public contacts table parser + term workload calculation
    @Test
    fun portalMessagesContactsAndTermWorkloadComputeCorrectly() {
        val msgEl = json.parseToJsonElement(
            """{"items":[{"id":"M1","xxbt":"缓考申请通道已开启","xxnr":"请在考前提交申请","cjsj":"2026-12-28 09:00","clzt":"0"}],"totalPage":1,"totalResult":1}"""
        )
        val msgs = parsePortalMessagesJson(msgEl)
        assertEquals(1, msgs.size)
        assertEquals("缓考申请通道已开启", msgs[0].title)
        assertTrue(msgs[0].isUnread)

        val jwbHtml = """
            <table>
              <tr><td>科室及职务</td><td>姓 名</td><td>办公电话</td><td>办公地点</td></tr>
              <tr><td>考试管理科</td><td>值班老师</td><td>2383010</td><td>主楼201</td></tr>
            </table>
        """.trimIndent()
        val jwb = CampusOfficialService.parseJwcContactsTable(jwbHtml, "教务部")
        assertEquals(1, jwb.size)
        assertEquals("考试管理科", jwb[0].department)
        assertEquals("2383010", jwb[0].phone)
        assertEquals("主楼201", jwb[0].location)

        val collegeHtml = """
            <table>
              <tr><td>学 院</td><td>办公电话</td><td>办公地点</td></tr>
              <tr><td>数学与计算机学院</td><td>2383546</td><td>明德楼A1404</td></tr>
            </table>
        """.trimIndent()
        val colleges = CampusOfficialService.parseJwcContactsTable(collegeHtml, "学院")
        assertEquals(1, colleges.size)
        assertEquals("数学与计算机学院", colleges[0].department)
        assertEquals("2383546", colleges[0].phone)

        val courses = listOf(
            CourseItem(name = "数据结构", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = (1..16).toList(), credit = "4.0", examMethod = "考试", isMajorCore = true, hourBreakdown = "讲课:48,实验:16"),
            CourseItem(name = "数据结构", dayOfWeek = 3, startSection = 3, endSection = 4, weeks = (1..16).toList(), credit = "4.0", examMethod = "考试", isMajorCore = true),
            CourseItem(name = "大学体育", dayOfWeek = 2, startSection = 5, endSection = 6, weeks = (1..12).toList(), credit = "1.0", examMethod = "考查")
        )
        val practices = listOf(PracticeCourseItem(name = "金工实习", credit = "2.0"))
        val workload = computeTermWorkload(courses, practices, totalWeeks = 18)
        assertEquals(2, workload.distinctCourses.size)
        assertEquals(1, workload.examCourses.size)
        assertEquals(1, workload.assessmentCourses.size)
        assertEquals(1, workload.coreCourseCount)
        assertEquals(7.0, workload.totalCredits, 0.01) // 4.0 + 1.0 + 2.0 (deduped 数据结构!)
        assertEquals(6, workload.peakWeekSections) // weeks 1..12 have 2+2+2=6 sections

        // Verify clearAllAcademicData clears officialCreditAudit cleanly
        val snapWithAudit = AppDataSnapshot(
            officialCreditAudit = OfficialCreditAuditSnapshot(
                fetchedAtMs = 1234L,
                modules = listOf(OfficialCreditModule(id = "R1", name = "主修", requiredCredits = 160.0, earnedCredits = 50.0))
            )
        )
        val cleared = planClearAllAcademicData(snapWithAudit, "2026-2027 第一学期", "2026-08-31", 20)
        assertNull(cleared.officialCreditAudit)
    }

    // 9. Unmapped fields mapped cleanly in mapCourseItems & mapGradeItems
    @Test
    fun hiddenOfficialFieldsMappedWithoutRegressingExistingFields() {
        val kbObj = json.parseToJsonElement(
            """{"kcmc":"操作系统","xm":"陈老师","cdmc":"钟海楼0302","xqj":"2","jcs":"3-4","zcd":"1-16周","xf":"3.5","kcxzmc":"必修","khfsmc":"考试","jxbmc":"计科241","zxs":"56","kcxszc":"讲课:40,实验:16","xkrs":"54","zyhxkcbj":"1"}"""
        ) as JsonObject
        val mappedC = mapCourseItems(listOf(kbObj), emptyList()).courses.single()
        assertEquals("讲课:40,实验:16", mappedC.hourBreakdown)
        assertEquals("54", mappedC.enrolledCount)
        assertTrue(mappedC.isMajorCore)

        val grObj = json.parseToJsonElement(
            """{"kcmc":"操作系统","xnm":"2026","xnmmc":"2026-2027","xqm":"3","xqmmc":"1","cj":"91","jd":"4.1","xf":"3.5","jxb_id":"JXB_OS_1","tjsj":"2026-12-27 16:30","kkbmmc":"数学与计算机学院","khfsmc":"考试"}"""
        ) as JsonObject
        val mappedG = mapGradeItems(listOf(grObj)).single()
        assertEquals("JXB_OS_1", mappedG.jxbId)
        assertEquals("2026", mappedG.xnmCode)
        assertEquals("3", mappedG.xqmCode)
        assertEquals("2026-12-27 16:30", mappedG.submitTime)
        assertEquals("数学与计算机学院", mappedG.college)
        assertEquals("考试", mappedG.examMethod)
    }
}
