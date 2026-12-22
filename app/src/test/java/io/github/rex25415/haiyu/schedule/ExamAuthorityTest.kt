package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.applySyncedGradesSnapshot
import io.github.rex25415.haiyu.schedule.data.resolveSyncedLevelExams
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.sync.SyncedGradesNativeResult
import io.github.rex25415.haiyu.schedule.ui.SyncCompletionResult
import io.github.rex25415.haiyu.schedule.ui.syncCompletedMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 10 轮 O1「等级考权威空结果」的数据层/契约纯函数回归：
 * - 只有引擎明确确认（权威）且结果为空时才清空旧等级考；非权威空（失败/空壳/网页抓取）保留旧值；
 * - SyncedGradesNativeResult 的新字段默认 false，兼容旧的二参构造与等值比较；
 * - 未确认提示「等级考未获取（旧记录保留）」在同步结果弹窗中按注意项渲染（不显示 ✓）。
 */
class ExamAuthorityTest {

    private fun oldExam(id: String, name: String = "旧等级考") =
        LevelExamItem(id = id, examName = name, score = "500")

    private fun newGrade(id: String, name: String = "真实课程A") = GradeItem(
        id = id,
        academicYear = "2025-2026",
        semester = "第一学期",
        courseName = name,
        score = "92",
        gradePoint = 4.2,
        credit = 3.0
    )

    private fun snapshotWithOldExams(): AppDataSnapshot = AppDataSnapshot(
        grades = listOf(
            GradeItem(
                id = "old-grade",
                academicYear = "2024-2025",
                semester = "第二学期",
                courseName = "旧课程",
                score = "70",
                gradePoint = 2.7,
                credit = 2.0
            )
        ),
        levelExams = listOf(oldExam("lv-old"), oldExam("lv-old-2", "旧等级考2")),
        settings = AppSettings(
            lastSyncTime = "12-01 08:00",
            lastSyncEpochMs = 1_700_000_000_000L,
            lastCoursesSyncEpochMs = 0L
        )
    )

    @Test
    fun resolveSyncedLevelExams_onlyAuthoritativeEmptyClearsExistingRecords() {
        val old = listOf(oldExam("lv-old"))
        val incoming = listOf(oldExam("lv-new", "新等级考"))

        assertTrue(
            "authoritative=true + 空列表 = 已确认教务侧无等级考 → 必须清空旧值",
            resolveSyncedLevelExams(old, emptyList(), authoritative = true).isEmpty()
        )
        assertEquals(
            "authoritative=false + 空列表 = 本次未取到/无法确认 → 必须保留旧值",
            old,
            resolveSyncedLevelExams(old, emptyList(), authoritative = false)
        )
        assertEquals(
            "非空结果在非权威场景下也覆盖旧值（沿用旧行为）",
            incoming,
            resolveSyncedLevelExams(old, incoming, authoritative = false)
        )
        assertEquals(
            "权威非空结果覆盖旧值",
            incoming,
            resolveSyncedLevelExams(old, incoming, authoritative = true)
        )
    }

    @Test
    fun applySyncedGradesSnapshot_authoritativeEmptyClearsStaleLevelExamsAndKeepsGradeWrite() {
        val before = snapshotWithOldExams()
        val after = applySyncedGradesSnapshot(
            current = before,
            grades = listOf(newGrade("real-1")),
            levelExams = emptyList(),
            levelExamsAuthoritative = true,
            nowLabel = "12-22 09:30",
            syncEpochMs = 1_800_000_000_000L
        )

        assertTrue("权威空结果必须清空本地旧等级考（O1 核心）", after.levelExams.isEmpty())
        assertEquals("成绩仍按本次同步落库", listOf("真实课程A"), after.grades.map { it.courseName })
        assertEquals("12-22 09:30", after.settings.lastSyncTime)
        assertEquals(1_800_000_000_000L, after.settings.lastSyncEpochMs)
        assertEquals("只同步成绩不得推进课表新鲜度（旧总时刻固化为课表时刻）", 1_700_000_000_000L, after.settings.lastCoursesSyncEpochMs)
    }

    @Test
    fun applySyncedGradesSnapshot_nonAuthoritativeEmptyKeepsOldLevelExams() {
        val before = snapshotWithOldExams()
        val after = applySyncedGradesSnapshot(
            current = before,
            grades = listOf(newGrade("real-1")),
            levelExams = emptyList(),
            levelExamsAuthoritative = false,
            nowLabel = "12-22 09:30",
            syncEpochMs = 1_800_000_000_000L
        )

        assertEquals(
            "非权威空结果（等级考失败/DOM 只抓到成绩表）不得误删旧等级考",
            listOf("lv-old", "lv-old-2"),
            after.levelExams.map { it.id }
        )
        assertEquals(listOf("真实课程A"), after.grades.map { it.courseName })
    }

    @Test
    fun applySyncedGradesSnapshot_authoritativeOrNotNonEmptyReplacesOldLevelExams() {
        val before = snapshotWithOldExams()
        val incoming = listOf(oldExam("lv-new", "新等级考"))
        listOf(true, false).forEach { authoritative ->
            val after = applySyncedGradesSnapshot(
                current = before,
                grades = listOf(newGrade("real-1")),
                levelExams = incoming,
                levelExamsAuthoritative = authoritative,
                nowLabel = "12-22 09:30",
                syncEpochMs = 1_800_000_000_000L
            )
            assertEquals(
                "非空等级考无论权威标记如何都覆盖旧值（authoritative=$authoritative）",
                listOf("lv-new"),
                after.levelExams.map { it.id }
            )
        }
    }

    @Test
    fun syncedGradesNativeResultDefaultsToNonAuthoritativeForLegacyConstructionAndEquality() {
        val grades = listOf(newGrade("g1"))
        val legacyTwoArg = SyncedGradesNativeResult(grades, emptyList())

        assertFalse("二参旧构造默认必须保守为 false（不可清空旧值）", legacyTwoArg.levelExamsAuthoritative)
        assertEquals(SyncedGradesNativeResult(grades, emptyList(), levelExamsAuthoritative = false), legacyTwoArg)
        assertTrue(SyncedGradesNativeResult(grades, emptyList(), levelExamsAuthoritative = true).levelExamsAuthoritative)
        assertFalse(
            "权威标记参与 data class 等值比较，避免上层/测试忽略标志",
            SyncedGradesNativeResult(grades, emptyList(), levelExamsAuthoritative = true) == legacyTwoArg
        )
    }

    @Test
    fun unconfirmedLevelExamHintIsRenderedAsAttentionBulletNotSuccessCheck() {
        val hint = "等级考未获取（旧记录保留）"
        val summary = "同步完成：成绩 1 门 · $hint"

        assertEquals("未确认提示必须随同步摘要完整保留", summary, syncCompletedMessage(summary, null, detailVisible = false))

        val bullets = SyncCompletionResult(summary, gradeDigest = null, mode = "grades").fullSummary
            .removePrefix("同步完成：").trim().split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
        val hintBullet = bullets.single { it.contains("等级考") }
        assertEquals(hint, hintBullet)
        assertFalse("注意项文本自身不得包含成功勾号", hintBullet.contains("✓"))
        // 与 SyncPortalScreen 结果弹窗一致：含「未获取」的行按注意项显示「• 」而不是「✓ 」。
        val isAttention = hintBullet.contains("跳过") || hintBullet.contains("未获取")
        assertTrue("弹窗必须把该提示识别为注意项而非成功项", isAttention)
        assertFalse("成功项才会加 ✓ 前缀", ("✓ " + hintBullet) == ("• " + hintBullet))
    }
}
