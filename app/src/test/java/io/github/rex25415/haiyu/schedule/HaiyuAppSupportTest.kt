package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.ui.SyncCompletionResult
import io.github.rex25415.haiyu.schedule.ui.buildFullBackupRestoreMessage
import io.github.rex25415.haiyu.schedule.ui.extractGradeSkipReason
import io.github.rex25415.haiyu.schedule.ui.legacyVersionLabel
import io.github.rex25415.haiyu.schedule.ui.syncCompletedMessage
import io.github.rex25415.haiyu.schedule.ui.syncCompletionFooter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 根编排层拆出的纯 helper 回归：只锁住原 HaiyuApp 内联逻辑的文本/解析结果，不涉及 Compose。
 */
class HaiyuAppSupportTest {

    @Test
    fun gradeSkipReasonExtractsFirstTrimmedMatch() {
        assertEquals("尚无成绩记录", extractGradeSkipReason("同步完成，成绩跳过(尚无成绩记录)"))
        assertEquals("A", extractGradeSkipReason("成绩跳过(A)；成绩跳过(B)"))
        assertEquals("尚未发布", extractGradeSkipReason("成绩跳过( 尚未发布 )"))
        assertNull(extractGradeSkipReason("同步完成，没有跳过"))
        assertNull(extractGradeSkipReason(""))
    }

    @Test
    fun legacyVersionLabelStripsSingleLeadingV() {
        assertEquals("2.7.0", legacyVersionLabel("v2.7.0"))
        assertEquals("2.6.1", legacyVersionLabel("V2.6.1"))
        assertEquals("3.075", legacyVersionLabel("3.075"))
        assertEquals("", legacyVersionLabel(""))
    }

    @Test
    fun fullBackupRestoreMessageMatchesLegacyWordingForFullBackup() {
        val backup = BackupContentSummary(
            courseCount = 2,
            practiceCourseCount = 1,
            gradeCount = 3,
            levelExamCount = 1,
            examCount = 1,
            taskCount = 4,
            isRecoverable = true
        )
        val local = BackupContentSummary(
            courseCount = 5,
            gradeCount = 6,
            examCount = 2,
            taskCount = 7,
            isRecoverable = true
        )
        val text = buildFullBackupRestoreMessage("我的备份.hy", backup, local)
        assertTrue(text.startsWith("将从「我的备份.hy」恢复，并替换本机现有数据。\n"))
        assertTrue(text.contains("备份内容：课表 2 条 · 实践 1 条 · 成绩 3 门 · 等级考 1 项 · 考试 1 场 · 作业 4 项。\n"))
        assertTrue(text.contains("本机现有：课表 5 条、成绩 6 门、考试 2 场、作业 7 项。\n"))
        assertFalse(text.contains("仅含个性化设置"))
        assertTrue(
            text.endsWith(
                "建议先导出当前全量备份；确认后会先保存操作前快照，可在「设置 → 外观、备份与关于 → 桌面小组件与数据备份」撤销上一次批量覆盖。"
            )
        )
    }

    @Test
    fun fullBackupRestoreMessageWarnsForSettingsOnlyBackupAndUsesFallbackName() {
        val backup = BackupContentSummary(
            hasNoAcademicData = true,
            isSettingsOnly = true,
            isRecoverable = true
        )
        val text = buildFullBackupRestoreMessage("   ", backup, BackupContentSummary())
        assertTrue(text.startsWith("将从所选备份文件恢复，并替换本机现有数据。\n"))
        assertTrue(text.contains("备份内容：仅含个性化设置（无课表/实践/成绩/等级考/考试/作业）。\n"))
        assertFalse(text.contains("本机现有："))
        assertTrue(text.contains("注意：该备份仅含个性化设置，不含课表/成绩/考试/作业；恢复会清空本机现有学业数据。\n"))
    }

    @Test
    fun fullBackupRestoreMessageTruncatesLongDisplayNameTo48Chars() {
        val longName = "备份".repeat(40)
        val backup = BackupContentSummary(hasNoAcademicData = true, isRecoverable = true)
        val text = buildFullBackupRestoreMessage(longName, backup, BackupContentSummary())
        val expectedName = longName.take(48)
        assertTrue(text.contains("「$expectedName」"))
        assertFalse(text.contains("「${expectedName}备份」"))
        assertTrue(text.contains("备份内容：不含任何可恢复数据。\n"))
    }

    // ------------------------------------------------------------ U2 同步完成摘要不丢

    @Test
    fun syncCompletedMessageKeepsFullSummaryAndGradeDigestWhenResultDialogIsHidden() {
        val summary = "同步完成：课表 24 条 · 成绩 8 门 · 考试 3 场"
        val digest = "成绩有更新：新增 1 门（海洋科学导论）"

        // 已切走教务 Tab（结果对话框不可见）：必须带完整摘要 + 「成绩有更新」digest。
        val toastWithDigest = syncCompletedMessage(summary, digest, detailVisible = false)
        assertEquals("$summary · $digest", toastWithDigest)
        assertTrue(toastWithDigest!!.contains("课表 24 条"))
        assertTrue(toastWithDigest.contains("成绩有更新："))
        // 不再退化为旧的短 toast。
        assertFalse(toastWithDigest.contains("数据已离线保存"))

        // 无成绩变化时仍带完整摘要。
        assertEquals(summary, syncCompletedMessage(summary, null, detailVisible = false))
        assertEquals(summary, syncCompletedMessage(summary, "   ", detailVisible = false))

        // 仅成绩路径：引擎摘要（含门数/等级考）+ 成绩变化摘要。
        val gradesSummary = "同步完成：成绩 12 门 · 等级考 2 项"
        assertEquals(
            "$gradesSummary · $digest",
            syncCompletedMessage(gradesSummary, digest, detailVisible = false)
        )

        // 活跃页正展示结果对话框（含 digest）：不重复 toast。
        assertNull(syncCompletedMessage(summary, digest, detailVisible = true))
        assertNull(syncCompletedMessage(summary, null, detailVisible = true))

        // 首尾空白裁剪；无摘要只有 digest 时仅报 digest；两者皆空回退兜底文案。
        assertEquals("$summary · $digest", syncCompletedMessage("  $summary  ", "  $digest  ", detailVisible = false))
        assertEquals(digest, syncCompletedMessage("   ", digest, detailVisible = false))
        assertEquals("同步完成，数据已离线保存", syncCompletedMessage("", null, detailVisible = false))
        assertEquals("同步完成，数据已离线保存", syncCompletedMessage("  ", "  ", detailVisible = false))
    }

    @Test
    fun syncCompletionResultFullSummaryJoinsSummaryAndDigestWithMiddleDot() {
        val summary = "同步完成：成绩 8 门"
        val digest = "成绩有更新：新增 1 门（海洋科学导论）"
        assertEquals("$summary · $digest", SyncCompletionResult(summary, digest, "grades").fullSummary)
        // 弹窗按 " · " 切 bullet：digest 自身不得含 " · "
        val bullets = SyncCompletionResult(summary, digest, "grades").fullSummary
            .removePrefix("同步完成：").split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(listOf("成绩 8 门", "成绩有更新：新增 1 门（海洋科学导论）"), bullets)
        assertEquals("同步完成：课表 24 条", SyncCompletionResult(" 同步完成：课表 24 条 ", null).fullSummary)
        assertEquals("同步完成：课表 24 条", SyncCompletionResult("同步完成：课表 24 条", "   ").fullSummary)
        assertEquals("", SyncCompletionResult("", null).fullSummary)
        assertEquals("all", SyncCompletionResult("x").mode)
    }

    // ------------------------------------------------------------ 同步结果脚注按模式准确

    @Test
    fun syncCompletionFooterMatchesActualSyncMode() {
        val campus = "湖光校区"
        // 全量 / 仅课表：真实课表落库，沿用「应用当前校区作息并刷新小组件」原文案。
        assertEquals("已自动应用「湖光校区」作息规则并刷新桌面小组件。", syncCompletionFooter("all", campus))
        assertEquals("已自动应用「湖光校区」作息规则并刷新桌面小组件。", syncCompletionFooter("courses", campus))
        assertTrue(syncCompletionFooter("all", "海滨校区").contains("「海滨校区」"))
        assertTrue(syncCompletionFooter("courses", "阳江校区").contains("「阳江校区」"))

        // 全量同步部分成功（课表模块失败、成绩/考试成功）：不得声称已应用作息规则/刷新小组件（Critic C2）。
        val partial = syncCompletionFooter("all", campus, coursesApplied = false)
        assertTrue("课表未落库时必须如实说明课表未更新：$partial", partial.contains("课表未更新"))
        assertTrue("仍应说明本次已保存的数据：$partial", partial.contains("已保存到本机"))
        assertFalse("课表失败不得写已自动应用作息规则：$partial", partial.contains("已自动应用"))
        assertFalse("课表失败不得写刷新桌面小组件：$partial", partial.contains("刷新桌面小组件"))
        assertFalse("课表失败脚注不应展示校区名：$partial", partial.contains(campus))
        val partialCourses = syncCompletionFooter("courses", campus, coursesApplied = false)
        assertTrue(partialCourses.contains("课表未更新"))
        assertFalse(partialCourses.contains("已自动应用"))

        // 仅成绩：成绩已保存类文案，不得宣称已应用作息规则或刷新小组件。
        val grades = syncCompletionFooter("grades", campus)
        assertTrue("仅成绩脚注应说明成绩已保存：$grades", grades.contains("成绩") && grades.contains("已保存到本机"))
        assertFalse("仅成绩同步不得写已自动应用作息规则：$grades", grades.contains("已自动应用"))
        assertFalse("仅成绩同步不刷新桌面小组件：$grades", grades.contains("刷新桌面小组件"))
        assertFalse("仅成绩脚注不应展示校区名：$grades", grades.contains(campus))

        // 仅考试：考试安排已保存类文案，同样不宣称改作息/刷小组件。
        val exams = syncCompletionFooter("exams", campus)
        assertTrue("仅考试脚注应说明考试安排已保存：$exams", exams.contains("考试安排") && exams.contains("已保存到本机"))
        assertFalse("仅考试同步不得写已自动应用作息规则：$exams", exams.contains("已自动应用"))
        assertFalse("仅考试同步不刷新桌面小组件：$exams", exams.contains("刷新桌面小组件"))
        assertFalse("仅考试脚注不应展示校区名：$exams", exams.contains(campus))

        // 未知模式：保守兜底，不承诺作息/小组件。
        val unknown = syncCompletionFooter("unknown", campus)
        assertTrue(unknown.contains("已保存到本机"))
        assertFalse(unknown.contains("已自动应用") || unknown.contains("刷新桌面小组件"))
    }
}
