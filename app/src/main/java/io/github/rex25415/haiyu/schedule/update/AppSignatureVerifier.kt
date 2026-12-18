package io.github.rex25415.haiyu.schedule.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.rex25415.haiyu.schedule.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.Locale

enum class SignatureTrustState {
    VERIFIED_ORIGINAL,
    DEBUG_LOCAL_BUILD,
    THIRD_PARTY_MODIFIED
}

data class SignatureVerificationResult(
    val state: SignatureTrustState,
    val actualSha256: String,
    val shortFingerprint: String
)

internal data class ApkArchiveInspection(
    val packageName: String?,
    val fingerprints: List<String>
)

/**
 * 运行时安装包签名证书验真器：
 * 对比当前 APK 证书 SHA-256 与本项目公开声明的统一发布证书指纹，
 * 防止第三方二次打包植入广告或篡改后冒充原作者发布版本。
 */
object AppSignatureVerifier {

    const val EXPECTED_RELEASE_CERT_SHA256 =
        "9d7c62e6a8b6099970964d7ff8cf6918c82422d2b37985523f40517898ec26ce"

    fun evaluateFingerprints(
        actualFingerprints: List<String>,
        isDebugBuild: Boolean
    ): SignatureVerificationResult {
        val normalized = normalizeFingerprints(actualFingerprints)
        val primary = normalized.firstOrNull().orEmpty()
        val short = formatShortFingerprint(primary)

        val state = when {
            normalized.any { it.equals(EXPECTED_RELEASE_CERT_SHA256, ignoreCase = true) } ->
                SignatureTrustState.VERIFIED_ORIGINAL
            isDebugBuild ->
                SignatureTrustState.DEBUG_LOCAL_BUILD
            else ->
                SignatureTrustState.THIRD_PARTY_MODIFIED
        }
        return SignatureVerificationResult(
            state = state,
            actualSha256 = primary,
            shortFingerprint = short
        )
    }

    /**
     * 判定“即将安装的更新包”是否可信：
     * - 正式版只接受内置发布证书；
     * - Debug 构建允许与当前已安装 Debug 应用同证书的本地构建包（不会接受任意 Debug 签名）；
     * - 空证书、未知证书一律拒绝，不沿用 `evaluateFingerprints` 对空列表也返回 Debug 的宽松语义。
     */
    internal fun evaluateDownloadedApkFingerprints(
        archiveFingerprints: List<String>,
        isDebugBuild: Boolean,
        installedFingerprints: List<String>
    ): SignatureVerificationResult {
        val archive = normalizeFingerprints(archiveFingerprints)
        val installed = normalizeFingerprints(installedFingerprints).toSet()
        val state = when {
            archive.isEmpty() -> SignatureTrustState.THIRD_PARTY_MODIFIED
            archive.any { it.equals(EXPECTED_RELEASE_CERT_SHA256, ignoreCase = true) } ->
                SignatureTrustState.VERIFIED_ORIGINAL
            isDebugBuild && installed.isNotEmpty() && archive.any { it in installed } ->
                SignatureTrustState.DEBUG_LOCAL_BUILD
            else -> SignatureTrustState.THIRD_PARTY_MODIFIED
        }
        val primary = archive.firstOrNull().orEmpty()
        return SignatureVerificationResult(
            state = state,
            actualSha256 = primary,
            shortFingerprint = formatShortFingerprint(primary)
        )
    }

    fun formatShortFingerprint(sha256: String): String {
        val clean = sha256.replace(":", "").trim().uppercase(Locale.US)
        if (clean.length < 16) return clean.ifBlank { "未知" }
        return "${clean.take(8)}…${clean.takeLast(8)}"
    }

    internal fun currentPackageFingerprints(context: Context): List<String> {
        val fingerprints = mutableListOf<String>()
        try {
            val pm = context.packageManager
            val pkg = context.packageName
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(pkg, flags)
            fingerprints.addAll(fingerprintsFromPackageInfo(info))
        } catch (_: Exception) {
        }
        return fingerprints
    }

    /**
     * 读取待安装 APK 的包名与签名证书；不执行安装，仅用 PackageManager 解析归档。
     * 返回 null 表示文件损坏、不是合法 APK 或系统无法解析其签名。
     */
    internal fun inspectApkArchive(context: Context, apkFile: File): ApkArchiveInspection? {
        if (!apkFile.isFile || apkFile.length() <= 0L) return null
        return try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val info: PackageInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return null
            ApkArchiveInspection(
                packageName = info.packageName,
                fingerprints = fingerprintsFromPackageInfo(info)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun verifyCurrentApp(context: Context): SignatureVerificationResult {
        return evaluateFingerprints(currentPackageFingerprints(context), BuildConfig.DEBUG)
    }

    private fun fingerprintsFromPackageInfo(info: PackageInfo): List<String> {
        val fingerprints = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            val sigs = when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
            sigs?.forEach { sig -> fingerprints.add(sha256Hex(sig.toByteArray())) }
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.forEach { sig -> fingerprints.add(sha256Hex(sig.toByteArray())) }
        }
        return fingerprints
    }

    private fun normalizeFingerprints(values: List<String>): List<String> {
        return values
            .map { it.replace(":", "").trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
