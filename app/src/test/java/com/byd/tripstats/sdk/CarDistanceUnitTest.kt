package com.byd.tripstats.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The car's unit and the odometer through it. The whole snapshot is in MilesTelemetryTest (androidTest). */
class CarDistanceUnitTest {

    private val miles = CarDistanceUnit.MILES
    private val km = CarDistanceUnit.KM

    @Test fun `only 1 and 2 name a unit`() {
        assertEquals(km, CarDistanceUnit.known(1))
        assertEquals(miles, CarDistanceUnit.known(2))
        listOf(null, 0, 3, -1, -999999999).forEach { assertNull(CarDistanceUnit.known(it)) }
    }

    @Test fun `a whole count is whole in the car's own unit`() {
        assertTrue(CarDistanceUnit.isWholeCount(10702 * 1.609344, miles))
        assertFalse(CarDistanceUnit.isWholeCount(10702.1 * 1.609344, miles))
        assertTrue(CarDistanceUnit.isWholeCount(10702.0, km))
        assertFalse(CarDistanceUnit.isWholeCount(10702.1, null))
    }

    // ── OdometerInKm ──

    @Test fun `on a first start the odometer waits for its unit`() {
        val odometer = OdometerInKm(startedAtMs = 0, waitForUnit = true)
        assertEquals(0.0, odometer.read(10000.0, null, 1_000), 0.0)
        assertEquals(16093.44, odometer.read(10000.0, miles, 2_000), 0.001)
    }

    @Test fun `a car that names no unit counts in km after the wait, and is asked once`() {
        var said = 0
        val odometer = OdometerInKm(startedAtMs = 0, waitForUnit = true, onNoUnit = { said++ })
        assertEquals(0.0, odometer.read(10000.0, null, 4_999), 0.0)
        assertEquals(10000.0, odometer.read(10000.0, null, 5_000), 0.0)
        assertEquals(10000.1, odometer.read(10000.1, null, 6_000), 0.0)
        assertEquals(1, said)
    }

    @Test fun `a later start doesn't wait`() {
        assertEquals(10000.0, OdometerInKm(0, waitForUnit = false).read(10000.0, null, 0), 0.0)
        assertEquals(16093.44, OdometerInKm(0, waitForUnit = true).read(10000.0, miles, 0), 0.001)
    }

    @Test fun `an unread odometer is 0 and doesn't disturb the next reading`() {
        val odometer = OdometerInKm(0, waitForUnit = false)
        assertEquals(10000.0, odometer.read(10000.0, km, 0), 0.0)
        assertEquals(0.0, odometer.read(0.0, km, 1_000), 0.0)
        assertEquals(0.0, odometer.read(Double.NaN, km, 1_000), 0.0)
        assertEquals(10000.2, odometer.read(10000.2, km, 2_000), 0.0)
    }

    @Test fun `switching the car to miles or back never moves the odometer`() {
        val odometer = OdometerInKm(0, waitForUnit = false)
        assertEquals(16093.44, odometer.read(16093.44, km, 0), 0.001)
        // The unit is read first, the odometer a few seconds later.
        assertEquals(16093.44, odometer.read(16093.44, miles, 1_000), 0.001)
        assertEquals(16093.44, odometer.read(10000.0, miles, 5_000), 0.001)
        // And back, the odometer first this time.
        assertEquals(16093.44, odometer.read(16093.44, miles, 60_000), 0.001)
        assertEquals(16093.44, odometer.read(16093.44, km, 62_000), 0.001)
    }

    @Test fun `a step that stays is believed after the hold`() {
        val odometer = OdometerInKm(0, waitForUnit = false)
        odometer.read(10000.0, km, 0)
        assertEquals(10000.0, odometer.read(10000.0, miles, 1_000), 0.0)
        assertEquals(10000.0, odometer.read(10000.0, miles, 30_999), 0.0)
        assertEquals(16093.44, odometer.read(10000.0, miles, 31_000), 0.001)
    }
}
