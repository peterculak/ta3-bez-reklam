package com.ta3.downloader.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidewaysHoldTest {
    @Test
    fun aPassingTiltDoesNotSettle() {
        val hold = SidewaysHold()
        // swings sideways and back within the hold time, as a grip adjustment does
        assertFalse(hold.on(90, 0))
        assertFalse(hold.on(95, 150))
        assertFalse(hold.on(10, 250))
        // turning again has to earn the full hold from scratch
        assertFalse(hold.on(90, 300))
        assertFalse(hold.on(90, 300 + SIDEWAYS_HOLD_MS - 1))
        assertTrue(hold.on(90, 300 + SIDEWAYS_HOLD_MS))
    }

    @Test
    fun settlingSidewaysCountsOnEitherSide() {
        val hold = SidewaysHold()
        assertFalse(hold.on(270, 0))
        assertTrue(hold.on(270, SIDEWAYS_HOLD_MS))
        // and it stays settled while the phone stays there
        assertTrue(hold.on(270, SIDEWAYS_HOLD_MS + 1000))
    }

    @Test
    fun aDiagonalLeanIsNotSideways() {
        val hold = SidewaysHold()
        // the old trigger fired from 60° up; a reclined, casual hold sits there indefinitely
        assertFalse(hold.on(65, 0))
        assertFalse(hold.on(65, SIDEWAYS_HOLD_MS * 2))
        assertFalse(heldSideways(65))
        assertFalse(heldSideways(120))
        assertTrue(heldSideways(70))
        assertTrue(heldSideways(110))
        assertTrue(heldSideways(250))
        assertTrue(heldSideways(290))
    }

    @Test
    fun goingFlatRestartsTheWait() {
        val hold = SidewaysHold()
        assertFalse(hold.on(90, 0))
        assertFalse(hold.on(-1, 200)) // ORIENTATION_UNKNOWN: phone flat, angle meaningless
        assertFalse(hold.on(90, 300))
        assertTrue(hold.on(90, 300 + SIDEWAYS_HOLD_MS))
    }
}
