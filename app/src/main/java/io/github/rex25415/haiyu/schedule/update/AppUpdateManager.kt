package io.github.rex25415.haiyu.schedule.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.rex25415.haiyu.schedule.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val expectedSha256: String? = null,
    val mirrorPrefixes: List<String> = emptyList()
)

/**
 * P2-3：用户已点「忽略此版本」时，后续**自动**检查不得再把该版本呈现为可用更新
 * （不点亮设置红点、更新大卡或弹窗）；**手动**「检查新版本」始终展示（用户主动询问）。
 */
internal fun shouldPresentUpdate(release: AppReleaseInfo, ignoredVersion: String, manual: Boolean): Boolean =
    manual || release.versionName != ignoredVersion

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckResult
    data class UpToDate(val latestVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

data class ApkDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val routeLabel: String = ""
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
}

data class ApkDownloadRoute(
    val label: String,
    val url: String,
    val requiresSha256: Boolean
)

sealed interface ApkDownloadResult {
    data class Success(val file: File, val sha256Verified: Boolean) : ApkDownloadResult
    data class Error(val message: String) : ApkDownloadResult
}

sealed interface ApkInstallerLaunchResult {
    data object Started : ApkInstallerLaunchResult
    data class Rejected(val message: String) : ApkInstallerLaunchResult
}

internal data class ApkArchiveTrustResult(
    val trusted: Boolean,
    val message: String
)

/**
 * 基于公开 GitHub Releases 的纯净应用内自更新管理器：
 * 1. 零统计、零设备上报，仅请求开源仓库公开接口；
 * 2. 支持校园网出口同 IP 防限流自动降级（API 限流时自动改走 Releases 重定向探测）；
 * 3. 下载完成后自动校验 SHA-256 完整性，并通过系统 FileProvider 触发保留数据的覆盖升级。
 */
object AppUpdateManager {

    const val REPO_OWNER = "rex25415"
    const val REPO_NAME = "gdou-haiyu-schedule"
    const val REPO_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val ISSUES_URL = "$REPO_WEB_URL/issues"
    const val ISSUES_NEW_URL = "$REPO_WEB_URL/issues/new/choose"
    const val BUG_REPORT_BASE_URL = "$REPO_WEB_URL/issues/new?template=bug_report.yml"
    const val FEATURE_REQUEST_URL = "$REPO_WEB_URL/issues/new?template=feature_request.yml"
    // 面向非 GitHub 普通同学的国内低门槛反馈槽位（填入真实链接/群号/邮箱后自动在弹窗展示；留空则自动隐藏，绝不展示无效链接）
    const val FEEDBACK_SURVEY_URL = ""
    const val FEEDBACK_QQ_GROUP_NUMBER = "1137896636"
    const val FEEDBACK_QQ_GROUP_JOIN_URL = ""
    const val FEEDBACK_EMAIL = ""
    const val DOWNLOAD_PAGE_URL = "https://$REPO_OWNER.github.io/$REPO_NAME/"
    const val LATEST_RELEASE_WEB_URL = "$REPO_WEB_URL/releases/latest"
    const val PRIMARY_MIRROR_PREFIX = "https://gh-proxy.com/"
    private const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val RELEASES_LIST_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=8"
    private const val RAW_LATEST_MANIFEST_URL = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/main/docs/latest.json"
    private const val PAGES_LATEST_MANIFEST_URL = "${DOWNLOAD_PAGE_URL}latest.json"
    private val RELEASE_DOWNLOAD_PATH_PREFIX = "/$REPO_OWNER/$REPO_NAME/releases/download/"
    private val TRUSTED_MIRROR_HOSTS = setOf(
        "gh-proxy.com",
        "edgeone.gh-proxy.org",
        "gh-proxy.org",
        "cdn.gh-proxy.org",
        "gh.ddlc.top",
        "ghproxy.net",
        // 保留旧域供历史清单/测试兼容解析，不再作为默认首选线路（2026-12-25 本机实测 SSL 握手失败）
        "ghfast.top"
    )
    private const val MAX_METADATA_BYTES = 1024 * 1024 // 1 MiB
    private val ALLOWED_API_HOSTS = setOf("api.github.com")
    private val ALLOWED_MANIFEST_HOSTS = setOf("$REPO_OWNER.github.io", "github.com") + TRUSTED_MIRROR_HOSTS
    private val ALLOWED_APK_HOSTS = setOf("github.com") + TRUSTED_MIRROR_HOSTS

    private const val GITHUB_USER_CONTENT_SUFFIX = ".githubusercontent.com"
    private val DNS_LABEL_RE = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

    internal fun isAllowedGitHubUserContentHost(host: String): Boolean {
        val h = host.lowercase(Locale.US).trimEnd('.')
        if (!h.endsWith(GITHUB_USER_CONTENT_SUFFIX) || h.length <= GITHUB_USER_CONTENT_SUFFIX.length) {
            return false
        }
        val labels = h.removeSuffix(GITHUB_USER_CONTENT_SUFFIX).split('.')
        return labels.isNotEmpty() && labels.all { DNS_LABEL_RE.matches(it) }
    }

    internal fun isAllowedUpdateUrl(rawUrl: String, allowedHostPredicate: (String) -> Boolean): Boolean {
        val text = rawUrl.trim()
        if (text.isEmpty()) return false
        return try {
            val uri = URI(text)
            val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port == 443) &&
                host.isNotEmpty() &&
                allowedHostPredicate(host)
        } catch (_: Exception) {
            false
        }
    }

    internal fun isAllowedApiHost(host: String): Boolean =
        host.lowercase(Locale.US).trimEnd('.') in ALLOWED_API_HOSTS

    internal fun isAllowedManifestHost(host: String): Boolean {
        val h = host.lowercase(Locale.US).trimEnd('.')
        return h in ALLOWED_MANIFEST_HOSTS || isAllowedGitHubUserContentHost(h)
    }

    internal fun isAllowedApkDownloadHost(host: String): Boolean {
        val h = host.lowercase(Locale.US).trimEnd('.')
        return h in ALLOWED_APK_HOSTS || isAllowedGitHubUserContentHost(h)
    }

    internal fun readTextCapped(input: InputStream, maxBytes: Int = MAX_METADATA_BYTES): String {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        input.use { stream ->
            while (true) {
                val n = stream.read(buf)
                if (n == -1) break
                total += n
                if (total > maxBytes) {
                    throw IOException("响应内容超过上限（${maxBytes / 1024} KB）")
                }
                bos.write(buf, 0, n)
            }
        }
        return bos.toString(Charsets.UTF_8.name())
    }

    // 经本机实测（2026-12-25，v3.10.0 APK 2.54MB 全量 SHA-256 校验通过）优选并跨独立运营方分散的 HTTPS 加速前缀；
    // 仅在具备官方 SHA-256 摘要时启用，校验不通过立即丢弃并回落下一线路 / GitHub 官方源。
    // 注：原首选 ghfast.top 本机实测 SSL 握手失败，已移出默认线路。
    private val VERIFIED_MIRROR_PREFIXES = listOf(
        "国内加速线路 1" to "https://gh-proxy.com/",
        "国内加速线路 2" to "https://edgeone.gh-proxy.org/",
        "国内加速线路 3" to "https://gh.ddlc.top/",
        "国内加速线路 4" to "https://ghproxy.net/"
    )

    // 清单回退按实测延迟排序（gh.ddlc.top 对 raw 返回 429，故不放入清单回退；ghfast.top SSL 失败已移出）
    private val MANIFEST_FALLBACK_URLS = listOf(
        PAGES_LATEST_MANIFEST_URL,
        "https://gh-proxy.org/$RAW_LATEST_MANIFEST_URL",
        "https://cdn.gh-proxy.org/$RAW_LATEST_MANIFEST_URL",
        "https://gh-proxy.com/$RAW_LATEST_MANIFEST_URL"
    )

    const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 hours
    /**
     * 更新弹窗展示的 release notes 上限（按行边界截断）：v3.9.x 的说明约 1300–1900 字，
     * 旧上限 900 会在正文中间悄悄砍掉「验证」「如实说明的边界」等整条内容，故放宽到 5000。
     */
    internal const val RELEASE_NOTES_MAX_CHARS = 5000

    /**
     * 只信任本仓库 GitHub Release 的官方 APK 地址：协议、host、端口与下载路径前缀缺一不可。
     * 静态清单或 API 返回的地址不能把用户引到任意站点。
     */
    internal fun isTrustedReleaseDownloadUrl(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        return try {
            val uri = URI(text)
            val host = uri.host?.lowercase(Locale.US)
            val path = uri.rawPath.orEmpty()
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.rawUserInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                (uri.port == -1 || uri.port == 443) &&
                host == "github.com" &&
                path.startsWith(RELEASE_DOWNLOAD_PATH_PREFIX) &&
                !path.contains("..")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 规范化受信任的国内加速前缀：仅允许固定 HTTPS host、默认端口且不带路径/查询。
     * 未知 host、http 降级、带路径或 userinfo 的条目都会被丢弃。
     */
    internal fun normalizeTrustedMirrorPrefix(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return try {
            val uri = URI(text)
            val host = uri.host?.lowercase(Locale.US) ?: return null
            val path = uri.rawPath.orEmpty()
            val valid = uri.scheme.equals("https", ignoreCase = true) &&
                host in TRUSTED_MIRROR_HOSTS &&
                (uri.port == -1 || uri.port == 443) &&
                uri.rawUserInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                (path.isEmpty() || path == "/")
            if (valid) "https://$host/" else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 生成安全的多线路下载候选列表（纯函数，便于单元测试）：
     * - 当存在官方 SHA-256 摘要时，优先走国内加速线路并严格校验 SHA-256，失败自动回落 GitHub 官方源；
     * - 当不存在 SHA-256 摘要时，为确保零篡改风险，仅直连 GitHub 官方源，不经任何镜像。
     */
    fun buildDownloadRoutes(release: AppReleaseInfo): List<ApkDownloadRoute> {
        val officialUrl = release.apkDownloadUrl.trim()
        if (!isTrustedReleaseDownloadUrl(officialUrl)) return emptyList()
        val hasSha = !release.expectedSha256.isNullOrBlank()
        val routes = mutableListOf<ApkDownloadRoute>()
        if (hasSha) {
            val effectiveMirrors = if (release.mirrorPrefixes.isNotEmpty()) {
                release.mirrorPrefixes.mapNotNull(::normalizeTrustedMirrorPrefix).distinct().mapIndexed { idx, normalized ->
                    val defaultLabel = VERIFIED_MIRROR_PREFIXES.firstOrNull { it.second == normalized }?.first
                        ?: "国内加速线路 ${idx + 1}"
                    defaultLabel to normalized
                }
            } else {
                VERIFIED_MIRROR_PREFIXES
            }
            effectiveMirrors.forEach { (label, prefix) ->
                routes.add(ApkDownloadRoute(label = label, url = "$prefix$officialUrl", requiresSha256 = true))
            }
        }
        routes.add(ApkDownloadRoute(label = "GitHub 官方源", url = officialUrl, requiresSha256 = hasSha))
        return routes
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val sha256Regex = Regex("(?i)\\b([a-f0-9]{64})\\b")

    /**
     * 规范化版本号（去除前缀 v/V 及构建后缀），按语义化数字段逐位比较
     */
    fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    fun parseVersionParts(raw: String): List<Int> {
        val cleaned = normalizeVersion(raw)
        if (cleaned.isEmpty()) return emptyList()
        return cleaned.split('.').mapNotNull { part ->
            val digits = part.takeWhile { it.isDigit() }
            digits.toIntOrNull()
        }
    }

    private fun extractPrereleaseTag(raw: String): String? {
        val noBuild = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+').trim()
        val dashIdx = noBuild.indexOf('-')
        if (dashIdx < 0) return null
        return noBuild.substring(dashIdx + 1).trim().takeIf { it.isNotEmpty() }
    }

    private fun comparePrereleaseTags(remotePre: String?, currentPre: String?): Int {
        if (remotePre == null && currentPre == null) return 0
        if (remotePre == null) return 1 // Stable > Pre-release for same X.Y.Z
        if (currentPre == null) return -1
        val aParts = remotePre.split('.', '-')
        val bParts = currentPre.split('.', '-')
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val a = aParts.getOrNull(i) ?: return -1
            val b = bParts.getOrNull(i) ?: return 1
            val aNum = a.toIntOrNull()
            val bNum = b.toIntOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // SemVer: numeric identifiers have lower precedence than non-numeric
                bNum != null -> 1
                else -> a.compareTo(b, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remote = parseVersionParts(remoteVersion)
        val current = parseVersionParts(currentVersion)
        if (remote.isEmpty() || current.isEmpty()) return false
        val maxLen = maxOf(remote.size, current.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return comparePrereleaseTags(
            extractPrereleaseTag(remoteVersion),
            extractPrereleaseTag(currentVersion)
        ) > 0
    }

    private fun parseReleaseObject(root: JsonObject): AppReleaseInfo? {
        val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tagName.isEmpty()) return null
        val coreVer = normalizeVersion(tagName)
        if (coreVer.isEmpty()) return null
        val preTag = extractPrereleaseTag(tagName)
        val versionName = if (preTag != null) "$coreVer-$preTag" else coreVer
        val title = root["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "海屿空间 v$versionName" }
        val body = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { "$REPO_WEB_URL/releases/tag/$tagName" }

        val assets: JsonArray? = root["assets"]?.jsonArray
        var apkUrl = ""
        var apkName = "HaiyuSchedule-GDOU-v$versionName.apk"
        var apkSize = 0L
        var apiDigestSha256: String? = null

        if (assets != null) {
            for (el in assets) {
                val obj = el.jsonObject
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val url = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (name.endsWith(".apk", ignoreCase = true) && isTrustedReleaseDownloadUrl(url)) {
                    apkName = name
                    apkUrl = url
                    apkSize = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    val digest = obj["digest"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (digest.startsWith("sha256:", ignoreCase = true)) {
                        val candidate = digest.substringAfter(':').trim().lowercase(Locale.US)
                        if (candidate.length == 64 && candidate.all { it in '0'..'9' || it in 'a'..'f' }) {
                            apiDigestSha256 = candidate
                        }
                    }
                    break
                }
            }
        }

        if (apkUrl.isBlank()) {
            apkUrl = "$REPO_WEB_URL/releases/download/$tagName/$apkName"
        }
        if (!isTrustedReleaseDownloadUrl(apkUrl)) return null

        val bodySha256 = if (apiDigestSha256 == null) {
            sha256Regex.find(body)?.groupValues?.get(1)?.lowercase(Locale.US)
        } else {
            null
        }

        return AppReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            title = title,
            releaseNotes = cleanReleaseNotes(body),
            htmlUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize,
            expectedSha256 = apiDigestSha256 ?: bodySha256
        )
    }

    /**
     * 解析 GitHub Releases API 返回 JSON（纯函数，便于单元测试）
     */
    fun parseReleaseJson(rawJson: String): AppReleaseInfo? {
        return try {
            parseReleaseObject(json.parseToJsonElement(rawJson).jsonObject)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 解析 GitHub `/releases` 列表 JSON：自动过滤 draft 草稿，并按是否订阅 Beta 选择首个匹配版本。
     */
    internal fun parseLatestReleaseFromListJson(
        rawJson: String,
        includePrerelease: Boolean
    ): AppReleaseInfo? {
        return try {
            val arr = json.parseToJsonElement(rawJson).jsonArray
            var best: AppReleaseInfo? = null
            for (element in arr) {
                val obj = element.jsonObject
                val isDraft = obj["draft"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                if (isDraft) continue
                val isPre = obj["prerelease"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                if (!includePrerelease && isPre) continue
                val candidate = parseReleaseObject(obj) ?: continue
                if (best == null || isNewerVersion(candidate.versionName, best.versionName)) {
                    best = candidate
                }
            }
            best
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 解析托管在 docs/latest.json 的静态版本清单（用于国内 5G / 校园网免 VPN 容灾检查）
     */
    fun parseStaticManifestJson(rawJson: String): AppReleaseInfo? {
        return try {
            val root: JsonObject = json.parseToJsonElement(rawJson).jsonObject
            val tagName = root["tagName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val versionName = root["versionName"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.ifBlank { normalizeVersion(tagName) }
                ?: normalizeVersion(tagName)
            if (versionName.isEmpty()) return null
            val finalTag = tagName.ifBlank { "v$versionName" }
            val title = root["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "海屿空间 v$versionName" }
            val notes = root["releaseNotes"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val htmlUrl = root["htmlUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "$REPO_WEB_URL/releases/tag/$finalTag" }
            val apkName = root["apkFileName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "HaiyuSchedule-GDOU-v$versionName.apk" }
            val apkUrl = root["apkDownloadUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "$REPO_WEB_URL/releases/download/$finalTag/$apkName" }
            val apkSize = root["apkSizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L
            val sha = root["expectedSha256"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.US)
                ?.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } }
                ?: return null
            if (!isTrustedReleaseDownloadUrl(apkUrl)) return null
            val dynamicMirrors = try {
                root["mirrorPrefixes"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                    ?.mapNotNull(::normalizeTrustedMirrorPrefix)
                    ?.distinct()
                    .orEmpty()
            } catch (_: Exception) {
                emptyList()
            }

            AppReleaseInfo(
                tagName = finalTag,
                versionName = versionName,
                title = title,
                releaseNotes = cleanReleaseNotes(notes),
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                expectedSha256 = sha,
                mirrorPrefixes = dynamicMirrors
            )
        } catch (_: Exception) {
            null
        }
    }

    fun friendlyNetworkError(e: Throwable?): String {
        val msg = e?.message.orEmpty()
        return when {
            msg.contains("Unable to resolve host", ignoreCase = true) ||
                e is java.net.UnknownHostException -> "当前网络 DNS 无法解析该域名"
            msg.contains("timed out", ignoreCase = true) ||
                e is java.net.SocketTimeoutException -> "连接超时"
            msg.contains("Connection reset", ignoreCase = true) ||
                msg.contains("unexpected end of stream", ignoreCase = true) -> "连接被网络中断"
            msg.contains("SSL", ignoreCase = true) -> "HTTPS 握手异常"
            else -> "网络连接不稳定"
        }
    }

    private fun truncateAtLineBoundary(text: String, maxChars: Int = 900): String {
        if (text.length <= maxChars) return text
        val result = StringBuilder()
        for (line in text.lines()) {
            val nextLen = if (result.isEmpty()) line.length else result.length + 1 + line.length
            if (nextLen > maxChars) {
                if (result.isEmpty()) {
                    return text.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
                }
                break
            }
            if (result.isNotEmpty()) result.append('\n')
            result.append(line)
        }
        return result.toString().trimEnd()
    }

    internal fun cleanReleaseNotes(raw: String): String {
        if (raw.isBlank()) return "优化体验并修复已知问题，建议更新到最新版本。"
        val normalized = raw.replace("\r\n", "\n")
        val scopedText = run {
            val startTag = "<!-- APP_NOTES_START -->"
            val endTag = "<!-- APP_NOTES_END -->"
            val sIdx = normalized.indexOf(startTag)
            val eIdx = if (sIdx >= 0) normalized.indexOf(endTag, sIdx + startTag.length) else -1
            if (sIdx >= 0 && eIdx > sIdx) {
                normalized.substring(sIdx + startTag.length, eIdx)
            } else {
                normalized
            }
        }

        val keptLines = mutableListOf<String>()
        for (line in scopedText.lines()) {
            val t = line.trim()
            if (t == "---" ||
                t == "***" ||
                t == "___" ||
                t.startsWith("### 文件校验") ||
                t.startsWith("### 📦") ||
                t.startsWith("## 📦") ||
                t.contains("安装与校验信息")
            ) {
                break
            }
            if (t.startsWith("SHA-256", ignoreCase = true) ||
                t.startsWith("- SHA-256", ignoreCase = true) ||
                t.startsWith("- 文件名") ||
                t.startsWith("- 包名") ||
                t.contains("中文极速下载主页") ||
                t.contains("点击下方") ||
                t.contains("若你已安装") ||
                t.startsWith("## 🌊 海屿课表") ||
                t.startsWith("## 🌊 海屿空间")
            ) {
                continue
            }
            keptLines += line
                .replace(Regex("^#{1,4}\\s*"), "")
                .replace(Regex("\\[([^\\]]+)]\\(https?://[^)]+\\)"), "$1")
                .replace("**", "")
                .replace("`", "")
                // Markdown 列表项统一成「• 」：弹窗是纯文本 Text，不再把原始 "- " 连字符直接露给用户。
                .replace(Regex("^\\s*[-*+]\\s+"), "• ")
                .trimEnd()
        }

        val collapsed = keptLines
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        val cleaned = truncateAtLineBoundary(collapsed, maxChars = RELEASE_NOTES_MAX_CHARS)
        return cleaned.ifBlank { "优化体验并修复已知问题，建议更新到最新版本。" }
    }

    private fun fetchGitHubApiText(apiUrl: String, currentVersion: String): Pair<Int, String?> {
        val conn = openFollowingRedirects(
            initialUrl = apiUrl,
            maxHops = 4,
            allowedUrlPredicate = { url -> isAllowedUpdateUrl(url, ::isAllowedApiHost) },
            connectTimeoutMs = 5500,
            readTimeoutMs = 7000,
            accept = "application/vnd.github+json",
            userAgent = "HaiyuSchedule-Android/$currentVersion"
        )
        return try {
            val code = conn.responseCode
            val text = if (code == HttpURLConnection.HTTP_OK) {
                if (conn.contentLengthLong > MAX_METADATA_BYTES) {
                    throw IOException("响应内容超过上限（${MAX_METADATA_BYTES / 1024} KB）")
                }
                readTextCapped(conn.inputStream, MAX_METADATA_BYTES)
            } else null
            code to text
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 检查最新 Release：
     * 1. 若开启 Beta 预览通道，先查 GitHub Releases 列表（支持 Pre-release）；否则查正式版 `/releases/latest`；
     * 2. 若国内 5G/校园网遇到 DNS 或 API 限流，自动按序走 GitHub Pages / 国内镜像拉取 docs/latest.json（含完整 SHA-256 摘要）；
     * 3. 兜底走 /releases/latest 重定向探测。
     */
    suspend fun checkLatestRelease(
        currentVersion: String,
        includePrerelease: Boolean = false
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        var lastError: String? = null
        // 1a. Optional Beta channel probe (/releases?per_page=8 includes pre-releases)
        if (includePrerelease) {
            try {
                val (code, text) = fetchGitHubApiText(RELEASES_LIST_API_URL, currentVersion)
                if (code == HttpURLConnection.HTTP_OK && text != null) {
                    val parsed = parseLatestReleaseFromListJson(text, includePrerelease = true)
                    if (parsed != null) {
                        return@withContext if (isNewerVersion(parsed.versionName, currentVersion)) {
                            UpdateCheckResult.UpdateAvailable(parsed)
                        } else {
                            UpdateCheckResult.UpToDate(parsed.versionName)
                        }
                    }
                    lastError = "版本列表解析失败"
                } else {
                    lastError = "官方接口返回 HTTP $code"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = friendlyNetworkError(e)
            }
        }

        // 1b. Official GitHub Latest Release API
        try {
            val (code, text) = fetchGitHubApiText(LATEST_RELEASE_API_URL, currentVersion)
            if (code == HttpURLConnection.HTTP_OK && text != null) {
                val parsed = parseReleaseJson(text)
                if (parsed != null) {
                    return@withContext if (isNewerVersion(parsed.versionName, currentVersion)) {
                        UpdateCheckResult.UpdateAvailable(parsed)
                    } else {
                        UpdateCheckResult.UpToDate(parsed.versionName)
                    }
                }
                lastError = "版本信息解析失败"
            } else {
                lastError = "官方接口返回 HTTP $code"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = friendlyNetworkError(e)
        }

        // 2. Zero-VPN China 5G failover: GitHub Pages + domestic accelerated raw latest.json (carries exact SHA-256!)
        for (manifestUrl in MANIFEST_FALLBACK_URLS) {
            try {
                val conn = openFollowingRedirects(
                    initialUrl = manifestUrl,
                    maxHops = 4,
                    allowedUrlPredicate = { url -> isAllowedUpdateUrl(url, ::isAllowedManifestHost) }
                )
                try {
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        if (conn.contentLengthLong > MAX_METADATA_BYTES) {
                            throw IOException("响应内容超过上限（${MAX_METADATA_BYTES / 1024} KB）")
                        }
                        val text = readTextCapped(conn.inputStream, MAX_METADATA_BYTES)
                        val parsed = parseStaticManifestJson(text)
                        if (parsed != null) {
                            return@withContext if (isNewerVersion(parsed.versionName, currentVersion)) {
                                UpdateCheckResult.UpdateAvailable(parsed)
                            } else {
                                UpdateCheckResult.UpToDate(parsed.versionName)
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = friendlyNetworkError(e)
            }
        }

        // 3. Final fallback: probe /releases/latest redirect
        try {
            val redirectConn = (URL(LATEST_RELEASE_WEB_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = false
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "HaiyuSchedule-Android/$currentVersion")
            }
            try {
                val loc = redirectConn.getHeaderField("Location").orEmpty()
                val tag = loc.substringAfter("/releases/tag/", "").substringBefore('?').substringBefore('#').trim()
                if (tag.isNotBlank()) {
                    val ver = normalizeVersion(tag)
                    val fileName = "HaiyuSchedule-GDOU-v$ver.apk"
                    val fallbackRelease = AppReleaseInfo(
                        tagName = tag,
                        versionName = ver,
                        title = "海屿空间 v$ver",
                        releaseNotes = "检测到新版本 v$ver，建议立即更新以获取最新功能与体验优化。",
                        htmlUrl = "$REPO_WEB_URL/releases/tag/$tag",
                        apkDownloadUrl = "$REPO_WEB_URL/releases/download/$tag/$fileName",
                        apkFileName = fileName,
                        apkSizeBytes = 0L,
                        expectedSha256 = null
                    )
                    return@withContext if (isNewerVersion(ver, currentVersion)) {
                        UpdateCheckResult.UpdateAvailable(fallbackRelease)
                    } else {
                        UpdateCheckResult.UpToDate(ver)
                    }
                }
            } finally {
                redirectConn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        UpdateCheckResult.Error(
            "检查更新失败（${lastError ?: "网络异常"}），可稍后重试或点下方下载主页获取新版"
        )
    }

    /**
     * 在应用专属缓存目录下载更新包，带实时进度回调与 SHA-256 校验
     */
    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (ApkDownloadProgress) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = release.apkFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "HaiyuSchedule-v${release.versionName}.apk" }
        val targetFile = File(updateDir, safeName)

        // Reuse already downloaded verified APK if present
        if (targetFile.exists() && targetFile.length() > 100_000L) {
            val expected = release.expectedSha256
            if (expected == null || sha256OfFile(targetFile).equals(expected, ignoreCase = true)) {
                val archiveCheck = verifyDownloadedApk(context, targetFile)
                if (archiveCheck.trusted) {
                    if (!isActive) throw CancellationException("下载已取消")
                    onProgress(ApkDownloadProgress(targetFile.length(), targetFile.length()))
                    return@withContext ApkDownloadResult.Success(targetFile, sha256Verified = expected != null)
                }
                // 缓存包签名不可信：删除后重新下载，最终仍以验签结果为准。
                targetFile.delete()
            } else {
                targetFile.delete()
            }
        }

        val routes = buildDownloadRoutes(release)
        if (routes.isEmpty()) {
            return@withContext ApkDownloadResult.Error("未找到可用的安装包下载地址，请打开下载主页获取")
        }

        var lastError = "网络连接不稳定"
        for (route in routes) {
            if (!isActive) throw CancellationException("下载已取消")
            // 每次线路尝试使用唯一临时文件：旧任务（可能阻塞在 input.read）晚到的清理只能删自己的 .part，
            // 不会 unlink 新任务正在写入的临时文件；成功后仍按原逻辑重命名到同一个最终 APK 路径。
            val partFile = File(updateDir, newApkPartFileName(safeName))
            onProgress(ApkDownloadProgress(0L, release.apkSizeBytes, route.label))
            try {
                val conn = openFollowingRedirects(
                    initialUrl = route.url,
                    allowedUrlPredicate = { url -> isAllowedUpdateUrl(url, ::isAllowedApkDownloadHost) }
                )
                try {
                    val code = conn.responseCode
                    if (code != HttpURLConnection.HTTP_OK) {
                        lastError = "${route.label} 返回 HTTP $code"
                        continue
                    }
                    val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
                    if (contentType.contains("text/html")) {
                        lastError = "${route.label} 返回异常网页内容"
                        continue
                    }
                    if (!isActive) throw CancellationException("下载已取消")
                    val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                    var downloaded = 0L
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(16 * 1024)
                    var lastEmit = 0L

                    conn.inputStream.use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                if (!isActive) {
                                    throw CancellationException("下载已取消")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || downloaded == contentLength) {
                                    lastEmit = now
                                    onProgress(ApkDownloadProgress(downloaded, contentLength, route.label))
                                }
                            }
                            output.flush()
                        }
                    }

                    // 末次阻塞 read 可能恰好读到 EOF 后取消才生效：在落盘/改名/验签前再检查一次，
                    // 避免已取消的旧任务完成旧下载并改名覆盖新任务正在使用的目标文件。
                    if (!isActive) throw CancellationException("下载已取消")

                    if (downloaded < 100_000L) {
                        lastError = "${route.label} 文件大小异常"
                        continue
                    }

                    val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    val expected = release.expectedSha256
                    if (route.requiresSha256 && (expected == null || !actualSha256.equals(expected, ignoreCase = true))) {
                        lastError = "${route.label} SHA-256 校验未通过，已自动切换下一线路"
                        continue
                    }

                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                    }
                    val archiveCheck = verifyDownloadedApk(context, targetFile)
                    if (!archiveCheck.trusted) {
                        targetFile.delete()
                        return@withContext ApkDownloadResult.Error(archiveCheck.message)
                    }
                    onProgress(ApkDownloadProgress(downloaded, maxOf(downloaded, contentLength), route.label))
                    return@withContext ApkDownloadResult.Success(targetFile, sha256Verified = expected != null)
                } finally {
                    conn.disconnect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "${route.label}失败（${friendlyNetworkError(e)}）"
            } finally {
                // 只清理本次线路尝试自己的唯一临时文件；已成功 rename 到最终文件时该路径已不存在，delete 无副作用。
                partFile.delete()
            }
        }

        if (!isActive) throw CancellationException("下载已取消")
        ApkDownloadResult.Error("全部下载线路均未成功（$lastError），建议点击下方「下载主页」在浏览器中下载")
    }

    internal fun openFollowingRedirects(
        initialUrl: String,
        maxHops: Int = 6,
        allowedUrlPredicate: (String) -> Boolean = { url -> isAllowedUpdateUrl(url, ::isAllowedApkDownloadHost) },
        connectTimeoutMs: Int = 12000,
        readTimeoutMs: Int = 25000,
        accept: String? = null,
        userAgent: String = "HaiyuSchedule-Android"
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(maxHops) {
            if (!allowedUrlPredicate(currentUrl)) {
                throw SecurityException("拦截了不受信任的更新地址")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                if (!accept.isNullOrBlank()) {
                    setRequestProperty("Accept", accept)
                }
                setRequestProperty("User-Agent", userAgent)
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) throw IllegalStateException("无效的重定向地址")
                currentUrl = URL(URL(currentUrl), next).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("下载跳转次数过多")
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun canInstallPackages(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 在拉起系统安装器前确认：包名必须是本应用，签名必须是内置发布证书；
     * Debug 构建仅额外允许“与当前已安装 Debug 应用同证书”的本地构建包。
     */
    internal fun verifyDownloadedApk(context: Context, apkFile: File): ApkArchiveTrustResult {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return ApkArchiveTrustResult(false, "安装包文件不存在或为空，请重新下载")
        }
        val archive = AppSignatureVerifier.inspectApkArchive(context, apkFile)
            ?: return ApkArchiveTrustResult(false, "无法读取安装包签名信息，安装包可能已损坏，已阻止安装；请重新下载")
        if (archive.packageName.isNullOrBlank()) {
            return ApkArchiveTrustResult(false, "无法读取安装包包名，已阻止安装；请重新下载")
        }
        if (archive.packageName != context.packageName) {
            return ApkArchiveTrustResult(false, "安装包包名与本应用不一致，已阻止安装")
        }
        val trust = AppSignatureVerifier.evaluateDownloadedApkFingerprints(
            archiveFingerprints = archive.fingerprints,
            isDebugBuild = BuildConfig.DEBUG,
            installedFingerprints = AppSignatureVerifier.currentPackageFingerprints(context)
        )
        return when (trust.state) {
            SignatureTrustState.VERIFIED_ORIGINAL,
            SignatureTrustState.DEBUG_LOCAL_BUILD -> ApkArchiveTrustResult(true, "")
            SignatureTrustState.THIRD_PARTY_MODIFIED -> {
                val detail = if (trust.actualSha256.isBlank()) {
                    "安装包缺少有效签名"
                } else {
                    "安装包签名证书 ${trust.shortFingerprint} 不是海屿空间发布证书"
                }
                ApkArchiveTrustResult(false, "$detail，已阻止安装；请重新从官方渠道下载")
            }
        }
    }

    /**
     * 验签通过后才调起系统安装包界面执行覆盖升级；任何拒绝都带明确原因返回给 UI。
     */
    fun launchApkInstaller(context: Context, apkFile: File): ApkInstallerLaunchResult {
        if (!apkFile.exists()) {
            return ApkInstallerLaunchResult.Rejected("安装包文件不存在，请重新下载")
        }
        if (!canInstallPackages(context)) {
            return ApkInstallerLaunchResult.Rejected("尚未允许海屿空间安装未知应用，请开启权限后重试")
        }
        val archiveCheck = verifyDownloadedApk(context, apkFile)
        if (!archiveCheck.trusted) {
            return ApkInstallerLaunchResult.Rejected(archiveCheck.message)
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            ApkInstallerLaunchResult.Started
        } catch (e: Exception) {
            ApkInstallerLaunchResult.Rejected("调起系统安装器失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    fun openUrlInBrowser(context: Context, url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 调起系统原生分享面板（微信 / QQ / 系统分享纯文本）
     */
    fun sharePlainText(context: Context, chooserTitle: String, text: String): Boolean {
        return try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 生成克制、实用的同学分享文案与免翻下载链接（零广告感）
     */
    fun buildAppShareText(includeBrowserTip: Boolean = true): String {
        val base = "平时用「海屿空间」查广海课表和空教室还挺顺手，纯本地开源没广告也不用开校园网，安卓可以直接装：\n" +
            "下载页：$DOWNLOAD_PAGE_URL"
        return if (includeBrowserTip) {
            "$base\n（微信可能会拦截 github 网页，请复制网址到手机自带浏览器打开；用 QQ 或直接收 .apk 安装包会更顺畅）"
        } else {
            base
        }
    }

    /**
     * 为同班课表分享码附加友好的下载引导尾注（文案中避免出现大括号，保证各版本均可提取原始 JSON 分享码）
     */
    fun wrapShareCodeForClassmate(shareCode: String, includeDownloadHint: Boolean = true): String {
        val cleanCode = shareCode.trim()
        if (!includeDownloadHint || cleanCode.isBlank()) return cleanCode
        return buildString {
            appendLine("我用「海屿空间」导出了同班课表，全选整条消息复制，进 App「同班分享码」就能直接导入课表和作息。")
            appendLine("安卓开源下载页：$DOWNLOAD_PAGE_URL")
            append(cleanCode)
        }
    }

    /**
     * 直接把本机已安装的 APK 拷贝为干净文件名后通过系统分享发送给同学（QQ/互传/微信面对面秒装，免网页下载）
     */
    fun shareInstalledApk(context: Context, versionName: String): Boolean {
        return try {
            val appInfo = context.applicationInfo
            val sourcePath = appInfo.publicSourceDir?.takeIf { it.isNotBlank() } ?: appInfo.sourceDir
            val sourceFile = sourcePath?.let(::File)?.takeIf { it.exists() && it.canRead() } ?: return false
            val cleanVer = normalizeVersion(versionName).ifBlank {
                io.github.rex25415.haiyu.schedule.BuildConfig.VERSION_NAME
            }
            val shareDir = File(context.cacheDir, "share_apk").apply { mkdirs() }
            val targetName = "海屿空间-v$cleanVer.apk"
            shareDir.listFiles()?.forEach { old ->
                if (old.name != targetName) old.delete()
            }
            val destFile = File(shareDir, targetName)
            if (!destFile.exists() || destFile.length() != sourceFile.length()) {
                sourceFile.inputStream().use { input ->
                    FileOutputStream(destFile).use { output -> input.copyTo(output) }
                }
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, targetName)
                clipData = android.content.ClipData.newRawUri("海屿空间安装包", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "直接传「$targetName」安装包给同学").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 构造指定版本的国内高速直链（优先复用已知官方 Release APK 链接）
     */
    fun buildMirrorApkUrl(versionName: String, officialApkUrl: String? = null): String {
        val cleanVer = normalizeVersion(versionName).ifBlank {
            io.github.rex25415.haiyu.schedule.BuildConfig.VERSION_NAME
        }
        val official = officialApkUrl?.trim().orEmpty().ifBlank {
            "$REPO_WEB_URL/releases/download/v$cleanVer/HaiyuSchedule-GDOU-v$cleanVer.apk"
        }
        return if (official.startsWith("https://github.com/", ignoreCase = true)) {
            "$PRIMARY_MIRROR_PREFIX$official"
        } else {
            official
        }
    }

    /**
     * 生成纯脱敏排障环境信息（严格不含学号、姓名、课程、成绩等任何个人隐私）
     */
    fun buildDiagnosticInfo(
        versionName: String,
        versionCode: Int,
        androidRelease: String,
        sdkInt: Int,
        campusLabel: String,
        densityLabel: String,
        darkModeLabel: String,
        deviceModel: String = "",
        channelLabel: String = "",
        recentSyncBrief: String? = null
    ): String {
        return buildString {
            append("海屿空间 v$versionName (build $versionCode) | Android $androidRelease (API $sdkInt)")
            if (deviceModel.isNotBlank()) append(" | 机型：${deviceModel.trim()}")
            append(" | 校区：$campusLabel")
            if (channelLabel.isNotBlank()) append(" | 通道：${channelLabel.trim()}")
            append(" | 课表密度：$densityLabel | 外观：$darkModeLabel")
            val cleanSync = recentSyncBrief?.trim().orEmpty()
            if (cleanSync.isNotEmpty()) append(" | 最近同步：$cleanSync")
        }
    }

    /**
     * 构造带自动预填参数的 GitHub Bug 反馈直达链接（精确对应 .github/ISSUE_TEMPLATE/bug_report.yml 的 env/campus 字段）。
     */
    fun buildBugReportUrl(diagnosticInfo: String, campusLabel: String): String {
        val mappedCampus = when {
            campusLabel.contains("湖光") -> "湖光主校区"
            campusLabel.contains("海滨") -> "海滨校区"
            campusLabel.contains("阳江") -> "阳江校区"
            else -> "其他 / 不涉及校区"
        }
        val encEnv = URLEncoder.encode(diagnosticInfo.trim().take(360), Charsets.UTF_8.name())
        val encCampus = URLEncoder.encode(mappedCampus, Charsets.UTF_8.name())
        return "$BUG_REPORT_BASE_URL&env=$encEnv&campus=$encCampus"
    }

    /**
     * 生成标准化纯脱敏反馈模板（一键复制到 QQ 群 / 微信 / 腾讯问卷 / 邮件均清晰规范）。
     */
    fun buildFeedbackTemplate(diagnosticInfo: String): String {
        return buildString {
            appendLine("【海屿空间问题反馈 / 建议】")
            appendLine("环境信息：${diagnosticInfo.trim()}")
            appendLine("问题现象 / 建议描述：（请简述在哪一页、点了什么，可附打码截图）")
        }
    }

    /**
     * 尝试唤起系统邮件 App 并预填收件人、主题与脱敏环境模板。
     */
    fun openEmailFeedback(context: Context, email: String, versionName: String, templateBody: String): Boolean {
        val target = email.trim()
        if (target.isEmpty()) return false
        return try {
            val subject = URLEncoder.encode("海屿空间反馈 v${normalizeVersion(versionName)}", Charsets.UTF_8.name())
            val body = URLEncoder.encode(templateBody, Charsets.UTF_8.name())
            val uri = Uri.parse("mailto:$target?subject=$subject&body=$body")
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 优先通过加群链接或手机 QQ 协议打开交流群，失败返回 false 以便自动回退为复制群号。
     */
    fun openQqGroup(context: Context, groupNumber: String, joinUrl: String = ""): Boolean {
        val cleanUrl = joinUrl.trim()
        if (cleanUrl.startsWith("https://", ignoreCase = true) || cleanUrl.startsWith("http://", ignoreCase = true)) {
            if (openUrlInBrowser(context, cleanUrl)) return true
        }
        val cleanNum = groupNumber.trim().filter(Char::isDigit)
        if (cleanNum.isEmpty()) return false
        return try {
            val qqUri = Uri.parse(
                "mqqapi://card/show_pslcard?src_type=internal&version=1&uin=$cleanNum&card_type=group&source=qrcode"
            )
            val intent = Intent(Intent.ACTION_VIEW, qqUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 升级完成后自动清理旧缓存安装包，不占手机空间
     */
    fun cleanupCachedApks(context: Context, currentVersion: String) {
        try {
            val dir = File(context.cacheDir, "updates")
            if (!dir.exists()) return
            dir.listFiles()?.forEach { f ->
                val verMatch = Regex("v?(\\d+\\.\\d+(?:\\.\\d+)?)").find(f.name)
                val fileVer = verMatch?.groupValues?.get(1)
                if (f.name.endsWith(".part") || fileVer == null || !isNewerVersion(fileVer, currentVersion)) {
                    f.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.2f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
    }
}
