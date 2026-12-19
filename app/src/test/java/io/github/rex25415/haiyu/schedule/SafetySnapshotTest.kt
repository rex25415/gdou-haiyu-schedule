package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.SNAPSHOT_SETTINGS_VERSION
import io.github.rex25415.haiyu.schedule.data.SafetySnapshotStore
import io.github.rex25415.haiyu.schedule.data.createFreshSnapshot
import io.github.rex25415.haiyu.schedule.data.versionToken
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.GradeItem
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class SafetySnapshotTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun tempStore(): Pair<SafetySnapshotStore, File> {
        val dir = Files.createTempDirectory("haiyu-safety-snapshot-test").toFile()
        val file = File(dir, "safety.json")
        return SafetySnapshotStore(file, json) to dir
    }

    @Test
    fun saveThenReadInfoKeepsReasonTimestampAndContentSummary() {
        val (store, dir) = tempStore()
        try {
            val snapshot = AppDataSnapshot(
                courses = listOf(
                    CourseItem(
                        name = "高等数学A",
                        dayOfWeek = 1,
                        startSection = 1,
                        endSection = 2,
                        weeks = listOf(1, 2)
                    )
                ),
                grades = listOf(
                    GradeItem(
                        academicYear = "2026-2027",
                        semester = "第一学期",
                        courseName = "高等数学A",
                        score = "90",
                        gradePoint = 4.0,
                        credit = 4.0
                    )
                )
            )
            val saved = store.save(snapshot, "导入同班分享码", nowMs = 123456789L)
            assertNotNull(saved)
            assertEquals(123456789L, saved!!.savedAtMs)
            assertEquals("导入同班分享码", saved.reason)
            assertEquals(1, saved.summary.courseCount)
            assertEquals(1, saved.summary.gradeCount)

            val info = store.readInfo()
            assertNotNull(info)
            assertEquals(1, info!!.summary.courseCount)
            assertEquals(1, info.summary.gradeCount)
            assertTrue(info.summaryText.contains("课表 1 条"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveReplacesOnlySlotAndReadEnvelopeRoundTrips() {
        val (store, dir) = tempStore()
        try {
            val first = AppDataSnapshot(
                courses = listOf(CourseItem(name = "旧课", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1)))
            )
            val second = AppDataSnapshot(
                courses = listOf(CourseItem(name = "新课", dayOfWeek = 2, startSection = 3, endSection = 4, weeks = listOf(2))),
                tasks = emptyList()
            )
            store.save(first, "第一次", 100L)
            store.save(second, "第二次", 200L)
            val envelope = store.readEnvelope()
            assertNotNull(envelope)
            assertEquals(200L, envelope!!.savedAtMs)
            assertEquals("第二次", envelope.reason)
            assertEquals("新课", envelope.snapshot.courses.single().name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptOrEmptyFileIsNotOfferedAsUndo() {
        val (store, dir) = tempStore()
        try {
            val file = File(dir, "safety.json")
            file.writeText("{not-json")
            assertNull(store.readEnvelope())
            assertNull(store.readInfo())

            store.save(AppDataSnapshot(), "空数据", 100L)
            assertNull(store.readEnvelope())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun clearRemovesSnapshotAndNextSaveWorks() {
        val (store, dir) = tempStore()
        try {
            val snapshot = AppDataSnapshot(
                courses = listOf(CourseItem(name = "课程", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1)))
            )
            store.save(snapshot, "加载示例课表", 100L)
            store.clear()
            assertNull(store.readInfo())
            assertNotNull(store.save(snapshot, "清空本地学术数据", 200L))
            assertEquals("清空本地学术数据", store.readInfo()?.reason)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun freshEmptySnapshotIsNotSavedAsUndoSnapshot() {
        val (store, dir) = tempStore()
        try {
            // 仅 settingsVersion=4（+ 安装日期推导的默认学期）的空快照不是可撤销的“实质数据”。
            assertNull(store.save(createFreshSnapshot(LocalDate.of(2027, 3, 1)), "空数据", 100L))
            assertNull(
                store.save(
                    AppDataSnapshot(settings = AppSettings(settingsVersion = SNAPSHOT_SETTINGS_VERSION)),
                    "仅版本号",
                    200L
                )
            )
            assertNull(store.readInfo())
            // settings-only 的既有语义保留。
            assertNotNull(store.save(AppDataSnapshot(settings = AppSettings(reminderEnabled = true)), "提醒设置", 300L))
            assertEquals("提醒设置", store.readInfo()?.reason)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun envelopeVersionTokenChangesOnEverySaveAndLegacyFilesFallBack() {
        val (store, dir) = tempStore()
        try {
            val snapshot = AppDataSnapshot(
                courses = listOf(CourseItem(name = "版本课", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1)))
            )
            // 同一毫秒、同一 reason 的两次写入也必须有不同版本令牌（防 F9 同时间戳被误判为同一份快照）。
            assertNotNull(store.save(snapshot, "清空本地学术数据", 100L))
            val first = store.readEnvelope()!!
            assertTrue(first.version.isNotBlank())
            assertNotNull(
                store.save(
                    snapshot.copy(courses = listOf(CourseItem(name = "更新课", dayOfWeek = 1, startSection = 1, endSection = 2, weeks = listOf(1)))),
                    "清空本地学术数据",
                    100L
                )
            )
            val second = store.readEnvelope()!!
            assertTrue(second.version.isNotBlank())
            assertTrue(first.versionToken() != second.versionToken())

            // 旧版本写出的文件没有 version 字段：解码为 ""，用 savedAtMs/reason 兜底；内容仍可读取。
            val legacyJson = """{"savedAtMs":123,"reason":"旧版撤销","snapshot":{"courses":[{"id":"c1","name":"旧版课","dayOfWeek":1,"startSection":1,"endSection":2,"weeks":[1]}]}}"""
            File(dir, "safety.json").writeText(legacyJson, Charsets.UTF_8)
            val legacy = store.readEnvelope()
            assertNotNull(legacy)
            assertEquals("", legacy!!.version)
            assertEquals("legacy:123:旧版撤销", legacy.versionToken())
            assertEquals("旧版课", legacy.snapshot.courses.single().name)
            // 再保存新快照后版本令牌必变，能拦住“旧版本快照被新操作覆盖”的竞态。
            assertNotNull(store.save(snapshot, "新操作", 200L))
            val replaced = store.readEnvelope()!!
            assertTrue(replaced.versionToken() != legacy.versionToken())
        } finally {
            dir.deleteRecursively()
        }
    }
}
