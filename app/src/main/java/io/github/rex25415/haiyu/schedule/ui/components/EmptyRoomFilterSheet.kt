package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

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

/** Sheet 内每个筛选分组的标题：labelLarge 加粗 primary 色，并向 TalkBack 标记为 heading。 */
@Composable
internal fun EmptyFilterSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(top = 2.dp)
            .semantics { heading() }
    )
}
