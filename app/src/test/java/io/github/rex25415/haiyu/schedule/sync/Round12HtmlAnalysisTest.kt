package io.github.rex25415.haiyu.schedule.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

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
