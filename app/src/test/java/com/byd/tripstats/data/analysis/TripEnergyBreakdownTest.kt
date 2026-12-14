package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.config.CarCatalog
import com.byd.tripstats.data.config.CarConfig
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEnergyBreakdownTest {

    /**
     * Two points, 1-hour interval, 100 m climb with Atto 3 kerb mass.
     *  - Climb energy: 1825 × 9.80665 × 100 / 3_600_000 ≈ 0.497 kWh
     *  - Rolling resistance and aero are also computed (car has mass and CdA)
     *  - Total consumed = 6.0 kWh (discharge delta)
     */
    @Test
    fun calculatesGradientRollingAndAero() {
        val car = CarCatalog.BYD_ATTO_3
        val points = listOf(
            point(timestamp = 0L,           altitude = 100.0, speed = 60.0, totalDischarge = 10.0),
            point(timestamp = 3_600_000L,   altitude = 200.0, speed = 60.0, totalDischarge = 16.0)
        )

        val breakdown = calculateTripEnergyBreakdown(dataPoints = points, carConfig = car)

        assertNotNull(breakdown)
        breakdown!!

        assertEquals(6.0, breakdown.totalConsumedKwh, 0.0001)
        assertTrue(breakdown.hasGradientEstimate)
        assertTrue(breakdown.hasPhysicsBreakdown)
        assertTrue(breakdown.hasAeroEstimate)

        // Climb: m × g × Δh / J_per_kWh / η = 1825 × 9.80665 × 100 / 3_600_000 / 0.88 ≈ 0.565 kWh
        assertEquals(0.5650, breakdown.climbKwh, 0.001)
        assertEquals(0.0, breakdown.descentKwh, 0.0001)
        assertEquals(0.5650, breakdown.netGradientKwh, 0.001)

        // Rolling resistance should be positive (car has mass and non-zero distance)
        assertTrue(breakdown.rollingResistanceKwh > 0.0)
        // Aero should be positive (car has CdA and speed > 0)
        assertTrue(breakdown.aeroDragKwh > 0.0)
        // Drivetrain losses are non-negative (kinetic term removed — OBD speed noise)
        assertTrue(breakdown.drivetrainLossesKwh >= 0.0)
    }

    /**
     * No car config → physics breakdown unavailable; breakdown still returns
     * total consumed from the discharge delta.
     */
    @Test
    fun returnsConsumedWithoutPhysicsWhenNoCarConfig() {
        val points = listOf(
            point(timestamp = 0L,         altitude = 100.0, totalDischarge = 10.0),
            point(timestamp = 1_800_000L, altitude =  95.0, totalDischarge = 12.0)
        )

        val breakdown = calculateTripEnergyBreakdown(dataPoints = points, carConfig = null)

        assertNotNull(breakdown)
        breakdown!!

        assertEquals(2.0, breakdown.totalConsumedKwh, 0.0001)
        assertFalse(breakdown.hasPhysicsBreakdown)
        assertFalse(breakdown.hasGradientEstimate)
        assertFalse(breakdown.hasAeroEstimate)
        assertEquals(0.0, breakdown.rollingResistanceKwh, 0.0001)
        assertEquals(0.0, breakdown.aeroDragKwh, 0.0001)
        assertEquals(0.0, breakdown.climbKwh, 0.0001)
    }

    /**
     * Flat trip with known mass → rolling resistance should match
     * Crr × m × g × distance, and drivetrain losses absorb the rest.
     */
    @Test
    fun rollingResistanceMatchesFormula() {
        val car = CarCatalog.BYD_SEAL_DYNAMIC_RWD  // mass 2045 kg
        val speedKmh = 80.0
        val durationHours = 1.0
        val distanceM = speedKmh / 3.6 * durationHours * 3600.0  // 80 000 m

        val points = listOf(
            point(timestamp = 0L,                              altitude = 50.0, speed = speedKmh, totalDischarge = 0.0),
            point(timestamp = (durationHours * 3_600_000).toLong(), altitude = 50.0, speed = speedKmh, totalDischarge = 15.0)
        )

        val breakdown = calculateTripEnergyBreakdown(dataPoints = points, carConfig = car)!!

        // Crr=0.0074, η=0.88 — must match TripEnergyBreakdown constants
        val expectedRollingJ = 0.0074 * 2045.0 * 9.80665 * distanceM
        val expectedRollingKwh = expectedRollingJ / 3_600_000.0 / 0.88
        assertEquals(expectedRollingKwh, breakdown.rollingResistanceKwh, 0.001)
    }

    // ── Height: the last good reading, a plausible grade, no fix = 0 ─────────

    private val seal = CarCatalog.BYD_SEAL_DYNAMIC_RWD
    private val eta = 0.88

    /** Battery kWh of lifting [car] by [riseM], m·g·Δh ÷ η. */
    private fun liftKwh(riseM: Double, car: CarConfig = seal) =
        car.estimatedKerbMassKg!! * 9.80665 * riseM / 3_600_000.0 / eta

    /** Points at [speedKmh], each [stepKm] further along (as long apart as that takes), at the given heights. */
    private fun drive(vararg altitudes: Double, stepKm: Double = 0.2, speedKmh: Double = 72.0, totalKwh: Double = 5.0) =
        altitudes.mapIndexed { i, alt ->
            point(
                timestamp = (i * stepKm / speedKmh * 3_600_000.0).toLong(), altitude = alt, speed = speedKmh,
                odometer = 1000.0 + i * stepKm, totalDischarge = totalKwh * i / (altitudes.size - 1)
            )
        }

    /** Rolling resistance for [distanceM] on [car], Crr × m × g × d ÷ η. */
    private fun rollingKwh(distanceM: Double, car: CarConfig = seal) =
        0.0074 * car.estimatedKerbMassKg!! * 9.80665 * distanceM / 3_600_000.0 / eta

    /** Drag at a steady [speedKmh] over [distanceM] on [car], ½ρ·CdA·v²·d ÷ η. */
    private fun aeroKwh(speedKmh: Double, distanceM: Double, car: CarConfig = seal): Double {
        val v = speedKmh / 3.6
        return 0.5 * 1.225 * car.cdA!! * v * v * distanceM / 3_600_000.0 / eta
    }

    // ── Distance: speed × time shares out the odometer's total ────────────────

    /**
     * Points a second apart at 72 km/h (20 m each) with the odometer moving in 0.1 km counts, as the
     * car stores it. The odometer's change where it ticked, speed × time where it didn't, counted
     * each count's 100 m on top of the 20 m steps before it: 1.8 km for 1 km driven.
     */
    @Test
    fun distanceAddsUpToTheOdometerNotTwice() {
        val points = (0..50).map { i ->
            point(
                timestamp = i * 1_000L, altitude = 100.0, speed = 72.0,
                odometer = 1000.0 + Math.floor(i * 0.02 * 10.0 + 1e-9) / 10.0,
                totalDischarge = 0.2 * i / 50
            )
        }
        val b = calculateTripEnergyBreakdown(points, seal)!!

        assertEquals(rollingKwh(1000.0), b.rollingResistanceKwh, 1e-6)
        assertEquals(aeroKwh(72.0, 1000.0), b.aeroDragKwh, 1e-6)
    }

    /** A speed reading 7 % over what the odometer covers is taken as the speedometer's error: drag uses the true speed. */
    @Test
    fun speedReadingHighIsCorrectedForDrag() {
        val points = listOf(
            point(timestamp = 0L,          altitude = 50.0, speed = 107.0, odometer = 1000.0, totalDischarge = 0.0),
            point(timestamp = 30_000L,     altitude = 50.0, speed = 107.0, odometer = 1000.0 + 107.0 / 120.0 / 1.07, totalDischarge = 0.2),
        )
        // 30 s apart, so not a gap; speed × time 0.892 km, odometer 0.833 km
        val b = calculateTripEnergyBreakdown(points, seal)!!

        val odometerM = 107.0 / 120.0 / 1.07 * 1000.0
        assertEquals(rollingKwh(odometerM), b.rollingResistanceKwh, 1e-6)
        assertEquals(aeroKwh(100.0, odometerM), b.aeroDragKwh, 1e-6)
    }

    /** A pair minutes apart is a gap in the recording: its distance is the odometer's, and it doesn't skew the rest. */
    @Test
    fun recordingGapTakesTheOdometer() {
        val points = listOf(
            point(timestamp = 0L,       altitude = 50.0, speed = 72.0, odometer = 1000.0, totalDischarge = 0.0),
            point(timestamp = 10_000L,  altitude = 50.0, speed = 72.0, odometer = 1000.2, totalDischarge = 0.1),
            // 5 minutes without a point, 4 km on the odometer
            point(timestamp = 310_000L, altitude = 50.0, speed = 72.0, odometer = 1004.2, totalDischarge = 0.8),
            point(timestamp = 320_000L, altitude = 50.0, speed = 72.0, odometer = 1004.4, totalDischarge = 0.9),
        )
        val b = calculateTripEnergyBreakdown(points, seal)!!

        assertEquals(rollingKwh(4400.0), b.rollingResistanceKwh, 1e-6)
    }

    /** No speed readings: the odometer's own changes give the distance. */
    @Test
    fun withoutSpeedTheOdometerGivesTheDistance() {
        val points = (0..10).map { i ->
            point(timestamp = i * 10_000L, altitude = 50.0, speed = 0.0, odometer = 1000.0 + i * 0.2, totalDischarge = 0.04 * i)
        }
        val b = calculateTripEnergyBreakdown(points, seal)!!

        assertEquals(rollingKwh(2000.0), b.rollingResistanceKwh, 1e-6)
        assertEquals(0.0, b.aeroDragKwh, 0.0)
    }

    /** A missing fix is stored as 0: it was a drop to sea level and a climb back. */
    @Test
    fun missingFixIsPassedOver() {
        val b = calculateTripEnergyBreakdown(drive(300.0, 0.0, 300.0, 0.0, 300.0), seal)!!

        assertEquals(0.0, b.climbKwh, 1e-9)
        assertEquals(0.0, b.descentKwh, 1e-9)
        assertTrue(b.hasGradientEstimate)
    }

    /** A GPS jump up and back cancels: it is measured from the last good reading, the same factor both ways. */
    @Test
    fun outAndBackNetsToZero() {
        val b = calculateTripEnergyBreakdown(drive(100.0, 120.0, 100.0, 160.0, 100.0, stepKm = 1.0), seal)!!

        assertEquals(liftKwh(80.0), b.climbKwh, 1e-6)
        assertEquals(liftKwh(80.0), b.descentKwh, 1e-6)
        assertEquals(0.0, b.netGradientKwh, 1e-9)
    }

    /** A step's rise is held to 15 % of the distance since the last good reading. */
    @Test
    fun riseHeldToFifteenPercentGrade() {
        // 54.8 m over 100 m of road (luads' Sealion 7 logged that over 94 m)
        val b = calculateTripEnergyBreakdown(drive(100.0, 154.8, stepKm = 0.1), seal)!!

        assertEquals(liftKwh(15.0), b.climbKwh, 1e-6)
    }

    /** Readings taken standing still aren't measured: a GPS that wanders at a stop and comes back counts nothing. */
    @Test
    fun standingReadingsAreNotMeasured() {
        val points = listOf(
            point(timestamp = 0L,      altitude = 100.0, speed = 0.0,  odometer = 1000.0, totalDischarge = 0.0),
            point(timestamp = 30_000L, altitude = 130.0, speed = 0.0,  odometer = 1000.0, totalDischarge = 0.1),
            point(timestamp = 60_000L, altitude = 100.0, speed = 0.0,  odometer = 1000.0, totalDischarge = 0.1),
            point(timestamp = 70_000L, altitude = 100.0, speed = 60.0, odometer = 1000.2, totalDischarge = 0.2),
        )
        val b = calculateTripEnergyBreakdown(points, seal)!!

        assertEquals(0.0, b.climbKwh, 1e-9)
        assertEquals(0.0, b.descentKwh, 1e-9)
        assertTrue(b.hasGradientEstimate)
    }

    /**
     * Points 20 m apart, as stored when they come every second or two: a 6 % climb with ±4 m of GPS
     * jitter. Held to 15 % of each 20 m pair (3 m), the jitter's ups and downs were both clipped and
     * the climb came out flat; measured every 100 m, the 60 m it gained all count.
     */
    @Test
    fun denseNoisyClimbKeepsItsHeight() {
        val altitudes = DoubleArray(51) { 100.0 + it * 1.2 + if (it % 2 == 0) -4.0 else 4.0 }
        val b = calculateTripEnergyBreakdown(drive(*altitudes, stepKm = 0.02, speedKmh = 40.0), seal)!!

        assertEquals(liftKwh(altitudes.last() - altitudes.first()), b.netGradientKwh, 1e-6)
    }

    /** A gentle grade in dense points is 0.3 m a step: every step counts, none falls under a cut-off. */
    @Test
    fun gentleStepsAddUp() {
        val altitudes = DoubleArray(51) { 100.0 + it * 0.3 }   // 1.5 % over 50 × 20 m
        val b = calculateTripEnergyBreakdown(drive(*altitudes, stepKm = 0.02, speedKmh = 30.0), seal)!!

        assertEquals(liftKwh(15.0), b.climbKwh, 1e-6)
        assertEquals(0.0, b.descentKwh, 1e-9)
    }

    /**
     * A net-downhill trip: the descent is credited m·g·Δh ÷ η, and the residual is what the
     * battery spent beyond what gravity gave, so the rows add up to the total.
     */
    @Test
    fun downhillTripCountsTheDescentAsACredit() {
        val b = calculateTripEnergyBreakdown(
            drive(300.0, 250.0, 200.0, 150.0, 100.0, stepKm = 5.0, speedKmh = 60.0, totalKwh = 2.0), seal
        )!!

        assertEquals(liftKwh(200.0), b.descentKwh, 1e-6)
        assertEquals(-liftKwh(200.0), b.netGradientKwh, 1e-6)
        assertEquals(1.0, b.displayScale, 0.0)
        assertEquals(
            2.0 - b.rollingResistanceKwh - b.aeroDragKwh - b.netGradientKwh,
            b.drivetrainLossesKwh, 1e-9
        )
        assertTrue(b.drivetrainLossesKwh > 2.0 - b.rollingResistanceKwh - b.aeroDragKwh)
    }

    /** A model that claims more than was used is scaled to the total; the residual is then 0. */
    @Test
    fun displayScaleFitsTheRowsToTheTotal() {
        val b = calculateTripEnergyBreakdown(
            drive(100.0, 200.0, 300.0, 400.0, stepKm = 3.0, totalKwh = 1.0), seal
        )!!

        assertTrue(b.displayScale < 1.0)
        assertEquals(1.0, b.modelledKwh * b.displayScale, 1e-9)
        assertEquals(0.0, b.drivetrainLossesKwh, 0.0)
    }

    // ── Plug-in hybrids: all-electric trips only ──────────────────────────────

    private val phev = CarCatalog.BYD_SEAL_U_DM_I

    private fun phevTrip(iceKm: Double, fuelLiters: Double) = PhevTripBreakdown(
        totalKm = 10.0, iceKm = iceKm, evKm = 10.0 - iceKm, evSharePct = (10.0 - iceKm) * 10.0,
        fuelLiters = fuelLiters, fuelLPer100IceKm = null, fuelLPer100TotalKm = null, evKwhPer100EvKm = null,
        allElectricEvidence = iceKm == 0.0 && fuelLiters == 0.0
    )

    @Test
    fun phevAllElectricTripIsBrokenDown() {
        val b = calculateTripEnergyBreakdown(
            drive(100.0, 110.0, 120.0), phev, phevTrip = phevTrip(iceKm = 0.0, fuelLiters = 0.0)
        )!!

        assertFalse(b.excludedAsHybrid)
        assertTrue(b.hasPhysicsBreakdown)
        assertTrue(b.rollingResistanceKwh > 0.0)
        assertEquals(liftKwh(20.0, phev), b.climbKwh, 1e-6)
    }

    @Test
    fun phevTripWithTheEngineRunningGetsTheTotalOnly() {
        listOf(phevTrip(iceKm = 4.0, fuelLiters = 0.3), phevTrip(iceKm = 0.0, fuelLiters = 0.1)).forEach { trip ->
            val b = calculateTripEnergyBreakdown(drive(100.0, 110.0, 120.0, totalKwh = 1.5), phev, phevTrip = trip)!!

            assertTrue(b.excludedAsHybrid)
            assertFalse(b.hasPhysicsBreakdown)
            assertFalse(b.hasGradientEstimate)
            assertFalse(b.hasAeroEstimate)
            assertEquals(1.5, b.totalConsumedKwh, 1e-9)
            assertEquals(0.0, b.rollingResistanceKwh + b.aeroDragKwh + b.climbKwh, 0.0)
        }
    }

    /** No PHEV analysis (no fuel or engine counters recorded): it can't be shown all-electric. */
    @Test
    fun phevTripWithoutCountersGetsTheTotalOnly() {
        val b = calculateTripEnergyBreakdown(drive(100.0, 110.0, 120.0), phev, phevTrip = null)!!

        assertTrue(b.excludedAsHybrid)
        assertFalse(b.hasPhysicsBreakdown)
    }

    @Test
    fun unknownPhevDistanceOrFuelCannotProveAllElectricTrip() {
        val base = phevTrip(iceKm = 0.0, fuelLiters = 0.0)
        listOf(base.copy(iceKm = null, evKm = null, evSharePct = null), base.copy(fuelLiters = null), base.copy(allElectricEvidence = false)).forEach { trip ->
            val b = calculateTripEnergyBreakdown(drive(100.0, 110.0, 120.0), phev, phevTrip = trip)!!
            assertTrue(b.excludedAsHybrid)
            assertFalse(b.hasPhysicsBreakdown)
        }
    }

    @Test
    fun bevIsNeverExcludedAsHybrid() {
        val b = calculateTripEnergyBreakdown(drive(100.0, 110.0, 120.0), seal, phevTrip = null)!!

        assertFalse(b.excludedAsHybrid)
        assertTrue(b.hasPhysicsBreakdown)
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private fun point(
        timestamp: Long,
        altitude: Double,
        speed: Double = 0.0,
        odometer: Double = 0.0,
        totalDischarge: Double,
    ) = TripDataPointEntity(
        tripId         = 1,
        timestamp      = timestamp,
        latitude       = 0.0,
        longitude      = 0.0,
        altitude       = altitude,
        speed          = speed,
        power          = 0.0,
        soc            = 50.0,
        odometer       = odometer,
        batteryTemp    = 0.0,
        totalDischarge = totalDischarge,
        gear           = "D",
        isRegenerating = false,
        rawJson        = "{}"
    )
}
