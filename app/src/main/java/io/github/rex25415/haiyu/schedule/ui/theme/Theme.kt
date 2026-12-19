package io.github.rex25415.haiyu.schedule.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.DarkModeOption

// v6 Coastal Editorial（海岸编辑）设计系统：
// 暖纸感底座 + 墨绿/海玻璃青重点色 + 细线卡片 + serif display。六套 scheme 全部显式
// 补齐 M3 token，不再让任何角色回落到 M3 基线紫灰。
//
// 调色板枚举与设置里的主题标签保持不变，只重写颜色本身：
// - Mint Light：暖燕麦纸（#F4EFE4）+ 墨绿（#0B5D52）+ 赭陶重点（#A55436）
// - Mint Dark（夜潮）：深墨绿夜海（#0B1714）+ 海玻璃青（#8AD5BE）
// - Ocean：冷调雾纸（#EEF2EF）+ 港湾蓝（#0F4C64），夜潮为 #0B1319 / #8FD2E6
// - Amber：暖砂纸（#F5EDDF）+ 赭陶（#8A3D1E），夜潮为 #18110D / #F4B383
//
// 暗色卡片统一由 surfaceContainerLowest 承载，对比背景抬高约 1.20–1.25:1，
// 既让卡片浮起又不刺眼；surfaceContainerHighest 比 High 更亮一阶，供未选中
// Switch / Slider 轨道使用。所有主要文字、重点色、错误色组合均经 WCAG 对比
// 计算校验（见 V5ThemeA11yTest / V6EditorialThemeTest）。
//
// 两处与原稿 hex 的微调（由对比门槛反推，色相不变）：
// - Mint Dark primaryContainer #154D41 → #175545：让暗色分段选中胶囊相对
//   High@72% 轨道达到 ≥1.55:1（原值仅 1.44:1），同时保留 onPrimaryContainer 7.1:1。
// - Ocean Dark / Amber Dark 的 surfaceContainerLowest 各抬亮一阶（#192832 /
//   #2D221A），使卡片相对背景达到 1.20:1 以上；Amber Dark Highest 提到 #554130，
//   使未选中轨道在卡片上保持 1.61:1。

// 1. 海屿薄荷青（默认主主题）—— 暖燕麦纸 + 墨绿
private val MintLightScheme = lightColorScheme(
    primary = Color(0xFF0B5D52),
    onPrimary = Color(0xFFFFFDF7),
    primaryContainer = Color(0xFFD4E8DD),
    onPrimaryContainer = Color(0xFF0B3B33),
    inversePrimary = Color(0xFF8DD2BD),
    secondary = Color(0xFF80633B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0E1C5),
    onSecondaryContainer = Color(0xFF2C2213),
    tertiary = Color(0xFFA55436),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF7DACB),
    onTertiaryContainer = Color(0xFF3D1709),
    background = Color(0xFFF4EFE4),
    onBackground = Color(0xFF15231F),
    surface = Color(0xFFF4EFE4),
    onSurface = Color(0xFF15231F),
    surfaceVariant = Color(0xFFE8E0D2),
    onSurfaceVariant = Color(0xFF4B5A55),
    surfaceTint = Color(0xFF0B5D52),
    inverseSurface = Color(0xFF1D312C),
    inverseOnSurface = Color(0xFFF5EFE3),
    surfaceContainerLowest = Color(0xFFFFFCF5),
    surfaceContainerLow = Color(0xFFF8F3E9),
    surfaceContainer = Color(0xFFF0EADD),
    surfaceContainerHigh = Color(0xFFE8E1D2),
    surfaceContainerHighest = Color(0xFFDED6C5),
    surfaceDim = Color(0xFFE6DFD1),
    surfaceBright = Color(0xFFFFFCF6),
    outline = Color(0xFF746F62),
    outlineVariant = Color(0xFFCFC5B4),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    scrim = Color(0xFF000000)
)

// 2. 夜潮薄荷（默认暗色）—— 深墨绿夜海 + 海玻璃青
private val MintDarkScheme = darkColorScheme(
    primary = Color(0xFF8AD5BE),
    onPrimary = Color(0xFF04241F),
    primaryContainer = Color(0xFF175545),
    onPrimaryContainer = Color(0xFFC9F1E3),
    inversePrimary = Color(0xFF0B5D52),
    secondary = Color(0xFFD7BE95),
    onSecondary = Color(0xFF3D2E15),
    secondaryContainer = Color(0xFF4A3B21),
    onSecondaryContainer = Color(0xFFF3E1BF),
    tertiary = Color(0xFFF0B198),
    onTertiary = Color(0xFF4A1F12),
    tertiaryContainer = Color(0xFF663123),
    onTertiaryContainer = Color(0xFFFBDCCD),
    background = Color(0xFF0B1714),
    onBackground = Color(0xFFEDE7D9),
    surface = Color(0xFF0B1714),
    onSurface = Color(0xFFEDE7D9),
    surfaceVariant = Color(0xFF1E2D28),
    onSurfaceVariant = Color(0xFFB9C7BE),
    surfaceTint = Color(0xFF8AD5BE),
    inverseSurface = Color(0xFFEDE7D9),
    inverseOnSurface = Color(0xFF22322D),
    // v6：卡片承载色比背景亮一阶（约 1.215:1），可见但不刺眼。
    surfaceContainerLowest = Color(0xFF172A24),
    surfaceContainerLow = Color(0xFF10201B),
    surfaceContainer = Color(0xFF162923),
    surfaceContainerHigh = Color(0xFF223A33),
    // 未选中 Switch / Slider 轨道：对卡片约 1.59:1；软分段选中胶囊用 primaryContainer。
    surfaceContainerHighest = Color(0xFF304B43),
    surfaceDim = Color(0xFF07110F),
    surfaceBright = Color(0xFF304A41),
    outline = Color(0xFF8A9A91),
    outlineVariant = Color(0xFF3A5048),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    scrim = Color(0xFF000000)
)

// 3. 深海蔚蓝 —— 冷调雾纸 + 港湾蓝
private val OceanLightScheme = lightColorScheme(
    primary = Color(0xFF0F4C64),
    onPrimary = Color(0xFFF7FCFD),
    primaryContainer = Color(0xFFD0E6EE),
    onPrimaryContainer = Color(0xFF07323F),
    inversePrimary = Color(0xFF8FD2E6),
    secondary = Color(0xFF4F6470),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD9E4E9),
    onSecondaryContainer = Color(0xFF1B2B34),
    tertiary = Color(0xFF2C6C66),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCDEAE5),
    onTertiaryContainer = Color(0xFF082F2B),
    background = Color(0xFFEEF2EF),
    onBackground = Color(0xFF142521),
    surface = Color(0xFFEEF2EF),
    onSurface = Color(0xFF142521),
    surfaceVariant = Color(0xFFDFE7E3),
    onSurfaceVariant = Color(0xFF465852),
    surfaceTint = Color(0xFF0F4C64),
    inverseSurface = Color(0xFF1B2C33),
    inverseOnSurface = Color(0xFFEEF4F5),
    surfaceContainerLowest = Color(0xFFFAFDFB),
    surfaceContainerLow = Color(0xFFF4F8F5),
    surfaceContainer = Color(0xFFEAF0EC),
    surfaceContainerHigh = Color(0xFFE1E8E4),
    surfaceContainerHighest = Color(0xFFD7E0DC),
    surfaceDim = Color(0xFFE3EAE6),
    surfaceBright = Color(0xFFFBFEFC),
    outline = Color(0xFF6E7B7C),
    outlineVariant = Color(0xFFC4D0CD),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    scrim = Color(0xFF000000)
)

// 4. 夜航深蓝 —— 港湾夜色 + 海玻璃蓝
private val OceanDarkScheme = darkColorScheme(
    primary = Color(0xFF8FD2E6),
    onPrimary = Color(0xFF06323F),
    primaryContainer = Color(0xFF164A5C),
    onPrimaryContainer = Color(0xFFC9EDF5),
    inversePrimary = Color(0xFF0F4C64),
    secondary = Color(0xFFBDD0D8),
    onSecondary = Color(0xFF1E3038),
    secondaryContainer = Color(0xFF34474F),
    onSecondaryContainer = Color(0xFFD9E8EE),
    tertiary = Color(0xFFE3B98C),
    onTertiary = Color(0xFF422A12),
    tertiaryContainer = Color(0xFF5C3D22),
    onTertiaryContainer = Color(0xFFFADFC5),
    background = Color(0xFF0B1319),
    onBackground = Color(0xFFE6EEEA),
    surface = Color(0xFF0B1319),
    onSurface = Color(0xFFE6EEEA),
    surfaceVariant = Color(0xFF1B2A33),
    onSurfaceVariant = Color(0xFFB4C6CE),
    surfaceTint = Color(0xFF8FD2E6),
    inverseSurface = Color(0xFFE4ECEF),
    inverseOnSurface = Color(0xFF22323A),
    // v6：卡片承载色抬到 #192832（原稿 #15222B 对背景仅约 1.15:1），现约 1.24:1。
    surfaceContainerLowest = Color(0xFF192832),
    surfaceContainerLow = Color(0xFF101D26),
    surfaceContainer = Color(0xFF13222B),
    surfaceContainerHigh = Color(0xFF1D303B),
    // 未选中轨道：对卡片约 1.66:1。
    surfaceContainerHighest = Color(0xFF304C5B),
    surfaceDim = Color(0xFF070F14),
    surfaceBright = Color(0xFF304A58),
    outline = Color(0xFF8A9CA3),
    outlineVariant = Color(0xFF3A4E58),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    scrim = Color(0xFF000000)
)

// 5. 海滨日落琥珀 —— 暖砂纸 + 赭陶
private val AmberLightScheme = lightColorScheme(
    primary = Color(0xFF8A3D1E),
    onPrimary = Color(0xFFFFFBF6),
    primaryContainer = Color(0xFFF5DCC9),
    onPrimaryContainer = Color(0xFF451A08),
    inversePrimary = Color(0xFFF4B383),
    secondary = Color(0xFF7A5B3A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFDFC8),
    onSecondaryContainer = Color(0xFF2E2112),
    tertiary = Color(0xFF3E6760),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCFE8E1),
    onTertiaryContainer = Color(0xFF0B302B),
    background = Color(0xFFF5EDDF),
    onBackground = Color(0xFF2A1E15),
    surface = Color(0xFFF5EDDF),
    onSurface = Color(0xFF2A1E15),
    surfaceVariant = Color(0xFFEADFD0),
    onSurfaceVariant = Color(0xFF594A3E),
    surfaceTint = Color(0xFF8A3D1E),
    inverseSurface = Color(0xFF33261C),
    inverseOnSurface = Color(0xFFF8EFE3),
    surfaceContainerLowest = Color(0xFFFFFBF4),
    surfaceContainerLow = Color(0xFFFAF4E9),
    surfaceContainer = Color(0xFFF1E7D8),
    surfaceContainerHigh = Color(0xFFE9DDCC),
    surfaceContainerHighest = Color(0xFFDFD2BF),
    surfaceDim = Color(0xFFE8DDCC),
    surfaceBright = Color(0xFFFFFCF7),
    outline = Color(0xFF7D6E60),
    outlineVariant = Color(0xFFD3C4B0),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    scrim = Color(0xFF000000)
)

// 6. 炉火琥珀（暗色）—— 暖夜砂 + 灯火赭陶
private val AmberDarkScheme = darkColorScheme(
    primary = Color(0xFFF4B383),
    onPrimary = Color(0xFF4A2006),
    primaryContainer = Color(0xFF6B3A1C),
    onPrimaryContainer = Color(0xFFFFDDC4),
    inversePrimary = Color(0xFF8A3D1E),
    secondary = Color(0xFFD9BE96),
    onSecondary = Color(0xFF3D2E15),
    secondaryContainer = Color(0xFF4F3B1E),
    onSecondaryContainer = Color(0xFFF3E1BF),
    tertiary = Color(0xFF8FCFC7),
    onTertiary = Color(0xFF06322E),
    tertiaryContainer = Color(0xFF1D4B46),
    onTertiaryContainer = Color(0xFFC5EEE8),
    background = Color(0xFF18110D),
    onBackground = Color(0xFFF0E7DA),
    surface = Color(0xFF18110D),
    onSurface = Color(0xFFF0E7DA),
    surfaceVariant = Color(0xFF2E2520),
    onSurfaceVariant = Color(0xFFCDBEB0),
    surfaceTint = Color(0xFFF4B383),
    inverseSurface = Color(0xFFF0E7DA),
    inverseOnSurface = Color(0xFF362A21),
    // v6：卡片承载色抬到 #2D221A（原稿 #2A1F18 对背景仅约 1.16:1），现约 1.205:1。
    surfaceContainerLowest = Color(0xFF2D221A),
    surfaceContainerLow = Color(0xFF1D1612),
    surfaceContainer = Color(0xFF251C16),
    surfaceContainerHigh = Color(0xFF33271F),
    // 未选中轨道：对卡片约 1.61:1（原稿 #4B3A2E 仅 1.43:1）。
    surfaceContainerHighest = Color(0xFF554130),
    surfaceDim = Color(0xFF100B08),
    surfaceBright = Color(0xFF4A382C),
    outline = Color(0xFF9D8C7C),
    outlineVariant = Color(0xFF594A3E),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    scrim = Color(0xFF000000)
)

data class CourseCardPalette(
    val container: Color,
    val accent: Color,
    val onContainer: Color
)

private val LightCourseColors = listOf(
    // v6 Coastal Editorial 课程色（light）：低饱和纸染 container + 深墨 onContainer + 强调 accent。
    // accent 既做左侧细条/边框，也在日视图里做时间文字和 badge 底（压白字），因此三组对比
    // 都按 WCAG 校验：onContainer/container ≥ 7、accent/container ≥ 4.5、accent/白 ≥ 4.5。
    CourseCardPalette(Color(0xFFD3E8DC), Color(0xFF2C6B5A), Color(0xFF123B31)), // 01 海玻璃青
    CourseCardPalette(Color(0xFFD5E1EF), Color(0xFF3A6586), Color(0xFF172F49)), // 02 港湾雾蓝
    CourseCardPalette(Color(0xFFF2DCCE), Color(0xFF895632), Color(0xFF4B2615)), // 03 赭陶
    CourseCardPalette(Color(0xFFE4DCEC), Color(0xFF6A5A82), Color(0xFF2C2545)), // 04 暮色石楠紫
    CourseCardPalette(Color(0xFFD8E8D4), Color(0xFF4C6B4E), Color(0xFF213A22)), // 05 蕨叶绿
    CourseCardPalette(Color(0xFFF3D9DC), Color(0xFF8D4F57), Color(0xFF4B1F27)), // 06 褪色玫瑰
    CourseCardPalette(Color(0xFFF0E4C5), Color(0xFF78622B), Color(0xFF3F3210)), // 07 麦秆赭
    CourseCardPalette(Color(0xFFCFE8E9), Color(0xFF376C70), Color(0xFF113B3F)), // 08 浅湾青
    CourseCardPalette(Color(0xFFEAD9E6), Color(0xFF75576D), Color(0xFF3C2238)), // 09 暮色梅
    CourseCardPalette(Color(0xFFE2E8CB), Color(0xFF626936), Color(0xFF34370F)), // 10 鼠尾草橄榄
    CourseCardPalette(Color(0xFFF2D9D1), Color(0xFF8F4A47), Color(0xFF4C231B)), // 11 陶土红
    CourseCardPalette(Color(0xFFD9E2EC), Color(0xFF4F5F7F), Color(0xFF1F2C47))  // 12 石板蓝灰
)

private val DarkCourseColors = listOf(
    // v6 Coastal Editorial 课程色（dark）：深染夜色 container + 柔和亮 accent + 浅纸 onContainer。
    // accent 上的 badge 文字在暗色用深墨 #0A1614，因此额外校验 accent/深墨 ≥ 4.5；亮 accent 亮度
    // 控制在 0.35–0.60 区间，亮而不刺眼。
    CourseCardPalette(Color(0xFF1C3A33), Color(0xFF7FC8B0), Color(0xFFD6F0E3)), // 01 海玻璃青
    CourseCardPalette(Color(0xFF1B3144), Color(0xFF8CB8D9), Color(0xFFDCEAF5)), // 02 港湾雾蓝
    CourseCardPalette(Color(0xFF3F2B1E), Color(0xFFD3A17F), Color(0xFFF7E5D5)), // 03 赭陶
    CourseCardPalette(Color(0xFF2E2A3E), Color(0xFFB6A7D1), Color(0xFFECE6F4)), // 04 暮色石楠紫
    CourseCardPalette(Color(0xFF233926), Color(0xFF9BC68F), Color(0xFFDCF0D4)), // 05 蕨叶绿
    CourseCardPalette(Color(0xFF3D282C), Color(0xFFD9A6AE), Color(0xFFF8E4E8)), // 06 褪色玫瑰
    CourseCardPalette(Color(0xFF3B301E), Color(0xFFDCC080), Color(0xFFF7EDD3)), // 07 麦秆赭
    CourseCardPalette(Color(0xFF1A363B), Color(0xFF86C9D1), Color(0xFFDCF2F4)), // 08 浅湾青
    CourseCardPalette(Color(0xFF38293A), Color(0xFFCFA7C7), Color(0xFFF3E6F1)), // 09 暮色梅
    CourseCardPalette(Color(0xFF333820), Color(0xFFC3C477), Color(0xFFF2EFD2)), // 10 鼠尾草橄榄
    CourseCardPalette(Color(0xFF3D2521), Color(0xFFDDA48F), Color(0xFFF8E5DE)), // 11 陶土红
    CourseCardPalette(Color(0xFF252C43), Color(0xFFA6B1DC), Color(0xFFE2E7F7))  // 12 石板蓝灰
)

fun coursePaletteFor(index: Int, isDark: Boolean): CourseCardPalette {
    val list = if (isDark) DarkCourseColors else LightCourseColors
    val safeIndex = ((index % list.size) + list.size) % list.size
    return list[safeIndex]
}

// v6 Coastal Editorial 字体阶梯：display/headline 用 serif（系统 Noto Serif CJK 提供中文
// 字重），title/body/label 用 sans。数字大标题走 HaiyuEditorial.DisplayNumber。
internal val HaiyuTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 44.sp, lineHeight = 48.sp,
        fontWeight = FontWeight.Normal, letterSpacing = (-0.8).sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 36.sp, lineHeight = 40.sp,
        fontWeight = FontWeight.Normal, letterSpacing = (-0.4).sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 28.sp, lineHeight = 34.sp,
        fontWeight = FontWeight.Normal, letterSpacing = (-0.2).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 28.sp, lineHeight = 34.sp,
        fontWeight = FontWeight.Normal, letterSpacing = (-0.2).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 24.sp, lineHeight = 30.sp,
        fontWeight = FontWeight.Normal, letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif, fontSize = 22.sp, lineHeight = 28.sp,
        fontWeight = FontWeight.Normal, letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 18.sp, lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 22.sp,
        fontWeight = FontWeight.Normal, letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp,
        fontWeight = FontWeight.Normal, letterSpacing = 0.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 17.sp,
        fontWeight = FontWeight.Normal, letterSpacing = 0.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 18.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontSize = 10.5.sp, lineHeight = 14.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp
    )
)

// v6 Coastal Editorial 形状阶梯：比 Quiet Mint 的大圆角更克制，卡片 18dp、小控件 10dp。
internal val HaiyuShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

/**
 * 纯映射：主题调色板 + 深浅模式 → Material3 ColorScheme。
 * 抽成 internal 函数便于 JVM 单测直接校验暗色表层抬升 / 浅色 token（不依赖 Android 运行时）。
 */
internal fun haiYuColorScheme(palette: AppThemePalette, isDark: Boolean): ColorScheme = when (palette) {
    AppThemePalette.HAIYU_MINT -> if (isDark) MintDarkScheme else MintLightScheme
    AppThemePalette.DEEP_OCEAN -> if (isDark) OceanDarkScheme else OceanLightScheme
    AppThemePalette.SUNSET_AMBER -> if (isDark) AmberDarkScheme else AmberLightScheme
}

/** 依据背景亮度判断当前是否暗色 scheme（供共享控件在暗色下切换选中态配色，避免依赖系统设置）。 */
internal fun ColorScheme.isDarkSurfaceScheme(): Boolean = background.luminance() < 0.5f

@Composable
fun HaiyuTheme(
    palette: AppThemePalette,
    darkModeOption: DarkModeOption,
    content: @Composable (isDark: Boolean) -> Unit
) {
    val isDark = when (darkModeOption) {
        DarkModeOption.SYSTEM -> isSystemInDarkTheme()
        DarkModeOption.LIGHT -> false
        DarkModeOption.DARK -> true
    }

    val colorScheme = haiYuColorScheme(palette, isDark)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = HaiyuTypography,
        shapes = HaiyuShapes
    ) {
        content(isDark)
    }
}
