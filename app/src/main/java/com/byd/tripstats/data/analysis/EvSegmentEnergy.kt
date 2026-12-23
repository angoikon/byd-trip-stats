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
        val speedKmh: Double? = null,
    )

    private const val MAX_GAP_MS = 60_000L
    private const val MAX_ABS_POWER_KW = 500.0
    private const val ENERGY_TOLERANCE_KWH = 0.2
    private const val ENERGY_DEFERRED_KWH = 0.5
    private const val MIN_COVERAGE = 0.90

    private fun validFuelRate(s: Sample) = s.fuelRate == null ||
        (s.fuelRate.isFinite() && s.fuelRate == 0.0)

    private fun evMode(s: Sample) = s.mode in 1..2 && validFuelRate(s)
    private fun otherMode(s: Sample) = s.mode in 3..5 ||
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

    internal fun stationary(speed: Double?) = speed != null && speed.isFinite() && speed in 0.0..1.0

    /** Positive elapsed-time overlap; touching a charging boundary is not charging. */
    internal fun overlapsCharge(t0: Long, t1: Long, intervals: List<LongRange>): Boolean =
        t1 > t0 && intervals.any { it.first < it.last && t0 < it.last && t1 > it.first }

    /** A raw flag at an explicitly known boundary describes that sample, not the
     * preceding/following drive. Elsewhere raw flags remain conservative evidence. */
    internal fun isChargeInterval(t0: Long, t1: Long, aCharging: Boolean, bCharging: Boolean,
        intervals: List<LongRange>): Boolean {
        if (overlapsCharge(t0, t1, intervals)) return true
        val endsAtA = intervals.any { it.first < it.last && it.last == t0 }
        val startsAtB = intervals.any { it.first < it.last && it.first == t1 }
        return (aCharging && !(endsAtA && !bCharging)) ||
            (bCharging && !(startsAtB && !aCharging))
    }

    private fun regenEvidence(s: Sample) = s.regenerating ||
        (s.powerKw.isFinite() && s.powerKw < -1.0)

    data class Estimate(val rate: Double, val partial: Boolean)

    fun rate(samples: List<Sample>, evKm: Double, chargingIntervals: List<LongRange> = emptyList()): Double? =
        estimate(samples, evKm, chargingIntervals)?.rate

    fun estimate(samples: List<Sample>, evKm: Double, chargingIntervals: List<LongRange> = emptyList()): Estimate? {
        if (samples.size < 2 || !evKm.isFinite() || evKm < 0.5) return null
        if (samples.any { it.charging && !stationary(it.speedKmh) }) return null
        var km = 0.0
        var netKwh = 0.0
        var observedMs = 0.0
        var ambiguousMs = 0.0
        var counterMoved = false
        var partial = false
        val odometer = OdometerAudit.inspect(samples.map { it.timestamp }, samples.map { it.odometer })
        if (!odometer.totalPlausible) return null
        fun newEnergyBudget() = CounterDeltaBudget(MAX_ABS_POWER_KW,
            ENERGY_TOLERANCE_KWH, ENERGY_DEFERRED_KWH)
        var energyBudget = newEnergyBudget()
        for (i in 0 until samples.lastIndex) {
            val a = samples[i]
            val b = samples[i + 1]
            // Identical repeated samples add neither time nor energy. Conflicting
            // samples at one timestamp still fail the interval validation below.
            if (a == b) continue
            val dt = b.timestamp - a.timestamp
            if (dt <= 0L) return null
            val distance = b.odometer - a.odometer
            if (!odometer.usable[i]) {
                partial = true
                ambiguousMs += dt
                energyBudget = newEnergyBudget()
                continue
            }
            // Explicit charging stops are not driving. A moving boundary interval
            // cannot be partitioned reliably; keep the EV rate unknown in that case.
            if (isChargeInterval(a.timestamp, b.timestamp, a.charging, b.charging, chargingIntervals)) {
                if (distance != 0.0 || !stationary(a.speedKmh) || !stationary(b.speedKmh)) return null
                // A partially overlapped interval can contain unmeasured HVAC
                // before/after charging. Do not silently call that full coverage.
                val knownOverlap = overlapsCharge(a.timestamp, b.timestamp, chargingIntervals)
                val fullyCovered = chargingIntervals.any { it.first < it.last &&
                    it.first <= a.timestamp && it.last >= b.timestamp }
                if (a.totalDischarge != b.totalDischarge &&
                    ((knownOverlap && !fullyCovered) || (!knownOverlap && a.charging != b.charging))) partial = true
                energyBudget = newEnergyBudget()
                continue
            }
            // A stationary gap is not an observed EV-energy interval. Drop both
            // its energy and distance, re-anchor, and do not infer missing HVAC.
            // Unchanged odometer alone is insufficient because it can be stale.
            if (dt > MAX_GAP_MS) {
                if (distance != 0.0 || !stationary(a.speedKmh) || !stationary(b.speedKmh)) return null
                partial = true
                energyBudget = newEnergyBudget()
                continue
            }
            if (!evPair(a, b)) {
                // Do not borrow allowance from HEV/unknown intervals.
                energyBudget = newEnergyBudget()
                // HEV mode is not proof of ICE activity. Exclude these samples
                // and check the independently estimated EV km below. Unknown
                // intervals and EV/HEV boundaries count against time coverage.
                if (!(otherMode(a) && otherMode(b))) {
                    // Exclude the boundary's energy AND distance; coverage below
                    // decides whether the remaining observed EV rate is useful.
                    ambiguousMs += dt
                    // Flat counters at a mode transition can still hide a delayed tick.
                    partial = true
                    // A catch-up distance booked at a transition cannot safely be
                    // matched to either mode's energy. Retain the lifetime split only.
                    if (distance > 0.2 + 300.0 * dt / 3_600_000.0 + 1e-8) return null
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
        return (netKwh / km * 100.0).takeIf { it.isFinite() }?.let { Estimate(it, partial || km + 1e-8 < evKm) }
    }
}
