package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.SafetySnapshotStore
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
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
}
