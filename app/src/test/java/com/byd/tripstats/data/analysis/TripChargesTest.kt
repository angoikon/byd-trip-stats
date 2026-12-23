package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.local.entity.TripEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TripCharges]: which charging sessions lie inside a trip, what that does to its SoC legs and
 * driving time, and the leg-by-leg pricing in [CostAttribution]. The figures follow a Seal
 * tester's 296.5 km day (2026-12-07: 33 → 15 %, DC to 76 %, on to 8 %, car on throughout) and
 * trips 43 / 545 on the dev Seal.
 */
class TripChargesTest {

    private val min = 60_000L

    private fun trip(
        id: Long = 1,
        start: Long = 0,
        end: Long? = 300 * min,
        soc0: Double = 33.0,
        soc1: Double? = 8.0,
        panel0: Double = 0.0,
        panel1: Double? = null,
        energy: Double = 64.3,
    ) = TripEntity(
        id = id, startTime = start, endTime = end,
        startOdometer = 0.0, endOdometer = 296.5,
        startSoc = soc0, endSoc = soc1,
        startSocPanel = panel0, endSocPanel = panel1,
        startTotalDischarge = 0.0, endTotalDischarge = energy,
        isActive = end == null,
    )

    private fun session(
        id: Long,
        start: Long,
        end: Long?,
        soc0: Double,
        soc1: Double?,
        kwh: Double? = null,
        odo: Double? = null,
        panel0: Double = 0.0,
        panel1: Double? = null,
        active: Boolean = false,
        price: Double? = null,
        capacity: Double = 0.0,
    ) = ChargingSessionEntity(
        id = id, startTime = start, endTime = end,
        socStart = soc0, socEnd = soc1,
        socStartPanel = panel0, socEndPanel = panel1,
        kwhAdded = kwh, startOdometer = odo, isActive = active,
        pricePerKwh = price, batteryKwh = capacity,
    )

    // ── stopsWithin ─────────────────────────────────────────────────────────────

    @Test fun `a charge inside the trip is a stop`() {
        val stops = TripCharges.stopsWithin(trip(), listOf(session(5, 120 * min, 160 * min, 15.0, 76.0, kwh = 50.0)))
        assertEquals(1, stops.size)
        assertEquals(15.0, stops[0].socStart, 0.0)
        assertEquals(76.0, stops[0].socEnd, 0.0)
        assertEquals(40 * min, stops[0].durationMs)
        assertEquals(listOf(5L), stops[0].sessionIds)
    }

    @Test fun `a charge that ran past the trip's end, or is still on, is not the trip's`() {
        val sessions = listOf(
            session(1, 290 * min, 330 * min, 8.0, 60.0),      // car switched off while charging
            session(2, 200 * min, null, 10.0, null, active = true),
            session(3, -60 * min, -10 * min, 50.0, 90.0),      // before the trip
        )
        assertTrue(TripCharges.stopsWithin(trip(), sessions).isEmpty())
    }

    @Test fun `an open trip has no stops`() {
        assertTrue(TripCharges.stopsWithin(trip(end = null), listOf(session(5, 120 * min, 160 * min, 15.0, 76.0))).isEmpty())
    }

    @Test fun `a session that added under one percent is no stop`() {
        val stops = TripCharges.stopsWithin(trip(), listOf(session(5, 120 * min, 125 * min, 12.0, 12.5)))
        assertTrue(stops.isEmpty())
    }

    @Test fun `a charge that paused and resumed is one stop`() {
        // dev Seal trip 545: 25 → 44, then 42 → 44 four minutes later, same odometer.
        val stops = TripCharges.stopsWithin(trip(), listOf(
            session(1, 100 * min, 130 * min, 25.0, 44.0, kwh = 15.0, odo = 1000.0),
            session(2, 134 * min, 140 * min, 42.0, 44.0, kwh = 1.6, odo = 1000.0),
        ))
        assertEquals(1, stops.size)
        assertEquals(25.0, stops[0].socStart, 0.0)
        assertEquals(44.0, stops[0].socEnd, 0.0)
        assertEquals(40 * min, stops[0].durationMs)
        assertEquals(16.6, stops[0].kwhAdded, 1e-9)
        assertEquals(listOf(1L, 2L), stops[0].sessionIds)
    }

    @Test fun `two charges with driving between are two stops`() {
        // dev Seal trip 43: two DC stops on a 500 km day.
        val stops = TripCharges.stopsWithin(trip(), listOf(
            session(1, 100 * min, 121 * min, 34.5, 75.1, odo = 1000.0),
            session(2, 130 * min, 155 * min, 16.2, 52.3, odo = 1012.0),
        ))
        assertEquals(2, stops.size)
    }

    @Test fun `forTrips matches stopsWithin per trip`() {
        val trips = listOf(trip(id = 1, start = 0, end = 300 * min), trip(id = 2, start = 400 * min, end = 600 * min))
        val sessions = listOf(
            session(1, 120 * min, 160 * min, 15.0, 76.0),
            session(2, 350 * min, 380 * min, 20.0, 80.0),   // between the trips
            session(3, 450 * min, 470 * min, 30.0, 50.0),
        )
        val byTrip = TripCharges.forTrips(trips, sessions)
        assertEquals(setOf(1L, 2L), byTrip.keys)
        assertEquals(listOf(1L), byTrip.getValue(1).single().sessionIds)
        assertEquals(listOf(3L), byTrip.getValue(2).single().sessionIds)
    }

    // ── socLegs ─────────────────────────────────────────────────────────────────

    @Test fun `the tester's day reads 33 to 15, 76 to 8, 86 used and 61 charged`() {
        val t = trip(panel0 = 33.0, panel1 = 8.0)
        val stops = TripCharges.stopsWithin(t, listOf(
            session(5, 120 * min, 160 * min, 14.6, 74.0, panel0 = 15.0, panel1 = 76.0)))
        val legs = TripCharges.socLegs(t, stops, panel = true)!!
        assertEquals(listOf(33.0 to 15.0, 76.0 to 8.0), legs.legs)
        assertEquals(86.0, legs.used, 1e-9)
        assertEquals(61.0, legs.charged, 1e-9)
        assertEquals(1, legs.stops)
    }

    @Test fun `a stop without panel readings falls back to its BMS ones`() {
        val t = trip(panel0 = 33.0, panel1 = 8.0)
        val stops = TripCharges.stopsWithin(t, listOf(session(5, 120 * min, 160 * min, 15.0, 76.0)))
        assertEquals(listOf(33.0 to 15.0, 76.0 to 8.0), TripCharges.socLegs(t, stops, panel = true)!!.legs)
    }

    @Test fun `a trip without stops has one leg and nothing charged`() {
        val legs = TripCharges.socLegs(trip(), emptyList(), panel = false)!!
        assertEquals(listOf(33.0 to 8.0), legs.legs)
        assertEquals(25.0, legs.used, 1e-9)
        assertEquals(0.0, legs.charged, 0.0)
        assertEquals(0, legs.stops)
    }

    @Test fun `no end SoC in the source means no legs`() {
        assertNull(TripCharges.socLegs(trip(panel0 = 33.0, panel1 = null), emptyList(), panel = true))
    }

    // ── chargingDurationMs ──────────────────────────────────────────────────────

    @Test fun `charging time counts where the trip was recording`() {
        val stops = listOf(TripChargeStop(100_000, 200_000, 15.0, 76.0, null, null, 50.0, listOf(1)))
        val points = (0L..300_000L step 10_000L).toList()
        assertEquals(100_000L, TripCharges.chargingDurationMs(points, stops, gapThresholdMs = 60_000))
    }

    @Test fun `a charge in a recording gap is car-off time, not charging time`() {
        // Merged trips: the charge sits in the seam, already inside the off-state duration.
        val stops = listOf(TripChargeStop(100_000, 200_000, 15.0, 76.0, null, null, 50.0, listOf(1)))
        val points = listOf(0L, 50_000L, 250_000L, 300_000L)
        assertEquals(0L, TripCharges.chargingDurationMs(points, stops, gapThresholdMs = 60_000))
    }

    @Test fun `without points the stops' spans stand in`() {
        val stops = listOf(TripChargeStop(100_000, 200_000, 15.0, 76.0, null, null, 50.0, listOf(1)))
        assertEquals(100_000L, TripCharges.chargingDurationMs(emptyList(), stops, gapThresholdMs = 60_000))
    }

    @Test fun `driving time leaves the charge out and car-on time keeps it`() {
        val t = trip(start = 0, end = 257 * min).copy(offStateDurationMs = 2 * min, chargingDurationMs = 40 * min)
        assertEquals(215 * min, t.duration)
        assertEquals(255 * min, t.carOnDuration)
        assertEquals(257 * min, t.wallclockDuration)
    }

    // ── CostAttribution, leg by leg ─────────────────────────────────────────────

    @Test fun `the leg before a mid-trip charge is priced from the energy that was in the pack`() {
        // 60 kWh pack. A cheap home charge fills it (60 kWh @ 0.10). The trip drives 100 → 40 %
        // (36 kWh), DC-charges 40 → 90 % (30 kWh @ 0.50), drives 90 → 30 % (36 kWh).
        // Leg 1 draws home energy, leg 2 the rest of it (24 kWh) and 12 kWh of the DC lot:
        // (36 × 0.10 + 24 × 0.10 + 12 × 0.50) / 72 = 0.1667.
        val sessions = listOf(
            session(1, -100 * min, -10 * min, 0.0, 100.0, kwh = 60.0, price = 0.10, capacity = 60.0),
            session(2, 100 * min, 140 * min, 40.0, 90.0, kwh = 30.0, price = 0.50, capacity = 60.0),
        )
        val t = trip(soc0 = 100.0, soc1 = 30.0, energy = 72.0)
        val rate = CostAttribution.blendedTripRates(listOf(t), sessions, tariff = ElectricityTariff(0.30)).getValue(1)!!
        assertEquals((36 * 0.10 + 24 * 0.10 + 12 * 0.50) / 72.0, rate, 1e-9)
    }

    @Test fun `drawn whole at its end, the same trip lost its first leg to the reconciliation`() {
        // The old model, for contrast: the DC charge trimmed the queue to 40 % (24 kWh) before
        // the trip drew anything, so 36 kWh of home energy were evicted as unrecorded and the
        // trip paid 24 × 0.10 + 30 × 0.50 + 18 × tariff.
        val sessions = listOf(
            session(1, -100 * min, -10 * min, 0.0, 100.0, kwh = 60.0, price = 0.10, capacity = 60.0),
            session(2, 100 * min, 140 * min, 40.0, 90.0, kwh = 30.0, price = 0.50, capacity = 60.0)
                .copy(endTime = 400 * min),   // past the trip's end: not inside it
        )
        val t = trip(soc0 = 100.0, soc1 = 30.0, energy = 72.0)
        val rate = CostAttribution.blendedTripRates(listOf(t), sessions, tariff = ElectricityTariff(0.30)).getValue(1)!!
        assertEquals((24 * 0.10 + 30 * 0.50 + 18 * 0.30) / 72.0, rate, 1e-9)
    }
}
