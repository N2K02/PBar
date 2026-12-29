package com.n2k02.pbar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshGateTest {
    @Test fun changesWithTheScreenOnRunRightAway() {
        val gate = RefreshGate().apply { start(interactive = true) }
        assertTrue(gate.mayRun())
        gate.screenOff()
        assertFalse("nothing was missed", gate.screenOn())
    }

    @Test fun changesWithTheScreenOffBecomeOneRefreshAtScreenOn() {
        val gate = RefreshGate().apply { start(interactive = true) }
        gate.screenOff()
        repeat(500) { assertFalse(gate.mayRun()) }
        assertTrue(gate.screenOn())
        assertTrue(gate.mayRun())
        gate.screenOff()
        assertFalse("the missed refresh was already done", gate.screenOn())
    }

    @Test fun aListenerThatConnectsWithTheScreenOffCatchesUpLater() {
        val gate = RefreshGate().apply { start(interactive = false) }
        assertFalse(gate.mayRun())
        assertTrue(gate.screenOn())
    }
}
