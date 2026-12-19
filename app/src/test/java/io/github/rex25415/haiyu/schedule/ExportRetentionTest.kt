package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.ExportRetention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * `cache/exports` 保留策略的纯 JVM 测试：只删本应用旧导出，保留最近 N 份 / 24 小时内，绝不碰其它文件。
 */
class ExportRetentionTest {

    private val now = 1_800_000_000_000L
    private val hour = TimeUnit.HOURS.toMillis(1)

    private fun ownOld(index: Int, ageHours: Long = 72L): ExportRetention.Snapshot =
        ExportRetention.Snapshot(
            name = "海屿空间_成绩_${1000 + index}.csv",
            lastModifiedMs = now - TimeUnit.HOURS.toMillis(ageHours) + index * 1000L
        )

    @Test
    fun ownExportNamesAreMatchedByPrefixAndExtension() {
        val own = listOf(
            "海屿空间全量备份_20261220_0610.json",
            "海屿空间加密备份_20261220_0610.hyenc",
            "海屿空间_广海_1734567890123.ics",
            "海屿空间_成绩_1734567890123.csv",
            "海屿空间_课表_1734567890123.csv",
            "海屿空间_第3周_1734567890123.png",
            "海屿空间全量备份_20261220_0610.JSON"
        )
        own.forEach { name -> assertTrue("应识别为本应用导出: $name", ExportRetention.isOwnExportName(name)) }

        val foreign = listOf(
            "",
            "notes.txt",
            ".hidden.json",
            "other.json",
            "海屿空间_广海_1.ics.bak",
            "海屿空间_广海_1.js",
            "海屿空间_第3周_1.zip",
            "海屿空间全量备份_20261220_0610.json.tmp",
            "海屿空间"
        )
        foreign.forEach { name -> assertFalse("不应识别为本应用导出: $name", ExportRetention.isOwnExportName(name)) }
    }

    @Test
    fun onlyOldestExportsBeyondLatestLimitAreDeleted() {
        val snapshots = (0 until 15).map { ownOld(it) }
        val doomed = ExportRetention.namesToDelete(snapshots, nowMs = now)
        // 保留最新 12 份，删除最旧 3 份（索引 0..2，其 lastModifiedMs 最小）。
        assertEquals(
            setOf(
                "海屿空间_成绩_1000.csv",
                "海屿空间_成绩_1001.csv",
                "海屿空间_成绩_1002.csv"
            ),
            doomed.toSet()
        )
    }

    @Test
    fun recentExportsAreAlwaysKeptEvenWhenTheyExceedLatestLimit() {
        // 20 份全部在 24 小时内：即使超过 keepLatest=12 也一份不删。
        val snapshots = (0 until 20).map { i ->
            ExportRetention.Snapshot("海屿空间_第${i}周_${2000 + i}.png", now - i * 60_000L)
        }
        assertTrue(ExportRetention.namesToDelete(snapshots, nowMs = now).isEmpty())
    }

    @Test
    fun exactlyAtRetentionWindowBoundaryIsKept() {
        val boundary = ExportRetention.Snapshot("海屿空间全量备份_20261218_0600.json", now - ExportRetention.KEEP_WITHIN_MS)
        val snapshots = listOf(boundary) + (0 until 14).map { ownOld(it, ageHours = 48L) }
        val doomed = ExportRetention.namesToDelete(snapshots, nowMs = now)
        assertFalse("恰好 24 小时边界视为「保留」", boundary.name in doomed)
        // 边界内的新文件不占用旧导出的 12 个保留名额：14 份旧导出中保留最新 12 份，删除最旧 2 份。
        assertEquals(2, doomed.size)
    }

    @Test
    fun foreignAndUnknownTimestampFilesAreNeverDeleted() {
        val snapshots = listOf(
            ExportRetention.Snapshot("notes.txt", 1L),
            ExportRetention.Snapshot("海屿空间_广海_1.ics.bak", 1L),
            ExportRetention.Snapshot(".hidden.json", 1L)
        ) + (0 until 15).map { ExportRetention.Snapshot("海屿空间_成绩_${3000 + it}.csv", 0L) }
        assertTrue(ExportRetention.namesToDelete(snapshots, nowMs = now).isEmpty())
    }

    @Test
    fun cleanupDirectoryDeletesOnlyOldOwnExportsOnDisk() {
        val dir = Files.createTempDirectory("haiyu-export-retention").toFile()
        try {
            val oldBase = now - 72 * hour
            val ownNames = (0 until 15).map { "海屿空间_成绩_${5000 + it}.csv" }
            ownNames.forEachIndexed { i, name ->
                val f = File(dir, name)
                f.writeText("csv-$i")
                assertTrue(f.setLastModified(oldBase + i * 2000L))
            }
            val recent = File(dir, "海屿空间_广海_${9000}.ics").apply { writeText("ics") }
            assertTrue(recent.setLastModified(now - hour))
            val foreign = File(dir, "notes.txt").apply { writeText("keep me") }
            assertTrue(foreign.setLastModified(oldBase))

            val removed = ExportRetention.cleanupDirectory(dir, nowMs = now)

            assertEquals(3, removed)
            (0 until 3).forEach { i -> assertFalse(File(dir, ownNames[i]).exists()) }
            (3 until 15).forEach { i -> assertTrue("新导出应保留: ${ownNames[i]}", File(dir, ownNames[i]).exists()) }
            assertTrue("窗口内导出应保留", recent.exists())
            assertTrue("非本应用文件必须保留", foreign.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cleanupDirectoryIsSafeOnMissingOrEmptyDirectory() {
        val missing = File(System.getProperty("java.io.tmpdir"), "haiyu-export-retention-missing-${System.nanoTime()}")
        assertEquals(0, ExportRetention.cleanupDirectory(missing, nowMs = now))
        val dir = Files.createTempDirectory("haiyu-export-retention-empty").toFile()
        try {
            assertEquals(0, ExportRetention.cleanupDirectory(dir, nowMs = now))
        } finally {
            dir.deleteRecursively()
        }
    }
}
