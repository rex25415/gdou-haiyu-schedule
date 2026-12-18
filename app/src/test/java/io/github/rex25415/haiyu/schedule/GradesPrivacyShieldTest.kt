package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.ui.components.gradesTabTitle
import io.github.rex25415.haiyu.schedule.ui.components.shouldHideGradesForPrivacy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GradesPrivacyShieldTest {

    @Test
    fun shieldDisabled_neverHidesOrNeedsExtraReveal() {
        assertFalse(shouldHideGradesForPrivacy(privacyShieldEnabled = false, gradesRevealed = false))
        assertFalse(shouldHideGradesForPrivacy(privacyShieldEnabled = false, gradesRevealed = true))
        assertEquals("成绩(12)", gradesTabTitle(privacyShieldEnabled = false, gradesRevealed = false, gradeCount = 12))
    }

    @Test
    fun shieldEnabled_hiddenOnEntryUntilRevealedForThisVisit() {
        // 进入成绩页：本次尚未点「本次显示」
        assertTrue(shouldHideGradesForPrivacy(privacyShieldEnabled = true, gradesRevealed = false))
        // 点「本次显示」后临时展示
        assertFalse(shouldHideGradesForPrivacy(privacyShieldEnabled = true, gradesRevealed = true))
        // 点「收起」或离开后再进入时状态回到 false，再次隐藏
        assertTrue(shouldHideGradesForPrivacy(privacyShieldEnabled = true, gradesRevealed = false))
    }

    @Test
    fun tabTitle_hidesOnlyCountWhileShieldIsHiding() {
        assertEquals("成绩", gradesTabTitle(privacyShieldEnabled = true, gradesRevealed = false, gradeCount = 12))
        assertEquals("成绩(12)", gradesTabTitle(privacyShieldEnabled = true, gradesRevealed = true, gradeCount = 12))
        assertEquals("成绩(0)", gradesTabTitle(privacyShieldEnabled = false, gradesRevealed = false, gradeCount = 0))
    }
}
