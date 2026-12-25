package io.github.rex25415.haiyu.schedule.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialColophon
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuTideMark

/**
 * 成绩隐私遮罩是否处于“应隐藏”状态。
 * 仅在用户开启设置、且本次进入成绩页尚未点「本次显示」时为 true。
 */
internal fun shouldHideGradesForPrivacy(
    privacyShieldEnabled: Boolean,
    gradesRevealed: Boolean
): Boolean = privacyShieldEnabled && !gradesRevealed

/** 成绩 Tab 标题：遮罩隐藏期间连成绩条数也不展示，避免从 Tab 上泄露门数。 */
internal fun gradesTabTitle(
    privacyShieldEnabled: Boolean,
    gradesRevealed: Boolean,
    gradeCount: Int
): String = if (shouldHideGradesForPrivacy(privacyShieldEnabled, gradesRevealed)) {
    "成绩"
} else {
    "成绩($gradeCount)"
}

/**
 * 成绩页被隐私遮罩完全挡住时展示的提示卡；只给出「本次显示」入口，不渲染任何成绩内容。
 *
 * v6 Coastal Editorial：暖纸封面卡（18dp + 1dp 发丝线 + 零阴影）取代旧 24dp 浮起卡；
 * 潮汐线 + 小锁章 + serif 标题形成安静的「合上的成绩册」层级。门禁、文案与读屏语义（heading +
 * Assertive liveRegion）完全保留。
 */
@Composable
internal fun GradesPrivacyShieldCard(
    onReveal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 黄金比例偏上居中落位（保留 verticalArrangement = Arrangement.Top 契约），
        // 避免下半屏大面积纯空暖纸；小屏 / 大字号下回落到 28dp 并支持纵向滚动。
        val topSpace = (maxHeight * 0.14f).coerceIn(28.dp, 96.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = HaiyuEditorial.PageHorizontal,
                    end = HaiyuEditorial.PageHorizontal,
                    top = topSpace,
                    bottom = 24.dp
                ),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                border = BorderStroke(
                    HaiyuEditorial.Hairline,
                    cs.outlineVariant.copy(alpha = 0.72f)
                ),
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 单一极细描边藏书票锁章，避免双图标竖向堆叠。
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(
                            HaiyuEditorial.Hairline,
                            cs.outlineVariant.copy(alpha = 0.78f)
                        ),
                        modifier = Modifier.size(50.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "成绩已隐藏",
                        style = MaterialTheme.typography.headlineSmall,
                        color = cs.onSurface,
                        textAlign = TextAlign.Center,
                        // 重新隐藏后遮罩卡取代成绩内容：作为标题 + 断言式播报，读屏无需移动焦点即可听到「成绩已隐藏」。
                        modifier = Modifier.semantics {
                            heading()
                            liveRegion = LiveRegionMode.Assertive
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    // 轻巧刊花分隔线置于标题与正文之间。
                    HaiyuTideMark(
                        modifier = Modifier
                            .width(44.dp)
                            .height(15.dp),
                        color = cs.primary,
                        alpha = 0.42f,
                        strokeWidth = 1.2.dp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "已开启成绩隐私遮罩：GPA、加权均分、学分统计、成绩明细、等级考/实践记录与学业分析报告均已隐藏。",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Button(
                        onClick = onReveal,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("本次显示", fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "离开成绩页、切到后台或重新打开后会再次自动隐藏。",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "本地离线保存 · 隐私保护已开启",
                style = HaiyuEditorial.Meta,
                color = cs.onSurfaceVariant.copy(alpha = 0.88f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        }
    }
}

/**
 * 临时显示期间固定在成绩列表顶部的提示条，提供一键「重新隐藏」。
 *
 * v6 Coastal Editorial：旧 tertiaryContainer 色带改为暖纸底 + 1dp 发丝线 + 左侧一段 2dp 主色细引线；
 * 「重新隐藏」仍是完整的 48dp 高触控按钮，文案「隐私遮罩已开启 · 成绩仅本次可见」与门禁 /
 * 自动隐藏逻辑、stateDescription 语义均不变。
 */
@Composable
internal fun GradesPrivacyRevealedBar(
    onHide: () -> Unit,
    modifier: Modifier = Modifier
) {
    val barShape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(barShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = HaiyuEditorial.Hairline,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                shape = barShape
            )
            .semantics { stateDescription = "成绩隐私遮罩已开启，当前仅本次可见" }
            .padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 细线引用：左侧一小段 2dp 主色竖线，替代整条高饱和底色的提示权重。
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.Visibility,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = GRADES_PRIVACY_ONCE_TEXT,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(2.dp))
        Surface(
            color = Color.Transparent,
            shape = barShape,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(barShape)
                .clickable(role = Role.Button, onClickLabel = "重新隐藏成绩") { onHide() }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 10.dp)
            ) {
                Text(
                    text = GRADES_PRIVACY_HIDE_LABEL,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
