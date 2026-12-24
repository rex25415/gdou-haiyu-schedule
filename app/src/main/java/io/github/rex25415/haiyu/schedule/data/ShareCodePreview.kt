package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.model.ScheduleShareBundle

internal const val SHARE_CODE_TERM_LABEL_MISSING = "学期名未填写"

private const val SHARE_CODE_PREVIEW_ERROR_MAX_CHARS = 160

/**
 * 分享码导入前的纯聚合预检视图（只读、无副作用）。
 *
 * 仅保留校区 / 学期 / 规模等汇总字段：不持有 [ScheduleShareBundle]，也不含课程名、教师、
 * 教室、备注等任何明细，避免借手机或投屏时泄露对方课表内容。确认面板只展示 [previewLines]；
 * 真正导入仍由原有 `onImportCode` → `importScheduleShareCode` 完成解析、校验、安全快照与落盘，
 * 本模型不参与任何写操作。
 *
 * 跨校区 / 跨学期 / 开学日变化只作为提醒，不阻塞导入。
 */
data class ShareCodePreview(
    /** 对方分享包里的目标校区。 */
    val targetCampus: GdouCampus,
    /** 目标校区中文名（[GdouCampus.label]）。 */
    val targetCampusLabel: String,
    /** 目标学期标签；未填写时为 [SHARE_CODE_TERM_LABEL_MISSING]。 */
    val targetTermLabel: String,
    /** 分享包是否未填写学期标签（导入时会沿用本机标签）。 */
    val targetTermMissing: Boolean,
    /** 分享包声明的总周数。 */
    val totalWeeks: Int,
    /** 分享包内的课程条数。 */
    val courseCount: Int,
    /** 分享包内的单周调课记录条数（`courseWeekMoves.size`）。 */
    val moveCount: Int,
    /** 本机当前课程条数（负数按 0 处理）。 */
    val currentCourseCount: Int,
    /** 导入后的本机课程条数（等于 [courseCount]）。 */
    val afterImportCourseCount: Int,
    /** 本机当前校区。 */
    val currentCampus: GdouCampus,
    /** 本机当前学期标签（已 trim）。 */
    val currentTermLabel: String,
    /** 目标校区与本机当前校区不同。 */
    val switchesCampus: Boolean,
    /** 对方填写了学期标签且与本机当前标签（trim 后）不同。 */
    val switchesTerm: Boolean,
    /** 本机当前开学日（trim 后的原值；比较时按严格 ISO 日期规范化）。 */
    val currentStartDate: String,
    /** 对方分享包内规范化后的开学日（yyyy-MM-dd）；未填写或非法时为 null。 */
    val targetStartDate: String?,
    /**
     * 对方开学日非空、规范化后有效，且与本机有效开学日不同（本机为空或非法时也按不同处理）。
     * 目标为空时导入会沿用本机开学日，因此不算变化。
     */
    val startDateChanged: Boolean
) {
    /** 第一行：对方课表的校区、学期与规模汇总。 */
    val summaryLine: String
        get() = "将导入：$targetCampusLabel · $targetTermLabel · $totalWeeks 周 · $courseCount 条课程 · $moveCount 条调课记录"

    /** 第二行：本机课程条数 → 导入后的课程条数。 */
    val countLine: String
        get() = "本机课程 $currentCourseCount → $afterImportCourseCount 条"

    /**
     * 跨校区 / 跨学期提醒（比较前 trim）。只是提醒，不阻塞导入；
     * 与当前一致时为 null，不占行。
     */
    val switchReminder: String?
        get() {
            if (!switchesCampus && !switchesTerm) return null
            val currentContext = "${currentCampus.label} · ${currentTermLabel.ifBlank { SHARE_CODE_TERM_LABEL_MISSING }}"
            return when {
                switchesCampus && switchesTerm ->
                    "将与当前校区和学期不同（本机：$currentContext），导入后会一并切换校区与学期。"
                switchesCampus ->
                    "将与当前校区不同（本机：${currentCampus.label}），导入后会切换校区。"
                else ->
                    "将与当前学期不同（本机：${currentTermLabel.ifBlank { SHARE_CODE_TERM_LABEL_MISSING }}），导入后会切换学期。"
            }
        }

    /**
     * 开学日变化提醒：明确给出新旧日期与周次日期影响，避免只提示“学期设置改变”。
     * 开学日未变化（或目标为空 / 非法）时为 null。
     */
    val startDateReminder: String?
        get() {
            if (!startDateChanged) return null
            val newDate = targetStartDate ?: return null
            val oldDate = normalizeStrictIsoDate(currentStartDate)
            return if (oldDate != null) {
                "开学日将由 $oldDate 改为 $newDate，周次日期会随之调整。"
            } else {
                "开学日将改为 $newDate（本机未填写或无效），周次日期会随之调整。"
            }
        }

    /** 对方未填写学期名时，说明导入后会沿用本机学期标签；否则为 null。 */
    val termFallbackNote: String?
        get() = if (targetTermMissing) "对方未填写学期名，导入后沿用本机学期标签。" else null

    /** 确认面板按顺序展示的纯文本行（全部为聚合信息，不含任何课程明细）。 */
    val previewLines: List<String>
        get() = listOfNotNull(summaryLine, countLine, switchReminder, startDateReminder, termFallbackNote)
}

/**
 * 把已通过 `parseScheduleShareCode` 校验 / 规范化的分享包汇总成导入前预览。
 *
 * 语义与 `applyScheduleShareBundle` 对齐：
 * - 校区总是改用对方的，因此与本机不同即提醒“将切换校区”；
 * - 对方填写了学期标签才覆盖本机标签，未填写时沿用本机标签，因此空标签不算“跨学期”；
 * - 对方开学日非空且规范化为合法日期时覆盖本机开学日，与本机有效值不同即单独给出新旧日期提醒；
 *   对方开学日为空表示沿用本机（不算变化）；非法目标日期在生产解析阶段已被拒绝，这里安全忽略、不当作变化；
 * - 字符串比较前 trim，避免仅首尾空白造成误报；
 * - 导入后课程条数 = 规范化分享包内的课程条数。
 */
fun buildShareCodePreview(
    bundle: ScheduleShareBundle,
    currentCourseCount: Int,
    currentTermLabel: String,
    currentCampus: GdouCampus,
    currentStartDate: String = ""
): ShareCodePreview {
    val targetTermRaw = bundle.academicYearLabel.trim()
    val currentTermRaw = currentTermLabel.trim()
    val targetTermMissing = targetTermRaw.isEmpty()
    val targetStartNormalized = normalizeStrictIsoDate(bundle.semesterStartDate)
    val currentStartRaw = currentStartDate.trim()
    val currentStartNormalized = normalizeStrictIsoDate(currentStartRaw)
    // 目标开学日为空 → 导入沿用本机（不算变化）；目标非空但非法 → 生产解析已拒绝，纯函数安全忽略。
    val startDateChanged = targetStartNormalized != null && targetStartNormalized != currentStartNormalized
    return ShareCodePreview(
        targetCampus = bundle.campus,
        targetCampusLabel = bundle.campus.label,
        targetTermLabel = if (targetTermMissing) SHARE_CODE_TERM_LABEL_MISSING else targetTermRaw,
        targetTermMissing = targetTermMissing,
        totalWeeks = bundle.totalWeeks,
        courseCount = bundle.courses.size,
        moveCount = bundle.courseWeekMoves.size,
        currentCourseCount = currentCourseCount.coerceAtLeast(0),
        afterImportCourseCount = bundle.courses.size,
        currentCampus = currentCampus,
        currentTermLabel = currentTermRaw,
        switchesCampus = bundle.campus != currentCampus,
        switchesTerm = !targetTermMissing && targetTermRaw != currentTermRaw,
        currentStartDate = currentStartRaw,
        targetStartDate = targetStartNormalized,
        startDateChanged = startDateChanged
    )
}

/**
 * 是否应发起一次预检：空白输入忽略，正在校验时防抖（按钮同时禁用）。
 */
internal fun shouldStartShareCodePreview(raw: String, isPreviewing: Boolean): Boolean =
    raw.isNotBlank() && !isPreviewing

/**
 * 校验失败时输入框下方内联展示的文案：只取 `error.message` 中的原因部分，压缩空白并截断。
 * kotlinx.serialization 的解码异常会在 `JSON input:` / `Current input:` 后附带输入片段，
 * 这里截断该段，因此内联提示不包含原始分享码、异常类名或堆栈；消息为空时给出兜底提示。
 */
internal fun normalizeShareCodePreviewError(error: Throwable?): String {
    val reasonOnly = error?.message.orEmpty()
        .substringBefore("JSON input:")
        .substringBefore("Current input:")
    val normalized = reasonOnly
        .replace(Regex("\\s+"), " ")
        .trim()
    return when {
        normalized.isEmpty() -> "分享码校验失败，请检查是否复制完整后重试"
        normalized.length > SHARE_CODE_PREVIEW_ERROR_MAX_CHARS ->
            normalized.take(SHARE_CODE_PREVIEW_ERROR_MAX_CHARS) + "…"
        else -> normalized
    }
}
