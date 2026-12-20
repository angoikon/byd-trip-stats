package com.byd.tripstats.util

import com.byd.tripstats.data.model.VehicleTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhevSignalLogTest {

    private fun t(
        mode: Int? = 1, state: Int? = 3, rpm: Int? = 0, evLamp: Int? = 1, hevLamp: Int? = 0,
        speed: Double = 50.0, charging: Boolean = false,
    ) = VehicleTelemetry(
        soc = 62.5, speed = speed, gear = "D", odometer = 1000.0, totalDischarge = 500.0,
        socPanel = 62, chargingActive = charging,
        energyModeRaw = mode, energyStateRaw = state, iceEngineRpm = rpm,
        evIndicatorLamp = evLamp, hevIndicatorLamp = hevLamp,
        totalFuelConsumption = 123.45, evMileageKm = 1234, iceMileageKm = 567,
        batteryRemainPowerEV = 9.1,
    )

    @Test fun `the first reading writes a start line`() {
        val line = PhevSignalLog().lineFor(t(), carOn = true, nowMs = 1_000)
        assertTrue(line!!.startsWith("PHEV start: mode reg=1"))
        assertTrue(line.contains("lamps EV/HEV=1/0"))
        assertTrue(line.contains("state=3(electric) rpm=0"))
        assertTrue(line.contains("total=123.45 evKm=1234 iceKm=567"))
        assertTrue(line.contains("remainEV=9.10"))
    }

    @Test fun `a steady drive writes nothing until the periodic line`() {
        val log = PhevSignalLog()
        log.lineFor(t(), true, 0)
        for (s in 1 until 300) assertNull(log.lineFor(t(), true, s * 1_000L))
        assertTrue(log.lineFor(t(), true, 300_000)!!.startsWith("PHEV periodic:"))
    }

    @Test fun `a change of selection is written at once`() {
        val log = PhevSignalLog()
        log.lineFor(t(), true, 0)
        val line = log.lineFor(t(mode = 2, evLamp = 0, hevLamp = 1), true, 20_000)
        assertTrue(line!!.startsWith("PHEV mode: mode reg=2"))
    }

    @Test fun `a flickering selection writes at most one line every 10 s`() {
        val log = PhevSignalLog()
        log.lineFor(t(), true, 0)
        var lines = 0
        for (s in 1..60) {
            val mode = if (s % 2 == 0) 1 else 2
            if (log.lineFor(t(mode = mode), true, s * 1_000L) != null) lines++
        }
        assertTrue("wrote $lines lines in 60 s", lines <= 6)
    }

    @Test fun `a lamp reading 2 counts as off, like 0`() {
        val log = PhevSignalLog()
        log.lineFor(t(evLamp = 1, hevLamp = 0), true, 0)
        assertNull(log.lineFor(t(evLamp = 1, hevLamp = 2), true, 20_000))
    }

    @Test fun `engine switches are throttled and counted`() {
        val log = PhevSignalLog()
        log.lineFor(t(), true, 0)
        // Engine on at 5 s, off at 10 s, on at 15 s: inside the 30 s gap, nothing yet.
        assertNull(log.lineFor(t(state = 17, rpm = 1400), true, 5_000))
        assertNull(log.lineFor(t(state = 3, rpm = 0), true, 10_000))
        assertNull(log.lineFor(t(state = 17, rpm = 1400), true, 15_000))
        val line = log.lineFor(t(state = 17, rpm = 1400), true, 30_000)
        assertTrue(line!!.startsWith("PHEV drivetrain:"))
        assertTrue(line.contains("state=17(engine) rpm=1400"))
        assertTrue(line.contains("switches=3"))
        // Counted switches reset with the line.
        assertNull(log.lineFor(t(state = 17, rpm = 1400), true, 31_000))
    }

    @Test fun `switching the car on writes a line`() {
        val log = PhevSignalLog()
        log.lineFor(t(speed = 0.0), false, 0)
        assertNull(log.lineFor(t(speed = 0.0), false, 1_000))
        assertTrue(log.lineFor(t(speed = 0.0), true, 2_000)!!.startsWith("PHEV car-on:"))
    }

    @Test fun `a parked car that is off and not charging gets no periodic line`() {
        val log = PhevSignalLog()
        log.lineFor(t(speed = 0.0), false, 0)
        assertNull(log.lineFor(t(speed = 0.0), false, 600_000))
        assertTrue(log.lineFor(t(speed = 0.0, charging = true), false, 600_000)!!.startsWith("PHEV periodic:"))
    }

    @Test fun `moving counts as on where the car has no car-on reading`() {
        val log = PhevSignalLog()
        log.lineFor(t(), null, 0)
        assertTrue(log.lineFor(t(speed = 40.0), null, 300_000)!!.startsWith("PHEV periodic:"))
    }

    @Test fun `missing readings print a dash`() {
        val line = PhevSignalLog().lineFor(t(mode = null, state = null, rpm = null, evLamp = null, hevLamp = null), null, 0)!!
        assertTrue(line.contains("mode reg=- "))
        assertTrue(line.contains("lamps EV/HEV=-/-"))
        assertTrue(line.contains("| state=- rpm=-"))
    }

    @Test fun `energy state families`() {
        assertEquals("idle", PhevSignalLog.energyStateFamily(0))
        assertEquals("electric", PhevSignalLog.energyStateFamily(6))
        assertEquals("engine", PhevSignalLog.energyStateFamily(7))
        assertEquals("engine", PhevSignalLog.energyStateFamily(33))
        assertEquals("other", PhevSignalLog.energyStateFamily(34))
        assertNull(PhevSignalLog.energyStateFamily(null))
    }

    @Test fun `engine running needs more than 600 rpm and not the off value`() {
        assertEquals(false, PhevSignalLog.engineRunning(600))
        assertEquals(true, PhevSignalLog.engineRunning(601))
        assertEquals(false, PhevSignalLog.engineRunning(8191))
        assertEquals(false, PhevSignalLog.engineRunning(null))
    }
}
