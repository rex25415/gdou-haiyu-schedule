package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.IMPORT_MAX_BACKUP_JSON_BYTES
import io.github.rex25415.haiyu.schedule.data.backupImportReadLimitBytes
import io.github.rex25415.haiyu.schedule.data.backupImportTooLargeMessage
import io.github.rex25415.haiyu.schedule.data.decodeAndNormalizeFullBackupJson
import io.github.rex25415.haiyu.schedule.data.decryptBackup
import io.github.rex25415.haiyu.schedule.data.encryptBackupForTest
import io.github.rex25415.haiyu.schedule.data.isEncryptedBackup
import io.github.rex25415.haiyu.schedule.data.maxEncryptedBackupEnvelopeBytes
import io.github.rex25415.haiyu.schedule.data.readBackupText
import io.github.rex25415.haiyu.schedule.data.utf8ByteLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * S2 回归：全量备份导入的读取端与校验层统一按「UTF-8 字节」上限 [IMPORT_MAX_BACKUP_JSON_BYTES]，
 * 加密信封（Base64 膨胀）单独按 [maxEncryptedBackupEnvelopeBytes] 放宽读取上限、解密后再按同一明文上限复核。
 *
 * 边界用例：明文恰好上限 / 超过 1 字节 / CJK 3 字节字符 / 加密信封在最大明文上限处往返 / 超限信封停止读取。
 * 所有备份内容均为合成数据。
 */
class BackupImportLimitsTest {

    private val limitBytes: Int = IMPORT_MAX_BACKUP_JSON_BYTES.toInt()
    private val tooLargeText: String = backupImportTooLargeMessage()

    /** 合成合法全量备份 JSON，尾部用 ASCII 空格补齐到恰好 [totalBytes] 个 UTF-8 字节（JSON 尾部空白合法）。 */
    private fun validBackupPaddedTo(totalBytes: Int): String {
        val base = """{"courses":[{"id":"c1","name":"合成课程","dayOfWeek":1,"startSection":1,"endSection":2,"weeks":[1]}],"settings":{"semesterStartDate":"2026-02-23","totalWeeks":20}}"""
        val baseBytes = base.toByteArray(Charsets.UTF_8).size
        assertTrue("测试基准 JSON 必须小于目标上限", baseBytes <= totalBytes)
        return base + " ".repeat(totalBytes - baseBytes)
    }

    @Test
    fun utf8ByteLengthMatchesJvmUtf8Encoding() {
        val samples = listOf(
            "",
            "abc",
            "{}",
            "中文课程",
            "😀",
            "a😀b",
            "混合 é 中文 😀",
            "\uFEFF{}",
            "\uD83D", // 未配对高代理
            "\uDE00", // 未配对低代理
            "x\uD83Dy",
            "x\uDE00y",
            "\u0000\u007F\u0080\u07FF\u0800\uFFFF"
        )
        samples.forEach { sample ->
            assertEquals(
                "utf8ByteLength 必须与 JVM UTF-8 实际字节数一致（length=${sample.length}）",
                sample.toByteArray(Charsets.UTF_8).size.toLong(),
                utf8ByteLength(sample)
            )
        }
        // 中文 3 字节/字符：字符数远小于上限时字节数已可越过上限（旧「按 length 计」的口径会漏判）
        assertEquals(9L, utf8ByteLength("中文课"))
        assertEquals(4L, utf8ByteLength("😀"))
    }

    @Test
    fun plaintextExactlyAtByteLimitIsAcceptedAndOneByteOverIsRejectedByBothLayers() {
        val exact = validBackupPaddedTo(limitBytes)
        assertEquals(limitBytes.toLong(), utf8ByteLength(exact))
        assertEquals(limitBytes, exact.toByteArray(Charsets.UTF_8).size)

        // 读取端：恰好上限 → 完整读入
        val readExact = readBackupText(ByteArrayInputStream(exact.toByteArray(Charsets.UTF_8)))
        assertTrue("恰好 8MB 字节的明文备份必须可读取", readExact.isSuccess)
        assertEquals(exact, readExact.getOrThrow())
        assertFalse("明文备份不应被误判为加密信封", isEncryptedBackup(readExact.getOrThrow()))

        // 校验层：恰好上限 → 接受并规范化（与读取端同口径）
        val normalized = decodeAndNormalizeFullBackupJson(readExact.getOrThrow())
        assertTrue("恰好上限的合法备份必须通过校验", normalized.isSuccess)
        assertEquals(1, normalized.getOrThrow().courses.size)
        assertEquals("c1", normalized.getOrThrow().courses.single().id)

        // 超过 1 字节：读取端与校验层都拒绝，且错误文案完全一致
        val over = exact + " "
        assertEquals(limitBytes + 1L, utf8ByteLength(over))
        val readOver = readBackupText(ByteArrayInputStream(over.toByteArray(Charsets.UTF_8)))
        assertTrue(readOver.isFailure)
        assertEquals(tooLargeText, readOver.exceptionOrNull()?.message)
        val decodeOver = decodeAndNormalizeFullBackupJson(over)
        assertTrue(decodeOver.isFailure)
        assertEquals(tooLargeText, decodeOver.exceptionOrNull()?.message)
        assertTrue("统一文案应说明 8MB 上限", tooLargeText.contains("8MB") && tooLargeText.contains("过大"))
        assertFalse("读取端不得再出现旧的 5MB 口径", tooLargeText.contains("5MB"))
    }

    @Test
    fun cjkBackupOverByteLimitIsRejectedEvenThoughCharCountIsBelowOldCharLimit() {
        // 典型合法备份结构 + 大量中文（每字符 3 字节）：长度约 2.8M 字符（< 8M 字符旧上限），
        // 但 UTF-8 字节数已超过 8MB 字节统一上限；读取端与校验层必须一致拒绝。
        val prefix = """{"settings":{"semesterStartDate":"2026-02-23","academicYearLabel":""""
        val cjkChars = (limitBytes - prefix.toByteArray(Charsets.UTF_8).size) / 3 + 16
        val raw = prefix + "中".repeat(cjkChars) + "\"}}"
        assertTrue("构造样本的 UTF-16 字符数应小于旧 8M 字符上限", raw.length < limitBytes)
        assertTrue("构造样本的 UTF-8 字节数应超过 8MB 字节上限", utf8ByteLength(raw) > IMPORT_MAX_BACKUP_JSON_BYTES)

        val bytes = raw.toByteArray(Charsets.UTF_8)
        assertTrue(bytes.size > limitBytes)
        val read = readBackupText(ByteArrayInputStream(bytes))
        assertTrue(read.isFailure)
        assertEquals(tooLargeText, read.exceptionOrNull()?.message)
        val decode = decodeAndNormalizeFullBackupJson(raw)
        assertTrue(decode.isFailure)
        assertEquals(tooLargeText, decode.exceptionOrNull()?.message)
    }

    @Test
    fun encryptedBackupRoundTripsAtExactPlaintextLimitAndEnvelopeStaysWithinDerivedCap() {
        val password = "synthetic-pass-2026"
        val exact = validBackupPaddedTo(limitBytes)
        val encrypted = encryptBackupForTest(exact, password, iterations = 1).getOrThrow()
        val envelopeBytes = encrypted.toByteArray(Charsets.UTF_8)

        assertTrue("必须被识别为加密信封", isEncryptedBackup(encrypted))
        val cap = maxEncryptedBackupEnvelopeBytes()
        assertTrue(
            "最大明文上限的加密信封（${envelopeBytes.size} 字节）不得超过推导上限 $cap",
            envelopeBytes.size.toLong() <= cap
        )
        assertEquals("读取硬上限取明文上限与最坏信封的较大者", maxOf(IMPORT_MAX_BACKUP_JSON_BYTES, cap), backupImportReadLimitBytes())
        assertTrue("Base64 膨胀后信封应大于明文上限，故读取上限需同步放宽", envelopeBytes.size > limitBytes)

        // 读取端按加密信封上限放行
        val read = readBackupText(ByteArrayInputStream(envelopeBytes))
        assertTrue("上限内加密信封必须可读取", read.isSuccess)
        assertEquals(encrypted, read.getOrThrow())

        // 解密得到原明文 → 校验层按同一明文上限接受
        val decrypted = decryptBackup(read.getOrThrow(), password).getOrThrow()
        assertEquals(exact, decrypted)
        val decoded = decodeAndNormalizeFullBackupJson(decrypted)
        assertTrue("最大明文上限的加密备份往返后必须通过校验", decoded.isSuccess)
        assertEquals("c1", decoded.getOrThrow().courses.single().id)

        // 明文上限 +1 字节再加密：信封仍在读取硬上限内，但解密后的明文必须被校验层以同一文案拒绝（加密不绕过上限）
        val overPlain = exact + " "
        val overEncrypted = encryptBackupForTest(overPlain, password, iterations = 1).getOrThrow()
        val readOverEncrypted = readBackupText(ByteArrayInputStream(overEncrypted.toByteArray(Charsets.UTF_8)))
        assertTrue(readOverEncrypted.isSuccess)
        val decryptedOver = decryptBackup(readOverEncrypted.getOrThrow(), password).getOrThrow()
        assertEquals(overPlain, decryptedOver)
        val rejected = decodeAndNormalizeFullBackupJson(decryptedOver)
        assertTrue("加密信封中的明文超过上限必须被校验层拒绝", rejected.isFailure)
        assertEquals(tooLargeText, rejected.exceptionOrNull()?.message)
    }

    @Test
    fun oversizedStreamsAbortBeforeBufferingEverythingAndReportUnifiedMessage() {
        val oneMb = 1024L * 1024L
        val smallCap = backupImportReadLimitBytes(oneMb)
        val smallTooLarge = backupImportTooLargeMessage(oneMb)
        assertTrue("1MB 明文上限对应的读取硬上限应大于明文上限", smallCap > oneMb)

        // 无限流：超过硬上限立即停止，不会把无限输入整份读进内存
        val infinite = object : InputStream() {
            var readBytes = 0L
            override fun read(): Int = ' '.code
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(' '.code.toByte(), off, off + len)
                readBytes += len
                return len
            }
        }
        val result = readBackupText(infinite, plainBytesLimit = oneMb)
        assertTrue(result.isFailure)
        assertEquals(smallTooLarge, result.exceptionOrNull()?.message)
        assertTrue(
            "读取应在硬上限附近中止（readLimit=$smallCap, read=${infinite.readBytes}）",
            infinite.readBytes <= smallCap + 8192L
        )

        // 明文略超明文上限但未到硬上限：读完后仍以同一文案拒绝（与校验层一致）
        val overPlain = " ".repeat((oneMb + 1L).toInt())
        val overStream = ByteArrayInputStream(overPlain.toByteArray(Charsets.UTF_8))
        val overResult = readBackupText(overStream, plainBytesLimit = oneMb)
        assertTrue(overResult.isFailure)
        assertEquals(smallTooLarge, overResult.exceptionOrNull()?.message)

        // 恰好明文上限：可读取
        val exactPlain = " ".repeat(oneMb.toInt())
        val exactResult = readBackupText(ByteArrayInputStream(exactPlain.toByteArray(Charsets.UTF_8)), plainBytesLimit = oneMb)
        assertTrue(exactResult.isSuccess)
        assertEquals(exactPlain, exactResult.getOrThrow())
    }

    @Test
    fun readBackupTextWrapsIoErrorsWithoutLeakingRawException() {
        val failing = object : InputStream() {
            override fun read(): Int = throw java.io.IOException("合成读取故障")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw java.io.IOException("合成读取故障")
        }
        val result = readBackupText(failing)
        assertTrue(result.isFailure)
        assertEquals("读取备份失败：合成读取故障", result.exceptionOrNull()?.message)
    }
}
