package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.sync.GdouNativeSyncEngine
import io.github.rex25415.haiyu.schedule.sync.GdouSyncScript
import io.github.rex25415.haiyu.schedule.sync.InMemoryGdouCookieStore
import io.github.rex25415.haiyu.schedule.sync.CampusNetworkState
import io.github.rex25415.haiyu.schedule.sync.NativeCallResult
import io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe
import io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult
import io.github.rex25415.haiyu.schedule.sync.PersistedEmptyRoomContext
import io.github.rex25415.haiyu.schedule.sync.PersistedSemesterInfo
import io.github.rex25415.haiyu.schedule.sync.PersistedTermOptions
import io.github.rex25415.haiyu.schedule.sync.QuickRefreshNativeOutcome
import io.github.rex25415.haiyu.schedule.sync.SessionCheckResult
import io.github.rex25415.haiyu.schedule.sync.SyncChannel
import io.github.rex25415.haiyu.schedule.sync.TermOption
import io.github.rex25415.haiyu.schedule.sync.TermOptionsPayload
import io.github.rex25415.haiyu.schedule.sync.SyncWarmEndpointStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 纯 JVM 端到端原生引擎集成测试（零外部依赖，基于标准 java.net.ServerSocket）：
 * 模拟 WebVPN 头部注入、CAS 302 静默换票、并发课表/成绩/考试分页同步、
 * 新生零成绩快跳、评教/挂科拦截、MFA 二次验证拦截与空教室交集查询。
 */
class GdouNativeSyncEngineTest {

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
                            var prev = -1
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
                            @Suppress("UNUSED_VALUE")
                            prev = 0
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

    @Test
    fun decorativeAuthAssetBlockerOnlyBlocksHeavyWallpapersNotCaptchasOrQr() {
        assertTrue(
            GdouNativeSyncEngine.isHeavyDecorativeAuthAsset(
                "https://webvpn.gdou.edu.cn/https/77726476/authserver/gdouThemeDz/static/dzimages/one1.png?vpn-1"
            )
        )
        assertTrue(
            GdouNativeSyncEngine.isHeavyDecorativeAuthAsset(
                "https://webvpn.gdou.edu.cn/https/77726476/authserver/gdouThemeDz/static/web/images/login_bg.png"
            )
        )
        assertFalse(
            GdouNativeSyncEngine.isHeavyDecorativeAuthAsset(
                "https://webvpn.gdou.edu.cn/https/77726476/authserver/captcha.html"
            )
        )
        assertFalse(
            GdouNativeSyncEngine.isHeavyDecorativeAuthAsset(
                "https://webvpn.gdou.edu.cn/https/77726476/authserver/qrCode/getQrCode"
            )
        )
        assertFalse(
            GdouNativeSyncEngine.isHeavyDecorativeAuthAsset(
                "https://webvpn.gdou.edu.cn/https/77726476/authserver/gdouThemeDz/static/dzimages/logo.png?vpn-1"
            )
        )
    }

    @Test
    fun webVpnInjectedHeadScriptNeverTriggersFalseAuthExpiryInNativeEngine() {
        val webvpnWrappedHtml = """
            <!DOCTYPE html><html><head><title>学生课表查询</title>
            <script>var __vpn_hostname_data = "webvpn.gdou.edu.cn"; var __vpn_js_file = "/wengine-vpn/js/main.js?ver=20211207";</script>
            <script src="/wengine-vpn/js/main.js?ver=20211207"></script>
            </head><body>
            <div id="cdNav"></div>
            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected="selected">2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option><option value="12">2</option></select>
            <script>function timeout(){ alert("会话已过期，请重新登录"); }</script>
            </body></html>
        """.trimIndent()
        assertFalse(GdouNativeSyncEngine.isStrongAuthExpiredHtml(webvpnWrappedHtml))
        assertFalse(GdouNativeSyncEngine.isAuthExpiredHtml(webvpnWrappedHtml))
        assertFalse(GdouNativeSyncEngine.isEvalInterceptHtml(webvpnWrappedHtml))

        val xnm = GdouNativeSyncEngine.parseSelectOptionsFromHtml(webvpnWrappedHtml, "xnm")
        val xqm = GdouNativeSyncEngine.parseSelectOptionsFromHtml(webvpnWrappedHtml, "xqm")
        assertEquals(2, xnm.options.size)
        assertEquals(1, xnm.defaultIndex)
        assertEquals("2026", xnm.selectedValue)
        assertEquals(2, xqm.options.size)
        assertEquals("3", xqm.selectedValue)

        val evalHtml = "<html><head><title>提示</title></head><body><p>你有课程未通过，请点击查看详情并确认后方可进行后续操作</p></body></html>"
        assertTrue(GdouNativeSyncEngine.isEvalInterceptHtml(evalHtml))
        assertFalse(GdouNativeSyncEngine.isAuthExpiredHtml(evalHtml))
    }

    @Test
    fun endToEndNativeEngineHandlesCasRedirectConcurrentSyncAndEmptyRooms() = runBlocking {
        val gradePostCounter = AtomicInteger(0)
        val termPageCounter = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    val cookie = req.headers["cookie"].orEmpty()
                    if (!cookie.contains("JSESSIONID=JW_OK")) {
                        MockHttpResp(302, headers = listOf("Location" to "/cas_silent_ticket"))
                    } else {
                        MockHttpResp(
                            200,
                            body = """
                                <html><head><title>教学管理信息服务平台</title>
                                <script>var __vpn_hostname_data = "webvpn.gdou.edu.cn";</script></head>
                                <body><div id="cdNav"></div>
                                <a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','个人课表查询')">课表</a>
                                <a onclick="clickMenu('N305005','/cjcx/cjcx_cxDgXscj.html','学生成绩查询')">成绩</a>
                                <a onclick="clickMenu('N358105','/kwgl/kscx_cxXsksxxIndex.html','考试信息查询')">考试</a>
                                <a onclick="clickMenu('N401605','/xspjgl/xspj_cxXspjIndex.html','学生评价')">学生评价</a>
                                </body></html>
                            """.trimIndent(),
                            headers = listOf("Content-Type" to "text/html;charset=UTF-8")
                        )
                    }
                }
                req.path == "/cas_silent_ticket" -> MockHttpResp(
                    302,
                    headers = listOf(
                        "Set-Cookie" to "JSESSIONID=JW_OK; Path=/; HttpOnly",
                        "Location" to "/xtgl/index_initMenu.html?jsdm=xs"
                    )
                )
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    termPageCounter.incrementAndGet()
                    MockHttpResp(
                        200,
                        body = """
                            <html><head><script src="/wengine-vpn/js/main.js"></script></head><body>
                            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected>2026-2027</option></select>
                            <select id="xqm"><option value="3" selected>1</option><option value="12">2</option></select>
                            </body></html>
                        """.trimIndent(),
                        headers = listOf("Content-Type" to "text/html;charset=UTF-8")
                    )
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    body = """
                        {
                          "kbList": [
                            {"kcmc":"(必修)海洋科学导论","xm":"张教授","cdmc":"钟海楼0203","xqj":"星期二","jcs":"1-2","zcd":"1-16周(单)","xqmc":"湖光校区","xf":"3.0"},
                            {"kcmc":"(必修)海洋科学导论","xm":"张教授","cdmc":"钟海楼0203","xqj":"2","jcs":"3-4","zcd":"1-16周(单)","xqmc":"湖光校区","xf":"3.0"}
                          ],
                          "sjkList": [
                            {"kcmc":"海洋认识实习","jsxm":"王老师","qsjsz":"第17-18周","xf":"1.5"}
                          ]
                        }
                    """.trimIndent(),
                    headers = listOf("Content-Type" to "application/json;charset=UTF-8")
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(
                    200,
                    body = """[{"zs":"1","zrq":"2026-08-31"},{"zs":"20","zrq":"2027-01-11"}]""",
                    headers = listOf("Content-Type" to "application/json;charset=UTF-8")
                )
                req.path.startsWith("/cjcx/") -> {
                    if (!req.query.contains("doType=query")) {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    } else if (req.path.contains("djkscx")) {
                        MockHttpResp(200, body = """{"items":[{"djksmc":"大学英语四级","cj":"542","ksrq":"2026-06"}],"totalPage":1,"totalResult":1}""")
                    } else {
                        gradePostCounter.incrementAndGet()
                        MockHttpResp(200, body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}""")
                    }
                }
                req.path.startsWith("/kwgl/") -> {
                    if (!req.query.contains("doType=query")) {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    } else {
                        MockHttpResp(200, body = """{"items":[{"kcmc":"海洋科学导论","kssj":"2027-01-05(09:00-11:00)","cdmc":"钟海楼0301","zwh":"18","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}""")
                    }
                }
                req.path == "/cdjy/cdjy_cxKxcdlb.html" -> {
                    if (!req.query.contains("doType=query")) {
                        MockHttpResp(
                            200,
                            body = """
                                <html><body>
                                <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                                <select id="xqm"><option value="3" selected>1</option></select>
                                <select id="xqh_id"><option value="1" selected>湖光校区</option><option value="2">海滨校区</option></select>
                                </body></html>
                            """.trimIndent()
                        )
                    } else if (req.body.contains("jcd=3")) {
                        MockHttpResp(200, body = """{"items":[{"cdmc":"钟海楼0203","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"},{"cdmc":"钟海楼0205","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"90","xqmc":"湖光校区"}],"totalPage":1,"totalResult":2}""")
                    } else {
                        MockHttpResp(200, body = """{"items":[{"cdmc":"钟海楼0203","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"}],"totalPage":1,"totalResult":1}""")
                    }
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )

            // 1. Headless CAS 302 silent ticket exchange sets JSESSIONID and parses dynamic menu links
            val session = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("Expected Ready after silent 302 ticket, got $session", session is SessionCheckResult.Ready)
            val ready = session as SessionCheckResult.Ready
            assertTrue(ready.menuEndpoints.dynamicLinks.any { it.title.contains("评价") })
            assertEquals(SyncChannel.WEBVPN, engine.lastReadyChannel)

            // 2. Term options parsed accurately from WebVPN-wrapped HTML & served from in-memory cache on 2nd call
            val termRes = engine.fetchAcademicOptions(SyncChannel.WEBVPN)
            assertTrue(termRes is NativeCallResult.Success)
            val termData = (termRes as NativeCallResult.Success).data
            assertEquals("2026", termData.yearOptions[termData.defaultYearIndex].value)
            assertEquals("第一学期", termData.semesterOptions[termData.defaultSemesterIndex].text)
            val cachedTermRes = engine.fetchAcademicOptions(SyncChannel.WEBVPN)
            assertTrue(cachedTermRes is NativeCallResult.Success)
            assertEquals(1, termPageCounter.get())

            // 3. Concurrent full sync merges 1-2 & 3-4 -> 1-4 and retrieves practice, grades, level exams & exams
            val fullRes = engine.syncModules(SyncChannel.WEBVPN, "all", "2026", "3", "2026-2027 第一学期")
            assertTrue(fullRes.errorText == null)
            val cOk = (fullRes.coursesResult as NativeCallResult.Success).data
            assertEquals(1, cOk.courses.size)
            assertEquals("海洋科学导论(必修)", cOk.courses[0].name)
            assertEquals(1, cOk.courses[0].startSection)
            assertEquals(4, cOk.courses[0].endSection)
            assertEquals("2026-08-31", cOk.startDate)
            assertEquals("huguang", cOk.detectedCampusId)
            assertEquals(1, cOk.practiceCourses.size)

            val gOk = (fullRes.gradesResult as NativeCallResult.Success).data
            assertEquals(1, gOk.grades.size)
            assertEquals("高等数学A", gOk.grades[0].courseName)
            assertEquals(1, gOk.levelExams.size)
            assertEquals("大学英语四级", gOk.levelExams[0].examName)

            val eOk = (fullRes.examsResult as NativeCallResult.Success).data
            assertEquals(1, eOk.size)
            assertEquals("18", eOk[0].seatNumber)

            // 4. Zero-WebView quick refresh returns fresh courses cleanly
            val quick = engine.quickRefreshCourses(null, SyncChannel.WEBVPN, "2026", "3", "2026-2027 第一学期")
            assertTrue(quick is QuickRefreshNativeOutcome.Success)
            assertEquals(1, (quick as QuickRefreshNativeOutcome.Success).courses.size)

            // 5. Multi-block empty classroom query strictly intersects 1-2 & 3-4 -> only 钟海楼0203
            val roomRes = engine.queryEmptyClassrooms(SyncChannel.WEBVPN, "湖光", 13, 2, 1, 4, "")
            assertTrue(roomRes is NativeCallResult.Success)
            val rooms = (roomRes as NativeCallResult.Success).data.rooms
            assertEquals(1, rooms.size)
            assertEquals("钟海楼0203", rooms[0].roomName)
            assertNotNull(engine.getCachedMenuEndpoints(SyncChannel.WEBVPN))
        }
    }

    @Test
    fun endToEndNativeEngineDetectsMfaAndZeroGradesFastSkipCleanly() = runBlocking {
        val gradePosts = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(
                    302,
                    headers = listOf("Location" to "/reauthCheck/reAuthLoginView.do")
                )
                req.path.startsWith("/cjcx/") -> {
                    if (!req.query.contains("doType=query")) {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    } else {
                        gradePosts.incrementAndGet()
                        MockHttpResp(200, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val mfaRes = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue(mfaRes is SessionCheckResult.NeedsAuth)
            val needs = mfaRes as SessionCheckResult.NeedsAuth
            assertTrue(needs.isMfa)
            assertTrue(needs.resumeUrl.contains("reauthCheck", ignoreCase = true))

            // Verify zero-total freshman grades never loops 18 extra yearly queries
            val zeroGrades = engine.syncGradesAndLevelExams(SyncChannel.WEBVPN)
            assertTrue(zeroGrades is NativeCallResult.Failure)
            assertTrue("Expected <= 8 grade endpoint probes on totalResult=0, got ${gradePosts.get()}", gradePosts.get() <= 8)
        }
    }

    @Test
    fun courseRefreshDiffDetectsRoomAndTimeChangesWhileIgnoringManualCourses() {
        val base = listOf(
            CourseItem(
                name = "高等数学A",
                location = "广学楼101",
                dayOfWeek = 1,
                startSection = 1,
                endSection = 2,
                weeks = listOf(1, 2, 3, 4)
            ),
            CourseItem(
                name = "自习计划",
                location = "图书馆",
                dayOfWeek = 6,
                startSection = 3,
                endSection = 4,
                weeks = listOf(1, 2),
                isManual = true
            )
        )

        // 1. No change (manual course excluded cleanly)
        val same = GdouNativeSyncEngine.summarizeCourseRefreshDiff(
            previousCourses = base,
            nextCourses = listOf(base[0].copy(id = "fresh-id"))
        )
        assertFalse(same.hasChanges)
        assertTrue(same.message.contains("暂无调课或教室变动"))

        // 2. Room / time adjusted + new course added
        val updated = GdouNativeSyncEngine.summarizeCourseRefreshDiff(
            previousCourses = base,
            nextCourses = listOf(
                base[0].copy(id = "fresh-1", location = "钟海楼0203"),
                CourseItem(
                    name = "线性代数",
                    location = "明德楼205",
                    dayOfWeek = 3,
                    startSection = 3,
                    endSection = 4,
                    weeks = listOf(1, 2, 3)
                )
            )
        )
        assertTrue(updated.hasChanges)
        assertEquals(1, updated.adjustedCount)
        assertEquals(1, updated.addedCount)
        assertEquals(0, updated.removedCount)
        assertTrue(updated.message.contains("高等数学A"))
        assertTrue(updated.message.contains("调整 1 处"))
        assertTrue(updated.message.contains("新增 1 条"))

        // 3. First-time sync from empty schedule
        val firstSync = GdouNativeSyncEngine.summarizeCourseRefreshDiff(
            previousCourses = emptyList(),
            nextCourses = listOf(base[0]),
            practiceCount = 2
        )
        assertTrue(firstSync.hasChanges)
        assertTrue(firstSync.message.contains("含实践 2 门"))
    }

    @Test
    fun cellularOnlyClassifierAndZeroRttEmptyCookieFastPathWorkCleanly() = runBlocking {
        // Pure 4G/5G -> true; Wi-Fi or VPN present -> false
        assertTrue(NetworkChannelProbe.classifyCellularOnly(hasWifiOrEthernet = false, hasCellular = true, hasVpn = false))
        assertFalse(NetworkChannelProbe.classifyCellularOnly(hasWifiOrEthernet = true, hasCellular = true, hasVpn = false))
        assertFalse(NetworkChannelProbe.classifyCellularOnly(hasWifiOrEthernet = false, hasCellular = true, hasVpn = true))
        assertFalse(NetworkChannelProbe.classifyCellularOnly(hasWifiOrEthernet = false, hasCellular = false, hasVpn = false))

        // 0-RTT empty cookie fast-path returns NeedsAuth instantly without hitting the network
        val engine = GdouNativeSyncEngine(cookieStore = InMemoryGdouCookieStore())
        val start = System.currentTimeMillis()
        val webVpnRes = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
        val onCampusRes = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
        val wfwRes = engine.establishOrVerifySession(SyncChannel.WFW_LEGACY, forceReverify = true)
        val elapsed = System.currentTimeMillis() - start
        assertTrue(webVpnRes is SessionCheckResult.NeedsAuth)
        assertTrue(onCampusRes is SessionCheckResult.NeedsAuth)
        assertTrue(wfwRes is SessionCheckResult.NeedsAuth)
        assertTrue("Expected 0-RTT empty-cookie NeedsAuth (<200ms), got ${elapsed}ms", elapsed < 200L)
    }

    @Test
    fun webVpnDeniedDoesNotAutoFailoverByDefaultButExplicitOptInStillWorks() = runBlocking {
        val casMintedServices = mutableListOf<String>()
        val wfwSawPathSsoCookie = AtomicBoolean(false)
        val wfwSawUrlssCookie = AtomicBoolean(false)
        val wfwRequestCount = AtomicInteger(0)

        // Mock direct public authserver.gdou.edu.cn
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            if (req.path == "/authserver/login" && cookie.contains("CASTGC=TGT-STUDENT-OK")) {
                val rawService = req.query.substringAfter("service=", "").substringBefore("&")
                val decoded = java.net.URLDecoder.decode(rawService, "UTF-8")
                casMintedServices.add(decoded)
                val sep = if (decoded.contains("?")) "&" else "?"
                MockHttpResp(
                    302,
                    headers = listOf("Location" to "${decoded}${sep}ticket=ST-VALID-999")
                )
            } else {
                MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
            }
        }.use { casServer ->
            // Mock WebVPN rejecting this student ID with /wengine-vpn/denied ("未在本地用户库注册")
            LocalMiniHttpServer { req ->
                when {
                    req.path == "/login" && req.query.contains("ticket=ST-VALID-999") -> MockHttpResp(
                        302,
                        headers = listOf(
                            "Set-Cookie" to "wengine_vpn_ticket=wrdvpn1-DENIED; Path=/; HttpOnly",
                            "Location" to "/wengine-vpn/denied"
                        )
                    )
                    req.path == "/wengine-vpn/denied" -> MockHttpResp(
                        200,
                        body = "<html><title>访问被拒绝</title><body>未在本地用户库注册，请联系管理员</body></html>"
                    )
                    else -> MockHttpResp(302, headers = listOf("Location" to "/login"))
                }
            }.use { webVpnServer ->
                // Mock wfw.gdou.edu.cn raw proxy with exact Path=/sso + Path=/ JSESSIONID and https://jw.gdou.edu.cn redirect!
                LocalMiniHttpServer { req ->
                    wfwRequestCount.incrementAndGet()
                    val cookie = req.headers["cookie"].orEmpty()
                    when {
                        req.path == "/" && req.query.contains("ticket=ST-VALID-999") -> MockHttpResp(
                            302,
                            headers = listOf(
                                "Set-Cookie" to "WFWSESSID=WFW-7DAY-OK; Path=/; Max-Age=604800; HttpOnly",
                                "Location" to "/"
                            )
                        )
                        req.path == "/" -> MockHttpResp(200, body = "<html><title>微门户</title><body>OK</body></html>")
                        req.path == "/sso/jziotlogin" && req.query.contains("ticket=ST-VALID-999") -> {
                            if (cookie.contains("urlss=")) wfwSawUrlssCookie.set(true)
                            MockHttpResp(
                                302,
                                headers = listOf(
                                    "Set-Cookie" to "WFWSESSID=WFW-PROXY-ANON; Path=/; HttpOnly",
                                    "Set-Cookie" to "JSESSIONID=SSO-STEP1; Path=/sso; HttpOnly",
                                    // Real Zhengfang redirects to absolute https://jw.gdou.edu.cn/sso/jziotlogin!
                                    "Location" to "https://jw.gdou.edu.cn/sso/jziotlogin"
                                )
                            )
                        }
                        req.path == "/sso/jziotlogin" -> {
                            if (cookie.contains("JSESSIONID=SSO-STEP1")) {
                                wfwSawPathSsoCookie.set(true)
                                MockHttpResp(
                                    302,
                                    headers = listOf(
                                        "Set-Cookie" to "JSESSIONID=JW-FULL-OK; Path=/; HttpOnly",
                                        "Location" to "https://jw.gdou.edu.cn/xtgl/index_initMenu.html?jsdm=xs"
                                    )
                                )
                            } else {
                                MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
                            }
                        }
                        req.path == "/xtgl/index_initMenu.html" -> {
                            if (cookie.contains("JSESSIONID=JW-FULL-OK")) {
                                MockHttpResp(
                                    200,
                                    body = """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','个人课表查询')">课表</a></body></html>"""
                                )
                            } else {
                                MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
                            }
                        }
                        req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                            200,
                            body = """{"kbList":[{"kcmc":"高等数学","xm":"李老师","cdmc":"广学楼101","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                        )
                        req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(
                            200,
                            body = """[{"zs":"1","zrq":"2026-08-31"},{"zs":"20","zrq":"2027-01-11"}]"""
                        )
                        else -> MockHttpResp(404)
                    }
                }.use { wfwServer ->
                    val store = InMemoryGdouCookieStore()
                    // Student logged in ONCE on direct authserver.gdou.edu.cn -> CASTGC is present
                    store.saveResponseCookies(
                        "${casServer.baseUrl}/authserver/login",
                        listOf("CASTGC=TGT-STUDENT-OK; Path=/authserver; HttpOnly")
                    )
                    val engine = GdouNativeSyncEngine(
                        cookieStore = store,
                        allowLoopbackForTest = true,
                        casLoginBaseOverride = "${casServer.baseUrl}/authserver/login",
                        webVpnHostOverride = webVpnServer.baseUrl,
                        wfwHostOverride = wfwServer.baseUrl
                    )

                    // N7：生产默认 path（quickRefresh -> establishOrVerifySession 默认 allowAutoWfwFailover=false）
                    // 命中真实 WebVPN 网关拒绝后只清旧票并返回 NeedsLogin(denied)，不向 WFW 发任何请求。
                    val outcome = engine.quickRefreshCourses(
                        context = null,
                        preferredChannel = SyncChannel.WEBVPN,
                        savedYear = "2026",
                        savedSem = "3",
                        savedTermLabel = "2026-2027 第一学期",
                        preferLegacyWfw = false
                    )
                    assertTrue("default production path must return NeedsLogin(denied), got $outcome", outcome is QuickRefreshNativeOutcome.NeedsLogin)
                    val needs = outcome as QuickRefreshNativeOutcome.NeedsLogin
                    assertEquals(SyncChannel.WEBVPN, needs.channel)
                    assertTrue("real gateway denial must keep isWebVpnDenied flag", needs.isWebVpnDenied)
                    assertFalse("stale denied wengine_vpn_ticket must be cleared even without failover", engine.hasWebVpnTicketCookie())
                    assertEquals("default path must not send any WFW request", 0, wfwRequestCount.get())
                    assertTrue(
                        "default path must not mint WFW/ JW service ticket: $casMintedServices",
                        casMintedServices.none { it == GdouSyncScript.URL_JW_SSO_SERVICE }
                    )
                    assertTrue("default denial reason must explain permission: ${needs.reason}", needs.reason.contains("暂未开通"))
                    assertTrue("default denial reason must offer share code: ${needs.reason}", needs.reason.contains("分享码"))
                    assertTrue("default denial reason must mention campus direct: ${needs.reason}", needs.reason.contains("校园网直连"))
                    assertFalse("default denial reason must not recommend WeCom QR: ${needs.reason}", needs.reason.contains("扫码"))

                    // 显式 opt-in（实验入口）才允许自动回退 WFW：CASTGC 已存在，零二次密码换取 WFW 会话并 Ready(WFW_LEGACY)。
                    casMintedServices.clear()
                    val optedIn = engine.establishOrVerifySession(
                        channel = SyncChannel.WEBVPN,
                        forceReverify = true,
                        allowAutoWfwFailover = true
                    )
                    assertTrue("explicit opt-in must still allow WFW fallback, got $optedIn", optedIn is SessionCheckResult.Ready)
                    assertEquals(SyncChannel.WFW_LEGACY, (optedIn as SessionCheckResult.Ready).channel)
                    assertTrue("opt-in fallback should touch WFW at least once", wfwRequestCount.get() > 0)
                    assertTrue("opt-in must mint JW SSO service ticket: $casMintedServices", casMintedServices.any { it == GdouSyncScript.URL_JW_SSO_SERVICE })
                    assertTrue("expected urlss cookie sent to wfw", wfwSawUrlssCookie.get())
                    assertTrue("Expected Path=/sso JSESSIONID preserved across wfw redirect", wfwSawPathSsoCookie.get())
                    assertFalse("Stale denied wengine_vpn_ticket must be cleared", engine.hasWebVpnTicketCookie())
                    assertTrue("WFW session cookie should be established", engine.hasWfwSessionCookie())

                    // Cold-restart simulation with preferLegacyWfw = true goes straight to WFW_LEGACY without ever touching WebVPN again!
                    casMintedServices.clear()
                    val coldEngine = GdouNativeSyncEngine(
                        cookieStore = store,
                        allowLoopbackForTest = true,
                        casLoginBaseOverride = "${casServer.baseUrl}/authserver/login",
                        webVpnHostOverride = webVpnServer.baseUrl,
                        wfwHostOverride = wfwServer.baseUrl
                    )
                    val secondOutcome = coldEngine.quickRefreshCourses(
                        context = null,
                        preferredChannel = SyncChannel.WEBVPN,
                        savedYear = "2026",
                        savedSem = "3",
                        savedTermLabel = "2026-2027 第一学期",
                        preferLegacyWfw = true
                    )
                    assertTrue(secondOutcome is QuickRefreshNativeOutcome.Success)
                    assertEquals(SyncChannel.WFW_LEGACY, (secondOutcome as QuickRefreshNativeOutcome.Success).channel)
                    assertTrue("Should not hit WebVPN again when preferLegacyWfw=true", casMintedServices.none { it.contains("cas_login=true") })
                }
            }
        }
    }

    @Test
    fun agedExpiredWebVpnTicketIsClearedBeforeReturningNeedsAuth() = runBlocking {
        LocalMiniHttpServer { req ->
            when {
                req.path.startsWith("/https/") -> MockHttpResp(
                    302,
                    headers = listOf(
                        "Location" to "/login",
                        "Set-Cookie" to "wengine_vpn_ticket=wrdvpn1-GUEST; Path=/; HttpOnly"
                    )
                )
                else -> MockHttpResp(200, body = "<html><title>WEB VPN</title><form id='form'></form></html>")
            }
        }.use { webVpnServer ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies(
                "${webVpnServer.baseUrl}/",
                listOf("wengine_vpn_ticket=wrdvpn1-AGED-EXPIRED; Path=/; HttpOnly")
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                allowLoopbackForTest = true,
                casLoginBaseOverride = "${webVpnServer.baseUrl}/authserver/login",
                webVpnHostOverride = webVpnServer.baseUrl
            )
            assertTrue(engine.hasWebVpnTicketCookie())
            val res = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("Expected NeedsAuth for aged expired ticket, got $res", res is SessionCheckResult.NeedsAuth)
            assertFalse("Stale/guest wengine_vpn_ticket must be cleared before interactive re-auth", engine.hasWebVpnTicketCookie())
        }
    }

    @Test
    fun proxiedWebVpnAuthServerPreservesWeComTicketAndResumeUrl() = runBlocking {
        LocalMiniHttpServer { req ->
            when {
                req.path.startsWith("/https/${GdouSyncScript.WEBVPN_JW_HEX}/") -> MockHttpResp(
                    302,
                    headers = listOf("Location" to "/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/authserver/login?service=jw")
                )
                req.path.startsWith("/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/authserver/") -> MockHttpResp(
                    200,
                    body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
                )
                else -> MockHttpResp(404)
            }
        }.use { webVpnServer ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies(
                "${webVpnServer.baseUrl}/",
                listOf("wengine_vpn_ticket=wrdvpn1-WECOM-QR-VALID; Path=/; HttpOnly")
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                allowLoopbackForTest = true,
                casLoginBaseOverride = "${webVpnServer.baseUrl}/direct-cas/login",
                webVpnHostOverride = webVpnServer.baseUrl
            )
            val res = engine.establishOrVerifySession(SyncChannel.WEBVPN, forceReverify = true)
            assertTrue("Expected NeedsAuth when proxied authserver requires verification, got $res", res is SessionCheckResult.NeedsAuth)
            val needs = res as SessionCheckResult.NeedsAuth
            assertTrue("Valid Enterprise WeChat wengine_vpn_ticket must NOT be wiped on proxied authserver gate", engine.hasWebVpnTicketCookie())
            assertTrue("Resume URL should preserve proxied /authserver/ path, got ${needs.resumeUrl}", needs.resumeUrl.contains("/https/${GdouSyncScript.WEBVPN_AUTH_HEX}/authserver/"))
        }
    }

    @Test
    fun fetchAcademicOptionsSilentlyRenewsExpiredJwSessionViaCasTgc() = runBlocking {
        val casMinted = AtomicInteger(0)
        val validJwSession = AtomicBoolean(false)
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            when {
                req.path == "/authserver/login" && cookie.contains("CASTGC=TGT-RENEW-OK") -> {
                    casMinted.incrementAndGet()
                    MockHttpResp(302, headers = listOf("Location" to "https://jw.gdou.edu.cn/sso/jziotlogin?ticket=ST-RENEW-777"))
                }
                req.path == "/sso/jziotlogin" && req.query.contains("ticket=ST-RENEW-777") -> {
                    validJwSession.set(true)
                    MockHttpResp(
                        302,
                        headers = listOf(
                            "Set-Cookie" to "JSESSIONID=JW-RENEWED; Path=/; HttpOnly",
                            "Location" to "/xtgl/index_initMenu.html?jsdm=xs"
                        )
                    )
                }
                req.path == "/xtgl/index_initMenu.html" && cookie.contains("JSESSIONID=JW-RENEWED") -> MockHttpResp(
                    200,
                    body = """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','课表查询')">课表</a></body></html>"""
                )
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" && cookie.contains("JSESSIONID=JW-RENEWED") -> MockHttpResp(
                    200,
                    body = """
                        <html><title>学生课表查询</title><body><div id="cdNav"></div>
                        <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                        <select id="xqm"><option value="3" selected>1</option><option value="12">2</option></select>
                        </body></html>
                    """.trimIndent()
                )
                else -> MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/authserver/login", listOf("CASTGC=TGT-RENEW-OK; Path=/authserver; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                allowLoopbackForTest = true,
                customBaseUrlOverride = server.baseUrl,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login"
            )
            // First fetch hits expired JSESSIONID on /kbcx/ -> withSilentCasRetry silently mints ST & retries cleanly!
            val res = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("Expected silent CAS renewal inside fetchAcademicOptions, got $res", res is NativeCallResult.Success)
            val opts = (res as NativeCallResult.Success).data
            assertFalse("Expected real parsed term options after CAS renew, not fallback", opts.isFallback)
            assertEquals("2026", opts.yearOptions.first().value)
            assertTrue("CAS ticket mint should have been triggered", casMinted.get() >= 1)
            assertTrue(validJwSession.get())
        }
    }

    @Test
    fun wfwRootTicketRedemptionClearsUrlssBeforeCasValidationAndRestoresForJw() = runBlocking {
        val wfwPortalCookieLeaked = AtomicBoolean(false)
        val fileUrlssLeaked = AtomicBoolean(false)
        val jwRedeemedViaWfw = AtomicBoolean(false)
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            if (req.path == "/authserver/login" && cookie.contains("CASTGC=TGT-WFW-OK")) {
                val rawService = req.query.substringAfter("service=", "").substringBefore("&")
                val decoded = java.net.URLDecoder.decode(rawService, "UTF-8")
                val sep = if (decoded.contains("?")) "&" else "?"
                MockHttpResp(302, headers = listOf("Location" to "${decoded}${sep}ticket=ST-WFW-123"))
            } else {
                MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
            }
        }.use { casServer ->
            LocalMiniHttpServer { req ->
                val cookie = req.headers["cookie"].orEmpty()
                if (cookie.contains("urlss_file", ignoreCase = true) || cookie.contains("file.gdou.edu.cn")) {
                    fileUrlssLeaked.set(true)
                }
                when {
                    req.path == "/sso/jziotlogin" && req.query.contains("ticket=ST-WFW-123") -> {
                        // Reproduce real wfw nginx trap: logged-in WFWSESSID/db_agent_token/_path triggers ?ticket= stripping!
                        if (cookie.contains("WFWSESSID=WFW-LOGGEDIN") || cookie.contains("db_agent_token") || cookie.contains("_path=")) {
                            wfwPortalCookieLeaked.set(true)
                            MockHttpResp(302, headers = listOf("Location" to "/sso/jziotlogin"))
                        } else if (cookie.contains("urlss=\"https://jw.gdou.edu.cn/\"")) {
                            jwRedeemedViaWfw.set(true)
                            MockHttpResp(
                                302,
                                headers = listOf(
                                    "Set-Cookie" to "WFWSESSID=WFW-ANON-NEW; Path=/; HttpOnly",
                                    "Set-Cookie" to "JSESSIONID=JW-WFW-READY; Path=/; HttpOnly",
                                    "Location" to "https://jw.gdou.edu.cn/xtgl/index_initMenu.html?jsdm=xs"
                                )
                            )
                        } else {
                            MockHttpResp(403, body = "missing urlss")
                        }
                    }
                    req.path == "/xtgl/index_initMenu.html" && cookie.contains("JSESSIONID=JW-WFW-READY") -> MockHttpResp(
                        200,
                        body = """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','课表查询')">课表</a></body></html>"""
                    )
                    else -> MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
                }
            }.use { wfwServer ->
                val store = InMemoryGdouCookieStore()
                store.saveResponseCookies("${casServer.baseUrl}/authserver/login", listOf("CASTGC=TGT-WFW-OK; Path=/authserver; HttpOnly"))
                // Pre-seed polluted wfw portal & file.gdou.edu.cn cookies!
                store.saveResponseCookies(
                    "${wfwServer.baseUrl}/",
                    listOf(
                        "WFWSESSID=WFW-LOGGEDIN; Path=/; HttpOnly",
                        "db_agent_token=PORTAL-TOK; Path=/",
                        "_path=/portal; Path=/",
                        "urlss_file=\"https://file.gdou.edu.cn/\"; Path=/; Secure",
                        "urlss=\"https://file.gdou.edu.cn/\"; Path=/; Secure"
                    )
                )
                val engine = GdouNativeSyncEngine(
                    cookieStore = store,
                    allowLoopbackForTest = true,
                    casLoginBaseOverride = "${casServer.baseUrl}/authserver/login",
                    wfwHostOverride = wfwServer.baseUrl
                )
                val res = engine.establishOrVerifySession(SyncChannel.WFW_LEGACY, forceReverify = true, allowLegacyWfw = true)
                assertTrue("Expected WFW_LEGACY Ready, got $res", res is SessionCheckResult.Ready)
                assertFalse("Logged-in wfw portal cookies must NOT reach /sso/jziotlogin?ticket=", wfwPortalCookieLeaked.get())
                assertFalse("urlss_file / file.gdou.edu.cn must never leak on WFW_LEGACY", fileUrlssLeaked.get())
                assertTrue("urlss must be restored to jw.gdou.edu.cn for /sso/jziotlogin", jwRedeemedViaWfw.get())
            }
        }
    }

    @Test
    fun hopCookieOverlayOverridesStaleRootSessionAcrossSsoRedirects() = runBlocking {
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            when {
                req.path == "/sso/jziotlogin" && req.query.contains("ticket=ST-HOP-1") -> MockHttpResp(
                    302,
                    headers = listOf(
                        "Set-Cookie" to "JSESSIONID=FRESH-SSO-SESSION; Path=/sso; HttpOnly",
                        "Location" to "/sso/jziotlogin"
                    )
                )
                req.path == "/sso/jziotlogin" -> {
                    // Simulate Tomcat reading the first JSESSIONID in Cookie header
                    val firstJsession = Regex("JSESSIONID=([^;]+)").find(cookie)?.groupValues?.getOrNull(1).orEmpty()
                    if (firstJsession == "FRESH-SSO-SESSION") {
                        MockHttpResp(
                            302,
                            headers = listOf(
                                "Set-Cookie" to "JSESSIONID=FRESH-JW-ROOT; Path=/; HttpOnly",
                                "Location" to "/xtgl/index_initMenu.html?jsdm=xs"
                            )
                        )
                    } else {
                        MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
                    }
                }
                req.path == "/xtgl/index_initMenu.html" && cookie.contains("JSESSIONID=FRESH-JW-ROOT") -> MockHttpResp(
                    200,
                    body = """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','课表查询')">课表</a></body></html>"""
                )
                else -> MockHttpResp(200, body = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>")
            }
        }.use { server ->
            // Simulate buggy CookieManager returning STALE root JSESSIONID for /sso/* alongside saved root cookies
            var savedRootJsession: String? = null
            val buggyStore = object : io.github.rex25415.haiyu.schedule.sync.GdouCookieStore {
                override fun getCookieHeader(url: String): String = when {
                    url.contains("authserver") -> "CASTGC=TGT-OK"
                    url.contains("/sso/") -> "JSESSIONID=STALE-ROOT-ID"
                    else -> savedRootJsession ?: "JSESSIONID=STALE-ROOT-ID"
                }
                override fun saveResponseCookies(url: String, setCookieHeaders: List<String>) {
                    for (raw in setCookieHeaders) {
                        if (raw.contains("FRESH-JW-ROOT")) {
                            savedRootJsession = "JSESSIONID=FRESH-JW-ROOT"
                        }
                    }
                }
                override fun clearCookieByPrefix(url: String, namePrefix: String) {}
                override fun clearAll() {}
                override fun flushAsync(minIntervalMs: Long) {}
            }
            LocalMiniHttpServer { req ->
                val ck = req.headers["cookie"].orEmpty()
                if (req.path == "/authserver/login" && ck.contains("CASTGC=TGT-OK")) {
                    MockHttpResp(302, headers = listOf("Location" to "https://jw.gdou.edu.cn/sso/jziotlogin?ticket=ST-HOP-1"))
                } else MockHttpResp(404)
            }.use { cas ->
                val hopEngine = GdouNativeSyncEngine(
                    cookieStore = buggyStore,
                    allowLoopbackForTest = true,
                    customBaseUrlOverride = server.baseUrl,
                    casLoginBaseOverride = "${cas.baseUrl}/authserver/login"
                )
                val verified = hopEngine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
                assertTrue("Expected hopCookie overlay to override stale JSESSIONID across 302s, got $verified", verified is SessionCheckResult.Ready)
            }
        }
    }

    @Test
    fun networkChannelProbeDistinguishesCampusOffCampusVpnAndDeadAdcNodes() {
        // 1. Off-campus SYN blackhole with fast WebVPN (<600ms) skips pointless JW retry
        assertFalse(
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.shouldRetryJw(
                jwTimedOut = true,
                wfwLatencyMs = 220L,
                jwTcpConnectTimedOut = true
            )
        )
        // 2. Campus Wi-Fi TCP handshake succeeded but read timed out (dead Zhengfang ADC node) MUST retry
        assertTrue(
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.shouldRetryJw(
                jwTimedOut = true,
                wfwLatencyMs = 180L,
                jwTcpConnectTimedOut = false
            )
        )
        // 3. Network signature change (e.g. toggling VPN or switching Wi-Fi -> 5G) invalidates probe cache immediately
        val sigWifi = io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.formatNetworkSignature("101", true, false, false)
        val sigWifiVpn = io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.formatNetworkSignature("101", true, false, true)
        val cached = io.github.rex25415.haiyu.schedule.sync.NetworkProbeResult(
            state = io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            isOnWifi = true,
            jwLatencyMs = 45L
        )
        assertTrue(
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = cached,
                cachedAtMs = 1_000L,
                cachedSignature = sigWifi,
                currentSignature = sigWifi,
                nowMs = 10_000L
            )
        )
        assertFalse(
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.isCacheValidForNetwork(
                cachedResult = cached,
                cachedAtMs = 1_000L,
                cachedSignature = sigWifi,
                currentSignature = sigWifiVpn,
                nowMs = 10_000L
            )
        )
        // 4. Classification covers campus, off-campus WebVPN, and offline/captive states
        assertEquals(
            io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.ON_CAMPUS_DIRECT_READY,
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.classifyState(jwReachable = true, wfwReachable = false, authReachable = true)
        )
        assertEquals(
            io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.OFF_CAMPUS_ONLY,
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.classifyState(jwReachable = false, wfwReachable = true, authReachable = true)
        )
        assertEquals(
            io.github.rex25415.haiyu.schedule.sync.CampusNetworkState.OFFLINE_OR_BLOCKED,
            io.github.rex25415.haiyu.schedule.sync.NetworkChannelProbe.classifyState(jwReachable = false, wfwReachable = false, authReachable = false)
        )
    }

    @Test
    fun syncCachesSkipRedundantCalendarWarmupAndEmptyRoomHttpCalls() = runBlocking {
        val semesterHits = AtomicInteger(0)
        val gradeWarmupHits = AtomicInteger(0)
        val examWarmupHits = AtomicInteger(0)
        val emptyRoomPostHits = AtomicInteger(0)

        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(
                    200,
                    body = """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','课表查询')">课表</a></body></html>"""
                )
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"实验楼405","xqj":"1","jcs":"3-4","zcd":"1-16周","xf":"3.0"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> {
                    semesterHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = listOf("Content-Type" to "application/json"),
                        body = """[{"zs":"1","qsrq":"2026-08-31"},{"zs":"19","qsrq":"2027-01-04"}]"""
                    )
                }
                req.path == "/cjcx/cjcx_cxDgXscj.html" && req.method == "GET" -> {
                    gradeWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<html><title>成绩查询</title><body><div id='cdNav'></div></body></html>")
                }
                req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.method == "POST" -> MockHttpResp(
                    200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"totalPage":1,"totalResult":1,"items":[{"kcmc":"线性代数","xnm":"2026","xnmmc":"2026-2027","xqmmc":"1","cj":"92","jd":"4.2","xf":"2.5","ksxz":"正常考试"}]}"""
                )
                req.path == "/kwgl/kscx_cxXsksxxIndex.html" && req.method == "GET" -> {
                    examWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<html><title>考试信息</title><body><div id='cdNav'></div></body></html>")
                }
                req.path == "/kwgl/kscx_cxXsksxxIndex.html" && req.method == "POST" -> MockHttpResp(
                    200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"totalPage":1,"totalResult":1,"items":[{"kcmc":"大学物理","xnmc":"2026-2027","xqmmc":"1","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12"}]}"""
                )
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "GET" -> MockHttpResp(
                    200,
                    body = """
                        <html><title>空教室查询</title><body><div id="cdNav"></div>
                        <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                        <select id="xqm"><option value="3" selected>1</option></select>
                        <select id="xqh_id"><option value="HB" selected>海滨校区</option></select>
                        </body></html>
                    """.trimIndent()
                )
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "POST" -> {
                    emptyRoomPostHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = listOf("Content-Type" to "application/json"),
                        body = """{"totalPage":1,"totalResult":2,"items":[{"cdmc":"实验楼306","jxlmc":"实验楼","zws":"60","cdlbmc":"多媒体教室"},{"cdmc":"教学楼505","jxlmc":"教学楼","zws":"90","cdlbmc":"多媒体教室"}]}"""
                    )
                }
                else -> MockHttpResp(200, headers = listOf("Content-Type" to "application/json"), body = """{"items":[]}""")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            // 1. Semester calendar cached across repeat course refreshes
            val c1 = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            val c2 = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(c1 is NativeCallResult.Success && c2 is NativeCallResult.Success)
            assertEquals("Semester calendar should only be fetched once per session", 1, semesterHits.get())

            // 2. Proven grade & exam JSON endpoints skip heavy HTML warmup on 2nd sync
            val g1 = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            val g2 = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue(g1 is NativeCallResult.Success && g2 is NativeCallResult.Success)
            assertEquals(
                "Default grade endpoint must succeed without any HTML warmup GET (first run and warm run)",
                0,
                gradeWarmupHits.get()
            )

            val e1 = engine.syncExams(SyncChannel.ON_CAMPUS, "2026", "3")
            val e2 = engine.syncExams(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(e1 is NativeCallResult.Success && e2 is NativeCallResult.Success)
            assertEquals(
                "Default exam endpoint must succeed without any HTML warmup GET (first run and warm run)",
                0,
                examWarmupHits.get()
            )

            // 3. Empty classroom building filter reuses 3-min slot cache with 0 extra HTTP calls
            val rAll = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "海滨", 15, 1, 1, 2, "")
            val rLab = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "海滨", 15, 1, 1, 2, "实验楼")
            assertTrue(rAll is NativeCallResult.Success && rLab is NativeCallResult.Success)
            assertEquals(2, (rAll as NativeCallResult.Success).data.rooms.size)
            assertEquals(1, (rLab as NativeCallResult.Success).data.rooms.size)
            assertEquals("Building filter switch should hit 0 extra HTTP requests", 1, emptyRoomPostHits.get())
            assertTrue(engine.formatLastDiagnosticBrief().orEmpty().contains("命中缓存"))

            // 4. invalidateSessionCache cleanly resets all performance caches
            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertEquals("After cache invalidation semester calendar should be re-fetched", 2, semesterHits.get())
        }
    }

    @Test
    fun sessionWarmCheckTracksVerifiedSessionAndClearsOnInvalidation() = runBlocking {
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/xtgl/index_initMenu.html" -> MockHttpResp(
                    200,
                    body = """<html><body><div id="cdNav"><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','学生课表查询')">课表</a></div></body></html>"""
                )
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            assertFalse(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            val res = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS, forceReverify = true)
            assertTrue(res is SessionCheckResult.Ready)
            assertTrue(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            assertNotNull(engine.getWarmSessionLatencyMs(SyncChannel.ON_CAMPUS))
            // Expired beyond 90s TTL
            assertFalse(engine.isSessionWarm(SyncChannel.ON_CAMPUS, nowMs = System.currentTimeMillis() + 95_000L))
            // Invalidating session clears warm flag immediately
            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            assertFalse(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
        }
    }

    @Test
    fun paginatedGradesSyncFailsClosedWhenASubsequentPageFails() = runBlocking {
        val gradePageRequests = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" ->
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                req.path.startsWith("/cjcx/") -> {
                    when {
                        !req.query.contains("doType=query") ->
                            MockHttpResp(200, body = "<div id='cdNav'></div>")
                        req.path.contains("djks", ignoreCase = true) ->
                            MockHttpResp(200, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                        req.body.contains("queryModel.currentPage=2") -> {
                            gradePageRequests.incrementAndGet()
                            MockHttpResp(500, body = "server error")
                        }
                        else -> {
                            gradePageRequests.incrementAndGet()
                            MockHttpResp(
                                200,
                                body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":2,"totalResult":2}"""
                            )
                        }
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val result = engine.syncGradesAndLevelExams(SyncChannel.WEBVPN)
            assertTrue(
                "Partial paginated result must not be reported as Success: $result",
                result is NativeCallResult.Failure
            )
            assertTrue(
                "Failure should explain the pagination break",
                (result as NativeCallResult.Failure).message.contains("分页数据")
            )
            assertTrue("Expected page-2 request attempts", gradePageRequests.get() >= 2)
        }
    }

    @Test
    fun classroomDayQueryDoesNotReportOccupiedWhenOneBlockRequestFails() = runBlocking {
        val queryPosts = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && !req.query.contains("doType=query") ->
                    MockHttpResp(
                        200,
                        body = """<html><body>
                            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                            <select id="xqm"><option value="3" selected>1</option></select>
                            <select id="xqh_id"><option value="1" selected>湖光校区</option></select>
                            </body></html>"""
                    )
                req.path == "/cdjy/cdjy_cxKxcdlb.html" -> {
                    val n = queryPosts.incrementAndGet()
                    if (n >= 4) MockHttpResp(500, body = "temporary failure")
                    else MockHttpResp(200, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val result = engine.inspectRoomDaySchedule(
                SyncChannel.ON_CAMPUS,
                "湖光",
                13,
                2,
                "钟海楼",
                "钟海楼0203"
            )
            assertTrue(
                "Partial block failure must not be reported as a confirmed occupied room: $result",
                result is NativeCallResult.Failure
            )
            assertTrue((result as NativeCallResult.Failure).message.contains("部分时段"))
        }
    }

    @Test
    fun logoutEpochPreventsInFlightResponseFromWritingCookiesBack() = runBlocking {
        val requestStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        LocalMiniHttpServer { req ->
            if (req.path == "/xtgl/index_initMenu.html") {
                requestStarted.countDown()
                release.await(3, TimeUnit.SECONDS)
                MockHttpResp(
                    200,
                    body = "<html><body><div id='cdNav'></div></body></html>",
                    headers = listOf("Set-Cookie" to "STALE_AFTER_LOGOUT=SHOULD_NOT_APPEAR; Path=/; HttpOnly")
                )
            } else {
                MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val job = launch(Dispatchers.Default) {
                engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            }
            assertTrue("server should receive the in-flight request", requestStarted.await(5, TimeUnit.SECONDS))
            // 用户此刻点「退出登录」：代次 +1，但在途 HTTP 还没回来
            engine.clearAllCookiesAndCache()
            release.countDown()
            job.join()
            assertFalse(
                "Cookies from an in-flight response must not resurrect the logged-out session",
                store.getCookieHeader(server.baseUrl).orEmpty().contains("STALE_AFTER_LOGOUT")
            )
        }
    }

    @Test
    fun silentRenewalNeedsAuthKeepsMfaAndWebVpnDeniedFlagsForTheUi() {
        val engine = GdouNativeSyncEngine(cookieStore = InMemoryGdouCookieStore())
        val denied = engine.renewalNeedsAuthToNative(
            SyncChannel.WEBVPN,
            SessionCheckResult.NeedsAuth(
                channel = SyncChannel.WEBVPN,
                resumeUrl = "https://webvpn.gdou.edu.cn/wengine-vpn/denied",
                reason = "请完成认证",
                isWebVpnDenied = true
            )
        )
        assertTrue(denied.isWebVpnDenied)
        assertFalse(denied.isMfa)
        assertTrue(denied.message.contains("WebVPN"))

        val mfa = engine.renewalNeedsAuthToNative(
            SyncChannel.WEBVPN,
            SessionCheckResult.NeedsAuth(
                channel = SyncChannel.WEBVPN,
                resumeUrl = "https://authserver.gdou.edu.cn/authserver/reauthCheck.html",
                reason = "请完成二次验证",
                isMfa = true
            )
        )
        assertTrue(mfa.isMfa)
        assertTrue(mfa.message.contains("二次"))
    }

    // ==================== v3.7.1 后续加固：操作级 epoch / 部分失败语义 / 空教室缓存 / 403 判定 ====================

    @Test
    fun syncModulesAllPreservesPartialAuthExpiryWithOtherModulesSucceeding() = runBlocking {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val jsonHeaders = listOf("Content-Type" to "application/json")
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" ->
                    MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """[{"zs":"1","qsrq":"2026-08-31"}]"""
                )
                req.path.startsWith("/cjcx/") -> {
                    if (req.method == "POST" && req.query.contains("doType=query")) {
                        MockHttpResp(200, body = loginForm)
                    } else {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                req.path.startsWith("/kwgl/") -> {
                    if (req.query.contains("doType=query")) {
                        MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[{"kcmc":"大学物理","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                        )
                    } else {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val out = engine.syncModules(SyncChannel.ON_CAMPUS, "all", "2026", "3", "2026-2027 第一学期")
            assertTrue("courses should succeed: ${out.coursesResult}", out.coursesResult is NativeCallResult.Success)
            assertTrue("exams should succeed: ${out.examsResult}", out.examsResult is NativeCallResult.Success)
            assertTrue("grades should be auth-expired: ${out.gradesResult}", out.gradesResult is NativeCallResult.AuthExpired)
            assertNotNull("Partial all-sync must still surface authExpired", out.authExpired)
            assertTrue("partial success summary should still be present", out.summaryText.contains("课表"))
            assertTrue(
                "errorText should keep the failing module reason, got ${out.errorText}",
                out.errorText.orEmpty().contains("登录")
            )
        }
    }

    @Test
    fun syncModulesAllPartialAuthExpiryTriggersSilentCasRenewalAndRerun() = runBlocking {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val casMinted = AtomicInteger(0)
        val gradeQueryHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            val hasNewJwSession = cookie.contains("JSESSIONID=JW-A3-OK")
            when {
                req.path == "/authserver/login" -> {
                    if (cookie.contains("CASTGC=TGT-A3-OK")) {
                        casMinted.incrementAndGet()
                        MockHttpResp(
                            302,
                            headers = listOf("Location" to "https://jw.gdou.edu.cn/sso/jziotlogin?ticket=ST-A3-OK")
                        )
                    } else {
                        MockHttpResp(200, body = loginForm)
                    }
                }
                req.path == "/sso/jziotlogin" && req.query.contains("ticket=ST-A3-OK") -> MockHttpResp(
                    302,
                    headers = listOf(
                        "Set-Cookie" to "JSESSIONID=JW-A3-OK; Path=/; HttpOnly",
                        "Location" to "/xtgl/index_initMenu.html?jsdm=xs"
                    )
                )
                req.path == "/xtgl/index_initMenu.html" -> if (hasNewJwSession) {
                    MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
                } else {
                    MockHttpResp(200, body = loginForm)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """[{"zs":"1","qsrq":"2026-08-31"}]"""
                )
                req.path.startsWith("/cjcx/") -> {
                    when {
                        req.query.contains("doType=query") && req.path.contains("djks") -> MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[],"totalPage":1,"totalResult":0}"""
                        )
                        req.query.contains("doType=query") -> {
                            gradeQueryHits.incrementAndGet()
                            if (hasNewJwSession) {
                                MockHttpResp(
                                    200,
                                    headers = jsonHeaders,
                                    body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                                )
                            } else {
                                MockHttpResp(200, body = loginForm)
                            }
                        }
                        else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                req.path.startsWith("/kwgl/") -> {
                    if (req.query.contains("doType=query")) {
                        MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[{"kcmc":"大学物理","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                        )
                    } else {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies(
                "${server.baseUrl}/authserver/login",
                listOf("CASTGC=TGT-A3-OK; Path=/authserver; HttpOnly")
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login",
                allowLoopbackForTest = true
            )
            val out = engine.syncModules(SyncChannel.ON_CAMPUS, "all", "2026", "3", "2026-2027 第一学期")
            assertTrue("courses should succeed after renewal: ${out.coursesResult}", out.coursesResult is NativeCallResult.Success)
            assertTrue("grades should succeed after silent renewal: ${out.gradesResult}", out.gradesResult is NativeCallResult.Success)
            assertTrue("exams should succeed: ${out.examsResult}", out.examsResult is NativeCallResult.Success)
            assertTrue("renewed all-sync should not keep authExpired", out.authExpired == null)
            assertTrue("partial auth expiry must trigger silent CAS renewal", casMinted.get() >= 1)
            assertTrue("grades must be queried before and after renewal", gradeQueryHits.get() >= 2)
        }
    }

    @Test
    fun gradeYearFallbackFailsClosedWhenAnyYearQueryFails() = runBlocking {
        val curY = GdouNativeSyncEngine.getDefaultAcademicYear()
        val failYear = curY - 2
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val yearFailureHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                req.path.startsWith("/cjcx/") -> {
                    when {
                        req.path.contains("djks") && req.query.contains("doType=query") -> MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[],"totalPage":1,"totalResult":0}"""
                        )
                        req.method == "POST" && req.query.contains("doType=query") -> {
                            if (req.body.contains("xnm=$failYear")) {
                                yearFailureHits.incrementAndGet()
                                MockHttpResp(500, body = "server error")
                            } else if (req.body.contains("xnm=$curY")) {
                                // 其余年份有真实成绩：基线实现会把这份残缺列表当成功提交并覆盖本地历史成绩。
                                MockHttpResp(
                                    200,
                                    headers = jsonHeaders,
                                    body = """{"items":[{"xnmmc":"$curY-${curY + 1}","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                                )
                            } else {
                                MockHttpResp(200, headers = jsonHeaders, body = "[]")
                            }
                        }
                        else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("Any failed year query must fail closed, got $res", res is NativeCallResult.Failure)
            val msg = (res as NativeCallResult.Failure).message
            assertTrue("message should explain the partial year failure: $msg", msg.contains("近 6 学年"))
            assertTrue("message should say local grades were not overwritten: $msg", msg.contains("取消本次成绩更新"))
            assertTrue("failing year should have been attempted", yearFailureHits.get() >= 1)
        }
    }

    @Test
    fun gradeYearFallbackPropagatesAuthExpiryFromAnyYear() = runBlocking {
        val curY = GdouNativeSyncEngine.getDefaultAcademicYear()
        val failYear = curY - 1
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                req.path.startsWith("/cjcx/") -> {
                    when {
                        req.path.contains("djks") && req.query.contains("doType=query") -> MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[],"totalPage":1,"totalResult":0}"""
                        )
                        req.method == "POST" && req.query.contains("doType=query") -> {
                            if (req.body.contains("xnm=$failYear")) {
                                MockHttpResp(200, body = loginForm)
                            } else {
                                MockHttpResp(200, headers = jsonHeaders, body = "[]")
                            }
                        }
                        else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("Auth expiry in any year must surface as AuthExpired, got $res", res is NativeCallResult.AuthExpired)
            assertFalse("plain auth expiry should not be mislabeled as MFA", (res as NativeCallResult.AuthExpired).isMfa)
        }
    }

    @Test
    fun emptyRoomContextFailureAndUnknownPageAreNotCachedAsFallback() = runBlocking {
        val mode = AtomicInteger(0) // 0=HTTP 500, 1=unknown 200 page, 2=healthy
        val ctxGets = AtomicInteger(0)
        val queryPosts = AtomicInteger(0)
        val jsonHeaders = listOf("Content-Type" to "application/json")
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && !req.query.contains("doType=query") -> {
                    ctxGets.incrementAndGet()
                    when (mode.get()) {
                        0 -> MockHttpResp(500, body = "temporary error")
                        1 -> MockHttpResp(200, body = "<html><body><div>系统维护中</div></body></html>")
                        else -> MockHttpResp(
                            200,
                            body = """
                                <html><body>
                                <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                                <select id="xqm"><option value="3" selected>1</option></select>
                                <select id="xqh_id"><option value="1" selected>湖光校区</option></select>
                                </body></html>
                            """.trimIndent()
                        )
                    }
                }
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.query.contains("doType=query") -> {
                    queryPosts.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"totalPage":1,"totalResult":1,"items":[{"cdmc":"钟海楼0203","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"}]}"""
                    )
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val r1 = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 2, "", "2026", "3")
            assertTrue("non-2xx context response must fail, got $r1", r1 is NativeCallResult.Failure)
            assertTrue("HTTP 500 context failure should be flagged as network error", (r1 as NativeCallResult.Failure).isNetworkError)
            assertEquals("must not query rooms with a stale fallback context", 0, queryPosts.get())

            mode.set(1)
            val r2 = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 2, "", "2026", "3")
            assertTrue("unknown 200 page must not be used as a successful fallback context, got $r2", r2 is NativeCallResult.Failure)
            assertEquals("must not query rooms with a stale fallback context", 0, queryPosts.get())

            mode.set(2)
            val r3 = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 2, "", "2026", "3")
            assertTrue("healthy context should now succeed, got $r3", r3 is NativeCallResult.Success)
            assertEquals("failed context resolutions must not have been cached", 1, queryPosts.get())
            assertTrue("context page should be re-fetched until a reliable success", ctxGets.get() >= 3)
        }
    }

    @Test
    fun emptyRoomCachesFollowTermAndAreClearedByCourseSync() = runBlocking {
        val ctxXnm = AtomicReference("2025")
        val jsonHeaders = listOf("Content-Type" to "application/json")
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.query.contains("doType=query") -> {
                    val askedXnm = Regex("xnm=(\\d{4})").find(req.body)?.groupValues?.get(1).orEmpty()
                    val room = if (askedXnm == "2026") "钟海楼9999" else "钟海楼0203"
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"totalPage":1,"totalResult":1,"items":[{"cdmc":"$room","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"}]}"""
                    )
                }
                req.path == "/cdjy/cdjy_cxKxcdlb.html" -> MockHttpResp(
                    200,
                    body = """
                        <html><body>
                        <select id="xnm"><option value="${ctxXnm.get()}" selected>${ctxXnm.get()}-2026</option></select>
                        <select id="xqm"><option value="3" selected>1</option></select>
                        <select id="xqh_id"><option value="1" selected>湖光校区</option></select>
                        </body></html>
                    """.trimIndent()
                )
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """[{"zs":"1","qsrq":"2026-08-31"}]"""
                )
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val r1 = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 2, "", "2025", "3")
            assertTrue("initial empty-room query should succeed, got $r1", r1 is NativeCallResult.Success)
            assertTrue(
                "expected 2025 term room, got ${(r1 as NativeCallResult.Success).data.rooms.map { it.roomName }}",
                r1.data.rooms.any { it.roomName == "钟海楼0203" }
            )

            // 学校侧新学期已切换，但本地 settings 的 fallback 值暂时还是旧的 2025
            ctxXnm.set("2026")
            val c = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue("course sync should succeed, got $c", c is NativeCallResult.Success)

            val r2 = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 2, "", "2025", "3")
            assertTrue("query after course sync should succeed, got $r2", r2 is NativeCallResult.Success)
            val rooms = (r2 as NativeCallResult.Success).data.rooms.map { it.roomName }
            assertTrue(
                "Course sync success must clear term-specific empty-room caches; got old-term rooms $rooms",
                rooms.contains("钟海楼9999")
            )
        }
    }

    @Test
    fun forbiddenEndpointIsNotAuthExpiredAndCandidatesContinue() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val candidateHits = AtomicInteger(0)
        val menuHtml = """<html><body><div id="cdNav"></div><a onclick="clickMenu('N305999','/cjcx/cjcx_cxDgXscj.html','学生成绩查询')">成绩</a></body></html>"""
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = menuHtml)
                req.path.startsWith("/cjcx/") -> {
                    when {
                        req.query.contains("doType=query") && req.query.contains("gnmkdm=N305999") -> {
                            candidateHits.incrementAndGet()
                            MockHttpResp(403, body = "<html><body>无操作权限</body></html>")
                        }
                        req.query.contains("doType=query") && req.path.contains("djks") -> MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[],"totalPage":1,"totalResult":0}"""
                        )
                        // 默认成绩端点本次不可用（404）：迫使引擎回退菜单/发现端点，验证 403 候选不会中断探测。
                        req.query.contains("doType=query") &&
                            req.path.endsWith("/cjcx/cjcx_cxDcListByXs.html") &&
                            req.query.contains("gnmkdm=N305007") -> {
                            candidateHits.incrementAndGet()
                            MockHttpResp(
                                200,
                                headers = jsonHeaders,
                                body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                            )
                        }
                        req.query.contains("doType=query") -> MockHttpResp(404, body = "not found")
                        else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("A 403 no-permission candidate must not abort the grade probe, got $res", res is NativeCallResult.Success)
            assertEquals(1, (res as NativeCallResult.Success).data.grades.size)
            assertNotNull("A 403 no-permission candidate must not clear the session menu cache", engine.getCachedMenuEndpoints(SyncChannel.ON_CAMPUS))
            assertTrue("candidate probe should continue past the 403 endpoint", candidateHits.get() >= 2)
        }
    }

    @Test
    fun forbiddenWithAuthFormStillCountsAsAuthExpired() = runBlocking {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                req.path.startsWith("/cjcx/") && req.query.contains("doType=query") ->
                    MockHttpResp(403, body = loginForm)
                else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("403 + auth form body is reliable evidence of an expired session, got $res", res is NativeCallResult.AuthExpired)
        }
    }

    @Test
    fun logoutAbortsWholeMultiRequestOperationBeforeFurtherRequests() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val totalRequests = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            totalRequests.incrementAndGet()
            // v4: fetchAcademicOptions 的第一跳是默认 options 端点直连（不再先 GET initMenu）；
            // 在它还没回来时退出登录，后续回退菜单/候选端点请求都必须被操作级 epoch 作废。
            if (req.path == "/kbcx/xskbcx_cxXskbcxIndex.html") {
                started.countDown()
                release.await(3, TimeUnit.SECONDS)
                MockHttpResp(
                    200,
                    body = "<html><body><div id='cdNav'></div></body></html>",
                    headers = listOf("Set-Cookie" to "STALE_OPERATION_COOKIE=SHOULD_NOT_APPEAR; Path=/; HttpOnly")
                )
            } else {
                MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val resultRef = AtomicReference<Any?>(null)
            val job = launch(Dispatchers.Default) {
                resultRef.set(engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true))
            }
            assertTrue("server should receive the in-flight request", started.await(5, TimeUnit.SECONDS))
            // 退出登录发生在第一个请求还没回来时：同一操作的后续候选端点请求都必须被作废，而不是重新抓新 epoch。
            engine.clearAllCookiesAndCache()
            release.countDown()
            job.join()
            val res = resultRef.get()
            assertTrue("Operation must not return success after logout, got $res", res is NativeCallResult.Failure)
            assertEquals("No further HTTP requests may be issued after logout", 1, totalRequests.get())
            assertFalse(
                "Cookies from post-logout requests must not be written back",
                store.getCookieHeader(server.baseUrl).orEmpty().contains("STALE_OPERATION_COOKIE")
            )
        }
    }

    @Test
    fun coroutineCancellationStopsFurtherEndpointRequests() = runBlocking {
        val endpointHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            if (req.path == "/kbcx/xskbcx_cxXskbcxIndex.html") {
                endpointHits.incrementAndGet()
                Thread.sleep(400)
                MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
            } else {
                MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val job = launch(Dispatchers.Default) {
                engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            }
            val deadline = System.currentTimeMillis() + 5_000
            while (endpointHits.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
            assertTrue("first endpoint request should start", endpointHits.get() >= 1)
            job.cancelAndJoin()
            assertEquals("Cancelled job must not probe further candidates", 1, endpointHits.get())
        }
    }

    // ==================== 后端性能：并行快刷、单飞去重、跨进程端点缓存、遥测 ====================

    private class FakeWarmEndpointStore(
        var grade: String? = null,
        var exam: String? = null,
        var termOptions: PersistedTermOptions? = null,
        var semesterInfo: PersistedSemesterInfo? = null,
        var emptyRoomCtx: PersistedEmptyRoomContext? = null
    ) : SyncWarmEndpointStore {
        var cleared = false
        var termOptionsOwner: SyncChannel? = null
        var semesterInfoOwner: SyncChannel? = null
        var emptyRoomCtxOwner: SyncChannel? = null
        var savedTermOptionsCalls = 0
        var savedSemesterInfoCalls = 0
        var savedEmptyRoomCtxCalls = 0
        var clearedEmptyRoomCtxCalls = 0
        override fun gradeEndpoint(channel: SyncChannel): String? = grade
        override fun examEndpoint(channel: SyncChannel): String? = exam
        override fun saveGradeEndpoint(channel: SyncChannel, endpoint: String) { grade = endpoint }
        override fun saveExamEndpoint(channel: SyncChannel, endpoint: String) { exam = endpoint }
        override fun removeGradeEndpoint(channel: SyncChannel) { grade = null }
        override fun removeExamEndpoint(channel: SyncChannel) { exam = null }
        override fun loadTermOptions(channel: SyncChannel): PersistedTermOptions? =
            termOptions?.takeIf { termOptionsOwner == null || termOptionsOwner == channel }
        override fun saveTermOptions(channel: SyncChannel, snapshot: PersistedTermOptions) {
            termOptions = snapshot
            termOptionsOwner = channel
            savedTermOptionsCalls++
        }
        override fun loadSemesterInfo(channel: SyncChannel, xnm: String, xqm: String): PersistedSemesterInfo? =
            semesterInfo?.takeIf {
                (semesterInfoOwner == null || semesterInfoOwner == channel) &&
                    it.xnm == xnm.trim() && it.xqm == xqm.trim()
            }
        override fun saveSemesterInfo(channel: SyncChannel, info: PersistedSemesterInfo) {
            semesterInfo = info
            semesterInfoOwner = channel
            savedSemesterInfoCalls++
        }
        override fun loadEmptyRoomContext(channel: SyncChannel): PersistedEmptyRoomContext? =
            emptyRoomCtx?.takeIf { emptyRoomCtxOwner == null || emptyRoomCtxOwner == channel }
        override fun saveEmptyRoomContext(channel: SyncChannel, snapshot: PersistedEmptyRoomContext) {
            emptyRoomCtx = snapshot
            emptyRoomCtxOwner = channel
            savedEmptyRoomCtxCalls++
        }
        override fun clearEmptyRoomContext(channel: SyncChannel?) {
            emptyRoomCtx = null
            emptyRoomCtxOwner = null
            clearedEmptyRoomCtxCalls++
        }
        override fun clear(channel: SyncChannel?) {
            cleared = true
            grade = null
            exam = null
            termOptions = null
            termOptionsOwner = null
            semesterInfo = null
            semesterInfoOwner = null
            emptyRoomCtx = null
            emptyRoomCtxOwner = null
        }
    }

    @Test
    fun coldQuickRefreshOverlapsSavedTermCoursesWithOptionsProbe() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="12">2</option><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val coursePostSeen = CountDownLatch(1)
        val optionsOverlapped = AtomicBoolean(false)
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        val coursePostHits = AtomicInteger(0)
        val calendarHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    // 课表 POST 若能与 options 并行到达，这里立即返回 true；串行实现会等满 2 秒并记录 false。
                    optionsOverlapped.set(coursePostSeen.await(2, TimeUnit.SECONDS))
                    MockHttpResp(200, body = optionsHtml)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    coursePostHits.incrementAndGet()
                    coursePostSeen.countDown()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> {
                    calendarHits.incrementAndGet()
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(null, SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期")
            assertTrue("quick refresh should succeed: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            val ok = outcome as QuickRefreshNativeOutcome.Success
            assertEquals(1, ok.courses.size)
            assertEquals("2026", ok.yearCode)
            assertEquals("3", ok.semesterCode)
            assertEquals("2026-2027 第一学期", ok.termLabel)
            assertTrue("options probe must overlap the saved-term course POST (not block it)", optionsOverlapped.get())
            assertEquals("options should be requested once", 1, optionsHits.get())
            assertEquals("saved-term course POST must be reused, not repeated", 1, coursePostHits.get())
            assertEquals(1, calendarHits.get())
            assertEquals(1, menuHits.get())
            val profile = engine.lastPerfProfile
            assertNotNull("perf profile should be recorded for quick refresh", profile)
            assertTrue(
                "perf profile should include options/courses phases: ${profile?.phasesMs}",
                profile!!.phasesMs.containsKey("options") && profile.phasesMs.containsKey("courses")
            )
            assertTrue("request count should cover all HTTP calls: $profile", profile.requestCount >= 4)
        }
    }

    @Test
    fun coldQuickRefreshNewTermDiscardsSavedTermResultAndFetchesCurrentTerm() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="12">2</option><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val savedCourseStarted = CountDownLatch(1)
        val optionsOverlapped = AtomicBoolean(false)
        val optionsHits = AtomicInteger(0)
        val savedCourseHits = AtomicInteger(0)
        val newCourseHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = menuHtml)
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    optionsOverlapped.set(savedCourseStarted.await(2, TimeUnit.SECONDS))
                    MockHttpResp(200, body = optionsHtml)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    if (req.body.contains("xnm=2025&xqm=12")) {
                        savedCourseHits.incrementAndGet()
                        savedCourseStarted.countDown()
                        Thread.sleep(150)
                        MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"kbList":[{"kcmc":"旧学期课","xm":"老师","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                        )
                    } else if (req.body.contains("xnm=2026&xqm=3")) {
                        newCourseHits.incrementAndGet()
                        MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"kbList":[{"kcmc":"新学期课","xm":"老师","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                        )
                    } else {
                        MockHttpResp(404)
                    }
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(null, SyncChannel.ON_CAMPUS, "2025", "12", "2025-2026 第二学期")
            assertTrue("new-term quick refresh should succeed: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            val ok = outcome as QuickRefreshNativeOutcome.Success
            assertEquals(listOf("新学期课"), ok.courses.map { it.name })
            assertEquals("2026", ok.yearCode)
            assertEquals("3", ok.semesterCode)
            assertEquals("2026-2027 第一学期", ok.termLabel)
            assertTrue("saved-term course request should start in parallel with options", optionsOverlapped.get())
            assertTrue("saved-term request should be attempted then discarded", savedCourseHits.get() >= 1)
            assertEquals("new term must be fetched exactly once", 1, newCourseHits.get())
            assertEquals(1, optionsHits.get())
        }
    }

    @Test
    fun coldQuickRefreshOptionsAuthExpiredStillWinsOverSavedTermResult() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val jsonHeaders = listOf("Content-Type" to "application/json")
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = menuHtml)
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> MockHttpResp(200, body = loginForm)
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(null, SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期")
            assertTrue(
                "options auth expiry must not be masked by a saved-term course success: $outcome",
                outcome is QuickRefreshNativeOutcome.NeedsLogin
            )
            assertFalse((outcome as QuickRefreshNativeOutcome.NeedsLogin).isMfa)
        }
    }

    @Test
    fun coldQuickRefreshOptionsHttpFailureFallsBackToSavedTermCourseResult() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val coursePostHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = menuHtml)
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> MockHttpResp(500, body = "server error")
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    coursePostHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(null, SyncChannel.ON_CAMPUS, "2025", "12", "2025-2026 第二学期")
            assertTrue("options HTTP failure should keep saved-term fallback: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            val ok = outcome as QuickRefreshNativeOutcome.Success
            assertEquals("2025", ok.yearCode)
            assertEquals("12", ok.semesterCode)
            assertEquals("2025-2026 第二学期", ok.termLabel)
            assertEquals(1, ok.courses.size)
            assertEquals("saved-term course POST should be fetched once and reused", 1, coursePostHits.get())
        }
    }

    @Test
    fun concurrentAcademicOptionsCallsShareSingleFlightRequest() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    Thread.sleep(250)
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val (a, b) = coroutineScope {
                val aDef = async(Dispatchers.Default) { engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS) }
                val bDef = async(Dispatchers.Default) { engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS) }
                aDef.await() to bDef.await()
            }
            assertTrue("first concurrent options call should succeed: $a", a is NativeCallResult.Success)
            assertTrue("second concurrent options call should succeed: $b", b is NativeCallResult.Success)
            assertEquals("concurrent non-force options calls must share one in-flight fetch", 1, optionsHits.get())
            assertEquals("default options endpoint success must not trigger any initMenu discovery", 0, menuHits.get())

            // forceRefresh 仍必须绕过缓存重新请求，不能被单飞吞掉。
            val forced = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            assertTrue("forced options refresh should succeed: $forced", forced is NativeCallResult.Success)
            assertEquals("forceRefresh must bypass the cached options payload", 2, optionsHits.get())
        }
    }

    @Test
    fun optionsDefaultEndpointDirectFirstSkipsMenuAndMarksSessionWarm() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="12">2</option><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        body = """<html><body><div id='cdNav'></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxXskbcxIndex.html','学生课表查询')">课表</a></body></html>"""
                    )
                }
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            assertFalse(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            val first = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("default options endpoint should succeed directly: $first", first is NativeCallResult.Success)
            val payload = (first as NativeCallResult.Success).data
            assertFalse("direct options must be real parsed data, not the fallback heuristic", payload.isFallback)
            assertEquals("2026", payload.yearOptions[payload.defaultYearIndex].value)
            assertEquals("第一学期", payload.semesterOptions[payload.defaultSemesterIndex].text)
            assertEquals("first options fetch must hit the default endpoint once", 1, optionsHits.get())
            assertEquals("successful default options fetch must not touch initMenu", 0, menuHits.get())
            assertTrue("a live valid options page proves the JW session is warm", engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            assertTrue(
                "default-only success leaves the menu cache empty (no fake menu)",
                engine.getCachedMenuEndpoints(SyncChannel.ON_CAMPUS) == null
            )

            // 10 分钟缓存命中：0 请求、0 菜单
            val cached = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(cached is NativeCallResult.Success)
            assertEquals(1, optionsHits.get())
            assertEquals(0, menuHits.get())

            // options 直连成功也足以让后续 verify 走 90 秒 warm 缓存（0 请求）。
            val warmVerify = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS)
            assertTrue("warm verify should be Ready: $warmVerify", warmVerify is SessionCheckResult.Ready)
            assertEquals("warm verify must not fire initMenu", 0, menuHits.get())
            assertEquals("warm verify must not refetch options", 1, optionsHits.get())

            // forceRefresh 绕过缓存但依旧走默认端点、依旧不需要菜单。
            val forced = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            assertTrue("forced options refresh should succeed: $forced", forced is NativeCallResult.Success)
            assertEquals(2, optionsHits.get())
            assertEquals(0, menuHits.get())

            // 清缓存后 lastVerifiedAt 被清，必须重新请求且恢复未被判定 warm。
            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            assertFalse(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            val afterInvalidate = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(afterInvalidate is NativeCallResult.Success)
            assertEquals(3, optionsHits.get())
            assertEquals(0, menuHits.get())
        }
    }

    @Test
    fun optionsDefaultEndpointFailureFallsBackToMenuDiscoveredEndpoint() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val menuHtml = """<html><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxAltXskbcxIndex.html','学生课表查询')">课表</a></body></html>"""
        val defaultHits = AtomicInteger(0)
        val menuHits = AtomicInteger(0)
        val altHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    defaultHits.incrementAndGet()
                    MockHttpResp(500, body = "server error")
                }
                "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                "/kbcx/xskbcx_cxAltXskbcxIndex.html" -> {
                    altHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("fallback discovered endpoint should yield real options: $res", res is NativeCallResult.Success)
            val payload = (res as NativeCallResult.Success).data
            assertFalse("fallback-discovered options must not be heuristic fallback", payload.isFallback)
            assertEquals("2026", payload.yearOptions[payload.defaultYearIndex].value)
            assertEquals("3", payload.semesterOptions[payload.defaultSemesterIndex].value)
            assertEquals(
                "default options endpoint must be attempted exactly once even on fallback (prefetched, not re-requested)",
                1,
                defaultHits.get()
            )
            assertEquals("failed default options endpoint must fall back to menu discovery once", 1, menuHits.get())
            assertEquals("discovered alt schedule endpoint must be fetched once", 1, altHits.get())
            val menu = engine.getCachedMenuEndpoints(SyncChannel.ON_CAMPUS)
            assertNotNull(menu)
            assertTrue("fallback must cache the parsed menu for later use", menu!!.scheduleIndexEps.any { it.contains("xskbcx_cxAltXskbcxIndex") })
            assertTrue("fallback success must still mark the session verified", engine.isSessionWarm(SyncChannel.ON_CAMPUS))
        }
    }

    @Test
    fun optionsEmptyDefaultResponseFallsBackToMenuDiscoveredEndpoint() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val menuHtml = """<html><body><div id="cdNav"></div><a onclick="clickMenu('N2151','/kbcx/xskbcx_cxAltXskbcxIndex.html','学生课表查询')">课表</a></body></html>"""
        val defaultHits = AtomicInteger(0)
        val menuHits = AtomicInteger(0)
        val altHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    defaultHits.incrementAndGet()
                    MockHttpResp(200, body = "")
                }
                "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                "/kbcx/xskbcx_cxAltXskbcxIndex.html" -> {
                    altHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val res = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("empty default page must not be treated as options; discovered endpoint should win: $res", res is NativeCallResult.Success)
            assertFalse((res as NativeCallResult.Success).data.isFallback)
            assertEquals(1, defaultHits.get())
            assertEquals(1, menuHits.get())
            assertEquals(1, altHits.get())
        }
    }

    @Test
    fun optionsDirectFailurePreservesAuthMfaWebVpnEvalEmptyHttpAndNetworkSemantics() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val optionsPath = "/kbcx/xskbcx_cxXskbcxIndex.html"
        val menuPath = "/xtgl/index_initMenu.html"

        suspend fun runScenario(
            default: MockHttpResp,
            channel: SyncChannel = SyncChannel.ON_CAMPUS,
            useWebVpnHost: Boolean = false
        ): Triple<NativeCallResult<TermOptionsPayload>, Int, Int> {
            val defaultHits = AtomicInteger(0)
            val menuHits = AtomicInteger(0)
            var result: NativeCallResult<TermOptionsPayload>? = null
            LocalMiniHttpServer { req ->
                when (req.path) {
                    optionsPath -> {
                        defaultHits.incrementAndGet()
                        default
                    }
                    menuPath -> {
                        menuHits.incrementAndGet()
                        MockHttpResp(200, body = menuHtml)
                    }
                    else -> MockHttpResp(404)
                }
            }.use { server ->
                val engine = GdouNativeSyncEngine(
                    cookieStore = InMemoryGdouCookieStore(),
                    customBaseUrlOverride = server.baseUrl,
                    allowLoopbackForTest = true,
                    webVpnHostOverride = if (useWebVpnHost) server.baseUrl else null
                )
                result = engine.fetchAcademicOptions(channel)
            }
            return Triple(result!!, menuHits.get(), defaultHits.get())
        }

        // 1) 认证页（200 登录表单）：回退后仍上报 AuthExpired（普通登录过期，不误报 MFA/WebVPN）
        val (auth, authMenu, authDefault) = runScenario(MockHttpResp(200, body = loginForm))
        assertTrue("login form from default options page must map to AuthExpired: $auth", auth is NativeCallResult.AuthExpired)
        val authExpired = auth as NativeCallResult.AuthExpired
        assertFalse(authExpired.isMfa)
        assertFalse(authExpired.isWebVpnDenied)
        assertTrue("auth expiry reason should mention login: ${authExpired.message}", authExpired.message.contains("登录"))
        assertEquals("auth fallback should run menu discovery once", 1, authMenu)
        assertEquals("direct default response must be reused by the fallback loop, not refetched", 1, authDefault)

        // 2) MFA 302：保留 isMfa
        val (mfa, mfaMenu, mfaDefault) = runScenario(
            MockHttpResp(302, headers = listOf("Location" to "/reauthCheck/reAuthLoginView.do"))
        )
        assertTrue("MFA redirect must surface as AuthExpired: $mfa", mfa is NativeCallResult.AuthExpired)
        assertTrue((mfa as NativeCallResult.AuthExpired).isMfa)
        assertTrue(mfa.message.contains("二次验证"))
        assertEquals(1, mfaMenu)
        assertEquals(1, mfaDefault)

        // 3) WebVPN denied 302：仅 WEBVPN 通道 + 网关自身主机/路径才保留 isWebVpnDenied
        val (denied, deniedMenu, deniedDefault) = runScenario(
            MockHttpResp(302, headers = listOf("Location" to "/wengine-vpn/denied")),
            channel = SyncChannel.WEBVPN,
            useWebVpnHost = true
        )
        assertTrue("WebVPN denied redirect must surface as AuthExpired: $denied", denied is NativeCallResult.AuthExpired)
        assertTrue((denied as NativeCallResult.AuthExpired).isWebVpnDenied)
        assertTrue(denied.message.contains("WebVPN"))
        assertEquals(1, deniedMenu)
        assertEquals(1, deniedDefault)
        // N1：同一路径在非 WEBVPN 通道不得被当成 WebVPN 拒绝
        val (campusDeniedPath, _, _) = runScenario(
            MockHttpResp(302, headers = listOf("Location" to "/wengine-vpn/denied"))
        )
        assertTrue("non-WebVPN channel hitting denied path must not be flagged as WebVPN denied: $campusDeniedPath", campusDeniedPath !is NativeCallResult.AuthExpired)

        // 4) 评教拦截 200 HTML
        val evalHtml = "<html><body><p>你有课程未通过，请点击查看详情并确认后方可进行后续操作</p></body></html>"
        val (evalRes, evalMenu, evalDefault) = runScenario(MockHttpResp(200, body = evalHtml))
        assertTrue("eval intercept page must map to EvalIntercept: $evalRes", evalRes is NativeCallResult.EvalIntercept)
        assertTrue((evalRes as NativeCallResult.EvalIntercept).message.contains("评价"))
        assertEquals(1, evalMenu)
        assertEquals(1, evalDefault)

        // 5) 200 空响应：回退后按 HTTP 失败（非网络错误）处理，不能误判成 fallback 成功
        val (empty, emptyMenu, emptyDefault) = runScenario(MockHttpResp(200, body = ""))
        assertTrue("blank options page must fail after fallback: $empty", empty is NativeCallResult.Failure)
        assertFalse((empty as NativeCallResult.Failure).isNetworkError)
        assertTrue("blank body hint should mention empty page: ${empty.message}", empty.message.contains("空页面"))
        assertEquals(1, emptyMenu)
        assertEquals(1, emptyDefault)

        // 6) HTTP 500
        val (http500, httpMenu, httpDefault) = runScenario(MockHttpResp(500, body = "server error"))
        assertTrue("HTTP 500 must map to non-network Failure: $http500", http500 is NativeCallResult.Failure)
        assertFalse((http500 as NativeCallResult.Failure).isNetworkError)
        assertTrue("HTTP failure hint should include status: ${http500.message}", http500.message.contains("HTTP 500"))
        assertEquals(1, httpMenu)
        assertEquals(1, httpDefault)

        // 7) 403 无操作权限不是登录过期
        val (forbidden, forbiddenMenu, forbiddenDefault) = runScenario(MockHttpResp(403, body = "<html><body>无操作权限</body></html>"))
        assertTrue("403 no-permission must be Failure, not AuthExpired: $forbidden", forbidden is NativeCallResult.Failure)
        assertFalse((forbidden as NativeCallResult.Failure).isNetworkError)
        assertTrue("403 hint should mention unavailable entry: ${forbidden.message}", forbidden.message.contains("暂未开放"))
        assertEquals(1, forbiddenMenu)
        assertEquals(1, forbiddenDefault)

        // 8) 网络错误：连接被拒（关闭的本地端口）仍映射为 isNetworkError=true
        val dead = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val deadPort = dead.localPort
        dead.close()
        val offlineEngine = GdouNativeSyncEngine(
            cookieStore = InMemoryGdouCookieStore(),
            customBaseUrlOverride = "http://127.0.0.1:$deadPort",
            allowLoopbackForTest = true
        )
        val offline = offlineEngine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
        assertTrue("unreachable host must map to Failure: $offline", offline is NativeCallResult.Failure)
        assertTrue((offline as NativeCallResult.Failure).isNetworkError)
        assertTrue("network failure hint should mention network: ${offline.message}", offline.message.contains("网络"))
    }

    @Test
    fun allSyncDefaultGradeExamAndLevelExamFailuresShareOneMenuDiscoveryFallback() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val menuHtml = """
            <html><title>教学管理信息服务平台</title><body><div id="cdNav"></div>
            <a onclick="clickMenu('N305005','/cjcx/cjcx_cxDgXscj.html','学生成绩查询')">成绩</a>
            <a onclick="clickMenu('N358105','/kwgl/kscx_cxAltKsxxIndex.html','考试信息查询')">考试</a>
            <a onclick="clickMenu('N305010','/cjcx/djkscx_cxXsDjksxxIndex.html','等级考试成绩查询')">等级考</a>
            </body></html>
        """.trimIndent()
        val menuHits = AtomicInteger(0)
        val gradeWarmupHits = AtomicInteger(0)
        val examWarmupHits = AtomicInteger(0)
        val gradeDefaultHits = AtomicInteger(0)
        val examDefaultHits = AtomicInteger(0)
        val levelPrimaryHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            val q = req.query
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                req.path == "/cjcx/cjcx_cxDcListByXs.html" && q.contains("doType=query") && q.contains("gnmkdm=N305005") -> {
                    gradeDefaultHits.incrementAndGet()
                    MockHttpResp(500, body = "grade default down")
                }
                req.path == "/cjcx/cjcx_cxDgXscj.html" && req.method == "GET" && !q.contains("doType=query") -> {
                    gradeWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<html><title>成绩查询</title><body><div id='cdNav'></div></body></html>")
                }
                req.path == "/cjcx/cjcx_cxDgXscj.html" && q.contains("doType=query") -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                )
                req.path == "/cjcx/djkscx_cxXsDjksxxIndex.html" && q.contains("doType=query") && q.contains("gnmkdm=N305010") -> {
                    levelPrimaryHits.incrementAndGet()
                    MockHttpResp(500, body = "level default down")
                }
                req.path == "/cjcx/djkscx_cxXsDjksxxIndex.html" && q.contains("doType=query") && q.contains("gnmkdm=N358115") -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"items":[{"djksmc":"大学英语四级","cj":"542","ksrq":"2026-06"}],"totalPage":1,"totalResult":1}"""
                )
                req.path == "/kwgl/kscx_cxXsksxxIndex.html" && q.contains("doType=query") && q.contains("gnmkdm=N358105") -> {
                    examDefaultHits.incrementAndGet()
                    MockHttpResp(500, body = "exam default down")
                }
                req.path == "/kwgl/kscx_cxXsksxxIndex.html" && !q.contains("doType=query") -> {
                    examWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<html><title>考试信息</title><body><div id='cdNav'></div></body></html>")
                }
                req.path == "/kwgl/kscx_cxAltKsxxIndex.html" && q.contains("doType=query") -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"items":[{"kcmc":"大学物理","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                )
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val out = engine.syncModules(SyncChannel.ON_CAMPUS, "all", "2026", "3", "2026-2027 第一学期")
            assertTrue("courses should succeed: ${out.coursesResult}", out.coursesResult is NativeCallResult.Success)
            assertTrue("grades should succeed via discovered fallback: ${out.gradesResult}", out.gradesResult is NativeCallResult.Success)
            val grades = (out.gradesResult as NativeCallResult.Success).data
            assertEquals(1, grades.grades.size)
            assertEquals("level exams must still be completed via secondary default/legacy probe", 1, grades.levelExams.size)
            assertTrue("legacy fallback that yields non-empty level exams is a complete result", grades.levelExamsAuthoritative)
            assertTrue("exams should succeed via discovered fallback: ${out.examsResult}", out.examsResult is NativeCallResult.Success)
            assertEquals(1, (out.examsResult as NativeCallResult.Success).data.size)
            assertEquals("grade/exam/level-exam fallbacks must share exactly one initMenu GET", 1, menuHits.get())
            assertEquals("grade warmup page must be fetched once on fallback", 1, gradeWarmupHits.get())
            assertEquals("exam warmup page must be fetched once on fallback", 1, examWarmupHits.get())
            assertTrue("grade default endpoint should have been attempted", gradeDefaultHits.get() >= 1)
            assertTrue("exam default endpoint should have been attempted", examDefaultHits.get() >= 1)
            assertTrue("level-exam default endpoint should have been attempted", levelPrimaryHits.get() >= 1)
        }
    }

    @Test
    fun syncModulesAllUsesDirectDefaultEndpointsWithoutMenuDiscovery() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val menuHits = AtomicInteger(0)
        val coursePostHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    coursePostHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                req.path.startsWith("/cjcx/") -> {
                    when {
                        req.path.contains("djks") && req.query.contains("doType=query") ->
                            MockHttpResp(200, headers = jsonHeaders, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                        req.query.contains("doType=query") -> MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                        )
                        else -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                req.path.startsWith("/kwgl/") -> {
                    if (req.query.contains("doType=query")) {
                        MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"items":[{"kcmc":"大学物理","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                        )
                    } else {
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    }
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val out = engine.syncModules(SyncChannel.ON_CAMPUS, "all", "2026", "3", "2026-2027 第一学期")
            assertTrue("courses should succeed: ${out.coursesResult}", out.coursesResult is NativeCallResult.Success)
            assertTrue("grades should succeed: ${out.gradesResult}", out.gradesResult is NativeCallResult.Success)
            assertTrue("exams should succeed: ${out.examsResult}", out.examsResult is NativeCallResult.Success)
            assertEquals(
                "all modules must resolve via default endpoints without any initMenu discovery on the happy path",
                0,
                menuHits.get()
            )
            assertEquals(1, coursePostHits.get())
            val profile = engine.lastPerfProfile
            assertNotNull(profile)
            assertTrue(
                "all-sync perf profile should include schedules/grades/exams phases: ${profile?.phasesMs}",
                profile!!.phasesMs.containsKey("courses") &&
                    profile.phasesMs.containsKey("grades") &&
                    profile.phasesMs.containsKey("exams")
            )
            assertTrue("all-sync request count should be positive: $profile", profile.requestCount > 0)
        }
    }

    @Test
    fun persistedWarmEndpointsSkipWarmupGetsOnColdEngine() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val gradeWarmupHits = AtomicInteger(0)
        val examWarmupHits = AtomicInteger(0)
        val gradeQueryHits = AtomicInteger(0)
        val examQueryHits = AtomicInteger(0)
        val menuHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                req.path == "/cjcx/cjcx_cxDgXscj.html" && !req.query.contains("doType=query") -> {
                    gradeWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.query.contains("doType=query") -> {
                    gradeQueryHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                    )
                }
                req.path.contains("djks") && req.query.contains("doType=query") ->
                    MockHttpResp(200, headers = jsonHeaders, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                req.path == "/kwgl/kscx_cxXsksxxIndex.html" && !req.query.contains("doType=query") -> {
                    examWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                req.path == "/kwgl/kscx_cxXsksxxIndex.html" && req.query.contains("doType=query") -> {
                    examQueryHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"items":[{"kcmc":"大学物理","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                    )
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore(
                grade = "/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305005",
                exam = "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"
            )
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val grades = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("persisted grade endpoint should succeed: $grades", grades is NativeCallResult.Success)
            val exams = engine.syncExams(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue("persisted exam endpoint should succeed: $exams", exams is NativeCallResult.Success)
            assertEquals("persisted grade endpoint must skip HTML warmup GET", 0, gradeWarmupHits.get())
            assertEquals(1, gradeQueryHits.get())
            assertEquals("persisted exam endpoint must skip HTML warmup GET", 0, examWarmupHits.get())
            assertEquals(1, examQueryHits.get())
            assertEquals(
                "warm grade/exam endpoint hits must not concurrently fire initMenu (even when level-exam defaults return empty)",
                0,
                menuHits.get()
            )
        }
    }

    @Test
    fun stalePersistedEndpointFallsBackToDefaultEndpointWithoutWarmupAndUpdatesStore() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val staleHits = AtomicInteger(0)
        val gradeWarmupHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = "<div id='cdNav'></div>")
                req.path == "/cjcx/cjcx_cxOld.html" -> {
                    staleHits.incrementAndGet()
                    MockHttpResp(404, body = "not found")
                }
                req.path == "/cjcx/cjcx_cxDgXscj.html" && !req.query.contains("doType=query") -> {
                    gradeWarmupHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.query.contains("doType=query") -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""
                )
                req.path.contains("djks") && req.query.contains("doType=query") ->
                    MockHttpResp(200, headers = jsonHeaders, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore(grade = "/cjcx/cjcx_cxOld.html?doType=query&gnmkdm=N305005")
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val grades = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("stale persisted endpoint must fall back to a working one: $grades", grades is NativeCallResult.Success)
            assertTrue("stale persisted endpoint should be tried first", staleHits.get() >= 1)
            assertEquals(
                "after stale persisted endpoint, default grade endpoint must succeed without HTML warmup/menu",
                0,
                gradeWarmupHits.get()
            )
            assertEquals(
                "store should be updated with the newly proven endpoint",
                "/cjcx/cjcx_cxDcListByXs.html?doType=query&gnmkdm=N305005",
                store.grade
            )
        }
    }

    @Test
    fun concurrentVerifyAndFailedOptionsCallsShareSingleFlightWithoutMultiplyingRetries() = runBlocking {
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    Thread.sleep(200)
                    MockHttpResp(200, body = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>")
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    Thread.sleep(150)
                    MockHttpResp(500, body = "server error")
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val sessions = coroutineScope {
                val a = async(Dispatchers.Default) { engine.establishOrVerifySession(SyncChannel.ON_CAMPUS) }
                val b = async(Dispatchers.Default) { engine.establishOrVerifySession(SyncChannel.ON_CAMPUS) }
                a.await() to b.await()
            }
            assertTrue(
                "both concurrent non-force verifies should be Ready: ${sessions.first} / ${sessions.second}",
                sessions.first is SessionCheckResult.Ready && sessions.second is SessionCheckResult.Ready
            )
            assertEquals("concurrent non-force verifies must share one menu GET", 1, menuHits.get())

            val (fa, fb) = coroutineScope {
                val a = async(Dispatchers.Default) { engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS) }
                val b = async(Dispatchers.Default) { engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS) }
                a.await() to b.await()
            }
            assertTrue(
                "both concurrent options calls should fail: $fa / $fb",
                fa is NativeCallResult.Failure && fb is NativeCallResult.Failure
            )
            assertEquals(
                "concurrent failed options calls must share one in-flight attempt, not retry serially",
                1,
                optionsHits.get()
            )
        }
    }

    // ==================== 乐观快刷：有本地会话 cookie 时跳过串行 verify ====================

    private fun fakeQuickRefreshContext(): android.content.Context {
        // JVM 单测没有 Android 运行时：用 Unsafe 分配一个未初始化的 ContextWrapper 作为「非空 context」哨兵。
        // 乐观成功/强制续期成功的路径不会调用 Context 的任何方法；需要探测的用例由 probe override 接管。
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val allocated = unsafeClass.getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, android.content.ContextWrapper::class.java)
        return allocated as android.content.Context
    }

    @Test
    fun optimisticQuickRefreshWithJwCookieSkipsSerialVerifyAndOverlapsOptionsWithCourse() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val coursePostSeen = CountDownLatch(1)
        val optionsOverlappedWithCourse = AtomicBoolean(false)
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        val coursePostHits = AtomicInteger(0)
        val calendarHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = menuHtml)
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    // 课表 POST 若与默认 options 直连并行到达，这里立即返回 true；串行实现会等满 2 秒并记录 false。
                    optionsOverlappedWithCourse.set(coursePostSeen.await(2, TimeUnit.SECONDS))
                    MockHttpResp(200, body = optionsHtml)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    coursePostHits.incrementAndGet()
                    coursePostSeen.countDown()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> {
                    calendarHits.incrementAndGet()
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=JW-OPTIMISTIC; Path=/; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(
                fakeQuickRefreshContext(), SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期"
            )
            assertTrue("optimistic quick refresh should succeed: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            val ok = outcome as QuickRefreshNativeOutcome.Success
            assertEquals("2026", ok.yearCode)
            assertEquals("3", ok.semesterCode)
            assertEquals(listOf("工程数学"), ok.courses.map { it.name })
            assertEquals("default options endpoint success must not trigger initMenu", 0, menuHits.get())
            assertTrue(
                "default options GET must overlap the saved-course POST instead of waiting for a serial verify",
                optionsOverlappedWithCourse.get()
            )
            assertEquals(1, optionsHits.get())
            assertEquals(1, coursePostHits.get())
            assertEquals(1, calendarHits.get())
            val profile = engine.lastPerfProfile
            assertNotNull(profile)
            assertEquals("optimistic path must report zero serial verify phase", 0L, profile!!.phasesMs["verify"])
            assertEquals("request count must shrink to options+course+calendar (no initMenu)", 3, profile.requestCount)
            // 乐观成功后应刷新 lastVerifiedAt：warm verify 直接 0 请求命中，不再发 initMenu。
            val hitsBeforeVerify = menuHits.get()
            val session = engine.establishOrVerifySession(SyncChannel.ON_CAMPUS)
            assertTrue("session after optimistic success should be Ready: $session", session is SessionCheckResult.Ready)
            assertEquals("optimistic success should refresh lastVerifiedAt for warm follow-ups", hitsBeforeVerify, menuHits.get())
            assertTrue(
                "options direct success must mark the session warm even though no menu was ever fetched",
                engine.isSessionWarm(SyncChannel.ON_CAMPUS)
            )
        }
    }

    @Test
    fun expiredCookieOptimisticQuickRefreshTriggersSilentCasRenewalAndSucceeds() = runBlocking {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val casMinted = AtomicInteger(0)
        val validJwSession = AtomicBoolean(false)
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            val valid = cookie.contains("JSESSIONID=JW-RENEWED")
            when {
                req.path == "/authserver/login" && cookie.contains("CASTGC=TGT-RENEW-OK") -> {
                    casMinted.incrementAndGet()
                    MockHttpResp(302, headers = listOf("Location" to "https://jw.gdou.edu.cn/sso/jziotlogin?ticket=ST-RENEW-777"))
                }
                req.path == "/sso/jziotlogin" && req.query.contains("ticket=ST-RENEW-777") -> {
                    validJwSession.set(true)
                    MockHttpResp(
                        302,
                        headers = listOf(
                            "Set-Cookie" to "JSESSIONID=JW-RENEWED; Path=/; HttpOnly",
                            "Location" to "/xtgl/index_initMenu.html?jsdm=xs"
                        )
                    )
                }
                req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = if (valid) menuHtml else loginForm)
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" ->
                    MockHttpResp(200, body = if (valid) optionsHtml else loginForm)
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> if (valid) {
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                } else {
                    MockHttpResp(200, body = loginForm)
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=JW-EXPIRED; Path=/; HttpOnly"))
            store.saveResponseCookies("${server.baseUrl}/authserver/login", listOf("CASTGC=TGT-RENEW-OK; Path=/authserver; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                allowLoopbackForTest = true,
                customBaseUrlOverride = server.baseUrl,
                casLoginBaseOverride = "${server.baseUrl}/authserver/login"
            )
            val outcome = engine.quickRefreshCourses(
                fakeQuickRefreshContext(), SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期"
            )
            assertTrue("expired cookie should be recovered via silent CAS renewal: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            assertEquals(1, (outcome as QuickRefreshNativeOutcome.Success).courses.size)
            assertTrue("force verify must trigger CAS ticket mint: casMinted=${casMinted.get()}", casMinted.get() >= 1)
            assertTrue("JW session should be renewed via /sso/jziotlogin", validJwSession.get())
            assertTrue("renewed JSESSIONID should be stored", store.getCookieHeader("${server.baseUrl}/").orEmpty().contains("JW-RENEWED"))
        }
    }

    @Test
    fun expiredCookieOptimisticQuickRefreshFallsBackToForceVerifyAndRetriesOnce() = runBlocking {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val initMenuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        val coursePostHits = AtomicInteger(0)
        // 稳定并发夹具：乐观路径的 options 先失败时会立刻 cancel 并行的 saved 课表请求；
        // 若它尚未真正到达服务端，后续只会有续期后的 1 次 POST，导致“>=2 次”断言时序抖动。
        // 让首轮 options 失败等待首个课表 POST 到达后再返回，确保验证的是「续期后重试」而不是线程调度。
        val firstCoursePostSeen = CountDownLatch(1)
        LocalMiniHttpServer { req ->
            val cookie = req.headers["cookie"].orEmpty()
            val hasNew = cookie.contains("JSESSIONID=JW-RENEWED")
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    val hit = initMenuHits.incrementAndGet()
                    if (!hasNew && hit == 1) {
                        // 乐观路径第一发（options.ensureMenu 内部）：旧 cookie 已过期
                        MockHttpResp(200, body = loginForm)
                    } else if (!hasNew) {
                        // 回退的 establishOrVerifySession(forceReverify=true)：服务端续期并下发新 JSESSIONID
                        MockHttpResp(
                            200,
                            body = menuHtml,
                            headers = listOf("Set-Cookie" to "JSESSIONID=JW-RENEWED; Path=/; HttpOnly")
                        )
                    } else {
                        MockHttpResp(200, body = menuHtml)
                    }
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    if (!hasNew) firstCoursePostSeen.await(2, TimeUnit.SECONDS)
                    MockHttpResp(200, body = if (hasNew) optionsHtml else loginForm)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    coursePostHits.incrementAndGet()
                    firstCoursePostSeen.countDown()
                    if (hasNew) {
                        MockHttpResp(
                            200,
                            headers = jsonHeaders,
                            body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                        )
                    } else {
                        MockHttpResp(200, body = loginForm)
                    }
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=JW-EXPIRED; Path=/; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(
                fakeQuickRefreshContext(), SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期"
            )
            assertTrue("expired cookie should recover after fallback verify: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            assertEquals(1, (outcome as QuickRefreshNativeOutcome.Success).courses.size)
            assertTrue("fallback must run a real verify (initMenu >= 2): ${initMenuHits.get()}", initMenuHits.get() >= 2)
            assertTrue("options must be retried after renewal: ${optionsHits.get()}", optionsHits.get() >= 2)
            assertTrue("course must be retried after renewal: ${coursePostHits.get()}", coursePostHits.get() >= 2)
        }
    }

    @Test
    fun optimisticQuickRefreshVerifyNeedsAuthStillReturnsNeedsLogin() = runBlocking {
        val loginForm = "<html><title>统一身份认证平台</title><form id='pwdFromId'></form></html>"
        val initMenuHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    initMenuHits.incrementAndGet()
                    MockHttpResp(200, body = loginForm)
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> MockHttpResp(200, body = loginForm)
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(200, body = loginForm)
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> MockHttpResp(200, body = loginForm)
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=JW-EXPIRED; Path=/; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(
                fakeQuickRefreshContext(), SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期"
            )
            assertTrue("verify NeedsAuth must surface as NeedsLogin, not Error: $outcome", outcome is QuickRefreshNativeOutcome.NeedsLogin)
            val needs = outcome as QuickRefreshNativeOutcome.NeedsLogin
            assertEquals(SyncChannel.ON_CAMPUS, needs.channel)
            assertFalse(needs.isMfa)
            assertFalse(needs.isWebVpnDenied)
            assertTrue("reason should describe login requirement: ${needs.reason}", needs.reason.contains("登录") || needs.reason.contains("认证"))
            assertTrue("force verify must have run after optimistic auth expiry: initMenuHits=${initMenuHits.get()}", initMenuHits.get() >= 2)
        }
    }

    @Test
    fun noCookieQuickRefreshStillRunsOriginalSerialVerifyPath() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val coursePostSeen = CountDownLatch(1)
        val menuOverlappedWithCourse = AtomicBoolean(false)
        val optionsOverlappedWithCourse = AtomicBoolean(false)
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    Thread.sleep(120)
                    menuOverlappedWithCourse.set(coursePostSeen.await(450, TimeUnit.MILLISECONDS))
                    MockHttpResp(200, body = menuHtml)
                }
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    optionsOverlappedWithCourse.set(coursePostSeen.await(2, TimeUnit.SECONDS))
                    MockHttpResp(200, body = optionsHtml)
                }
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    coursePostSeen.countDown()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                }
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            val outcome = engine.quickRefreshCourses(
                fakeQuickRefreshContext(), SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期"
            )
            assertTrue("no-cookie quick refresh should use original path and succeed: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            assertFalse("without cookies the original serial verify must complete before course POST starts", menuOverlappedWithCourse.get())
            assertTrue("original options/course overlap must be preserved", optionsOverlappedWithCourse.get())
            assertEquals(1, menuHits.get())
            assertEquals(1, optionsHits.get())
            val profile = engine.lastPerfProfile
            assertNotNull(profile)
            assertTrue("original path should report actual verify duration: ${profile?.phasesMs}", (profile!!.phasesMs["verify"] ?: 0L) > 0L)
        }
    }

    @Test
    fun optimisticQuickRefreshOnCampusNetworkFailureStillProbesAndSwitchesToWebVpn() = runBlocking {
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val allowSuccess = AtomicBoolean(false)
        val probeCalls = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            if (!allowSuccess.get()) {
                MockHttpResp(500, body = "upstream down")
            } else {
                when (req.path) {
                    "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = menuHtml)
                    "/kbcx/xskbcx_cxXskbcxIndex.html" -> MockHttpResp(200, body = optionsHtml)
                    "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                    "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                        MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                    else -> MockHttpResp(404)
                }
            }
        }.use { server ->
            val store = InMemoryGdouCookieStore()
            store.saveResponseCookies("${server.baseUrl}/", listOf("JSESSIONID=JW-OPTIMISTIC; Path=/; HttpOnly"))
            val engine = GdouNativeSyncEngine(
                cookieStore = store,
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                quickRefreshProbeOverrideForTest = {
                    probeCalls.incrementAndGet()
                    allowSuccess.set(true)
                    NetworkProbeResult(
                        state = CampusNetworkState.OFF_CAMPUS_ONLY,
                        isOnWifi = false,
                        wfwLatencyMs = 12L,
                        authLatencyMs = 20L
                    )
                }
            )
            val outcome = engine.quickRefreshCourses(
                fakeQuickRefreshContext(), SyncChannel.ON_CAMPUS, "2026", "3", "2026-2027 第一学期"
            )
            assertTrue("network failure fallback should switch channel and succeed: $outcome", outcome is QuickRefreshNativeOutcome.Success)
            assertEquals("should switch to off-campus WebVPN channel", SyncChannel.WEBVPN, (outcome as QuickRefreshNativeOutcome.Success).channel)
            assertEquals("existing NetworkChannelProbe switch logic must run exactly once", 1, probeCalls.get())
        }
    }

    // ==================== v4.1：跨进程暖缓存（term options / 校历 / 空教室上下文） ====================

    @Test
    fun persistedTermOptionsHitOnNewEngineSkipsOptionsGetAndDoesNotFakeWarmVerify() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="12">2</option><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val menuHits = AtomicInteger(0)
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
                }
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            val engine1 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val first = engine1.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("first options fetch should succeed: $first", first is NativeCallResult.Success)
            assertEquals(1, optionsHits.get())
            assertEquals(0, menuHits.get())
            val snapshot = store.termOptions
            assertNotNull("live non-fallback options success must be persisted", snapshot)
            assertEquals("persist count should be 1", 1, store.savedTermOptionsCalls)
            assertTrue(
                "persisted timestamp should be recent",
                Math.abs(System.currentTimeMillis() - snapshot!!.savedAtMs) < 5_000L
            )
            assertFalse("persisted payload must not be fallback", snapshot.payload.isFallback)
            assertEquals((first as NativeCallResult.Success).data, snapshot.payload)

            // 模拟进程重启：新 engine 实例 + 同一持久存储（内存缓存为空）
            val engine2 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            assertFalse(
                "persisted options hit must not fabricate a live-verified session (lastVerifiedAt stays empty)",
                engine2.isSessionWarm(SyncChannel.ON_CAMPUS)
            )
            val second = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("persisted options should be returned on cold engine: $second", second is NativeCallResult.Success)
            assertEquals(snapshot.payload, (second as NativeCallResult.Success).data)
            assertEquals("persisted hit must skip the default options GET", 1, optionsHits.get())
            assertEquals("persisted hit must not trigger initMenu", 0, menuHits.get())
            assertEquals("persisted hit must not rewrite the snapshot timestamp", 1, store.savedTermOptionsCalls)
            assertFalse("persisted hit must not mark the session live-verified", engine2.isSessionWarm(SyncChannel.ON_CAMPUS))

            // 同一进程第二次调用：命中已回填的内存缓存（0 请求、0 重写）
            val third = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(third is NativeCallResult.Success)
            assertEquals(1, optionsHits.get())
            assertEquals(0, menuHits.get())
            assertEquals(1, store.savedTermOptionsCalls)
        }
    }

    @Test
    fun expiredOrFuturePersistedTermOptionsFallsBackToNetworkAndRefreshesSnapshot() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val stalePayload = TermOptionsPayload(
                yearOptions = listOf(TermOption("2025", "2025-2026")),
                semesterOptions = listOf(TermOption("12", "第二学期")),
                defaultYearIndex = 0,
                defaultSemesterIndex = 0,
                isFallback = false
            )
            val store = FakeWarmEndpointStore()
            val now = System.currentTimeMillis()
            // 超过 10 分钟 TTL → 必须回退网络，并覆盖旧快照
            store.termOptions = PersistedTermOptions(savedAtMs = now - 10 * 60_000L - 5_000L, payload = stalePayload)
            val engine1 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val first = engine1.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("expired persisted snapshot must fall back to network: $first", first is NativeCallResult.Success)
            val firstData = (first as NativeCallResult.Success).data
            assertEquals("expired persisted snapshot must not be served", "2026", firstData.yearOptions[firstData.defaultYearIndex].value)
            assertEquals("3", firstData.semesterOptions[firstData.defaultSemesterIndex].value)
            assertEquals(1, optionsHits.get())
            val refreshed = store.termOptions
            assertNotNull(refreshed)
            assertEquals("network success should replace the expired snapshot", firstData, refreshed!!.payload)
            assertTrue("refreshed timestamp should be recent", refreshed.savedAtMs >= now)

            // 时间戳在未来（时钟回拨/被篡改）也不能当成有效缓存
            store.termOptions = PersistedTermOptions(
                savedAtMs = System.currentTimeMillis() + 120_000L,
                payload = stalePayload
            )
            store.termOptionsOwner = SyncChannel.ON_CAMPUS
            val engine2 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val second = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(second is NativeCallResult.Success)
            val secondData = (second as NativeCallResult.Success).data
            assertEquals("future-dated persisted snapshot must be ignored", "2026", secondData.yearOptions[secondData.defaultYearIndex].value)
            assertEquals(2, optionsHits.get())
            assertEquals("2026", store.termOptions!!.payload.yearOptions[0].value)
        }
    }

    @Test
    fun invalidOrFallbackPersistedTermOptionsAreNeverUsedAndFallbackIsNeverPersisted() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2025">2025-2026</option><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="12">2</option><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val optionsHits = AtomicInteger(0)
        val menuHits = AtomicInteger(0)
        val fallbackOnly = AtomicBoolean(false)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = "<html><body><div id='cdNav'></div></body></html>")
                }
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    if (fallbackOnly.get()) {
                        MockHttpResp(200, body = "<html><body><div id='cdNav'></div><p>请选择学年学期</p></body></html>")
                    } else {
                        MockHttpResp(200, body = optionsHtml)
                    }
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            val now = System.currentTimeMillis()
            val fallbackPayload = TermOptionsPayload(
                yearOptions = listOf(TermOption("2026", "2026-2027")),
                semesterOptions = listOf(TermOption("3", "第一学期"), TermOption("12", "第二学期")),
                defaultYearIndex = 0,
                defaultSemesterIndex = 0,
                isFallback = true
            )
            // 1) 持久化的 fallback 启发式永不采用（也必须被 codec/引擎校验拒绝）
            store.termOptions = PersistedTermOptions(savedAtMs = now, payload = fallbackPayload)
            val engine1 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val first = engine1.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("fallback persisted snapshot must be ignored and network fetch succeed: $first", first is NativeCallResult.Success)
            assertFalse("fallback snapshot must not be served", (first as NativeCallResult.Success).data.isFallback)
            assertEquals(1, optionsHits.get())
            val refreshed = store.termOptions!!
            assertFalse(refreshed.payload.isFallback)
            assertEquals(listOf("2025", "2026"), refreshed.payload.yearOptions.map { it.value })
            assertEquals(1, store.savedTermOptionsCalls)

            // 2) 结构损坏（空年份列表 / 越界默认下标）：忽略并回退网络，网络成功后覆盖
            store.termOptions = PersistedTermOptions(
                savedAtMs = now,
                payload = refreshed.payload.copy(yearOptions = emptyList(), defaultYearIndex = 0)
            )
            store.termOptionsOwner = SyncChannel.ON_CAMPUS
            val engine2 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val second = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(second is NativeCallResult.Success)
            assertFalse((second as NativeCallResult.Success).data.isFallback)
            assertEquals("corrupt persisted structure must fall back to network", 2, optionsHits.get())
            assertFalse(store.termOptions!!.payload.yearOptions.isEmpty())
            assertEquals(2, store.savedTermOptionsCalls)

            // 3) 真正落到 fallback 启发式的路径（200 页面无 select、无任何错误）：绝不写持久缓存
            fallbackOnly.set(true)
            val engine3 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            // 先清掉 store 里上一段的有效快照，确保观察的是 fallback 路径是否落盘
            store.termOptions = null
            store.termOptionsOwner = null
            val savedBefore = store.savedTermOptionsCalls
            val menuBefore = menuHits.get()
            val fb1 = engine3.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue("fallback heuristic should still be a Success(isFallback=true): $fb1", fb1 is NativeCallResult.Success)
            assertTrue((fb1 as NativeCallResult.Success).data.isFallback)
            assertTrue("fallback heuristic must never be persisted", store.termOptions == null)
            assertEquals(savedBefore, store.savedTermOptionsCalls)
            assertEquals("one fallback attempt should discover menu once", menuBefore + 1, menuHits.get())
            val fb2 = engine3.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(fb2 is NativeCallResult.Success)
            assertTrue((fb2 as NativeCallResult.Success).data.isFallback)
            assertEquals("fallback result is not memory-cached either: second call still requests", 4, optionsHits.get())
            assertEquals(savedBefore, store.savedTermOptionsCalls)
            assertEquals("cached empty menu must be reused on second fallback", menuBefore + 1, menuHits.get())
        }
    }

    @Test
    fun forceRefreshBypassesPersistedTermOptionsAndRefreshesSnapshot() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            val engine1 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            assertTrue(engine1.fetchAcademicOptions(SyncChannel.ON_CAMPUS) is NativeCallResult.Success)
            assertEquals(1, optionsHits.get())
            val savedBefore = store.termOptions!!.savedAtMs

            val engine2 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val forced = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS, forceRefresh = true)
            assertTrue("forceRefresh must succeed even when a fresh persisted snapshot exists: $forced", forced is NativeCallResult.Success)
            assertEquals("forceRefresh must bypass the fresh persisted snapshot and hit network", 2, optionsHits.get())
            assertEquals("forced success should rewrite the persisted snapshot", 2, store.savedTermOptionsCalls)
            assertTrue(store.termOptions!!.savedAtMs >= savedBefore)

            // 强制刷新成功后，普通调用本实例的内存缓存（不额外请求）
            val cached = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(cached is NativeCallResult.Success)
            assertEquals(2, optionsHits.get())
        }
    }

    @Test
    fun invalidateSessionCacheAndClearAllCookiesDropPersistedTermOptions() = runBlocking {
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        val optionsHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXskbcxIndex.html" -> {
                    optionsHits.incrementAndGet()
                    MockHttpResp(200, body = optionsHtml)
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            assertTrue(engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS) is NativeCallResult.Success)
            assertNotNull(store.termOptions)

            engine.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            assertTrue(store.cleared)
            assertTrue("invalidateSessionCache must clear persisted term options", store.termOptions == null)
            assertFalse(engine.isSessionWarm(SyncChannel.ON_CAMPUS))
            val afterInvalidate = engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(afterInvalidate is NativeCallResult.Success)
            assertEquals("after invalidation options must come from network again", 2, optionsHits.get())
            assertNotNull("fresh network success should persist again", store.termOptions)

            engine.clearAllCookiesAndCache()
            assertTrue("clearAllCookiesAndCache must clear persisted term options", store.termOptions == null)
            val engine2 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val afterClearAll = engine2.fetchAcademicOptions(SyncChannel.ON_CAMPUS)
            assertTrue(afterClearAll is NativeCallResult.Success)
            assertEquals("cleared persistence must not be resurrected on a new engine", 3, optionsHits.get())
        }
    }

    @Test
    fun persistedSemesterInfoSkipsCalendarPostOnColdEngineAndRespectsTtlAndStructure() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val calendarHits = AtomicInteger(0)
        val courseHits = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    courseHits.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                }
                "/kbcx/xskbcxZccx_cxZcByXnxq.html" -> {
                    calendarHits.incrementAndGet()
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"},{"zs":"20","qsrq":"2027-01-11"}]""")
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            fun newEngine() = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val engine1 = newEngine()
            val c1 = engine1.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue("first course sync should succeed: $c1", c1 is NativeCallResult.Success)
            assertEquals("2026-08-31", (c1 as NativeCallResult.Success).data.startDate)
            assertEquals(20, c1.data.totalWeeks)
            assertEquals(1, calendarHits.get())
            val snap = store.semesterInfo
            assertNotNull("successful calendar parse must be persisted", snap)
            assertEquals("2026", snap!!.xnm)
            assertEquals("3", snap.xqm)
            assertEquals("2026-08-31", snap.startDate)
            assertEquals(20, snap.totalWeeks)
            assertEquals("semester info should be saved once", 1, store.savedSemesterInfoCalls)

            val engine2 = newEngine()
            val c2 = engine2.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(c2 is NativeCallResult.Success)
            assertEquals("2026-08-31", (c2 as NativeCallResult.Success).data.startDate)
            assertEquals(20, (c2 as NativeCallResult.Success).data.totalWeeks)
            assertEquals("cold engine must hit persisted calendar info (no calendar POST)", 1, calendarHits.get())
            assertEquals("course POST still runs (only calendar info is persisted)", 2, courseHits.get())
            assertEquals(1, store.savedSemesterInfoCalls)

            // 结构损坏（非法日期/总周数）→ 忽略并回退网络
            store.semesterInfo = store.semesterInfo!!.copy(startDate = "not-a-date", totalWeeks = 0)
            store.semesterInfoOwner = SyncChannel.ON_CAMPUS
            val engine3 = newEngine()
            val c3 = engine3.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(c3 is NativeCallResult.Success)
            assertEquals("invalid persisted semester info must fall back to network", 2, calendarHits.get())
            assertEquals("valid network result should overwrite invalid snapshot", "2026-08-31", store.semesterInfo!!.startDate)
            assertEquals(20, store.semesterInfo!!.totalWeeks)

            // TTL 过期（>30 分钟）→ 回退网络并刷新时间戳
            store.semesterInfo = store.semesterInfo!!.copy(savedAtMs = System.currentTimeMillis() - 30 * 60_000L - 5_000L)
            store.semesterInfoOwner = SyncChannel.ON_CAMPUS
            val engine4 = newEngine()
            val c4 = engine4.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(c4 is NativeCallResult.Success)
            assertEquals("expired persisted semester info must fall back to network", 3, calendarHits.get())
            assertTrue(store.semesterInfo!!.savedAtMs > System.currentTimeMillis() - 5_000L)

            // 学期不匹配（xnm/xqm 绑定）→ 不命中旧条目
            val engine5 = newEngine()
            val c5 = engine5.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2027", "12")
            assertTrue(c5 is NativeCallResult.Success)
            assertEquals("different xnm/xqm must not reuse persisted semester info", 4, calendarHits.get())
        }
    }

    @Test
    fun persistedEmptyRoomContextSkipsContextGetOnColdEngineAndRespectsBindingAndTtl() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val ctxGets = AtomicInteger(0)
        val blockPosts = AtomicInteger(0)
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "GET" -> {
                    ctxGets.incrementAndGet()
                    MockHttpResp(
                        200,
                        body = """
                            <html><body>
                            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                            <select id="xqm"><option value="3" selected>1</option></select>
                            <select id="xqh_id"><option value="1" selected>湖光校区</option><option value="2">海滨校区</option></select>
                            </body></html>
                        """.trimIndent()
                    )
                }
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "POST" -> {
                    blockPosts.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"items":[{"cdmc":"钟海楼0203","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                    )
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            fun newEngine() = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val engine1 = newEngine()
            val q1 = engine1.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "")
            assertTrue("first empty room query should succeed: $q1", q1 is NativeCallResult.Success)
            assertEquals(1, (q1 as NativeCallResult.Success).data.rooms.size)
            assertEquals(1, ctxGets.get())
            assertEquals("sections 1-4 should issue one block POST per pair (2)", 2, blockPosts.get())
            val snap = store.emptyRoomCtx
            assertNotNull("successful context with explicit term must be persisted", snap)
            assertEquals("湖光", snap!!.campusKeyword)
            assertEquals("", snap.fallbackYear)
            assertEquals("2026", snap.xnm)
            assertEquals("3", snap.xqm)
            assertEquals("1", snap.xqhId)
            assertEquals(1, store.savedEmptyRoomCtxCalls)

            // 新 engine：持久上下文命中 → 0 次上下文 GET；结果缓存是进程内的，所以 block POST 仍会重发
            val engine2 = newEngine()
            val q2 = engine2.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "")
            assertTrue(q2 is NativeCallResult.Success)
            assertEquals("cold engine must reuse persisted context (no context GET)", 1, ctxGets.get())
            assertEquals("block POSTs still run on a new engine", 4, blockPosts.get())
            assertEquals(1, store.savedEmptyRoomCtxCalls)
            // 同 engine 重复查询：结果缓存（xnm/xqm/xqhId key）直接命中，不再 GET/POST
            val q3 = engine2.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "")
            assertTrue(q3 is NativeCallResult.Success)
            assertEquals(1, ctxGets.get())
            assertEquals(4, blockPosts.get())

            // fallback 上下文绑定不匹配：同校区但 fallback 学年/学期不同 → 必须重新 GET
            val engine3 = newEngine()
            val q4 = engine3.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "", "2025", "12")
            assertTrue(q4 is NativeCallResult.Success)
            assertEquals("fallback-year/semester mismatch must force a fresh context GET", 2, ctxGets.get())
            assertEquals("2025", store.emptyRoomCtx!!.fallbackYear)
            assertEquals("12", store.emptyRoomCtx!!.fallbackSemester)

            // TTL 过期（>10 分钟）→ 回退 GET 并刷新时间戳
            store.emptyRoomCtx = store.emptyRoomCtx!!.copy(savedAtMs = System.currentTimeMillis() - 10 * 60_000L - 5_000L)
            store.emptyRoomCtxOwner = SyncChannel.ON_CAMPUS
            val engine4 = newEngine()
            val q5 = engine4.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "", "2025", "12")
            assertTrue(q5 is NativeCallResult.Success)
            assertEquals("expired persisted context must fall back to context GET", 3, ctxGets.get())
            assertTrue(store.emptyRoomCtx!!.savedAtMs > System.currentTimeMillis() - 5_000L)

            // channel 绑定：ON_CAMPUS 保存的上下文不得被 WEBVPN 复用
            store.emptyRoomCtxOwner = SyncChannel.ON_CAMPUS
            val engine5 = newEngine()
            val q6 = engine5.queryEmptyClassrooms(SyncChannel.WEBVPN, "湖光", 13, 2, 1, 4, "", "2025", "12")
            assertTrue(q6 is NativeCallResult.Success)
            assertEquals("cross-channel persisted context must not be reused", 4, ctxGets.get())
        }
    }

    @Test
    fun courseSyncClearsPersistedEmptyRoomContextButKeepsOptionsAndSemesterCaches() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val ctxGets = AtomicInteger(0)
        val blockPosts = AtomicInteger(0)
        val optionsHtml = """
            <html><body>
            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
            <select id="xqm"><option value="3" selected>1</option></select>
            </body></html>
        """.trimIndent()
        LocalMiniHttpServer { req ->
            when {
                req.path == "/kbcx/xskbcx_cxXskbcxIndex.html" -> MockHttpResp(200, body = optionsHtml)
                req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                    200,
                    headers = jsonHeaders,
                    body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                )
                req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "GET" -> {
                    ctxGets.incrementAndGet()
                    MockHttpResp(
                        200,
                        body = """
                            <html><body>
                            <select id="xnm"><option value="2026" selected>2026-2027</option></select>
                            <select id="xqm"><option value="3" selected>1</option></select>
                            <select id="xqh_id"><option value="1" selected>湖光校区</option></select>
                            </body></html>
                        """.trimIndent()
                    )
                }
                req.path == "/cdjy/cdjy_cxKxcdlb.html" && req.method == "POST" -> {
                    blockPosts.incrementAndGet()
                    MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"items":[{"cdmc":"钟海楼0203","jxlmc":"钟海楼","cdlbmc":"多媒体教室","zws":"120","xqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                    )
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val store = FakeWarmEndpointStore()
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            assertTrue(engine.fetchAcademicOptions(SyncChannel.ON_CAMPUS) is NativeCallResult.Success)
            assertNotNull(store.termOptions)
            val firstCourse = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(firstCourse is NativeCallResult.Success)
            assertNotNull("successful course sync should persist calendar info", store.semesterInfo)
            val q1 = engine.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "")
            assertTrue(q1 is NativeCallResult.Success)
            assertNotNull("query should persist empty-room context", store.emptyRoomCtx)
            assertEquals(1, ctxGets.get())

            // 课表同步成功只清空教室上下文（可能换学期），不得误清 options / 校历暖缓存
            val clearedBefore = store.clearedEmptyRoomCtxCalls
            val secondCourse = engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
            assertTrue(secondCourse is NativeCallResult.Success)
            assertEquals("course sync should clear persisted empty-room context", clearedBefore + 1, store.clearedEmptyRoomCtxCalls)
            assertTrue("course sync must clear persisted empty-room context", store.emptyRoomCtx == null)
            assertNotNull("course sync must keep persisted options", store.termOptions)
            assertNotNull("course sync must keep persisted semester info", store.semesterInfo)

            // 新 engine 必须重新 GET 上下文（旧上下文已被课表同步清掉）
            val engine2 = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true,
                warmEndpointStore = store
            )
            val q2 = engine2.queryEmptyClassrooms(SyncChannel.ON_CAMPUS, "湖光", 13, 2, 1, 4, "")
            assertTrue(q2 is NativeCallResult.Success)
            assertEquals("cleared persisted ctx must force a fresh context GET", 2, ctxGets.get())
            assertNotNull(store.emptyRoomCtx)

            // 退出登录/清缓存：全部持久暖缓存一起失效
            engine2.invalidateSessionCache(SyncChannel.ON_CAMPUS)
            assertTrue(store.cleared)
            assertTrue(store.termOptions == null)
            assertTrue(store.semesterInfo == null)
            assertTrue(store.emptyRoomCtx == null)
        }
    }

    // ------------------------------------------------------------ O1 等级考权威空结果

    private val authorityGradeBody =
        """{"items":[{"xnmmc":"2025-2026","xqmmc":"1","kcmc":"高等数学A","cj":"92","jd":"4.2","xf":"5.0","ksxz":"正常考试"}],"totalPage":1,"totalResult":1}"""

    private fun authorityLevelExamBody(mode: String): MockHttpResp {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        return when (mode) {
            "http500" -> MockHttpResp(500, body = "level exam endpoint down")
            "emptyObject" -> MockHttpResp(200, headers = jsonHeaders, body = "{}")
            "bareArray" -> MockHttpResp(200, headers = jsonHeaders, body = "[]")
            "explicitZero" -> MockHttpResp(200, headers = jsonHeaders, body = """{"items":[],"totalPage":1,"totalResult":0}""")
            "nonEmpty" -> MockHttpResp(
                200,
                headers = jsonHeaders,
                body = """{"items":[{"djksmc":"大学英语四级","cj":"542","ksrq":"2026-06"}],"totalPage":1,"totalResult":1}"""
            )
            else -> MockHttpResp(404)
        }
    }

    private fun newAuthorityEngine(server: LocalMiniHttpServer) = GdouNativeSyncEngine(
        cookieStore = InMemoryGdouCookieStore(),
        customBaseUrlOverride = server.baseUrl,
        allowLoopbackForTest = true
    )

    @Test
    fun bothDefaultLevelExamEndpointsExplicitZeroIsAuthoritativeEmpty() = runBlocking {
        val levelHits = AtomicInteger(0)
        val menuHits = AtomicInteger(0)
        val jsonHeaders = listOf("Content-Type" to "application/json")
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.query.contains("doType=query") && req.query.contains("gnmkdm=N305005") ->
                    MockHttpResp(200, headers = jsonHeaders, body = authorityGradeBody)
                req.path == "/cjcx/djkscx_cxXsDjksxxIndex.html" && req.query.contains("doType=query") -> {
                    levelHits.incrementAndGet()
                    MockHttpResp(200, headers = jsonHeaders, body = """{"items":[],"totalPage":1,"totalResult":0}""")
                }
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = newAuthorityEngine(server)
            val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("grades should succeed: $res", res is NativeCallResult.Success)
            val data = (res as NativeCallResult.Success).data
            assertEquals(1, data.grades.size)
            assertTrue("both defaults with explicit zero total → authoritative empty level exams", data.levelExams.isEmpty())
            assertTrue("levelExamsAuthoritative must be true for explicit zero result", data.levelExamsAuthoritative)
            assertEquals("each default level-exam endpoint probed exactly once", 2, levelHits.get())
            assertEquals("authoritative zero must not run legacy menu discovery", 0, menuHits.get())

            // 单成绩模式：权威空结果不得追加「未获取」注意项，等级考条数不出现
            val gradesMode = engine.syncModules(SyncChannel.ON_CAMPUS, "grades", "2026", "3", "2026-2027 第一学期")
            assertTrue("grades mode should succeed: ${gradesMode.gradesResult}", gradesMode.gradesResult is NativeCallResult.Success)
            val gData = (gradesMode.gradesResult as NativeCallResult.Success).data
            assertTrue(gData.levelExamsAuthoritative)
            assertTrue(gData.levelExams.isEmpty())
            assertTrue("summary should report grades: ${gradesMode.summaryText}", gradesMode.summaryText.contains("成绩 1 门"))
            assertFalse("authoritative empty must not add 未获取 hint: ${gradesMode.summaryText}", gradesMode.summaryText.contains("未获取"))
            assertEquals("second sync also probes each default once", 4, levelHits.get())
        }
    }

    @Test
    fun nonEmptyLevelExamsAreAuthoritativeAndRetainedWithoutHint() = runBlocking {
        val levelHits = AtomicInteger(0)
        val menuHits = AtomicInteger(0)
        val jsonHeaders = listOf("Content-Type" to "application/json")
        LocalMiniHttpServer { req ->
            when {
                req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.query.contains("doType=query") && req.query.contains("gnmkdm=N305005") ->
                    MockHttpResp(200, headers = jsonHeaders, body = authorityGradeBody)
                req.path == "/cjcx/djkscx_cxXsDjksxxIndex.html" && req.query.contains("doType=query") -> {
                    levelHits.incrementAndGet()
                    authorityLevelExamBody("nonEmpty")
                }
                req.path == "/xtgl/index_initMenu.html" -> {
                    menuHits.incrementAndGet()
                    MockHttpResp(200, body = "<div id='cdNav'></div>")
                }
                else -> MockHttpResp(404)
            }
        }.use { server ->
            val engine = newAuthorityEngine(server)
            val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
            assertTrue("grades should succeed: $res", res is NativeCallResult.Success)
            val data = (res as NativeCallResult.Success).data
            assertEquals(1, data.grades.size)
            assertEquals(1, data.levelExams.size)
            assertEquals("大学英语四级", data.levelExams[0].examName)
            assertTrue("non-empty level exams are a complete result → authoritative", data.levelExamsAuthoritative)
            assertEquals("non-empty primary default should short-circuit the second default", 1, levelHits.get())
            assertEquals("non-empty result must not run legacy menu discovery", 0, menuHits.get())

            val gradesMode = engine.syncModules(SyncChannel.ON_CAMPUS, "grades", "2026", "3", "2026-2027 第一学期")
            assertTrue("summary should report level exam count: ${gradesMode.summaryText}", gradesMode.summaryText.contains("等级考 1 项"))
            assertFalse("non-empty level exams must not add 未获取 hint: ${gradesMode.summaryText}", gradesMode.summaryText.contains("未获取"))
        }
    }

    @Test
    fun failedOrEmptyShellLevelExamDefaultsFallBackToLegacyAndStayNonAuthoritative() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val menuHtml =
            """<html><title>教学管理信息服务平台</title><body><div id="cdNav"></div><a onclick="clickMenu('N359999','/cjcx/djkscx_cxAltDjks.html','等级考备选')">等级考备选</a></body></html>"""
        listOf("http500", "emptyObject", "bareArray").forEach { mode ->
            val menuHits = AtomicInteger(0)
            val defaultLevelHits = AtomicInteger(0)
            val legacyProbeHits = AtomicInteger(0)
            LocalMiniHttpServer { req ->
                when {
                    req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.query.contains("doType=query") && req.query.contains("gnmkdm=N305005") ->
                        MockHttpResp(200, headers = jsonHeaders, body = authorityGradeBody)
                    req.path == "/cjcx/djkscx_cxXsDjksxxIndex.html" && req.query.contains("doType=query") -> {
                        defaultLevelHits.incrementAndGet()
                        authorityLevelExamBody(mode)
                    }
                    req.path == "/cjcx/djkscx_cxAltDjks.html" && req.query.contains("doType=query") -> {
                        legacyProbeHits.incrementAndGet()
                        MockHttpResp(404, body = "not found")
                    }
                    req.path == "/xtgl/index_initMenu.html" -> {
                        menuHits.incrementAndGet()
                        MockHttpResp(200, body = menuHtml)
                    }
                    else -> MockHttpResp(404)
                }
            }.use { server ->
                val engine = newAuthorityEngine(server)
                val res = engine.syncGradesAndLevelExams(SyncChannel.ON_CAMPUS)
                assertTrue("[$mode] grades should still succeed: $res", res is NativeCallResult.Success)
                val data = (res as NativeCallResult.Success).data
                assertEquals("[$mode] grades mapped", 1, data.grades.size)
                assertTrue("[$mode] level exams should be empty", data.levelExams.isEmpty())
                assertFalse("[$mode] failed/empty-shell result must not be authoritative", data.levelExamsAuthoritative)
                assertEquals(
                    "[$mode] both default endpoints must each be queried once (legacy reuses prefetched outcomes)",
                    2,
                    defaultLevelHits.get()
                )
                assertEquals("[$mode] legacy fallback must run menu discovery", 1, menuHits.get())
                assertEquals("[$mode] legacy must probe the discovered alternative endpoint", 1, legacyProbeHits.get())

                val gradesMode = engine.syncModules(SyncChannel.ON_CAMPUS, "grades", "2026", "3", "2026-2027 第一学期")
                assertTrue("[$mode] grades mode should succeed: ${gradesMode.gradesResult}", gradesMode.gradesResult is NativeCallResult.Success)
                val gData = (gradesMode.gradesResult as NativeCallResult.Success).data
                assertFalse("[$mode] grades mode flag must stay false", gData.levelExamsAuthoritative)
                assertTrue("[$mode] grades mode summary must report grades: ${gradesMode.summaryText}", gradesMode.summaryText.contains("成绩 1 门"))
                assertTrue(
                    "[$mode] grades mode summary must warn unconfirmed level exams: ${gradesMode.summaryText}",
                    gradesMode.summaryText.contains("等级考未获取（旧记录保留）")
                )
                val bullets = gradesMode.summaryText.removePrefix("同步完成：").split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
                assertTrue(
                    "[$mode] hint must be its own attention bullet (contains 未获取): $bullets",
                    bullets.any { it.contains("未获取") && it.contains("等级考") && !it.contains("✓") }
                )
            }
        }
    }

    @Test
    fun allSyncSummaryWarnsOnlyWhenLevelExamsUnconfirmedAndEmpty() = runBlocking {
        val jsonHeaders = listOf("Content-Type" to "application/json")
        val menuHtml = "<html><title>教学管理信息服务平台</title><body><div id='cdNav'></div></body></html>"
        data class Case(val mode: String, val expectAuthoritative: Boolean, val expectEmpty: Boolean, val expectHint: Boolean)
        listOf(
            Case("http500", expectAuthoritative = false, expectEmpty = true, expectHint = true),
            Case("emptyObject", expectAuthoritative = false, expectEmpty = true, expectHint = true),
            Case("bareArray", expectAuthoritative = false, expectEmpty = true, expectHint = true),
            Case("explicitZero", expectAuthoritative = true, expectEmpty = true, expectHint = false),
            Case("nonEmpty", expectAuthoritative = true, expectEmpty = false, expectHint = false)
        ).forEach { case ->
            LocalMiniHttpServer { req ->
                when {
                    req.path == "/kbcx/xskbcx_cxXsgrkb.html" -> MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"kbList":[{"kcmc":"工程数学","xm":"边莉","cdmc":"钟海楼0203","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"湖光校区"}],"sjkList":[]}"""
                    )
                    req.path == "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                        MockHttpResp(200, headers = jsonHeaders, body = """[{"zs":"1","qsrq":"2026-08-31"}]""")
                    req.path == "/cjcx/cjcx_cxDcListByXs.html" && req.query.contains("doType=query") && req.query.contains("gnmkdm=N305005") ->
                        MockHttpResp(200, headers = jsonHeaders, body = authorityGradeBody)
                    req.path == "/cjcx/djkscx_cxXsDjksxxIndex.html" && req.query.contains("doType=query") ->
                        authorityLevelExamBody(case.mode)
                    req.path == "/kwgl/kscx_cxXsksxxIndex.html" && req.query.contains("doType=query") -> MockHttpResp(
                        200,
                        headers = jsonHeaders,
                        body = """{"items":[{"kcmc":"大学物理","kssj":"2026-12-29(19:10-21:10)","cdmc":"实验楼306","zwh":"12","cdxqmc":"湖光校区"}],"totalPage":1,"totalResult":1}"""
                    )
                    req.path == "/xtgl/index_initMenu.html" -> MockHttpResp(200, body = menuHtml)
                    req.path.endsWith("_cxDgXscj.html") || (req.path == "/kwgl/kscx_cxXsksxxIndex.html" && !req.query.contains("doType=query")) ->
                        MockHttpResp(200, body = "<div id='cdNav'></div>")
                    else -> MockHttpResp(404)
                }
            }.use { server ->
                val engine = newAuthorityEngine(server)
                val out = engine.syncModules(SyncChannel.ON_CAMPUS, "all", "2026", "3", "2026-2027 第一学期")
                assertTrue("[${case.mode}] courses success: ${out.coursesResult}", out.coursesResult is NativeCallResult.Success)
                assertTrue("[${case.mode}] grades success: ${out.gradesResult}", out.gradesResult is NativeCallResult.Success)
                assertTrue("[${case.mode}] exams success: ${out.examsResult}", out.examsResult is NativeCallResult.Success)
                val g = (out.gradesResult as NativeCallResult.Success).data
                assertEquals("[${case.mode}] authoritative flag", case.expectAuthoritative, g.levelExamsAuthoritative)
                assertEquals("[${case.mode}] level exams emptiness", case.expectEmpty, g.levelExams.isEmpty())
                assertTrue(
                    "[${case.mode}] full sync summary should keep all modules: ${out.summaryText}",
                    out.summaryText.contains("课表 1 条") && out.summaryText.contains("成绩 1 门") && out.summaryText.contains("考试 1 场")
                )
                if (case.expectHint) {
                    assertTrue(
                        "[${case.mode}] full sync summary must append unconfirmed hint: ${out.summaryText}",
                        out.summaryText.contains("等级考未获取（旧记录保留）")
                    )
                    val bullets = out.summaryText.removePrefix("同步完成：").split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
                    assertTrue(
                        "[${case.mode}] hint must be its own attention bullet: $bullets",
                        bullets.any { it.contains("未获取") && it.contains("等级考") && !it.contains("✓") }
                    )
                } else {
                    assertFalse(
                        "[${case.mode}] authoritative/non-empty level exams must not add 未获取 hint: ${out.summaryText}",
                        out.summaryText.contains("未获取")
                    )
                }
            }
        }
    }
}
