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

    @Test fun delayedEnergyAtModeBoundaryIsExcludedFromBothTerms() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15),
            s(61, 1.0, 100.35, 3), s(121, 2.0, 100.4, 3))
        assertEquals(15.0, EvSegmentEnergy.rate(p, 1.0)!!, 1e-8)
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

    @Test fun longStationaryGapSkipsEnergyAndRestartsBudget() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15).copy(speedKmh = 0.0),
            s(600, 1.0, 5.0).copy(speedKmh = 0.0), s(660, 2.0, 5.15))
        assertEquals(15.0, EvSegmentEnergy.rate(p, 2.0)!!, 1e-8)
    }
    @Test fun staleOdometerWithMovingSpeedIsNotStationaryGap() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15).copy(speedKmh = 50.0),
            s(600, 1.0, 100.2).copy(speedKmh = 0.0), s(660, 2.0, 100.35))
        assertNull(EvSegmentEnergy.rate(p, 2.0))
    }
    @Test fun transitionDistanceAndEnergyAreBothExcluded() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15),
            s(61, 1.05, 100.25, 3), s(121, 2.05, 100.40, 3))
        assertEquals(15.0, EvSegmentEnergy.rate(p, 1.05)!!, 1e-8)
        assertNull(EvSegmentEnergy.rate(p, 1.2))
    }
    @Test fun isolatedSpikeDoesNotPoisonRemainingEvRate() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15), s(61, 20.0, 100.16),
            s(62, 1.05, 100.17), s(122, 2.05, 100.32))
        assertEquals(15.0, EvSegmentEnergy.rate(p, 2.05)!!, 1e-8)
    }
    @Test fun isolatedBackwardSampleDoesNotPoisonRemainingEvRate() {
        val p = listOf(s(0, 10.0, 100.0), s(60, 11.0, 100.15), s(61, 9.0, 100.16),
            s(62, 11.05, 100.17), s(122, 12.05, 100.32))
        assertEquals(15.0, EvSegmentEnergy.rate(p, 2.05)!!, 1e-8)
    }
    @Test fun largeUnknownDistanceStillFailsCoverage() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15), s(61, 20.0, 100.16),
            s(62, 3.0, 100.17), s(122, 4.0, 100.32))
        assertNull(EvSegmentEnergy.rate(p, 4.0))
    }
    @Test fun odometerCanCatchUpAfterPlateauButNotRepeatedlySpendCredit() {
        val p = (0..20).map { sec -> s(sec, if (sec < 20) 0.0 else 0.8, 100.0 + sec * 0.006) }
        assertEquals(15.0, EvSegmentEnergy.rate(p, 0.8)!!, 1e-8)
        val repeated = (0..20).map { sec -> s(sec, sec * 0.8, 100.0 + sec * 0.12) }
        assertNull(EvSegmentEnergy.rate(repeated, 16.0))
    }
    @Test fun longStationaryGapWithoutSpeedEvidenceRemainsUnknown() {
        val p = listOf(s(0, 0.0, 100.0), s(60, 1.0, 100.15), s(600, 1.0, 100.15), s(660, 2.0, 100.30))
        assertNull(EvSegmentEnergy.rate(p, 2.0))
    }

    @Test fun partialFlagIncludesDelayedEnergyAtZeroDistanceTransition() {
        val p = listOf(s(0,0.0,100.0),s(60,1.0,100.15),
            s(61,1.0,100.25,3),s(121,2.0,100.40,3))
        val e=EvSegmentEnergy.estimate(p,1.0)!!
        assertEquals(15.0,e.rate,1e-8); org.junit.Assert.assertTrue(e.partial)
    }
    @Test fun cleanModeTransitionStillHasUncertainCounterAttribution() {
        val p = listOf(s(0,0.0,100.0),s(60,1.0,100.15),
            s(61,1.0,100.15,3),s(121,2.0,100.40,3))
        val e=EvSegmentEnergy.estimate(p,1.0)!!
        assertEquals(15.0,e.rate,1e-8); org.junit.Assert.assertTrue(e.partial)
    }
    @Test fun knownStationaryChargingDoesNotMarkEvRatePartial() {
        val p=listOf(s(0,0.0,100.0),s(60,1.0,100.15).copy(speedKmh=0.0),
            s(61,1.0,100.15,charging=true).copy(speedKmh=0.0),s(600,1.0,5.0,charging=true).copy(speedKmh=0.0),
            s(601,1.0,5.0).copy(speedKmh=0.0),s(661,2.0,5.15))
        val e=EvSegmentEnergy.estimate(p,2.0)!!
        assertEquals(15.0,e.rate,1e-8); org.junit.Assert.assertFalse(e.partial)
    }
    @Test fun unobservedEvDistanceWithinCoverageLimitIsMarkedPartial() {
        val p=listOf(s(0,0.0,100.0),s(60,1.0,100.15),
            s(61,1.0,100.15,3),s(121,2.0,100.30,3))
        val e=EvSegmentEnergy.estimate(p,1.05)!!
        assertEquals(15.0,e.rate,1e-8); org.junit.Assert.assertTrue(e.partial)
    }
    @Test fun negativeObservedEvRatePreservesPartialFlag() {
        val p=listOf(s(0,0.0,100.0),s(60,1.0,99.9,regen=true).copy(speedKmh=0.0),
            s(600,1.0,100.2).copy(speedKmh=0.0),s(660,2.0,100.1,regen=true))
        val e=EvSegmentEnergy.estimate(p,2.0)!!
        assertEquals(-10.0,e.rate,1e-8); org.junit.Assert.assertTrue(e.partial)
    }


    @Test fun explicitChargeBoundaryAllowsRawChargingAtStationaryEdge() {
        val p = listOf(s(0,0.0,100.0),s(60,1.0,100.15,charging=true).copy(speedKmh=0.0),
            s(660,1.0,90.0,charging=true).copy(speedKmh=0.0),s(720,2.0,90.15))
        val e = EvSegmentEnergy.estimate(p,2.0,listOf(60_000L..660_000L))!!
        assertEquals(15.0,e.rate,1e-8); org.junit.Assert.assertFalse(e.partial)
    }

    @Test fun partialChargeOverlapMarksEnergyAsPartial() {
        val p = listOf(s(0,0.0,100.0),s(60,1.0,100.15).copy(speedKmh=0.0),
            s(120,1.0,100.25).copy(speedKmh=0.0),s(180,2.0,100.4))
        val e = EvSegmentEnergy.estimate(p,2.0,listOf(61_000L..119_000L))!!
        assertEquals(15.0,e.rate,1e-8); org.junit.Assert.assertTrue(e.partial)
    }

    @Test fun rawChargingSpeedContradictionRejectsRate() {
        val p = listOf(s(0,0.0,100.0),s(60,1.0,100.15,charging=true).copy(speedKmh=50.0),
            s(660,1.0,90.0,charging=true).copy(speedKmh=0.0),s(720,2.0,90.15))
        assertNull(EvSegmentEnergy.estimate(p,2.0,listOf(60_000L..660_000L)))
    }

    @Test fun zeroDurationChargeDoesNotExcludeValidPair() {
        val p=listOf(s(0,0.0,100.0),s(60,1.0,100.15))
        assertEquals(15.0,EvSegmentEnergy.rate(p,1.0,listOf(30_000L..30_000L))!!,1e-8)
    }

    @Test fun hevToEvWithLateEnergyIsAlwaysMarkedPartial() {
        val p=listOf(s(0,0.0,100.0,3),s(60,1.0,100.1,3),s(61,1.0,100.1),
            s(121,2.0,100.35),s(181,3.0,100.5))
        val e=EvSegmentEnergy.estimate(p,2.0)!!
        assertEquals(20.0,e.rate,1e-8); org.junit.Assert.assertTrue(e.partial)
    }

    @Test fun delayedOdometerCrossingModeBoundaryHasNoReliableDenominator() {
        val p=(0..10).map { s(it*40,minOf(it,9).toDouble(),100.0+it*0.15) }.toMutableList()
        p+=s(401,10.0,101.5,3); p+=s(441,11.0,101.6,3)
        assertNull(EvSegmentEnergy.estimate(p,10.0))
    }
}
