package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.GraduationCreditTargets
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.OfficialCreditAuditSnapshot
import kotlinx.coroutines.launch
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialInsetPill
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialTonalCard
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import io.github.rex25415.haiyu.schedule.ui.theme.haiyuSemanticColors
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import java.util.Locale

internal fun parseScoreNumeric(score: String): Double? {
    score.trim().toDoubleOrNull()?.let { return it }
    return when (score.trim()) {
        "优秀", "优" -> 95.0
        "良好", "良" -> 85.0
        "中等", "中" -> 75.0
        "及格", "合格", "通过", "免修" -> 65.0
        "不及格", "不合格", "缺考", "舞弊", "取消资格" -> 0.0
        else -> null
    }
}

internal fun isGradePassed(grade: GradeItem): Boolean {
    if (grade.gradePoint > 0.0) return true
    val num = parseScoreNumeric(grade.score) ?: return false
    return num >= 60.0
}

private val PRACTICE_COURSE_NAME_RE =
    Regex("实验|实训|实习|训练|军事技能|军训|课程设计|毕业设计|毕业论文|社会实践|金工")

/**
 * GDOU Zhengfang's kcxzmc field only labels courses as "必修"/"任选"/"限选", while practical training
 * and laboratory courses (e.g. 大学物理实验II, 海上求生训练, 基本安全训练, 工程训练) are identified by course name.
 */
internal fun isPracticeOrExperimentGrade(grade: GradeItem): Boolean {
    val t = grade.courseType.trim()
    if (t.contains("实践") || t.contains("实验")) return true
    return PRACTICE_COURSE_NAME_RE.containsMatchIn(grade.courseName)
}

internal enum class GpaCalcMode(val label: String, val shortHint: String) {
    EFFECTIVE_BEST("有效去重", "同名课初修与补考/重修自动取最佳成绩，不重复双倍计入挂科学分"),
    PASSED_ONLY("仅已通过", "仅统计已及格通过（拿到学分）的课程均绩与已获学分"),
    RAW_ALL("原始全计", "教务原始成绩单全部记录不合并直接算术加权")
}

internal data class SupersededGradeInfo(
    val bestAttempt: GradeItem,
    val isBestPassed: Boolean
)

internal data class DeduplicatedGradesResult(
    val effectiveGrades: List<GradeItem>,
    val passedGrades: List<GradeItem>,
    val supersededByMap: Map<String, SupersededGradeInfo>,
    val earnedCredits: Double,
    val attemptedDistinctCredits: Double,
    val duplicateCreditsRemoved: Double,
    val duplicateCourseCount: Int,
    val makeupRecoveredCourses: List<GradeItem>
)

/**
 * Deduplicates multi-attempt courses (initial exam + 补考/重修) returned by Zhengfang's raw grade list.
 * Without deduplication, a 4.5-credit course that failed in initial exam and makeup exam would be
 * counted as 9.0 credits of 0.0 GPA, and a course passed in makeup exam (e.g. 37 -> 96) would still
 * carry its old 1.0 credit of 0.0 GPA in the denominator.
 */
internal fun deduplicateEffectiveGrades(grades: List<GradeItem>): DeduplicatedGradesResult {
    val grouped = grades.groupBy { g ->
        if (g.isSimulated) "__sim_${g.id}" else g.courseName.trim()
    }
    val effective = ArrayList<GradeItem>(grouped.size)
    val supersededMap = LinkedHashMap<String, SupersededGradeInfo>()
    var duplicateCrRemoved = 0.0
    var duplicateCourses = 0
    val recovered = ArrayList<GradeItem>()

    val attemptComparator = Comparator<GradeItem> { a, b ->
        val passCmp = isGradePassed(a).compareTo(isGradePassed(b))
        if (passCmp != 0) return@Comparator passCmp
        val gpCmp = a.gradePoint.compareTo(b.gradePoint)
        if (gpCmp != 0) return@Comparator gpCmp
        val scA = parseScoreNumeric(a.score) ?: -1.0
        val scB = parseScoreNumeric(b.score) ?: -1.0
        val scCmp = scA.compareTo(scB)
        if (scCmp != 0) return@Comparator scCmp
        "${a.academicYear} ${a.semester}".compareTo("${b.academicYear} ${b.semester}")
    }

    for ((_, group) in grouped) {
        if (group.size <= 1) {
            effective.addAll(group)
        } else {
            duplicateCourses++
            val best = group.maxWith(attemptComparator)
            val bestPassed = isGradePassed(best)
            effective.add(best)
            var hadFailedAttempt = false
            for (item in group) {
                if (!isGradePassed(item)) hadFailedAttempt = true
                if (item.id != best.id) {
                    supersededMap[item.id] = SupersededGradeInfo(bestAttempt = best, isBestPassed = bestPassed)
                    if (item.credit > 0.0) {
                        duplicateCrRemoved += item.credit
                    }
                }
            }
            if (bestPassed && hadFailedAttempt) {
                recovered.add(best)
            }
        }
    }

    val passed = effective.filter { isGradePassed(it) }
    val earnedCr = passed.filter { it.credit > 0.0 }.sumOf { it.credit }
    val attemptedCr = effective.filter { it.credit > 0.0 }.sumOf { it.credit }

    return DeduplicatedGradesResult(
        effectiveGrades = effective,
        passedGrades = passed,
        supersededByMap = supersededMap,
        earnedCredits = earnedCr,
        attemptedDistinctCredits = attemptedCr,
        duplicateCreditsRemoved = duplicateCrRemoved,
        duplicateCourseCount = duplicateCourses,
        makeupRecoveredCourses = recovered
    )
}

internal data class GradeStatMetrics(
    val gpa: Double,
    val weightedAvgScore: Double,
    val totalCredits: Double,
    val earnedCredits: Double,
    val courseCount: Int
)

internal fun computeGradeMetrics(
    grades: List<GradeItem>,
    mode: GpaCalcMode = GpaCalcMode.EFFECTIVE_BEST
): GradeStatMetrics {
    val dedup = deduplicateEffectiveGrades(grades)
    val targetList = when (mode) {
        GpaCalcMode.EFFECTIVE_BEST -> dedup.effectiveGrades
        GpaCalcMode.PASSED_ONLY -> dedup.passedGrades
        GpaCalcMode.RAW_ALL -> grades
    }
    var totalCr = 0.0
    var weightedGp = 0.0
    var weightedScore = 0.0
    var numericCr = 0.0
    for (g in targetList) {
        if (g.credit > 0.0) {
            totalCr += g.credit
            weightedGp += g.gradePoint * g.credit
            val num = parseScoreNumeric(g.score)
            if (num != null) {
                weightedScore += num * g.credit
                numericCr += g.credit
            }
        }
    }
    val gpa = if (totalCr > 0.0) weightedGp / totalCr else 0.0
    val avg = if (numericCr > 0.0) weightedScore / numericCr else 0.0
    return GradeStatMetrics(
        gpa = gpa,
        weightedAvgScore = avg,
        totalCredits = totalCr,
        earnedCredits = dedup.earnedCredits,
        courseCount = targetList.size
    )
}

/**
 * Full-depth academic analytics bottom sheet keeping the main grades ledger uncluttered while
 * offering authentic deduplicated semester GPA sparklines, graduation credit audit bars, CET/NCRE archives, and GPA planning.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AcademicAnalyticsBottomSheet(
    grades: List<GradeItem>,
    levelExams: List<LevelExamItem>,
    creditTargets: GraduationCreditTargets,
    onOpenEditTargets: () -> Unit,
    onDismiss: () -> Unit,
    officialCreditAudit: OfficialCreditAuditSnapshot? = null,
    onSyncOfficialCreditAudit: (suspend () -> Result<String>)? = null
) {
    val dedup = remember(grades) { deduplicateEffectiveGrades(grades) }
    val effectiveGrades = dedup.effectiveGrades

    val termGpaSeries = remember(effectiveGrades) {
        effectiveGrades
            .filter { it.credit > 0.0 }
            .groupBy { "${it.academicYear} ${it.semester}" }
            .entries
            .sortedBy { (k, _) -> k }
            .mapNotNull { (termKey, list) ->
                val cr = list.sumOf { it.credit }
                if (cr <= 0.0) null else {
                    val gp = list.sumOf { it.gradePoint * it.credit } / cr
                    val shortLabel = termKey
                        .replace("20", "")
                        .replace(" 第一学期", "①")
                        .replace(" 第二学期", "②")
                        .replace(" 第三学期", "③")
                    shortLabel to gp
                }
            }
    }

    val creditByCategory = remember(dedup.passedGrades) {
        dedup.passedGrades
            .filter { it.credit > 0.0 }
            .groupBy { g ->
                val raw = g.courseType.trim()
                when {
                    isPracticeOrExperimentGrade(g) -> "实践/实验"
                    raw.isBlank() -> "其他课程"
                    raw.contains("必修") -> "必修理论"
                    raw.contains("通识") || raw.contains("公选") || raw.contains("任选") -> "通识/公选"
                    raw.contains("选修") || raw.contains("限选") -> "专业选修"
                    else -> raw.take(6)
                }
            }
            .map { (cat, list) -> Triple(cat, list.sumOf { it.credit }, list.size) }
            .sortedByDescending { it.second }
    }

    val effectiveMetrics = remember(grades) {
        computeGradeMetrics(grades, GpaCalcMode.EFFECTIVE_BEST)
    }
    val passedMetrics = remember(grades) {
        computeGradeMetrics(grades, GpaCalcMode.PASSED_ONLY)
    }

    val lowScoreCourses = remember(effectiveGrades) {
        effectiveGrades.filter { g ->
            g.credit > 0.0 && !g.isSimulated && !isGradePassed(g)
        }
    }

    val earnedMap = remember(dedup.passedGrades, creditTargets) {
        val valid = dedup.passedGrades.filter { it.credit > 0.0 }
        val total = valid.sumOf { it.credit }
        val prac = valid.filter { isPracticeOrExperimentGrade(it) }.sumOf { it.credit }
        val nonPrac = valid.filterNot { isPracticeOrExperimentGrade(it) }
        val comp = nonPrac.filter { it.courseType.contains("必修") }.sumOf { it.credit }
        val gen = nonPrac.filter {
            it.courseType.contains("通识") || it.courseType.contains("公选") || it.courseType.contains("任选")
        }.sumOf { it.credit }
        val elec = (total - prac - comp - gen).coerceAtLeast(0.0)
        listOf(
            Triple("毕业总学分 (已获)", total, creditTargets.totalRequired),
            Triple("必修理论课学分", comp, creditTargets.compulsoryRequired),
            Triple("专业选修学分", elec, creditTargets.electiveRequired),
            Triple("通识/公选学分", gen, creditTargets.generalRequired),
            Triple("实践/实验教学环节", prac, creditTargets.practiceRequired)
        )
    }

    var targetGpaInput by remember { mutableStateOf("2.5") }
    var futureCreditsInput by remember { mutableStateOf("20") }
    var showLowScoreList by remember { mutableStateOf(false) }
    var isSyncingAudit by remember { mutableStateOf(false) }
    var auditSyncMsg by remember { mutableStateOf<String?>(null) }
    var auditSyncIsError by remember { mutableStateOf(false) }
    var showLocalEstimateFallback by remember { mutableStateOf(false) }
    val auditScope = rememberCoroutineScope()

    val cs = MaterialTheme.colorScheme
    val isDark = cs.isDarkSurfaceScheme()
    val semantic = haiyuSemanticColors(isDark)
    val reducedMotion = LocalReducedMotion.current

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        containerColor = cs.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EditorialSheetHeader(
                overline = "学业 · 全景分析",
                title = "学业全景分析报告",
                trailing = {
                    EditorialInsetPill(
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer
                    ) {
                        Text(
                            text = "有效 GPA ${String.format(Locale.US, "%.2f", effectiveMetrics.gpa)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            )

            // Authentic Deduplication & Passed Summary Banner
            EditorialTonalCard(
                shape = RoundedCornerShape(14.dp),
                containerColor = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "已获 ${String.format(Locale.US, "%.1f", dedup.earnedCredits)} 分 · 修读 ${String.format(Locale.US, "%.1f", dedup.attemptedDistinctCredits)} 分 · 已通过 GPA\u00A0${String.format(Locale.US, "%.2f", passedMetrics.gpa)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface
                    )
                    if (dedup.duplicateCourseCount > 0) {
                        Text(
                            text = buildString {
                                append("智能校准：已自动合并 ${dedup.duplicateCourseCount} 门课程的初修与补考/重修重复记录（剔除重复累加学分 ${String.format(Locale.US, "%.2f", dedup.duplicateCreditsRemoved)} 分）")
                                if (dedup.makeupRecoveredCourses.isNotEmpty()) {
                                    append("，其中 ${dedup.makeupRecoveredCourses.size} 门已通过补考/重修消警（${dedup.makeupRecoveredCourses.joinToString("、") { it.courseName }}）。")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }

            // 1. GPA Trend Sparkline (EA-13: density-aware dp.toPx(), smooth cubic Bézier + gradient fill + dashed reference lines)
            if (termGpaSeries.size >= 2) {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        EditorialOverline(text = "各学期有效 GPA 走势（共 ${termGpaSeries.size} 学期）")
                        Spacer(modifier = Modifier.height(8.dp))
                        val lineColor = cs.primary
                        val dotFill = cs.surfaceContainerLowest
                        val gridColor = cs.outlineVariant.copy(alpha = 0.55f)
                        val minRaw = termGpaSeries.minOf { it.second }
                        val maxRaw = termGpaSeries.maxOf { it.second }
                        val maxIndex = termGpaSeries.indexOfFirst { it.second == maxRaw }
                        val minGpa = (minRaw - 0.35).coerceAtLeast(0.0)
                        val maxGpa = (maxRaw + 0.35).coerceAtMost(5.0)
                        val span = (maxGpa - minGpa).coerceAtLeast(0.5)

                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(104.dp)
                                .padding(top = 8.dp, bottom = 6.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            val dashEffect = PathEffect.dashPathEffect(
                                floatArrayOf(4.dp.toPx(), 4.dp.toPx()),
                                0f
                            )
                            // Bottom baseline
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, h),
                                end = Offset(w, h),
                                strokeWidth = 1.dp.toPx()
                            )
                            // Reference dashed lines (3.0 / 4.0 if inside range, otherwise midpoint)
                            val refValues = listOf(3.0, 4.0).filter { it > minGpa + 0.08 && it < maxGpa - 0.08 }
                            if (refValues.isNotEmpty()) {
                                refValues.forEach { ref ->
                                    val ry = h * (1f - ((ref - minGpa) / span).toFloat().coerceIn(0f, 1f))
                                    drawLine(
                                        color = gridColor,
                                        start = Offset(0f, ry),
                                        end = Offset(w, ry),
                                        strokeWidth = 1.dp.toPx(),
                                        pathEffect = dashEffect
                                    )
                                }
                            } else {
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, h * 0.5f),
                                    end = Offset(w, h * 0.5f),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = dashEffect
                                )
                            }

                            val colW = w / termGpaSeries.size.coerceAtLeast(1)
                            val pts = termGpaSeries.mapIndexed { idx, (_, gp) ->
                                val x = colW * (idx + 0.5f)
                                val ratio = ((gp - minGpa) / span).toFloat().coerceIn(0f, 1f)
                                val y = h * (1f - ratio)
                                Offset(x, y)
                            }
                            val curvePath = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 0 until pts.lastIndex) {
                                    val p0 = pts[i]
                                    val p1 = pts[i + 1]
                                    val midX = (p0.x + p1.x) / 2f
                                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                                }
                            }
                            val fillPath = Path().apply {
                                addPath(curvePath)
                                lineTo(pts.last().x, h)
                                lineTo(pts.first().x, h)
                                close()
                            }
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(lineColor.copy(alpha = 0.14f), Color.Transparent),
                                    startY = 0f,
                                    endY = h
                                )
                            )
                            drawPath(
                                path = curvePath,
                                color = lineColor,
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                            pts.forEachIndexed { idx, pt ->
                                val isPeak = idx == maxIndex
                                if (isPeak) {
                                    drawCircle(
                                        color = lineColor.copy(alpha = 0.18f),
                                        radius = 8.dp.toPx(),
                                        center = pt
                                    )
                                }
                                drawCircle(
                                    color = lineColor,
                                    radius = (if (isPeak) 5.dp else 4.dp).toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = dotFill,
                                    radius = (if (isPeak) 2.2.dp else 2.dp).toPx(),
                                    center = pt
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { base ->
                                    if (termGpaSeries.size >= 5 || androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.2f) {
                                        base.horizontalScroll(rememberScrollState())
                                    } else {
                                        base
                                    }
                                }
                        ) {
                            val scrollLabels = termGpaSeries.size >= 5 || androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.2f
                            termGpaSeries.forEachIndexed { idx, (label, gp) ->
                                val isPeak = idx == maxIndex
                                Column(
                                    modifier = if (scrollLabels) Modifier.widthIn(min = 52.dp).padding(horizontal = 3.dp) else Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.2f", gp),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = if (isPeak) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isPeak) cs.primary else cs.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = label,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Graduation Credit Progress Audit + Official Curriculum Sync
            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val officialModules = officialCreditAudit?.modules.orEmpty()
                    val hasOfficialAudit = officialModules.isNotEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EditorialOverline(
                            text = if (hasOfficialAudit && !showLocalEstimateFallback) {
                                "官方培养方案毕业学分进度"
                            } else {
                                "毕业学分修读进度审计"
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (hasOfficialAudit) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button) {
                                        showLocalEstimateFallback = !showLocalEstimateFallback
                                    }
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (showLocalEstimateFallback) "看官方方案 →" else "看本地估算 →",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button, onClick = onOpenEditTargets)
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "设置目标 →",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary
                                )
                            }
                        }
                    }

                    if (onSyncOfficialCreditAudit != null) {
                        OutlinedButton(
                            onClick = {
                                if (!isSyncingAudit) {
                                    isSyncingAudit = true
                                    auditSyncMsg = null
                                    auditSyncIsError = false
                                    auditScope.launch {
                                        val res = onSyncOfficialCreditAudit()
                                        isSyncingAudit = false
                                        res.onSuccess { msg ->
                                            auditSyncMsg = msg
                                            auditSyncIsError = false
                                            showLocalEstimateFallback = false
                                        }.onFailure { err ->
                                            auditSyncMsg = err.message ?: "同步官方培养方案失败"
                                            auditSyncIsError = true
                                        }
                                    }
                                }
                            },
                            enabled = !isSyncingAudit,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                        ) {
                            if (isSyncingAudit) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("正在从教务同步官方培养方案...", fontSize = 12.sp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (hasOfficialAudit) "刷新官方培养方案学分" else "从教务同步官方培养方案（精准核对毕业学分）",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (!auditSyncMsg.isNullOrBlank()) {
                            Text(
                                text = auditSyncMsg!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (auditSyncIsError) cs.error else semantic.successAccent
                            )
                        }
                    }

                    if (hasOfficialAudit && !showLocalEstimateFallback) {
                        officialModules.forEach { mod ->
                            val req = mod.requiredCredits
                            val earned = mod.earnedCredits
                            val remain = mod.remainingCredits
                            val frac = if (req > 0.0) (earned / req).toFloat().coerceIn(0f, 1f) else 1f
                            val isMet = mod.passed || (req > 0.0 && remain <= 0.05)
                            val isRoot = mod.parentId.isBlank()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = if (isRoot) 0.dp else 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = if (isRoot) "${mod.name}（总要求）" else mod.name,
                                        fontSize = if (isRoot) 12.5.sp else 12.sp,
                                        fontWeight = if (isRoot) FontWeight.Bold else FontWeight.Medium,
                                        color = cs.onSurface
                                    )
                                    Text(
                                        text = if (req <= 0.0) {
                                            "已修 ${String.format(Locale.US, "%.1f", earned)}分"
                                        } else if (isMet) {
                                            "${String.format(Locale.US, "%.1f", earned)} / ${String.format(Locale.US, "%.1f", req)}分 · 已达标 ✓"
                                        } else {
                                            "${String.format(Locale.US, "%.1f", earned)} / ${String.format(Locale.US, "%.1f", req)}分（差${String.format(Locale.US, "%.1f", remain)}分）"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = if (isMet) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isMet) semantic.successAccent else cs.onSurfaceVariant
                                    )
                                }
                                if (req > 0.0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (isRoot) 5.5.dp else 4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(cs.surfaceContainerHigh)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(frac)
                                                .height(if (isRoot) 5.5.dp else 4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(if (isMet) semantic.successAccent else cs.primary)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        earnedMap.filter { it.third > 0.0 }.forEach { (label, earned, req) ->
                            val frac = (earned / req).toFloat().coerceIn(0f, 1f)
                            val remain = (req - earned).coerceAtLeast(0.0)
                            val isMet = remain <= 0.05
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = cs.onSurface
                                    )
                                    Text(
                                        text = if (isMet) {
                                            "${String.format(Locale.US, "%.1f", earned)} / ${String.format(Locale.US, "%.1f", req)}分 · 已达标 ✓"
                                        } else {
                                            "${String.format(Locale.US, "%.1f", earned)} / ${String.format(Locale.US, "%.1f", req)}分（差${String.format(Locale.US, "%.1f", remain)}分）"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = if (isMet) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isMet) semantic.successAccent else cs.onSurfaceVariant
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.5.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(cs.surfaceContainerHigh)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(frac)
                                            .height(4.5.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (isMet) semantic.successAccent else cs.primary)
                                    )
                                }
                            }
                        }
                    }

                    if (creditByCategory.isNotEmpty()) {
                        val zeroCreditPassedCount = dedup.passedGrades.count { it.credit <= 0.0 }
                        EditorialHairline(color = cs.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            text = buildString {
                                append("含学分已获分布（去重通过 ${creditByCategory.sumOf { it.third }} 门")
                                if (zeroCreditPassedCount > 0) append(" · 另 $zeroCreditPassedCount 门 0 学分已通过")
                                append("）")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            creditByCategory.forEach { (cat, cr, count) ->
                                EditorialInsetPill(
                                    shape = RoundedCornerShape(8.dp),
                                    containerColor = cs.surfaceContainerLow,
                                    contentColor = cs.onSurface
                                ) {
                                    Text(
                                        text = "$cat ${String.format(Locale.US, "%.1f", cr)}分 · ${count}门",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Level Exams Archive (CET-4/6 / NCRE)
            if (levelExams.isNotEmpty()) {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            EditorialOverline(text = "证书与等级考试档案（共 ${levelExams.size} 项）")
                        }
                        levelExams.forEachIndexed { idx, lv ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        lv.examName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = cs.onSurface
                                    )
                                    val sub = listOfNotNull(
                                        lv.examDate.takeIf { it.isNotBlank() },
                                        lv.detail.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = lv.score,
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    color = cs.primary
                                )
                            }
                            if (idx < levelExams.lastIndex) {
                                EditorialHairline(color = cs.outlineVariant.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            }

            // 4. Target GPA Reverse Calculator
            if (effectiveMetrics.totalCredits > 0.0) {
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        EditorialOverline(
                            text = "目标 GPA 反推测算（基于 ${String.format(Locale.US, "%.1f", effectiveMetrics.totalCredits)} 学分）"
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectableGroup()
                        ) {
                            listOf("2.0", "2.5", "3.0", "3.5", "3.8").forEach { preset ->
                                val sel = targetGpaInput.trim() == preset
                                Surface(
                                    color = if (sel) cs.primary else cs.surfaceContainerLow,
                                    shape = RoundedCornerShape(8.dp),
                                    border = if (sel) null else BorderStroke(
                                        HaiyuEditorial.Hairline,
                                        cs.outlineVariant.copy(alpha = 0.65f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .selectable(selected = sel, role = Role.RadioButton) { targetGpaInput = preset }
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = preset,
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (sel) cs.onPrimary else cs.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = targetGpaInput,
                                onValueChange = { targetGpaInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(4) },
                                label = { Text("目标总绩点", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = futureCreditsInput,
                                onValueChange = { futureCreditsInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5) },
                                label = { Text("后续预计学分", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        val targetVal = targetGpaInput.toDoubleOrNull()
                        val futureCrVal = futureCreditsInput.toDoubleOrNull()
                        if (targetVal != null && futureCrVal != null && futureCrVal > 0.0) {
                            val plan = remember(effectiveMetrics, targetVal, futureCrVal) {
                                GdouTimeRules.calculateTargetGpaPlan(
                                    currentGpa = effectiveMetrics.gpa,
                                    currentCredits = effectiveMetrics.totalCredits,
                                    targetGpa = targetVal,
                                    plannedFutureCredits = futureCrVal
                                )
                            }
                            val requiredGpa = (targetVal * (effectiveMetrics.totalCredits + futureCrVal) -
                                effectiveMetrics.gpa * effectiveMetrics.totalCredits) / futureCrVal
                            EditorialTonalCard(
                                shape = RoundedCornerShape(12.dp),
                                containerColor = if (plan.achievable) {
                                    semantic.successContainer.copy(alpha = 0.65f)
                                } else {
                                    semantic.examContainer.copy(alpha = 0.72f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.Bottom,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "所需均绩",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (plan.achievable) semantic.successOnContainer else semantic.examOnContainer,
                                            modifier = Modifier.padding(bottom = 5.dp)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "%.2f", requiredGpa.coerceAtLeast(0.0)),
                                            fontFamily = FontFamily.Serif,
                                            fontSize = 28.sp,
                                            lineHeight = 32.sp,
                                            fontWeight = FontWeight.Normal,
                                            style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                                            color = if (plan.achievable) semantic.successOnContainer else semantic.examOnContainer
                                        )
                                    }
                                    Text(
                                        text = plan.summaryText,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        color = if (plan.achievable) {
                                            semantic.successOnContainer.copy(alpha = 0.9f)
                                        } else {
                                            semantic.examOnContainer.copy(alpha = 0.9f)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Low-Score / Retake Reminder (Deduplicated: excludes courses already passed in makeup/retake!)
            if (dedup.makeupRecoveredCourses.isNotEmpty()) {
                EditorialTonalCard(
                    containerColor = semantic.successContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = semantic.successAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "已通过补考/重修消警 ${dedup.makeupRecoveredCourses.size} 门：${dedup.makeupRecoveredCourses.joinToString("、") { "${it.courseName}(${it.score}分)" }}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = semantic.successOnContainer
                        )
                    }
                }
            }

            if (lowScoreCourses.isNotEmpty()) {
                val lowCrSum = lowScoreCourses.sumOf { it.credit }
                val healthArrowRotation by animateFloatAsState(
                    targetValue = if (showLowScoreList) 180f else 0f,
                    animationSpec = HaiyuMotion.accordionSpring(reducedMotion),
                    label = "healthArrowRotation"
                )
                EditorialTonalCard(
                    containerColor = cs.errorContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .semantics { stateDescription = if (showLowScoreList) "已展开" else "已收起" }
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (showLowScoreList) "收起学业体检列表" else "展开学业体检列表"
                        ) { showLowScoreList = !showLowScoreList }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "学业体检：当前待通过/重修 ${lowScoreCourses.size} 门（去重后共 ${String.format(Locale.US, "%.1f", lowCrSum)} 学分）",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = cs.error,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { rotationZ = healthArrowRotation }
                            )
                        }
                        AnimatedVisibility(
                            visible = showLowScoreList,
                            enter = if (reducedMotion) EnterTransition.None else {
                                fadeIn(HaiyuMotion.fadeSpec(HaiyuMotion.DurationQuick, reduced = false)) +
                                    expandVertically(HaiyuMotion.accordionSpring(reduced = false))
                            },
                            exit = if (reducedMotion) ExitTransition.None else {
                                fadeOut(HaiyuMotion.fadeSpec(HaiyuMotion.DurationQuick, reduced = false)) +
                                    shrinkVertically(HaiyuMotion.accordionSpring(reduced = false))
                            }
                        ) {
                            Column(
                                modifier = Modifier.padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                lowScoreCourses.forEach { item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "• ${item.courseName}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = cs.onErrorContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Text(
                                            text = "最高 ${item.score.ifBlank { "0" }} 分 · ${item.credit}学分",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = cs.onErrorContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
