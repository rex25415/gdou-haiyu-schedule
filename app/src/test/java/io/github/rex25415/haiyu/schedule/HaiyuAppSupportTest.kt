package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.model.BackupContentSummary
import io.github.rex25415.haiyu.schedule.ui.buildFullBackupRestoreMessage
import io.github.rex25415.haiyu.schedule.ui.extractGradeSkipReason
import io.github.rex25415.haiyu.schedule.ui.legacyVersionLabel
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
}
