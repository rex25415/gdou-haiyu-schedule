package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.data.GdouTimeRules
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.ClassroomDaySchedule
import io.github.rex25415.haiyu.schedule.model.CourseItem
import io.github.rex25415.haiyu.schedule.model.DarkModeOption
import io.github.rex25415.haiyu.schedule.model.EmptyClassroomItem
import io.github.rex25415.haiyu.schedule.model.GdouCampus
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private data class EmptySlotPreset(
    val startSection: Int,
    val endSection: Int,
    val label: String
)

private enum class RoomSizeFilter(val label: String) {
    ALL("不限座"),
    SMALL("小室 ≤60座"),
    LARGE("大室 ≥100座")
}

// ---- Shared empty-classroom chip design tokens ------------------------------------------------
// One Quiet-Mint chip grammar for the whole pane: 36dp visual height (44dp touch box), 10dp radius,
// 12sp label. Selected = primaryContainer + primary border + Check + onPrimaryContainer; unselected
// = surfaceContainerLowest + outlineVariant. Only the single main CTA stays solid primary.
private val EmptyChipShape = RoundedCornerShape(10.dp)
private val EmptyChipVisualHeight = 36.dp
private val EmptyChipTouchHeight = 44.dp
private val EmptyTabularStyle = TextStyle(fontFeatureSettings = "tnum")

private enum class EmptyChipTone {
    /** Filter chip: unselected = white surface + outline, selected = primaryContainer + Check. */
    NEUTRAL,

    /** Tonal action chip (favourite classroom shortcut / same-floor suggestion); never a selected state. */
    ACTION
}

private fun seatBadgeText(seats: String): String? =
    seats.trim().takeIf { it.isNotBlank() && it != "0" }?.let { "${it}座" }

/**
 * Single source of truth for every filter chip in the empty-classroom pane.
 *
 * - [selected] == null renders an action chip (favourites, sibling suggestions) without toggle semantics.
 * - Every toggle uses one selected grammar: primaryContainer fill + primary border + leading Check
 *   + onPrimaryContainer bold text, so selection survives monochrome / colour-vision differences.
 * - Labels never set `softWrap = false` / `maxLines = 1`, so at large font scales FlowRow can wrap the
 *   chip (and even its label) instead of cutting glyphs in half.
 */
@Composable
private fun EmptyChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    badge: String? = null,
    tone: EmptyChipTone = EmptyChipTone.NEUTRAL,
    leadingIcon: ImageVector? = null,
    leadingIconDescription: String? = null,
    leadingIconTint: Color? = null,
    dimmed: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val isSelected = selected == true
    val containerColor = when {
        isSelected -> cs.primaryContainer
        tone == EmptyChipTone.ACTION -> cs.secondaryContainer
        else -> cs.surfaceContainerLowest
    }
    val contentColor = when {
        isSelected -> cs.onPrimaryContainer
        tone == EmptyChipTone.ACTION -> cs.onSecondaryContainer
        dimmed -> cs.onSurfaceVariant
        else -> cs.onSurface
    }
    val borderColor = when {
        isSelected -> cs.primary
        tone == EmptyChipTone.ACTION -> cs.secondary.copy(alpha = 0.25f)
        dimmed -> cs.outlineVariant.copy(alpha = 0.8f)
        else -> cs.outlineVariant
    }
    val badgeContainer = when {
        isSelected -> cs.primary.copy(alpha = 0.14f)
        tone == EmptyChipTone.ACTION -> cs.onSecondaryContainer.copy(alpha = 0.10f)
        dimmed -> cs.onSurfaceVariant.copy(alpha = 0.10f)
        else -> cs.primary.copy(alpha = 0.10f)
    }
    val badgeContent = when {
        isSelected -> cs.onPrimaryContainer
        tone == EmptyChipTone.ACTION -> cs.onSecondaryContainer
        dimmed -> cs.onSurfaceVariant
        else -> cs.primary
    }
    val interaction = if (selected != null) {
        Modifier.selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = EmptyChipTouchHeight)
            .clip(EmptyChipShape)
            .then(interaction),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = EmptyChipShape,
            border = BorderStroke(if (isSelected) 1.0.dp else 0.7.dp, borderColor),
            modifier = Modifier.heightIn(min = EmptyChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isSelected -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    leadingIcon != null -> {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = leadingIconDescription,
                            tint = leadingIconTint ?: contentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }
                Text(
                    text = label,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = when {
                        isSelected -> FontWeight.Bold
                        tone == EmptyChipTone.ACTION -> FontWeight.SemiBold
                        else -> FontWeight.Medium
                    },
                    textAlign = TextAlign.Center
                )
                if (badge != null) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Surface(
                        color = badgeContainer,
                        contentColor = badgeContent,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = badge,
                            style = EmptyTabularStyle,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pill used for the two time/campus quick controls in the control-card header. It shares the 44dp
 * touch box of [EmptyChip], so wrapping the header at large font scales keeps comfortable targets.
 */
@Composable
private fun EmptyHeaderPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.primary
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = EmptyChipTouchHeight)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = shape,
            border = BorderStroke(0.8.dp, contentColor.copy(alpha = 0.20f)),
            modifier = Modifier.heightIn(min = 36.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = text,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                if (trailingIcon != null) {
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Filter summary / sheet opener: a single full-width, at-least-48dp-high row that summarises every
 * active choice (campus/week/day, slot, building/floor, category, seat size) and opens the dedicated
 * filter bottom sheet. Keeping it a real button (not a tiny text link) preserves touch size and
 * gives TalkBack an explicit “打开筛选面板” action. It stays visible in the main page for every
 * state (loading / error / results), so opening the sheet never hides the result list or count.
 */
@Composable
private fun EmptyFilterSummaryRow(
    summary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开筛选面板",
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = cs.surfaceContainerLow,
            contentColor = cs.onSurface,
            shape = shape,
            border = BorderStroke(0.7.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "修改筛选",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = cs.primary,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.width(1.dp))
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * A single classroom tile inside a building card. The 44dp touch box is centred around the 36dp
 * visual chip; the seat badge has a fixed minimum width and tabular digits so badges line up from
 * tile to tile, with a solid primaryContainer fill (no alpha) to keep the seat number high-contrast.
 */
@Composable
private fun EmptyRoomCell(
    roomName: String,
    seatsBadge: String?,
    isFavorite: Boolean,
    isSameFloor: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val shape = EmptyChipShape
    val containerColor = when {
        isFavorite -> cs.primaryContainer.copy(alpha = 0.55f)
        isSameFloor -> cs.secondaryContainer.copy(alpha = 0.62f)
        else -> cs.surfaceContainerLow
    }
    val borderColor = if (isFavorite || isSameFloor) cs.primary.copy(alpha = 0.72f) else cs.outlineVariant
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = EmptyChipTouchHeight)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = containerColor,
            contentColor = cs.onSurface,
            shape = shape,
            border = BorderStroke(if (isFavorite || isSameFloor) 1.1.dp else 0.8.dp, borderColor),
            modifier = Modifier.heightIn(min = EmptyChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = "常去教室",
                        tint = cs.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                } else if (isSameFloor) {
                    Icon(
                        imageVector = Icons.Rounded.NearMe,
                        contentDescription = "课表同楼层",
                        tint = cs.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = roomName,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                if (!seatsBadge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Surface(
                        color = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = seatsBadge,
                            style = EmptyTabularStyle,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 38.dp)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Shared "quiet moment" card for the initial-loading / idle / empty / no-match states, so every
 * state has the same icon → headline → explanation → actions reading order.
 */
@Composable
private fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
            content()
        }
    }
}

/**
 * Static, animation-free placeholder shown under the loading card while the first query is in
 * flight, so a slow (tens of seconds) request no longer leaves most of the screen blank.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyLoadingSkeleton() {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .width(84.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(78.dp, 86.dp, 72.dp, 92.dp, 80.dp, 96.dp, 84.dp, 90.dp).forEach { w ->
                    Box(
                        modifier = Modifier
                            .width(w)
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    )
                }
            }
        }
    }
}

private fun inferSmartSlotPair(campus: GdouCampus, now: LocalTime): Pair<Int, Int> {
    val slots = GdouTimeRules.slotsForCampus(campus, 10)
    val pairs = listOf(1 to 2, 3 to 4, 5 to 6, 7 to 8, 9 to 10)
    for ((s1, s2) in pairs) {
        val endSlot = slots.firstOrNull { it.number == s2 } ?: continue
        val et = GdouTimeRules.parseLocalTime(endSlot.endTime)
        if (!now.isAfter(et)) return s1 to s2
    }
    return 1 to 2
}

private val SPECIALIZED_ROOM_NAME_RE =
    Regex("实验室|实训|机房|语音|画室|琴房|多功能厅|咖啡|活动中心")
private val SPECIALIZED_ROOM_TYPE_RE =
    Regex("语音室|计算机房|多功能计算机房|设计教室|画室|绘图教室|艺术类|声乐|键盘|琴房|舞蹈|实验剧场")
private val SPECIALIZED_BUILDING_RE =
    Regex("工程训练中心|轮机实验楼|水产科技楼|第二实验综合楼|智能制造")
private val DIGIT_CHUNK_RE = Regex("\\d+")

/**
 * GDOU Zhengfang tags standard non-multimedia classrooms under cdlbmc="实验室" even in main teaching buildings
 * (such as 广学楼105, 钟海楼01003, 海滨教学楼103, 海滨实验楼308, 阳江博学楼A101).
 * We distinguish true general self-study classrooms from specialized labs/computer rooms/art studios.
 */
internal fun isPrimeSelfStudyClassroom(room: EmptyClassroomItem): Boolean {
    if (SPECIALIZED_ROOM_NAME_RE.containsMatchIn(room.roomName)) return false
    if (SPECIALIZED_ROOM_TYPE_RE.containsMatchIn(room.roomType)) return false
    if (SPECIALIZED_BUILDING_RE.containsMatchIn(room.building)) return false
    return true
}

internal fun naturalRoomSortKey(roomName: String): String {
    return DIGIT_CHUNK_RE.replace(roomName.trim()) { m ->
        m.value.padStart(6, '0')
    }
}

private fun presetBuildingsForCampus(campus: GdouCampus): List<Pair<String, String>> {
    return when (campus) {
        GdouCampus.HUGUANG -> listOf(
            "" to "全部楼栋",
            "广学" to "广学楼",
            "明德" to "明德楼",
            "钟海" to "钟海楼",
            "博文" to "博文楼",
            "兴教" to "兴教楼",
            "兴农" to "兴农楼",
            "兴海" to "兴海楼",
            "望海" to "望海楼",
            "图海" to "图海楼",
            "艺海" to "艺海楼",
            "海科" to "海科楼"
        )
        GdouCampus.HAIBIN -> listOf(
            "" to "全部楼栋",
            "教学" to "教学楼",
            "实验" to "实验楼",
            "电教" to "电教楼",
            "济海" to "济海楼"
        )
        GdouCampus.YANGJIANG -> listOf(
            "" to "全部楼栋",
            "慎思" to "慎思楼",
            "厚为" to "厚为楼",
            "博学" to "博学楼",
            "明辨" to "明辨楼",
            "海纳" to "海纳楼",
            "海科" to "海科楼一",
            "海行" to "海行楼",
            "济航" to "济航楼"
        )
    }
}

private fun buildingPriorityIndex(campus: GdouCampus, buildingName: String): Int {
    val priorities = when (campus) {
        GdouCampus.HUGUANG -> listOf("广学楼", "明德楼", "钟海楼", "博文楼", "兴教楼", "兴农楼", "兴海楼", "望海楼", "图海楼", "艺海楼", "海科楼")
        GdouCampus.HAIBIN -> listOf("教学楼", "实验楼", "电教楼", "济海楼")
        GdouCampus.YANGJIANG -> listOf("慎思楼", "厚为楼", "博学楼", "明辨楼", "海纳楼", "海科楼一", "海行楼", "济航楼")
    }
    val idx = priorities.indexOfFirst { buildingName.contains(it.removeSuffix("楼")) }
    return if (idx >= 0) idx else 99
}

private fun parseFavoriteBuildingSet(favorites: List<String>, campus: GdouCampus): Set<String> {
    val prefix = "${campus.id}|"
    return favorites.mapNotNull { entry ->
        if (entry.startsWith(prefix)) entry.removePrefix(prefix).trim().takeIf { it.isNotEmpty() } else null
    }.toSet()
}

private fun parseFavoriteClassrooms(favorites: List<String>, campus: GdouCampus): List<EmptyClassroomItem> {
    val prefix = "${campus.id}|"
    return favorites.mapNotNull { entry ->
        if (!entry.startsWith(prefix)) return@mapNotNull null
        val parts = entry.removePrefix(prefix).split("|")
        val b = parts.getOrNull(0).orEmpty().trim()
        val r = parts.getOrNull(1).orEmpty().trim()
        if (r.isEmpty()) return@mapNotNull null
        EmptyClassroomItem(
            roomName = r,
            building = b,
            seats = parts.getOrNull(2).orEmpty().trim(),
            roomType = parts.getOrNull(3).orEmpty().trim(),
            campus = campus.label
        )
    }
}

private fun isRoomFavorited(favorites: List<String>, campus: GdouCampus, building: String, roomName: String): Boolean {
    val prefix = "${campus.id}|${building.trim()}|${roomName.trim()}|"
    val legacy = "${campus.id}|${building.trim()}|${roomName.trim()}"
    return favorites.any { it.startsWith(prefix) || it == legacy }
}

private fun floorBucket(floor: Int?): Int? {
    if (floor == null || floor <= 0) return null
    return if (floor >= 5) 5 else floor
}

private fun floorLabel(bucket: Int): String = if (bucket >= 5) "5楼+" else "${bucket}楼"

/**
 * Full-height, intent-driven native empty-classroom self-study finder living cleanly inside the Sync portal tab,
 * supporting continuous block intersection ("上午连空/下午连空"), local schedule-context proximity sorting,
 * floor filtering, favorite buildings/rooms, and full-day 5-block classroom timeline inspection.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EmptyClassroomPane(
    settings: AppSettings,
    courses: List<CourseItem> = emptyList(),
    isLoggedIntoJw: Boolean,
    isQuerying: Boolean,
    results: List<EmptyClassroomItem>?,
    summary: String,
    inspectedSchedule: ClassroomDaySchedule? = null,
    isInspectingRoom: Boolean = false,
    onGoToWebLogin: () -> Unit,
    onExecuteQuery: (
        campusKeyword: String,
        weekNumber: Int,
        dayOfWeek: Int,
        startSection: Int,
        endSection: Int,
        buildingKeyword: String
    ) -> Unit,
    onInspectRoomDay: (
        campus: GdouCampus,
        weekNumber: Int,
        dayOfWeek: Int,
        buildingName: String,
        roomName: String,
        seats: String,
        roomType: String
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onDismissInspectedRoom: () -> Unit = {},
    onToggleFavoriteBuilding: (GdouCampus, String) -> Unit = { _, _ -> },
    onToggleFavoriteClassroom: (GdouCampus, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onOpenOriginalWeb: () -> Unit,
    onShowMessage: (String) -> Unit,
    /**
     * Optional persistent error text for the most recent empty-classroom query (null = no error).
     * Failures in SyncPortalScreen currently reach the pane only through the one-shot onShowMessage;
     * wiring that failure branch into this parameter gives the pane the exact reason (remember to
     * clear it when a new query starts and on success, without touching the queryToken gate).
     * When omitted, the pane still renders a persistent "no result / retry" state after a failed
     * first query, just without the raw cause.
     */
    queryError: String? = null
) {
    val actualWeek = remember(settings.semesterStartDate, settings.totalWeeks) {
        GdouTimeRules.calculateCurrentWeek(settings.semesterStartDate, settings.totalWeeks)
    }
    val initialSlot = remember(settings.campus) {
        inferSmartSlotPair(settings.campus, LocalTime.now())
    }
    val todayDow = remember { LocalDate.now().dayOfWeek.value }
    val focusManager = LocalFocusManager.current

    var queryCampus by remember { mutableStateOf(settings.campus) }
    var queryWeek by remember(actualWeek) { mutableIntStateOf(actualWeek) }
    var queryDay by remember { mutableIntStateOf(todayDow) }
    var queryStartSec by remember { mutableIntStateOf(initialSlot.first) }
    var queryEndSec by remember { mutableIntStateOf(initialSlot.second) }
    var queryBuilding by remember { mutableStateOf("") }
    var onlySelfStudy by remember { mutableStateOf(true) }
    var sizeFilter by remember { mutableStateOf(RoomSizeFilter.ALL) }
    var floorFilter by remember { mutableStateOf<Int?>(null) }
    var roomFilterQuery by remember { mutableStateOf("") }
    var expandedExtraBuildings by remember(results) { mutableStateOf(setOf<String>()) }
    var collapsedPinnedBuildings by remember(results) { mutableStateOf(setOf<String>()) }
    var showAllBuildings by remember(results, queryCampus) { mutableStateOf(false) }
    var hasAutoQueriedOnEntry by remember { mutableStateOf(false) }
    // 全部筛选组（校区/周次/星期/节次/楼栋/类别/座数/楼层）收进独立的底部 Sheet；
    // 主页面始终只保留“摘要行 + 查看/刷新/原网页”与结果列表，展开筛选不再把计数和首栋楼挤出首屏。
    // 打开/关闭 Sheet 只影响呈现层，筛选值与查询语义全部仍由本文件的同一份状态驱动。
    // Sheet 开关用 rememberSaveable：旋屏/配置变更后保持打开（交给下面的 sheetState 一并恢复），
    // 而不是无声关闭；筛选值本身仍沿用既有 remember 行为。
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    val filterSheetScope = rememberCoroutineScope()
    val filterSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 退场动画进行中：忽略重复点击 / 重复 dismiss，避免并发 hide 或提前拆掉 Sheet。
    var isClosingFilterSheet by remember { mutableStateOf(false) }

    /**
     * 统一的 Sheet 关闭入口：先走 `sheetState.hide()` 的退场动画，再置 `showFilterSheet = false`
     * 移除 ModalBottomSheet；不猜动画时长，用 try/finally 保证 hide() 正常完成、被取消或异常时都能收尾。
     * 关闭过程中按钮 disabled 且重复调用直接返回；筛选值与查询状态一概不动。
     */
    fun closeFilterSheet() {
        if (!showFilterSheet || isClosingFilterSheet) return
        isClosingFilterSheet = true
        filterSheetScope.launch {
            try {
                filterSheetState.hide()
            } finally {
                showFilterSheet = false
                isClosingFilterSheet = false
            }
        }
    }

    val slotPresets = remember {
        listOf(
            EmptySlotPreset(1, 2, "1-2节"),
            EmptySlotPreset(3, 4, "3-4节"),
            EmptySlotPreset(5, 6, "5-6节"),
            EmptySlotPreset(7, 8, "7-8节"),
            EmptySlotPreset(9, 10, "9-10节"),
            EmptySlotPreset(1, 4, "上午连空(1-4)"),
            EmptySlotPreset(5, 8, "下午连空(5-8)")
        )
    }

    val favBuildings = remember(settings.favoriteBuildings, queryCampus) {
        parseFavoriteBuildingSet(settings.favoriteBuildings, queryCampus)
    }
    val favRooms = remember(settings.favoriteClassrooms, queryCampus) {
        parseFavoriteClassrooms(settings.favoriteClassrooms, queryCampus)
    }

    val pinnedKeys = remember(settings.pinnedConflictKeys) { settings.pinnedConflictKeys.toSet() }
    val courseContext = remember(
        courses,
        settings.semesterStartDate,
        settings.totalWeeks,
        queryCampus,
        queryWeek,
        queryDay,
        queryStartSec,
        pinnedKeys
    ) {
        GdouTimeRules.inferCourseLocationContext(
            courses = courses,
            startDateStr = settings.semesterStartDate,
            totalWeeks = settings.totalWeeks,
            targetCampus = queryCampus,
            targetWeek = queryWeek,
            targetDay = queryDay,
            queryStartSection = queryStartSec,
            now = LocalDateTime.now(),
            pinnedKeys = pinnedKeys
        )
    }

    fun triggerFullCampusQuery(
        targetCampus: GdouCampus = queryCampus,
        weekNum: Int = queryWeek,
        dayNum: Int = queryDay,
        s1: Int = queryStartSec,
        s2: Int = queryEndSec
    ) {
        if (!isLoggedIntoJw) {
            onShowMessage("请先在「教务中心」完成一次登录，即可免校园网实时查询全校空教室")
            onGoToWebLogin()
        } else {
            onExecuteQuery(
                targetCampus.label.removeSuffix("校区"),
                weekNum,
                dayNum,
                s1,
                s2,
                ""
            )
        }
    }

    // Automatically run initial query on entry when already logged in
    LaunchedEffect(isLoggedIntoJw) {
        if (isLoggedIntoJw && results == null && !isQuerying && !hasAutoQueriedOnceOrSet(hasAutoQueriedOnEntry)) {
            hasAutoQueriedOnEntry = true
            triggerFullCampusQuery()
        }
    }
    // 会话失效（查询返回 AuthExpired）时立即收起筛选 Sheet，避免与登录弹层叠加；
    // 这是纯呈现层联动，不改变父级 sessionState / queryToken 的既有流转。
    LaunchedEffect(isLoggedIntoJw) {
        if (!isLoggedIntoJw) {
            showFilterSheet = false
            isClosingFilterSheet = false
        }
    }

    val buildingChoices = remember(queryCampus, favBuildings, courseContext) {
        val raw = presetBuildingsForCampus(queryCampus)
        val allChip = raw.first()
        val rest = raw.drop(1).sortedWith(
            compareByDescending<Pair<String, String>> { (_, label) -> label in favBuildings }
                .thenByDescending { (_, label) -> courseContext?.building == label }
        )
        listOf(allChip) + rest
    }

    val primeStudyCount = remember(results) {
        results?.count { isPrimeSelfStudyClassroom(it) } ?: 0
    }
    val totalVenueCount = results?.size ?: 0

    val categoryFilteredRooms = remember(results, onlySelfStudy) {
        val raw = results ?: return@remember null
        if (!onlySelfStudy) raw else raw.filter { isPrimeSelfStudyClassroom(it) }
    }

    val sizeFilteredRooms = remember(categoryFilteredRooms, sizeFilter) {
        val base = categoryFilteredRooms ?: return@remember null
        when (sizeFilter) {
            RoomSizeFilter.ALL -> base
            RoomSizeFilter.SMALL -> base.filter { r ->
                val seats = r.seats.toIntOrNull()
                seats != null && seats in 1..60
            }
            RoomSizeFilter.LARGE -> base.filter { r ->
                val seats = r.seats.toIntOrNull()
                seats != null && seats >= 100
            }
        }
    }

    val buildingCounts = remember(sizeFilteredRooms, buildingChoices) {
        val list = sizeFilteredRooms ?: return@remember emptyMap<String, Int>()
        buildingChoices.associate { (kw, _) ->
            val cnt = if (kw.isEmpty()) list.size else list.count {
                it.building.contains(kw, ignoreCase = true) || it.roomName.contains(kw, ignoreCase = true)
            }
            kw to cnt
        }
    }

    val buildingOnlyRooms = remember(sizeFilteredRooms, queryBuilding) {
        val base = sizeFilteredRooms ?: return@remember null
        val bKw = queryBuilding.trim()
        if (bKw.isEmpty()) base else base.filter {
            it.building.contains(bKw, ignoreCase = true) || it.roomName.contains(bKw, ignoreCase = true)
        }
    }

    val availableFloorBuckets = remember(buildingOnlyRooms, queryBuilding) {
        if (queryBuilding.isBlank() || buildingOnlyRooms.isNullOrEmpty()) {
            emptyList()
        } else {
            buildingOnlyRooms.mapNotNull { r ->
                floorBucket(GdouTimeRules.extractRoomFloor(r.roomName, r.building))
            }.distinct().sorted()
        }
    }

    val filteredRooms = remember(buildingOnlyRooms, floorFilter, roomFilterQuery) {
        val base = buildingOnlyRooms ?: return@remember null
        val byFloor = if (floorFilter == null) base else base.filter { r ->
            floorBucket(GdouTimeRules.extractRoomFloor(r.roomName, r.building)) == floorFilter
        }
        val q = roomFilterQuery.trim()
        if (q.isEmpty()) byFloor else byFloor.filter {
            it.roomName.contains(q, ignoreCase = true) ||
                it.building.contains(q, ignoreCase = true) ||
                it.roomType.contains(q, ignoreCase = true)
        }
    }

    val groupedRooms = remember(filteredRooms, queryCampus, favBuildings, courseContext) {
        val contextBuilding = courseContext?.building
        filteredRooms
            ?.groupBy { it.building.ifBlank { "综合教学区" } }
            ?.entries
            ?.sortedWith(
                compareByDescending<Map.Entry<String, List<EmptyClassroomItem>>> { it.key in favBuildings }
                    .thenByDescending { contextBuilding != null && it.key == contextBuilding }
                    .thenBy { buildingPriorityIndex(queryCampus, it.key) }
                    .thenByDescending { it.value.size }
            )
            ?.map { (bName, list) ->
                bName to list.sortedWith(
                    compareByDescending<EmptyClassroomItem> {
                        isRoomFavorited(settings.favoriteClassrooms, queryCampus, bName, it.roomName)
                    }.thenBy { naturalRoomSortKey(it.roomName) }
                )
            }
            .orEmpty()
    }

    // Same-floor siblings when a searched room is currently occupied
    val occupiedSearchSiblings = remember(roomFilterQuery, filteredRooms, sizeFilteredRooms, queryBuilding) {
        val q = roomFilterQuery.trim()
        if (q.isEmpty() || !filteredRooms.isNullOrEmpty()) return@remember null
        val inferredFloor = GdouTimeRules.extractRoomFloor(q, queryBuilding)
        val pool = buildingOnlyRooms ?: sizeFilteredRooms ?: return@remember null
        val sameFloor = if (inferredFloor != null) {
            pool.filter { GdouTimeRules.extractRoomFloor(it.roomName, it.building) == inferredFloor }
        } else {
            emptyList()
        }
        inferredFloor to sameFloor.sortedBy { naturalRoomSortKey(it.roomName) }.take(6)
    }

    // Current query time span badge label
    val currentSlotClockLabel = remember(queryCampus, queryStartSec, queryEndSec, queryBuilding) {
        val sampleLoc = if (queryBuilding.isNotBlank()) "${queryBuilding}楼" else ""
        val resolved = GdouTimeRules.resolveCourseTime(
            CourseItem(
                name = "",
                location = sampleLoc,
                dayOfWeek = queryDay,
                startSection = queryStartSec,
                endSection = queryEndSec,
                weeks = listOf(queryWeek)
            ),
            queryCampus
        )
        "${resolved.startTime}-${resolved.endTime}"
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!isLoggedIntoJw) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClick = onGoToWebLogin)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "尚未登录广海教务会话",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "点此切回「教务登录与同步」完成一次登录后，即可跨校区实时查询湖光、海滨、阳江全楼栋空教室。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.86f)
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "去登录",
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        // Query control deck. Header, slot presets and building presets all wrap with FlowRow so no
        // chip label is ever cut in half on a 1080px phone or at enlarged system font scales.
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 日期/校区胶囊不再出现在顶部：全部筛选收进底部 Sheet，主页面只保留
                    // “空教室查询 + 此刻”标题行与下面这条摘要行（摘要行同时是 Sheet 的唯一入口）。
                    val summaryBuildingLabel = buildingChoices.firstOrNull { it.first == queryBuilding }?.second ?: queryBuilding
                    val summarySlotLabel = slotPresets.firstOrNull {
                        it.startSection == queryStartSec && it.endSection == queryEndSec
                    }?.label ?: "${queryStartSec}-${queryEndSec}节"
                    val filterSummary = emptyRoomFilterSummary(
                        campusLabel = queryCampus.label.removeSuffix("校区"),
                        weekNumber = queryWeek,
                        dayLabel = GdouTimeRules.dayOfWeekLabel(queryDay),
                        slotLabel = summarySlotLabel,
                        buildingLabel = summaryBuildingLabel,
                        floorLabel = floorFilter?.let { floorLabel(it) },
                        onlySelfStudy = onlySelfStudy,
                        sizeLabel = sizeFilter.label
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.heightIn(min = EmptyChipTouchHeight)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MeetingRoom,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "空教室查询",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        EmptyHeaderPill(
                            text = "此刻",
                            leadingIcon = Icons.Rounded.AccessTime,
                            onClick = {
                                val nowSlot = inferSmartSlotPair(queryCampus, LocalTime.now())
                                val nowDay = LocalDate.now().dayOfWeek.value
                                queryWeek = actualWeek
                                queryDay = nowDay
                                queryStartSec = nowSlot.first
                                queryEndSec = nowSlot.second
                                onShowMessage("已对齐第${actualWeek}周 · ${GdouTimeRules.dayOfWeekLabel(nowDay)} ${nowSlot.first}-${nowSlot.second}节")
                                if (showFilterSheet) closeFilterSheet()
                                if (isLoggedIntoJw) {
                                    triggerFullCampusQuery(queryCampus, actualWeek, nowDay, nowSlot.first, nowSlot.second)
                                }
                            }
                        )
                    }

                    // 摘要行常驻（加载 / 失败 / 有结果）：收起状态即全部筛选的可读概览，
                    // 点按只打开底部 Sheet，不改变任何筛选值或查询语义。
                    EmptyFilterSummaryRow(
                        summary = filterSummary,
                        onClick = {
                            // 先收起键盘再弹 Sheet，避免搜索框焦点让 IME 留在 Sheet 下方挤压面板。
                            focusManager.clearFocus()
                            showFilterSheet = true
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                triggerFullCampusQuery()
                            },
                            enabled = !isQuerying,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            if (isQuerying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "查询中…",
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                Text(
                                    text = if (results == null) "立即查询空闲教室" else "刷新当前时段空教室",
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenOriginalWeb,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("原网页", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }

        // Favourite classrooms quick pick (shows whenever the current campus has bookmarked rooms).
        if (favRooms.isNotEmpty() && isLoggedIntoJw) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "常去教室",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "点按查看今日空课表",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.Top
                        ) {
                            favRooms.forEach { fav ->
                                val favBadge = listOf(
                                    fav.building.removeSuffix("楼").takeIf { it.isNotBlank() },
                                    seatBadgeText(fav.seats)
                                ).filterNotNull().joinToString(" · ").ifBlank { null }
                                EmptyChip(
                                    label = fav.roomName,
                                    badge = favBadge,
                                    selected = null,
                                    tone = EmptyChipTone.ACTION,
                                    onClick = {
                                        onInspectRoomDay(
                                            queryCampus,
                                            queryWeek,
                                            queryDay,
                                            fav.building,
                                            fav.roomName,
                                            fav.seats,
                                            fav.roomType
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Persistent pre-result states. The pane auto-queries once on entry for a logged-in user, so:
        //   isQuerying (or the auto-query has not fired yet) -> loading card + skeleton
        //   auto-query already fired, no results, not querying   -> persistent inline error card + retry
        // `hasAutoQueriedOnEntry` is local UI state only; it never touches the parent's queryToken gate.
        if (results == null && isLoggedIntoJw) {
            item {
                if (isQuerying || !hasAutoQueriedOnEntry) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "正在查询「${queryCampus.label}」空教室…",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "正在从教务处拉取 第${queryWeek}周 ${GdouTimeRules.dayOfWeekLabel(queryDay)} ${queryStartSec}-${queryEndSec}节（$currentSlotClockLabel）的空闲教室，通常只需几秒。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                        EmptyLoadingSkeleton()
                        EmptyLoadingSkeleton()
                    }
                } else {
                    val failureReason = queryError?.trim().orEmpty()
                    EmptyStateCard(
                        icon = Icons.Rounded.ErrorOutline,
                        title = "没查到空教室",
                        message = if (failureReason.isNotEmpty()) {
                            "本次查询没有成功：$failureReason\n可点下方重试；若仍失败，请到「教务同步」确认登录状态。"
                        } else {
                            "首次查询没有返回结果，可能是网络波动、教务会话过期或接口暂时繁忙。\n可点下方重试；若仍失败，请到「教务同步」确认登录状态。"
                        }
                    ) {
                        Button(
                            onClick = { triggerFullCampusQuery() },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("重试查询", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onGoToWebLogin,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("重新登录教务", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (filteredRooms != null) {
            val refreshError = queryError?.trim().orEmpty()
            // Refreshing indicator: old results stay on screen while the new query is in flight; a
            // slim indeterminate bar + wording makes clear the visible list is the previous snapshot.
            if (isQuerying) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "正在刷新当前时段，下方暂为上一次查询结果",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }
            // Persistent refresh-failure banner: only possible when the caller wires `queryError`.
            // Old results stay visible; retry reuses the same onExecuteQuery path (queryToken intact).
            if (!isQuerying && refreshError.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "刷新失败，下方为上一次查询结果",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = refreshError,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(onClick = { triggerFullCampusQuery() }) {
                                Text(
                                    text = "重试",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            // Course-Flow Nearby Strip (zero location permission, purely from the user's own timetable).
            if (courseContext != null) {
                val contextBuildingKey = courseContext.building.removeSuffix("楼")
                val sameBuildingCount = sizeFilteredRooms?.count {
                    it.building.contains(contextBuildingKey, ignoreCase = true) ||
                        it.roomName.contains(contextBuildingKey, ignoreCase = true)
                } ?: 0
                if (sameBuildingCount > 0) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Icon(
                                        imageVector = Icons.Rounded.NearMe,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = courseContext.hintText,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "本时段该楼 $sameBuildingCount 间空闲 · 点下方直达",
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f)
                                        )
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            queryBuilding = contextBuildingKey
                                            floorFilter = null
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 40.dp)
                                    ) {
                                        Text(
                                            text = "看${courseContext.building}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    val cFloor = floorBucket(courseContext.floor)
                                    if (cFloor != null) {
                                        OutlinedButton(
                                            onClick = {
                                                queryBuilding = contextBuildingKey
                                                floorFilter = cFloor
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                            modifier = Modifier.heightIn(min = 40.dp)
                                        ) {
                                            Text(
                                                text = floorLabel(cFloor),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // The collapsed summary row above already spells out campus / week / slot / building /
                    // category / size, so the result header only adds what is NOT in that summary:
                    // the live search needle (also visible in the search field) and the resulting 栋数.
                    val resultMeta = buildList {
                        if (roomFilterQuery.isNotBlank()) add("搜索「${roomFilterQuery.trim()}」")
                        add("${groupedRooms.size} 栋楼")
                    }.joinToString(" · ")

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "${filteredRooms.size} 间空教室",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = resultMeta,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccessTime,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = currentSlotClockLabel,
                                    style = EmptyTabularStyle,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (totalVenueCount > 0) {
                        // 类别 / 座数 / 楼层的筛选控件已全部移入底部筛选 Sheet；搜索框常驻结果头部，
                        // 继续按房号/楼栋/类型即时过滤当前结果，不触发新的教务查询。
                        OutlinedTextField(
                            value = roomFilterQuery,
                            onValueChange = { roomFilterQuery = it },
                            placeholder = {
                                Text(
                                    text = "按房号/楼栋/类型筛选，如 505",
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = if (roomFilterQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { roomFilterQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "清空搜索",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                cursorColor = MaterialTheme.colorScheme.primary,
                                focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (filteredRooms.isEmpty()) {
                item {
                    val queryText = roomFilterQuery.trim()
                    val hasRoomSearch = queryText.isNotEmpty()
                    val venueIsEmpty = totalVenueCount == 0
                    val title = when {
                        hasRoomSearch && venueIsEmpty -> "「$queryText」当前时段暂无空闲"
                        hasRoomSearch -> "当前筛选下没有「$queryText」这间空教室"
                        venueIsEmpty -> "该时段未查询到空闲教室"
                        else -> "当前筛选条件下暂无空教室"
                    }
                    val message = when {
                        venueIsEmpty && hasRoomSearch -> "该时段全校都没有空闲教室，可能正处于上课高峰。可换一个节次、星期或校区再刷新。"
                        venueIsEmpty -> "可能正处于上课高峰，这个时段整片校区都没有空教室。可以切换到相邻节次，或换一天再刷新。"
                        hasRoomSearch -> "可能这间教室此刻刚好有课。可反查它今天 1-10 节的空闲时间轴，或清除搜索查看其他空教室。"
                        else -> "没有同时满足当前类别、座数、楼栋、楼层与搜索条件的空教室，可以点下方按钮放宽，或点上方「修改筛选」调整。"
                    }
                    EmptyStateCard(
                        icon = Icons.Rounded.Search,
                        title = title,
                        message = message
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (hasRoomSearch && isLoggedIntoJw) {
                                Button(
                                    onClick = {
                                        onInspectRoomDay(
                                            queryCampus,
                                            queryWeek,
                                            queryDay,
                                            queryBuilding.takeIf { it.isNotBlank() }?.let { kw ->
                                                buildingChoices.firstOrNull { it.first == kw }?.second ?: kw
                                            }.orEmpty(),
                                            queryText,
                                            "",
                                            ""
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("查「$queryText」今日全天哪几节空", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!venueIsEmpty && onlySelfStudy) {
                                FilledTonalButton(
                                    onClick = { onlySelfStudy = false },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("切到「自习+专业室」($totalVenueCount 间)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!venueIsEmpty && sizeFilter != RoomSizeFilter.ALL) {
                                OutlinedButton(
                                    onClick = { sizeFilter = RoomSizeFilter.ALL },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("不限座", fontSize = 12.sp)
                                }
                            }
                            if (!venueIsEmpty && floorFilter != null) {
                                OutlinedButton(
                                    onClick = { floorFilter = null },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("全部楼层", fontSize = 12.sp)
                                }
                            }
                            if (!venueIsEmpty && queryBuilding.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        queryBuilding = ""
                                        floorFilter = null
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("全部楼栋", fontSize = 12.sp)
                                }
                            }
                            if (hasRoomSearch) {
                                OutlinedButton(
                                    onClick = { roomFilterQuery = "" },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("清除搜索", fontSize = 12.sp)
                                }
                            }
                        }
                        val siblingFloor = occupiedSearchSiblings?.first
                        val siblings = occupiedSearchSiblings?.second.orEmpty()
                        if (siblingFloor != null && siblings.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                            Text(
                                text = "同 ${floorLabel(siblingFloor)} 空房平替推荐",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.Top
                            ) {
                                siblings.forEach { sib ->
                                    EmptyChip(
                                        label = sib.roomName,
                                        badge = seatBadgeText(sib.seats),
                                        selected = null,
                                        tone = EmptyChipTone.ACTION,
                                        onClick = {
                                            onInspectRoomDay(
                                                queryCampus,
                                                queryWeek,
                                                queryDay,
                                                sib.building,
                                                sib.roomName,
                                                sib.seats,
                                                sib.roomType
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val useSmartCollapse = queryBuilding.isBlank() &&
                    roomFilterQuery.isBlank() &&
                    !showAllBuildings &&
                    groupedRooms.size > 6

                groupedRooms.forEachIndexed { idx, (buildingName, rooms) ->
                    val isFavBuilding = buildingName in favBuildings
                    val isCourseBuilding = courseContext?.building == buildingName
                    val defaultExpanded = !useSmartCollapse || isFavBuilding || isCourseBuilding || idx < 4
                    val isExpanded = if (defaultExpanded) {
                        buildingName !in collapsedPinnedBuildings
                    } else {
                        buildingName in expandedExtraBuildings
                    }
                    val targetFloor = if (isCourseBuilding) floorBucket(courseContext?.floor) else null

                    item(key = "building_$buildingName") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = if (isExpanded) "收起教室列表" else "展开教室列表"
                                        ) {
                                            if (defaultExpanded) {
                                                collapsedPinnedBuildings = if (buildingName in collapsedPinnedBuildings) {
                                                    collapsedPinnedBuildings - buildingName
                                                } else {
                                                    collapsedPinnedBuildings + buildingName
                                                }
                                            } else {
                                                expandedExtraBuildings = if (buildingName in expandedExtraBuildings) {
                                                    expandedExtraBuildings - buildingName
                                                } else {
                                                    expandedExtraBuildings + buildingName
                                                }
                                            }
                                        },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .clickable(role = Role.Button) {
                                                    onToggleFavoriteBuilding(queryCampus, buildingName)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isFavBuilding) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = if (isFavBuilding) "取消置顶常去楼栋" else "置顶常去楼栋",
                                                tint = if (isFavBuilding) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text(
                                            text = buildingName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isCourseBuilding) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = "课表同楼",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "${rooms.size} 间",
                                                style = EmptyTabularStyle,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (isExpanded) "收起教室列表" else "展开教室列表",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (isExpanded) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.Top,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        rooms.forEach { room ->
                                            val shortRoomName = room.roomName
                                                .removePrefix(buildingName)
                                                .removePrefix(buildingName.removeSuffix("楼"))
                                                .trimStart('-', '—', ' ')
                                                .ifBlank { room.roomName }
                                            val isFavRoom = isRoomFavorited(settings.favoriteClassrooms, queryCampus, buildingName, room.roomName)
                                            val isSameFloorAsClass = targetFloor != null &&
                                                floorBucket(GdouTimeRules.extractRoomFloor(room.roomName, buildingName)) == targetFloor
                                            EmptyRoomCell(
                                                roomName = shortRoomName,
                                                seatsBadge = seatBadgeText(room.seats),
                                                isFavorite = isFavRoom,
                                                isSameFloor = isSameFloorAsClass,
                                                onClick = {
                                                    onInspectRoomDay(
                                                        queryCampus,
                                                        queryWeek,
                                                        queryDay,
                                                        buildingName,
                                                        room.roomName,
                                                        room.seats,
                                                        room.roomType
                                                    )
                                                }
                                            )
                                        }
                                    }
                                    Text(
                                        text = "点教室查看今日 1-10 节时间轴或收藏 · 星标=常去 · 箭头=课表同楼层",
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (useSmartCollapse) {
                    item {
                        OutlinedButton(
                            onClick = { showAllBuildings = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("一键展开全部 ${groupedRooms.size} 栋楼教室列表", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    // ===== 筛选底部 Sheet（方案 A）=============================================================
    // 全部筛选组（校区/周次/星期/节次/楼栋/类别/座数/楼层）与主页面共用本函数顶部同一份状态，
    // 不存在第二份筛选状态源。语义与原内联展开完全一致：
    // - 切换校区 / 周次 / 星期 / 节次：立即触发原有 triggerFullCampusQuery()（仅登录态）；
    // - 楼栋 / 类别 / 座数 / 楼层：只做本地即时过滤，不额外请求教务；
    // - 底部粘性 CTA 只负责收起 Sheet，回到始终可见的结果计数与首组楼栋（不重置筛选）。
    if (showFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { closeFilterSheet() },
            sheetState = filterSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "筛选空教室",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "点选即时生效：切换校区 / 周次 / 星期 / 节次会立即重新查询；楼栋、类别、座数与楼层即时过滤当前结果。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp
                    )
                    Text(
                        text = emptyRoomFilterHint(isQuerying = isQuerying, hasResults = results != null),
                        fontSize = 11.sp,
                        lineHeight = 15.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )

                    // ---- 校区 / 周次 / 星期 ----
                    EmptyFilterSectionLabel(text = "校区与日期")
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().selectableGroup()
                    ) {
                        GdouCampus.entries.forEach { cp ->
                            val sel = queryCampus == cp
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                shape = EmptyChipShape,
                                border = BorderStroke(
                                    if (sel) 1.dp else 0.7.dp,
                                    if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = EmptyChipTouchHeight)
                                    .clip(EmptyChipShape)
                                    .selectable(selected = sel, role = Role.RadioButton) {
                                        val changed = queryCampus != cp
                                        queryCampus = cp
                                        queryBuilding = ""
                                        floorFilter = null
                                        if (changed && isLoggedIntoJw) {
                                            triggerFullCampusQuery(targetCampus = cp)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (sel) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = cp.label.removeSuffix("校区"),
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // 周次步进器独立成行：1.3x 字号下不再与三个校区胶囊挤同一行，避免硬裁。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "周次",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = EmptyChipShape,
                            border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.heightIn(min = EmptyChipTouchHeight)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .width(44.dp)
                                        .heightIn(min = EmptyChipTouchHeight)
                                        .clip(EmptyChipShape)
                                        .clickable(enabled = queryWeek > 1, role = Role.Button) {
                                            if (queryWeek > 1) {
                                                val nextW = queryWeek - 1
                                                queryWeek = nextW
                                                if (isLoggedIntoJw) {
                                                    triggerFullCampusQuery(weekNum = nextW)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "−",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (queryWeek > 1) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        }
                                    )
                                }
                                Text(
                                    text = "第${queryWeek}周",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                                Box(
                                    modifier = Modifier
                                        .width(44.dp)
                                        .heightIn(min = EmptyChipTouchHeight)
                                        .clip(EmptyChipShape)
                                        .clickable(enabled = queryWeek < settings.totalWeeks, role = Role.Button) {
                                            if (queryWeek < settings.totalWeeks) {
                                                val nextW = queryWeek + 1
                                                queryWeek = nextW
                                                if (isLoggedIntoJw) {
                                                    triggerFullCampusQuery(weekNum = nextW)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (queryWeek < settings.totalWeeks) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            text = "共 ${settings.totalWeeks} 周",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // 星期 Mon..Sun
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().selectableGroup()
                    ) {
                        for (d in 1..7) {
                            val sel = queryDay == d
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                shape = EmptyChipShape,
                                border = BorderStroke(
                                    if (sel) 1.dp else 0.7.dp,
                                    if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = EmptyChipTouchHeight)
                                    .clip(EmptyChipShape)
                                    .selectable(selected = sel, role = Role.RadioButton) {
                                        val changed = queryDay != d
                                        queryDay = d
                                        if (changed && isLoggedIntoJw) {
                                            triggerFullCampusQuery(dayNum = d)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (sel) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                    }
                                    Text(
                                        text = GdouTimeRules.dayOfWeekLabel(d).removePrefix("周"),
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // ---- 节次（含上午连空 1-4 / 下午连空 5-8）----
                    EmptyFilterSectionLabel(text = "上课时段")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        slotPresets.forEach { preset ->
                            val sel = queryStartSec == preset.startSection && queryEndSec == preset.endSection
                            EmptyChip(
                                label = preset.label,
                                selected = sel,
                                onClick = {
                                    val changed = queryStartSec != preset.startSection || queryEndSec != preset.endSection
                                    queryStartSec = preset.startSection
                                    queryEndSec = preset.endSection
                                    if (changed && isLoggedIntoJw) {
                                        triggerFullCampusQuery(s1 = preset.startSection, s2 = preset.endSection)
                                    }
                                }
                            )
                        }
                    }

                    // ---- 楼栋（数字=当前类别/座数下空房数）----
                    EmptyFilterSectionLabel(text = "楼栋")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        buildingChoices.forEach { (kw, label) ->
                            val sel = queryBuilding == kw
                            val count = buildingCounts[kw]
                            val isFav = label in favBuildings
                            val isCourseMatch = courseContext?.building == label
                            val hasZero = results != null && kw.isNotEmpty() && count == 0
                            val contextIcon = when {
                                isFav -> Icons.Rounded.Star
                                isCourseMatch -> Icons.Rounded.NearMe
                                else -> null
                            }
                            EmptyChip(
                                label = label,
                                badge = if (results != null) count?.toString() else null,
                                selected = sel,
                                leadingIcon = contextIcon,
                                leadingIconDescription = when {
                                    isFav -> "常去楼栋"
                                    isCourseMatch -> "课表同楼"
                                    else -> null
                                },
                                leadingIconTint = if (contextIcon != null) MaterialTheme.colorScheme.primary else null,
                                dimmed = hasZero && !sel,
                                onClick = {
                                    if (hasZero && onlySelfStudy) {
                                        onlySelfStudy = false
                                        onShowMessage("该楼栋在当前条件下暂无普通自习教室，已自动切到「自习+专业室」查看全部场地")
                                    }
                                    queryBuilding = kw
                                    floorFilter = null
                                }
                            )
                        }
                    }
                    val hasZeroBuildingUnderSelfStudy = results != null && onlySelfStudy && buildingChoices.any { (kw, _) ->
                        kw.isNotEmpty() && buildingCounts[kw] == 0
                    }
                    if (hasZeroBuildingUnderSelfStudy) {
                        Text(
                            text = "灰显的 0 间楼栋点击后会自动切到「自习+专业室」查看。",
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }

                    // ---- 类别 / 座数 / 楼层（沿用原条件：有结果时才出现）----
                    if (totalVenueCount > 0) {
                        EmptyFilterSectionLabel(text = "教室类别")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.Top
                        ) {
                            EmptyChip(
                                label = "仅自习教室",
                                badge = primeStudyCount.toString(),
                                selected = onlySelfStudy,
                                onClick = { onlySelfStudy = true }
                            )
                            EmptyChip(
                                label = "自习+专业室",
                                badge = totalVenueCount.toString(),
                                selected = !onlySelfStudy,
                                onClick = { onlySelfStudy = false }
                            )
                        }

                        EmptyFilterSectionLabel(text = "座数")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.Top
                        ) {
                            RoomSizeFilter.entries.forEach { sf ->
                                EmptyChip(
                                    label = sf.label,
                                    selected = sizeFilter == sf,
                                    onClick = { sizeFilter = sf }
                                )
                            }
                        }
                        val categoryNote = if (onlySelfStudy) {
                            "当前仅统计普通自习教室（不含专业室/实验室）。"
                        } else {
                            "当前含专业室等全部场地：共 $totalVenueCount 间，其中普通自习教室 $primeStudyCount 间。"
                        }
                        val seatNote = when (sizeFilter) {
                            RoomSizeFilter.ALL -> ""
                            RoomSizeFilter.SMALL -> "「小室 ≤60座」只含已标注座数且不超过 60 的教室；未标注或 61-99 座的教室请选「不限座」查看。"
                            RoomSizeFilter.LARGE -> "「大室 ≥100座」只含已标注座数且不少于 100 的教室；未标注或 61-99 座的教室请选「不限座」查看。"
                        }
                        Text(
                            text = categoryNote + seatNote,
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )

                        // Dynamic floor strip (appears only when a single building has >=2 floors).
                        if (availableFloorBuckets.size >= 2) {
                            EmptyFilterSectionLabel(text = "楼层")
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.Top
                            ) {
                                (listOf<Int?>(null) + availableFloorBuckets).forEach { fl ->
                                    EmptyChip(
                                        label = if (fl == null) "全部楼层" else floorLabel(fl),
                                        selected = floorFilter == fl,
                                        onClick = { floorFilter = fl }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                }

                // 粘性底部操作区：始终可见；只收起 Sheet，不再有“整屏都是筛选、看不到结果”的状态。
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = 2.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isQuerying) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = if (results == null) {
                                        "正在查询该时段的空教室…"
                                    } else {
                                        "正在刷新，当前计数暂为上一次结果"
                                    },
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = { closeFilterSheet() },
                            enabled = !isClosingFilterSheet,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = emptyRoomSheetCtaLabel(filteredRooms?.size),
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }

    if (inspectedSchedule != null) {
        ClassroomDayTimelineSheet(
            schedule = inspectedSchedule,
            isLoading = isInspectingRoom,
            isFavorite = isRoomFavorited(
                settings.favoriteClassrooms,
                inspectedSchedule.campus,
                inspectedSchedule.building,
                inspectedSchedule.roomName
            ),
            onToggleFavorite = {
                onToggleFavoriteClassroom(
                    inspectedSchedule.campus,
                    inspectedSchedule.building,
                    inspectedSchedule.roomName,
                    inspectedSchedule.seats,
                    inspectedSchedule.roomType
                )
            },
            onRetry = {
                onInspectRoomDay(
                    inspectedSchedule.campus,
                    inspectedSchedule.weekNumber,
                    inspectedSchedule.dayOfWeek,
                    inspectedSchedule.building,
                    inspectedSchedule.roomName,
                    inspectedSchedule.seats,
                    inspectedSchedule.roomType
                )
            },
            onDismiss = onDismissInspectedRoom
        )
    }
}

private fun hasAutoQueriedOnceOrSet(flag: Boolean): Boolean = flag

// ---- Compose previews (no Robolectric in this module) ----------------------------------------
// These previews are compile-checked with the production composable. They intentionally use the
// 411dp width of the 1080px test device, plus a 1.3x font-scale variant to exercise the wrapping
// paths. They are inert at runtime; `ui-tooling` (debugImplementation) is not declared in
// app/build.gradle.kts, so studio rendering needs Android Studio's bundled tooling.
private val PreviewEmptyClassrooms: List<EmptyClassroomItem> = listOf(
    EmptyClassroomItem(roomName = "101", building = "教学楼", roomType = "普通教室", seats = "111", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "103", building = "教学楼", roomType = "普通教室", seats = "40", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "104", building = "教学楼", roomType = "普通教室", seats = "40", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "203-1", building = "教学楼", roomType = "普通教室", seats = "40", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "A101", building = "实验楼", roomType = "普通教室", seats = "60", campus = "海滨校区"),
    EmptyClassroomItem(roomName = "A203", building = "实验楼", roomType = "普通教室", seats = "120", campus = "海滨校区")
)

@Preview(showBackground = true, widthDp = 411, heightDp = 892, fontScale = 1.0f, name = "查空教室 · 已加载 411dp")
@Composable
private fun EmptyClassroomPaneLoadedPreview() {
    HaiyuTheme(palette = AppThemePalette.HAIYU_MINT, darkModeOption = DarkModeOption.LIGHT) {
        EmptyClassroomPane(
            settings = AppSettings(
                campus = GdouCampus.HAIBIN,
                favoriteClassrooms = listOf("haibin|教学楼|101|111|普通教室")
            ),
            isLoggedIntoJw = true,
            isQuerying = false,
            results = PreviewEmptyClassrooms,
            summary = "",
            onGoToWebLogin = {},
            onExecuteQuery = { _, _, _, _, _, _ -> },
            onOpenOriginalWeb = {},
            onShowMessage = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 411, heightDp = 892, fontScale = 1.3f, name = "查空教室 · 放大字号 1.3x")
@Composable
private fun EmptyClassroomPaneLargeFontPreview() {
    HaiyuTheme(palette = AppThemePalette.HAIYU_MINT, darkModeOption = DarkModeOption.LIGHT) {
        EmptyClassroomPane(
            settings = AppSettings(campus = GdouCampus.HAIBIN),
            isLoggedIntoJw = true,
            isQuerying = false,
            results = PreviewEmptyClassrooms,
            summary = "",
            onGoToWebLogin = {},
            onExecuteQuery = { _, _, _, _, _, _ -> },
            onOpenOriginalWeb = {},
            onShowMessage = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 411, heightDp = 892, fontScale = 1.0f, name = "查空教室 · 首次加载")
@Composable
private fun EmptyClassroomPaneLoadingPreview() {
    HaiyuTheme(palette = AppThemePalette.HAIYU_MINT, darkModeOption = DarkModeOption.LIGHT) {
        EmptyClassroomPane(
            settings = AppSettings(campus = GdouCampus.HAIBIN),
            isLoggedIntoJw = true,
            isQuerying = true,
            results = null,
            summary = "",
            onGoToWebLogin = {},
            onExecuteQuery = { _, _, _, _, _, _ -> },
            onOpenOriginalWeb = {},
            onShowMessage = {}
        )
    }
}
