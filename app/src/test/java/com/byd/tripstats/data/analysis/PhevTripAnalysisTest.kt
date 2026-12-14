package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.local.entity.TripDataPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PhevTripAnalysisTest {

    /**
     * 20 km trip: first 10 km electric, last 10 km on the ICE burning 0.6 L
     * (lifetime counters: fuel 100.0→100.6 L, ICE 5000→5010 km, EV 8000→8010 km).
     */
    @Test
    fun splitsEvAndIceDistanceFromLifetimeCounters() {
        val points = listOf(
            point(ts = 0L, odo = 1000.0, raw = phevRaw(fuelL = 100.0, iceKm = 5000, evKm = 8000, mode = 1)),
            point(ts = 600_000L, odo = 1010.0, raw = phevRaw(fuelL = 100.0, iceKm = 5000, evKm = 8010, mode = 1)),
            point(ts = 1_200_000L, odo = 1020.0, raw = phevRaw(fuelL = 100.6, iceKm = 5010, evKm = 8010, mode = 3)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = 1.5)

        assertNotNull(b)
        b!!
        assertEquals(20.0, b.totalKm!!, 0.001)
        assertEquals(10.0, b.iceKm!!, 0.001)
        assertEquals(10.0, b.evKm!!, 0.001)
        assertEquals(50.0, b.evSharePct!!, 0.1)
        assertEquals(0.6, b.fuelLiters!!, 0.0001)
        // 0.6 L over 10 ICE km → 6.0 L/100km; over 20 total km → 3.0 L/100km
        assertEquals(6.0, b.fuelLPer100IceKm!!, 0.001)
        assertEquals(3.0, b.fuelLPer100TotalKm!!, 0.001)
        // Whole-trip energy cannot be assigned to EV km; these sparse samples
        // do not support a separate EV energy calculation.
        assertNull(b.evKwhPer100EvKm)
    }

    @Test
    fun mixedTripWithSegmentEnergyUsesOnlyEvDischarge() {
        val points = listOf(
            point(0L, 1000.0, phevRaw(100.0, 5000, 8000, 1), 100.0),
            point(60_000L, 1001.0, phevRaw(100.0, 5000, 8001, 1), 100.15),
            point(61_000L, 1001.0, phevRaw(100.0, 5000, 8001, 3), 100.15),
            point(121_000L, 1002.0, phevRaw(100.06, 5001, 8001, 3), 100.18),
        )
        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = 0.18)!!
        assertEquals(1.0, b.evKm!!, 0.001)
        assertEquals(15.0, b.evKwhPer100EvKm!!, 0.001)
    }

    /**
     * Both lifetime counters step in whole km, so on a real drive they can sum to
     * more than the odometer delta — a recorded Shark 6 trip reported EV 42 km +
     * ICE 22 km = 64 km across a 63.1 km drive. The card shows both figures side by
     * side, so they are normalised onto the odometer distance and must add up.
     */
    @Test
    fun wholeKmCounterOvershootIsNormalisedOntoTheOdometer() {
        val points = listOf(
            point(ts = 0L, odo = 6555.9, raw = phevRaw(fuelL = 348.4, iceKm = 3038, evKm = 3517, mode = 1)),
            point(ts = 1_500_000L, odo = 6590.0, raw = phevRaw(fuelL = 349.5, iceKm = 3049, evKm = 3538, mode = 3)),
            point(ts = 2_970_000L, odo = 6619.0, raw = phevRaw(fuelL = 350.5, iceKm = 3060, evKm = 3559, mode = 3)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = 13.9)

        assertNotNull(b)
        b!!
        assertEquals(63.1, b.totalKm!!, 0.001)
        // Raw counters say 22 + 42 = 64.0; scaled by 63.1/64.0 they reconcile.
        assertEquals(21.69, b.iceKm!!, 0.02)
        assertEquals(41.41, b.evKm!!, 0.02)
        assertEquals(b.totalKm!!, b.iceKm!! + b.evKm!!, 0.001)
        assertEquals(42.0 / 64.0 * 100.0, b.evSharePct!!, 0.1)
    }

    /** Pure-EV PHEV trip: 100 % EV share, no fuel figures. */
    @Test
    fun pureEvTripIsFullyElectric() {
        val points = listOf(
            point(ts = 0L, odo = 500.0, raw = phevRaw(fuelL = 50.0, iceKm = 2000, evKm = 3000, mode = 1)),
            point(ts = 600_000L, odo = 512.0, raw = phevRaw(fuelL = 50.0, iceKm = 2000, evKm = 3012, mode = 1)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = 2.0)

        assertNotNull(b)
        b!!
        assertEquals(100.0, b.evSharePct!!, 0.1)
        // A ten-minute gap cannot establish segment energy, even in EV mode.
        assertNull(b.evKwhPer100EvKm)
        assertEquals(0.0, b.fuelLiters!!, 0.0001)
        assertNull(b.fuelLPer100IceKm)
        assertEquals(0.0, b.fuelLPer100TotalKm!!, 1e-9)
    }

    /**
     * Short trip below the 1 km ICE-counter resolution: the counters never tick,
     * so ICE distance falls back to odometer integration over HEV-mode points.
     */
    @Test
    fun shortTripFallsBackToModeGatedOdometer() {
        val points = listOf(
            point(ts = 0L, odo = 100.0, raw = phevRaw(fuelL = 10.0, iceKm = 500, evKm = 900, mode = 3)),
            point(ts = 60_000L, odo = 100.4, raw = phevRaw(fuelL = 10.02, iceKm = 500, evKm = 900, mode = 3)),
            point(ts = 120_000L, odo = 100.8, raw = phevRaw(fuelL = 10.03, iceKm = 500, evKm = 900, mode = 3)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = null)

        assertNotNull(b)
        b!!
        // Both pairs bounded by mode-3 points: 0.4 + 0.4 km of ICE-propelled odometer.
        assertEquals(0.8, b.iceKm!!, 0.001)
        assertEquals(0.03, b.fuelLiters!!, 0.0001)
        assertNull(b.evKwhPer100EvKm)
    }

    /**
     * A point with a missing/corrupt rawJson blob (SDK wedge, partial write) must not
     * swallow the counter movement across it — deltas are taken against the last
     * point that carried the counter, not strictly the adjacent one.
     */
    @Test
    fun corruptMidTripPointDoesNotDropCounterDeltas() {
        val points = listOf(
            point(ts = 0L, odo = 1000.0, raw = phevRaw(fuelL = 100.0, iceKm = 5000, evKm = 8000, mode = 1)),
            point(ts = 60_000L, odo = 1005.0, raw = "{}"),               // blob lost on this point
            point(ts = 120_000L, odo = 1010.0, raw = phevRaw(fuelL = 100.5, iceKm = 5004, evKm = 8006, mode = 3)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = null)

        assertNotNull(b)
        b!!
        // Adjacent-pair deltas would all be null here (every pair touches the gap);
        // carry-forward recovers fuel 0.5 L and the 4 + 6 km counter movement.
        assertEquals(0.5, b.fuelLiters!!, 0.0001)
        assertEquals(4.0 / 10.0 * b.totalKm!!, b.iceKm!!, 0.001)
        assertEquals(6.0 / 10.0 * b.totalKm!!, b.evKm!!, 0.001)
    }

    /** Keep mode (5, SOC hold) runs the engine — the odometer fallback must count it. */
    @Test
    fun keepModeCountsAsIceInTheOdometerFallback() {
        val points = listOf(
            point(ts = 0L, odo = 100.0, raw = phevRaw(fuelL = 10.0, iceKm = 500, evKm = 900, mode = 5)),
            point(ts = 60_000L, odo = 100.4, raw = phevRaw(fuelL = 10.02, iceKm = 500, evKm = 900, mode = 5)),
            point(ts = 120_000L, odo = 100.8, raw = phevRaw(fuelL = 10.03, iceKm = 500, evKm = 900, mode = 5)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = null)

        assertNotNull(b)
        // Both pairs bounded by mode-5 points → same 0.8 km as the HEV-mode fallback test.
        assertEquals(0.8, b!!.iceKm!!, 0.001)
    }

    /** A counter reset prevents reporting an incomplete sum as a full total. */
    @Test
    fun counterResetDoesNotCorruptFuelTotal() {
        val points = listOf(
            point(ts = 0L, odo = 0.0, raw = phevRaw(fuelL = 999.0, iceKm = 100, evKm = 100, mode = 3)),
            point(ts = 60_000L, odo = 1.0, raw = phevRaw(fuelL = 999.1, iceKm = 101, evKm = 100, mode = 3)),
            // Lifetime fuel counter resets to 0 → pair delta is negative → ignored.
            point(ts = 120_000L, odo = 2.0, raw = phevRaw(fuelL = 0.05, iceKm = 102, evKm = 100, mode = 3)),
        )

        val b = PhevTripAnalysis.analyze(points, tripEnergyKwh = null)

        assertNotNull(b)
        assertNull(b!!.fuelLiters)
        assertNull(b.fuelLPer100TotalKm)
    }

    /** BEV trips (no PHEV signals in any point) yield no breakdown. */
    @Test
    fun bevTripHasNoBreakdown() {
        val points = listOf(
            point(ts = 0L, odo = 10.0, raw = "{}"),
            point(ts = 60_000L, odo = 20.0, raw = "{}"),
        )
        assertNull(PhevTripAnalysis.analyze(points, tripEnergyKwh = 3.0))
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun phevRaw(fuelL: Double, iceKm: Int, evKm: Int, mode: Int): String =
        """{"total_fuel_consumption":$fuelL,"ice_mileage_km":$iceKm,"ev_mileage_km":$evKm,"energy_mode":$mode}"""

    private fun point(ts: Long, odo: Double, raw: String, discharge: Double = 100.0) = TripDataPointEntity(
        tripId         = 1,
        timestamp      = ts,
        latitude       = 0.0,
        longitude      = 0.0,
        altitude       = 0.0,
        speed          = 50.0,
        power          = 10.0,
        soc            = 50.0,
        odometer       = odo,
        batteryTemp    = 20.0,
        totalDischarge = discharge,
        gear           = "D",
        isRegenerating = false,
        rawJson        = raw
    )
    @Test fun missingFuelIsNotZero() {
        val b = PhevTripAnalysis.analyze(listOf(
            point(0, 100.0, """{"energy_mode":3,"ice_mileage_km":100}"""),
            point(10000, 101.0, """{"energy_mode":3,"ice_mileage_km":101}""")), null)!!
        assertNull(b.fuelLiters)
        assertNull(b.fuelLPer100TotalKm)
    }

    @Test fun fuelOnlyRecordsDoNotProveElectricDistance() {
        val raw = """{"total_fuel_consumption":100.0}"""
        val b = PhevTripAnalysis.analyze(listOf(point(0, 100.0, raw), point(10000, 101.0, raw)), null)!!
        assertNull(b.evKm)
        assertEquals(0.0, b.fuelLPer100TotalKm!!, 1e-9)
    }
    @Test fun odometerResetDoesNotProduceFalseBreakdown() {
        val raw = """{"energy_mode":1}"""
        assertNull(PhevTripAnalysis.analyze(listOf(point(0, 100.0, raw), point(10000, 99.0, raw), point(20000, 101.0, raw)), null))
    }
    @Test fun partialMileageWithoutModeCannotRepresentWholeTrip() {
        val points = listOf(
            point(0, 100.0, "{}"),
            point(60_000, 105.0, """{"ev_mileage_km":900}"""),
            point(120_000, 110.0, """{"ev_mileage_km":905}"""),
        )
        assertNull(PhevTripAnalysis.analyze(points, null))
    }
    @Test fun completeSingleEvCounterUsesComplementNotModeEstimate() {
        val points = listOf(
            point(0, 100.0, """{"ev_mileage_km":900,"energy_mode":3}"""),
            point(120_000, 110.0, """{"ev_mileage_km":906,"energy_mode":3}"""),
        )
        val result = PhevTripAnalysis.analyze(points, null)!!
        assertEquals(6.0, result.evKm!!, 0.0001)
        assertEquals(4.0, result.iceKm!!, 0.0001)
    }
    @Test fun inconsistentFullCountersAreNotScaledIntoPlausibleShare() {
        val points = listOf(
            point(0, 100.0, phevRaw(100.0, 500, 900, 1)),
            point(120_000, 110.0, phevRaw(100.0, 500, 901, 1)),
        )
        val b = PhevTripAnalysis.analyze(points, null)!!
        assertNull(b.evKm)
        assertEquals(0.0, b.fuelLiters!!, 1e-9)
    }
    @Test fun resetCounterWithoutModeCannotRepresentWholeTrip() {
        val points = listOf(
            point(0, 100.0, """{"ice_mileage_km":500}"""),
            point(60_000, 105.0, """{"ice_mileage_km":0}"""),
            point(120_000, 110.0, """{"ice_mileage_km":5}"""),
        )
        assertNull(PhevTripAnalysis.analyze(points, null))
    }
    @Test fun duplicateTimestampWithDifferentOdometerIsRejected() {
        val raw = """{"energy_mode":1}"""
        assertNull(PhevTripAnalysis.analyze(listOf(point(0, 100.0, raw), point(0, 101.0, raw)), null))
    }
    @Test fun matchingTotalCannotHideImpossibleCounterJump() {
        val points = listOf(
            point(0, 100.0, """{"ev_mileage_km":900}"""),
            point(60_000, 101.0, """{"ev_mileage_km":906}"""),
            point(600_000, 110.0, """{"ev_mileage_km":910}"""),
        )
        assertNull(PhevTripAnalysis.analyze(points, null))
    }
    @Test fun counterJumpAcrossMissingInteriorPointUsesFullInterval() {
        val points = listOf(
            point(0, 100.0, """{"ev_mileage_km":900}"""),
            point(60_000, 101.0, "{}"),
            point(600_000, 110.0, """{"ev_mileage_km":910}"""),
        )
        assertEquals(10.0, PhevTripAnalysis.analyze(points, null)!!.evKm!!, 1e-9)
    }
    @Test fun contradictoryDuplicateTimestampWithSameOdometerIsRejected() {
        val points = listOf(
            point(0, 100.0, """{"ev_mileage_km":900}"""),
            point(60_000, 105.0, """{"ev_mileage_km":904}"""),
            point(60_000, 105.0, """{"ev_mileage_km":905}"""),
            point(120_000, 110.0, """{"ev_mileage_km":910}"""),
        )
        assertNull(PhevTripAnalysis.analyze(points, null))
        assertNull(PhevTripAnalysis.analyze(points.reversed(), null))
    }
    @Test fun identicalDuplicateSignalsDoNotChangeMileage() {
        val a = point(0, 100.0, """{"ev_mileage_km":900}""")
        val z = point(600_000, 110.0, """{"ev_mileage_km":910}""")
        assertEquals(10.0, PhevTripAnalysis.analyze(listOf(a, a, z), null)!!.evKm!!, 1e-9)
    }
    @Test fun modeOnlySparseHistoryDoesNotProveDistance() {
        val raw = """{"energy_mode":1}"""
        assertNull(PhevTripAnalysis.analyze(listOf(point(0, 100.0, raw), point(600_000, 110.0, raw)), null))
    }

    @Test fun evModeWithFuelUseDoesNotProvePureElectricDistance() {
        val b = PhevTripAnalysis.analyze(listOf(
            point(0, 100.0, phevRaw(100.0, 500, 900, 1)),
            point(60_000, 100.8, phevRaw(100.1, 500, 900, 1))), null)!!
        assertNull(b.evKm)
        assertEquals(0.1, b.fuelLiters!!, 1e-8)
    }

    @Test fun knownChargeStopDoesNotAddChargeEnergyToEvRate() {
        val p = listOf(
            point(0, 100.0, phevRaw(10.0, 500, 900, 1), 100.0),
            point(60_000, 101.0, phevRaw(10.0, 500, 901, 1), 100.15).copy(speed=0.0),
            point(61_000, 101.0, phevRaw(10.0, 500, 901, 1), 100.15).copy(speed=0.0),
            point(600_000, 101.0, phevRaw(10.0, 500, 901, 1), 90.0).copy(speed=0.0),
            point(601_000, 101.0, phevRaw(10.0, 500, 901, 1), 90.0).copy(speed=0.0),
            point(661_000, 102.0, phevRaw(10.0, 500, 902, 1), 90.15))
        val b = PhevTripAnalysis.analyze(p, null, listOf(61_000L..600_000L))!!
        assertEquals(2.0, b.evKm!!, 1e-9)
        assertEquals(0.0, b.fuelLiters!!, 1e-9)
        assertEquals(15.0, b.evKwhPer100EvKm!!, 1e-8)
        // If a charging boundary overlaps movement, do not invent an allocation.
        assertNull(PhevTripAnalysis.analyze(p, null, listOf(30_000L..600_000L))!!.evKwhPer100EvKm)
    }

    @Test fun modeFallbackIsMarkedAsEstimated() {
        val p = listOf(point(0, 100.0, """{"energy_mode":1,"total_fuel_consumption":10.0}"""),
            point(30_000, 100.4, """{"energy_mode":1,"total_fuel_consumption":10.0}"""))
        val b = PhevTripAnalysis.analyze(p, null)!!
        org.junit.Assert.assertTrue(b.distanceEstimated)
        assertEquals(0.4, b.evKm!!, 1e-8)
    }

    @Test fun matchingCountersDoNotValidateImpossibleOdometerSpeed() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 1)),
            point(1000, 120.0, phevRaw(10.0, 500, 920, 1)))
        assertNull(PhevTripAnalysis.analyze(p, null))
    }
    @Test fun impossibleFuelJumpIsUnknown() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 3)),
            point(1000, 100.1, phevRaw(11.0, 501, 900, 3)))
        assertNull(PhevTripAnalysis.analyze(p, null)?.fuelLiters)
    }
    @Test fun shortEvCounterTickWithFuelDoesNotProvePureEv() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 1)),
            point(60000, 100.6, phevRaw(10.03, 500, 901, 3)))
        val b = PhevTripAnalysis.analyze(p, null)!!
        assertNull(b.evKm)
        assertEquals(0.03, b.fuelLiters!!, 1e-8)
    }
    @Test fun invalidIceCounterDoesNotBecomePureEvViaComplement() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 1)),
            point(60000, 101.0, phevRaw(10.0, 0, 901, 1)),
            point(120000, 102.0, phevRaw(10.0, 1, 902, 1)))
        assertNull(PhevTripAnalysis.analyze(p, null)!!.evKm)
    }
    @Test fun twoCounterTicksWhileStationaryAreNotDistance() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 1)),
            point(1000, 100.0, phevRaw(10.0, 500, 902, 1)),
            point(60000, 101.0, phevRaw(10.0, 500, 902, 1)))
        assertNull(PhevTripAnalysis.analyze(p, null)!!.evKm)
    }
    @Test fun delayedSmallFuelCounterUpdateIsAccepted() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 3)),
            point(1000, 100.02, phevRaw(10.1, 500, 900, 3)))
        assertEquals(0.1, PhevTripAnalysis.analyze(p, null)!!.fuelLiters!!, 1e-8)
    }

    @Test fun delayedFuelBatchAfterPlateauIsAccepted() {
        val p = (0..21).map { sec ->
            point(sec * 1000L, 100.0 + sec * 0.02,
                phevRaw(if (sec == 21) 10.3 else 10.0, 500, 900, 3))
        }
        val b = PhevTripAnalysis.analyze(p, null)!!
        assertEquals(0.3, b.fuelLiters!!, 1e-8)
        assertNull(b.iceKm)
    }
    @Test fun repeatedFuelTicksCannotReuseQuantisationAllowance() {
        val p = (0..10).map { sec -> point(sec * 1000L, 100.0 + sec * 0.02,
            phevRaw(10.0 + sec * 0.1, 500, 900, 3)) }
        assertNull(PhevTripAnalysis.analyze(p, null)?.fuelLiters)
    }
    @Test fun sparseValidCumulativeFuelIsNotSubjectToArbitraryTwoLitreCap() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 3)),
            point(1_800_000L, 130.0, phevRaw(12.4, 530, 900, 3)))
        assertEquals(2.4, PhevTripAnalysis.analyze(p, null)!!.fuelLiters!!, 1e-8)
    }
    @Test fun stationaryFuelIsRetainedWithoutPerDistanceRates() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 3)),
            point(840_000L, 100.0, phevRaw(10.6, 500, 900, 3)))
        val b = PhevTripAnalysis.analyze(p, null)!!
        assertEquals(0.0, b.totalKm!!, 1e-8)
        assertEquals(0.6, b.fuelLiters!!, 1e-8)
        assertNull(b.fuelLPer100TotalKm)
        assertNull(b.fuelLPer100IceKm)
        assertNull(b.evSharePct)
        assertNull(b.evKwhPer100EvKm)
    }
    @Test fun fuelTickWhileStoppedDoesNotProveEntireMovingTripWasEv() {
        val p = listOf(point(0, 100.0, phevRaw(10.0, 500, 900, 1)),
            point(30_000L, 100.6, phevRaw(10.0, 500, 900, 1)),
            point(31_000L, 100.6, phevRaw(10.1, 500, 900, 3)))
        val b = PhevTripAnalysis.analyze(p, null)!!
        assertNull(b.evKm)
        assertEquals(0.1, b.fuelLiters!!, 1e-8)
    }
    @Test fun repeatedOdometerJumpsCannotReuseQuantisationAllowance() {
        val p = (0..10).map { sec -> point(sec * 1000L, 100.0 + sec * 0.2,
            """{"energy_mode":1}""") }
        assertNull(PhevTripAnalysis.analyze(p, null))
    }
    @Test fun normalOdometerTicksAtOneHertzRemainValid() {
        val p = (0..36).map { sec -> point(sec * 1000L, 100.0 + (sec / 4) * 0.1,
            phevRaw(10.0, 500, 900, 1)) }
        val b = PhevTripAnalysis.analyze(p, null)!!
        assertEquals(0.9, b.evKm!!, 1e-8)
        assertEquals(0.0, b.fuelLiters!!, 1e-8)
    }

    private fun raw(mode: Int = 1, fuel: Double? = 10.0, ice: Int? = null, ev: Int? = null, flow: Double? = null): String =
        listOfNotNull("\"energy_mode\":$mode", fuel?.let { "\"total_fuel_consumption\":$it" },
            ice?.let { "\"ice_mileage_km\":$it" }, ev?.let { "\"ev_mileage_km\":$it" },
            flow?.let { "\"instant_fuel_consumption\":$it" }).joinToString(",", "{", "}")
    @Test fun partialResetBlocksFallbackButRetainsFuel() {
        val p = listOf(point(0,100.0,raw()), point(10_000,100.1,raw(ice=100)),
            point(20_000,100.2,raw(ice=0)), point(30_000,100.3,raw()))
        val b = PhevTripAnalysis.analyze(p,null)!!
        assertNull(b.evKm); assertEquals(0.0,b.fuelLiters!!,1e-8)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun partialNegativeEvCounterBlocksFallback() {
        val p = listOf(point(0,100.0,raw()),point(10_000,100.1,raw(ev=-1)),point(20_000,100.2,raw()))
        assertNull(PhevTripAnalysis.analyze(p,null)!!.evKm)
    }
    @Test fun repeatedStationaryTicksCannotSpendAllowanceAgain() {
        val p = (0..3).map { point(it*10_000L,100.0,raw(ice=100+it,ev=100)) } +
            point(60_000,102.0,raw(ice=103,ev=100))
        assertNull(PhevTripAnalysis.analyze(p,null)!!.evKm)
    }
    @Test fun oneStationaryTickAfterMovementIsAccepted() {
        val p = listOf(point(0,100.0,raw(ice=100,ev=100)),point(30_000,101.0,raw(ice=100,ev=100)),
            point(31_000,101.0,raw(ice=100,ev=101)))
        assertEquals(1.0,PhevTripAnalysis.analyze(p,null)!!.evKm!!,1e-8)
    }
    @Test fun regularWholeKmTicksAcrossQuantisedOdometerAreAccepted() {
        val p = (0..120).map { point(it*1000L,100.0+(it/3)*0.1,raw(ice=100,ev=100+it/30)) }
        assertEquals(4.0,PhevTripAnalysis.analyze(p,null)!!.evKm!!,1e-8)
    }
    @Test fun incompleteMileageWithoutEvidenceDoesNotProveEv() {
        val p = listOf(point(0,100.0,raw(fuel=null)),point(30_000,100.3,raw(fuel=null)))
        assertNull(PhevTripAnalysis.analyze(p,null))
    }
    @Test fun finalTransitionDoesNotAllocateWholeIntervalToEv() {
        val p = listOf(point(0,100.0,raw()),point(60_000,101.0,raw(mode=3,flow=2.0)))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertNull(b.evKm); org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun transitionFromHevToEvIsAlsoAmbiguousWithoutMileage() {
        val p = listOf(point(0,100.0,raw(mode=3,flow=2.0)),point(30_000,100.4,raw(fuel=10.1)))
        assertNull(PhevTripAnalysis.analyze(p,null)!!.iceKm)
    }
    @Test fun positiveFinalFlowExcludesPhysicsEvenWithCompleteEvMileage() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100,flow=0.0)),
            point(60_000,101.0,raw(ice=100,ev=101,flow=2.0),100.15))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(1.0,b.evKm!!,1e-8); org.junit.Assert.assertFalse(b.allElectricEvidence)
        assertNull(b.evKwhPer100EvKm)
    }
    @Test fun stableFuelAndEvModeAllowPhysicsWithOrWithoutMileage() {
        for (counters in listOf(false,true)) {
            val p=listOf(point(0,100.0,raw(ice=if(counters)100 else null,ev=if(counters)100 else null)),
                point(60_000,101.0,raw(ice=if(counters)100 else null,ev=if(counters)101 else null),100.15))
            val b=PhevTripAnalysis.analyze(p,null)!!
            org.junit.Assert.assertTrue(b.allElectricEvidence)
            assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        }
    }
    @Test fun positiveFlowWhileStationaryBlocksEvFallback() {
        val p=listOf(point(0,100.0,raw()),point(30_000,100.6,raw()),point(31_000,100.6,raw(flow=2.0)))
        assertNull(PhevTripAnalysis.analyze(p,null)!!.evKm)
    }
    @Test fun gapWithCompleteCountersKeepsDistanceButNotPhysics() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)),point(120_000,102.0,raw(ice=100,ev=102)))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(2.0,b.evKm!!,1e-8); org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun evCounterResetDoesNotBecomeMissingCounter() {
        val p=listOf(point(0,100.0,raw(ice=100)),point(30_000,100.5,raw(ice=100,ev=200)),
            point(60_000,101.0,raw(ice=100,ev=0)),point(90_000,101.5,raw(ice=100)))
        assertNull(PhevTripAnalysis.analyze(p,null)!!.evKm)
    }

    @Test fun incompletePositiveIceMileageContradictsFullEvComplement() {
        val p=listOf(point(0,100.0,raw(ev=100)),point(30_000,100.5,raw(ice=100,ev=100)),
            point(60_000,101.0,raw(ice=101,ev=101)),point(90_000,102.0,raw(ev=102)))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertNull(b.evKm); org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun chargeStopRetainsEvPhysicsEligibilityOnlyWhenStationary() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)),point(60_000,101.0,raw(ice=100,ev=101)).copy(speed=0.0),
            point(61_000,101.0,raw(mode=0,ice=100,ev=101)).copy(speed=0.0),point(600_000,101.0,raw(mode=0,ice=100,ev=101)).copy(speed=0.0),
            point(601_000,101.0,raw(ice=100,ev=101)).copy(speed=0.0),point(661_000,102.0,raw(ice=100,ev=102)))
        org.junit.Assert.assertTrue(PhevTripAnalysis.analyze(p,null,listOf(61_000L..600_000L))!!.allElectricEvidence)
        org.junit.Assert.assertFalse(PhevTripAnalysis.analyze(p,null,listOf(30_000L..600_000L))!!.allElectricEvidence)
    }
    @Test fun actualPhysicsGateUsesSampledEvidenceNotJustZeroTotals() {
        val car=com.byd.tripstats.data.config.CarCatalog.BYD_SEAL_U_DM_I_COMFORT
        for (flow in listOf(0.0,2.0)) {
            val p=listOf(point(0,100.0,raw(ice=100,ev=100,flow=0.0)),
                point(60_000,101.0,raw(ice=100,ev=101,flow=flow),100.15))
            val b=PhevTripAnalysis.analyze(p,null)!!
            val physics=calculateTripEnergyBreakdown(p,car,phevTrip=b)!!
            org.junit.Assert.assertEquals(if(flow==0.0)1 else 0,if(physics.hasPhysicsBreakdown)1 else 0)
        }
    }

    @Test fun stationaryGapKeepsObservedEvRateAndPhysicsWithCorroboration() {
        val p = listOf(point(0,100.0,raw(ice=100,ev=100),100.0),
            point(60_000,101.0,raw(ice=100,ev=101),100.15).copy(speed=0.0),
            point(600_000,101.0,raw(ice=100,ev=101),100.25).copy(speed=0.0),
            point(660_000,102.0,raw(ice=100,ev=102),100.40))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(2.0,b.evKm!!,1e-8); assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        org.junit.Assert.assertTrue(b.allElectricEvidence)
        val moving=p.toMutableList().apply { this[1]=this[1].copy(speed=50.0) }
        val m=PhevTripAnalysis.analyze(moving,null)!!
        assertNull(m.evKwhPer100EvKm); org.junit.Assert.assertFalse(m.allElectricEvidence)
    }
    @Test fun stationaryGapWithUnknownIceCounterCannotProvePhysics() {
        val p = listOf(point(0,100.0,raw(ev=100),100.0),
            point(60_000,101.0,raw(ev=101),100.15).copy(speed=0.0),
            point(600_000,101.0,raw(ev=101),100.25).copy(speed=0.0),
            point(660_000,102.0,raw(ev=102),100.40))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun isolatedBadOdometerSampleRetainsCorroboratedDistanceAndRate() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100),100.0),
            point(60_000,101.0,raw(ice=100,ev=101),100.15),
            point(61_000,120.0,raw(ice=100,ev=101),100.16),
            point(62_000,101.05,raw(ice=100,ev=101),100.17),
            point(122_000,102.05,raw(ice=100,ev=102),100.32))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(2.05,b.evKm!!,1e-8); assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        org.junit.Assert.assertTrue(b.distanceEstimated); org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun badOdometerPairWithoutCorroborationRetainsFuelButNoSplit() {
        val p=listOf(point(0,100.0,raw(),100.0),point(60_000,101.0,raw(),100.15),
            point(61_000,120.0,raw(),100.16),point(62_000,101.05,raw(),100.17),
            point(122_000,102.05,raw(fuel=10.1),100.32))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertNull(b.evKm); assertNull(b.fuelLPer100TotalKm); assertEquals(0.1,b.fuelLiters!!,1e-8)
    }
    @Test fun aResetInsideRejectedOdometerIntervalStillInvalidatesMileage() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100),100.0),
            point(60_000,101.0,raw(ice=100,ev=101),100.15),
            point(61_000,120.0,raw(ice=100,ev=0),100.16),
            point(62_000,101.05,raw(ice=100,ev=101),100.17),
            point(122_000,102.05,raw(ice=100,ev=102),100.32))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertNull(b.evKm); assertEquals(0.0,b.fuelLiters!!,1e-8)
    }
    @Test fun lifetimeCountersCanBridgePlausibleDistanceOverFiftyKm() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)),point(3_600_000,180.0,raw(ice=100,ev=180)))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(80.0,b.evKm!!,1e-8); assertNull(b.evKwhPer100EvKm)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
    }
    @Test fun zeroDistanceAndZeroFuelDoNotShowEmptyCard() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)),point(60_000,100.0,raw(ice=100,ev=100)))
        assertNull(PhevTripAnalysis.analyze(p,null))
    }
    @Test fun implausibleTotalDistanceDoesNotInventFuelRate() {
        val p=listOf(point(0,100.0,raw(fuel=10.0)),point(1000,120.0,raw(fuel=10.05)))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(0.05,b.fuelLiters!!,1e-8); assertNull(b.evKm); assertNull(b.fuelLPer100TotalKm)
    }
    @Test fun persistentGapWithBothCountersKeepsSplitButNotPhysics() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)),point(600_000,110.0,raw(ice=100,ev=110)),
            point(606_000,137.7,raw(ice=100,ev=138)),point(1_200_000,150.0,raw(ice=100,ev=150)))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(50.0,b.evKm!!,1e-8); org.junit.Assert.assertTrue(b.distanceEstimated)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
    }

    @Test fun leadingEvCounterCanReconcileWithDelayedOdometer() {
        val p = listOf(
            point(0,100.0,raw(ice=100,ev=100),100.0).copy(speed=180.0),
            point(20_000,100.0,raw(ice=100,ev=101),100.15).copy(speed=180.0),
            point(40_000,100.0,raw(ice=100,ev=102),100.30).copy(speed=180.0),
            point(41_000,102.0,raw(ice=100,ev=102),100.30).copy(speed=180.0),
            point(61_000,103.0,raw(ice=100,ev=103),100.45).copy(speed=180.0))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(3.0,b.evKm!!,1e-8)
        assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        org.junit.Assert.assertFalse(b.evEnergyPartial)
        val stopped=p.map { it.copy(speed=0.0) }
        assertNull(PhevTripAnalysis.analyze(stopped,null)!!.evKm)
    }
    @Test fun deferredCounterCanBookTwoPreviouslyObservedKmAtRest() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100),100.0),
            point(60_000,101.0,raw(ice=100,ev=100),100.15),
            point(120_000,102.0,raw(ice=100,ev=100),100.30).copy(speed=0.0),
            point(121_000,102.0,raw(ice=100,ev=102),100.30).copy(speed=0.0),
            point(181_000,103.0,raw(ice=100,ev=103),100.45))
        assertEquals(3.0,PhevTripAnalysis.analyze(p,null)!!.evKm!!,1e-8)
    }
    @Test fun unresolvedMileageLeadMustNotBecomeCertainDistance() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)).copy(speed=180.0),
            point(20_000,101.0,raw(ice=100,ev=101)).copy(speed=180.0),
            point(40_000,101.0,raw(ice=100,ev=102)).copy(speed=180.0),
            point(60_000,101.0,raw(ice=100,ev=103)).copy(speed=180.0))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertNull(b.evKm); assertEquals(0.0,b.fuelLiters!!,1e-8)
    }
    @Test fun combinedCountersCannotSpendTheSameMovementTwice() {
        // Each separate counter could borrow one km of observed speed lead,
        // but together they would book six km on a two-km speed integral.
        val p=listOf(point(0,100.0,raw(ice=100,ev=100)).copy(speed=180.0),
            point(40_000,100.0,raw(ice=103,ev=103)).copy(speed=180.0),
            point(160_000,106.0,raw(ice=103,ev=103)).copy(speed=180.0))
        assertNull(PhevTripAnalysis.analyze(p,null)!!.evKm)
    }
    @Test fun combinedCountersUseLongArithmeticNearIntMaximum() {
        val p=listOf(point(0,100.0,raw(ice=Int.MAX_VALUE-5,ev=Int.MAX_VALUE-5)),
            point(60_000,101.0,raw(ice=Int.MAX_VALUE-5,ev=Int.MAX_VALUE-4),100.15))
        assertEquals(1.0,PhevTripAnalysis.analyze(p,null)!!.evKm!!,1e-8)
    }
    @Test fun skippedHvacEnergyIsExplicitlyPartialNotAFullTripRate() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100),100.0),
            point(60_000,101.0,raw(ice=100,ev=101),100.15).copy(speed=0.0),
            point(660_000,101.0,raw(ice=100,ev=101),100.45).copy(speed=0.0),
            point(720_000,102.0,raw(ice=100,ev=102),100.60))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(2.0,b.evKm!!,1e-8)
        assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        org.junit.Assert.assertTrue(b.evEnergyPartial)
    }
    @Test fun partialRateDoesNotAssumeHevModeMeansPureEv() {
        val p=listOf(point(0,100.0,raw(ice=100,ev=100,mode=3),100.0),
            point(60_000,101.0,raw(ice=100,ev=101,mode=3),100.15))
        val b=PhevTripAnalysis.analyze(p,null)!!
        assertEquals(1.0,b.evKm!!,1e-8); assertNull(b.evKwhPer100EvKm)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
    }


    @Test fun incompleteCounterContradictsNonzeroComplementInBothDirections() {
        for (missingEv in listOf(true, false)) {
            val p = (0..10).map { j ->
                val full = if (j == 0 || j >= 8) 100 + maxOf(0, j - 1) else null
                val partial = if (j in 1..7) 100 + j - 1 else null
                point(j * 60_000L, 100.0 + j, raw(mode=3, fuel=10.0 + j * 0.05,
                    ev=if (missingEv) partial else full, ice=if (missingEv) full else partial, flow=1.0))
            }
            val b = PhevTripAnalysis.analyze(p, null)!!
            assertNull(b.evKm); assertNull(b.iceKm)
            assertEquals(0.5, b.fuelLiters!!, 1e-8)
        }
    }

    @Test fun quantisedPartialCounterCanCorroborateNonzeroComplement() {
        val p = (0..10).map { j -> point(j * 60_000L, 100.0 + j,
            raw(mode=3, fuel=10.0 + j * 0.05, ice=100 + minOf(j, 8),
                ev=if (j in 7..9) 200 + j - 7 else null, flow=1.0)) }
        val b = PhevTripAnalysis.analyze(p, null)!!
        assertEquals(2.0, b.evKm!!, 1e-8); assertEquals(8.0, b.iceKm!!, 1e-8)
        org.junit.Assert.assertTrue(b.distanceEstimated)
    }

    @Test fun touchingChargeEndpointsDoesNotRemoveDriveOrPhysics() {
        val p = listOf(point(0,100.0,raw(ice=100,ev=200),100.0),
            point(60_000,101.0,raw(ice=100,ev=201),100.15).copy(speed=0.0),
            point(660_000,101.0,raw(ice=100,ev=201),90.0).copy(speed=0.0),
            point(720_000,102.0,raw(ice=100,ev=202),90.15))
        val b = PhevTripAnalysis.analyze(p,null,listOf(60_000L..660_000L))!!
        assertEquals(15.0,b.evKwhPer100EvKm!!,1e-8)
        org.junit.Assert.assertTrue(b.allElectricEvidence)
    }

    @Test fun movingChargeEndpointsDoNotQualifyForPhysicsOrEvRate() {
        val p = listOf(point(0,100.0,raw(ice=100,ev=200),100.0),
            point(60_000,101.0,raw(ice=100,ev=201),100.15),
            point(120_000,101.0,raw(ice=100,ev=201),100.25),
            point(180_000,102.0,raw(ice=100,ev=202),100.4))
        val b = PhevTripAnalysis.analyze(p,null,listOf(60_001L..119_999L))!!
        assertEquals(2.0,b.evKm!!,1e-8); assertNull(b.evKwhPer100EvKm)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
    }

    @Test fun invalidOdometerEndpointsRetainKnownFuelWithoutDistance() {
        for (bad in listOf(99.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1000.0)) {
            val p = listOf(point(0,100.0,raw(fuel=10.0,mode=3)),
                point(60_000,101.0,raw(fuel=10.05,mode=3)),
                point(120_000,bad,raw(fuel=10.10,mode=3)))
            val b = PhevTripAnalysis.analyze(p,null)!!
            assertEquals(0.10,b.fuelLiters!!,1e-8)
            assertNull(b.totalKm); assertNull(b.evKm); assertNull(b.iceKm)
            assertNull(b.evSharePct); assertNull(b.fuelLPer100TotalKm)
            assertNull(b.fuelLPer100IceKm); assertNull(b.evKwhPer100EvKm)
            org.junit.Assert.assertFalse(b.allElectricEvidence)
        }
    }
    @Test fun invalidInitialOdometerDoesNotInventDistanceOrFuel() {
        val p = listOf(point(0,Double.NaN,raw(fuel=10.0,mode=3)),
            point(60_000,101.0,raw(fuel=10.1,mode=3)))
        val b = PhevTripAnalysis.analyze(p,null)!!
        assertEquals(0.1,b.fuelLiters!!,1e-8); assertNull(b.totalKm)
        assertNull(PhevTripAnalysis.analyze(p.map { it.copy(rawJson=raw(fuel=10.0)) },null))
        assertNull(PhevTripAnalysis.analyze(p.reversed().mapIndexed { i, x ->
            x.copy(timestamp=i*60_000L) },null)) // fuel reset
    }
    @Test fun chargeOverlapCannotExemptHevOrUnknownSampleOutsideCharge() {
        for (mode in listOf(0,3,4,5)) {
            val p = listOf(point(0,100.0,raw(ice=100,ev=200),100.0),
                point(60_000,101.0,raw(ice=100,ev=201),100.15).copy(speed=0.0),
                point(180_000,101.0,raw(mode=mode,ice=100,ev=201),100.15).copy(speed=0.0),
                point(300_000,101.0,raw(ice=100,ev=201),100.15).copy(speed=0.0),
                point(360_000,102.0,raw(ice=100,ev=202),100.30))
            val b = PhevTripAnalysis.analyze(p,null,listOf(60_001L..61_001L,298_999L..299_999L))!!
            assertEquals(2.0,b.evKm!!,1e-8)
            org.junit.Assert.assertFalse(b.allElectricEvidence)
            org.junit.Assert.assertTrue(PhevTripAnalysis.analyze(p,null,listOf(60_000L..300_000L))!!.allElectricEvidence)
        }
    }
    @Test fun conflictingOdometerDuplicatesPreserveIndependentFuelRegardlessOfOrder() {
        val p = listOf(point(0,100.0,raw(fuel=10.0,mode=3)),
            point(60_000,101.0,raw(fuel=10.1,mode=3)),
            point(60_000,101.5,raw(fuel=10.1,mode=3)),
            point(120_000,102.0,raw(fuel=10.2,mode=3)))
        val b = PhevTripAnalysis.analyze(p,null)!!
        assertEquals(0.2,b.fuelLiters!!,1e-8)
        assertNull(b.totalKm); assertNull(b.iceKm); assertNull(b.evKm); assertNull(b.evSharePct)
        assertNull(b.fuelLPer100IceKm); assertNull(b.fuelLPer100TotalKm); assertNull(b.evKwhPer100EvKm)
        org.junit.Assert.assertFalse(b.allElectricEvidence)
        org.junit.Assert.assertTrue(b == PhevTripAnalysis.analyze(p.reversed(),null))
    }
    @Test fun conflictingDuplicatesNeverChooseBetweenDifferentFuelValues() {
        val p = listOf(point(0,100.0,raw(fuel=10.0)),
            point(60_000,101.0,raw(fuel=10.1)),
            point(60_000,101.5,raw(fuel=10.15)),
            point(120_000,102.0,raw(fuel=10.2)))
        assertNull(PhevTripAnalysis.analyze(p,null))
        assertNull(PhevTripAnalysis.analyze(p.reversed(),null))
    }
    @Test fun missingFuelInDuplicateDoesNotOverrideAnAgreeingObservation() {
        val p = listOf(point(0,100.0,raw(fuel=10.0)), point(0,100.5,"{}"),
            point(60_000,101.0,raw(fuel=10.1)),
            point(120_000,102.0,"{}"), point(120_000,102.5,raw(fuel=10.2)))
        val b = PhevTripAnalysis.analyze(p,null)!!
        assertEquals(0.2,b.fuelLiters!!,1e-8); assertNull(b.totalKm)
        org.junit.Assert.assertTrue(b == PhevTripAnalysis.analyze(p.reversed(),null))
    }
    @Test fun duplicateConflictDoesNotBypassFuelResetOrPlausibility() {
        for (middle in listOf(9.9,100.0,-1.0)) {
            val p = listOf(point(0,100.0,raw(fuel=10.0)),
                point(60_000,101.0,raw(fuel=middle)),
                point(60_000,101.5,raw(fuel=middle)),
                point(120_000,102.0,raw(fuel=10.2)))
            assertNull(PhevTripAnalysis.analyze(p,null))
            assertNull(PhevTripAnalysis.analyze(p.reversed(),null))
        }
    }
    @Test fun duplicateConflictWithoutFuelEndpointsOrPositiveFuelHasNoCard() {
        val p = listOf(point(0,100.0,"{}"),
            point(60_000,101.0,raw(fuel=10.1)), point(60_000,101.5,raw(fuel=10.1)),
            point(120_000,102.0,raw(fuel=10.2)))
        assertNull(PhevTripAnalysis.analyze(p,null))
        assertNull(PhevTripAnalysis.analyze(p.map { it.copy(rawJson=raw(fuel=10.0)) },null))
        assertNull(PhevTripAnalysis.analyze(p.drop(1).dropLast(1),null))
    }

}
