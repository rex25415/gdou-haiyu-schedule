package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.GradeItem

internal fun GradeItem.gradeSyncIdentityKey(): String =
    "$academicYear|$semester|${courseName.trim()}|${examNature.trim()}|${score.trim()}|${teacher.trim()}"

internal fun GradeItem.gradeSyncLooseKey(): String =
    "$academicYear|$semester|${courseName.trim()}|${examNature.trim()}"

private fun GradeItem.gradeSyncNameKey(): String =
    "$academicYear|$semester|${courseName.trim()}"

/**
 * v3.7.0 及更早版本里，成绩分项字段（breakdown）同时被当作“用户手写备忘”使用（旧 UI 标签是
 * “平时/实验/期末分项成绩或备忘”）。要猜测一段旧 breakdown 是教务原始分项还是用户改写过的文本：
 * 教务生成格式固定为 `平时:90 · 期中:88 · 实验:85 · 期末:92`（标签按 平时→期中→实验→期末 递增，
 * 值为数字/常见等级词）。只有完全符合该格式才认为“大概率是教务原文”，不往 userMemo 复制。
 */
private val SERVER_BREAKDOWN_LABELS = listOf("平时", "期中", "实验", "上机", "实践", "作业", "考勤", "口试", "期末", "补考", "重修", "总评")
private val SERVER_BREAKDOWN_PART = Regex("""^(平时|期中|实验|上机|实践|作业|考勤|口试|期末|补考|重修|总评)(?:\(\d+(?:\.\d+)?%\))?:(.+)$""")
private val SERVER_BREAKDOWN_VALUE = Regex(
    """^(?:\d+(?:\.\d+)?%?|优秀|良好|中等|及格|不及格|合格|不合格|免修|缓考|缺考|通过|未通过)$"""
)

internal fun looksLikeServerBreakdown(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return false
    val parts = trimmed.split(" · ")
    if (parts.size !in 1..SERVER_BREAKDOWN_LABELS.size) return false
    var lastIndex = -1
    for (part in parts) {
        val match = SERVER_BREAKDOWN_PART.matchEntire(part.trim()) ?: return false
        val index = SERVER_BREAKDOWN_LABELS.indexOf(match.groupValues[1])
        if (index <= lastIndex) return false
        if (!SERVER_BREAKDOWN_VALUE.matches(match.groupValues[2].trim())) return false
        lastIndex = index
    }
    return true
}

/**
 * 升级后的一次性迁移：把旧 breakdown 的“可能是用户手写”的文本同时写进 userMemo，
 * 并把旧值快照进 legacyBreakdown（低噪音：教务标准格式不复制，避免所有用户凭空多出备注）。
 * 即使这里没猜中（例如教务分项格式变化），legacyBreakdown 仍保留旧值，首次同步时可再比较一次。
 * 幂等：已有 userMemo 或已存在 legacyBreakdown 的记录原样返回。
 */
internal fun migrateLegacyGradeMemos(grades: List<GradeItem>): List<GradeItem> {
    return grades.map { grade ->
        val legacy = grade.breakdown.trim()
        if (grade.userMemo.isNotBlank() || legacy.isEmpty() || grade.legacyBreakdown.isNotBlank()) {
            grade
        } else {
            grade.copy(
                userMemo = if (looksLikeServerBreakdown(legacy)) "" else legacy,
                legacyBreakdown = legacy
            )
        }
    }
}

/**
 * 把新同步回来的成绩并入本地状态：
 * - 教务分项 [GradeItem.breakdown] 以新数据为准（新值为空才回填旧值）；
 * - 用户手写 [GradeItem.userMemo] 永远从旧记录继承，绝不因再次同步丢失；
 * - 匹配优先用「学年|学期|课名|考试性质|分数|教师」，找不到唯一匹配才逐级放宽，避免同名初修/补考串备注；
 * - 迁移期：若旧记录带 [GradeItem.legacyBreakdown] 且本次 fresh.breakdown 与旧值不同、旧值又不像教务标准格式，
 *   就把旧值回填进 userMemo（用户手写文本被首次非空 fresh.breakdown 覆盖前的最后一道找回），随后清空快照。
 */
internal fun mergeSyncedGrades(
    previousGrades: List<GradeItem>,
    syncedGrades: List<GradeItem>
): List<GradeItem> {
    val previous = previousGrades.filterNot { it.isSimulated }
    val byExact = previous.groupBy { it.gradeSyncIdentityKey() }
    val byLoose = previous.groupBy { it.gradeSyncLooseKey() }
    val byName = previous.groupBy { it.gradeSyncNameKey() }
    return syncedGrades.map { fresh ->
        val exact = byExact[fresh.gradeSyncIdentityKey()]?.firstOrNull()
        val loose = if (exact == null) byLoose[fresh.gradeSyncLooseKey()]?.singleOrNull() else null
        val byNameOnly = if (exact == null && loose == null) byName[fresh.gradeSyncNameKey()]?.singleOrNull() else null
        val prev = exact ?: loose ?: byNameOnly
        val prevMemo = prev?.userMemo.orEmpty()
        val legacy = prev?.legacyBreakdown.orEmpty().trim()
        // 旧 breakdown 只有在“明显不是教务标准分项”时才被当作，且只当作，用户手写备忘。
        val legacyIsUserText = legacy.isNotEmpty() && !looksLikeServerBreakdown(legacy)
        val recoveredLegacyMemo = when {
            prev == null || legacy.isEmpty() -> null
            prevMemo.isNotBlank() -> null
            fresh.breakdown.trim() == legacy -> null
            !legacyIsUserText -> null
            else -> legacy
        }
        fresh.copy(
            userMemo = prevMemo.ifBlank { recoveredLegacyMemo.orEmpty() },
            // 旧值若是用户手写文本，已经进了 userMemo，就不再回填进“教务分项”造成重复展示；
            // 教务标准格式或非迁移期记录仍按原逻辑：新值为空时回填旧值（包含此前按需拉取缓存的平时/期末明细）。
            breakdown = if (fresh.breakdown.isBlank() && prev != null && !legacyIsUserText) prev.breakdown else fresh.breakdown,
            legacyBreakdown = "",
            jxbId = fresh.jxbId.ifBlank { prev?.jxbId.orEmpty() },
            xnmCode = fresh.xnmCode.ifBlank { prev?.xnmCode.orEmpty() },
            xqmCode = fresh.xqmCode.ifBlank { prev?.xqmCode.orEmpty() },
            submitTime = fresh.submitTime.ifBlank { prev?.submitTime.orEmpty() },
            college = fresh.college.ifBlank { prev?.college.orEmpty() },
            examMethod = fresh.examMethod.ifBlank { prev?.examMethod.orEmpty() }
        )
    }
}
