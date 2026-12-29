package io.github.rex25415.haiyu.schedule.ui.components

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.AppRepository
import io.github.rex25415.haiyu.schedule.data.CsvExporter
import io.github.rex25415.haiyu.schedule.data.semesterSortRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.rex25415.haiyu.schedule.model.GradeItem
import io.github.rex25415.haiyu.schedule.model.GraduationCreditTargets
import io.github.rex25415.haiyu.schedule.model.LevelExamItem
import io.github.rex25415.haiyu.schedule.model.OfficialCreditAuditSnapshot
import io.github.rex25415.haiyu.schedule.model.PracticeCourseItem
import io.github.rex25415.haiyu.schedule.ui.screens.isLargeFontScale
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDialogShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import java.util.Locale

internal enum class GradeNatureFilter(val label: String) {
    ALL("全部"),
    COMPULSORY("必修"),
    ELECTIVE("选/公选"),
    HIGH_SCORE("≥90满绩"),
    RETAKE_OR_FAILED("挂科/补重")
}

/**
 * Round 12 成绩性质筛选 chip 的视觉/命中契约：
 * - 选中态不再用实心 `primary`（与 GPA 封面、章节 Tab 争同一块墨绿重量），改用
 *   `primaryContainer / onPrimaryContainer` 纸感淡底 + 主色 40% 发丝细描边 + 对勾（非颜色线索）；
 * - 命中高度由 40dp 提到 48dp（与全应用其它 48dp 胶囊/按钮纪律一致），宽度同样不低于 48dp；
 * - 默认态维持 `surfaceContainerLowest` + outlineVariant 细边，FlowRow 间距 6dp。
 */
internal const val GRADE_FILTER_CHIP_MIN_TOUCH_DP = 48

internal data class GradeNatureChipColors(
    val container: Color,
    val content: Color,
    val border: Color,
    val checkTint: Color
)

internal fun gradeNatureChipColors(
    selected: Boolean,
    scheme: ColorScheme
): GradeNatureChipColors = if (selected) {
    GradeNatureChipColors(
        container = scheme.primaryContainer,
        content = scheme.onPrimaryContainer,
        border = scheme.primary.copy(alpha = 0.40f),
        checkTint = scheme.onPrimaryContainer
    )
} else {
    GradeNatureChipColors(
        container = scheme.surfaceContainerLowest,
        content = scheme.onSurfaceVariant,
        border = scheme.outlineVariant.copy(alpha = 0.75f),
        checkTint = scheme.onSurfaceVariant
    )
}

internal fun isRetakeOrFailedGrade(grade: GradeItem): Boolean {
    if (!isGradePassed(grade)) return true
    val nature = grade.examNature.trim()
    return nature.isNotBlank() && nature != "正常考试"
}

internal fun filterAcademicGrades(
    grades: List<GradeItem>,
    selectedTerm: String,
    natureFilter: GradeNatureFilter,
    searchQuery: String
): List<GradeItem> {
    val q = searchQuery.trim()
    return grades.filter { g ->
        val termMatch = selectedTerm == "全部学期" || "${g.academicYear} ${g.semester}" == selectedTerm
        val natureMatch = when (natureFilter) {
            GradeNatureFilter.ALL -> true
            GradeNatureFilter.COMPULSORY -> g.courseType.contains("必修")
            GradeNatureFilter.ELECTIVE -> g.courseType.contains("选") || g.courseType.contains("通识")
            GradeNatureFilter.HIGH_SCORE -> g.gradePoint >= 4.0 || (parseScoreNumeric(g.score)?.let { it >= 90.0 } == true)
            GradeNatureFilter.RETAKE_OR_FAILED -> isRetakeOrFailedGrade(g)
        }
        val queryMatch = q.isEmpty() ||
            g.courseName.contains(q, ignoreCase = true) ||
            g.courseType.contains(q, ignoreCase = true) ||
            g.teacher.contains(q, ignoreCase = true) ||
            g.examNature.contains(q, ignoreCase = true)
        termMatch && natureMatch && queryMatch
    }
}

/**
 * 学业子 Tab 切走再回来 / 进程重建后，[termTags]（可选的学期列表）可能因同步而变化：
 * - 原来选中的学期仍在新列表里：保留选择（rememberSaveable 恢复的值不被无条件重置）；
 * - 已不存在的学期（或首次进入）：回落到「全部学期」。
 */
internal fun alignedSelectedTerm(
    selectedTerm: String,
    termTags: List<String>
): String = if (selectedTerm in termTags) selectedTerm else "全部学期"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcademicGradesPane(
    grades: List<GradeItem>,
    isDark: Boolean = false,
    levelExams: List<LevelExamItem> = emptyList(),
    practiceCourses: List<PracticeCourseItem> = emptyList(),
    creditTargets: GraduationCreditTargets = GraduationCreditTargets(),
    lastGradeSkipReason: String?,
    onJumpToSync: () -> Unit,
    onUpdateGrade: (GradeItem) -> Unit = {},
    onUpdateCreditTargets: (GraduationCreditTargets) -> Unit = {},
    onDeleteGrade: (String) -> Unit,
    privacyShieldEnabled: Boolean = false,
    gradesRevealed: Boolean = true,
    onRevealGrades: () -> Unit = {},
    onHideGrades: () -> Unit = {},
    onExportGradesCsv: (() -> Unit)? = null,
    officialCreditAudit: OfficialCreditAuditSnapshot? = null,
    onFetchGradeBreakdown: (suspend (GradeItem) -> Result<String>)? = null,
    onSyncOfficialCreditAudit: (suspend () -> Result<String>)? = null
) {
    val exportContext = LocalContext.current
    val exportAppContext = remember(exportContext) { exportContext.applicationContext }
    val exportScope = rememberCoroutineScope()
    val exportRepo = remember(exportAppContext) { AppRepository.getInstance(exportAppContext) }
    val exportGradesCsv: () -> Unit = {
        if (onExportGradesCsv != null) {
            onExportGradesCsv.invoke()
        } else {
            val snapshotCopy = exportRepo.state.value
            exportScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    CsvExporter.exportGradesCsvAndShare(exportAppContext, snapshotCopy)
                }
                Toast.makeText(
                    exportAppContext,
                    if (ok) "已生成成绩 CSV，请选择保存或发送（含我的备注）" else "导出成绩 CSV 失败，请稍后重试",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    val reducedMotion = LocalReducedMotion.current
    val isHiddenNow = shouldHideGradesForPrivacy(privacyShieldEnabled, gradesRevealed)
    var wasHidden by remember { mutableStateOf(isHiddenNow) }
    val revealProgress = remember { Animatable(if (isHiddenNow) 0f else 1f) }
    val revealOffsetPx = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(isHiddenNow, reducedMotion) {
        if (isHiddenNow) {
            // 隐藏/ON_STOP/切 Tab 必须保持 0ms 瞬切，绝不残留任何成绩帧。
            wasHidden = true
            revealProgress.snapTo(0f)
        } else if (wasHidden) {
            wasHidden = false
            if (reducedMotion) {
                revealProgress.snapTo(1f)
            } else {
                revealProgress.snapTo(0f)
                revealProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = HaiyuMotion.DurationMedium,
                        easing = HaiyuMotion.TideEaseOut
                    )
                )
            }
        } else {
            revealProgress.snapTo(1f)
        }
    }
    if (isHiddenNow) {
        // 整个成绩面板（Hero、工具栏、列表、等级考/实践、分析入口、详情与备注）都在此门禁之后，
        // 隐藏期间不会进入任何成绩状态/弹层/分析报告分支。
        GradesPrivacyShieldCard(onReveal = onRevealGrades)
        return
    }
    val revealModifier = Modifier.graphicsLayer {
        val p = revealProgress.value
        alpha = p
        translationY = (1f - p) * revealOffsetPx
    }

    if (grades.isEmpty() && levelExams.isEmpty() && practiceCourses.isEmpty()) {
        val emptyHint: @Composable () -> Unit = {
            EmptyAcademicHint(
                title = "暂无离线成绩记录",
                desc = "前往「教务」页登录广海正方教务后点击「一键全同步」，即可离线查看全部成绩并自动计算加权 GPA；也可以点右上角「+ 模拟算分」手动测算。",
                extraNotice = lastGradeSkipReason?.takeIf { it.isNotBlank() }?.let { reason ->
                    "上次同步成绩提示：$reason。若教务首页有未读系统通知弹窗，先点击「查看详情 / 已阅读」后再点同步成绩即可。"
                },
                onJumpToSync = onJumpToSync
            )
        }
        if (privacyShieldEnabled && gradesRevealed) {
            Column(modifier = Modifier.fillMaxSize()) {
                GradesPrivacyRevealedBar(
                    onHide = onHideGrades,
                    modifier = Modifier.padding(
                        start = HaiyuEditorial.PageHorizontal,
                        end = HaiyuEditorial.PageHorizontal,
                        top = 12.dp
                    )
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    emptyHint()
                }
            }
        } else {
            emptyHint()
        }
        return
    }

    // 注意：grades 为空但已有等级考/实践记录时不能在这里提前 return，否则下方「更多」菜单里的等级考/实践入口永远展示不到。

    val termTags = remember(grades) {
        listOf("全部学期") + grades
            .map { it.academicYear.trim() to it.semester.trim() }
            .distinct()
            .sortedWith(
                compareByDescending<Pair<String, String>> { it.first }
                    .thenByDescending { semesterSortRank(it.second) }
                    .thenByDescending { it.second }
            )
            .map { "${it.first} ${it.second}" }
    }
    // U5：成绩页筛选 / 口径 / 搜索状态用 rememberSaveable，配合 AcademicScreen 的
    // rememberSaveableStateHolder：切到考试/作业再切回成绩时保持原筛选与搜索。
    // 注意：rememberSaveable 不接收 termTags 作为 key（否则 termTags 变化会清掉恢复值），
    // 改为下面的 LaunchedEffect(termTags) 只在已选学期不再存在时回落「全部学期」。
    var selectedTerm by rememberSaveable { mutableStateOf("全部学期") }
    var selectedNatureFilter by rememberSaveable { mutableStateOf(GradeNatureFilter.ALL) }
    var calcMode by rememberSaveable { mutableStateOf(GpaCalcMode.EFFECTIVE_BEST) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSearchField by rememberSaveable { mutableStateOf(false) }
    var showTermDropdown by remember { mutableStateOf(false) }
    var showCalcModeDropdown by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showAnalyticsSheet by remember { mutableStateOf(false) }
    var showPracticeSheet by remember { mutableStateOf(false) }
    var showDedupDetailDialog by remember { mutableStateOf(false) }
    var collapsedTerms by rememberSaveable(
        stateSaver = listSaver(
            save = { it.toList() },
            restore = { it.toSet() }
        )
    ) { mutableStateOf(setOf<String>()) }
    var selectedGradeDetail by remember { mutableStateOf<GradeItem?>(null) }
    var showEditTargetsDialog by remember { mutableStateOf(false) }

    // 同步新增/移除学期后：选中项仍在 tags 中则保留，已不存在才回到「全部学期」（沿用原重置语义）。
    LaunchedEffect(termTags) {
        selectedTerm = alignedSelectedTerm(selectedTerm, termTags)
    }

    val retakeOrFailedCount = remember(grades) { grades.count { isRetakeOrFailedGrade(it) } }

    val filtered = remember(grades, selectedTerm, selectedNatureFilter, searchQuery) {
        filterAcademicGrades(grades, selectedTerm, selectedNatureFilter, searchQuery)
    }
    // 去重统计与主卡 Hero（computeGradeMetrics(filtered, …)）使用同一数据范围：当前学期 + 性质 + 搜索后的成绩。
    // 这样摘要条 /「口径与去重详情」弹窗里的合并门数、有效门数、已获/修读学分与 Hero 的 GPA、学分、门数一致。
    // 默认（全部学期 / 全部性质 / 空搜索）时 filtered == grades，与原全量结果完全等价。
    val filteredDedup = remember(filtered) { deduplicateEffectiveGrades(filtered) }
    val dedupScopeLabel = remember(selectedTerm, selectedNatureFilter, searchQuery) {
        gpaDedupScopeLabel(selectedTerm, selectedNatureFilter, searchQuery)
    }

    val groupedByTerm = remember(filtered) {
        filtered
            .groupBy { "${it.academicYear.trim()} ${it.semester.trim()}" }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<GradeItem>>> { it.value.firstOrNull()?.academicYear?.trim().orEmpty() }
                    .thenByDescending { semesterSortRank(it.value.firstOrNull()?.semester.orEmpty()) }
                    .thenByDescending { it.value.firstOrNull()?.semester?.trim().orEmpty() }
                    .thenByDescending { it.key }
            )
    }

    val metrics = remember(filtered, calcMode) {
        computeGradeMetrics(filtered, calcMode)
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = HaiyuEditorial.PageHorizontal,
            end = HaiyuEditorial.PageHorizontal,
            top = 10.dp,
            bottom = 84.dp
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
        modifier = Modifier
            .fillMaxSize()
            .then(revealModifier)
    ) {
        if (privacyShieldEnabled && gradesRevealed) {
            item(key = "grades_privacy_revealed_bar") {
                GradesPrivacyRevealedBar(
                    onHide = onHideGrades,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }
        }

        // Coastal Editorial GPA 封面：深松绿横向渐变（primary → lerp(primary, black, 0.24f)；暗色用
        // primaryContainer → lerp(primaryContainer, black, 0.18f)）+ serif 展示体主数字。
        // Round 12：移除原先叠在右下角的潮汐水印——它与第三列“门数”的数字/标签重叠，数据区保持干净；
        // 潮汐签名继续保留在页头、空态等无数据区域。
        // 层级：口径摘要（整块可点开详情）+ 右上报告入口 → 大号 serif GPA + 口径/性质小标签
        // → 发丝线 → 三列统计（细竖线切分，值在上/标签在下，1.3× 允许换行不裁切）。
        item {
            val heroStart = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
            val heroEnd = if (isDark) {
                lerp(MaterialTheme.colorScheme.primaryContainer, Color.Black, 0.18f)
            } else {
                lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.24f)
            }
            val heroFg = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
            val statsLargeFont = isLargeFontScale(LocalDensity.current.fontScale)
            val heroScopeTitle = if (selectedTerm == "全部学期") "累计加权绩点 (GPA)" else "$selectedTerm · GPA"
            val creditLabel = when (calcMode) {
                GpaCalcMode.EFFECTIVE_BEST -> "已获/修读学分"
                GpaCalcMode.PASSED_ONLY -> "已获学分"
                GpaCalcMode.RAW_ALL -> "原始累算学分"
            }
            val creditVal = when (calcMode) {
                GpaCalcMode.EFFECTIVE_BEST -> "${String.format(Locale.US, "%.1f", metrics.earnedCredits)}/${String.format(Locale.US, "%.1f", metrics.totalCredits)}"
                GpaCalcMode.PASSED_ONLY -> String.format(Locale.US, "%.1f", metrics.earnedCredits)
                GpaCalcMode.RAW_ALL -> String.format(Locale.US, "%.1f", metrics.totalCredits)
            }
            // 主卡短口径摘要（composable 层现算；完整原说明仍由 gpaDedupStripText / gpaDedupSummaryText
            // 输出并在「口径与去重详情」弹窗里可达，纯函数与测试断言不变）：
            // 有重复记录时去掉原长括号（如「（剔除重复分母 3.00 学分）」），保证 1.0×/1.3× 都完整可读、不出现半句省略。
            val dedupShortText = when {
                filteredDedup.duplicateCourseCount <= 0 -> gpaDedupStripText(calcMode, filteredDedup)
                calcMode == GpaCalcMode.EFFECTIVE_BEST -> "已合并 ${filteredDedup.duplicateCourseCount} 门重复记录"
                calcMode == GpaCalcMode.PASSED_ONLY -> "仅统计已通过课程"
                else -> "原始全计 · 含 ${filteredDedup.duplicateCourseCount} 门重复记录"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(HaiyuEditorial.CardRadius))
                    .background(Brush.horizontalGradient(listOf(heroStart, heroEnd)))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)
                ) {
                    // 紧凑封面头部：口径标题 + 短摘要 +「详情 ›」共用一个整块可点的左列（≥48dp 高，
                    // onClickLabel「查看口径与去重详情」不变）；右侧是轻量无底无描边的文字链接
                    // 「学业分析报告 ↗」（≥48dp，onClickLabel「查看学业分析报告」不变）。独立摘要行的
                    // 40dp 高度已删去：1.0× 顶行固定 48dp（约 14+15sp 两行），1.3× 太窄时短摘要最多
                    // 自然换到两行、顶行随之略增，不再叠回「48 + 40」。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClickLabel = "查看口径与去重详情") {
                                    showDedupDetailDialog = true
                                },
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = heroScopeTitle,
                                color = heroFg.copy(alpha = 0.90f),
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.3.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(1.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = dedupShortText,
                                    color = heroFg.copy(alpha = 0.82f),
                                    fontSize = if (statsLargeFont) 10.5.sp else 11.5.sp,
                                    lineHeight = if (statsLargeFont) 14.sp else 15.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "详情 ›",
                                    color = heroFg.copy(alpha = 0.86f),
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        // 学业分析报告：轻纸边半透明胶囊（保持 48dp 命中与原入口/onClickLabel）。
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClickLabel = "查看学业分析报告") {
                                    showAnalyticsSheet = true
                                }
                        ) {
                            Surface(
                                color = heroFg.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.8.dp, heroFg.copy(alpha = 0.22f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Insights,
                                        contentDescription = null,
                                        tint = heroFg.copy(alpha = 0.92f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "学业分析报告 ↗",
                                        color = heroFg,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = String.format(Locale.US, "%.2f", metrics.gpa),
                            color = heroFg,
                            style = HaiyuEditorial.DisplayNumber.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "/ 5.0",
                            color = heroFg.copy(alpha = 0.78f),
                            fontFamily = FontFamily.Serif,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        // 口径 / 性质用小字 + 主色圆点随 GPA 反映；FlowRow 保证窄屏或放大字号时换行而不裁切。
                        FlowRow(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            HeroScopeTag("口径 · ${calcMode.label}", heroFg)
                            if (selectedNatureFilter != GradeNatureFilter.ALL) {
                                HeroScopeTag("性质 · ${selectedNatureFilter.label}", heroFg)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    EditorialHairline(
                        modifier = Modifier.fillMaxWidth(),
                        color = heroFg.copy(alpha = 0.20f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    // 三列统计：细竖线切分（发丝线而不是三枚同重胶囊）。1.0× 保持三等分；1.3× 大字号下
                    // 把更长的「已获/修读学分」列加宽、数值降一档字号并禁止折行，保证「27.5/41.5」这类
                    // 数字 token 不会被拆成两行（标签仍可自然换行）。
                    val statsDividerPadding = if (statsLargeFont) 7.dp else 10.dp
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.Top
                    ) {
                        StatSmallColumn(
                            label = "加权均分",
                            value = String.format(Locale.US, "%.1f", metrics.weightedAvgScore),
                            fgColor = heroFg,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = statsDividerPadding)
                                .width(HaiyuEditorial.Hairline)
                                .fillMaxHeight()
                                .background(heroFg.copy(alpha = 0.22f))
                        )
                        StatSmallColumn(
                            label = creditLabel,
                            value = creditVal,
                            fgColor = heroFg,
                            modifier = Modifier.weight(if (statsLargeFont) 1.4f else 1f)
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = statsDividerPadding)
                                .width(HaiyuEditorial.Hairline)
                                .fillMaxHeight()
                                .background(heroFg.copy(alpha = 0.22f))
                        )
                        StatSmallColumn(
                            label = "门数",
                            value = "${metrics.courseCount}",
                            fgColor = heroFg,
                            modifier = Modifier.weight(if (statsLargeFont) 0.6f else 1f)
                        )
                    }
                }
            }
        }

        if (grades.isEmpty()) {
            item {
                Text(
                    text = "暂无普通课程成绩。已同步的等级考 / 实践环节可在下方「更多」中查看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp)
                )
            }
        }

        // 控件区分层（默认字号 / 360dp 宽下共 2 行）：
        // 第 1 行 = 语义筛选（学期 / 绩点口径）+ 低频动作（搜索 / 更多）；
        // 第 2 行 = 性质筛选 chips（FlowRow 自动换行，不横向裁切）；
        // 「等级考 / 实践 / 导出成绩 CSV」收进「更多」菜单，入口、状态与回调保持原样。
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .semantics {
                        // 读屏：筛选 / 搜索 / 学期 / 口径变化后，不移动焦点也能听到「筛选后 N 门」。
                        stateDescription = "筛选后 ${filtered.size} 门"
                        liveRegion = LiveRegionMode.Polite
                    }
            ) {
                val searchActive = showSearchField || searchQuery.isNotBlank()
                val moreActionsLabel = buildString {
                    append("展开更多")
                    val parts = listOfNotNull(
                        "等级考".takeIf { levelExams.isNotEmpty() },
                        "实践".takeIf { practiceCourses.isNotEmpty() },
                        "导出成绩 CSV".takeIf { grades.isNotEmpty() }
                    )
                    if (parts.isNotEmpty()) append("：").append(parts.joinToString("、"))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 学期下拉：下划线式纸面触发（无填充、无外框），点开仍是原学期菜单。
                        Box {
                            GradeFilterTrigger(
                                text = selectedTerm,
                                onClickLabel = "切换统计学期",
                                onClick = { showTermDropdown = true }
                            )
                            DropdownMenu(
                                expanded = showTermDropdown,
                                onDismissRequest = { showTermDropdown = false }
                            ) {
                                termTags.forEach { tag ->
                                    val isSelected = tag == selectedTerm
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tag,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        } else null,
                                        modifier = (if (isSelected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                                            .semantics { selected = isSelected },
                                        onClick = {
                                            selectedTerm = tag
                                            showTermDropdown = false
                                        }
                                    )
                                }
                            }
                        }

                        // 绩点口径下拉：同一套下划线纸签语法，选中项在菜单内用 primaryContainer + Check 标出。
                        Box {
                            GradeFilterTrigger(
                                text = calcMode.label,
                                onClickLabel = "切换绩点口径",
                                onClick = { showCalcModeDropdown = true }
                            )
                            DropdownMenu(
                                expanded = showCalcModeDropdown,
                                onDismissRequest = { showCalcModeDropdown = false }
                            ) {
                                GpaCalcMode.entries.forEach { mode ->
                                    val isSelected = calcMode == mode
                                    DropdownMenuItem(
                                        text = {
                                            Column(modifier = Modifier.widthIn(max = 260.dp)) {
                                                Text(
                                                    text = if (mode == GpaCalcMode.EFFECTIVE_BEST) "${mode.label}（推荐）" else mode.label,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = mode.shortHint,
                                                    fontSize = 11.sp,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    lineHeight = 14.sp
                                                )
                                            }
                                        },
                                        trailingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        } else null,
                                        modifier = (if (isSelected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                                            .semantics { selected = isSelected },
                                        onClick = {
                                            calcMode = mode
                                            showCalcModeDropdown = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 搜索入口：48dp 触控的图标按钮（原 40dp；同排筛选触发器已是 48dp，故不增高该行）；
                    // 展开后仍复用原内联搜索框、筛选与清空逻辑。
                    Surface(
                        color = if (searchActive) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = if (searchActive) "收起搜索框" else "打开搜索框"
                            ) {
                                if (showSearchField) {
                                    searchQuery = ""
                                    showSearchField = false
                                } else {
                                    showSearchField = true
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (searchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (searchActive) "收起搜索" else "搜索课程成绩",
                                tint = if (searchActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    // 「更多」：等级考 / 实践 / 导出成绩 CSV 统一收进这一处；不改原状态与回调。
                    Box {
                        Surface(
                            color = Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                // 触控修正：「更多」入口原 40dp 高，与搜索键同排一并对齐到 48dp 命中。
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button, onClickLabel = moreActionsLabel) {
                                    showMoreMenu = true
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = "更多",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Spacer(modifier = Modifier.width(1.dp))
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            if (levelExams.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("等级考(${levelExams.size})", fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.School,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showAnalyticsSheet = true
                                    }
                                )
                            }
                            if (practiceCourses.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("实践(${practiceCourses.size})", fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.School,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showPracticeSheet = true
                                    }
                                )
                            }
                            if ((levelExams.isNotEmpty() || practiceCourses.isNotEmpty()) && grades.isNotEmpty()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                )
                            }
                            if (grades.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("导出成绩 CSV", fontSize = 13.sp) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.FileDownload,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        exportGradesCsv()
                                    }
                                )
                            }
                        }
                    }
                }

                // 性质筛选自适应换行：窄屏或放大字号时整枚 chip 换行，全部选项始终完整可见、不被横向裁切。
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GradeNatureFilter.entries.forEach { nat ->
                        val sel = selectedNatureFilter == nat
                        val chipColors = gradeNatureChipColors(
                            selected = sel,
                            scheme = MaterialTheme.colorScheme
                        )
                        val chipLabel = if (nat == GradeNatureFilter.RETAKE_OR_FAILED && retakeOrFailedCount > 0) {
                            "${nat.label}($retakeOrFailedCount)"
                        } else {
                            nat.label
                        }
                        Surface(
                            color = chipColors.container,
                            contentColor = chipColors.content,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                chipColors.border
                            ),
                            modifier = Modifier
                                .heightIn(min = GRADE_FILTER_CHIP_MIN_TOUCH_DP.dp)
                                .widthIn(min = GRADE_FILTER_CHIP_MIN_TOUCH_DP.dp)
                                .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                                .selectable(selected = sel, role = Role.RadioButton) { selectedNatureFilter = nat }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                if (sel) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = chipColors.checkTint,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                }
                                Text(
                                    text = chipLabel,
                                    fontSize = 12.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    color = chipColors.content,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showSearchField || searchQuery.isNotBlank()) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索课程名、教师、性质或补考/重修...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    // 「收起搜索」wording 保留在搜索框尾部：清空关键字并收起，与原工具栏按钮行为一致。
                    trailingIcon = {
                        TextButton(
                            onClick = {
                                searchQuery = ""
                                showSearchField = false
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text(
                                text = "收起搜索",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                )
            }
        }

        if (filtered.isEmpty() && grades.isNotEmpty()) {
            item(key = "grades_empty_filtered") {
                val activeFilters = buildList {
                    if (selectedTerm != "全部学期") add(selectedTerm)
                    if (selectedNatureFilter != GradeNatureFilter.ALL) add(selectedNatureFilter.label)
                    if (searchQuery.isNotBlank()) add("「${searchQuery.trim().take(16)}」")
                }.joinToString(" · ")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    HaiyuTideMark(
                        modifier = Modifier
                            .width(56.dp)
                            .height(19.dp),
                        color = MaterialTheme.colorScheme.primary,
                        alpha = 0.5f,
                        strokeWidth = 1.2.dp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "当前筛选下没有成绩记录",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (activeFilters.isNotBlank()) {
                            "当前条件：$activeFilters。可以清除筛选后查看全部成绩。"
                        } else {
                            "换个关键词或筛选条件再试试。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            searchQuery = ""
                            showSearchField = false
                            selectedNatureFilter = GradeNatureFilter.ALL
                            selectedTerm = "全部学期"
                        },
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("清除搜索与筛选", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        groupedByTerm.forEach { (termKey, termGrades) ->
            val isCollapsed = termKey in collapsedTerms
            item(key = "header_$termKey") {
                val termStat = remember(termGrades, calcMode, filteredDedup) {
                    val activeGrades = when (calcMode) {
                        GpaCalcMode.EFFECTIVE_BEST -> termGrades.filter { it.id !in filteredDedup.supersededByMap }
                        GpaCalcMode.PASSED_ONLY -> termGrades.filter { it.id !in filteredDedup.supersededByMap && isGradePassed(it) }
                        GpaCalcMode.RAW_ALL -> termGrades
                    }
                    val skippedDuplicates = termGrades.size - activeGrades.size
                    var cr = 0.0
                    var gpSum = 0.0
                    var scSum = 0.0
                    var scCr = 0.0
                    activeGrades.forEach { g ->
                        if (g.credit > 0.0) {
                            cr += g.credit
                            gpSum += g.gradePoint * g.credit
                            val num = parseScoreNumeric(g.score)
                            if (num != null) {
                                scSum += num * g.credit
                                scCr += g.credit
                            }
                        }
                    }
                    val gpa = if (cr > 0.0) gpSum / cr else 0.0
                    val avg = if (scCr > 0.0) scSum / scCr else 0.0
                    listOf(gpa, avg, cr, skippedDuplicates.toDouble())
                }
                val skippedCount = termStat[3].toInt()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 8.dp)
                        .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (isCollapsed) "展开该学期成绩" else "折叠该学期成绩"
                        ) {
                            collapsedTerms = if (isCollapsed) collapsedTerms - termKey else collapsedTerms + termKey
                        }
                        .semantics { stateDescription = if (isCollapsed) "已折叠" else "已展开" }
                        .padding(vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            EditorialOverline(
                                text = "学期成绩",
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "$termKey（${termGrades.size} 门）",
                                style = HaiyuEditorial.SectionTitle,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = buildString {
                                    append("学期 GPA ${String.format(Locale.US, "%.2f", termStat[0])} · 加权均分 ${String.format(Locale.US, "%.1f", termStat[1])} · 计入 ${String.format(Locale.US, "%.2f", termStat[2]).removeSuffix("0").removeSuffix(".")} 学分")
                                    if (skippedCount > 0 && calcMode == GpaCalcMode.EFFECTIVE_BEST) {
                                        append(" · 已去重 $skippedCount 条")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        val arrowRotation by animateFloatAsState(
                            targetValue = if (isCollapsed) 0f else 180f,
                            animationSpec = HaiyuMotion.accordionSpring(reducedMotion),
                            label = "gradeTermArrow_$termKey"
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer { rotationZ = arrowRotation }
                        )
                    }
                }
            }

            if (!isCollapsed) {
                itemsIndexed(termGrades, key = { _, grade -> grade.id }) { rowIndex, grade ->
                    val numeric = parseScoreNumeric(grade.score)
                    val supersededInfo = filteredDedup.supersededByMap[grade.id]
                    val scoreColor = when {
                        numeric == null -> MaterialTheme.colorScheme.primary
                        numeric >= 90 -> MaterialTheme.colorScheme.primary
                        numeric >= 60 -> MaterialTheme.colorScheme.onSurface
                        supersededInfo?.isBestPassed == true -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.error
                    }
                    // v6 成绩册内页：同一学期的成绩排成一张暖纸账页（16dp 首尾圆角 + 1dp 发丝线行分隔），
                    // 课程名 / 分数用 serif，分数与绩点在右侧形成清楚的主次；完整信息与备注 / 分项仍可达。
                    val dedupHint = supersededInfo
                        ?.takeIf { calcMode != GpaCalcMode.RAW_ALL }
                        ?.let { compactGradeDedupHint(it) }
                    val inlineExtras = gradeInlineExtras(grade)
                    val isFirstRow = rowIndex == 0
                    val isLastRow = rowIndex == termGrades.lastIndex
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = RoundedCornerShape(
                            topStart = if (isFirstRow) 16.dp else 0.dp,
                            topEnd = if (isFirstRow) 16.dp else 0.dp,
                            bottomStart = if (isLastRow) 16.dp else 0.dp,
                            bottomEnd = if (isLastRow) 16.dp else 0.dp
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "查看成绩详情") { selectedGradeDetail = grade }
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = grade.courseName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = FontFamily.Serif,
                                            fontSize = 15.5.sp,
                                            lineHeight = 21.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (grade.examNature.isNotBlank() && grade.examNature != "正常考试") {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            val isPassMakeup = isGradePassed(grade)
                                            Surface(
                                                color = if (isPassMakeup) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.tertiaryContainer,
                                                shape = RoundedCornerShape(5.dp)
                                            ) {
                                                Text(
                                                    text = grade.examNature,
                                                    fontSize = 10.sp,
                                                    lineHeight = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    color = if (isPassMakeup) MaterialTheme.colorScheme.onPrimaryContainer
                                                    else MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (grade.isSimulated) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                shape = RoundedCornerShape(5.dp)
                                            ) {
                                                Text(
                                                    text = "模拟",
                                                    fontSize = 10.sp,
                                                    lineHeight = 13.sp,
                                                    maxLines = 1,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        val metaLine = gradeMetaLine(grade)
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                lineHeight = 16.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (dedupHint != null) {
                                            GradeDedupTag(
                                                text = dedupHint,
                                                emphasized = supersededInfo?.isBestPassed == true
                                            )
                                        }
                                    }
                                    if (inlineExtras.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = inlineExtras,
                                            style = MaterialTheme.typography.labelSmall,
                                            lineHeight = 14.sp,
                                            color = if (grade.breakdown.isNotBlank()) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                val dotColor = when {
                                    numeric != null && numeric >= 90 -> MaterialTheme.colorScheme.primary
                                    numeric != null && numeric < 60 && supersededInfo?.isBestPassed != true -> MaterialTheme.colorScheme.error
                                    else -> null
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    modifier = Modifier.widthIn(min = 56.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (dotColor != null) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(dotColor.copy(alpha = 0.85f))
                                            )
                                        }
                                        Text(
                                            text = grade.score.ifBlank { "--" },
                                            fontSize = 24.sp,
                                            lineHeight = 27.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                            color = scoreColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Text(
                                        text = "绩点 ${String.format(Locale.US, "%.2f", grade.gradePoint)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        lineHeight = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (grade.isSimulated) {
                                    IconButton(
                                        onClick = { onDeleteGrade(grade.id) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除模拟成绩",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            if (!isLastRow) {
                                EditorialHairline(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAnalyticsSheet) {
        AcademicAnalyticsBottomSheet(
            grades = grades,
            levelExams = levelExams,
            creditTargets = creditTargets,
            officialCreditAudit = officialCreditAudit,
            onSyncOfficialCreditAudit = onSyncOfficialCreditAudit,
            onOpenEditTargets = {
                showAnalyticsSheet = false
                showEditTargetsDialog = true
            },
            onDismiss = { showAnalyticsSheet = false }
        )
    }

    if (showPracticeSheet && practiceCourses.isNotEmpty()) {
        PracticeCoursesBottomSheet(
            practiceCourses = practiceCourses,
            title = "整周实践 / 实训学分",
            onDismiss = { showPracticeSheet = false }
        )
    }

    selectedGradeDetail?.let { g ->
        var memoDraft by remember(g.id) { mutableStateOf(g.userMemo) }
        var liveBreakdown by remember(g.id, g.breakdown) { mutableStateOf(g.breakdown) }
        var isFetchingBreakdown by remember(g.id) { mutableStateOf(false) }
        var breakdownError by remember(g.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { selectedGradeDetail = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = { Text(g.courseName) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (g.courseType.isNotBlank() && g.courseType != "无") {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = g.courseType,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Surface(
                            color = if (g.examNature != "正常考试") MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = g.examNature.ifBlank { "正常考试" },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (g.examNature != "正常考试") MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (g.examMethod.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = g.examMethod,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "${g.academicYear} ${g.semester}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "总评成绩：${g.score.ifBlank { "--" }}   |   绩点：${String.format(Locale.US, "%.2f", g.gradePoint)}   |   学分：${g.credit}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (g.teacher.isNotBlank()) {
                        Text("任课教师：${g.teacher}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (g.college.isNotBlank()) {
                        Text(
                            "开课学院：${g.college}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (g.submitTime.isNotBlank()) {
                        Text(
                            "出分时间：${g.submitTime}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // 原卡片上的去重长说明搬到详情弹窗，保证完整原文仍可达；与卡片口径一致（原始全计不显示去重提示）。
                    val detailSuperseded = filteredDedup.supersededByMap[g.id]
                    if (detailSuperseded != null && calcMode != GpaCalcMode.RAW_ALL) {
                        Surface(
                            color = if (detailSuperseded.isBestPassed) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = gradeDedupFullExplanation(detailSuperseded),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (detailSuperseded.isBestPassed) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    if (liveBreakdown.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                HaiyuEditorial.Hairline,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "教务分项成绩与占比",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = liveBreakdown,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    if (!g.isSimulated && !g.isDemo && onFetchGradeBreakdown != null) {
                        OutlinedButton(
                            onClick = {
                                if (!isFetchingBreakdown) {
                                    isFetchingBreakdown = true
                                    breakdownError = null
                                    exportScope.launch {
                                        val res = onFetchGradeBreakdown(g)
                                        isFetchingBreakdown = false
                                        res.onSuccess { summary ->
                                            liveBreakdown = summary
                                            breakdownError = null
                                        }.onFailure { err ->
                                            breakdownError = err.message ?: "暂未查询到分项明细"
                                        }
                                    }
                                }
                            },
                            enabled = !isFetchingBreakdown,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                        ) {
                            if (isFetchingBreakdown) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("正在查询平时 / 期末分项...", fontSize = 12.sp)
                            } else {
                                Text(
                                    text = if (liveBreakdown.isBlank()) "查看平时 / 期末分项与占比" else "重新查平时 / 期末分项",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (!breakdownError.isNullOrBlank()) {
                            Text(
                                text = breakdownError!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    OutlinedTextField(
                        value = memoDraft,
                        onValueChange = { memoDraft = it },
                        label = { Text("我的备注（仅本地保存，不会被同步覆盖）") },
                        placeholder = { Text("如：实验占 30% · 记得带计算器") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateGrade(g.copy(breakdown = liveBreakdown, userMemo = memoDraft.trim()))
                        selectedGradeDetail = null
                    }
                ) { Text("保存我的备注") }
            },
            dismissButton = {
                TextButton(onClick = { selectedGradeDetail = null }) { Text("关闭") }
            }
        )
    }

    if (showDedupDetailDialog) {
        AlertDialog(
            onDismissRequest = { showDedupDetailDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = { Text("口径与去重说明") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "当前口径：${calcMode.label}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    gpaDedupDetailLines(calcMode, filteredDedup, dedupScopeLabel).forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDedupDetailDialog = false }) { Text("知道了") }
            }
        )
    }

    if (showEditTargetsDialog) {
        var totalStr by remember(creditTargets) { mutableStateOf(creditTargets.totalRequired.toString()) }
        var compStr by remember(creditTargets) { mutableStateOf(creditTargets.compulsoryRequired.toString()) }
        var elecStr by remember(creditTargets) { mutableStateOf(creditTargets.electiveRequired.toString()) }
        var genStr by remember(creditTargets) { mutableStateOf(creditTargets.generalRequired.toString()) }
        var pracStr by remember(creditTargets) { mutableStateOf(creditTargets.practiceRequired.toString()) }
        AlertDialog(
            onDismissRequest = { showEditTargetsDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = EditorialDialogShape,
            tonalElevation = 0.dp,
            title = { Text("自定义专业毕业学分要求") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "可对照教务系统「学生学业情况查询」或本专业培养方案填入要求学分：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = totalStr,
                        onValueChange = { totalStr = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("毕业总学分要求") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = compStr,
                            onValueChange = { compStr = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("必修要求") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = elecStr,
                            onValueChange = { elecStr = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("专业选修要求") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = genStr,
                            onValueChange = { genStr = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("通识/公选要求") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = pracStr,
                            onValueChange = { pracStr = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("实践环节要求") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateCreditTargets(
                            GraduationCreditTargets(
                                totalRequired = totalStr.toDoubleOrNull() ?: 160.0,
                                compulsoryRequired = compStr.toDoubleOrNull() ?: 105.0,
                                electiveRequired = elecStr.toDoubleOrNull() ?: 30.0,
                                generalRequired = genStr.toDoubleOrNull() ?: 10.0,
                                practiceRequired = pracStr.toDoubleOrNull() ?: 15.0
                            )
                        )
                        showEditTargetsDialog = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showEditTargetsDialog = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 学业筛选区的下划线式纸面触发器（学期 / 绩点口径共用）：无填充、无外框，仅文字 + 主色小箭头 +
 * 1dp 发丝下划线。下划线用 drawBehind 画在内容宽度上（不再用 fillMaxWidth 的独立底线），
 * 让「全部学期」「有效去重」两个触发器按内容包裹、在同一行并排；触控高度为 48dp。
 */
@Composable
private fun GradeFilterTrigger(
    text: String,
    onClickLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val underlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .drawBehind {
                    val stroke = HaiyuEditorial.Hairline.toPx()
                    val y = size.height - stroke / 2f
                    drawLine(
                        color = underlineColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = stroke
                    )
                }
                .padding(bottom = 4.dp)
        ) {
            Text(
                text = text,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

/** 学业空态：潮汐线 + serif 标题 + 纸面说明 + 主色 CTA，替代旧的大图标 + 糖果提示块。 */
@Composable
internal fun EmptyAcademicHint(
    title: String,
    desc: String,
    extraNotice: String? = null,
    onJumpToSync: () -> Unit
) {
    // 空态可纵向滚动并保持居中（与 TasksContent 空态同款）：小屏 / 1.3×、2.0× 大字号下
    // 标题、说明、跳过提示与「前往广海教务同步」主 CTA 不会被挤出视口且始终可达；1.0× 下布局等价。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HaiyuEditorial.PageHorizontal, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HaiyuTideMark(
                modifier = Modifier.width(76.dp).height(26.dp),
                color = MaterialTheme.colorScheme.primary,
                alpha = 0.6f,
                strokeWidth = 1.3.dp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.School,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 340.dp)
            )
            if (!extraNotice.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                    border = BorderStroke(
                        HaiyuEditorial.Hairline,
                        MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.14f)
                    ),
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp).padding(top = 2.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = extraNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onJumpToSync,
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("前往广海教务同步")
            }
        }
    }
}

/**
 * GPA 封面里的 3 个统计列：数值用 serif 展示体在上、标签在下，左对齐，列间由调用方的发丝竖线切分。
 * 数值始终是单个不可折行的 token（`maxLines = 1, softWrap = false`）：1.0× 为 19sp；1.3× 等大字号
 * 降一档到 15sp（实际约 19.5sp）配合加宽的学分列，避免「27.5/41.5」这类数字被拆行；标签允许最多两行。
 */
@Composable
private fun StatSmallColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    fgColor: Color = Color.White
) {
    val largeFont = isLargeFontScale(LocalDensity.current.fontScale)
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        Text(
            text = value,
            color = fgColor,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            fontSize = if (largeFont) 15.sp else 19.sp,
            lineHeight = if (largeFont) 20.sp else 23.sp,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = label,
            color = fgColor.copy(alpha = 0.78f),
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            maxLines = 2
        )
    }
}

/** GPA 封面上随主数字展示的只读口径标签（非控件，不占触控区）：主色圆点 + 小字，不再用胶囊底。 */
@Composable
private fun HeroScopeTag(text: String, fgColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(fgColor.copy(alpha = 0.72f))
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            color = fgColor.copy(alpha = 0.94f),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2
        )
    }
}

@Composable
internal fun AddSimulatedGradeDialog(
    onDismiss: () -> Unit,
    onSave: (GradeItem) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var score by remember { mutableStateOf("90") }
    var credit by remember { mutableStateOf("3.0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("模拟算分（测算 GPA）") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称 *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = score,
                        onValueChange = { score = it },
                        label = { Text("预计分数") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = credit,
                        onValueChange = { credit = it },
                        label = { Text("学分") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "按广海 5 分制折算（90分=4.0，85分=3.5，低于60=0）。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        val s = score.toDoubleOrNull() ?: 80.0
                        val c = credit.toDoubleOrNull() ?: 2.0
                        val gp = if (s < 60.0) 0.0 else ((s - 50.0) / 10.0).coerceAtLeast(1.0)
                        onSave(
                            GradeItem(
                                academicYear = "模拟测算",
                                semester = "自定义",
                                courseName = trimmed,
                                score = score.trim(),
                                gradePoint = gp,
                                credit = c,
                                courseType = "模拟课程",
                                isSimulated = true
                            )
                        )
                    }
                }
            ) { Text("加入计算") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
