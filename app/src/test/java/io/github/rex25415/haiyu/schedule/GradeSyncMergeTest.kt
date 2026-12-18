package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.looksLikeServerBreakdown
import io.github.rex25415.haiyu.schedule.data.mergeSyncedGrades
import io.github.rex25415.haiyu.schedule.data.migrateAppSnapshot
import io.github.rex25415.haiyu.schedule.data.migrateLegacyGradeMemos
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.CourseWeekMove
import io.github.rex25415.haiyu.schedule.model.GradeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeSyncMergeTest {

    private fun grade(
        score: String = "92",
        examNature: String = "正常考试",
        breakdown: String = "",
        userMemo: String = "",
        id: String = "g"
    ) = GradeItem(
        id = id,
        academicYear = "2026-2027",
        semester = "第一学期",
        courseName = "海洋科学导论",
        score = score,
        gradePoint = 4.2,
        credit = 3.0,
        examNature = examNature,
        teacher = "张老师",
        breakdown = breakdown,
        userMemo = userMemo
    )

    @Test
    fun resyncUpdatesServerBreakdownButNeverOverwritesUserMemo() {
        val previous = grade(breakdown = "平时:90 · 期末:88", userMemo = "实验占30%，记得带计算器")
        val fresh = grade(breakdown = "平时:95 · 期末:92")

        val merged = mergeSyncedGrades(listOf(previous), listOf(fresh)).single()

        assertEquals("平时:95 · 期末:92", merged.breakdown)
        assertEquals("实验占30%，记得带计算器", merged.userMemo)
    }

    @Test
    fun retakeAndNormalAttemptKeepTheirOwnMemos() {
        val normal = grade(id = "n", examNature = "正常考试", userMemo = "初修备注")
        val retake = grade(id = "r", examNature = "补考", userMemo = "补考备注")
        val freshNormal = grade(id = "n2", examNature = "正常考试")
        val freshRetake = grade(id = "r2", examNature = "补考")

        val merged = mergeSyncedGrades(listOf(normal, retake), listOf(freshRetake, freshNormal))
        assertEquals("补考备注", merged[0].userMemo)
        assertEquals("初修备注", merged[1].userMemo)
    }

    @Test
    fun uniqueLooseMatchKeepsMemoWhenScoreOrTeacherChanges() {
        val previous = grade(score = "92", userMemo = "我的备注")
        val fresh = grade(score = "95").copy(teacher = "李老师")

        val merged = mergeSyncedGrades(listOf(previous), listOf(fresh)).single()

        assertEquals("我的备注", merged.userMemo)
    }

    @Test
    fun ambiguousLooseMatchesDoNotBorrowAnotherRecordsMemo() {
        val oldA = grade(score = "60", userMemo = "A 的备注", id = "a")
        val oldB = grade(score = "70", userMemo = "B 的备注", id = "b")
        val fresh = grade(score = "80", id = "new")

        val merged = mergeSyncedGrades(listOf(oldA, oldB), listOf(fresh)).single()

        assertEquals("", merged.userMemo)
    }

    @Test
    fun blankFreshBreakdownBackfillsPreviousValue() {
        val previous = grade(breakdown = "平时:90", userMemo = "备注")
        val fresh = grade(breakdown = "")

        val merged = mergeSyncedGrades(listOf(previous), listOf(fresh)).single()

        assertEquals("平时:90", merged.breakdown)
        assertEquals("备注", merged.userMemo)
    }

    @Test
    fun serverBreakdownFormatIsRecognizedButUserEditsAreNot() {
        assertTrue(looksLikeServerBreakdown("平时:90 · 期中:88 · 实验:85 · 期末:92"))
        assertTrue(looksLikeServerBreakdown("期末:优秀"))
        // UI 占位示例（带括号/百分号）不是教务生成格式
        assertFalse(looksLikeServerBreakdown("平时95(30%) · 实验90(10%) · 期末85(60%)"))
        // 在标准分项后面追加了手写内容也不能被误判为教务原文
        assertFalse(looksLikeServerBreakdown("平时:90 · 期末:88（老师说会调分）"))
        // 顺序颠倒/重复标签不是教务生成格式
        assertFalse(looksLikeServerBreakdown("期末:92 · 平时:90"))
        assertFalse(looksLikeServerBreakdown("平时:90 · 平时:80"))
    }

    @Test
    fun canonicalServerBreakdownIsNotCopiedIntoUserMemoByMigration() {
        val old = grade(breakdown = "平时:90 · 期中:88 · 实验:85 · 期末:92")
        val migrated = migrateLegacyGradeMemos(listOf(old)).single()

        assertEquals("", migrated.userMemo)
        assertEquals("平时:90 · 期中:88 · 实验:85 · 期末:92", migrated.legacyBreakdown)
    }

    @Test
    fun userWrittenLegacyBreakdownIsMigratedIntoUserMemo() {
        val old = grade(breakdown = "实验占 30%，记得带计算器")
        val migrated = migrateLegacyGradeMemos(listOf(old)).single()

        assertEquals("实验占 30%，记得带计算器", migrated.userMemo)
        assertEquals("实验占 30%，记得带计算器", migrated.legacyBreakdown)
        // 已有 userMemo 时不覆盖、不重复迁移
        val already = grade(breakdown = "平时:90", userMemo = "新备注")
        assertEquals(already, migrateLegacyGradeMemos(listOf(already)).single())
    }

    @Test
    fun canonicalLegacySnapshotIsDroppedWhenFreshServerBreakdownDiffers() {
        val previous = migrateLegacyGradeMemos(listOf(grade(breakdown = "平时:90 · 期末:88")))
        val fresh = grade(breakdown = "平时:95 · 期末:92")
        val merged = mergeSyncedGrades(previous, listOf(fresh)).single()

        assertEquals("", merged.userMemo)
        assertEquals("", merged.legacyBreakdown)
        assertEquals("平时:95 · 期末:92", merged.breakdown)
    }

    @Test
    fun unmigratedLegacyUserTextIsRecoveredOnFirstSyncInsteadOfBeingOverwritten() {
        // 模拟升级时未执行迁移（或格式判断没命中）的旧记录：userMemo 为空，legacyBreakdown 保存旧值
        val old = grade(breakdown = "老师划重点：第 7 章不考").copy(legacyBreakdown = "老师划重点：第 7 章不考")
        val fresh = grade(breakdown = "平时:95 · 期末:92")
        val merged = mergeSyncedGrades(listOf(old), listOf(fresh)).single()

        assertEquals("老师划重点：第 7 章不考", merged.userMemo)
        assertEquals("", merged.legacyBreakdown)
        assertEquals("平时:95 · 期末:92", merged.breakdown)
    }

    @Test
    fun migratedUserMemoSurvivesFirstSyncEvenWhenServerBreakdownUnchanged() {
        val previous = migrateLegacyGradeMemos(listOf(grade(breakdown = "实验占 30%，记得带计算器")))
        val fresh = grade(breakdown = "实验占 30%，记得带计算器")
        val merged = mergeSyncedGrades(previous, listOf(fresh)).single()

        assertEquals("实验占 30%，记得带计算器", merged.userMemo)
        assertEquals("", merged.legacyBreakdown)
    }

    @Test
    fun snapshotMigrationUpgradesVersionGradesAndLegacyMoveScope() {
        val legacyMove = CourseWeekMove(
            id = "m1",
            sourceName = "海洋科学导论",
            sourceDayOfWeek = 1,
            sourceStartSection = 1,
            sourceEndSection = 2,
            sourceWeek = 5,
            targetDayOfWeek = 3,
            targetStartSection = 7,
            targetEndSection = 8,
            targetLocation = "实验楼301"
        )
        val snapshot = AppDataSnapshot(
            courses = listOf(
                CourseItem(
                    id = "src", name = "海洋科学导论", dayOfWeek = 1, startSection = 1, endSection = 2,
                    weeks = (1..16).filter { it != 5 }
                ),
                CourseItem(
                    id = "copy", name = "海洋科学导论", dayOfWeek = 3, startSection = 7, endSection = 8,
                    weeks = listOf(5), isManual = true, rescheduleMoveId = legacyMove.id
                ),
                CourseItem(
                    id = "orphan", name = "旧分享码副本", dayOfWeek = 4, startSection = 1, endSection = 2,
                    weeks = listOf(5), isManual = true, rescheduleMoveId = "missing-move"
                )
            ),
            grades = listOf(grade(breakdown = "我的备忘")),
            settings = AppSettings(
                settingsVersion = 2,
                semesterStartDate = "2025-09-01",
                lastSyncYearCode = "2025-2026",
                lastSyncSemesterCode = "1",
                courseWeekMoves = listOf(legacyMove)
            )
        )

        val migrated = migrateAppSnapshot(snapshot)

        assertEquals(3, migrated.settings.settingsVersion)
        val scoped = migrated.settings.courseWeekMoves.single()
        assertEquals("2025-2026", scoped.scopeYearCode)
        assertEquals("1", scoped.scopeSemesterCode)
        assertEquals("2025-09-01", scoped.scopeSemesterStartDate)
        // 有效副本保留 move 引用；悬空副本降级为普通手工课（同步时会被 manualCourses 保留）
        assertEquals(legacyMove.id, migrated.courses.single { it.id == "copy" }.rescheduleMoveId)
        assertEquals("", migrated.courses.single { it.id == "orphan" }.rescheduleMoveId)
        // 旧手写成绩备忘迁移到 userMemo
        assertEquals("我的备忘", migrated.grades.single().userMemo)
        // 幂等
        assertEquals(migrated, migrateAppSnapshot(migrated))
        // 更早版本（<2）继续沿用 showWeekend = true 的旧迁移
        val v1 = migrateAppSnapshot(
            AppDataSnapshot(settings = AppSettings(settingsVersion = 1, showWeekend = false))
        )
        assertTrue(v1.settings.showWeekend)
        assertEquals(3, v1.settings.settingsVersion)
    }
}
