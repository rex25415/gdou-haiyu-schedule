package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.model.GradeItem
import java.time.LocalDateTime
import java.util.Locale

/**
 * v5 成绩 / 考试页「扫读优先」减重时抽出的纯展示逻辑与小标签。
 *
 * 这里只负责把原有信息压缩成更短的文案 / 更紧凑的结构，不改变任何统计口径、去重算法、
 * 排序、过滤或门禁；长说明的完整原文仍由详情弹窗 / 展开区承载（见对应 Pane 的调用处）。
 */

/** 隐私遮罩临时显示条的主文案：必须完整保留，不能被截断或改写。 */
internal const val GRADES_PRIVACY_ONCE_TEXT = "隐私遮罩已开启 · 成绩仅本次可见"

/** 隐私遮罩临时显示条的操作文案。 */
internal const val GRADES_PRIVACY_HIDE_LABEL = "重新隐藏"

internal fun formatScoreDecimal(value: Double, digits: Int = 2): String =
    String.format(Locale.US, "%.${digits}f", value)

// ---------------------------------------------------------------------------
// 成绩卡：紧凑展示 + 完整说明可达
// ---------------------------------------------------------------------------

/**
 * 成绩卡第二行（性质 · 学分 · 教师）。字段缺失时的跳过规则与原卡片完全一致。
 */
internal fun gradeMetaLine(grade: GradeItem): String = listOfNotNull(
    grade.courseType.takeIf { it.isNotBlank() && it != "无" },
    grade.credit.takeIf { it > 0 }?.let { "${it}学分" },
    grade.teacher.takeIf { it.isNotBlank() && it != "无" }
).joinToString(" · ")

/**
 * 成绩卡的可选单行补充（分项 + 本地备注）。完整内容仍在成绩详情弹窗里分别展示，
 * 这里只截取一行用于扫读，避免每张卡被长备注撑高。
 */
internal fun gradeInlineExtras(grade: GradeItem): String = listOfNotNull(
    grade.breakdown.takeIf { it.isNotBlank() }?.let { "分项：$it" },
    grade.userMemo.takeIf { it.isNotBlank() }?.let { "备忘：$it" }
).joinToString(" · ")

/**
 * 被去重记录（补考 / 重修 / 同课多次考试）的完整说明原文，展示在成绩详情弹窗中。
 */
internal fun gradeDedupFullExplanation(info: SupersededGradeInfo): String {
    val best = info.bestAttempt
    return if (info.isBestPassed) {
        "✓ 已由${best.examNature}(${best.score}分)通过替代 · 不重复计入总学分"
    } else {
        "同课多次考试记录 · 已按最高分(${best.score}分)单次计入总学分"
    }
}

/**
 * 成绩卡上的短去重标签：保留「已去重」这一关键提示，完整说明见详情弹窗。
 */
internal fun compactGradeDedupHint(info: SupersededGradeInfo): String = if (info.isBestPassed) {
    "已去重 · 按${info.bestAttempt.examNature.ifBlank { "补考" }}替代"
} else {
    "已去重 · 仅计最高分"
}

// ---------------------------------------------------------------------------
// GPA 主卡：去重说明摘要 / 详情弹窗文案
// ---------------------------------------------------------------------------

/**
 * 当前「口径与去重详情」的统计范围描述：学期 / 性质筛选 / 搜索词 的组合。
 * 传入的 dedup 必须由同一 `filtered` 结果计算，才能与主卡 Hero 的 GPA、学分、门数一致。
 */
internal fun gpaDedupScopeLabel(
    selectedTerm: String,
    natureFilter: GradeNatureFilter,
    searchQuery: String
): String {
    val parts = ArrayList<String>(3)
    parts += if (selectedTerm == "全部学期") "全部学期" else selectedTerm
    if (natureFilter != GradeNatureFilter.ALL) parts += "性质「${natureFilter.label}」"
    val query = searchQuery.trim()
    if (query.isNotEmpty()) parts += "搜索「$query」"
    return parts.joinToString(" · ")
}

/**
 * 原 GPA 主卡底部去重说明的完整文案（按口径区分）。未做去重时不直接铺在主卡上，
 * 但弹窗里仍可通过 [gpaDedupDetailLines] 查看口径解释。
 * 传入的 [dedup] 应与主卡使用同一统计范围（当前过滤 + 搜索后的成绩），数字才能与 Hero 对上。
 */
internal fun gpaDedupSummaryText(calcMode: GpaCalcMode, dedup: DeduplicatedGradesResult): String = when (calcMode) {
    GpaCalcMode.EFFECTIVE_BEST ->
        "✓ 已自动合并 ${dedup.duplicateCourseCount} 门补考/重修重复记录（剔除重复分母 ${formatScoreDecimal(dedup.duplicateCreditsRemoved)} 学分）"
    GpaCalcMode.PASSED_ONLY ->
        "✓ 仅统计已及格通过课程（共通过 ${dedup.passedGrades.size} 门 · 获 ${formatScoreDecimal(dedup.earnedCredits, 1)} 学分）"
    GpaCalcMode.RAW_ALL ->
        "提示：原始全计包含 ${dedup.duplicateCourseCount} 门初修与补考重复记录（多计 ${formatScoreDecimal(dedup.duplicateCreditsRemoved)} 学分）"
}

/**
 * GPA 主卡单行摘要条的文案：
 * - 当前筛选 / 搜索范围内存在重复记录时，保持原去重说明的完整措辞（主卡单行省略，点按看全文）；
 * - 范围内没有重复记录时给出口径摘要，同样可点开「口径与去重详情」。
 * 传入的 [dedup] 必须由当前过滤 + 搜索后的成绩计算，不能传全量成绩的去重结果。
 */
internal fun gpaDedupStripText(
    calcMode: GpaCalcMode,
    dedup: DeduplicatedGradesResult
): String {
    return if (dedup.duplicateCourseCount > 0) {
        gpaDedupSummaryText(calcMode, dedup)
    } else {
        "口径 · ${calcMode.label} · 去重与统计说明"
    }
}

/**
 * 「口径与去重详情」弹窗正文：当前统计范围 + 口径提示 + 去重/学分统计完整说明。
 * 传入的 [dedup] 必须由当前过滤 + 搜索后的成绩计算，弹窗数字才与 Hero 的 GPA、学分、门数同口径。
 */
internal fun gpaDedupDetailLines(
    calcMode: GpaCalcMode,
    dedup: DeduplicatedGradesResult,
    scopeLabel: String
): List<String> {
    val lines = ArrayList<String>()
    lines += "当前统计范围：$scopeLabel"
    lines += calcMode.shortHint
    when (calcMode) {
        GpaCalcMode.EFFECTIVE_BEST -> {
            lines += if (dedup.duplicateCourseCount > 0) {
                gpaDedupSummaryText(calcMode, dedup)
            } else {
                "当前统计范围内没有补考/重修重复记录，全部有效课程直接计入。"
            }
            lines += "有效计入 ${dedup.effectiveGrades.size} 门 · 已获 ${formatScoreDecimal(dedup.earnedCredits, 1)} 学分 / 修读 ${formatScoreDecimal(dedup.attemptedDistinctCredits, 1)} 学分。"
        }
        GpaCalcMode.PASSED_ONLY -> {
            lines += "已通过 ${dedup.passedGrades.size} 门 · 已获 ${formatScoreDecimal(dedup.earnedCredits, 1)} 学分；未通过及被更高成绩替代的记录不计入。"
            if (dedup.duplicateCourseCount > 0) {
                lines += "已自动合并 ${dedup.duplicateCourseCount} 门补考/重修重复记录（剔除重复分母 ${formatScoreDecimal(dedup.duplicateCreditsRemoved)} 学分）。"
            }
        }
        GpaCalcMode.RAW_ALL -> {
            lines += if (dedup.duplicateCourseCount > 0) {
                "提示：原始全计包含 ${dedup.duplicateCourseCount} 门初修与补考重复记录（多计 ${formatScoreDecimal(dedup.duplicateCreditsRemoved)} 学分）。"
            } else {
                "当前统计范围内没有补考/重修重复记录，原始记录与有效记录一致。"
            }
        }
    }
    lines += "以上数字与主卡 GPA、学分、门数使用同一统计范围。"
    return lines
}

/** 成绩卡上的短去重标签：保留「已去重」提示，完整说明在详情弹窗。 */
@Composable
internal fun GradeDedupTag(
    text: String,
    emphasized: Boolean,
    modifier: Modifier = Modifier
) {
    val container = if (emphasized) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (emphasized) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = container, shape = RoundedCornerShape(5.dp), modifier = modifier) {
        Text(
            text = text,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// 考试页：待考 / 已结束分组与折叠
// ---------------------------------------------------------------------------

/**
 * 考试列表分区：待考（含待定时间、进行中）保持原排序在前，已结束的考试收进独立分组。
 * 是否为「已结束」沿用原判断：有结束时间且结束时间早于 now；待定（无时间）永远算待考。
 */
internal data class ExamSectionPlan(
    val upcoming: List<PreparedExamItem>,
    val past: List<PreparedExamItem>
)

internal fun planExamSections(
    sortedExams: List<PreparedExamItem>,
    now: LocalDateTime
): ExamSectionPlan = ExamSectionPlan(
    upcoming = sortedExams.filter { it.endDateTime == null || !it.endDateTime.isBefore(now) },
    past = sortedExams.filter { it.endDateTime != null && it.endDateTime.isBefore(now) }
)

/** 已结束折叠行主标题。 */
internal fun examPastFoldTitle(pastCount: Int): String = "已结束 $pastCount 场"

/** 已结束折叠行副标题（兼顾待考为 0 的边界）。 */
internal fun examPastFoldSubtitle(
    upcomingCount: Int,
    expanded: Boolean
): String = when {
    expanded -> "已展开 · 点此收起历史考试"
    upcomingCount == 0 -> "本学期考试已全部结束 · 点此展开查看"
    else -> "点此展开查看历史考试与操作"
}

/** 已结束折叠行的操作提示（无障碍 onClickLabel 用）。 */
internal fun examPastFoldActionLabel(expanded: Boolean): String =
    if (expanded) "折叠已结束考试" else "展开已结束考试"
