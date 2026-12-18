package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_DEFAULT_ITERATIONS
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_HEADER
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_IV_BYTES
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_MAX_ITERATIONS
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_MIN_PASSWORD_LENGTH
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_SALT_BYTES
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_TAG_BITS
import io.github.rex25415.haiyu.schedule.data.ENCRYPTED_BACKUP_VERSION
import io.github.rex25415.haiyu.schedule.data.decryptBackup
import io.github.rex25415.haiyu.schedule.data.encryptBackup
import io.github.rex25415.haiyu.schedule.data.encryptBackupBytesForTest
import io.github.rex25415.haiyu.schedule.data.encryptBackupForTest
import io.github.rex25415.haiyu.schedule.data.isEncryptedBackup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class EncryptedBackupTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val password = "Haiyu#Backup-2026!"
    private val wrongPassword = "Wrong-Password-2026!"

    // 单测用较小迭代次数避免几十次 PBKDF2 拖慢 testDebugUnitTest；生产默认值有独立断言。
    private val fastIterations = 1_000

    private fun fastEncrypt(payload: String, pwd: String = password): String =
        encryptBackupForTest(payload, pwd, fastIterations).getOrThrow()

    private fun envelope(raw: String): MutableMap<String, JsonElement> =
        json.parseToJsonElement(raw.substringAfter('\n').trim()).jsonObject.toMutableMap()

    private fun rebuild(raw: String, fields: Map<String, JsonElement>): String =
        raw.substringBefore('\n') + "\n" + JsonObject(fields).toString()

    private fun withField(raw: String, key: String, value: String): String {
        val fields = envelope(raw)
        fields[key] = JsonPrimitive(value)
        return rebuild(raw, fields)
    }

    private fun withIntField(raw: String, key: String, value: Int): String {
        val fields = envelope(raw)
        fields[key] = JsonPrimitive(value)
        return rebuild(raw, fields)
    }

    private fun mutateCiphertext(raw: String, dropBytes: Int = 0): String {
        val fields = envelope(raw)
        val ciphertext = Base64.getDecoder().decode(fields.getValue("ciphertext").toString().trim('"'))
        val mutated = if (dropBytes > 0) {
            ciphertext.copyOf((ciphertext.size - dropBytes).coerceAtLeast(0))
        } else {
            ciphertext.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        }
        fields["ciphertext"] = JsonPrimitive(Base64.getEncoder().encodeToString(mutated))
        return rebuild(raw, fields)
    }

    @Test
    fun constantsDescribeStableV1SecurityParameters() {
        assertEquals("HAIYU_BACKUP_ENC_V1", ENCRYPTED_BACKUP_HEADER)
        assertEquals(1, ENCRYPTED_BACKUP_VERSION)
        assertEquals(6, ENCRYPTED_BACKUP_MIN_PASSWORD_LENGTH)
        assertEquals(120_000, ENCRYPTED_BACKUP_DEFAULT_ITERATIONS)
        assertTrue(ENCRYPTED_BACKUP_DEFAULT_ITERATIONS >= 120_000)
        assertEquals(16, ENCRYPTED_BACKUP_SALT_BYTES)
        assertEquals(12, ENCRYPTED_BACKUP_IV_BYTES)
        assertEquals(128, ENCRYPTED_BACKUP_TAG_BITS)
    }

    @Test
    fun roundTripPreservesUnicodeQuotesNewlinesAndLargePayload() {
        val largeText = "海屿空间课程数据".repeat(30_000)
        val payload = """
            {
              "title": "海屿空间 \"全量备份\"",
              "note": "第一行\n第二行\t\\尾",
              "emoji": "📚🎓",
              "courses": ["高等数学A(上)", "大学英语（三）"],
              "large": "$largeText"
            }
        """.trimIndent()
        assertTrue("测试载荷应大于 200KB", payload.length > 200_000)

        val encrypted = fastEncrypt(payload)

        assertTrue(encrypted.startsWith("$ENCRYPTED_BACKUP_HEADER\n"))
        assertTrue(isEncryptedBackup(encrypted))
        assertEquals(payload, decryptBackup(encrypted, password).getOrThrow())
    }

    @Test
    fun productionDefaultIterationsRoundTripWorks() {
        val payload = """{"schemaVersion":6,"name":"海屿空间","note":"中文、\"引号\"和换行\n第二行"}"""

        val encrypted = encryptBackup(payload, password).getOrThrow()

        assertEquals(ENCRYPTED_BACKUP_DEFAULT_ITERATIONS, json.parseToJsonElement(encrypted.substringAfter('\n')).jsonObject["iterations"]?.toString()?.toInt())
        assertEquals(payload, decryptBackup(encrypted, password).getOrThrow())
    }

    @Test
    fun randomSaltAndIvMakeEveryEncryptionDifferentButBothDecryptable() {
        val payload = """{"data":"同一份备份，每次密文都应不同","value":42}"""

        val first = fastEncrypt(payload)
        val second = fastEncrypt(payload)

        assertNotEquals(first, second)
        val firstEnvelope = envelope(first)
        val secondEnvelope = envelope(second)
        assertNotEquals(firstEnvelope["salt"], secondEnvelope["salt"])
        assertNotEquals(firstEnvelope["iv"], secondEnvelope["iv"])
        assertNotEquals(firstEnvelope["ciphertext"], secondEnvelope["ciphertext"])
        assertEquals(payload, decryptBackup(first, password).getOrThrow())
        assertEquals(payload, decryptBackup(second, password).getOrThrow())

        // 每个信封自身携带的 salt / IV 长度也要符合格式。
        assertEquals(ENCRYPTED_BACKUP_SALT_BYTES, Base64.getDecoder().decode(firstEnvelope.getValue("salt").toString().trim('"')).size)
        assertEquals(ENCRYPTED_BACKUP_IV_BYTES, Base64.getDecoder().decode(firstEnvelope.getValue("iv").toString().trim('"')).size)
    }

    @Test
    fun wrongPasswordFailsWithGenericMessageAndNeverEchoesPassword() {
        val encrypted = fastEncrypt("""{"data":"成绩与课表"}""")

        val result = decryptBackup(encrypted, wrongPassword)

        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertEquals("密码错误或加密备份已损坏", message)
        assertFalse(message.contains(password))
        assertFalse(message.contains(wrongPassword))
        assertFalse(result.getOrNull().orEmpty().contains("成绩与课表"))
    }

    @Test
    fun ciphertextTamperTruncationAndTagOnlyPayloadFail() {
        val encrypted = fastEncrypt("""{"data":"不能接受任何一位被改动"}""")

        val tamperedBody = mutateCiphertext(encrypted)
        val truncatedBody = mutateCiphertext(encrypted, dropBytes = 4)
        val tagOnlyBody = mutateCiphertext(encrypted, dropBytes = envelope(encrypted).getValue("ciphertext").toString().trim('"').let {
            Base64.getDecoder().decode(it).size - ENCRYPTED_BACKUP_TAG_BITS / 8
        })

        listOf(tamperedBody, truncatedBody, tagOnlyBody).forEach { bad ->
            val result = decryptBackup(bad, password)
            assertTrue("密文/标签被改动后必须失败", result.isFailure)
            assertEquals("密码错误或加密备份已损坏", result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun headerVersionKdfCipherTagIterationsSaltAndIvTamperFail() {
        val encrypted = fastEncrypt("""{"data":"AAD 要绑定全部算法参数"}""")
        val fields = envelope(encrypted)

        val headerTampered = encrypted.replaceFirst(ENCRYPTED_BACKUP_HEADER, "HAIYU_BACKUP_ENC_V2")
        assertFalse(isEncryptedBackup(headerTampered))
        assertTrue(decryptBackup(headerTampered, password).isFailure)

        val versionTampered = withIntField(encrypted, "version", ENCRYPTED_BACKUP_VERSION + 1)
        val kdfTampered = withField(encrypted, "kdf", "PBKDF2WithHmacSHA1")
        val cipherTampered = withField(encrypted, "cipher", "AES-256-CBC")
        val tagTampered = withIntField(encrypted, "tagBits", 96)
        val iterationsTampered = withIntField(encrypted, "iterations", fastIterations + 1)

        val saltTampered = run {
            val salt = Base64.getDecoder().decode(fields.getValue("salt").toString().trim('"'))
            val changed = salt.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
            withField(encrypted, "salt", Base64.getEncoder().encodeToString(changed))
        }
        val ivTampered = run {
            val iv = Base64.getDecoder().decode(fields.getValue("iv").toString().trim('"'))
            val changed = iv.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
            withField(encrypted, "iv", Base64.getEncoder().encodeToString(changed))
        }

        listOf(
            versionTampered,
            kdfTampered,
            cipherTampered,
            tagTampered,
            iterationsTampered,
            saltTampered,
            ivTampered
        ).forEach { bad ->
            val result = decryptBackup(bad, password)
            assertTrue("任意字段篡改都必须失败", result.isFailure)
            assertEquals("密码错误或加密备份已损坏", result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun emptyShortAndBoundaryPasswordsAreHandledWithoutLeakingSecrets() {
        val payload = """{"data":"password boundary"}"""
        val validEncrypted = fastEncrypt(payload)

        val emptyEncrypt = encryptBackupForTest(payload, "", fastIterations)
        val emptyDecrypt = decryptBackup(validEncrypted, "")
        assertTrue(emptyEncrypt.isFailure)
        assertTrue(emptyDecrypt.isFailure)
        assertEquals("密码不能为空", emptyEncrypt.exceptionOrNull()?.message)
        assertEquals("密码不能为空", emptyDecrypt.exceptionOrNull()?.message)

        val shortPassword = "12345"
        val shortEncrypt = encryptBackupForTest(payload, shortPassword, fastIterations)
        val shortDecrypt = decryptBackup(validEncrypted, shortPassword)
        assertTrue(shortEncrypt.isFailure)
        assertTrue(shortDecrypt.isFailure)
        assertEquals("密码至少需要 6 个字符", shortEncrypt.exceptionOrNull()?.message)
        assertEquals("密码至少需要 6 个字符", shortDecrypt.exceptionOrNull()?.message)
        assertFalse(shortEncrypt.exceptionOrNull()?.message.orEmpty().contains(shortPassword))
        assertFalse(shortDecrypt.exceptionOrNull()?.message.orEmpty().contains(shortPassword))

        val exactMinimum = "123456"
        val minimumEncrypted = fastEncrypt(payload, exactMinimum)
        assertEquals(payload, decryptBackup(minimumEncrypted, exactMinimum).getOrThrow())
    }

    @Test
    fun isEncryptedBackupSeparatesPlainJsonFromEnvelopeAndHandlesBomCrlf() {
        val plainJson = """{"note":"HAIYU_BACKUP_ENC_V1 only appears inside data","courses":[]}"""
        assertFalse(isEncryptedBackup(plainJson))
        assertFalse(isEncryptedBackup(""))
        assertFalse(isEncryptedBackup("HAIYU_BACKUP_ENC_V1 is just text"))

        val encrypted = fastEncrypt("""{"ok":true}""")
        assertTrue(isEncryptedBackup(encrypted))
        assertFalse(isEncryptedBackup(encrypted.replaceFirst(ENCRYPTED_BACKUP_HEADER, "HAIYU_BACKUP_ENC_V0")))

        val bomCrlf = "\uFEFF \r\n" + encrypted.replace("\n", "\r\n")
        assertTrue(isEncryptedBackup(bomCrlf))
        assertEquals("""{"ok":true}""", decryptBackup(bomCrlf, password).getOrThrow())
    }

    @Test
    fun encryptedTextNeverContainsSensitivePlaintextSubstrings() {
        val secrets = listOf(
            "SecretStudentName-20261218",
            "学生姓名张海屿",
            "2026-2027第一学期课表",
            "SENSITIVE_GRADE_92"
        )
        val payload = """{"name":"${secrets[0]}","student":"${secrets[1]}","term":"${secrets[2]}","grade":"${secrets[3]}"}"""

        val encrypted = fastEncrypt(payload)

        secrets.forEach { secret ->
            assertFalse("密文不得包含明文片段: $secret", encrypted.contains(secret))
        }
        assertEquals(payload, decryptBackup(encrypted, password).getOrThrow())
    }

    @Test
    fun authenticatedNonUtf8PlaintextIsRejectedInsteadOfReplacementCharacters() {
        val invalidUtf8 = byteArrayOf(0xC3.toByte(), 0x28.toByte(), 0xE6.toByte(), 0x97.toByte())
        val encrypted = encryptBackupBytesForTest(invalidUtf8, password, fastIterations).getOrThrow()

        val result = decryptBackup(encrypted, password)

        assertTrue(result.isFailure)
        assertEquals("密码错误或加密备份已损坏", result.exceptionOrNull()?.message)
        assertTrue(result.getOrNull().isNullOrEmpty())
    }

    @Test
    fun malformedAndTruncatedInputsReturnFailureInsteadOfThrowing() {
        val encrypted = fastEncrypt("""{"data":"robustness"}""")
        val fields = envelope(encrypted)

        val malformed = listOf(
            "",
            "   ",
            "{not encrypted backup}",
            "HAIYU_BACKUP_ENC_V1",
            "$ENCRYPTED_BACKUP_HEADER\n",
            "$ENCRYPTED_BACKUP_HEADER\n{}",
            "$ENCRYPTED_BACKUP_HEADER\nnot json",
            encrypted.dropLast(3),
            encrypted.substringBefore('\n'),
            withField(encrypted, "salt", "%%%%"),
            run {
                val bad = fields.toMutableMap()
                bad["salt"] = JsonPrimitive(Base64.getEncoder().encodeToString(ByteArray(15)))
                rebuild(encrypted, bad)
            },
            run {
                val bad = fields.toMutableMap()
                bad["iv"] = JsonPrimitive(Base64.getEncoder().encodeToString(ByteArray(11)))
                rebuild(encrypted, bad)
            },
            run {
                val bad = fields.toMutableMap()
                bad["ciphertext"] = JsonPrimitive(Base64.getEncoder().encodeToString(ByteArray(15)))
                rebuild(encrypted, bad)
            }
        )

        malformed.forEach { raw ->
            val result = decryptBackup(raw, password)
            assertTrue("格式异常应返回 failure，不能抛异常: ${raw.take(40)}", result.isFailure)
        }
        assertFalse(isEncryptedBackup(""))
        // 仅凭魔数分流，截断信封仍会被识别为“加密格式”，真正拒绝发生在 decryptBackup。
        assertTrue(isEncryptedBackup(encrypted.dropLast(3)))
    }

    @Test
    fun invalidIterationBoundsAreRejectedOnEncryptAndDecrypt() {
        val payload = """{"data":"iteration bounds"}"""
        listOf(0, -1, ENCRYPTED_BACKUP_MAX_ITERATIONS + 1).forEach { badIterations ->
            val encrypted = encryptBackupForTest(payload, password, badIterations)
            assertTrue("非法迭代次数不应进入 KDF: $badIterations", encrypted.isFailure)
        }

        val valid = fastEncrypt(payload)
        assertTrue(decryptBackup(withIntField(valid, "iterations", 0), password).isFailure)
        assertTrue(decryptBackup(withIntField(valid, "iterations", ENCRYPTED_BACKUP_MAX_ITERATIONS + 1), password).isFailure)
    }
}
