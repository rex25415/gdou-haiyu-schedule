package io.github.rex25415.haiyu.schedule.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

@Serializable
data class CampusNoticeItem(
    val title: String,
    val date: String,
    val url: String,
    val categoryLabel: String = "教务通知"
)

@Serializable
data class CampusCalendarEntry(
    val title: String,
    val publishDate: String,
    val articleUrl: String,
    val sheetImageUrl: String = ""
)

@Serializable
data class CampusOfficialFeed(
    val notices: List<CampusNoticeItem> = emptyList(),
    val latestCalendar: CampusCalendarEntry? = null,
    val fetchedAtMillis: Long = 0L,
    val fromCache: Boolean = false
)

@Serializable
data class CampusContactEntry(
    val department: String,
    val person: String = "",
    val phone: String,
    val location: String = "",
    val group: String = "学院"
)

@Serializable
data class CampusGuideEntry(
    val title: String,
    val date: String = "",
    val url: String,
    val category: String = "办事指南"
)

@Serializable
data class CampusDirectoryFeed(
    val contacts: List<CampusContactEntry> = emptyList(),
    val guides: List<CampusGuideEntry> = emptyList(),
    val fetchedAtMillis: Long = 0L,
    val fromCache: Boolean = false
)

/**
 * 合并一次教务部抓取结果（纯函数，便于 JVM 单测）。
 *
 * `fetchedAtMillis` 的语义是「最近一次确实抓到公告的时间」：
 * - 本次抓到了公告（非空）：滚动刷新为 `nowMs`，保持原有 15 分钟新鲜语义；
 * - 本次公告抓取失败/为空、只刷新了校历：回退 `existing.notices` 时必须原样保留旧公告的
 *   `fetchedAtMillis`，绝不能盖上 `nowMs` 冒充刚抓取的新鲜公告（否则 [OfficialFeedLoader]
 *   会在 15 分钟内跳过重抓，把旧公告当新数据展示）；同时置 `fromCache = true` 供调用方识别。
 */
internal fun mergeOfficialFeed(
    existing: CampusOfficialFeed?,
    notices: List<CampusNoticeItem>,
    latestCalendar: CampusCalendarEntry?,
    nowMs: Long
): CampusOfficialFeed {
    if (notices.isNotEmpty()) {
        return CampusOfficialFeed(
            notices = notices,
            latestCalendar = latestCalendar,
            fetchedAtMillis = nowMs,
            fromCache = false
        )
    }
    val fallbackNotices = existing?.notices.orEmpty()
    return CampusOfficialFeed(
        notices = fallbackNotices,
        latestCalendar = latestCalendar,
        fetchedAtMillis = existing?.fetchedAtMillis ?: 0L,
        fromCache = fallbackNotices.isNotEmpty()
    )
}

data class OfficialPortalLink(
    val id: String,
    val title: String,
    val subtitle: String,
    val url: String
)

/**
 * 广东海洋大学官方公开资讯与门户速达服务（`jwc.gdou.edu.cn` 为公开站点，无需教务登录/WebVPN 权限）。
 * Strictly read-only public HTTPS requests with local TTL + SharedPreferences fallback cache.
 */
object CampusOfficialService {

    const val URL_SCHOOL_HOME = "https://www.gdou.edu.cn/"
    const val URL_JWC_HOME = "https://jwc.gdou.edu.cn/"
    const val URL_JWC_NOTICES = "https://jwc.gdou.edu.cn/jwdt/jwtz.htm"
    const val URL_JWC_CALENDAR = "https://jwc.gdou.edu.cn/jwdt/xl.htm"
    const val URL_JWC_CONTACTS_JWB = "https://jwc.gdou.edu.cn/jgsz/jwblxfs.htm"
    const val URL_JWC_CONTACTS_COLLEGES = "https://jwc.gdou.edu.cn/jgsz/gjxdwlxfs.htm"
    const val URL_JWC_GUIDE_EXAMS = "https://jwc.gdou.edu.cn/bszn/ksglk.htm"
    const val URL_JWC_GUIDE_ACADEMIC = "https://jwc.gdou.edu.cn/bszn/jwk.htm"
    const val URL_JWC_CURRICULUM = "https://jwc.gdou.edu.cn/zysz/pyfa.htm"
    const val URL_ONE_STOP = "https://i.gdou.edu.cn/"
    const val URL_LOGISTICS = "https://zhhq.gdou.edu.cn/"
    const val URL_CHAOXING = "https://gdhydx.fanya.chaoxing.com/portal"
    const val URL_LIBRARY = "https://lib.gdou.edu.cn/"
    const val URL_WEBVPN = "https://webvpn.gdou.edu.cn/"

    val OFFICIAL_PORTALS = listOf(
        OfficialPortalLink(
            id = "calendar",
            title = "官方校历表",
            subtitle = "学年起止/放假周",
            url = URL_JWC_CALENDAR
        ),
        OfficialPortalLink(
            id = "one_stop",
            title = "一网通办",
            subtitle = "校内综合服务门户",
            url = URL_ONE_STOP
        ),
        OfficialPortalLink(
            id = "logistics",
            title = "智慧后勤",
            subtitle = "宿管报修/生活服务",
            url = URL_LOGISTICS
        ),
        OfficialPortalLink(
            id = "chaoxing",
            title = "学习通课程",
            subtitle = "广海在线教学平台",
            url = URL_CHAOXING
        ),
        OfficialPortalLink(
            id = "library",
            title = "馆藏图书",
            subtitle = "书目检索与资源",
            url = URL_LIBRARY
        ),
        OfficialPortalLink(
            id = "webvpn",
            title = "校外 VPN",
            subtitle = "校外访内网学术库",
            url = URL_WEBVPN
        )
    )

    private const val PREF_NAME = "haiyu_campus_official_cache"
    private const val KEY_FEED_JSON = "cached_feed_v2"
    private const val KEY_DIRECTORY_JSON = "cached_directory_v1"
    internal const val CACHE_TTL_MS = 15 * 60 * 1000L
    internal const val DIRECTORY_CACHE_TTL_MS = 24 * 60 * 60 * 1000L
    internal const val MAX_FEED_BYTES = 2 * 1024 * 1024
    internal const val MAX_REDIRECT_HOPS = 4

    private val feedJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var memoryFeed: CampusOfficialFeed? = null

    @Volatile
    private var memoryDirectory: CampusDirectoryFeed? = null

    /**
     * 抓取器专用作用域：并发单飞的在途抓取挂在这里，不随某个 Compose/调用方协程取消而取消，
     * 其它等待者可共享同一个结果；进程存活期间有效。
     */
    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val feedLoader = OfficialFeedLoader(
        scope = loaderScope,
        nowMs = { System.currentTimeMillis() },
        ttlMs = CACHE_TTL_MS,
        fetchFeed = { existing, saveCached -> fetchFeedFromNetwork(existing, saveCached) }
    )

    private val ANCHOR_NOTICE_RE = Regex(
        """<a\b[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val SPAN_DATE_RE = Regex("""<span[^>]*>\s*(\d{4}[-/]\d{1,2}[-/]\d{1,2})\s*</span>""", RegexOption.IGNORE_CASE)
    private val EM_TITLE_RE = Regex("""<em[^>]*>(.*?)</em>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DATE_TEXT_RE = Regex("""\b(\d{4}[-/]\d{1,2}[-/]\d{1,2})\b""")
    private val HTML_TAG_RE = Regex("""<[^>]+>""")
    private val WHITESPACE_RE = Regex("""[\s\u200B\uFEFF]+""")
    private val IMG_SRC_RE = Regex("""<img[^>]+src=["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val TABLE_TR_RE = Regex("""<tr[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val TABLE_CELL_RE = Regex("""<t[dh][^>]*>([\s\S]*?)</t[dh]>""", RegexOption.IGNORE_CASE)
    private val PHONE_DIGIT_RE = Regex("""\d{6,}""")
    private val NOTICE_CAT_EXAM_RE = Regex("考核|考试|考场|巡查|重考|补考|四、?六级|等级考|监考")
    private val NOTICE_CAT_COURSE_RE = Regex("选课|预选|任选|公选|辅修|重修|退选|改选")
    private val NOTICE_CAT_GRADE_RE = Regex("成绩|绩点|学籍|转专业|毕业|学位|核对")
    private val NOTICE_CAT_CALENDAR_RE = Regex("校历|放假|调休|停课")

    fun loadCachedFeed(context: Context): CampusOfficialFeed? {
        memoryFeed?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_FEED_JSON, null).orEmpty()
            if (raw.isBlank()) null
            else feedJson.decodeFromString(CampusOfficialFeed.serializer(), raw).copy(fromCache = true).also {
                memoryFeed = it
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 只读内存里已预热的缓存，不读盘、不触发网络；可在 Compose 组合期安全调用。 */
    fun peekMemoryFeed(): CampusOfficialFeed? = memoryFeed

    /** 在 IO 线程读取磁盘缓存（不触发网络）；供面板在冷启动预热尚未完成时异步补齐。 */
    suspend fun loadCachedFeedOffMain(context: Context): CampusOfficialFeed? =
        withContext(Dispatchers.IO) {
            try {
                loadCachedFeed(context.applicationContext)
            } catch (_: Exception) {
                null
            }
        }

    private fun saveCachedFeed(context: Context, feed: CampusOfficialFeed) {
        memoryFeed = feed
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            prefs.edit { putString(KEY_FEED_JSON, feedJson.encodeToString(feed)) }
        } catch (_: Exception) {
        }
    }

    /** 冷启动 IO 预取：把 SharedPreferences 里的缓存公告解码进内存，避免面板首次打开时在组合期读盘解码。 */
    suspend fun prewarmCache(context: Context) {
        loadCachedFeedOffMain(context)
    }

    fun peekMemoryDirectory(): CampusDirectoryFeed? = memoryDirectory

    private fun loadCachedDirectory(context: Context): CampusDirectoryFeed? {
        memoryDirectory?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_DIRECTORY_JSON, null).orEmpty()
            if (raw.isBlank()) null
            else feedJson.decodeFromString(CampusDirectoryFeed.serializer(), raw).copy(fromCache = true).also {
                memoryDirectory = it
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveCachedDirectory(context: Context, directory: CampusDirectoryFeed) {
        memoryDirectory = directory
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            prefs.edit { putString(KEY_DIRECTORY_JSON, feedJson.encodeToString(directory)) }
        } catch (_: Exception) {
        }
    }

    /**
     * 拉取教务部/各学院办公联系方式与办事指南/培养方案（完全公开只读 HTTPS，免登录，24 小时本地缓存）。
     */
    suspend fun fetchCampusDirectory(
        context: Context,
        forceRefresh: Boolean = false
    ): Result<CampusDirectoryFeed> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val existing = loadCachedDirectory(appContext)
        val now = System.currentTimeMillis()
        if (!forceRefresh && existing != null &&
            (existing.contacts.isNotEmpty() || existing.guides.isNotEmpty()) &&
            existing.fetchedAtMillis in 1..now &&
            now - existing.fetchedAtMillis < DIRECTORY_CACHE_TTL_MS
        ) {
            return@withContext Result.success(existing)
        }
        try {
            val (jwbContacts, collegeContacts, examGuides, academicGuides, curriculumGuides) = coroutineScope {
                val d1 = async { fetchHtml(URL_JWC_CONTACTS_JWB)?.let { parseJwcContactsTable(it, "教务部") }.orEmpty() }
                val d2 = async { fetchHtml(URL_JWC_CONTACTS_COLLEGES)?.let { parseJwcContactsTable(it, "学院") }.orEmpty() }
                val d3 = async { fetchHtml(URL_JWC_GUIDE_EXAMS)?.let { parseJwcGuideList(it, URL_JWC_GUIDE_EXAMS, "考试/成绩") }.orEmpty() }
                val d4 = async { fetchHtml(URL_JWC_GUIDE_ACADEMIC)?.let { parseJwcGuideList(it, URL_JWC_GUIDE_ACADEMIC, "教务/学籍") }.orEmpty() }
                val d5 = async { fetchHtml(URL_JWC_CURRICULUM)?.let { parseJwcGuideList(it, URL_JWC_CURRICULUM, "培养方案") }.orEmpty() }
                DirectoryFetchBundle(d1.await(), d2.await(), d3.await(), d4.await(), d5.await())
            }
            val contacts = collegeContacts + jwbContacts
            val guides = (curriculumGuides.take(8) + examGuides.take(10) + academicGuides.take(12))
                .distinctBy { it.url }
            if (contacts.isEmpty() && guides.isEmpty()) {
                return@withContext if (existing != null) {
                    Result.success(existing.copy(fromCache = true))
                } else {
                    Result.failure(IllegalStateException("暂未获取到教务部联系方式与办事指南，请检查网络后重试"))
                }
            }
            val fresh = CampusDirectoryFeed(
                contacts = contacts.ifEmpty { existing?.contacts.orEmpty() },
                guides = guides.ifEmpty { existing?.guides.orEmpty() },
                fetchedAtMillis = now,
                fromCache = false
            )
            saveCachedDirectory(appContext, fresh)
            Result.success(fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (existing != null) Result.success(existing.copy(fromCache = true))
            else Result.failure(e)
        }
    }

    private data class DirectoryFetchBundle(
        val jwb: List<CampusContactEntry>,
        val colleges: List<CampusContactEntry>,
        val examGuides: List<CampusGuideEntry>,
        val academicGuides: List<CampusGuideEntry>,
        val curriculumGuides: List<CampusGuideEntry>
    )

    internal fun parseJwcContactsTable(html: String, group: String): List<CampusContactEntry> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<CampusContactEntry>()
        val seen = HashSet<String>()
        for (tr in TABLE_TR_RE.findAll(html)) {
            val cells = TABLE_CELL_RE.findAll(tr.groupValues[1])
                .map { cleanHtmlText(it.groupValues[1]) }
                .filter { it.isNotEmpty() }
                .toList()
            if (cells.size < 2) continue
            val first = cells[0]
            if (first.contains("科室及职务") || first.replace(" ", "") == "学院" || cells.any { it.contains("办公电话") }) {
                continue
            }
            val entry = if (cells.size >= 4 && PHONE_DIGIT_RE.containsMatchIn(cells[2])) {
                CampusContactEntry(
                    department = first,
                    person = cells[1],
                    phone = cells[2],
                    location = cells[3],
                    group = group
                )
            } else if (cells.size >= 3 && PHONE_DIGIT_RE.containsMatchIn(cells[1])) {
                CampusContactEntry(
                    department = first,
                    person = "",
                    phone = cells[1],
                    location = cells[2],
                    group = group
                )
            } else if (PHONE_DIGIT_RE.containsMatchIn(cells[1])) {
                CampusContactEntry(
                    department = first,
                    person = "",
                    phone = cells[1],
                    location = "",
                    group = group
                )
            } else {
                null
            }
            if (entry != null && seen.add("${entry.group}|${entry.department}|${entry.person}|${entry.phone}")) {
                out.add(entry)
            }
        }
        return out
    }

    internal fun parseJwcGuideList(
        html: String,
        baseUrl: String,
        category: String
    ): List<CampusGuideEntry> {
        return parseJwcNoticeList(html, baseUrl).map { item ->
            CampusGuideEntry(
                title = item.title,
                date = item.date,
                url = item.url,
                category = category
            )
        }
    }

    /**
     * 拉取教务部公告与校历：并发调用单飞（共享同一个在途请求），带 15 分钟内存/磁盘缓存。
     * 网络抓取在独立作用域执行，调用方（如面板关闭）被取消不会取消共享请求，也不会让等待者拿不到结果。
     */
    suspend fun fetchOfficialFeed(
        context: Context,
        forceRefresh: Boolean = false
    ): Result<CampusOfficialFeed> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val existing = loadCachedFeed(appContext)
        feedLoader.load(
            existing = existing,
            forceRefresh = forceRefresh,
            saveCached = { feed -> saveCachedFeed(appContext, feed) }
        )
    }

    /**
     * 真正的网络抓取 + 解析 + 缓存写入；只由 [OfficialFeedLoader] 的单飞任务调用。
     * 保留原有语义：通知列表与校历列表并发抓取；任一失败/为空时尽量回退到已有缓存。
     */
    private suspend fun fetchFeedFromNetwork(
        existing: CampusOfficialFeed?,
        saveCached: (CampusOfficialFeed) -> Unit
    ): Result<CampusOfficialFeed> {
        return try {
            val (notices, calEntry) = coroutineScope {
                val noticesDeferred = async {
                    fetchHtml(URL_JWC_NOTICES)?.let { html ->
                        parseJwcNoticeList(html, URL_JWC_NOTICES)
                    }.orEmpty()
                }
                val calendarDeferred = async {
                    fetchHtml(URL_JWC_CALENDAR)?.let { html ->
                        parseJwcCalendarEntries(html, URL_JWC_CALENDAR).firstOrNull()
                    }
                }
                noticesDeferred.await() to calendarDeferred.await()
            }

            val enrichedCal = if (calEntry != null) {
                val sheetImg = fetchHtml(calEntry.articleUrl)?.let { articleHtml ->
                    parseCalendarSheetImageUrl(articleHtml, calEntry.articleUrl)
                }.orEmpty()
                calEntry.copy(sheetImageUrl = sheetImg)
            } else {
                existing?.latestCalendar
            }

            if (notices.isEmpty() && enrichedCal == null) {
                return if (existing != null && existing.notices.isNotEmpty()) {
                    Result.success(existing.copy(fromCache = true))
                } else {
                    Result.failure(IllegalStateException("暂未获取到教务部最新公告，请检查网络连接后重试"))
                }
            }

            // 公告为空时回退旧公告，但保留旧公告时间戳（不能把旧公告冒充成刚刚抓取的新鲜数据）。
            val freshFeed = mergeOfficialFeed(
                existing = existing,
                notices = notices,
                latestCalendar = enrichedCal,
                nowMs = System.currentTimeMillis()
            )
            saveCached(freshFeed)
            Result.success(freshFeed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (existing != null && existing.notices.isNotEmpty()) {
                Result.success(existing.copy(fromCache = true))
            } else {
                Result.failure(e)
            }
        }
    }

    /**
     * 手动逐跳跟随重定向：
     * - `instanceFollowRedirects=false`，每一跳在发起连接前都用 [isTrustedFeedUrl]（默认）校验为
     *   HTTPS 的 gdou.edu.cn 或其子域，避免被 302 引到站外；
     * - 响应体超过 [MAX_FEED_BYTES]（或 Content-Length 已声明超限）视为失败，返回 null；
     * - 重定向最多 [MAX_REDIRECT_HOPS] 跳，超过视为失败。
     */
    private fun fetchHtml(urlStr: String): String? = fetchHtmlWithPolicy(urlStr)

    internal fun fetchHtmlWithPolicy(
        urlStr: String,
        maxBytes: Int = MAX_FEED_BYTES,
        maxRedirectHops: Int = MAX_REDIRECT_HOPS,
        isAllowedUrl: (String) -> Boolean = { url -> isTrustedFeedUrl(url) }
    ): String? {
        var currentUrl: URL = try {
            URL(urlStr.trim())
        } catch (_: Exception) {
            return null
        }
        var hops = 0
        while (true) {
            if (!isAllowedUrl(currentUrl.toString())) return null
            var conn: HttpURLConnection? = null
            try {
                conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 6000
                    readTimeout = 7000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) HaiyuSchedule")
                    setRequestProperty("Accept", "text/html,application/xhtml+xml")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank()) return null
                    if (hops >= maxRedirectHops) return null
                    hops++
                    currentUrl = try {
                        URL(currentUrl, location.trim())
                    } catch (_: Exception) {
                        return null
                    }
                    continue
                }
                if (code !in 200..299) return null
                val declaredLength = conn.contentLengthLong
                if (declaredLength > maxBytes) return null
                val body = readBodyCapped(conn.inputStream, maxBytes) ?: return null
                return body.toString(Charsets.UTF_8)
            } catch (_: Exception) {
                return null
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun readBodyCapped(input: InputStream, maxBytes: Int): ByteArray? {
        val limit = maxBytes.coerceAtLeast(0)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        input.use { stream ->
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (out.size() + read > limit) return null
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    /** 抓取/重定向默认白名单：仅 HTTPS 的 gdou.edu.cn 或其子域。 */
    internal fun isTrustedFeedUrl(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return false
        return try {
            val uri = URI(text)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
            val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
            scheme == "https" && (host == "gdou.edu.cn" || host.endsWith(".gdou.edu.cn"))
        } catch (_: Exception) {
            false
        }
    }

    internal fun parseJwcNoticeList(
        html: String,
        baseUrl: String = URL_JWC_NOTICES
    ): List<CampusNoticeItem> {
        if (html.isBlank()) return emptyList()
        val out = ArrayList<CampusNoticeItem>()
        val seenUrls = HashSet<String>()

        for (match in ANCHOR_NOTICE_RE.findAll(html)) {
            val rawHref = match.groupValues[1].trim()
            if (!rawHref.contains("info/") && !rawHref.endsWith(".htm", ignoreCase = true)) continue
            val resolvedUrl = resolveTrustedGdouHttpsUrl(baseUrl, rawHref) ?: continue
            if (!resolvedUrl.contains("/info/")) continue

            val innerHtml = match.groupValues[2]
            val contextStart = (match.range.first - 180).coerceAtLeast(0)
            val preSnippet = html.substring(contextStart, match.range.first).substringAfterLast("<li")
            val date = SPAN_DATE_RE.find(innerHtml)?.groupValues?.getOrNull(1)?.replace('/', '-')
                ?: DATE_TEXT_RE.find(innerHtml)?.groupValues?.getOrNull(1)?.replace('/', '-')
                ?: SPAN_DATE_RE.find(preSnippet)?.groupValues?.getOrNull(1)?.replace('/', '-')
                ?: DATE_TEXT_RE.find(preSnippet)?.groupValues?.getOrNull(1)?.replace('/', '-')
                ?: ""

            val rawTitleHtml = EM_TITLE_RE.find(innerHtml)?.groupValues?.getOrNull(1)
                ?: innerHtml.replace(SPAN_DATE_RE, "")
            val cleanTitle = cleanHtmlText(rawTitleHtml)
            if (cleanTitle.length < 4 || !seenUrls.add(resolvedUrl)) continue

            out.add(
                CampusNoticeItem(
                    title = cleanTitle,
                    date = normalizeDateString(date),
                    url = resolvedUrl,
                    categoryLabel = classifyNoticeCategory(cleanTitle)
                )
            )
        }

        return out
            .withIndex()
            .sortedWith(compareByDescending<IndexedValue<CampusNoticeItem>> { it.value.date }.thenBy { it.index })
            .map { it.value }
            .take(24)
    }

    internal fun parseJwcCalendarEntries(
        html: String,
        baseUrl: String = URL_JWC_CALENDAR
    ): List<CampusCalendarEntry> {
        if (html.isBlank()) return emptyList()
        val entries = ArrayList<CampusCalendarEntry>()
        for (item in parseJwcNoticeList(html, baseUrl)) {
            if (item.title.contains("校历")) {
                entries.add(
                    CampusCalendarEntry(
                        title = item.title,
                        publishDate = item.date,
                        articleUrl = item.url
                    )
                )
            }
        }
        return entries.sortedByDescending { it.publishDate }
    }

    internal fun parseCalendarSheetImageUrl(
        articleHtml: String,
        articleUrl: String = URL_JWC_CALENDAR
    ): String? {
        if (articleHtml.isBlank()) return null
        val candidates = IMG_SRC_RE.findAll(articleHtml)
            .mapNotNull { it.groupValues.getOrNull(1)?.trim() }
            .filter { src ->
                src.contains("virtual_attach_file", ignoreCase = true) ||
                    src.contains("_mediafile", ignoreCase = true) ||
                    src.contains("upload", ignoreCase = true)
            }
            .toList()
        val chosen = candidates.firstOrNull { !it.endsWith("/3.jpg") && !it.endsWith("jwc.png") } ?: return null
        return resolveTrustedGdouHttpsUrl(articleUrl, chosen)
    }

    internal fun classifyNoticeCategory(title: String): String {
        val t = title.trim()
        return when {
            NOTICE_CAT_EXAM_RE.containsMatchIn(t) -> "考试/考核"
            NOTICE_CAT_COURSE_RE.containsMatchIn(t) -> "选课/重修"
            NOTICE_CAT_GRADE_RE.containsMatchIn(t) -> "成绩/学籍"
            NOTICE_CAT_CALENDAR_RE.containsMatchIn(t) -> "校历/调休"
            else -> "教学通知"
        }
    }

    fun isAllowedExternalPortalUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return try {
            val uri = URI(raw)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
            val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
            scheme == "https" && (
                host == "gdou.edu.cn" ||
                    host.endsWith(".gdou.edu.cn") ||
                    host == "gdhydx.fanya.chaoxing.com"
                )
        } catch (_: Exception) {
            false
        }
    }

    internal fun resolveTrustedGdouHttpsUrl(baseUrl: String, href: String): String? {
        val raw = href.trim()
        if (raw.isEmpty() || raw.startsWith("javascript:", ignoreCase = true) || raw.startsWith("#")) {
            return null
        }
        return try {
            val resolved = URI(baseUrl).resolve(raw)
            val host = resolved.host?.lowercase(Locale.US)?.trimEnd('.') ?: return null
            if (host != "gdou.edu.cn" && !host.endsWith(".gdou.edu.cn")) return null
            val scheme = when (resolved.scheme?.lowercase(Locale.US)) {
                "https", "http" -> "https"
                else -> return null
            }
            URI(
                scheme,
                resolved.userInfo,
                host,
                resolved.port,
                resolved.rawPath,
                resolved.rawQuery,
                null
            ).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanHtmlText(raw: String): String {
        val noTags = HTML_TAG_RE.replace(raw, "")
        val decoded = noTags
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
        return WHITESPACE_RE.replace(decoded, " ").trim()
    }

    private fun normalizeDateString(raw: String): String {
        val parts = raw.trim().split('-', '/')
        if (parts.size != 3) return raw.trim()
        val y = parts[0].padStart(4, '0')
        val m = parts[1].padStart(2, '0')
        val d = parts[2].padStart(2, '0')
        return "$y-$m-$d"
    }
}

/**
 * 官方资讯抓取的并发单飞加载器（可注入抓取实现，便于纯 JVM 单测）：
 * - 缓存仍新鲜且非强制刷新时直接返回缓存，不发请求；
 * - 同一时刻只允许一个在途抓取，并发调用共享同一个 Deferred 结果；
 * - 在途任务挂在独立 [scope] 上，某个调用方（如面板被关闭）取消不会影响其它等待者；
 * - 失败时由 [fetchFeed] 自己按既有语义回退已有缓存或返回失败。
 */
internal class OfficialFeedLoader(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    private val ttlMs: Long,
    private val fetchFeed: suspend (CampusOfficialFeed?, (CampusOfficialFeed) -> Unit) -> Result<CampusOfficialFeed>
) {
    private val mutex = Mutex()
    private var inFlight: Deferred<Result<CampusOfficialFeed>>? = null

    suspend fun load(
        existing: CampusOfficialFeed?,
        forceRefresh: Boolean,
        saveCached: (CampusOfficialFeed) -> Unit
    ): Result<CampusOfficialFeed> {
        val now = nowMs()
        val age = existing?.let { now - it.fetchedAtMillis } ?: -1L
        // 与 SYNC-04 同口径：未来时间戳（时钟回拨）不算新鲜，必须重新抓取。
        // fetchedAtMillis 只随「本次确实抓到公告」刷新；公告回退旧缓存时保留旧时间，
        // 因此旧公告过了 15 分钟窗口后这里会重新抓取，而不会被回退写入时的新时间长期跳过。
        if (!forceRefresh && existing != null && existing.notices.isNotEmpty() &&
            age >= 0L && age < ttlMs
        ) {
            return Result.success(existing)
        }
        val job = mutex.withLock {
            val current = inFlight
            if (current != null && current.isActive) {
                current
            } else {
                scope.async { fetchFeed(existing, saveCached) }.also { inFlight = it }
            }
        }
        return job.await()
    }
}
