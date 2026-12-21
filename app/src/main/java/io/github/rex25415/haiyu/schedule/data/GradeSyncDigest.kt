package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.GradeItem

/** 单次同步里一组「同名 + 同考试性质」成绩的更正；[isGradePoint] 为 true 时数字是绩点而不是分数。 */
internal data class GradeDigestChanged(
    val courseName: String,
    val oldScore: String,
    val newScore: String,
    val isGradePoint: Boolean = false
)

/** 一次成绩同步的「新增 / 更正」摘要（纯本地计算，不参与持久化）。 */
internal data class GradeSyncDigest(
    val added: List<String>,
    val changed: List<GradeDigestChanged>
) {
    val isEmpty: Boolean
        get() = added.isEmpty() && changed.isEmpty()

    /**
     * 单行中文摘要，例：`成绩有更新：新增 2 门（高等数学、大学物理）；更正 1 门（线性代数 78→85）`。
     *
     * 注意：摘要里绝不出现“空格 + 中点 + 空格”。教务中心结果弹窗会按该分隔符把摘要切成多行
     * bullet，所以这里只用“；”“、”“（）”。新增/更正各最多列 [MAX_DIGEST_ITEMS] 项，
     * 超出时追加“等 N 门”（N 为真实总数）；整行尽量不超过 [MAX_DIGEST_SUMMARY_LENGTH] 字。
     */
    fun summaryLine(): String? {
        if (isEmpty) return null
        var addedShown = added.size.coerceAtMost(MAX_DIGEST_ITEMS)
        var changedShown = changed.size.coerceAtMost(MAX_DIGEST_ITEMS)
        while (true) {
            val line = digestLine(addedShown, changedShown)
            if (line.length <= MAX_DIGEST_SUMMARY_LENGTH) return line
            // 超长时从较长的那一段开始收起明细，保留两类变化和真实总数；实在收不下才截断。
            val addedLength = addedSection(addedShown)?.length ?: 0
            val changedLength = changedSection(changedShown)?.length ?: 0
            when {
                addedShown > 1 && (changedShown <= 1 || addedLength >= changedLength) -> addedShown--
                changedShown > 1 -> changedShown--
                else -> return line.take(MAX_DIGEST_SUMMARY_LENGTH - 1) + "…"
            }
        }
    }

    private fun digestLine(addedShown: Int, changedShown: Int): String {
        val sections = listOfNotNull(addedSection(addedShown), changedSection(changedShown))
        return DIGEST_PREFIX + sections.joinToString("；")
    }

    private fun addedSection(shown: Int): String? {
        if (added.isEmpty()) return null
        val names = added.take(shown).joinToString("、") { sanitizeDigestText(it) }
        val body = if (shown < added.size) "${names}等 ${added.size} 门" else names
        return "新增 ${added.size} 门（$body）"
    }

    private fun changedSection(shown: Int): String? {
        if (changed.isEmpty()) return null
        val items = changed.take(shown).joinToString("、") { describeGradeChange(it) }
        val body = if (shown < changed.size) "${items}等 ${changed.size} 门" else items
        return "更正 ${changed.size} 门（$body）"
    }
}

private const val DIGEST_PREFIX = "成绩有更新："
private const val MAX_DIGEST_ITEMS = 3
private const val MAX_DIGEST_SUMMARY_LENGTH = 70

private fun describeGradeChange(change: GradeDigestChanged): String {
    val oldScore = sanitizeDigestText(change.oldScore)
    val newScore = sanitizeDigestText(change.newScore)
    val unit = if (change.isGradePoint) " 绩点" else ""
    return "${sanitizeDigestText(change.courseName)} $oldScore→$newScore$unit"
}

/** 防止课名/分数里恰好带“ · ”或换行，破坏结果弹窗按“ · ”切行或把单行摘要撑成多行。 */
private fun sanitizeDigestText(raw: String): String =
    raw.replace(" · ", " ").replace('\n', ' ').replace('\r', ' ').trim()

/**
 * 纯函数：比较一次成绩同步前后的列表，得出“新增了哪些课、哪门更正了”。
 *
 * 降噪规则：
 * - 示例 / 模拟成绩（[GradeItem.isSimulated]、[GradeItem.isDemo]）完全不参与；
 * - 按 (academicYear, semester) 分学期。previous 里该学期没有真实成绩时（首次同步该学期），
 *   整学期视为基线，不报“新增 N 门”；previous 只有别的学期也不影响这一判断；
 * - 同 term 内按 [gradeSyncLooseKey]（学年|学期|课名|考试性质）分组；多行先排序再比较，
 *   不依赖分组/列表顺序；
 * - 只对 incoming 中出现的 key 判定：key 不在 previous 同 term → 计入新增（课名）；
 *   key 两边都有但分数不同 → 报“旧→新”；分数相同但绩点不同也报（标 isGradePoint）；
 *   只改 userMemo / breakdown / teacher 不算更正；不报告“移除”。
 *
 * 返回的 [GradeSyncDigest.added] 按课名排序并去重，[GradeSyncDigest.changed] 按课名/分数排序，
 * 因此与入参顺序无关，摘要内容稳定。
 */
internal fun detectGradeChanges(
    previous: List<GradeItem>,
    incoming: List<GradeItem>
): GradeSyncDigest {
    val previousReal = previous.filterNot { it.isSimulated || it.isDemo }
    val incomingReal = incoming.filterNot { it.isSimulated || it.isDemo }
    if (previousReal.isEmpty() || incomingReal.isEmpty()) return GradeSyncDigest(emptyList(), emptyList())

    val previousByTerm = previousReal.groupBy { it.academicYear to it.semester }
    val added = mutableListOf<String>()
    val changed = mutableListOf<GradeDigestChanged>()

    for ((term, incomingRows) in incomingReal.groupBy { it.academicYear to it.semester }) {
        // previous 里这个学期没有任何真实成绩（或根本没有这个学期）：整体当基线，不报新增。
        val previousRows = previousByTerm[term] ?: continue
        val previousByKey = previousRows.groupBy { it.gradeSyncLooseKey() }
        for ((key, newGroup) in incomingRows.groupBy { it.gradeSyncLooseKey() }) {
            val oldGroup = previousByKey[key]
            if (oldGroup == null) {
                added += newGroup.first().courseName.trim()
            } else {
                detectGradeGroupChange(oldGroup, newGroup)?.let { changed += it }
            }
        }
    }

    return GradeSyncDigest(
        added = added.distinct().sorted(),
        changed = changed.sortedWith(
            compareBy<GradeDigestChanged>(
                { it.courseName },
                { it.oldScore },
                { it.newScore },
                { it.isGradePoint }
            )
        )
    )
}

/** 同一个 [gradeSyncLooseKey] 分组内的比较：先比排序后的分数，再比排序后的绩点；其余字段变化忽略。 */
private fun detectGradeGroupChange(
    oldRows: List<GradeItem>,
    newRows: List<GradeItem>
): GradeDigestChanged? {
    val courseName = newRows.first().courseName.trim()
    val oldScores = sortedScores(oldRows)
    val newScores = sortedScores(newRows)
    if (oldScores != newScores) {
        return GradeDigestChanged(courseName, oldScores.joinToString("/"), newScores.joinToString("/"))
    }
    val oldPoints = oldRows.map { it.gradePoint }.sorted()
    val newPoints = newRows.map { it.gradePoint }.sorted()
    if (oldPoints != newPoints) {
        return GradeDigestChanged(
            courseName = courseName,
            oldScore = oldPoints.joinToString("/") { formatGradePoint(it) },
            newScore = newPoints.joinToString("/") { formatGradePoint(it) },
            isGradePoint = true
        )
    }
    return null
}

private fun sortedScores(rows: List<GradeItem>): List<String> =
    rows.map { it.score.trim() }.sortedWith { a, b ->
        val left = a.toDoubleOrNull()
        val right = b.toDoubleOrNull()
        if (left != null && right != null) left.compareTo(right) else a.compareTo(b)
    }

private fun formatGradePoint(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
