package com.byd.tripstats.data.analysis

import kotlin.math.abs

/** Conservative estimate of net battery energy on observed EV-mode intervals.
 *  Not a proof that the ICE was off: the SDK counters and power are sampled.
 *  Never substitutes the whole-trip energy or extrapolates missing EV energy.
 */
internal object EvSegmentEnergy {
    data class Sample(
        val timestamp: Long,
        val odometer: Double,
        val totalDischarge: Double,
        val mode: Int,
        val fuelRate: Double?,
        val fuelTotal: Double?,
        val iceMileage: Int?,
        val charging: Boolean,
        val powerKw: Double,
        val regenerating: Boolean,
    )

    private const val MAX_GAP_MS = 60_000L
    private const val MAX_SPEED_KMH = 300.0
    private const val MAX_ABS_POWER_KW = 500.0
    private const val ODO_TOLERANCE_KM = 0.2
    private const val ENERGY_TOLERANCE_KWH = 0.2
    private const val ENERGY_DEFERRED_KWH = 0.5
    private const val MIN_COVERAGE = 0.90

    private fun validFuelRate(s: Sample) = s.fuelRate == null ||
        (s.fuelRate.isFinite() && s.fuelRate == 0.0)

    private fun evMode(s: Sample) = s.mode in 1..2 && !s.charging && validFuelRate(s)
    private fun otherMode(s: Sample) = s.mode in 3..5 || s.charging ||
        (s.fuelRate?.let { it.isFinite() && it > 0.0 } == true)

    private fun evPair(a: Sample, b: Sample): Boolean {
        if (!evMode(a) || !evMode(b)) return false
        val fuelStable = a.fuelTotal != null && b.fuelTotal != null &&
            a.fuelTotal.isFinite() && b.fuelTotal.isFinite() &&
            a.fuelTotal >= 0.0 && b.fuelTotal >= 0.0 && a.fuelTotal == b.fuelTotal
        val iceStable = a.iceMileage != null && b.iceMileage != null &&
            a.iceMileage >= 0 && b.iceMileage >= 0 && a.iceMileage == b.iceMileage
        // Missing counters are not evidence of zero fuel use. Any available
        // contradictory or invalid counter rejects the pair.
        if (a.fuelTotal != null && (!a.fuelTotal.isFinite() || a.fuelTotal < 0.0) ||
            b.fuelTotal != null && (!b.fuelTotal.isFinite() || b.fuelTotal < 0.0) ||
            a.iceMileage?.let { it < 0 } == true || b.iceMileage?.let { it < 0 } == true) return false
        if (a.fuelTotal != null && b.fuelTotal != null && !fuelStable ||
            a.iceMileage != null && b.iceMileage != null && !iceStable) return false
        return fuelStable || (iceStable && a.fuelRate == 0.0 && b.fuelRate == 0.0)
    }

    private fun regenEvidence(s: Sample) = s.regenerating ||
        (s.powerKw.isFinite() && s.powerKw < -1.0)

    fun rate(samples: List<Sample>, evKm: Double, chargingIntervals: List<LongRange> = emptyList()): Double? {
        if (samples.size < 2 || !evKm.isFinite() || evKm < 0.5) return null
        var km = 0.0
        var netKwh = 0.0
        var observedMs = 0.0
        var ambiguousMs = 0.0
        var counterMoved = false
        val odoBudget = CounterDeltaBudget(MAX_SPEED_KMH, ODO_TOLERANCE_KM, ODO_TOLERANCE_KM)
        fun newEnergyBudget() = CounterDeltaBudget(MAX_ABS_POWER_KW,
            ENERGY_TOLERANCE_KWH, ENERGY_DEFERRED_KWH)
        var energyBudget = newEnergyBudget()
        for ((a, b) in samples.zipWithNext()) {
            // Identical repeated samples add neither time nor energy. Conflicting
            // samples at one timestamp still fail the interval validation below.
            if (a == b) continue
            val dt = b.timestamp - a.timestamp
            if (dt <= 0L) return null
            val distance = b.odometer - a.odometer
            if (!a.odometer.isFinite() || !b.odometer.isFinite() ||
                a.odometer < 0.0 || b.odometer < 0.0 || distance < 0.0) return null
            if (!odoBudget.accept(distance, dt)) return null
            // Explicit charging stops are not driving. A moving boundary interval
            // cannot be partitioned reliably; keep the EV rate unknown in that case.
            if (a.charging || b.charging || chargingIntervals.any {
                    a.timestamp <= it.last && b.timestamp >= it.first
                }) {
                if (distance != 0.0) return null
                energyBudget = newEnergyBudget()
                continue
            }
            // Never bridge a possible off/on counter reset or hidden EV use.
            if (dt > MAX_GAP_MS) return null
            if (!evPair(a, b)) {
                // Do not borrow allowance from HEV/unknown intervals.
                energyBudget = newEnergyBudget()
                // HEV mode is not proof of ICE activity. Exclude these samples
                // and check the independently estimated EV km below. Unknown
                // intervals and EV/HEV boundaries count against time coverage.
                if (!(otherMode(a) && otherMode(b))) {
                    // Energy changed over an unassignable boundary.
                    if (a.totalDischarge != b.totalDischarge) return null
                    ambiguousMs += dt
                }
                continue
            }
            // Zero is also the recorder sentinel for unavailable data.
            if (!a.totalDischarge.isFinite() || !b.totalDischarge.isFinite() ||
                a.totalDischarge <= 0.0 || b.totalDischarge <= 0.0) return null
            val energy = b.totalDischarge - a.totalDischarge
            if (!energyBudget.accept(abs(energy), dt)) return null
            // A falling counter could be regen OR a reset. Require independent
            // evidence of regen; a drop to exactly zero is still ambiguous.
            if (energy < 0.0 && (b.totalDischarge == 0.0 ||
                    !(regenEvidence(a) || regenEvidence(b)))) return null
            km += distance
            netKwh += energy
            observedMs += dt
            if (energy != 0.0) counterMoved = true
        }
        // Both time and distance coverage matter (e.g. HVAC while stopped).
        // An entirely flat counter is not distinguishable from a stale sensor.
        if (!counterMoved || km < 0.5 || km < evKm * MIN_COVERAGE ||
            km > evKm * 1.10 || observedMs / (observedMs + ambiguousMs) < MIN_COVERAGE) return null
        return (netKwh / km * 100.0).takeIf { it.isFinite() }
    }
}
