package com.byd.tripstats.data.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EvSegmentEnergyTest {
    private fun s(sec: Int, km: Double, kwh: Double, mode: Int = 1,
                  fuelRate: Double? = 0.0, charging: Boolean = false,
                  regen: Boolean = false, fuelTotal: Double? = 10.0, ice: Int? = 500) =
        EvSegmentEnergy.Sample(sec * 1000L, km, kwh, mode, fuelRate, fuelTotal, ice,
            charging, if (regen) -10.0 else 10.0, regen)

    @Test fun mixedTripUsesOnlyMatchedEvEnergy() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15),
            s(61, 1.0, 100.15, 3), s(121, 2.0, 100.18, 3))
        assertEquals(15.0, EvSegmentEnergy.rate(p, 1.0)!!, 0.0001)
    }
    @Test fun regenerationReducesNetEnergy() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.3), s(120, 2.0, 100.2, regen = true),
            s(121, 2.0, 100.2, 3), s(181, 3.0, 100.5, 3))
        assertEquals(10.0, EvSegmentEnergy.rate(p, 2.0)!!, 0.0001)
    }
    @Test fun zeroStartWithoutValidityIsUnknown() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 0.0), s(60, 1.0, 0.15)), 1.0))
    }
    @Test fun pureEvNegativeNetEnergy() {
        assertEquals(-10.0, EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0, regen = true),
            s(60, 1.0, 0.9, regen = true)), 1.0)!!, 0.0001)
    }
    @Test fun pureEvZeroNetEnergy() {
        assertEquals(0.0, EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0), s(60, 1.0, 1.2),
            s(120, 2.0, 1.0, regen = true)), 2.0)!!, 0.0001)
    }
    @Test fun sparseHistoryIsUnknown() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 100.0), s(600, 10.0, 101.5)), 10.0))
    }
    @Test fun fuelFlowRejectsEvLabel() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15, fuelRate = 1.0)), 1.0))
    }
    @Test fun smallResetWithoutRegenIsUnknown() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 0.3), s(60, 1.0, 0.1)), 1.0))
    }
    @Test fun dropToZeroAmbiguousEvenWithRegen() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 0.3), s(60, 1.0, 0.0, regen = true)), 1.0))
    }
    @Test fun flatCounterUnknown() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.0)), 1.0))
    }
    @Test fun unknownModeAndChargingAreExcluded() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15, 0)), 1.0))
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15, charging = true)), 1.0))
    }
    @Test fun inadequateDistanceCoverageIsUnknown() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15),
            s(61, 1.0, 100.15, 3), s(121, 2.0, 100.18, 3)), 1.5))
    }
    @Test fun ambiguousStationaryTimeRejectsResult() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0), s(60, 1.0, 1.15),
            s(120, 1.0, 1.2, mode = 0)), 1.0))
    }
    @Test fun noFuelEvidenceIsUnknown() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0, fuelTotal = null, ice = null),
            s(60, 1.0, 1.15, fuelTotal = null, ice = null)), 1.0))
    }
    @Test fun fuelCounterChangeRejectsEvPair() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0), s(60, 1.0, 1.15, fuelTotal = 10.01)), 1.0))
    }
    @Test fun duplicateTimestampRejected() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0), s(0, 1.0, 1.15)), 1.0))
    }
    @Test fun impossibleOdometerOrEnergyRejected() {
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0), s(1, 1.0, 1.15)), 1.0))
        assertNull(EvSegmentEnergy.rate(listOf(s(0, 0.0, 1.0), s(60, 1.0, 50.0)), 1.0))
    }
    @Test fun exactDuplicateDoesNotInvalidateObservedEnergy() {
        val a = s(0, 0.0, 100.0)
        val b = s(60, 1.0, 100.15)
        val c = s(120, 2.0, 100.30)
        assertEquals(15.0, EvSegmentEnergy.rate(listOf(a, a, b, b, c, c), 2.0)!!, 1e-8)
    }
    @Test fun conflictingDuplicateEnergyRemainsUnknown() {
        val a = s(0, 0.0, 100.0)
        val b = s(60, 1.0, 100.15)
        val c = s(120, 2.0, 100.30)
        assertNull(EvSegmentEnergy.rate(listOf(a, b, b.copy(totalDischarge = 100.20), c), 2.0))
    }

    @Test fun delayedEnergyAtModeBoundaryIsUnknown() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15),
            s(61, 1.0, 100.35, 3), s(121, 2.0, 100.4, 3))
        assertNull(EvSegmentEnergy.rate(p, 1.0))
    }

    @Test fun delayedEnergyBatchAfterPlateauIsAccepted() {
        val p = (0..20).map { sec -> s(sec, sec * 0.05,
            if (sec == 20) 100.4 else 100.0) }
        assertEquals(40.0, EvSegmentEnergy.rate(p, 1.0)!!, 1e-8)
    }
    @Test fun repeatedEnergyTicksCannotReuseQuantisationAllowance() {
        val p = (0..20).map { sec -> s(sec, sec * 0.05, 100.0 + sec * 0.2) }
        assertNull(EvSegmentEnergy.rate(p, 1.0))
    }
    @Test fun stationaryEnergyCountsDuringObservedEv() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.1),
            s(120, 1.0, 100.2))
        assertEquals(20.0, EvSegmentEnergy.rate(p, 1.0)!!, 1e-8)
    }
    @Test fun energyBudgetDoesNotBorrowFromHevIntervals() {
        val p = listOf(s(0, 0.0, 100.0, 3), s(60, 1.0, 100.0, 3),
            s(61, 1.0, 100.0), s(62, 1.05, 100.4), s(82, 2.0, 100.4))
        assertNull(EvSegmentEnergy.rate(p, 1.0))
    }
    @Test fun quantisedEnergyAtOneHertzIsAccepted() {
        val p = (0..40).map { sec -> s(sec, sec * 0.025, 100.0 + (sec / 20) * 0.1) }
        assertEquals(20.0, EvSegmentEnergy.rate(p, 1.0)!!, 1e-8)
    }
}
