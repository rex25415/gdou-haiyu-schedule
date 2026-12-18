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
}
