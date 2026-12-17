package io.github.rex25415.haiyu.schedule.data

import io.github.rex25415.haiyu.schedule.model.GradeItem

internal fun GradeItem.gradeSyncIdentityKey(): String =
    "$academicYear|$semester|${courseName.trim()}|${examNature.trim()}|${score.trim()}|${teacher.trim()}"

internal fun GradeItem.gradeSyncLooseKey(): String =
    "$academicYear|$semester|${courseName.trim()}|${examNature.trim()}"

private fun GradeItem.gradeSyncNameKey(): String =
    "$academicYear|$semester|${courseName.trim()}"

/**
 * 把新同步回来的成绩并入本地状态：
 * - 教务分项 [GradeItem.breakdown] 以新数据为准（新值为空才回填旧值）；
 * - 用户手写 [GradeItem.userMemo] 永远从旧记录继承，绝不因再次同步丢失；
 * - 匹配优先用「学年|学期|课名|考试性质|分数|教师」，找不到唯一匹配才逐级放宽，避免同名初修/补考串备注。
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
        fresh.copy(
            userMemo = prev?.userMemo.orEmpty(),
            breakdown = if (fresh.breakdown.isBlank() && prev != null) prev.breakdown else fresh.breakdown
        )
    }
}

