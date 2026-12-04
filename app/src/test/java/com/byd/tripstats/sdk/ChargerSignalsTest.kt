package com.byd.tripstats.sdk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [ChargerSignals]: which gun states mean a cable, and when a switched-off DiLink-3
 * car gets the MCU keepalive. Values as the maintainer's Seal reports them (diag.log, 2026-11-29..12-04).
 */
class ChargerSignalsTest {

    @Test
    fun `NONE and an unreported gun are no cable`() {
        assertFalse(ChargerSignals.cableIn(0))
        assertFalse(ChargerSignals.cableIn(1))   // the Seal parked and while driving
    }

    @Test
    fun `AC, DC, AC plus DC and VTOL are a cable`() {
        assertTrue(ChargerSignals.cableIn(2))    // the Seal plugged in, charging or waiting for the timer
        assertTrue(ChargerSignals.cableIn(3))
        assertTrue(ChargerSignals.cableIn(4))
        assertTrue(ChargerSignals.cableIn(5))
    }

    @Test
    fun `a state outside the SDK's list is no cable`() {
        assertFalse(ChargerSignals.cableIn(8))   // ~10 s around 06:00, with and without a cable
        assertFalse(ChargerSignals.cableIn(-1))
    }

    @Test
    fun `the Seal parked with no cable gets no keepalive`() {
        assertFalse(ChargerSignals.mcuKeepaliveWanted(
            isCharging = false, gunState = 1, workState = 1, signalsUnreliable = true))
    }

    @Test
    fun `a cable waiting for the charger's timer gets the keepalive`() {
        assertTrue(ChargerSignals.mcuKeepaliveWanted(
            isCharging = false, gunState = 2, workState = 1, signalsUnreliable = true))
    }

    @Test
    fun `a charge under way gets the keepalive whatever the flags read`() {
        assertTrue(ChargerSignals.mcuKeepaliveWanted(
            isCharging = true, gunState = 0, workState = 0, signalsUnreliable = true))
    }

    @Test
    fun `charger work counts only where the flags are trustworthy`() {
        assertTrue(ChargerSignals.mcuKeepaliveWanted(
            isCharging = false, gunState = 0, workState = 1, signalsUnreliable = false))
        assertFalse(ChargerSignals.mcuKeepaliveWanted(
            isCharging = false, gunState = 0, workState = 1, signalsUnreliable = true))
        assertFalse(ChargerSignals.mcuKeepaliveWanted(
            isCharging = false, gunState = 0, workState = 0, signalsUnreliable = false))
    }
}
