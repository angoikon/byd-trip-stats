package com.byd.tripstats.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [switchOnDecision]: when switching the car on brings the app to the screen. Pure JVM. */
class OpenOnSwitchOnTest {

    /** Feeds [readings] (carOn, km/h, gear, on screen) through the rules as the telemetry loop does; the ticks that open. */
    private fun opens(vararg readings: Reading, armedAtStart: Boolean = true): List<Int> {
        var armed = armedAtStart
        return readings.withIndex().filter { (_, r) ->
            val d = switchOnDecision(armed, r.carOn, r.kmh, r.gear, r.visible)
            armed = d.armedAfter
            d.open
        }.map { it.index }
    }

    private data class Reading(val carOn: Int?, val kmh: Double = 0.0, val gear: String? = "P", val visible: Boolean = false)

    @Test fun `switching on in P opens the app once, at the first ready reading`() {
        assertEquals(
            listOf(3),
            opens(Reading(0), Reading(0), Reading(1), Reading(2), Reading(2), Reading(2, 12.0, "D"), Reading(2, 0.0, "P")),
        )
    }

    @Test fun `every switch-on opens it again`() {
        assertEquals(listOf(1, 4), opens(Reading(0), Reading(2), Reading(2), Reading(0), Reading(2)))
    }

    @Test fun `a service started with the car already on opens it, as a switch-on does`() {
        assertEquals(listOf(1), opens(Reading(null), Reading(2), Reading(2)))
    }

    @Test fun `a restart mid-drive never opens it, not even at the next stop`() {
        assertEquals(emptyList<Int>(), opens(Reading(2, 48.0, "D"), Reading(2, 0.0, "D"), Reading(2, 0.0, "P")))
        val d = switchOnDecision(armed = true, carOn = 2, speedKmh = 0.0, gear = "D", uiVisible = false)
        assertFalse(d.open)
        assertTrue(d.skipped!!.contains("D"))
    }

    @Test fun `a dashboard already on screen is left alone`() {
        val d = switchOnDecision(armed = true, carOn = 2, speedKmh = 0.0, gear = "P", uiVisible = true)
        assertFalse(d.open)
        assertFalse(d.armedAfter)
        assertEquals("already on screen", d.skipped)
    }

    @Test fun `an unknown gear standing still still opens it`() {
        assertTrue(switchOnDecision(armed = true, carOn = 2, speedKmh = 0.0, gear = null, uiVisible = false).open)
        assertTrue(switchOnDecision(armed = true, carOn = 2, speedKmh = 0.0, gear = "", uiVisible = false).open)
    }

    @Test fun `waking up or no reading yet waits without disarming`() {
        assertTrue(switchOnDecision(armed = true, carOn = 1, speedKmh = 0.0, gear = "P", uiVisible = false).armedAfter)
        assertTrue(switchOnDecision(armed = true, carOn = null, speedKmh = 0.0, gear = "P", uiVisible = false).armedAfter)
    }
}
