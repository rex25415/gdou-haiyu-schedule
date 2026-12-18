package io.github.rex25415.haiyu.schedule.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** 加密备份文件第一行的自描述魔数；UTF-8 文本文件即可安全分享。 */
const val ENCRYPTED_BACKUP_HEADER = "HAIYU_BACKUP_ENC_V1"

/** 头与信封 JSON 共同携带的格式版本。 */
const val ENCRYPTED_BACKUP_VERSION = 1

/** 最小密码长度，按 Kotlin `String.length`（UTF-16 Char）计算。 */
const val ENCRYPTED_BACKUP_MIN_PASSWORD_LENGTH = 6

/** 生产环境默认 PBKDF2-HMAC-SHA256 迭代次数。 */
const val ENCRYPTED_BACKUP_DEFAULT_ITERATIONS = 120_000

internal const val ENCRYPTED_BACKUP_SALT_BYTES = 16
internal const val ENCRYPTED_BACKUP_IV_BYTES = 12
internal const val ENCRYPTED_BACKUP_TAG_BITS = 128

// 防止手改信封把导入端拖入无限 KDF；正常生产值 120_000，测试允许较小值。
internal const val ENCRYPTED_BACKUP_MAX_ITERATIONS = 2_000_000

private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
private const val CIPHER_LABEL = "AES-256-GCM"
private const val AES_KEY_BITS = 256
private const val AES_KEY_ALGORITHM = "AES"
private const val GCM_TAG_BYTES = ENCRYPTED_BACKUP_TAG_BITS / 8
private const val PASSWORD_EMPTY_ERROR = "密码不能为空"
private const val PASSWORD_TOO_SHORT_ERROR = "密码至少需要 $ENCRYPTED_BACKUP_MIN_PASSWORD_LENGTH 个字符"
private const val ENCRYPT_FAILED_ERROR = "加密备份失败，请稍后重试"
private const val DECRYPT_FAILED_ERROR = "密码错误或加密备份已损坏"
private const val INVALID_BACKUP_ERROR = "不是有效的海屿空间加密备份"

private val envelopeJson = Json {
    prettyPrint = true
    encodeDefaults = true
    ignoreUnknownKeys = true
}

private val secureRandom = SecureRandom()

@Serializable
private data class EncryptedBackupEnvelope(
    val version: Int,
    val kdf: String,
    val iterations: Int,
    val cipher: String,
    val tagBits: Int,
    val salt: String,
    val iv: String,
    val ciphertext: String
)

/**
 * 判断一段文本是否宣称自己使用海屿空间加密备份容器。
 *
 * 只检查第一行魔数，不解析 JSON、不做解密，永远不会抛异常，适合导入流程在请求密码前快速分流。
 * 明文全量备份是直接以 `{` 开头的 JSON，因此不会被误判为密文。
 */
fun isEncryptedBackup(raw: String): Boolean = splitEncryptedBackupBody(raw) != null

/**
 * 用密码加密整份全量备份纯文本（通常为 UTF-8 JSON）。
 *
 * 输出为 `HAIYU_BACKUP_ENC_V1` 头 + 版本化 JSON 信封；每次调用生成独立随机 16B salt 与 12B IV，
 * 使用 PBKDF2-HMAC-SHA256（120,000 次）派生 256-bit 密钥，再以 AES-256-GCM（128-bit tag）加密。
 * 版本、KDF 参数、salt 与 IV 均被绑定进 AAD，任意头/参数篡改都会导致认证失败。
 *
 * 密码不会写入结果或错误消息；函数只返回内存中的文本，不接触文件、网络或 Android Context。
 */
fun encryptBackup(plainJson: String, password: String): Result<String> {
    val plainBytes = plainJson.toByteArray(Charsets.UTF_8)
    return try {
        encryptBackupPayload(plainBytes, password, ENCRYPTED_BACKUP_DEFAULT_ITERATIONS)
    } finally {
        plainBytes.fill(0)
    }
}

/**
 * 解密 [encryptBackup] 生成的文本，仅返回认证通过且为严格 UTF-8 的原始明文。
 *
 * 错误密码、密文/标签截断、字段篡改、非 UTF-8 明文均返回 [Result.failure]，不抛出认证异常，
 * 且统一提示“密码错误或加密备份已损坏”，避免把密钥/填充/标签细节暴露给调用方。
 */
fun decryptBackup(raw: String, password: String): Result<String> {
    validatePassword(password)?.let { return Result.failure(IllegalArgumentException(it)) }

    val body = splitEncryptedBackupBody(raw)
        ?: return Result.failure(IllegalArgumentException(INVALID_BACKUP_ERROR))
    val envelope = try {
        envelopeJson.decodeFromString(EncryptedBackupEnvelope.serializer(), body)
    } catch (_: Exception) {
        return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    }

    if (!isSupportedEnvelope(envelope)) {
        return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    }

    val salt = decodeBase64(envelope.salt, ENCRYPTED_BACKUP_SALT_BYTES)
        ?: return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    val iv = decodeBase64(envelope.iv, ENCRYPTED_BACKUP_IV_BYTES)
        ?: return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    val ciphertext = decodeBase64(envelope.ciphertext, expectedSize = null)
        ?: return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    if (ciphertext.size < GCM_TAG_BYTES) {
        ciphertext.fill(0)
        return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    }

    val passwordChars = password.toCharArray()
    var keySpec: PBEKeySpec? = null
    var derivedKey: ByteArray? = null
    var plainBytes: ByteArray? = null
    return try {
        keySpec = PBEKeySpec(passwordChars, salt, envelope.iterations, AES_KEY_BITS)
        derivedKey = deriveKey(keySpec)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(derivedKey, AES_KEY_ALGORITHM),
            GCMParameterSpec(ENCRYPTED_BACKUP_TAG_BITS, iv)
        )
        cipher.updateAAD(buildAad(envelope.iterations, salt, iv))
        plainBytes = cipher.doFinal(ciphertext)
        val decoded = decodeStrictUtf8(plainBytes)
            ?: return Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
        Result.success(decoded)
    } catch (_: Exception) {
        Result.failure(IllegalArgumentException(DECRYPT_FAILED_ERROR))
    } finally {
        passwordChars.fill('\u0000')
        keySpec?.clearPassword()
        derivedKey?.fill(0)
        plainBytes?.fill(0)
        ciphertext.fill(0)
    }
}

/**
 * 仅供单测以较小迭代次数构造/回归格式；生产代码必须调用 [encryptBackup]。
 */
internal fun encryptBackupForTest(
    plainJson: String,
    password: String,
    iterations: Int
): Result<String> {
    val plainBytes = plainJson.toByteArray(Charsets.UTF_8)
    return try {
        encryptBackupPayload(plainBytes, password, iterations)
    } finally {
        plainBytes.fill(0)
    }
}

/**
 * 仅供单测构造“密钥认证通过但明文不是 UTF-8”的负面样本；生产代码必须调用 [encryptBackup]。
 */
internal fun encryptBackupBytesForTest(
    plainBytes: ByteArray,
    password: String,
    iterations: Int
): Result<String> = encryptBackupPayload(plainBytes, password, iterations)

private fun encryptBackupPayload(
    plainBytes: ByteArray,
    password: String,
    iterations: Int
): Result<String> {
    validatePassword(password)?.let { return Result.failure(IllegalArgumentException(it)) }
    if (iterations !in 1..ENCRYPTED_BACKUP_MAX_ITERATIONS) {
        return Result.failure(IllegalArgumentException("加密参数无效"))
    }

    val salt = ByteArray(ENCRYPTED_BACKUP_SALT_BYTES)
    val iv = ByteArray(ENCRYPTED_BACKUP_IV_BYTES)
    secureRandom.nextBytes(salt)
    secureRandom.nextBytes(iv)

    val passwordChars = password.toCharArray()
    var keySpec: PBEKeySpec? = null
    var derivedKey: ByteArray? = null
    var ciphertext: ByteArray? = null
    return try {
        keySpec = PBEKeySpec(passwordChars, salt, iterations, AES_KEY_BITS)
        derivedKey = deriveKey(keySpec)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(derivedKey, AES_KEY_ALGORITHM),
            GCMParameterSpec(ENCRYPTED_BACKUP_TAG_BITS, iv)
        )
        cipher.updateAAD(buildAad(iterations, salt, iv))
        ciphertext = cipher.doFinal(plainBytes)
        val envelope = EncryptedBackupEnvelope(
            version = ENCRYPTED_BACKUP_VERSION,
            kdf = KDF_ALGORITHM,
            iterations = iterations,
            cipher = CIPHER_LABEL,
            tagBits = ENCRYPTED_BACKUP_TAG_BITS,
            salt = encodeBase64(salt),
            iv = encodeBase64(iv),
            ciphertext = encodeBase64(ciphertext)
        )
        val encoded = envelopeJson.encodeToString(EncryptedBackupEnvelope.serializer(), envelope)
        Result.success("$ENCRYPTED_BACKUP_HEADER\n$encoded")
    } catch (_: Exception) {
        Result.failure(IllegalStateException(ENCRYPT_FAILED_ERROR))
    } finally {
        passwordChars.fill('\u0000')
        keySpec?.clearPassword()
        derivedKey?.fill(0)
        ciphertext?.fill(0)
    }
}

private fun validatePassword(password: String): String? = when {
    password.isEmpty() -> PASSWORD_EMPTY_ERROR
    password.length < ENCRYPTED_BACKUP_MIN_PASSWORD_LENGTH -> PASSWORD_TOO_SHORT_ERROR
    else -> null
}

private fun deriveKey(keySpec: PBEKeySpec): ByteArray =
    SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(keySpec).encoded

private fun isSupportedEnvelope(envelope: EncryptedBackupEnvelope): Boolean {
    return envelope.version == ENCRYPTED_BACKUP_VERSION &&
        envelope.kdf == KDF_ALGORITHM &&
        envelope.cipher == CIPHER_LABEL &&
        envelope.tagBits == ENCRYPTED_BACKUP_TAG_BITS &&
        envelope.iterations in 1..ENCRYPTED_BACKUP_MAX_ITERATIONS
}

/**
 * 取第一行魔数之后的 JSON 正文；兼容常见文本编辑器可能附加的 UTF-8 BOM 与 CRLF。
 * 注意：只去掉文件头前的 BOM/空白，不修改正文内部任何字节（JSON 解析器自行处理空白）。
 */
private fun splitEncryptedBackupBody(raw: String): String? {
    var text = raw
    if (text.startsWith('\uFEFF')) text = text.substring(1)
    text = text.trimStart()
    if (text.isEmpty()) return null
    val lineEnd = text.indexOfFirst { it == '\r' || it == '\n' }
    if (lineEnd < 0) {
        return if (text.trimEnd() == ENCRYPTED_BACKUP_HEADER) "" else null
    }
    if (text.substring(0, lineEnd).trimEnd() != ENCRYPTED_BACKUP_HEADER) return null
    return text.substring(lineEnd).trimStart('\r', '\n', ' ', '\t')
}

private fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

private fun decodeBase64(value: String, expectedSize: Int?): ByteArray? {
    val decoded = try {
        Base64.getDecoder().decode(value)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (expectedSize != null && decoded.size != expectedSize) {
        decoded.fill(0)
        return null
    }
    return decoded
}

/**
 * PBKDF2 与 AES-GCM 的附加认证数据：把容器版本、全部算法参数及 salt/IV 一起绑定进认证标签，
 * 防止攻击者替换格式版本、降低迭代次数或换 salt/IV 后仍被当作有效备份。
 */
private fun buildAad(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray {
    val prefix = buildString {
        append(ENCRYPTED_BACKUP_HEADER)
        append('\u0000')
        append(ENCRYPTED_BACKUP_VERSION)
        append('\u0000')
        append(KDF_ALGORITHM)
        append('\u0000')
        append(iterations)
        append('\u0000')
        append(CIPHER_LABEL)
        append('\u0000')
        append(ENCRYPTED_BACKUP_TAG_BITS)
        append('\u0000')
    }.toByteArray(Charsets.UTF_8)
    return ByteArray(prefix.size + salt.size + 1 + iv.size).also { out ->
        prefix.copyInto(out, destinationOffset = 0)
        salt.copyInto(out, destinationOffset = prefix.size)
        out[prefix.size + salt.size] = 0
        iv.copyInto(out, destinationOffset = prefix.size + salt.size + 1)
    }
}

/** 严格解码：遇到非法 UTF-8 / 不完整代理序列时返回 null，而不是静默替换成 U+FFFD。 */
private fun decodeStrictUtf8(bytes: ByteArray): String? {
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
