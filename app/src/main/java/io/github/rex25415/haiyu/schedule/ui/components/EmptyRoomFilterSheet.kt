package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial

/**
 * 查空教室筛选底部 Sheet 的纯展示逻辑（无 Compose 状态，可在 JVM 单测中直接验证）。
 *
 * 这里只负责“怎么把同一组筛选状态说清楚”，不读写任何查询/筛选状态：
 * - [emptyRoomFilterSummary] 与折叠摘要行使用同一份顺序与分隔符，保证“折叠看到的 = Sheet 里选中的”；
 * - [emptyRoomSheetCtaLabel] 决定 Sheet 底部粘性主 CTA 的准确文案（查询未返回时为“收起筛选”，
 *   有结果时为“查看 N 间空教室”，N 与主页面结果计数来自同一个 filteredRooms.size）；
 * - [emptyRoomFilterHint] 沿用原内联筛选面板的三种说明，仅按“是否已有结果 / 是否正在查询”切换。
 */

internal fun emptyRoomFilterSummary(
    campusLabel: String,
    weekNumber: Int,
    dayLabel: String,
    slotLabel: String,
    buildingLabel: String,
    floorLabel: String?,
    onlySelfStudy: Boolean,
    sizeLabel: String
): String = buildList {
    add(campusLabel)
    add("第${weekNumber}周 $dayLabel")
    add(slotLabel)
    add(
        buildString {
            append(buildingLabel)
            if (floorLabel != null) append(" $floorLabel")
        }
    )
    add(if (onlySelfStudy) "仅自习教室" else "自习+专业室")
    add(sizeLabel)
}.joinToString(" · ")

internal fun emptyRoomSheetCtaLabel(resultCount: Int?): String =
    if (resultCount == null) "收起筛选" else "查看 $resultCount 间空教室"

internal fun emptyRoomFilterHint(isQuerying: Boolean, hasResults: Boolean): String = when {
    !hasResults && isQuerying -> "正在从教务系统拉取该时段的空教室，请稍候…"
    !hasResults -> "选好节次与楼栋后点下方「立即查询」，即可查看该时段空教室。"
    else -> "楼栋数字=当前类别/座数下空房数 · 改节次重查，其余即时生效"
}

/**
 * Sheet 内每个筛选分组的标题（v6 Coastal Editorial）：primary 色 [HaiyuEditorial.Overline] 眉题 +
 * 一条发丝线，像编辑版面的栏目标签；仍向 TalkBack 标记为 heading，文案与调用点不变。
 */
@Composable
internal fun EmptyFilterSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(top = 8.dp)) {
        Text(
            text = text,
            style = HaiyuEditorial.Overline,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(modifier = Modifier.height(3.dp))
        EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f))
    }
}
