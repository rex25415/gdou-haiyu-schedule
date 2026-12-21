package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.data.BootPrefs
import io.github.rex25415.haiyu.schedule.data.BootPrefsSnapshot
import io.github.rex25415.haiyu.schedule.data.decodeBootPrefs
import io.github.rex25415.haiyu.schedule.data.encodeBootPrefs
import io.github.rex25415.haiyu.schedule.data.resolveBootDarkMode
import io.github.rex25415.haiyu.schedule.model.AppDataSnapshot
import io.github.rex25415.haiyu.schedule.model.AppSettings
import io.github.rex25415.haiyu.schedule.model.AppThemePalette
import io.github.rex25415.haiyu.schedule.model.DarkModeOption
import io.github.rex25415.haiyu.schedule.model.GradeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BootPrefs 纯逻辑回归：首帧镜像只允许 5 个标量（不含任何课程/成绩/姓名等用户数据）；
 * 编解码 round-trip；坏值/缺键回退默认（永不抛异常）；主题深浅解析。
 */
class BootPrefsTest {

    private fun snapshot(
        palette: AppThemePalette = AppThemePalette.HAIYU_MINT,
        dark: DarkModeOption = DarkModeOption.SYSTEM,
        capture: Boolean = false,
        lock: Boolean = false,
        grace: Int = 1
    ) = AppDataSnapshot(
        settings = AppSettings(
            themePalette = palette,
            darkMode = dark,
            screenCaptureProtected = capture,
            appLockEnabled = lock,
            appLockGraceMinutes = grace
        )
    )

    @Test
    fun encodeDecodeRoundTripsAllPalettesDarkModesAndPrivacyFlags() {
        for (palette in AppThemePalette.entries) {
            for (dark in DarkModeOption.entries) {
                for (capture in listOf(false, true)) {
                    for (lock in listOf(false, true)) {
                        val encoded = encodeBootPrefs(snapshot(palette, dark, capture, lock, 5))
                        assertEquals(5, encoded.size)
                        assertEquals(BootPrefs.KEYS.toSet(), encoded.keys)
                        assertEquals(
                            BootPrefsSnapshot(palette, dark, capture, lock, 5),
                            decodeBootPrefs(encoded)
                        )
                    }
                }
            }
        }
        // 宽限分钟 0（每次验证）也要如实镜像，不被当成缺失回退成 1。
        assertEquals(0, decodeBootPrefs(encodeBootPrefs(snapshot(grace = 0))).appLockGraceMinutes)
    }

    @Test
    fun decodeFallsBackToDefaultsForMissingOrCorruptValues() {
        val decoded = decodeBootPrefs(
            mapOf(
                BootPrefs.KEY_THEME_PALETTE to "NOT_A_PALETTE",
                BootPrefs.KEY_DARK_MODE to "",
                BootPrefs.KEY_SCREEN_CAPTURE_PROTECTED to "maybe",
                BootPrefs.KEY_APP_LOCK_ENABLED to null,
                BootPrefs.KEY_APP_LOCK_GRACE_MINUTES to "abc"
            )
        )
        assertEquals(BootPrefsSnapshot(), decoded)

        assertEquals(0, decodeBootPrefs(mapOf(BootPrefs.KEY_APP_LOCK_GRACE_MINUTES to "-3")).appLockGraceMinutes)
        assertEquals(1, decodeBootPrefs(mapOf(BootPrefs.KEY_APP_LOCK_GRACE_MINUTES to "99999999999999999999")).appLockGraceMinutes)
        assertTrue(decodeBootPrefs(mapOf(BootPrefs.KEY_SCREEN_CAPTURE_PROTECTED to "1")).screenCaptureProtected)
        assertTrue(decodeBootPrefs(mapOf(BootPrefs.KEY_APP_LOCK_ENABLED to "1")).appLockEnabled)
        assertFalse(decodeBootPrefs(mapOf(BootPrefs.KEY_APP_LOCK_ENABLED to "true")).appLockEnabled)
        // 未知枚举名回退默认，而不是让首帧主题解析崩溃。
        assertEquals(AppThemePalette.HAIYU_MINT, decodeBootPrefs(mapOf(BootPrefs.KEY_THEME_PALETTE to "DEEP_OCEAN_V2")).themePalette)
    }

    @Test
    fun mirrorNeverContainsCourseOrGradeDataOnlyFiveScalarStrings() {
        val encoderFriendly = AppDataSnapshot(
            courses = emptyList(),
            grades = listOf(
                GradeItem(
                    id = "g1",
                    academicYear = "2025-2026",
                    semester = "第一学期",
                    courseName = "敏感课程名哨兵",
                    score = "99",
                    gradePoint = 4.0,
                    credit = 2.0,
                    teacher = "敏感教师哨兵"
                )
            ),
            settings = AppSettings(
                academicYearLabel = "敏感学年哨兵",
                savedPartnerName = "敏感搭档哨兵",
                themePalette = AppThemePalette.DEEP_OCEAN,
                darkMode = DarkModeOption.DARK,
                screenCaptureProtected = true,
                appLockEnabled = true,
                appLockGraceMinutes = 0
            )
        )
        val encoded = encodeBootPrefs(encoderFriendly)
        assertEquals(BootPrefs.KEYS.toSet(), encoded.keys)
        val joined = encoded.values.joinToString("|")
        listOf("敏感课程名哨兵", "敏感教师哨兵", "敏感学年哨兵", "敏感搭档哨兵").forEach {
            assertFalse("BootPrefs 不得镜像用户数据：$it", joined.contains(it))
        }
        assertTrue(encoded.values.all { it.length <= 12 })
        assertEquals(
            BootPrefsSnapshot(AppThemePalette.DEEP_OCEAN, DarkModeOption.DARK, true, true, 0),
            decodeBootPrefs(encoded)
        )
    }

    @Test
    fun resolveBootDarkModeHonorsOptionAndSystemNight() {
        assertTrue(resolveBootDarkMode(DarkModeOption.DARK, systemInNightMode = false))
        assertTrue(resolveBootDarkMode(DarkModeOption.DARK, systemInNightMode = true))
        assertFalse(resolveBootDarkMode(DarkModeOption.LIGHT, systemInNightMode = true))
        assertFalse(resolveBootDarkMode(DarkModeOption.LIGHT, systemInNightMode = false))
        assertTrue(resolveBootDarkMode(DarkModeOption.SYSTEM, systemInNightMode = true))
        assertFalse(resolveBootDarkMode(DarkModeOption.SYSTEM, systemInNightMode = false))
    }
}
