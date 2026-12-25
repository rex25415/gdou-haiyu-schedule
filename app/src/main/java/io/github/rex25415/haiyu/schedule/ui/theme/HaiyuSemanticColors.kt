package io.github.rex25415.haiyu.schedule.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** 暗色课程/角标强调色块上的统一深墨文字色（对 12 色暗色 accent 对比度均 >= 8.0:1）。 */
val HaiyuDarkBadgeInk: Color = Color(0xFF0A1614)

/**
 * Coastal Editorial 2.0 语义扩展色：
 * 用于收口散落在业务页面的考试琥珀、冲突赭红、错峰砂金、空闲海青与成功鼠尾草等魔法色值，
 * 不改动 Theme.kt 中已锁定的 6 套 scheme 锚点 hex 与 12 课程色。
 */
@Immutable
data class HaiyuSemanticColors(
    val examContainer: Color,
    val examOnContainer: Color,
    val examAccent: Color,
    val examOnAccent: Color,
    val conflictContainer: Color,
    val conflictOnContainer: Color,
    val conflictAccent: Color,
    val conflictOnAccent: Color,
    val staggeredContainer: Color,
    val staggeredOnContainer: Color,
    val freeSlotContainer: Color,
    val freeSlotOnContainer: Color,
    val successContainer: Color,
    val successOnContainer: Color,
    val successAccent: Color,
    val darkBadgeInk: Color = HaiyuDarkBadgeInk
)

private val LightSemanticColors = HaiyuSemanticColors(
    examContainer = Color(0xFFF6E6CB),
    examOnContainer = Color(0xFF5C3408),
    examAccent = Color(0xFFA0520B),
    examOnAccent = Color(0xFFFFFDF9),
    conflictContainer = Color(0xFFF7DFD8),
    conflictOnContainer = Color(0xFF6E1F0C),
    conflictAccent = Color(0xFFB13314),
    conflictOnAccent = Color(0xFFFFFFFF),
    staggeredContainer = Color(0xFFF4DFB0),
    staggeredOnContainer = Color(0xFF4A2500),
    freeSlotContainer = Color(0xFFD5EBE3),
    freeSlotOnContainer = Color(0xFF0D4E44),
    successContainer = Color(0xFFD8EADA),
    successOnContainer = Color(0xFF174A2C),
    successAccent = Color(0xFF1F6B3F)
)

private val DarkSemanticColors = HaiyuSemanticColors(
    examContainer = Color(0xFF3F2B13),
    examOnContainer = Color(0xFFF7DCAC),
    examAccent = Color(0xFFF0B254),
    examOnAccent = Color(0xFF2B1600),
    conflictContainer = Color(0xFF46221C),
    conflictOnContainer = Color(0xFFFBD4CA),
    conflictAccent = Color(0xFFF28B72),
    conflictOnAccent = Color(0xFF2D0D06),
    staggeredContainer = Color(0xFF4A3516),
    staggeredOnContainer = Color(0xFFFBE0A2),
    freeSlotContainer = Color(0xFF173D35),
    freeSlotOnContainer = Color(0xFFA2E2D0),
    successContainer = Color(0xFF1B3A29),
    successOnContainer = Color(0xFFAAE0BC),
    successAccent = Color(0xFF7AD19A)
)

/** 按当前深浅模式返回统一的 Coastal Editorial 语义色板（纯函数，可直接用于 JVM 对比度测试）。 */
fun haiyuSemanticColors(isDark: Boolean): HaiyuSemanticColors =
    if (isDark) DarkSemanticColors else LightSemanticColors
