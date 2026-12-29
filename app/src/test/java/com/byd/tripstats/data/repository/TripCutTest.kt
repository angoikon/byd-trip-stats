package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.TripDataPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a trip ends when the car stayed on after the drive, and where the next one starts (#45). */
class TripCutTest {

    private val min = 60_000L

    private fun point(
        t: Long, odo: Double, speed: Double = 0.0, discharge: Double = 0.0, gear: String = "P",
    ) = TripDataPointEntity(
        tripId = 1, timestamp = t, latitude = 0.0, longitude = 0.0, altitude = 0.0,
        speed = speed, power = 0.0, soc = 50.0, odometer = odo, batteryTemp = 20.0,
        totalDischarge = discharge, gear = gear, isRegenerating = false,
    )

    /** Drives 1000 → 1010 km in 10 minutes, then stands. */
    private val drive = (0..10).map { point(it * min, 1000.0 + it, speed = 60.0, discharge = 5000.0 + it * 0.2, gear = "D") }
    private val standing = (11..60).map { point(it * min, 1010.0, discharge = 5002.0) }

    // ── The charge at the end of a trip ─────────────────────────────────────

    @Test fun `a charge the car did not drive on from ends the trip`() {
        assertEquals(12 * min, trailingChargeStart(drive + standing, listOf(12 * min)))
    }

    @Test fun `a charge that paused and resumed ends it at the first plug-in`() {
        assertEquals(12 * min, trailingChargeStart(drive + standing, listOf(12 * min, 30 * min)))
    }

    @Test fun `a charge on the way stays inside the trip`() {
        val onward = (61..70).map { point(it * min, 1010.0 + (it - 60), speed = 60.0, gear = "D") }
        assertNull(trailingChargeStart(drive + standing + onward, listOf(12 * min)))
    }

    @Test fun `a stop on the way stays, the one at the end is cut`() {
        val onward = (61..70).map { point(it * min, 1010.0 + (it - 60), speed = 60.0, gear = "D") }
        val home = (71..90).map { point(it * min, 1020.0) }
        assertEquals(75 * min, trailingChargeStart(drive + standing + onward + home, listOf(12 * min, 75 * min)))
    }

    @Test fun `a slow move away from the charger counts as driving on`() {
        // Under the speed threshold throughout; the odometer shows it.
        val moved = standing + point(61 * min, 1010.1, speed = 4.0, gear = "D") + point(70 * min, 1010.1)
        assertNull(trailingChargeStart(drive + moved, listOf(12 * min)))
    }

    @Test fun `no charge, or a trip that never moved, is left alone`() {
        assertNull(trailingChargeStart(drive + standing, emptyList()))
        assertNull(trailingChargeStart(standing, listOf(12 * min)))
    }

    @Test fun `an unread or whole-number odometer after a restart is not driving`() {
        val p = drive + point(11 * min, 1010.6) + point(12 * min, 0.0) + point(13 * min, 1010.0) + point(14 * min, 1010.6)
        assertEquals(11 * min, lastDrivenAt(p))
    }

    // ── Energy up to the cut ────────────────────────────────────────────────

    @Test fun `energy is end minus start, regen counted back`() {
        val p = listOf(5000.0, 5002.0, 5001.5, 5003.0).mapIndexed { i, d -> point(i * min, 1000.0, discharge = d) }
        assertEquals(3.0, netDischargeKwh(p), 1e-9)
    }

    @Test fun `unread zeros and a counter that starts over are not energy`() {
        val p = listOf(0.0, 3.0, 5.0, 0.0, 6.0, 0.2, 1.2).mapIndexed { i, d -> point(i * min, 1000.0, discharge = d) }
        assertEquals(3.0 + 1.0, netDischargeKwh(p), 1e-9)
    }

    // ── Time in P ───────────────────────────────────────────────────────────

    @Test fun `the time starts when the car reports P and survives a stale reading`() {
        assertEquals(0L, parkedSince(0, readsPark = false, gear = "P", speedKmh = 0.0, now = 100))
        assertEquals(100L, parkedSince(0, readsPark = true, gear = "P", speedKmh = 0.0, now = 100))
        assertEquals(100L, parkedSince(100, readsPark = false, gear = "P", speedKmh = 0.0, now = 900))
    }

    @Test fun `another gear or movement clears it`() {
        assertEquals(0L, parkedSince(100, readsPark = false, gear = "D", speedKmh = 0.0, now = 900))
        assertEquals(0L, parkedSince(100, readsPark = false, gear = "N", speedKmh = 0.0, now = 900))
        assertEquals(0L, parkedSince(100, readsPark = true, gear = "P", speedKmh = 3.0, now = 900))
    }

    // ── The start of the next trip ──────────────────────────────────────────

    private val now = 1_000 * min

    @Test fun `a trip pulling away after time in P does not repeat the last one`() {
        // On since 60 min ago, 30 km driven, parked 15 min ago at 1030; pulls away at the same odometer.
        assertEquals(
            JourneyAnchor(0.0, 0L),
            journeyAnchorAfterLastTrip(1030.0, 30.0, 60 * min, now, 1030.0, now - 15 * min),
        )
    }

    @Test fun `driving already done since the last trip is kept`() {
        val a = journeyAnchorAfterLastTrip(1036.0, 36.0, 60 * min, now, 1030.0, now - 20 * min)
        assertEquals(6.0, a.km, 1e-9)
        assertEquals(10 * min, a.backdateMs)
        // Never before the last trip ended.
        assertEquals(5 * min, journeyAnchorAfterLastTrip(1036.0, 36.0, 60 * min, now, 1030.0, now - 5 * min).backdateMs)
    }

    @Test fun `an ordinary start keeps the journey since switch-on`() {
        val whole = JourneyAnchor(5.0, 8 * min)
        // Last trip ended yesterday, where this drive began; the two counters round differently.
        assertEquals(whole, journeyAnchorAfterLastTrip(1035.0, 5.0, 8 * min, now, 1030.0, now - 900 * min))
        assertEquals(whole, journeyAnchorAfterLastTrip(1034.9, 5.0, 8 * min, now, 1030.0, now - 900 * min))
    }

    @Test fun `no last trip, no odometer or another car's history changes nothing`() {
        val whole = JourneyAnchor(5.0, 8 * min)
        assertEquals(whole, journeyAnchorAfterLastTrip(1035.0, 5.0, 8 * min, now, null, null))
        assertEquals(whole, journeyAnchorAfterLastTrip(0.0, 5.0, 8 * min, now, 0.0, now - min))
        assertEquals(whole, journeyAnchorAfterLastTrip(1035.0, 5.0, 8 * min, now, 90_000.0, now - min))
    }
}
