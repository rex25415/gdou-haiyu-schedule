package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.ui.screens.UiRequestGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiRequestGateTest {

    @Test
    fun onlyLatestTokenRemainsCurrent() {
        val gate = UiRequestGate()
        val first = gate.next()
        val second = gate.next()

        assertTrue(gate.isCurrent(second))
        assertFalse(gate.isCurrent(first))
        assertEquals(second, gate.current())
    }

    @Test
    fun invalidateMakesInFlightTokenStaleWithoutIssuingNewToken() {
        val gate = UiRequestGate()
        val inFlight = gate.next()
        gate.invalidate()

        assertFalse(gate.isCurrent(inFlight))
        assertTrue(gate.isCurrent(gate.current()))
        assertEquals(inFlight + 1, gate.current())
    }

    @Test
    fun currentTokenCanBeCapturedBeforeAnAsyncProbe() {
        val gate = UiRequestGate()
        gate.next()
        val probeIntent = gate.current()
        val newerSelection = gate.next()

        assertTrue(gate.isCurrent(newerSelection))
        assertFalse(gate.isCurrent(probeIntent))
    }

    @Test
    fun logoutInvalidatedVerifyNeverWritesBackEvenAfterANewLoginStarts() {
        val gate = UiRequestGate()
        // 在途校验持有 token；用户此时确认退出登录 → invalidate。
        val inFlightVerify = gate.next()
        gate.invalidate()
        assertFalse("退出后旧校验结果必须被丢弃", gate.isCurrent(inFlightVerify))

        // 重新登录后的新校验：旧 token 绝不复活，新 token 才能回写。
        val reLoginVerify = gate.next()
        assertTrue(gate.isCurrent(reLoginVerify))
        assertFalse("重新发起校验后，退出前的旧结果仍不得回写", gate.isCurrent(inFlightVerify))
        // 新校验被更晚的请求/再次退出取代后同样失效。
        gate.invalidate()
        assertFalse(gate.isCurrent(reLoginVerify))
        assertFalse(gate.isCurrent(inFlightVerify))
        assertTrue(gate.isCurrent(gate.current()))
    }

    @Test
    fun invalidatingFreshGateAlsoInvalidatesImplicitZeroTokenProbeIntent() {
        val gate = UiRequestGate()
        // 通道探测用 current() 捕获意图（初始为 0，未先调用 next()）；退出/切换后必须作废。
        val probeIntent = gate.current()
        assertEquals(0, probeIntent)
        gate.invalidate()
        assertFalse(gate.isCurrent(probeIntent))
        assertTrue(gate.current() > probeIntent)
    }
}
