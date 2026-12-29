package io.github.rex25415.haiyu.schedule.sync

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 解析后的 select/option 结果（独立于引擎 companion 的公开 [GdouNativeSyncEngine.ParsedSelectOptions] 类型）。 */
internal data class ParsedSelectOptionsData(
    val options: List<TermOption>,
    val defaultIndex: Int,
    val selectedValue: String
)

/**
 * 纯 HTML/正则解析与认证、评教页面分类（无网络、无状态，可独立 JVM 单测）。
 *
 * 从 [GdouNativeSyncEngine] 抽离；引擎 companion 上的公开静态入口保留为薄委托，行为与签名不变。
 * 热路径中所有固定正则均在此预编译；按 id/name 动态构造的 select 正则按参数缓存复用。
 */
internal object GdouSyncHtmlParser {

    internal val TITLE_RE = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
    internal val WS_RE = Regex("""\s+""")
    private val HEAD_RE = Regex("""<head\b[^>]*>[\s\S]*?</head>""", RegexOption.IGNORE_CASE)
    private val COMMENT_RE = Regex("""<!--[\s\S]*?-->""")
    private val SCRIPT_RE = Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE_RE = Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val NOSCRIPT_RE = Regex("""<noscript\b[^>]*>[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE)
    private val TAG_RE = Regex("""<[^>]+>""")

    private val JW_MODULE_DOM_RE = Regex(
        """id\s*=\s*["'](?:xnm|xqm|xqh_id|cdNav|yhxx|tabGrid|ajaxForm|currentYhm|ydsfkqqkgn|user_logo_btn|show-js-picker)["']|clickMenu\s*\(|/xtgl/(?:index_cxHomeList|index_cxAllAppListNoHearder|index_cxAllApp|photo_cxXszp)\.html""",
        RegexOption.IGNORE_CASE
    )
    private val AUTH_FORM_DOM_RE = Regex(
        """id\s*=\s*["']?(?:loginFromId|pwdFromId|phoneFromId|pwdEncryptSalt|cas-login|yhm)["']?|name\s*=\s*["']mm["']|wengine-vpn/js/css/login\.css|action\s*=\s*["'][^"']*/authserver/login|/wengine-vpn/(?:denied|failed)|cas_login=true""",
        RegexOption.IGNORE_CASE
    )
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

    private val CLICK_MENU_RE = Regex("""clickMenu\(\s*['"]([A-Za-z0-9_]+)['"]\s*,\s*['"]([^'"]+)['"](?:\s*,\s*['"]([^'"]*)['"])?""")
    private val OPTION_RE = Regex("""<option\b([^>]*)>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
    private val VALUE_ATTR_RE = Regex("""value\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
    private val SELECTED_ATTR_RE = Regex("""\bselected\b""", RegexOption.IGNORE_CASE)
    private val SELECT_RE_CACHE = ConcurrentHashMap<String, Regex>()
    private val PERMISSION_HINT_RE = Regex("无操作权限|无权限|没有权限访问该资源|未开放|非查询时间")
    private val STRIP_SCHEME_RE = Regex("""^https?://[^/]+""", RegexOption.IGNORE_CASE)
    private val STRIP_PROXY_SCHEME_RE = Regex("""^/https?://[^/]+""", RegexOption.IGNORE_CASE)
    private val STRIP_WEBVPN_PREFIX_RE = Regex("""^/(?:http|https|https-\d+|http-\d+)/[0-9a-f]{16,}""", RegexOption.IGNORE_CASE)

    /**
     * 判断认证页静态请求是否为纯装饰超大背景图（绝不拦截验证码、二维码、校徽、CSS/JS）。
     */
    fun isHeavyDecorativeAuthAsset(url: String?): Boolean {
        val lower = url.orEmpty().lowercase(Locale.US)
        if (lower.isBlank()) return false
        return lower.contains("/gdouthemedz/static/dzimages/one") ||
            lower.contains("/gdouthemedz/static/web/images/login_bg") ||
            lower.contains("/gdouthemedz/static/dzimages/goleft") ||
            lower.contains("/gdouthemedz/static/dzimages/goright") ||
            lower.contains("/shiyongbanzhu.html")
    }

    internal data class HtmlParts(val raw: String, val title: String, val visibleText: String)

    /** 仅测试用：每次 [extractHtmlParts] 调用时触发，用于验证单次分析只摘取一次。 */
    @Volatile
    internal var htmlPartsObserver: (() -> Unit)? = null

    internal fun extractHtmlParts(rawText: String?): HtmlParts {
        htmlPartsObserver?.invoke()
        val raw = rawText.orEmpty()
        val title = TITLE_RE.find(raw)?.groupValues?.getOrNull(1)?.replace(WS_RE, " ")?.trim().orEmpty()
        val noHead = HEAD_RE.replace(raw, " ")
        val noScripts = NOSCRIPT_RE.replace(
            STYLE_RE.replace(
                SCRIPT_RE.replace(
                    COMMENT_RE.replace(noHead, " "),
                    " "
                ),
                " "
            ),
            " "
        )
        val visible = TAG_RE.replace(noScripts, " ").replace(WS_RE, " ").trim()
        return HtmlParts(raw, title, visible)
    }

    fun hasJwModuleDom(rawText: String?): Boolean = JW_MODULE_DOM_RE.containsMatchIn(rawText.orEmpty())

    fun hasAuthFormDom(rawText: String?): Boolean = AUTH_FORM_DOM_RE.containsMatchIn(rawText.orEmpty())

    /**
     * 单次整页摘取得到的全部认证/评教证据。字段与旧 helper 链逐一对应：
     * 强认证优先于评教；弱认证仅在非强认证且无教务模块 DOM 时成立；
     * 提示优先级为 评教 > 认证 > 无权限提示 > fallback。
     */
    internal data class HtmlPageAnalysis(
        val hasJw: Boolean,
        val hasAuthForm: Boolean,
        val strongExpired: Boolean,
        val evalIntercept: Boolean,
        val authExpired: Boolean,
        val permissionHint: Boolean,
        val hint: String
    )

    /**
     * 仅调用一次 [extractHtmlParts]，随后所有判定只读 [HtmlParts]/[HtmlPageAnalysis]，不再整页提取。
     * 语义与旧的 isStrongAuthExpiredHtml / isEvalInterceptHtml / isAuthExpiredHtml / classifyNonJsonHtml 组合严格一致。
     */
    internal fun analyzeHtmlPage(rawText: String?, fallbackMsg: String = ""): HtmlPageAnalysis {
        val raw = rawText.orEmpty()
        val p = extractHtmlParts(raw)
        val hasJw = hasJwModuleDom(p.raw)
        val hasAuthForm = hasAuthFormDom(p.raw)
        val nonJw = !hasJw
        val strongExpired = (hasAuthForm && nonJw) ||
            (STRONG_AUTH_TITLE_RE.containsMatchIn(p.title) && nonJw) ||
            (STRONG_AUTH_BODY_RE.containsMatchIn(p.visibleText) && nonJw) ||
            (nonJw && p.visibleText.length < 80 && SHORT_AUTH_RAW_RE.containsMatchIn(p.raw))
        val evalIntercept = !strongExpired && EVAL_INTERCEPT_RE.containsMatchIn(p.visibleText)
        val authExpired = strongExpired ||
            (nonJw && (WEAK_AUTH_BODY_RE.containsMatchIn(p.visibleText) || WEAK_AUTH_RAW_RE.containsMatchIn(p.raw)))
        val permissionHint = PERMISSION_HINT_RE.containsMatchIn(raw)
        val hint = when {
            evalIntercept -> "需先在正方教务页确认通知或完成教学评价后再同步"
            authExpired -> "登录状态已过期，请重新登录"
            permissionHint -> "教务当前暂未开放该查询入口"
            else -> fallbackMsg.ifBlank { "教务返回了非数据页，请稍后重试" }
        }
        return HtmlPageAnalysis(
            hasJw = hasJw,
            hasAuthForm = hasAuthForm,
            strongExpired = strongExpired,
            evalIntercept = evalIntercept,
            authExpired = authExpired,
            permissionHint = permissionHint,
            hint = hint
        )
    }

    fun isStrongAuthExpiredHtml(rawText: String?): Boolean = analyzeHtmlPage(rawText).strongExpired

    fun isEvalInterceptHtml(rawText: String?): Boolean = analyzeHtmlPage(rawText).evalIntercept

    /**
     * 401/901 是明确的未认证/会话失效；403 还可能是模块级无权限，必须由引擎结合响应体
     * （认证表单/强认证提示）或最终 URL（authserver / cas/login / MFA）再判断。
     */
    fun isAuthExpiredStatus(status: Int): Boolean = status == 401 || status == 901

    fun isAuthExpiredHtml(rawText: String?): Boolean = analyzeHtmlPage(rawText).authExpired

    fun classifyNonJsonHtml(rawText: String?, fallbackMsg: String): String =
        analyzeHtmlPage(rawText, fallbackMsg).hint

    fun stripProxyPrefix(rawPath: String?): String {
        var s = rawPath.orEmpty().trim()
        if (s.isEmpty()) return "/"
        s = s.replace(STRIP_SCHEME_RE, "")
        s = s.replace(STRIP_PROXY_SCHEME_RE, "")
        s = s.replace(STRIP_WEBVPN_PREFIX_RE, "")
        return if (s.startsWith("/")) s else "/$s"
    }

    fun parseMenuEndpoints(html: String): DiscoveredMenuEndpoints {
        val gradeEps = LinkedHashSet<String>()
        val examEps = LinkedHashSet<String>()
        val levelExamEps = LinkedHashSet<String>()
        val scheduleIndexEps = LinkedHashSet<String>()
        val scheduleDataEps = LinkedHashSet<String>()
        val dynamicLinks = mutableListOf<DynamicMenuEntry>()
        val seenDynamic = HashSet<String>()

        CLICK_MENU_RE.findAll(html).forEach { m ->
            val code = m.groupValues[1]
            val path = stripProxyPrefix(m.groupValues[2])
            val title = m.groupValues.getOrNull(3).orEmpty().trim()
            val sep = if (path.contains("?")) "&" else "?"
            if (path.contains("djkscx")) {
                levelExamEps.add("$path${sep}doType=query&gnmkdm=$code")
            } else if (path.contains("/cjcx/")) {
                gradeEps.add("$path${sep}doType=query&gnmkdm=$code")
            }
            if (path.contains("/kwgl/") && path.contains("kscx")) {
                examEps.add("$path${sep}doType=query&gnmkdm=$code")
            }
            if (path.contains("/kbcx/") && path.contains("xskbcx")) {
                val hasGm = path.contains("gnmkdm=")
                scheduleIndexEps.add(if (hasGm) path else "$path${sep}gnmkdm=$code&layout=default")
                scheduleDataEps.add("/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=$code")
            }
            if (title.isNotEmpty() && seenDynamic.add("$code|$path")) {
                val navPath = if (path.contains("gnmkdm=")) path else "$path${sep}gnmkdm=$code&layout=default"
                dynamicLinks.add(DynamicMenuEntry(code, navPath, title))
            }
        }
        return DiscoveredMenuEndpoints(
            gradeEps = gradeEps.toList(),
            examEps = examEps.toList(),
            levelExamEps = levelExamEps.toList(),
            scheduleIndexEps = scheduleIndexEps.toList(),
            scheduleDataEps = scheduleDataEps.toList(),
            dynamicLinks = dynamicLinks
        )
    }

    private fun selectRegex(idOrName: String): Regex = SELECT_RE_CACHE.computeIfAbsent(idOrName) { key ->
        Regex(
            """<select\b[^>]*(?:id|name)\s*=\s*["']${Regex.escape(key)}["'][^>]*>([\s\S]*?)</select>""",
            RegexOption.IGNORE_CASE
        )
    }

    fun parseSelectOptionsFromHtml(html: String, idOrName: String): ParsedSelectOptionsData {
        val match = selectRegex(idOrName).find(html)
            ?: return ParsedSelectOptionsData(emptyList(), 0, "")
        val inner = match.groupValues[1]
        val opts = mutableListOf<TermOption>()
        var defIdx = 0
        OPTION_RE.findAll(inner).forEach { om ->
            val attrs = om.groupValues[1]
            val vm = VALUE_ATTR_RE.find(attrs)
            val value = (vm?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: "").trim()
            if (value.isEmpty()) return@forEach
            val text = TAG_RE.replace(om.groupValues[2], "").replace("&nbsp;", " ").replace(WS_RE, " ").trim().ifEmpty { value }
            if (SELECTED_ATTR_RE.containsMatchIn(attrs)) {
                defIdx = opts.size
            }
            opts.add(TermOption(value, text))
        }
        val selectedVal = opts.getOrNull(defIdx)?.value.orEmpty()
        return ParsedSelectOptionsData(opts, defIdx, selectedVal)
    }

    /**
     * 把学年/学期 options HTML 映射为可提交的 [TermOptionsPayload]；任一 select 缺失时返回 null，
     * 让调用方继续走候选端点/回退逻辑（不把半截页面当成功）。
     */
    fun buildTermOptionsPayload(html: String): TermOptionsPayload? {
        val yearSel = parseSelectOptionsFromHtml(html, "xnm")
        val semSel = parseSelectOptionsFromHtml(html, "xqm")
        if (yearSel.options.isEmpty() || semSel.options.isEmpty()) return null
        val idx = yearSel.defaultIndex.coerceIn(0, yearSel.options.lastIndex)
        val start = (idx - 3).coerceAtLeast(0)
        val end = (idx + 3).coerceAtMost(yearSel.options.size)
        val slicedYears = yearSel.options.subList(start, end)
        val prettySems = semSel.options.map { opt ->
            TermOption(opt.value, GdouSyncCourseParsing.formatSemesterText(opt.value, opt.text))
        }
        return TermOptionsPayload(
            yearOptions = slicedYears,
            semesterOptions = prettySems,
            defaultYearIndex = (idx - start).coerceIn(0, (slicedYears.size - 1).coerceAtLeast(0)),
            defaultSemesterIndex = semSel.defaultIndex.coerceIn(0, (prettySems.size - 1).coerceAtLeast(0)),
            isFallback = false
        )
    }
}
