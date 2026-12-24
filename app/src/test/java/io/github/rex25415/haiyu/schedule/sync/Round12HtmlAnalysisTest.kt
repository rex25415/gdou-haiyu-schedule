package io.github.rex25415.haiyu.schedule.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 第 12 轮后端优化 R2：非 JSON 页面证据单次提取。
 *
 * 差分 oracle 独立复刻基线 6bd1849 的 helper 链（相同正则与判定顺序），只复用未改动的
 * extractHtmlParts/hasJwModuleDom/hasAuthFormDom 原语，因此能真实暴露新分析器的优先级回归。
 */
class Round12HtmlAnalysisTest {

    // ---------------- 单次解析：差分与提取次数 ----------------

    @Test
    fun singlePassAnalysisMatchesLegacyHelperOracleOnAllFixtures() {
        for ((name, raw) in FIXTURES) {
            for (fallback in listOf("", "   ", "自定义回退")) {
                val page = GdouSyncHtmlParser.analyzeHtmlPage(raw, fallback)
                val legacy = LegacyOracle.facts(raw, fallback)
                assertEquals("[$name] strongExpired", legacy.strong, page.strongExpired)
                assertEquals("[$name] evalIntercept", legacy.eval, page.evalIntercept)
                assertEquals("[$name] authExpired", legacy.auth, page.authExpired)
                assertEquals("[$name] permissionHint", legacy.permission, page.permissionHint)
                assertEquals("[$name] hint", legacy.hint, page.hint)
                assertEquals("[$name] hasJw", GdouSyncHtmlParser.hasJwModuleDom(raw), page.hasJw)
                assertEquals("[$name] hasAuthForm", GdouSyncHtmlParser.hasAuthFormDom(raw), page.hasAuthForm)
                assertEquals(
                    "[$name] isStrongAuthExpiredHtml",
                    legacy.strong,
                    GdouSyncHtmlParser.isStrongAuthExpiredHtml(raw)
                )
                assertEquals(
                    "[$name] isEvalInterceptHtml",
                    legacy.eval,
                    GdouSyncHtmlParser.isEvalInterceptHtml(raw)
                )
                assertEquals(
                    "[$name] isAuthExpiredHtml",
                    legacy.auth,
                    GdouSyncHtmlParser.isAuthExpiredHtml(raw)
                )
                assertEquals(
                    "[$name] classifyNonJsonHtml",
                    legacy.hint,
                    GdouSyncHtmlParser.classifyNonJsonHtml(raw, fallback)
                )
            }
        }
    }

    @Test
    fun singlePassAnalysisMatchesLegacyOracleOnLargeSyntheticPages() {
        for ((name, raw) in LARGE_FIXTURES) {
            assertTrue("$name fixture must be >100KB, was ${raw.length}", raw.length > 100_000)
            val page = GdouSyncHtmlParser.analyzeHtmlPage(raw, "fallback")
            val legacy = LegacyOracle.facts(raw, "fallback")
            assertEquals("$name strong", legacy.strong, page.strongExpired)
            assertEquals("$name eval", legacy.eval, page.evalIntercept)
            assertEquals("$name auth", legacy.auth, page.authExpired)
            assertEquals("$name permission", legacy.permission, page.permissionHint)
            assertEquals("$name hint", legacy.hint, page.hint)
            if (name == "large-plain") {
                assertEquals("$name falls back to caller message", "fallback", page.hint)
            } else {
                assertTrue(
                    "$name fixture should exercise a non-fallback verdict, got hint=${page.hint} " +
                        "strong=${page.strongExpired} eval=${page.evalIntercept} auth=${page.authExpired} " +
                        "permission=${page.permissionHint} hasJw=${page.hasJw}",
                    page.hint != "fallback"
                )
            }
        }
    }

    @Test
    fun analyzeHtmlPageExtractsExactlyOncePerInput() {
        for ((name, raw) in FIXTURES + LARGE_FIXTURES) {
            val (page, extractions) = countExtractions { GdouSyncHtmlParser.analyzeHtmlPage(raw, "fallback") }
            assertEquals("[$name] analyzeHtmlPage must extract the page once", 1, extractions)
            assertEquals("[$name] raw hasJw", GdouSyncHtmlParser.hasJwModuleDom(raw), page.hasJw)
        }
    }

    @Test
    fun baselineHelperChainTakesEightExtractionsWhileSinglePassTakesOne() {
        val raw = largePage("<p>无操作权限</p>")
        // 基线 200 非 JSON 路径（非评教页，classify 不会提前返回）：
        // isEvalInterceptHtml(2) + isAuthExpiredHtml(2) + classifyNonJsonHtml(4)。
        val (_, legacyExtractions) = countExtractions {
            LegacyOracle.evalOf(raw)
            LegacyOracle.authOf(raw)
            LegacyOracle.classifyOf(raw, "fallback")
        }
        assertEquals("legacy helper chain baseline extraction count", 8, legacyExtractions)
        val (_, singleExtractions) = countExtractions { GdouSyncHtmlParser.analyzeHtmlPage(raw, "fallback") }
        assertEquals("single-pass analyzer extraction count", 1, singleExtractions)
    }

    @Test
    fun legacyPublicHelpersDelegateAndExtractAtMostOnce() {
        val raw = largePage("<p>你有课程未通过，请确认后方可进行后续操作</p>")
        assertEquals(1, countExtractions { GdouSyncHtmlParser.isStrongAuthExpiredHtml(raw) }.second)
        assertEquals(1, countExtractions { GdouSyncHtmlParser.isEvalInterceptHtml(raw) }.second)
        assertEquals(1, countExtractions { GdouSyncHtmlParser.isAuthExpiredHtml(raw) }.second)
        assertEquals(1, countExtractions { GdouSyncHtmlParser.classifyNonJsonHtml(raw, "fallback") }.second)
    }

    @Test
    fun priorityAndSuppressionSemanticsArePreserved() {
        val strongWinsOverEval = GdouSyncHtmlParser.analyzeHtmlPage(
            """<html><head><title>统一身份认证平台</title></head><body><p>你有课程未通过，请确认后方可进行后续操作</p></body></html>""",
            "fallback"
        )
        assertTrue(strongWinsOverEval.strongExpired)
        assertTrue(strongWinsOverEval.authExpired)
        assertFalse("strong auth must suppress eval intercept", strongWinsOverEval.evalIntercept)
        assertEquals("登录状态已过期，请重新登录", strongWinsOverEval.hint)

        val evalWinsOverWeakAuth = GdouSyncHtmlParser.analyzeHtmlPage(
            """<html><head><title>提示</title></head><body><p>用户登录确认后方可查询教学评价</p></body></html>""",
            "fallback"
        )
        assertFalse(evalWinsOverWeakAuth.strongExpired)
        assertTrue(evalWinsOverWeakAuth.evalIntercept)
        assertTrue(evalWinsOverWeakAuth.authExpired)
        assertEquals("需先在正方教务页确认通知或完成教学评价后再同步", evalWinsOverWeakAuth.hint)

        val jwSuppressesStrongAndWeakButNotEval = GdouSyncHtmlParser.analyzeHtmlPage(
            """<html><head><title>统一身份认证</title></head><body><div id="cdNav"></div><p>用户登录 请先登录 教学评价未通过</p></body></html>""",
            "fallback"
        )
        assertTrue(jwSuppressesStrongAndWeakButNotEval.hasJw)
        assertFalse(jwSuppressesStrongAndWeakButNotEval.strongExpired)
        assertFalse(jwSuppressesStrongAndWeakButNotEval.authExpired)
        assertTrue(jwSuppressesStrongAndWeakButNotEval.evalIntercept)
        assertEquals("需先在正方教务页确认通知或完成教学评价后再同步", jwSuppressesStrongAndWeakButNotEval.hint)

        val weakIsNotStrong = GdouSyncHtmlParser.analyzeHtmlPage(
            """<html><head><title>提示</title></head><body><p>用户登录</p></body></html>""",
            "fallback"
        )
        assertFalse(weakIsNotStrong.strongExpired)
        assertTrue(weakIsNotStrong.authExpired)
        assertEquals("登录状态已过期，请重新登录", weakIsNotStrong.hint)

        val blankFallback = GdouSyncHtmlParser.analyzeHtmlPage("   ", "")
        assertFalse(blankFallback.strongExpired)
        assertFalse(blankFallback.evalIntercept)
        assertFalse(blankFallback.authExpired)
        assertEquals("教务返回了非数据页，请稍后重试", blankFallback.hint)
    }

    // ---------------- 传输层：非 JSON 分支单次提取 + JSON 快路径零提取 ----------------

    @Test
    fun transportNonJsonPagesExtractOnceAndPreserveClassification() = runBlocking {
        val statusRef = AtomicReference(200)
        val bodyRef = AtomicReference("")
        TestHttpServer { _ -> TestResp(statusRef.get(), bodyRef.get()) }.use { server ->
            val transport = newTestTransport(server)
            suspend fun fetch(status: Int, body: String, fallback: String = "fallback"): Pair<PaginatedOutcome, Int> {
                statusRef.set(status)
                bodyRef.set(body)
                return countSuspendExtractions {
                    transport.fetchPaginatedJwItems(
                        channel = SyncChannel.ON_CAMPUS,
                        ep = "/cjcx/paging.html",
                        buildFormForPage = { "page=$it" },
                        maxPages = 5,
                        fallbackHint = fallback
                    )
                }
            }
            val evalHtml = """<html><head><title>提示</title></head><body><p>你有课程未通过，请确认后方可进行后续操作</p></body></html>"""
            val strongForm = """<html><head><title>提示</title></head><body><form id="loginFromId"></form></body></html>"""
            val weakHtml = """<html><head><title>提示</title></head><body><p>用户登录</p></body></html>"""
            val permissionHtml = """<html><head><title>提示</title></head><body>您没有权限访问该资源</body></html>"""

            // 200 评教拦截页：基线 6 次提取（classify 在 eval 命中后短路）-> 1 次
            val (evalRes, evalCount) = fetch(200, evalHtml)
            assertFalse(evalRes.ok)
            assertTrue(evalRes.isEvalIntercept)
            assertFalse(evalRes.authExpired)
            assertEquals("需先在正方教务页确认通知或完成教学评价后再同步", evalRes.htmlHint)
            assertEquals("200 eval page extractions", 1, evalCount)

            // 200 强认证页：基线 8 次 -> 1 次
            val (strongRes, strongCount) = fetch(200, strongForm)
            assertFalse(strongRes.ok)
            assertFalse(strongRes.isEvalIntercept)
            assertTrue(strongRes.authExpired)
            assertEquals("登录状态已过期，请重新登录", strongRes.htmlHint)
            assertEquals("200 strong page extractions", 1, strongCount)

            // 200 弱认证页：基线 8 次 -> 1 次，且弱认证不得被误记为强认证
            val (weakRes, weakCount) = fetch(200, weakHtml)
            assertTrue(weakRes.authExpired)
            assertFalse(weakRes.isEvalIntercept)
            assertEquals("登录状态已过期，请重新登录", weakRes.htmlHint)
            assertEquals("200 weak page extractions", 1, weakCount)
            val weakAnalysis = GdouSyncHtmlParser.analyzeHtmlPage(weakHtml)
            assertFalse("weak auth page must not be classified as strong auth", weakAnalysis.strongExpired)
            assertTrue(weakAnalysis.authExpired)

            // 200 无权限普通页：基线 8 次 -> 1 次，不得误判过期
            val (permRes, permCount) = fetch(200, permissionHtml, "endpoint-fallback")
            assertFalse(permRes.ok)
            assertFalse(permRes.authExpired)
            assertFalse(permRes.isEvalIntercept)
            assertTrue(permRes.htmlHint.contains("暂未开放"))
            assertEquals("200 permission page extractions", 1, permCount)

            // 403 强认证正文：基线 2 次 -> 1 次，仍判过期
            val (forbiddenAuthRes, forbiddenAuthCount) = fetch(403, strongForm)
            assertFalse(forbiddenAuthRes.ok)
            assertTrue(forbiddenAuthRes.authExpired)
            assertFalse(forbiddenAuthRes.isEvalIntercept)
            assertEquals("登录状态已过期，请重新登录", forbiddenAuthRes.htmlHint)
            assertEquals("403 auth page extractions", 1, forbiddenAuthCount)

            // 403 无权限页：基线 10 次（isAuthExpiredHttpOutcome 2 + 分支 8）-> 1 次，仍为端点错误
            val (forbiddenPermRes, forbiddenPermCount) = fetch(403, permissionHtml, "endpoint-fallback")
            assertFalse(forbiddenPermRes.ok)
            assertFalse(forbiddenPermRes.authExpired)
            assertFalse(forbiddenPermRes.isEvalIntercept)
            assertTrue(forbiddenPermRes.htmlHint.contains("暂未开放"))
            assertEquals("403 permission page extractions", 1, forbiddenPermCount)

            // 403 评教页：基线 8 次 -> 1 次
            val (forbiddenEvalRes, forbiddenEvalCount) = fetch(403, evalHtml, "endpoint-fallback")
            assertFalse(forbiddenEvalRes.ok)
            assertFalse(forbiddenEvalRes.authExpired)
            assertTrue(forbiddenEvalRes.isEvalIntercept)
            assertEquals("需先在正方教务页确认通知或完成教学评价后再同步", forbiddenEvalRes.htmlHint)
            assertEquals("403 eval page extractions", 1, forbiddenEvalCount)

            // 401/901：由状态码直接判定，与基线一致不解析正文
            val (unauthRes, unauthCount) = fetch(401, strongForm)
            assertTrue(unauthRes.authExpired)
            assertEquals("登录状态已过期，请重新登录", unauthRes.htmlHint)
            assertEquals("401 status must not parse HTML", 0, unauthCount)
            val (status901Res, status901Count) = fetch(901, permissionHtml)
            assertTrue(status901Res.authExpired)
            assertEquals("登录状态已过期，请重新登录", status901Res.htmlHint)
            assertEquals("901 status must not parse HTML", 0, status901Count)

            // 通过 `{`/`[` 嗅探但 JSON 解析失败：分类 1 次（基线 classify 4 次）
            val (badJsonRes, badJsonCount) = fetch(200, "{broken", "broken-fallback")
            assertFalse(badJsonRes.ok)
            assertFalse(badJsonRes.authExpired)
            assertEquals("broken-fallback", badJsonRes.htmlHint)
            assertEquals("malformed JSON classification extractions", 1, badJsonCount)

            // 空正文：不触发提取，提示保持空串
            val (empty200Res, empty200Count) = fetch(200, "")
            assertFalse(empty200Res.ok)
            assertFalse(empty200Res.authExpired)
            assertEquals("", empty200Res.htmlHint)
            assertEquals("empty 200 body extractions", 0, empty200Count)
            val (empty403Res, empty403Count) = fetch(403, "")
            assertFalse(empty403Res.ok)
            assertFalse(empty403Res.authExpired)
            assertEquals("", empty403Res.htmlHint)
            assertEquals("empty 403 body extractions", 0, empty403Count)

            // JSON 成功快路径：零 HTML 提取
            val json = """{"items":[{"a":1}],"totalPage":1,"totalResult":1}"""
            val (jsonRes, jsonCount) = fetch(200, json)
            assertTrue("JSON success must remain ok: $jsonRes", jsonRes.ok)
            assertEquals(1, jsonRes.items.size)
            assertEquals("JSON success must not parse HTML", 0, jsonCount)
        }
    }

    @Test
    fun transportLaterPageNonJsonReusesSingleAnalysisAndJsonPaginationStaysZero() = runBlocking {
        val page2Status = AtomicReference(200)
        val page2Body = AtomicReference("")
        val page2Requests = AtomicInteger(0)
        TestHttpServer { req ->
            val page = Regex("page=(\\d+)").find(req.body)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            if (page == 1) {
                TestResp(
                    200,
                    """{"items":[{"a":1}],"totalPage":2,"totalResult":2}""",
                    listOf("Content-Type" to "application/json")
                )
            } else {
                page2Requests.incrementAndGet()
                TestResp(page2Status.get(), page2Body.get())
            }
        }.use { server ->
            val transport = newTestTransport(server)
            suspend fun fetch(status: Int, body: String, fallback: String = "fallback"): Pair<PaginatedOutcome, Int> {
                page2Status.set(status)
                page2Body.set(body)
                return countSuspendExtractions {
                    transport.fetchPaginatedJwItems(
                        channel = SyncChannel.ON_CAMPUS,
                        ep = "/cjcx/paging.html",
                        buildFormForPage = { "page=$it" },
                        maxPages = 5,
                        fallbackHint = fallback
                    )
                }
            }
            val evalHtml = """<html><head><title>提示</title></head><body><p>你有课程未通过，请确认后方可进行后续操作</p></body></html>"""
            val strongForm = """<html><head><title>提示</title></head><body><form id="loginFromId"></form></body></html>"""
            val permissionHtml = """<html><head><title>提示</title></head><body>您没有权限访问该资源</body></html>"""

            // 两页均为 JSON：全程零 HTML 提取
            val (jsonRes, jsonCount) = fetch(200, """{"items":[{"a":2}],"totalPage":2,"totalResult":2}""")
            assertTrue("all-JSON pagination must stay ok: $jsonRes", jsonRes.ok)
            assertEquals(2, jsonRes.items.size)
            assertEquals("all-JSON pagination must not parse HTML", 0, jsonCount)

            // 第 2 页评教页：仅该页提取 1 次（基线 6 次）
            val (evalRes, evalCount) = fetch(200, evalHtml)
            assertFalse(evalRes.ok)
            assertTrue(evalRes.isEvalIntercept)
            assertFalse(evalRes.authExpired)
            assertEquals("需先在正方教务页确认通知或完成教学评价后再同步", evalRes.htmlHint)
            assertEquals(2, evalRes.totalResult)
            assertEquals("later eval page extractions", 1, evalCount)

            // 第 2 页 200 无权限页：1 次（基线 8 次）
            val (permRes, permCount) = fetch(200, permissionHtml, "endpoint-fallback")
            assertFalse(permRes.ok)
            assertFalse(permRes.authExpired)
            assertFalse(permRes.isEvalIntercept)
            assertTrue(permRes.htmlHint.contains("暂未开放"))
            assertEquals("later permission page extractions", 1, permCount)

            // 第 2 页 403 强认证页：1 次（基线 2 次）
            val (forbiddenAuthRes, forbiddenAuthCount) = fetch(403, strongForm)
            assertFalse(forbiddenAuthRes.ok)
            assertTrue(forbiddenAuthRes.authExpired)
            assertFalse(forbiddenAuthRes.isEvalIntercept)
            assertEquals("登录状态已过期，请重新登录", forbiddenAuthRes.htmlHint)
            assertEquals("later 403 auth page extractions", 1, forbiddenAuthCount)

            // 第 2 页 403 无权限页：仍报分页 HTTP 失败（保持原提示优先级），提取 1 次（基线 10 次）
            val (forbiddenPermRes, forbiddenPermCount) = fetch(403, permissionHtml, "endpoint-fallback")
            assertFalse(forbiddenPermRes.ok)
            assertFalse(forbiddenPermRes.authExpired)
            assertEquals("分页数据获取失败（HTTP 403），本次未覆盖本地数据，请稍后重试", forbiddenPermRes.htmlHint)
            assertEquals("later 403 permission page extractions", 1, forbiddenPermCount)

            // 第 2 页空正文：零提取，保持“分页数据为空”
            val (emptyRes, emptyCount) = fetch(200, "")
            assertFalse(emptyRes.ok)
            assertEquals("分页数据为空", emptyRes.htmlHint)
            assertEquals("later empty page extractions", 0, emptyCount)

            // 第 2 页畸形 JSON：分类 1 次（基线 4 次）
            val (badRes, badCount) = fetch(200, "{broken", "broken-fallback")
            assertFalse(badRes.ok)
            assertEquals("broken-fallback", badRes.htmlHint)
            assertEquals("later malformed JSON extractions", 1, badCount)

            assertEquals("page 2 should have been fetched for every case", 7, page2Requests.get())
        }
    }

    // ---------------- 引擎：syncCoursesAndCalendar 非 JSON 分支单次提取 ----------------

    @Test
    fun engineCourseSyncNonJsonPathExtractsOnceAndJsonSuccessExtractsZero() = runBlocking {
        val kbStatus = AtomicReference(200)
        val kbBody = AtomicReference("")
        val kbRequests = AtomicInteger(0)
        TestHttpServer { req ->
            when (req.path) {
                "/kbcx/xskbcx_cxXsgrkb.html" -> {
                    kbRequests.incrementAndGet()
                    TestResp(kbStatus.get(), kbBody.get())
                }
                "/kbcx/xskbcxZccx_cxZcByXnxq.html" ->
                    TestResp(200, """[{"zs":"1","qsrq":"2026-08-31"}]""", listOf("Content-Type" to "application/json"))
                else -> TestResp(404, "")
            }
        }.use { server ->
            val engine = GdouNativeSyncEngine(
                cookieStore = InMemoryGdouCookieStore(),
                customBaseUrlOverride = server.baseUrl,
                allowLoopbackForTest = true
            )
            suspend fun sync(status: Int, body: String): Pair<NativeCallResult<SyncedCoursesNativeResult>, Int> {
                kbStatus.set(status)
                kbBody.set(body)
                return countSuspendExtractions {
                    engine.syncCoursesAndCalendar(SyncChannel.ON_CAMPUS, "2026", "3")
                }
            }
            val evalHtml = """<html><head><title>提示</title></head><body><p>你有课程未通过，请确认后方可进行后续操作</p></body></html>"""
            val strongForm = """<html><head><title>提示</title></head><body><form id="loginFromId"></form></body></html>"""
            val weakHtml = """<html><head><title>提示</title></head><body><p>用户登录</p></body></html>"""
            val permissionHtml = """<html><head><title>提示</title></head><body>您没有权限访问该资源</body></html>"""
            val plainHtml = """<html><head><title>提示</title></head><body><p>系统维护中</p></body></html>"""

            // JSON 成功快路径：零 HTML 提取且不触发重试
            val jsonBody = """{"kbList":[{"kcmc":"测试课程","xm":"测试教师","cdmc":"教学楼101","xqj":"1","jcs":"1-2","zcd":"1-16周","xqmc":"测试校区"}],"sjkList":[]}"""
            kbRequests.set(0)
            val (jsonRes, jsonCount) = sync(200, jsonBody)
            assertTrue("JSON course sync must succeed: $jsonRes", jsonRes is NativeCallResult.Success)
            assertEquals("JSON course sync must not parse HTML", 0, jsonCount)
            assertEquals("JSON course success should use a single kb request", 1, kbRequests.get())

            // 200 评教拦截页：1 次（基线 8 次）
            val (evalRes, evalCount) = sync(200, evalHtml)
            assertTrue("eval page must surface EvalIntercept: $evalRes", evalRes is NativeCallResult.EvalIntercept)
            assertEquals("需先在正方教务页确认通知或完成教学评价后再同步", (evalRes as NativeCallResult.EvalIntercept).message)
            assertEquals("engine 200 eval page extractions", 1, evalCount)

            // 200 无权限页：1 次（基线 8 次）
            val (permRes, permCount) = sync(200, permissionHtml)
            assertTrue("permission page must be Failure: $permRes", permRes is NativeCallResult.Failure)
            assertTrue((permRes as NativeCallResult.Failure).message.contains("暂未开放"))
            assertEquals("engine 200 permission page extractions", 1, permCount)

            // 200 弱认证页：1 次（基线 8 次），判过期
            val (weakRes, weakCount) = sync(200, weakHtml)
            assertTrue("weak auth page must be AuthExpired: $weakRes", weakRes is NativeCallResult.AuthExpired)
            assertEquals("登录状态已过期，请重新登录", (weakRes as NativeCallResult.AuthExpired).message)
            assertEquals("engine 200 weak auth page extractions", 1, weakCount)

            // 403 强认证正文：1 次（基线 2 次），沿用早期 AuthExpired 文案
            val (forbiddenAuthRes, forbiddenAuthCount) = sync(403, strongForm)
            assertTrue(
                "403 strong auth page must be AuthExpired: $forbiddenAuthRes",
                forbiddenAuthRes is NativeCallResult.AuthExpired
            )
            assertEquals("教务登录态已失效，请重新登录", (forbiddenAuthRes as NativeCallResult.AuthExpired).message)
            assertEquals("engine 403 strong auth page extractions", 1, forbiddenAuthCount)

            // 403 无权限页：1 次（基线 10 次），不得误判过期
            val (forbiddenPermRes, forbiddenPermCount) = sync(403, permissionHtml)
            assertTrue("403 permission page must be Failure: $forbiddenPermRes", forbiddenPermRes is NativeCallResult.Failure)
            assertTrue((forbiddenPermRes as NativeCallResult.Failure).message.contains("暂未开放"))
            assertEquals("engine 403 permission page extractions", 1, forbiddenPermCount)

            // 403 评教页：1 次（基线 8 次）
            val (forbiddenEvalRes, forbiddenEvalCount) = sync(403, evalHtml)
            assertTrue(
                "403 eval page must surface EvalIntercept: $forbiddenEvalRes",
                forbiddenEvalRes is NativeCallResult.EvalIntercept
            )
            assertEquals("engine 403 eval page extractions", 1, forbiddenEvalCount)

            // 200 普通非 JSON 页：1 次（基线 8 次），沿用调用方 fallback 文案
            val (plainRes, plainCount) = sync(200, plainHtml)
            assertTrue("plain non-JSON page must be Failure: $plainRes", plainRes is NativeCallResult.Failure)
            assertEquals(
                "教务当前未返回课表数据，请确认已完成登录或评教后重试",
                (plainRes as NativeCallResult.Failure).message
            )
            assertEquals("engine 200 plain page extractions", 1, plainCount)
        }
    }

    private suspend fun <T> countSuspendExtractions(block: suspend () -> T): Pair<T, Int> {
        val count = AtomicInteger(0)
        GdouSyncHtmlParser.htmlPartsObserver = { count.incrementAndGet() }
        return try {
            val result = block()
            result to count.get()
        } finally {
            GdouSyncHtmlParser.htmlPartsObserver = null
        }
    }

    private fun newTestTransport(server: TestHttpServer): SyncHttpTransport = SyncHttpTransport(
        cookieStore = InMemoryGdouCookieStore(),
        sessionGuard = SyncSessionGuard(),
        requestCounter = AtomicInteger(0),
        customBaseUrlOverride = server.baseUrl,
        allowLoopbackForTest = true
    )

    private data class TestReq(val method: String, val pathWithQuery: String, val body: String) {
        val path: String get() = pathWithQuery.substringBefore("?")
    }

    private data class TestResp(
        val status: Int = 200,
        val body: String = "",
        val headers: List<Pair<String, String>> = emptyList()
    )

    private class TestHttpServer(private val handler: (TestReq) -> TestResp) : AutoCloseable {
        private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val pool = Executors.newCachedThreadPool()
        val baseUrl: String = "http://127.0.0.1:${socket.localPort}"

        init {
            pool.execute {
                while (running.get()) {
                    val client = try { socket.accept() } catch (_: Exception) { break }
                    pool.execute {
                        client.use { s ->
                            s.soTimeout = 5000
                            val input = BufferedInputStream(s.getInputStream())
                            val headerBuf = StringBuilder()
                            var contentLen = 0
                            while (true) {
                                val line = readLine(input) ?: return@use
                                if (line.isEmpty()) break
                                headerBuf.append(line).append('\n')
                            }
                            val lines = headerBuf.toString().lines().filter { it.isNotEmpty() }
                            if (lines.isEmpty()) return@use
                            val first = lines[0].split(" ")
                            if (first.size < 2) return@use
                            for (i in 1 until lines.size) {
                                val idx = lines[i].indexOf(':')
                                if (idx > 0 && lines[i].substring(0, idx).trim().equals("content-length", true)) {
                                    contentLen = lines[i].substring(idx + 1).trim().toIntOrNull() ?: 0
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
                                TestReq(first[0].trim(), first[1].trim(), bodyBytes.toString(Charsets.UTF_8))
                            )
                            val payload = resp.body.toByteArray(Charsets.UTF_8)
                            val sb = StringBuilder()
                            sb.append("HTTP/1.1 ${resp.status} Status\r\n")
                            for ((k, v) in resp.headers) sb.append("$k: $v\r\n")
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

        private fun readLine(input: BufferedInputStream): String? {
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

    private inline fun <T> countExtractions(block: () -> T): Pair<T, Int> {
        val count = AtomicInteger(0)
        GdouSyncHtmlParser.htmlPartsObserver = { count.incrementAndGet() }
        return try {
            val result = block()
            result to count.get()
        } finally {
            GdouSyncHtmlParser.htmlPartsObserver = null
        }
    }

    private fun largePage(extraBody: String, includeJwDom: Boolean = true): String =
        largePageStatic(extraBody, includeJwDom)

    private companion object {
        val FIXTURES: List<Pair<String, String?>> = listOf(
            "strong-auth-form" to """<html><head><title>提示</title></head><body><form id="loginFromId"><input name="mm"></form></body></html>""",
            "strong-auth-title" to """<html><head><title>统一身份认证</title></head><body><p>账号</p></body></html>""",
            "strong-auth-body" to """<html><head><title>提示</title></head><body><p>会话已过期，请重新登录</p></body></html>""",
            "strong-short-raw" to """<html><body><script>location.href='/xtgl/login_slogin.html'</script></body></html>""",
            "strong-form-suppressed-by-jw-dom" to """<html><head><title>学生课表查询</title></head><body><div id="cdNav"></div><form id="loginFromId"></form></body></html>""",
            "weak-auth-body" to """<html><head><title>提示</title></head><body><p>用户登录</p></body></html>""",
            "weak-auth-raw" to """<html><head><title>提示</title></head><body><div>wengine-vpn/denied</div></body></html>""",
            "weak-auth-plain" to """<html><head><title>提示</title></head><body><p>统一认证</p></body></html>""",
            "permission" to """<html><head><title>提示</title></head><body>您没有权限访问该资源</body></html>""",
            "eval-intercept" to """<html><head><title>提示</title></head><body><p>你有课程未通过，请点击查看详情并确认后方可进行后续操作</p></body></html>""",
            "conflict-strong-plus-eval" to """<html><head><title>统一身份认证平台</title></head><body><p>你有课程未通过，请确认后方可进行后续操作</p></body></html>""",
            "conflict-eval-plus-weak" to """<html><head><title>提示</title></head><body><p>用户登录确认后方可查询教学评价</p></body></html>""",
            "conflict-permission-plus-eval" to """<html><body><p>教学评价未通过 无操作权限</p></body></html>""",
            "conflict-permission-plus-weak" to """<html><head><title>提示</title></head><body><p>用户登录 无操作权限</p></body></html>""",
            "jw-module-with-auth-and-eval-words" to """<html><head><title>统一身份认证</title></head><body><div id="cdNav"></div><p>用户登录 请先登录 教学评价未通过</p></body></html>""",
            "jw-module-valid" to """<html><head><title>学生课表查询</title></head><body><div id="xnm"></div><select id="xqm"></select></body></html>""",
            "stripped-script-style-comment" to """<html><head><title>提示</title><style>.x{content:'确认后方可进行'}</style><script>var t='教学评价未通过';</script></head><body><!-- 无操作权限 --><p>ok</p></body></html>""",
            "html-whitespace" to """<html><head><title>  提示  </title></head><body><p>维护中 &nbsp; </p></body></html>""",
            "plain-text" to "系统维护中，请稍后重试",
            "plain-permission" to "当前未开放",
            "empty" to "",
            "whitespace" to "   \n\t ",
            "null-body" to null
        )

        val LARGE_FIXTURES: List<Pair<String, String>> by lazy {
            listOf(
                "large-plain" to largePageStatic(""),
                "large-permission" to largePageStatic("<p>无操作权限</p>"),
                "large-weak-auth" to largePageStatic("<p>用户登录</p>", includeJwDom = false),
                "large-strong-auth" to largePageStatic("<p>会话已过期，请重新登录</p>", includeJwDom = false),
                "large-eval" to largePageStatic("<p>你有课程未通过，请确认后方可进行后续操作</p>")
            )
        }

        fun largePageStatic(extraBody: String, includeJwDom: Boolean = true): String = buildString {
            append("<html><head><title>教学管理信息服务平台</title><style>")
            repeat(400) { idx ->
                append(".c").append(idx).append("{color:#123456;background:url(data:image/png;base64,")
                append("A".repeat(48)).append(")}")
            }
            append("</style><script>")
            repeat(200) { idx ->
                append("var v").append(idx).append("='确认后方可进行教学评价 abcdefghijklmnopqrstuvwxyz0123456789';")
            }
            append("</script></head><body>")
            if (includeJwDom) append("<div id='cdNav'></div>")
            repeat(1400) { idx ->
                append("<p class='row").append(idx).append("'>维护提示行 ").append(idx).append(" 请稍后再试</p>")
            }
            append(extraBody).append("</body></html>")
        }
    }
}

/**
 * 基线 6bd1849 的旧 helper 链（GdouSyncHtmlParser.isStrongAuthExpiredHtml / isEvalInterceptHtml /
 * isAuthExpiredHtml / classifyNonJsonHtml）的逐字复刻，仅供差分测试作为 oracle。
 */
private object LegacyOracle {
    private val STRONG_AUTH_TITLE_RE = Regex(
        """统一身份认证|web\s*vpn|webvpn|用户登录|访问被拒绝|访问出错|多因子|cas\s*login|登录""",
        RegexOption.IGNORE_CASE
    )
    private val STRONG_AUTH_BODY_RE = Regex(
        """统一身份认证平台|请先登录|登录超时|会话超时|会话已过期|会话已失效|重新登录|该网站无法访问""",
        RegexOption.IGNORE_CASE
    )
    private val SHORT_AUTH_RAW_RE = Regex(
        """login_slogin|login_tickit|authserver/login|cas/login|请先登录|登录超时|会话超时|会话已过期|重新登录""",
        RegexOption.IGNORE_CASE
    )
    private val WEAK_AUTH_BODY_RE = Regex(
        """统一身份认证|用户登录|web\s*vpn|webvpn|统一认证""",
        RegexOption.IGNORE_CASE
    )
    private val WEAK_AUTH_RAW_RE = Regex(
        """cas_login|wengine-vpn/denied|wengine-vpn/failed""",
        RegexOption.IGNORE_CASE
    )
    private val EVAL_INTERCEPT_RE = Regex(
        """(?:完成|未通过|未完成|请先)[^<\n]{0,16}(?:教学评价|评教|问卷)|(?:教学评价|问卷调查|课程未通过)[^<\n]{0,20}(?:未通过|确认后方可|未完成)|确认后方可(?:进行|查询|进入|使用|操作)|你有课程未通过|未通过.*(?:评价|评教)|(?:评价|评教).*未通过"""
    )
    private val PERMISSION_HINT_RE = Regex("无操作权限|无权限|没有权限访问该资源|未开放|非查询时间")

    data class Facts(
        val strong: Boolean,
        val eval: Boolean,
        val auth: Boolean,
        val permission: Boolean,
        val hint: String
    )

    private fun strong(rawText: String?): Boolean {
        val p = GdouSyncHtmlParser.extractHtmlParts(rawText)
        val hasJw = GdouSyncHtmlParser.hasJwModuleDom(p.raw)
        if (GdouSyncHtmlParser.hasAuthFormDom(p.raw) && !hasJw) return true
        if (STRONG_AUTH_TITLE_RE.containsMatchIn(p.title) && !hasJw) return true
        if (STRONG_AUTH_BODY_RE.containsMatchIn(p.visibleText) && !hasJw) return true
        if (!hasJw && p.visibleText.length < 80 && SHORT_AUTH_RAW_RE.containsMatchIn(p.raw)) return true
        return false
    }

    private fun eval(rawText: String?): Boolean {
        if (strong(rawText)) return false
        val p = GdouSyncHtmlParser.extractHtmlParts(rawText)
        return EVAL_INTERCEPT_RE.containsMatchIn(p.visibleText)
    }

    private fun auth(rawText: String?): Boolean {
        if (strong(rawText)) return true
        val p = GdouSyncHtmlParser.extractHtmlParts(rawText)
        if (GdouSyncHtmlParser.hasJwModuleDom(p.raw)) return false
        return WEAK_AUTH_BODY_RE.containsMatchIn(p.visibleText) || WEAK_AUTH_RAW_RE.containsMatchIn(p.raw)
    }

    private fun classify(rawText: String?, fallbackMsg: String): String {
        val t = rawText.orEmpty()
        if (eval(t)) return "需先在正方教务页确认通知或完成教学评价后再同步"
        if (auth(t)) return "登录状态已过期，请重新登录"
        if (PERMISSION_HINT_RE.containsMatchIn(t)) return "教务当前暂未开放该查询入口"
        return fallbackMsg.ifBlank { "教务返回了非数据页，请稍后重试" }
    }

    fun facts(rawText: String?, fallbackMsg: String): Facts {
        val strong = strong(rawText)
        val eval = if (strong) false else eval(rawText)
        val auth = if (strong) true else auth(rawText)
        return Facts(
            strong = strong,
            eval = eval,
            auth = auth,
            permission = PERMISSION_HINT_RE.containsMatchIn(rawText.orEmpty()),
            hint = classify(rawText, fallbackMsg)
        )
    }

    fun evalOf(rawText: String?): Boolean = eval(rawText)
    fun authOf(rawText: String?): Boolean = auth(rawText)
    fun classifyOf(rawText: String?, fallbackMsg: String): String = classify(rawText, fallbackMsg)
}
