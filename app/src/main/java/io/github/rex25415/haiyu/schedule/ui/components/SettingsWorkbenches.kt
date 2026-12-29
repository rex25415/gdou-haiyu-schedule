package io.github.rex25415.haiyu.schedule.ui.components

import android.appwidget.AppWidgetProvider
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rex25415.haiyu.schedule.BuildConfig
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.DarkModeOption
import io.github.rex25415.haiyu.schedule.update.AppReleaseInfo
import io.github.rex25415.haiyu.schedule.update.AppUpdateManager
import io.github.rex25415.haiyu.schedule.update.SignatureTrustState
import io.github.rex25415.haiyu.schedule.update.SignatureVerificationResult
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialCard
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialDragHandle
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialHairline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialOverline
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetHeader
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSheetShape
import io.github.rex25415.haiyu.schedule.ui.theme.EditorialSlidingTabRow
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuEditorial
import io.github.rex25415.haiyu.schedule.ui.theme.HaiyuMotion
import io.github.rex25415.haiyu.schedule.ui.theme.LocalReducedMotion
import io.github.rex25415.haiyu.schedule.ui.theme.haiYuColorScheme
import io.github.rex25415.haiyu.schedule.ui.theme.isDarkSurfaceScheme
import io.github.rex25415.haiyu.schedule.widget.CompactSquareWidgetProvider
import io.github.rex25415.haiyu.schedule.widget.CountdownWidgetProvider
import io.github.rex25415.haiyu.schedule.widget.NextClassWidgetProvider
import io.github.rex25415.haiyu.schedule.widget.PinWidgetOutcome
import io.github.rex25415.haiyu.schedule.widget.TodayScheduleWidgetProvider
import io.github.rex25415.haiyu.schedule.widget.WidgetScheduleHelper
import kotlin.math.roundToInt

@Composable
internal fun HaiyuCompactSegmentButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val darkSurface = colorScheme.isDarkSurfaceScheme()
    val reducedMotion = LocalReducedMotion.current
    val shape = RoundedCornerShape(10.dp)
    val colorAnimSpec = if (reducedMotion) snap<Color>() else tween(160, easing = HaiyuMotion.TideEaseOut)
    // 暗色选中态不再整块铺亮 primary（避免选中分段与主 CTA 同级高亮），改用容器色 + 1dp primary 描边；
    // 浅色沿用 primary / onPrimary。未选中两套主题都保持 surfaceContainerLow + outlineVariant。
    val targetContainer = when {
        selected && darkSurface -> colorScheme.primaryContainer
        selected -> colorScheme.primary
        else -> colorScheme.surfaceContainerLow
    }
    val targetContent = when {
        selected && darkSurface -> colorScheme.onPrimaryContainer
        selected -> colorScheme.onPrimary
        else -> colorScheme.onSurface
    }
    val targetBorder = when {
        selected && darkSurface -> colorScheme.primary
        selected -> Color.Transparent
        else -> colorScheme.outlineVariant
    }
    val containerColor by animateColorAsState(targetValue = targetContainer, animationSpec = colorAnimSpec, label = "segBtnBg")
    val contentColor by animateColorAsState(targetValue = targetContent, animationSpec = colorAnimSpec, label = "segBtnFg")
    val borderColor by animateColorAsState(targetValue = targetBorder, animationSpec = colorAnimSpec, label = "segBtnBorder")
    val border = if (selected && !darkSurface) {
        null
    } else {
        BorderStroke(if (selected && darkSurface) 1.dp else 0.8.dp, borderColor)
    }
    // v5 a11y：外层 48dp 可点区 + selectable(role=RadioButton)，内层保持 36dp 视觉胶囊居中，
    // 这样触控达标（原 Surface(onClick) 的 minimumInteractive 被 height(36.dp) 钳死）且视觉不回归。
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = shape,
            color = containerColor,
            border = border,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(
                    visible = selected,
                    enter = if (reducedMotion) {
                        fadeIn(animationSpec = snap())
                    } else {
                        fadeIn(tween(140, easing = HaiyuMotion.TideEaseOut)) + scaleIn(
                            initialScale = 0.72f,
                            animationSpec = tween(160, easing = HaiyuMotion.TideEaseOut)
                        )
                    },
                    exit = if (reducedMotion) {
                        fadeOut(animationSpec = snap())
                    } else {
                        fadeOut(tween(90, easing = HaiyuMotion.TideExit)) + scaleOut(
                            targetScale = 0.72f,
                            animationSpec = tween(90, easing = HaiyuMotion.TideExit)
                        )
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                }
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 统一的无框柔底胶囊分段切换条（用于教务中心、学业中心顶部）：
 * 直接委托复用 Wave 1 的 [EditorialSlidingTabRow]（保持既有签名兼容，严守 V5ThemeA11yTest 对比度语义）。
 */
@Composable
fun HaiyuSoftSegmentedTabRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    EditorialSlidingTabRow(
        tabs = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier
    )
}

@Composable
internal fun SettingSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    // v5 a11y：显式指定 Switch 颜色 —— 不再依赖未覆写的 M3 基线 token。
    // 选中：primaryContainer 轨道 + primary 滑块；未选中：surfaceContainerHighest 轨道 +
    // onSurfaceVariant 滑块 + outline 描边（浅/暗都按当前主题色相取值）。
    val colorScheme = MaterialTheme.colorScheme
    // SM-08：柔化关闭态边框为 outlineVariant（不改动全局 colorScheme.outline token，严守 V5ThemeA11yTest）。
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = colorScheme.primary,
        checkedTrackColor = colorScheme.primaryContainer,
        checkedBorderColor = Color.Transparent,
        checkedIconColor = colorScheme.onPrimary,
        uncheckedThumbColor = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        uncheckedTrackColor = colorScheme.surfaceContainerHigh,
        uncheckedBorderColor = colorScheme.outlineVariant,
        uncheckedIconColor = colorScheme.onSurfaceVariant
    )
    // v5 a11y + SM-21：先圆角裁切再 toggleable，水波纹边缘柔和不呈直角；Switch 自身仅负责视觉。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(HaiyuEditorial.SmallRadius))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = switchColors)
    }
}

/** 底部弹层页眉：统一委托复用 Wave 1 的 [EditorialSheetHeader]。 */
@Composable
private fun WorkbenchSheetHeader(
    overline: String,
    title: String
) {
    EditorialSheetHeader(overline = overline, title = title)
}

/** 弹层内的小节眉题（sans overline）。 */
@Composable
private fun WorkbenchSectionLabel(text: String, modifier: Modifier = Modifier) {
    EditorialOverline(
        text = text,
        modifier = modifier,
        color = MaterialTheme.colorScheme.primary
    )
}

/** 弹层内的小节标题：serif 17sp，低于页面主标题一档。 */
@Composable
private fun WorkbenchSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.headlineSmall.copy(
            fontSize = 17.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Medium
        ),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceWorkbenchSheet(
    settings: AppSettings,
    isImportingWallpaper: Boolean = false,
    wallpaperStatus: Pair<Boolean, String>? = null,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onPickWallpaper: () -> Unit,
    onPickWallpaperFromFiles: () -> Unit = {},
    onClearWallpaper: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            WorkbenchSheetHeader(
                overline = "海屿空间 · 外观",
                title = "主题装扮与课表壁纸"
            )

            // 配色方案：三张「色票」式纸面单选行（双色圆徽 + 名称/描述 + 墨绿勾），取代一排同重任分段。
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkbenchSectionLabel("配色方案")
                EditorialCard(
                    shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                    ) {
                        AppThemePalette.entries.forEachIndexed { index, palette ->
                            PaletteTicketRow(
                                palette = palette,
                                selected = settings.themePalette == palette,
                                onSelect = { onUpdateSettings { it.copy(themePalette = palette) } }
                            )
                            if (index != AppThemePalette.entries.lastIndex) {
                                EditorialHairline(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WorkbenchSectionLabel("深浅模式")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                ) {
                    DarkModeOption.entries.forEach { m ->
                        HaiyuCompactSegmentButton(
                            label = m.label,
                            selected = settings.darkMode == m,
                            modifier = Modifier.weight(1f),
                            onClick = { onUpdateSettings { it.copy(darkMode = m) } }
                        )
                    }
                }
            }

            SettingSwitchRow(
                title = "课表顶部使用微缩单行预告条",
                subtitle = "开启后收起大渐变卡片，仅保留一行极简「下一节 + 状态徽章」，为周课表留出更多空间",
                checked = settings.compactScheduleBanner,
                onCheckedChange = { v -> onUpdateSettings { it.copy(compactScheduleBanner = v) } }
            )

            EditorialHairline()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkbenchSectionTitle("自定义课表壁纸（零权限）")
                Text(
                    text = "精选喜欢的风景或纯色图作为周课表底图，图片仅压缩保存在本机私有目录，不申请系统相册权限。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val hasWallpaper = settings.scheduleBgFileName.isNotBlank()
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onPickWallpaper,
                        enabled = !isImportingWallpaper,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (isImportingWallpaper) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("正在导入处理...", fontSize = 12.5.sp)
                        } else {
                            Icon(Icons.Rounded.Wallpaper, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (hasWallpaper) "更换课表壁纸" else "选择课表壁纸", fontSize = 12.5.sp)
                        }
                    }
                    if (hasWallpaper) {
                        OutlinedButton(
                            onClick = onClearWallpaper,
                            enabled = !isImportingWallpaper,
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.HideImage, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("恢复默认", fontSize = 12.5.sp)
                        }
                    }
                }
                OutlinedButton(
                    onClick = onPickWallpaperFromFiles,
                    enabled = !isImportingWallpaper,
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "相册找不到或导入异常？改用系统文件管理器选图",
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (wallpaperStatus != null) {
                    val (isOk, msg) = wallpaperStatus
                    Surface(
                        color = if (isOk) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                        },
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isOk) Icons.Rounded.Check else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = msg,
                                fontSize = 11.5.sp,
                                color = if (isOk) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
                if (hasWallpaper) {
                    var sliderAlpha by remember(settings.courseCardAlpha) {
                        mutableFloatStateOf(settings.courseCardAlpha.coerceIn(0.62f, 1.0f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("课程卡片不透明度", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "${(sliderAlpha * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = sliderAlpha,
                        onValueChange = { sliderAlpha = it },
                        onValueChangeFinished = {
                            onUpdateSettings { it.copy(courseCardAlpha = sliderAlpha.coerceIn(0.62f, 1.0f)) }
                        },
                        valueRange = 0.62f..1.0f,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * 外观面板里的「色票」单选行：纸底 + 墨色圆点预览当前 palette 的两枚主题角色
 * （不写死颜色、不新增主题），选中时整行淡墨绿洗底 + 墨绿勾。
 * 保持 RadioButton 语义与 56dp 触控高度。
 */
@Composable
private fun PaletteTicketRow(
    palette: AppThemePalette,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val darkSurface = colorScheme.isDarkSurfaceScheme()
    val preview = remember(palette, darkSurface) { haiYuColorScheme(palette, isDark = darkSurface) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            // 不额外 clip：选中态淡墨绿洗底铺满整行，靠外层 EditorialCard 的 18dp 圆角裁边。
            .background(if (selected) colorScheme.primary.copy(alpha = 0.055f) else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // SM-06：64×44dp 微缩课表预览卡片 Swatch（零硬编码，动态读取 haiYuColorScheme）。
        Surface(
            color = preview.background,
            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
            border = BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) {
                    colorScheme.primary
                } else {
                    colorScheme.outlineVariant.copy(alpha = 0.85f)
                }
            ),
            modifier = Modifier.size(width = 64.dp, height = 44.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 22.dp, height = 3.dp)
                            .clip(CircleShape)
                            .background(preview.onSurface.copy(alpha = 0.72f))
                    )
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(preview.tertiary)
                    )
                }
                Surface(
                    color = preview.surfaceContainerLowest,
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(preview.primary)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.9f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(preview.primaryContainer)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(preview.secondaryContainer)
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = palette.label,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) colorScheme.primary else colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = palette.desc,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            color = if (selected) colorScheme.primary else Color.Transparent,
            shape = CircleShape,
            border = if (selected) {
                null
            } else {
                BorderStroke(HaiyuEditorial.Hairline, colorScheme.outlineVariant.copy(alpha = 0.75f))
            },
            modifier = Modifier.size(22.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

private data class DesktopWidgetCatalogEntry(
    val title: String,
    val sizeBadge: String,
    val subtitle: String,
    val requestCode: Int,
    val providerClass: Class<out AppWidgetProvider>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetsBackupWorkbenchSheet(
    onRefreshWidget: () -> Unit,
    onExportIcs: () -> Unit,
    onExportFullBackup: () -> Unit,
    onExportEncryptedBackup: () -> Unit = {},
    onLaunchBackupRestore: () -> Unit,
    onLoadDemoData: () -> Unit,
    onRequestClearData: () -> Unit,
    undoSnapshotSummary: String? = null,
    onUndoLastBulkAction: () -> Unit = {},
    autoBackupCount: Int = 0,
    onOpenAutoBackup: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pinFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val widgetCatalog = remember {
        listOf(
            DesktopWidgetCatalogEntry(
                title = "极简方卡",
                sizeBadge = "2×2",
                subtitle = "半屏小卡：状态、课程名、教室与时间",
                requestCode = 104,
                providerClass = CompactSquareWidgetProvider::class.java
            ),
            DesktopWidgetCatalogEntry(
                title = "下一节课",
                sizeBadge = "4×1",
                subtitle = "单行极简胶囊，不占桌面高度",
                requestCode = 103,
                providerClass = NextClassWidgetProvider::class.java
            ),
            DesktopWidgetCatalogEntry(
                title = "今日课表",
                sizeBadge = "4×2",
                subtitle = "今日全部课程列表与明日早课预告",
                requestCode = 101,
                providerClass = TodayScheduleWidgetProvider::class.java
            ),
            DesktopWidgetCatalogEntry(
                title = "考试与 DDL",
                sizeBadge = "4×2",
                subtitle = "考场座号、置顶倒数与待办截止",
                requestCode = 102,
                providerClass = CountdownWidgetProvider::class.java
            )
        )
    }

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            WorkbenchSheetHeader(
                overline = "海屿空间 · 数据",
                title = "桌面小组件与数据备份"
            )

            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(HaiyuEditorial.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkbenchSectionTitle("桌面小组件支持（4 款深浅自适应）")
                    Text(
                        text = "可直接点右侧「放到桌面」快捷添置；若部分桌面拦截，也可长按桌面空白处 →「小组件」手动添加。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        widgetCatalog.forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Surface(
                                            color = Color.Transparent,
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(
                                                HaiyuEditorial.Hairline,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                            )
                                        ) {
                                            Text(
                                                text = entry.sizeBadge,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(1.dp))
                                    Text(
                                        text = entry.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val pinShape = RoundedCornerShape(HaiyuEditorial.PillRadius)
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(pinShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = "把${entry.title}放到桌面"
                                        ) {
                                            val outcome = WidgetScheduleHelper.requestPinWidget(
                                                context = context,
                                                providerClass = entry.providerClass,
                                                requestCode = entry.requestCode
                                            )
                                            pinFeedback = when (outcome) {
                                                PinWidgetOutcome.REQUESTED ->
                                                    true to "已向桌面发起添置「${entry.title}（${entry.sizeBadge}）」，请在系统弹窗确认。"
                                                PinWidgetOutcome.UNSUPPORTED_LAUNCHER,
                                                PinWidgetOutcome.FAILED ->
                                                    false to "当前桌面暂不支持应用内添置，请长按桌面空白处 →「小组件」查找「海屿${entry.title}」。"
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = pinShape,
                                        modifier = Modifier.heightIn(min = 32.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = "放到桌面",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                            if (idx != widgetCatalog.lastIndex) {
                                EditorialHairline(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                            }
                        }
                    }
                    pinFeedback?.let { (isOk, msg) ->
                        Surface(
                            color = if (isOk) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                            },
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                fontSize = 11.5.sp,
                                color = if (isOk) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onRefreshWidget,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Text("刷新全部小组件", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onExportIcs,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("导出 .ics 日历", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(
                        text = "日历导出含课程 / 考试 / 未完成 DDL；考试与 DDL 仅写入日历，不另设闹钟。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(HaiyuEditorial.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkbenchSectionTitle("换机迁移与本地备份")
                    Text(
                        text = "全量备份包含课表、作业 DDL、成绩、考试与个性化设置（不含学号密码）；提示：课表高清长图与同班分享码请在「课表 → 右上工具箱」使用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onExportFullBackup,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("导出全量备份", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onLaunchBackupRestore,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("从备份恢复", fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = onExportEncryptedBackup,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "加密导出全量备份（密码保护）",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onUndoLastBulkAction,
                        enabled = undoSnapshotSummary != null,
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (undoSnapshotSummary == null) {
                                "暂无可撤销的自动快照"
                            } else {
                                "撤销上次批量覆盖"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (undoSnapshotSummary != null) {
                        Text(
                            text = "可恢复快照：$undoSnapshotSummary",
                            style = HaiyuEditorial.Meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                    Text(
                        text = "在加载示例课表、清空数据、导入同班分享码或恢复全量备份前，会自动保存一份操作前快照；可在此一键撤销上一次批量覆盖。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // SM-12：数据时光机拆为独立 EditorialCard 导航行，降低备份卡按钮密度并区分语义图标。
            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(HaiyuEditorial.CardRadius))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "打开数据时光机"
                    ) { onOpenAutoBackup() }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = HaiyuEditorial.CardPadding, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(HaiyuEditorial.SmallRadius),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "数据时光机",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = "$autoBackupCount 份自动快照 · 查看差异并恢复（最多保留 12 份）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            EditorialHairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            WorkbenchSectionLabel("数据重置")
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onDismiss(); onLoadDemoData() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Text("加载示例课表", fontSize = 12.5.sp)
                }
                OutlinedButton(
                    onClick = { onDismiss(); onRequestClearData() },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(
                        HaiyuEditorial.Hairline,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    ),
                    shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                ) {
                    Icon(
                        Icons.Rounded.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("清空数据", color = MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                }
            }
        }
    }
}

private data class WorkbenchSigStyle(
    val bg: Color,
    val fg: Color,
    val iconTint: Color,
    val icon: ImageVector,
    val title: String,
    val desc: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutUpdateWorkbenchSheet(
    settings: AppSettings,
    signatureInfo: SignatureVerificationResult?,
    availableUpdate: AppReleaseInfo?,
    isCheckingUpdate: Boolean,
    updateStatusSummary: String?,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onOpenShareApp: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenGitHubRepo: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onLogoutJwSession: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = EditorialSheetShape,
        dragHandle = { EditorialDragHandle() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = HaiyuEditorial.PageHorizontal)
                .padding(top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            WorkbenchSheetHeader(
                overline = "海屿空间 · 关于",
                title = "应用更新、分享与开源合规"
            )

            EditorialCard(
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(HaiyuEditorial.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "海屿空间 v${BuildConfig.VERSION_NAME}（build ${BuildConfig.VERSION_CODE}）",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 17.sp,
                            lineHeight = 23.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = updateStatusSummary
                            ?: if (availableUpdate != null) "可升级至最新版本 v${availableUpdate.versionName}"
                            else "采用海屿开源统一发布签名打包，覆盖升级自动保留全部数据。上线初期集中补核心功能与修紧急 Bug 曾高频连发，现核心已稳，转为每周 1～2 更（教务改版或重大故障随时加急修复）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (availableUpdate != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (availableUpdate != null) {
                                    onDismiss()
                                    onOpenUpdateDialog()
                                } else {
                                    onCheckForUpdates()
                                }
                            },
                            enabled = !isCheckingUpdate,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("检查中...", fontSize = 12.sp)
                            } else {
                                Text(
                                    text = if (availableUpdate != null) "更新至 v${availableUpdate.versionName}" else "检查新版本",
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { onDismiss(); onOpenShareApp() },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("分享给同学", fontSize = 12.5.sp)
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { onDismiss(); onOpenFeedback() },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("反馈与诊断", fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = { onDismiss(); onOpenGitHubRepo() },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
                        ) {
                            Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("GitHub 开源", fontSize = 12.5.sp)
                        }
                    }
                    SettingSwitchRow(
                        title = "启动时自动检查更新",
                        subtitle = "每隔 12 小时静默检查 GitHub Releases，支持国内多线加速与 SHA-256 校验",
                        checked = settings.autoCheckUpdates,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(autoCheckUpdates = v) } }
                    )
                    SettingSwitchRow(
                        title = "接收抢先体验版（Beta）",
                        subtitle = "正式版通常每周 1～2 更；开启后可提前接收 GitHub Pre-release 预览版，关闭则仅接收正式版",
                        checked = settings.receiveBetaUpdates,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(receiveBetaUpdates = v) } }
                    )
                }
            }

            EditorialHairline()

            val sigStyle = when (signatureInfo?.state) {
                null -> WorkbenchSigStyle(
                    bg = MaterialTheme.colorScheme.surfaceContainerLowest,
                    fg = MaterialTheme.colorScheme.onSurfaceVariant,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    icon = Icons.Rounded.Security,
                    title = "正在校验签名…",
                    desc = "后台读取安装包证书指纹，完成后自动显示结果。"
                )
                SignatureTrustState.VERIFIED_ORIGINAL -> WorkbenchSigStyle(
                    bg = MaterialTheme.colorScheme.surfaceContainerLowest,
                    fg = MaterialTheme.colorScheme.onSurface,
                    iconTint = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.VerifiedUser,
                    title = "安装包签名验真通过（海屿空间原版构建）",
                    desc = "证书指纹：${signatureInfo.shortFingerprint}\n包名：${BuildConfig.APPLICATION_ID}"
                )
                SignatureTrustState.DEBUG_LOCAL_BUILD -> WorkbenchSigStyle(
                    bg = MaterialTheme.colorScheme.surfaceContainerLowest,
                    fg = MaterialTheme.colorScheme.onSurface,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    icon = Icons.Rounded.Code,
                    title = "本地开发编译构建（Debug）",
                    desc = "证书指纹：${signatureInfo.shortFingerprint} · 源码自行编译版本"
                )
                SignatureTrustState.THIRD_PARTY_MODIFIED -> WorkbenchSigStyle(
                    bg = MaterialTheme.colorScheme.errorContainer,
                    fg = MaterialTheme.colorScheme.onErrorContainer,
                    iconTint = MaterialTheme.colorScheme.onErrorContainer,
                    icon = Icons.Rounded.WarningAmber,
                    title = "警告：非原作者发布签名（疑似第三方重签）",
                    desc = "指纹 ${signatureInfo.shortFingerprint} 与原版不符，请前往开源主页下载纯净原版。"
                )
            }
            Surface(
                color = sigStyle.bg,
                shape = RoundedCornerShape(HaiyuEditorial.CardRadius),
                border = BorderStroke(
                    HaiyuEditorial.Hairline,
                    if (signatureInfo?.state == SignatureTrustState.THIRD_PARTY_MODIFIED) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = sigStyle.icon,
                        contentDescription = null,
                        tint = sigStyle.iconTint,
                        modifier = Modifier.size(18.dp).padding(top = 1.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            sigStyle.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = sigStyle.fg
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(sigStyle.desc, style = MaterialTheme.typography.labelSmall, color = sigStyle.fg.copy(alpha = 0.88f))
                    }
                }
            }

            EditorialHairline()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("PolyForm 1.0.0 非商业开源与纯本地声明", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Text(
                text = "• 非校方官方独立工具 · 零后端零中转 · 无广告统计 SDK；\n" +
                    "• 所有学号/Cookie 仅留存于系统 WebView 与本机私有目录，已禁用云端备份；支持随时退出并彻底清除登录态。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = { onDismiss(); onLogoutJwSession() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(HaiyuEditorial.SmallRadius)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("退出教务账号并清除浏览器缓存")
            }
        }
    }
}
