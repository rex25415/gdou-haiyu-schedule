package io.github.rex25415.haiyu.schedule.sync

/**
 * 广东海洋大学教务网页兜底提取与登录态/URL 判定工具。
 *
 * v3.5.0 起课表/成绩/考试/校历/空教室同步已全部由纯 Kotlin 原生引擎（GdouNativeSyncEngine）完成，
 * 旧版 WebView 全量 JS 同步脚本与菜单跳转脚本已无生产调用方并在此清理。
 * 当前仅保留：
 *  1. FULL_BROWSER 下“从当前教务网页表格提取成绩/考试”的 DOM 兜底脚本（bridge token 鉴权）；
 *  2. 认证 WebSheet / 原生引擎共用的 URL、登录态、WebVPN 门户落地判定纯函数。
 */
object GdouSyncScript {

    const val WEBVPN_JW_HEX = "77726476706e69737468656265737421fae00f9b233f7d1e7b0c9ce29b5b"
    const val WEBVPN_AUTH_HEX = "77726476706e69737468656265737421f1e2559434357a467b1ac7ab9c5a367b4be103167901"
    const val URL_WEBVPN_CAS_LOGIN = "https://webvpn.gdou.edu.cn/login?cas_login=true"
    const val URL_WEBVPN_JW_ENTRY = "https://webvpn.gdou.edu.cn/https/$WEBVPN_JW_HEX/"
    const val URL_WFW_OFF_CAMPUS = "https://wfw.gdou.edu.cn/"
    const val URL_WFW_JW_ENTRY = "https://wfw.gdou.edu.cn/https://jw.gdou.edu.cn/"
    const val URL_OFF_CAMPUS = URL_WEBVPN_JW_ENTRY
    const val URL_ON_CAMPUS = "https://jw.gdou.edu.cn/"
    const val URL_AUTH_SERVER = "https://authserver.gdou.edu.cn/authserver/login"
    const val URL_JW_SSO_SERVICE = "https://jw.gdou.edu.cn/sso/jziotlogin"
    const val URL_DIRECT_CAS_WEBVPN =
        "https://authserver.gdou.edu.cn/authserver/login?service=https%3A%2F%2Fwebvpn.gdou.edu.cn%2Flogin%3Fcas_login%3Dtrue"
    const val URL_DIRECT_CAS_WFW =
        "https://authserver.gdou.edu.cn/authserver/login?service=https%3A%2F%2Fwfw.gdou.edu.cn%2F"

    /**
     * 纯函数：Cookie 头里是否确实有非空的 CASTGC（精确匹配 Cookie 名，大小写不敏感）。
     *
     * WebView 侧查询 CASTGC 必须传完整登录路径 [URL_AUTH_SERVER]（不能传站点根 `/`）：
     * 学校 CAS 签发的 CASTGC 是 `Path=/authserver`，`CookieManager.getCookie("https://authserver.gdou.edu.cn/")`
     * 因路径不匹配取不到它，会把刚完成统一认证的会话误判为无 TGC，进而让用户重复登录。
     * 原生引擎同样查询 `casLoginEndpoint` 对应的 `/authserver/login`。
     */
    fun hasDirectCasTgcInCookieHeader(cookieHeader: String?): Boolean =
        cookieHeader.orEmpty().split(';').any { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) return@any false
            val name = part.substring(0, eq).trim()
            val value = part.substring(eq + 1).trim().trim('"')
            name.equals("CASTGC", ignoreCase = true) && value.isNotEmpty()
        }

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    /**
     * 一键从当前正方网页已展示的表格（DOM #tabGrid）直接提取成绩或考试数据（100% 绕过接口拦截兜底）。
     *
     * [bridgeToken] 必须来自 `GdouJsBridge.currentPageToken()`：整段脚本只在主框架
     * `evaluateJavascript` 中执行，token 仅作为实参传给 `HaiyuBridge.*`，不写入 window / DOM / URL，
     * 因此校方页面内嵌的跨域 iframe 无法读取或重放。桥会在主框架每次导航时轮换 token 并在销毁时吊销。
     */
    fun buildScrapeCurrentPageDomScript(bridgeToken: String): String {
        val tokenLiteral = escapeJsStringLiteral(bridgeToken)
        return """
        (function() {
            const HAIYU_BRIDGE_TOKEN = $tokenLiteral;
            $HAS_LOGGED_IN_PORTAL_DOM_JS
            $SCRAPE_DOM_ONLY_HELPERS
            try {
                if (!checkOnJwDomain()) {
                    HaiyuBridge.onSyncError(HAIYU_BRIDGE_TOKEN, "请先登录并进入正方教务成绩或考试查询页");
                    return;
                }
                const domExams = scrapeExamsFromCurrentDom();
                if (domExams.length > 0) {
                    HaiyuBridge.onExamsSynced(HAIYU_BRIDGE_TOKEN, JSON.stringify({ exams: domExams }));
                    HaiyuBridge.onSyncComplete(HAIYU_BRIDGE_TOKEN, "已从当前网页表格直接提取考试 " + domExams.length + " 场");
                    return;
                }
                const domGrades = scrapeGradesFromCurrentDom();
                const domLevelExams = scrapeLevelExamsFromCurrentDom();
                if (domGrades.length > 0 || domLevelExams.length > 0) {
                    HaiyuBridge.onGradesSynced(HAIYU_BRIDGE_TOKEN, JSON.stringify({ grades: domGrades, levelExams: domLevelExams }));
                    const parts = [];
                    if (domGrades.length > 0) parts.push("成绩 " + domGrades.length + " 门");
                    if (domLevelExams.length > 0) parts.push("等级考 " + domLevelExams.length + " 项");
                    HaiyuBridge.onSyncComplete(HAIYU_BRIDGE_TOKEN, "已从当前网页表格直接提取" + parts.join(" · "));
                    return;
                }
                HaiyuBridge.onSyncError(HAIYU_BRIDGE_TOKEN, "当前网页未检测到已加载的考试、成绩或等级考表格（请先在网页中点击「查询」展开表格后再试）");
            } catch (err) {
                HaiyuBridge.onSyncError(HAIYU_BRIDGE_TOKEN, "网页表格提取异常：" + (err && err.message ? err.message : String(err)));
            }
        })();
        """.trimIndent()
    }

    /** 将 token 安全转义为 JS 字符串字面量（token 由 Kotlin 侧生成，转义是纵深防御）。 */
    private fun escapeJsStringLiteral(raw: String): String = buildString {
        append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                '<' -> append("\\x3c")
                '>' -> append("\\x3e")
                '&' -> append("\\x26")
                else -> append(ch)
            }
        }
        append('"')
    }

    /** 登录态 DOM 探测：WebView 主框架 `evaluateJavascript` 与表格提取脚本共用。 */

    private const val HAS_LOGGED_IN_PORTAL_DOM_JS = """
        function hasLoggedInPortalDom() {
            try {
                if (typeof document === "undefined" || !document) return false;
                if (document.querySelector('input[type="password"], #mm, #yhm, input[name="mm"]')) {
                    return false;
                }
                const title = String(document.title || "").toLowerCase();
                if (
                    title.includes("统一身份认证") ||
                    title.includes("web vpn") ||
                    title.includes("webvpn") ||
                    title.includes("多因子") ||
                    title.includes("正在跳转") ||
                    title.includes("访问被拒绝") ||
                    title.includes("访问出错") ||
                    title.includes("无法访问") ||
                    title.includes("502") ||
                    title.includes("503") ||
                    title.includes("504") ||
                    title.includes("bad gateway") ||
                    title.includes("service unavailable") ||
                    title.includes("无法打开") ||
                    title.includes("出错") ||
                    title.includes("error") ||
                    title.includes("登录") ||
                    title.includes("login")
                ) {
                    return false;
                }
                const bodyText = String((document.body && (document.body.textContent || document.body.innerText)) || "");
                const headText = bodyText.slice(0, 600);
                if (/统一身份认证|登录超时|会话超时|请先登录|用户登录|未在本地用户库注册|该网站无法访问|502 Bad Gateway|503 Service/i.test(headText)) {
                    return false;
                }
                if (document.querySelector('#cdNav, #yhxx, .nav_menu, #top_menu, .top_menu')) {
                    return true;
                }
                return /个人课表查询|学生成绩查询|空教室查询|考试查询|选课学分/.test(bodyText);
            } catch (_) {
                return false;
            }
        }
    """

    /**
     * 仅 `buildScrapeCurrentPageDomScript` 使用的 DOM 提取 helper（checkOnJwDomain 依赖上面的 hasLoggedInPortalDom）。
     * 其余旧 WebView 同步/菜单/空教室 helper 已随死 builder 一并删除。
     */
    private const val SCRAPE_DOM_ONLY_HELPERS = """
        function checkOnJwDomain() {
            const host = (window.location && window.location.hostname || "").toLowerCase();
            const href = (window.location && window.location.href || "").toLowerCase();
            const title = (document && document.title || "").toLowerCase();
            if (!host.includes("gdou.edu.cn")) return false;
            if (
                host.startsWith("sso.") ||
                host.startsWith("authserver.") ||
                href.includes("/authserver/") ||
                href.includes("/cas/login") ||
                href.includes("/wengine-vpn/") ||
                href.includes("reauthcheck") ||
                href.includes("reauthloginview") ||
                href.includes("ismultifactor") ||
                (host.includes("webvpn.gdou.edu.cn") && !href.includes("$WEBVPN_JW_HEX")) ||
                title.includes("统一身份认证") ||
                title.includes("web vpn") ||
                title.includes("webvpn") ||
                title.includes("多因子") ||
                title.includes("正在跳转") ||
                title.includes("访问被拒绝") ||
                title.includes("访问出错") ||
                title.includes("无法访问") ||
                title.includes("502") ||
                title.includes("503") ||
                title.includes("504") ||
                title.includes("bad gateway") ||
                title.includes("service unavailable") ||
                title.includes("登录")
            ) {
                return false;
            }
            // Server-side forward after login may keep /xtgl/login_slogin.html or login_tickitLogin.html URL
            if (href.includes("login_slogin") || href.includes("login_tickit") || href.includes("/login")) {
                return hasLoggedInPortalDom();
            }
            return true;
        }

        function readCellByCol(row, colSuffixes) {
            for (const sfx of colSuffixes) {
                const cell = row.querySelector("td[aria-describedby$='_" + sfx + "'], td[aria-describedby*='" + sfx + "']");
                if (cell) {
                    const txt = String(cell.textContent || "").replace(/\u00a0/g, " ").trim();
                    if (txt) return txt;
                }
            }
            return "";
        }

        function resolveSemesterLabel(xqmmcVal, xqmVal, fallbackXqmVal, defaultLabel) {
            const xq = String(xqmmcVal || "").trim();
            if (xq === "1" || xq === "第一学期") return "第一学期";
            if (xq === "2" || xq === "第二学期") return "第二学期";
            if (xq === "3" || xq === "第三学期") return "第三学期";
            if (xq) return xq;
            const code = String(xqmVal || fallbackXqmVal || "").trim();
            if (code === "3") return "第一学期";
            if (code === "12") return "第二学期";
            if (code === "16") return "第三学期";
            return defaultLabel != null ? defaultLabel : "第一学期";
        }

        function resolveGradeExamNature(ksxz, cxbj, kcbj) {
            const rawKsxz = String(ksxz || "").trim();
            const rawCxbj = String(cxbj || "").trim();
            const rawKcbj = String(kcbj || "").trim();
            const isRetakeFlag = rawCxbj === "1" || rawCxbj === "是" || rawCxbj.includes("重修") || rawKcbj.includes("重修");
            if (isRetakeFlag && (!rawKsxz || rawKsxz === "正常考试" || rawKsxz === "初修")) {
                return "重修";
            }
            if (rawKcbj && rawKcbj !== "主修" && (!rawKsxz || rawKsxz === "正常考试")) {
                return rawKcbj;
            }
            return rawKsxz || "正常考试";
        }

        function formatLevelExamDetail(it) {
            const parts = [];
            if (it.tlcj) parts.push("听力:" + String(it.tlcj).trim());
            if (it.ydcj) parts.push("阅读:" + String(it.ydcj).trim());
            if (it.xzcj) parts.push("写作:" + String(it.xzcj).trim());
            if (it.zhcj) parts.push("综合:" + String(it.zhcj).trim());
            if (it.bscj) parts.push("笔试:" + String(it.bscj).trim());
            if (it.kscj) parts.push("口/机试:" + String(it.kscj).trim());
            const ksfs = String(it.ksfs || "").trim();
            if (ksfs) {
                let dup = false;
                for (const p of parts) {
                    if (p.includes(ksfs)) { dup = true; break; }
                }
                if (!dup) parts.push(ksfs);
            }
            return parts.join(" · ");
        }

        function scrapeGradesFromCurrentDom() {
            const rows = Array.from(document.querySelectorAll("#tabGrid tr.jqgrow, table.ui-jqgrid-btable tr.jqgrow"));
            const out = [];
            for (const row of rows) {
                const courseName = readCellByCol(row, ["kcmc"]);
                if (!courseName) continue;
                const xnmText = readCellByCol(row, ["xnmmc", "xnm"]) || "未知学年";
                const semText = resolveSemesterLabel(readCellByCol(row, ["xqmmc"]), readCellByCol(row, ["xqm"]), "", "第一学期");
                const score = readCellByCol(row, ["cj", "bfzcj"]);
                const jd = parseFloat(readCellByCol(row, ["jd"]));
                const xf = parseFloat(readCellByCol(row, ["xf"]));
                const courseType = readCellByCol(row, ["kcxzmc", "kclbmc"]);
                const examNature = resolveGradeExamNature(
                    readCellByCol(row, ["ksxz"]),
                    readCellByCol(row, ["cxbj"]),
                    readCellByCol(row, ["kcbj"])
                );
                const teacher = readCellByCol(row, ["jsxm", "rkjs"]);
                const subParts = [];
                const pscj = readCellByCol(row, ["pscj"]);
                const qzcj = readCellByCol(row, ["qzcj"]);
                const sycj = readCellByCol(row, ["sycj"]);
                const qmcj = readCellByCol(row, ["qmcj"]);
                if (pscj) subParts.push("平时:" + pscj);
                if (qzcj) subParts.push("期中:" + qzcj);
                if (sycj) subParts.push("实验:" + sycj);
                if (qmcj) subParts.push("期末:" + qmcj);
                out.push({
                    academicYear: xnmText,
                    semester: semText,
                    courseName,
                    score,
                    gradePoint: isNaN(jd) ? 0.0 : jd,
                    credit: isNaN(xf) ? 0.0 : xf,
                    courseType,
                    examNature,
                    teacher,
                    breakdown: subParts.join(" · ")
                });
            }
            return out;
        }

        function scrapeLevelExamsFromCurrentDom() {
            const rows = Array.from(document.querySelectorAll("#tabGrid tr.jqgrow, table.ui-jqgrid-btable tr.jqgrow"));
            const out = [];
            for (const row of rows) {
                const djksmc = readCellByCol(row, ["djksmc"]);
                const examName = djksmc || readCellByCol(row, ["ksmc"]);
                const score = readCellByCol(row, ["cj", "zcj", "dj"]);
                if (!examName || !score) continue;
                const tlcj = readCellByCol(row, ["tlcj"]);
                const ydcj = readCellByCol(row, ["ydcj"]);
                const xzcj = readCellByCol(row, ["xzcj"]);
                const zhcj = readCellByCol(row, ["zhcj"]);
                const bscj = readCellByCol(row, ["bscj"]);
                const kscj = readCellByCol(row, ["kscj"]);
                const ksfs = readCellByCol(row, ["ksfs"]);
                const hasLevelSignal = Boolean(djksmc || tlcj || ydcj || xzcj || bscj || kscj) ||
                    /四级|六级|CET|计算机|普通话|英语等级/i.test(examName);
                if (!hasLevelSignal) continue;
                const examDate = readCellByCol(row, ["ksrq", "xnmc"]);
                out.push({
                    examName,
                    score,
                    examDate,
                    detail: formatLevelExamDetail({ tlcj, ydcj, xzcj, zhcj, bscj, kscj, ksfs })
                });
            }
            return out;
        }

        function scrapeExamsFromCurrentDom() {
            const rows = Array.from(document.querySelectorAll("#tabGrid tr.jqgrow, table.ui-jqgrid-btable tr.jqgrow"));
            const out = [];
            for (const row of rows) {
                const courseName = readCellByCol(row, ["kcmc"]);
                const examTimeRaw = readCellByCol(row, ["kssj"]);
                if (!courseName || !examTimeRaw) continue;
                const academicYear = readCellByCol(row, ["xnmc", "xnmmc", "xnm"]);
                const semester = resolveSemesterLabel(readCellByCol(row, ["xqmmc"]), readCellByCol(row, ["xqm"]), "", "");
                const location = readCellByCol(row, ["cdmc", "ksmc"]);
                const seatNumber = readCellByCol(row, ["zwh"]);
                const ksmc = readCellByCol(row, ["ksmc"]);
                const ksfs = readCellByCol(row, ["ksfs", "khfs"]);
                const examType = [ksmc, ksfs].filter(Boolean).join(" · ") || "期末考试";
                const campus = readCellByCol(row, ["cdxqmc"]);
                out.push({
                    academicYear,
                    semester,
                    courseName,
                    examTimeRaw,
                    location,
                    seatNumber,
                    examType,
                    campus
                });
            }
            return out;
        }
    """

    /** 探测服务端内部转发后 URL 仍停留在 login_* 路径的页面是否已真实渲染教务首页 DOM。 */
    val DOM_PORTAL_PROBE_SCRIPT: String = """
        (function() {
            $HAS_LOGGED_IN_PORTAL_DOM_JS
            return hasLoggedInPortalDom() ? "LOGGED_IN" : "NOT_READY";
        })();
    """.trimIndent()

    /** 判断当前 URL 是否处于统一认证多因子二次验证页。 */
    fun isMfaUrl(url: String?): Boolean {
        val lower = url.orEmpty().lowercase(java.util.Locale.US)
        return lower.contains("reauthcheck") ||
            lower.contains("reauthloginview") ||
            lower.contains("ismultifactor")
    }

    /** 判断 URL 是否仍停留在教务登录/票据转发路径上。 */
    fun isUrlOnPortalLoginPath(url: String?): Boolean {
        val lower = url.orEmpty().lowercase(java.util.Locale.US)
        return lower.contains("login_slogin") ||
            lower.contains("login_tickit") ||
            lower.contains("/login") ||
            lower.contains("jziotlogin") ||
            lower.contains("/sso/")
    }

    /** 判断 URL 是否仍停留在仅入口根路径（尚未跳转到具体已登录教务页，防止空白过渡帧被误判为已登录）。 */
    fun isBareJwEntryUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val noFragment = raw.substringBefore("#")
        val pathPart = try {
            java.net.URI(noFragment).path.orEmpty()
        } catch (_: Exception) {
            noFragment.substringAfter("://", noFragment).substringBefore("?").substringAfter("/", "")
                .let { if (it.isEmpty()) "" else "/$it" }
        }
        val queryPart = try {
            java.net.URI(noFragment).query.orEmpty().lowercase(java.util.Locale.US)
        } catch (_: Exception) {
            ""
        }
        if (queryPart.contains("gnmkdm=") || queryPart.contains("jsdm=")) return false
        val lowerHost = extractHostLower(raw)
        val normalizedPath = pathPart.trimEnd('/')
        return when {
            lowerHost == "jw.gdou.edu.cn" -> normalizedPath.isEmpty()
            lowerHost == "webvpn.gdou.edu.cn" -> normalizedPath == "/https/$WEBVPN_JW_HEX"
            lowerHost == "wfw.gdou.edu.cn" -> normalizedPath == "/https://jw.gdou.edu.cn" || normalizedPath == "/https:/jw.gdou.edu.cn"
            else -> false
        }
    }

    /** 判断 URL 是否可能是等待用户输入账号密码或验证码的交互式登录页。 */
    fun mightBeInteractiveLoginUrl(url: String?): Boolean {
        val lower = url.orEmpty().lowercase(java.util.Locale.US)
        if (lower.isBlank()) return false
        return isMfaUrl(lower) ||
            lower.contains("/authserver/") ||
            lower.contains("/cas/login") ||
            lower.contains("/wengine-vpn/denied") ||
            lower.contains("/wengine-vpn/failed") ||
            lower.contains("auth_error") ||
            isUrlOnPortalLoginPath(lower)
    }

    /** 安全提取请求 URL 的小写主机名，供纯 JVM 单元测试与 WebView 错误拦截复用。 */
    fun extractHostLower(url: String?): String {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return try {
            java.net.URI(raw).host?.lowercase(java.util.Locale.US).orEmpty()
        } catch (_: Exception) {
            raw.substringAfter("://", raw)
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .substringBefore(":")
                .lowercase(java.util.Locale.US)
        }
    }

    /** 判断 URL 是否处于未带报错参数的可直跳统一认证的 WebVPN 登录页，避免下载 50KB 本地登录页后再二次闪跳。 */
    fun shouldFastRedirectWebVpnLoginToCas(
        url: String?,
        useOffCampus: Boolean,
        preferLegacyWfw: Boolean,
        pendingWeComTab: Boolean,
        hasAutoTriggeredCas: Boolean
    ): Boolean {
        if (!useOffCampus || preferLegacyWfw || pendingWeComTab || hasAutoTriggeredCas) return false
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val uri = try { java.net.URI(raw) } catch (_: Exception) { return false }
        val host = uri.host?.lowercase(java.util.Locale.US) ?: return false
        if (host != "webvpn.gdou.edu.cn") return false
        val path = uri.path.orEmpty().lowercase(java.util.Locale.US).trimEnd('/')
        if (path != "/login") return false
        val query = uri.query.orEmpty().lowercase(java.util.Locale.US)
        if (
            query.contains("cas_login=") ||
            query.contains("ticket=") ||
            query.contains("error") ||
            query.contains("err=") ||
            query.contains("errcode=")
        ) {
            return false
        }
        return true
    }

    /** 判断 URL 是否是已通过 CAS 鉴权的 WebVPN 资源门户页（应跳过门户卡片直达教务）。 */
    fun isAuthenticatedWebVpnPortalUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val uri = try { java.net.URI(raw) } catch (_: Exception) { null }
        val host = uri?.host?.lowercase(java.util.Locale.US) ?: extractHostLower(raw)
        if (host != "webvpn.gdou.edu.cn") return false
        val lower = raw.lowercase(java.util.Locale.US)
        val pathLower = uri?.path.orEmpty().lowercase(java.util.Locale.US).trimEnd('/')
        if (
            pathLower == "/login" ||
            pathLower.startsWith("/login/") ||
            pathLower.startsWith("/logout") ||
            lower.contains("/wengine-vpn/") ||
            lower.contains("/authserver/") ||
            lower.contains("/cas/login") ||
            isMfaUrl(lower)
        ) {
            return false
        }
        if (Regex("""^/(?:http|https|https-\d+|http-\d+)(?:/|:)""").containsMatchIn(pathLower)) {
            return false
        }
        return true
    }

    enum class WebVpnPortalLandingAction {
        /** Completed CAS + WebVPN (or post-forwarding portal fallback): immediately hand off to native engine. */
        HANDOFF,
        /** Authenticated WebVPN gateway only (e.g., WeCom QR) without CASTGC: forward in-place to proxied JW/CAS. */
        FORWARD_TO_PROXIED_JW,
        /** Missing gateway ticket: ignore intermediate redirect and wait for settlement. */
        IGNORE
    }

    /** 判定落地 WebVPN 网关门户根路径时的下一步动作，消除企业微信扫码后无 CASTGC 却提前关窗掉回未登录的断层。 */
    fun resolveWebVpnPortalLandingAction(
        url: String?,
        hasDirectCasTgc: Boolean,
        hasWebVpnTicket: Boolean,
        hasForwardedIntoVpnJw: Boolean
    ): WebVpnPortalLandingAction {
        if (!isAuthenticatedWebVpnPortalUrl(url)) return WebVpnPortalLandingAction.IGNORE
        if (hasDirectCasTgc) return WebVpnPortalLandingAction.HANDOFF
        if (!hasWebVpnTicket) return WebVpnPortalLandingAction.IGNORE
        return if (hasForwardedIntoVpnJw) {
            WebVpnPortalLandingAction.HANDOFF
        } else {
            WebVpnPortalLandingAction.FORWARD_TO_PROXIED_JW
        }
    }

    /** 判断 URL 是否是统一认证因 service 参数丢失而落入的已登录个人中心/融合门户页（此时 CASTGC 已生效，可立即交还原生引擎签票）。 */
    fun isAuthenticatedCasFallbackUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val lower = raw.lowercase(java.util.Locale.US)
        if (isMfaUrl(lower) || lower.contains("/authserver/login") || lower.contains("/cas/login") || lower.contains("/logout")) {
            return false
        }
        val host = extractHostLower(raw)
        if (host == "authserver.gdou.edu.cn" || (host == "webvpn.gdou.edu.cn" && lower.contains("/authserver/"))) {
            return lower.contains("/authserver/index.do") ||
                lower.contains("/authserver/personalinfo") ||
                lower.contains("/authserver/account")
        }
        if (host == "i.gdou.edu.cn" || host == "ehall.gdou.edu.cn") {
            return !lower.contains("/login")
        }
        return false
    }

    /** 切回目标通道后，忽略上一条被中断通道延迟送达的主框架网络错误。 */
    fun isStaleChannelError(useOffCampus: Boolean, requestUrl: String?): Boolean {
        val host = extractHostLower(requestUrl)
        if (host.isEmpty()) return false
        return if (useOffCampus) {
            host == "jw.gdou.edu.cn"
        } else {
            host == "wfw.gdou.edu.cn" || host == "webvpn.gdou.edu.cn"
        }
    }

    /** 综合 URL、页面标题、错误状态与 DOM 探测结果，准确判定当前教务页是否已登录。 */
    fun resolveJwLoginState(
        url: String?,
        pageTitle: String?,
        pageErrorMsg: String?,
        domConfirmedLoggedIn: Boolean
    ): Boolean {
        if (!pageErrorMsg.isNullOrBlank()) return false
        val lower = url.orEmpty().lowercase(java.util.Locale.US)
        val titleLower = pageTitle.orEmpty().lowercase(java.util.Locale.US)
        // 必须按 scheme 的 host 精确判断，不能对完整 URL 做子串匹配（?next=jw.gdou.edu.cn 会被误判为已登录）
        val host = extractHostLower(url.orEmpty())
        val onJwProxy = host == "jw.gdou.edu.cn" ||
            host == "wfw.gdou.edu.cn" ||
            (host == "webvpn.gdou.edu.cn" && lower.contains("/https/${WEBVPN_JW_HEX.lowercase()}"))
        if (!onJwProxy) return false
        if (
            isMfaUrl(lower) ||
            lower.contains("auth_error") ||
            lower.contains("authserver.") ||
            lower.contains("/authserver/") ||
            lower.contains("sso.") ||
            lower.contains("/cas/login") ||
            lower.contains("/wengine-vpn/")
        ) {
            return false
        }
        if (
            titleLower.contains("无法打开") ||
            titleLower.contains("无法访问") ||
            titleLower.contains("拒绝访问") ||
            titleLower.contains("出错") ||
            titleLower.contains("500") ||
            titleLower.contains("502") ||
            titleLower.contains("503") ||
            titleLower.contains("504") ||
            titleLower.contains("bad gateway") ||
            titleLower.contains("service unavailable") ||
            titleLower.contains("gateway time") ||
            titleLower.contains("error") ||
            titleLower.contains("统一身份认证") ||
            titleLower.contains("web vpn") ||
            titleLower.contains("webvpn") ||
            titleLower.contains("多因子") ||
            titleLower.contains("正在跳转") ||
            titleLower.contains("访问被拒绝") ||
            titleLower.contains("登录") ||
            titleLower.contains("login")
        ) {
            return false
        }
        if (isUrlOnPortalLoginPath(lower) || isBareJwEntryUrl(lower)) {
            return domConfirmedLoggedIn
        }
        return true
    }

    // ==================== 第 11 轮 N2/N3：WebSheet 纯判定 ====================

    /** URL 是否属于 WebVPN 网关自身页面（精确 host，排除 `/https|http/<hex>/...` 反代正方页面）。 */
    fun isWebVpnGatewayOwnPage(url: String?): Boolean = LoginTruthPolicy.isWebVpnGatewayOwnPage(url)

    /** URL 是否就是 WebVPN 网关自身的 `/wengine-vpn/denied|failed` 拒绝页。 */
    fun isWebVpnGatewayDeniedUrl(url: String?): Boolean =
        LoginTruthPolicy.isWebVpnGatewayOwnPage(url) && LoginTruthPolicy.isWebVpnGatewayDeniedPath(url)

    /**
     * N2：WebSheet 红卡是否应展示。
     * 只有 WebVPN 网关自身页面（非 `/https/<hex>/...` 代理正方路径）且证据为：
     * - 网关 `/wengine-vpn/denied|failed` 路径；或
     * - 网关非代理页可见「未在本地用户库注册」的 DOM 结果（domWebVpnDenied）；或
     * - 网关非代理页标题「访问被拒绝」。
     * 代理下的正方模块权限页（“没有权限访问该资源/您没有权限访问该资源”）永远不置红卡。
     */
    fun isWebSheetWebVpnDenied(
        url: String?,
        pageTitle: String?,
        pageErrorMsg: String?,
        domWebVpnDenied: Boolean
    ): Boolean {
        if (!pageErrorMsg.isNullOrBlank()) return false
        if (!LoginTruthPolicy.isWebVpnGatewayOwnPage(url)) return false
        if (LoginTruthPolicy.isWebVpnGatewayDeniedPath(url)) return true
        if (domWebVpnDenied) return true
        return pageTitle.orEmpty().contains("访问被拒绝")
    }

    // F2（Critic A）：白名单只保留明确已登录门户首页专属标题，且必须整标题精确匹配；
    // 删除会被模块页/权限页/错误页复用的「学生课表查询/学生成绩查询/空教室查询/考试信息查询/选课学分」等模块名。
    private val CONFIRMED_JW_PORTAL_HOME_TITLES = setOf("教学管理信息服务平台")
    private val CONFIRMED_JW_PORTAL_HOME_PATHS = setOf("/xtgl/index_initmenu.html")
    private val PORTAL_TITLE_WS_RE = Regex("""\s+""")

    /**
     * 门户首页专属标题（正向证据之一）。仅整标题（折叠空白后）精确等于已知门户首页标题才为 true；
     * 模块名（如“学生成绩查询”“空教室查询”）或带错误后缀的标题一律 false。
     */
    fun hasConfirmedJwPortalTitle(pageTitle: String?): Boolean {
        val normalized = pageTitle.orEmpty().replace(PORTAL_TITLE_WS_RE, " ").trim()
        return normalized in CONFIRMED_JW_PORTAL_HOME_TITLES
    }

    /**
     * 门户首页路径（正向证据之二）：支持直连 `/xtgl/index_initMenu.html` 与 WebVPN/WFW 代理前缀
     * （`/https/<hex>/...`、`/http/<hex>/...`、`/https://jw.gdou.edu.cn/...`），其它模块/未知路径均 false。
     */
    fun isConfirmedJwPortalHomeUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val path = try {
            GdouSyncHtmlParser.stripProxyPrefix(LoginTruthPolicy.pathOf(raw))
        } catch (_: Exception) {
            return false
        }
        return path.lowercase(java.util.Locale.US).trimEnd('/') in CONFIRMED_JW_PORTAL_HOME_PATHS
    }

    /**
     * F2/N3：onPageFinished 后的严格交接判定（取代 onPageStarted 仅凭 URL 的提前 HANDOFF）。
     * - 基础安全检查（host、MFA/CAS/authserver 排除、错误/登录标题排除）沿用 [resolveJwLoginState]；
     * - 登录/票据转发路径或仅入口根路径：仍要求 DOM 已确认（domConfirmedLoggedIn=true）；
     * - 其它非登录 URL：
     *   1) DOM 已确认（调用方探针 LOGGED_IN）→ true；
     *   2) 仅当「门户首页路径 + 门户首页专属标题」同时成立 → true（正常已登录 PC/代理门户首页即时交接）；
     *   3) 其余情况（任何模块页、权限/评教拦截/错误页、模块名标题、未知标题）→ false，
     *      由调用方运行 DOM 探针确认，不得仅凭模块名标题或“像教务的 URL”提前关窗。
     */
    fun resolveWebSheetJwLoginState(
        url: String?,
        pageTitle: String?,
        pageErrorMsg: String?,
        domConfirmedLoggedIn: Boolean
    ): Boolean {
        if (!resolveJwLoginState(url, pageTitle, pageErrorMsg, domConfirmedLoggedIn)) return false
        val lower = url.orEmpty().lowercase(java.util.Locale.US)
        if (isUrlOnPortalLoginPath(lower) || isBareJwEntryUrl(lower)) return domConfirmedLoggedIn
        if (domConfirmedLoggedIn) return true
        return isConfirmedJwPortalHomeUrl(url) && hasConfirmedJwPortalTitle(pageTitle)
    }
}
