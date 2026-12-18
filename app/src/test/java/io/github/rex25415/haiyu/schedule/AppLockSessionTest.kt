package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.ui.AppLockConfigEffect
import io.github.rex25415.haiyu.schedule.ui.AppLockSession
import io.github.rex25415.haiyu.schedule.ui.AppLockStartEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 应用锁状态机纯逻辑回归（不依赖 Android 组件）：
 * 冷启动锁定、0/1/5 分钟宽限期、系统验证 Activity 自身 ON_STOP/ON_START 防死循环、
 * 取消后保持遮罩可重试、关闭无感、设备无安全锁屏 fail-open。
 */
class AppLockSessionTest {

    private fun unlockedSession(graceMinutes: Int): AppLockSession {
        val session = AppLockSession(enabled = true, graceMinutes = graceMinutes, deviceSecure = true)
        assertTrue(session.locked)
        assertTrue(session.shouldAutoPrompt)
        assertTrue(session.beginPrompt())
        session.onPromptResult(true)
        assertFalse(session.locked)
        assertFalse(session.promptInFlight)
        return session
    }

    @Test
    fun coldStartWithAppLockEnabledRequiresVerification() {
        val session = AppLockSession(enabled = true, graceMinutes = 1, deviceSecure = true)

        assertTrue(session.locked)
        assertTrue(session.shouldAutoPrompt)
        assertTrue(session.canLaunchPrompt)
        assertTrue(session.beginPrompt())
        assertTrue(session.promptInFlight)
        assertFalse(session.shouldAutoPrompt)
        // 验证 Activity 在途时不允许重复 launch
        assertFalse(session.beginPrompt())

        session.onPromptResult(true)
        assertFalse(session.locked)
        assertFalse(session.promptInFlight)
        assertFalse(session.shouldAutoPrompt)
    }

    @Test
    fun disabledAppLockIsZeroFrictionAndCanBeEnabledLater() {
        val session = AppLockSession(enabled = false, graceMinutes = 0, deviceSecure = true)

        assertFalse(session.locked)
        assertFalse(session.shouldAutoPrompt)
        assertFalse(session.beginPrompt())
        session.onStop(1_000L)
        assertEquals(AppLockStartEffect.NONE, session.onStart(99_000L))
        assertFalse(session.locked)

        // 在设置中首次开启：立即锁定并安排一次系统验证
        assertEquals(
            AppLockConfigEffect.LOCKED,
            session.syncConfig(enabled = true, graceMinutes = 0, deviceSecure = true)
        )
        assertTrue(session.locked)
        assertTrue(session.shouldAutoPrompt)

        // 关闭应用锁：立即解除锁定，不产生额外遮罩
        assertEquals(
            AppLockConfigEffect.NONE,
            session.syncConfig(enabled = false, graceMinutes = 0, deviceSecure = true)
        )
        assertFalse(session.locked)
        assertFalse(session.shouldAutoPrompt)
    }

    @Test
    fun graceZeroOneAndFiveMinutesUseThresholdCorrectly() {
        // (宽限期分钟, 后台停留毫秒, 是否应锁定)
        val cases = listOf(
            Triple(0, 0L, true),
            Triple(0, 1L, true),
            Triple(1, 59_999L, false),
            Triple(1, 60_000L, true),
            Triple(5, 299_999L, false),
            Triple(5, 300_000L, true)
        )
        for ((grace, backgroundMs, expectLocked) in cases) {
            val session = unlockedSession(grace)
            session.onStop(1_000_000L)
            assertEquals(1_000_000L, session.backgroundAtElapsedMs)
            val effect = session.onStart(1_000_000L + backgroundMs)

            assertEquals(
                "grace=$grace backgroundMs=$backgroundMs",
                if (expectLocked) AppLockStartEffect.LOCKED else AppLockStartEffect.NONE,
                effect
            )
            assertEquals("grace=$grace backgroundMs=$backgroundMs", expectLocked, session.locked)
            assertNull(session.backgroundAtElapsedMs)
            assertEquals(expectLocked, session.shouldAutoPrompt)
        }
    }

    @Test
    fun returningWithinGraceClearsTimerAndNextBackgroundStartsFresh() {
        val session = unlockedSession(graceMinutes = 5)

        session.onStop(1_000L)
        assertEquals(AppLockStartEffect.NONE, session.onStart(31_000L))
        assertFalse(session.locked)
        assertNull(session.backgroundAtElapsedMs)

        session.onStop(50_000L)
        assertEquals(AppLockStartEffect.LOCKED, session.onStart(50_000L + 300_000L))
        assertTrue(session.locked)
        assertTrue(session.shouldAutoPrompt)
    }

    @Test
    fun credentialActivityOnStopAndOnStartDoesNotRelockOrLoop() {
        // 宽限期 0：任意后台返回都该锁，验证 Activity 自身造成的 ON_STOP/ON_START 必须被忽略
        val session = unlockedSession(graceMinutes = 0)
        session.onStop(10_000L)
        assertEquals(AppLockStartEffect.LOCKED, session.onStart(10_001L))
        assertTrue(session.shouldAutoPrompt)
        assertTrue(session.beginPrompt())

        // 系统凭据 Activity 使本 Activity 经历 ON_STOP -> ON_START
        session.onStop(20_000L)
        session.onStart(20_001L)
        assertTrue(session.locked)
        assertTrue(session.promptInFlight)
        assertFalse(session.shouldAutoPrompt)

        session.onPromptResult(true)
        assertFalse(session.locked)
        assertFalse(session.promptInFlight)
        // 迟到的 ON_START 不应再触发锁定
        session.onStart(21_000L)
        assertFalse(session.locked)
        assertFalse(session.shouldAutoPrompt)
    }

    @Test
    fun canceledCredentialPromptStaysLockedWithoutAutoLoopAndAllowsManualRetry() {
        val session = unlockedSession(graceMinutes = 1)
        session.onStop(1_000L)
        assertEquals(AppLockStartEffect.LOCKED, session.onStart(61_000L))

        assertTrue(session.beginPrompt())
        session.onStop(2_000_000L)
        session.onStart(2_000_001L)
        session.onPromptResult(false)

        assertTrue(session.locked)
        assertFalse(session.promptInFlight)
        assertFalse(session.shouldAutoPrompt)
        assertTrue(session.canLaunchPrompt)
        // 后续 ON_START 不自动重弹（用户取消后只显示遮罩，可手动重试）
        assertEquals(AppLockStartEffect.NONE, session.onStart(2_000_002L))
        assertTrue(session.locked)
        assertFalse(session.shouldAutoPrompt)

        assertTrue(session.beginPrompt())
        session.onPromptResult(true)
        assertFalse(session.locked)
    }

    @Test
    fun promptLaunchFailureKeepsLockedButAllowsManualRetry() {
        val session = AppLockSession(enabled = true, graceMinutes = 1, deviceSecure = true)
        assertTrue(session.beginPrompt())
        session.onPromptLaunchFailed()

        assertTrue(session.locked)
        assertFalse(session.promptInFlight)
        assertFalse(session.shouldAutoPrompt)
        assertTrue(session.canLaunchPrompt)
        assertTrue(session.beginPrompt())
    }

    @Test
    fun removingSystemLockScreenFailsOpenOnceAndNeverTrapsUser() {
        val session = unlockedSession(graceMinutes = 1)

        assertEquals(
            AppLockConfigEffect.INSECURE_FAIL_OPEN_NOTICE,
            session.syncConfig(enabled = true, graceMinutes = 1, deviceSecure = false)
        )
        assertFalse(session.locked)
        assertFalse(session.shouldAutoPrompt)
        // 仅提示一次
        assertEquals(
            AppLockConfigEffect.NONE,
            session.syncConfig(enabled = true, graceMinutes = 1, deviceSecure = false)
        )
        // 没有安全锁屏时即使后台返回也不锁定
        session.onStop(1_000L)
        assertEquals(AppLockStartEffect.NONE, session.onStart(999_999L))
        assertFalse(session.locked)

        // 用户重新设置系统锁屏后，已开启的应用锁恢复生效并自动验证
        assertEquals(
            AppLockConfigEffect.LOCKED,
            session.syncConfig(enabled = true, graceMinutes = 1, deviceSecure = true)
        )
        assertTrue(session.locked)
        assertTrue(session.shouldAutoPrompt)
    }

    @Test
    fun enabledButInsecureDeviceStartsFailOpenAndNoticesOnce() {
        val session = AppLockSession(enabled = true, graceMinutes = 1, deviceSecure = false)

        assertFalse(session.locked)
        assertFalse(session.shouldAutoPrompt)
        assertFalse(session.canLaunchPrompt)
        assertEquals(
            AppLockConfigEffect.INSECURE_FAIL_OPEN_NOTICE,
            session.syncConfig(enabled = true, graceMinutes = 1, deviceSecure = false)
        )
        assertEquals(
            AppLockConfigEffect.NONE,
            session.syncConfig(enabled = true, graceMinutes = 1, deviceSecure = false)
        )
        assertFalse(session.locked)
    }

    @Test
    fun credentialIntentUnavailableFailsOpenOnceButDoesNotPermanentlyLock() {
        val session = AppLockSession(enabled = true, graceMinutes = 1, deviceSecure = true)
        assertTrue(session.failOpenCredentialUnavailable())
        assertFalse(session.locked)
        assertFalse(session.shouldAutoPrompt)
        assertFalse(session.failOpenCredentialUnavailable())
    }

    @Test
    fun configSyncWithSameEnabledStateDoesNotRelockAnUnlockedSession() {
        val session = unlockedSession(graceMinutes = 1)
        assertEquals(
            AppLockConfigEffect.NONE,
            session.syncConfig(enabled = true, graceMinutes = 5, deviceSecure = true)
        )
        assertFalse(session.locked)
        assertEquals(5, session.graceMinutes)
    }

    @Test
    fun recreatedActivityReArmsPromptThatWasLostInFlight() {
        val session = AppLockSession(enabled = true, graceMinutes = 1, deviceSecure = true)
        assertTrue(session.beginPrompt())
        assertTrue(session.promptInFlight)

        session.attachToNewActivity()
        assertFalse(session.promptInFlight)
        assertTrue(session.locked)
        assertTrue(session.shouldAutoPrompt)
        assertTrue(session.canLaunchPrompt)
    }
}
