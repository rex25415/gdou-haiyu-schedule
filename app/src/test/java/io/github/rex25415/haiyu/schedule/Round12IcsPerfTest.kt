package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.IcsExporter
import io.github.rex25415.haiyu.schedule.data.foldIcsLine
import io.github.rex25415.haiyu.schedule.data.sha256Hex
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import java.util.Random

/**
 * Round 12 R8：ICS 折行与摘要十六进制的纯优化差分护栏。
 *
 * 这里嵌入优化前的实现作为参考 oracle（不是调用生产函数），逐字符比较输出。
 * 性能数字只打印在测试标准输出，不做硬时间/分配门槛，避免 CI 抖动。
 */
class Round12IcsPerfTest {

    @Volatile
    private var sink: Long = 0L

    private val referenceMaxOctets = 75

    private fun referenceFoldIcsLine(line: String, maxOctets: Int = referenceMaxOctets): String {
        require(maxOctets >= 6) { "maxOctets 必须至少容纳续行空格与一个 4 字节字符" }
        if (line.isEmpty()) return ""
        val result = StringBuilder()
        val physical = StringBuilder()
        var physicalOctets = 0
        var firstPhysicalLine = true
        var index = 0

        fun flushPhysicalLine() {
            if (!firstPhysicalLine) result.append(' ')
            result.append(physical).append("\r\n")
            physical.clear()
            physicalOctets = 0
            firstPhysicalLine = false
        }

        while (index < line.length) {
            val codePoint = line.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            val chunk = line.substring(index, index + charCount)
            val octets = chunk.toByteArray(Charsets.UTF_8).size
            val capacity = if (firstPhysicalLine) maxOctets else maxOctets - 1
            if (physicalOctets > 0 && physicalOctets + octets > capacity) {
                flushPhysicalLine()
            }
            physical.append(chunk)
            physicalOctets += octets
            index += charCount
        }
        if (!firstPhysicalLine) result.append(' ')
        result.append(physical)
        return result.toString()
    }

    private fun referenceSha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun assertFoldedContract(line: String, folded: String, maxOctets: Int) {
        if (line.isEmpty()) {
            assertEquals("", folded)
            return
        }
        val physicalLines = folded.split("\r\n")
        physicalLines.forEachIndexed { index, physical ->
            assertTrue(
                "物理行超过 $maxOctets UTF-8 octets：$index",
                physical.toByteArray(Charsets.UTF_8).size <= maxOctets
            )
            if (index > 0) assertTrue("续行必须以一个空格开头", physical.startsWith(" "))
        }
        val unfolded = physicalLines.first() + physicalLines.drop(1).joinToString("") { it.removePrefix(" ") }
        assertEquals("折行再展开应逐字符还原（含孤立代理项）", line, unfolded)
    }

    private fun buildTokens(tokens: List<String>, targetCodeUnits: Int): String = buildString {
        var tokenIndex = 0
        while (length < targetCodeUnits) {
            val token = tokens[tokenIndex % tokens.size]
            tokenIndex += 1
            val remaining = targetCodeUnits - length
            if (token.length <= remaining) append(token) else append(token, 0, remaining)
        }
    }

    private fun compareFold(line: String, maxOctets: Int, context: String) {
        val expected = referenceFoldIcsLine(line, maxOctets)
        val actual = foldIcsLine(line, maxOctets)
        assertEquals("$context maxOctets=$maxOctets 输出不等", expected, actual)
        assertFoldedContract(line, actual, maxOctets)
    }

    @Test
    fun foldIcsLineMatchesReferenceAcrossLengthsBytesAndAllBoundaries() {
        val patterns = listOf(
            "ascii" to listOf("A", "0", " ", "\t", "~", "\u0000", "\u001F", "\u007F"),
            "two-byte" to listOf("\u0080", "é", "ß", "\u07FF", "\u037F"),
            "three-byte-cjk" to listOf("中", "文", "€", "\u0800", "\uFFFD", "\uFFFF"),
            // U+1D800 / U+10FFFF 的低 16 位分别落在 D800..DFFF 与大值区，防止误用 toChar 判代理。
            "four-byte-emoji" to listOf("\uD83D\uDE00", "\uD83D\uDE80", "\uD83E\uDD84", "\uD83E\uDDEA", "\uD836\uDC00", "\uDBFF\uDFFF"),
            "combining-and-zwj" to listOf("e\u0301", "a\u0308\u0323", "中\u200D文", "\u2764\uFE0F", "\uD83D\uDC69\u200D\uD83D\uDCBB"),
            "lone-surrogates" to listOf("\uD83D", "\uDE00", "\uD83D\uDE00", "A", "中", "\uDC00\uD800"),
            "controls" to listOf("\u0000", "\u0001", "\u0007", "\u0008", "\u0009", "\u000B", "\u000C", "\u001F", "\u007F", "\u0085")
        )
        val maxValues = intArrayOf(6, 7, 8, 20, 74, 75, 76, 200)
        for ((name, tokens) in patterns) {
            for (length in 0..300) {
                val line = buildTokens(tokens, length)
                for (maxOctets in maxValues) {
                    compareFold(line, maxOctets, "pattern=$name chars=$length")
                }
            }
        }
    }

    @Test
    fun foldIcsLineMatchesReferenceForSeededMixedCodeUnitFuzz() {
        val tokens = listOf(
            "A", " ", "\u0000", "\u007F", "é", "中", "\uFFFF",
            "\uD83D\uDE00", "\uD83E\uDD84", "\uD836\uDC00", "\uDBFF\uDFFF", "\uD83D", "\uDE00", "e\u0301", "\u200D", "\uFE0F", "\uD83C\uDDFA\uD83C\uDDF8"
        )
        val random = Random(20261225L)
        val maxValues = intArrayOf(6, 7, 8, 19, 20, 74, 75, 76, 125)
        repeat(400) { case ->
            val targetLength = random.nextInt(301)
            val line = buildString {
                while (length < targetLength) {
                    val token = tokens[random.nextInt(tokens.size)]
                    val remaining = targetLength - length
                    if (token.length <= remaining) append(token) else append(token, 0, remaining)
                }
            }
            for (maxOctets in maxValues) {
                compareFold(line, maxOctets, "fuzz=$case chars=${line.length}")
            }
        }
    }

    @Test
    fun loneSurrogatesUseSingleReplacementOctetLikeOldUtf8Encoding() {
        val loneHigh = "\uD83D"
        val loneLow = "\uDE00"
        assertEquals("JDK UTF-8 对孤立高代理项编码 1 个替换字节", 1, loneHigh.toByteArray(Charsets.UTF_8).size)
        assertEquals("JDK UTF-8 对孤立低代理项编码 1 个替换字节", 1, loneLow.toByteArray(Charsets.UTF_8).size)
        val line = loneHigh.repeat(17) + "中" + loneLow.repeat(9) + "\uD83D\uDE00" + "\uD83D" + "A"
        for (maxOctets in intArrayOf(6, 20, 75)) {
            val expected = referenceFoldIcsLine(line, maxOctets)
            val actual = foldIcsLine(line, maxOctets)
            assertEquals("孤立代理项折叠必须与旧 UTF-8 试算一致", expected, actual)
            assertFoldedContract(line, actual, maxOctets)
        }
        // maxOctets=6 时孤立代理项每个只占 1 octet，第一行恰好容纳 6 个。
        val firstPhysical = referenceFoldIcsLine(loneHigh.repeat(7), 6).substringBefore("\r\n")
        assertEquals(loneHigh.repeat(6), firstPhysical)
    }

    @Test
    fun foldIcsLineKeepsReferenceArgumentContractAndEmptyBehavior() {
        for (maxOctets in intArrayOf(5, 0, -1, Int.MIN_VALUE)) {
            val oldError = runCatching { referenceFoldIcsLine("中\uD83D\uDE00", maxOctets) }.exceptionOrNull()
            val newError = runCatching { foldIcsLine("中\uD83D\uDE00", maxOctets) }.exceptionOrNull()
            assertTrue(oldError is IllegalArgumentException)
            assertTrue(newError is IllegalArgumentException)
            assertEquals(oldError?.message, newError?.message)
            val oldEmptyError = runCatching { referenceFoldIcsLine("", maxOctets) }.exceptionOrNull()
            val newEmptyError = runCatching { foldIcsLine("", maxOctets) }.exceptionOrNull()
            assertTrue("空串也必须先检查 maxOctets：旧实现如此", oldEmptyError is IllegalArgumentException)
            assertTrue("空串也必须先检查 maxOctets：新实现不得提前 return", newEmptyError is IllegalArgumentException)
            assertEquals(oldEmptyError?.message, newEmptyError?.message)
        }
        assertEquals("", foldIcsLine("", 6))
        assertEquals("short", foldIcsLine("short", 75))
    }

    @Test
    fun sha256HexMatchesOldFormatterForAllByteValuesAndUnicodeEdges() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256Hex("abc"))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha256Hex(""))
        val inputs = buildList {
            add("")
            add("abc")
            add("海屿空间 · 课表 / 2026-2027 第一学期")
            add("\uD83D\uDE00\uD83E\uDD84 valid supplementary")
            add("\uD83D\uDE00\uD83D\uDE00".repeat(200))
            add("lone-high-\uD83D-mid-中-lone-low-\uDE00-end")
            add("\u0000\u0001\u007F\u0080\u07FF\u0800\uFFFF")
            for (salt in 0..255) add("byte-$salt-$salt-海屿😀\uD83D\uDE80")
        }
        val lowercaseHex = Regex("^[0-9a-f]{64}$")
        inputs.forEachIndexed { index, input ->
            val expected = referenceSha256Hex(input)
            val actual = sha256Hex(input)
            assertEquals("sha256Hex mismatch at case $index", expected, actual)
            assertTrue(lowercaseHex.matches(actual))
        }
    }

    // ==================== 观测性微基准（只打印，无硬门槛） ====================

    private fun syntheticSnapshot(): AppDataSnapshot {
        val courses = (0 until 40).map { idx ->
            val day = idx % 5 + 1
            val start = (idx % 4) * 2 + 1
            CourseItem(
                id = "synthetic-$idx",
                name = "合成课程${idx + 1} · 海洋科学导论与实验",
                teacher = "教师${idx + 1}",
                location = "湖光校区教学${idx % 9 + 1}楼${100 + idx}",
                dayOfWeek = day,
                startSection = start,
                endSection = start + 1,
                weeks = (1..17).toList(),
                note = "带教材与实验记录册；第${idx + 1}组案例，English notes, 中文标点；emoji 😀🧪 边界。"
            )
        }
        return AppDataSnapshot(
            courses = courses,
            settings = AppSettings(
                campus = GdouCampus.HUGUANG,
                semesterStartDate = "2026-08-31",
                totalWeeks = 20,
                academicYearLabel = "2026-2027 第一学期"
            )
        )
    }

    private fun foldAll(lines: List<String>, reference: Boolean): Long {
        var checksum = 0L
        for (line in lines) {
            val folded = if (reference) referenceFoldIcsLine(line) else foldIcsLine(line)
            checksum = checksum * 31 + folded.hashCode()
        }
        return checksum
    }

    private fun hashAll(keys: List<String>, reference: Boolean): Long {
        var checksum = 0L
        for (key in keys) {
            val hex = if (reference) referenceSha256Hex(key) else sha256Hex(key)
            checksum = checksum * 31 + hex.hashCode()
        }
        return checksum
    }

    private fun refold(lines: List<String>): String = buildString {
        lines.forEachIndexed { index, line ->
            if (index > 0) append("\r\n")
            append(foldIcsLine(line))
        }
        append("\r\n")
    }

    /** 返回指定轮数中的最小耗时；每轮内部重复 iterations 次，避免单次计时噪声。 */
    private fun bestNanos(warmup: Int, rounds: Int, iterations: Int, block: () -> Long): Long {
        repeat(warmup) {
            var value = 0L
            repeat(iterations) { value = block() }
            sink = value
        }
        var best = Long.MAX_VALUE
        repeat(rounds) {
            val started = System.nanoTime()
            var value = 0L
            repeat(iterations) { value = block() }
            val elapsed = System.nanoTime() - started
            sink = value
            if (elapsed < best) best = elapsed
        }
        return best
    }

    private fun allocatedBytesOrNull(block: () -> Long): Long? {
        return try {
            // 单元测试编译面对 Android bootclasspath，不暴露 java.lang.management；运行时本地 JVM 可用则反射调用。
            val factory = Class.forName("java.lang.management.ManagementFactory")
            val bean = factory.getMethod("getThreadMXBean").invoke(null) ?: return null
            val extendedBean = Class.forName("com.sun.management.ThreadMXBean")
            if (!extendedBean.isInstance(bean)) return null
            val method = extendedBean.getMethod("getThreadAllocatedBytes", java.lang.Long.TYPE)
            val threadId = Thread.currentThread().id
            val before = method.invoke(bean, threadId) as Long
            sink = block()
            val after = method.invoke(bean, threadId) as Long
            if (before >= 0 && after >= before) after - before else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.2f", value)

    @Test
    fun benchmarkObservationForSynthetic40CoursesTimes17Weeks() {
        val startedAt = System.nanoTime()
        val snapshot = syntheticSnapshot()
        val ics = IcsExporter.buildIcsCalendarContent(snapshot, now = Instant.parse("2026-11-24T12:00:00Z"))
        val logicalLines = ics.removeSuffix("\r\n").replace("\r\n ", "").split("\r\n")
        val totalLogicalChars = logicalLines.sumOf { it.length }
        val totalEvents = ics.split("BEGIN:VEVENT").size - 1
        assertEquals(680, totalEvents)
        assertTrue("合成负载应有足够规模", totalLogicalChars > 100_000)
        assertEquals("新折行重拼后的完整 ICS 必须与原导出逐字节一致", ics, refold(logicalLines))
        assertEquals(
            "旧折行参考重拼后的完整 ICS 必须与原导出逐字节一致",
            ics,
            buildString {
                logicalLines.forEachIndexed { index, line ->
                    if (index > 0) append("\r\n")
                    append(referenceFoldIcsLine(line))
                }
                append("\r\n")
            }
        )

        val foldIterations = 5
        val oldFoldNanos = bestNanos(warmup = 6, rounds = 4, iterations = foldIterations) {
            foldAll(logicalLines, reference = true)
        }
        val newFoldNanos = bestNanos(warmup = 6, rounds = 4, iterations = foldIterations) {
            foldAll(logicalLines, reference = false)
        }
        val foldChecksumOld = foldAll(logicalLines, reference = true)
        val foldChecksumNew = foldAll(logicalLines, reference = false)
        assertEquals(foldChecksumOld, foldChecksumNew)

        val allocIterations = 8
        val oldFoldAlloc = allocatedBytesOrNull {
            var sum = 0L
            repeat(allocIterations) { sum += foldAll(logicalLines, reference = true) }
            sum
        }
        val newFoldAlloc = allocatedBytesOrNull {
            var sum = 0L
            repeat(allocIterations) { sum += foldAll(logicalLines, reference = false) }
            sum
        }
        println(
            "R12_ICS_PERF fold events=$totalEvents logical_lines=${logicalLines.size} logical_chars=$totalLogicalChars " +
                "old_ms=${fmt(oldFoldNanos / 1_000_000.0 / foldIterations)} new_ms=${fmt(newFoldNanos / 1_000_000.0 / foldIterations)} " +
                "speedup=${fmt(oldFoldNanos.toDouble() / newFoldNanos)} " +
                "old_alloc_kib_per_pass=${oldFoldAlloc?.let { fmt(it / 1024.0 / allocIterations) } ?: "n/a"} " +
                "new_alloc_kib_per_pass=${newFoldAlloc?.let { fmt(it / 1024.0 / allocIterations) } ?: "n/a"}"
        )

        val keys = (0 until 680).map { idx -> "v1\u001F$idx\u001F合成键-${idx * 7919}-海屿空间😀-\uD83D" }
        assertEquals(hashAll(keys, reference = true), hashAll(keys, reference = false))
        val hashIterations = 10
        val oldHashNanos = bestNanos(warmup = 8, rounds = 4, iterations = hashIterations) {
            hashAll(keys, reference = true)
        }
        val newHashNanos = bestNanos(warmup = 8, rounds = 4, iterations = hashIterations) {
            hashAll(keys, reference = false)
        }
        val oldHashAlloc = allocatedBytesOrNull {
            var sum = 0L
            repeat(20) { sum += hashAll(keys, reference = true) }
            sum
        }
        val newHashAlloc = allocatedBytesOrNull {
            var sum = 0L
            repeat(20) { sum += hashAll(keys, reference = false) }
            sum
        }
        println(
            "R12_ICS_PERF sha256_keys=${keys.size} iterations=$hashIterations " +
                "old_ms=${fmt(oldHashNanos / 1_000_000.0 / hashIterations)} new_ms=${fmt(newHashNanos / 1_000_000.0 / hashIterations)} " +
                "speedup=${fmt(oldHashNanos.toDouble() / newHashNanos)} " +
                "old_alloc_kib_per_pass=${oldHashAlloc?.let { fmt(it / 1024.0 / 20) } ?: "n/a"} " +
                "new_alloc_kib_per_pass=${newHashAlloc?.let { fmt(it / 1024.0 / 20) } ?: "n/a"}"
        )
        println("R12_ICS_PERF benchmark_wall_ms=${fmt((System.nanoTime() - startedAt) / 1_000_000.0)} (single local JVM sample, not device)")
        assertTrue(ics.isNotEmpty())
    }
}
