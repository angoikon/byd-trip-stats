package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.local.entity.TripDataPointEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * PHEV trip breakdown: splits a recorded trip into its electric and combustion
 * halves from the per-point statistic counters persisted in rawJson
 * (total_fuel_consumption, ice_mileage_km / ev_mileage_km, energy_mode,
 * instant_fuel_consumption).
 *
 * Lifetime counters are used only when their endpoints and observed deltas are valid.
 * Missing interior samples can be bridged by cumulative counters. The whole-km
 * mileage counters may not move on short trips; the fallback then estimates distance
 * using the reported energy mode and fuel flow. HEV mode alone is not proof of ICE activity.
 */
data class PhevTripBreakdown(
    /** Total trip distance covered by the analysed points, km; null if unreliable. */
    val totalKm: Double?,
    /** Distance the ICE propelled (or co-propelled) the car, km; null when unknown. */
    val iceKm: Double?,
    /** Distance driven purely electric, km; null when unknown. */
    val evKm: Double?,
    /** 0–100: share of the trip driven electric; null when unknown. */
    val evSharePct: Double?,
    /** Observed lifetime-counter fuel delta, null when the total is incomplete. */
    val fuelLiters: Double?,
    /** Petrol consumption over ICE-propelled distance only (L/100km), null if no meaningful ICE distance. */
    val fuelLPer100IceKm: Double?,
    /** Petrol consumption spread over the whole trip distance (L/100km), the "combined" figure. */
    val fuelLPer100TotalKm: Double?,
    /** Estimated net consumption over EV-only intervals (kWh/100km), null if coverage is insufficient. */
    val evKwhPer100EvKm: Double?,
    /** True when distance is inferred or reconciled from incomplete/coarse counters. */
    val distanceEstimated: Boolean = false,
    /** Sampled evidence supports EV-only physics; never inferred from zero fuel alone. */
    val allElectricEvidence: Boolean = false,
    /** Rate covers observed intervals only if ambiguous energy was excluded. */
    val evEnergyPartial: Boolean = false,
)

object PhevTripAnalysis {

    private val json = Json { ignoreUnknownKeys = true }

    // Conservative plausibility limits. Factory trip summaries have 0.1 L/kWh
    // resolution on a tested DiLink 3 PHEV; live SDK counter resolution may differ.
    private const val MAX_FUEL_L_PER_HOUR = 100.0
    private const val FUEL_COUNTER_TOLERANCE_L = 0.1
    private const val FUEL_DEFERRED_L = 0.3
    private const val MILEAGE_RECONCILIATION_KM = 2.0
    private const val PARTIAL_MILEAGE_TOLERANCE_KM = 1.0
    private const val MAX_MODE_GAP_MS = 60_000L

    /**
     * Energy modes in which the ICE may be (co-)propelling / burning fuel:
     * 3 = HEV, 4 = Fuel, 5 = Keep (SOC hold — the engine runs to sustain charge).
     */
    private fun isIceMode(energyMode: Int) =
        energyMode == 3 || energyMode == 4 || energyMode == 5

    private data class PointSignals(
        val odometer: Double,
        val totalFuelL: Double?,
        val iceKm: Int?,
        val evKm: Int?,
        val energyMode: Int,
        val instantFuel: Double?,
        val charging: Boolean,
    )

    private fun extract(point: TripDataPointEntity): PointSignals {
        val obj: JsonObject? = point.rawJson
            .takeIf { it.isNotBlank() && it != "{}" }
            ?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        fun int(key: String) = (obj?.get(key) as? JsonPrimitive)?.intOrNull
        fun dbl(key: String) = (obj?.get(key) as? JsonPrimitive)?.doubleOrNull
        return PointSignals(
            odometer = point.odometer,
            totalFuelL = dbl("total_fuel_consumption"),
            iceKm = int("ice_mileage_km"),
            evKm = int("ev_mileage_km"),
            energyMode = int("energy_mode") ?: 0,
            instantFuel = dbl("instant_fuel_consumption"),
            charging = (obj?.get("is_charging") as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    /**
     * Computes the PHEV breakdown for a trip, or null when the points carry no
     * PHEV signals at all (BEV trips, or PHEV history recorded before the fuel
     * counters were persisted).
     *
     * @param tripEnergyKwh the trip's recorded battery energy (TripEntity.energyConsumed);
     *        retained for API compatibility; EV consumption uses matched segment deltas only.
     * @param chargingIntervals known in-trip charging stops; never integrate EV energy across them.
     */
    @Suppress("UNUSED_PARAMETER")
    fun analyze(
        dataPoints: List<TripDataPointEntity>,
        tripEnergyKwh: Double?,
        chargingIntervals: List<LongRange> = emptyList(),
    ): PhevTripBreakdown? {
        if (dataPoints.size < 2) return null
        val sortedPoints = dataPoints.sortedBy { it.timestamp }
        val signals = sortedPoints.map { extract(it) }

        val hasPhevSignals = signals.any {
            it.totalFuelL != null || it.iceKm != null || it.evKm != null || it.energyMode != 0
        }
        if (!hasPhevSignals) return null
        // Conflicting samples at the same instant have no reliable ordering for
        // distance or mode attribution. Fuel is independent: retain it only when
        // every observed fuel value within each timestamp agrees and the usual
        // endpoint, reset and plausibility checks still pass.
        val conflictingDuplicates = (1 until signals.size).any { i ->
            sortedPoints[i - 1].timestamp == sortedPoints[i].timestamp && signals[i - 1] != signals[i]
        }
        val fuelSamples = if (conflictingDuplicates) {
            sortedPoints.indices.groupBy { sortedPoints[it].timestamp }.map { (timestamp, indices) ->
                val values = indices.mapNotNull { signals[it].totalFuelL }.distinct()
                if (values.size > 1) return null // no reliable fuel value at this instant
                timestamp to values.singleOrNull()
            }
        } else sortedPoints.indices.map { sortedPoints[it].timestamp to signals[it].totalFuelL }

        var fuelLiters = 0.0
        var fuelCounterComplete = listOf(fuelSamples.first(), fuelSamples.last()).all {
            it.second?.let { v -> v.isFinite() && v >= 0.0 } == true
        }
        // Lifetime-counter deltas are taken against the *last point that carried the
        // counter*, not strictly the adjacent point — a point with a missing/corrupt
        // rawJson blob (SDK wedge, partial write) drops nothing, because the jump
        // across it is captured on the next carrying point. The cumulative budget
        // still bounds every accepted jump.
        val fuelBudget = CounterDeltaBudget(MAX_FUEL_L_PER_HOUR,
            FUEL_COUNTER_TOLERANCE_L, FUEL_DEFERRED_L)
        var fuelCounterInvalid = false
        var lastFuelL: Double? = null
        var lastFuelTimestamp = fuelSamples.first().first
        fuelSamples.forEach { (timestamp, fuel) ->
            fuel?.let { cur ->
                // REVIEW 12: a reset/invalid delta cannot be reported as a complete fuel total.
                if (!cur.isFinite() || cur < 0.0) {
                    fuelCounterComplete = false
                    fuelCounterInvalid = true
                } else {
                    lastFuelL?.let { prev ->
                        val delta = cur - prev
                        if (fuelBudget.accept(delta, timestamp - lastFuelTimestamp)) fuelLiters += delta
                        else {
                            fuelCounterComplete = false
                            fuelCounterInvalid = true
                        }
                    }
                    lastFuelL = cur
                    lastFuelTimestamp = timestamp
                }
            }
        }
        // Never select an arbitrary duplicate or infer distance from its order.
        // This is the same fuel-only fallback used for invalid odometer endpoints.
        val odometer = OdometerAudit.inspect(sortedPoints.map { it.timestamp }, signals.map { it.odometer })
        val totalKm = (signals.last().odometer - signals.first().odometer)
            .takeIf { !conflictingDuplicates && it.isFinite() && it >= 0.0 && odometer.totalPlausible }
        if (totalKm == null) {
            // An invalid distance is not zero or a usable denominator. Keep a
            // positive independently validated fuel total without inventing km.
            return if (fuelCounterComplete && fuelLiters > 0.0) PhevTripBreakdown(
                totalKm = null, iceKm = null, evKm = null, evSharePct = null,
                fuelLiters = fuelLiters, fuelLPer100IceKm = null,
                fuelLPer100TotalKm = null, evKwhPer100EvKm = null,
            ) else null
        }
        // Fuel used while stationary remains a valid total; rates/share have no denominator.
        if (totalKm == 0.0) return if (fuelCounterComplete && fuelLiters > 0.0) PhevTripBreakdown(
            totalKm = 0.0, iceKm = null, evKm = null, evSharePct = null,
            fuelLiters = fuelLiters, fuelLPer100IceKm = null,
            fuelLPer100TotalKm = null, evKwhPer100EvKm = null,
        ) else null

        val iceCounter = mileageDelta(signals, sortedPoints, odometer) { it.iceKm?.toLong() }
        val evCounter = mileageDelta(signals, sortedPoints, odometer) { it.evKm?.toLong() }
        val combinedCounter = mileageDelta(signals, sortedPoints, odometer, 2.0) {
            if (it.iceKm != null && it.evKm != null && it.iceKm >= 0 && it.evKm >= 0)
                it.iceKm.toLong() + it.evKm.toLong() else null
        }
        val iceCounterKm = iceCounter.delta
        val evCounterKm = evCounter.delta
        var distanceEstimated = false
        val proposedIceKm: Double? = run split@ {
            // Invalid observed counters must not silently become missing counters.
            if (iceCounter.invalid || evCounter.invalid || combinedCounter.invalid) return@split null
            // A questionable odometer interval cannot be allocated by mode or a
            // single counter. Require both complete counters to corroborate total.
            if (odometer.hasRejectedPairs && (iceCounterKm == null || evCounterKm == null ||
                totalKm < 1.0 || iceCounterKm + evCounterKm <= 0.0)) return@split null
            when {
                totalKm >= 1.0 && iceCounterKm != null && evCounterKm != null && iceCounterKm + evCounterKm > 0.0 -> {
                    val sum = iceCounterKm + evCounterKm
                    if (kotlin.math.abs(sum - totalKm) > MILEAGE_RECONCILIATION_KM) return@split null
                    distanceEstimated = odometer.hasRejectedPairs || kotlin.math.abs(sum - totalKm) > 1e-6
                    (iceCounterKm / sum * totalKm).coerceIn(0.0, totalKm)
                }
                totalKm >= 1.0 && iceCounterKm != null && iceCounterKm > 0.0 -> {
                    if (iceCounterKm > totalKm + MILEAGE_RECONCILIATION_KM) return@split null
                    distanceEstimated = true
                    iceCounterKm.coerceAtMost(totalKm)
                }
                totalKm >= 1.0 && evCounterKm != null && evCounterKm > 0.0 -> {
                    if (evCounterKm > totalKm + MILEAGE_RECONCILIATION_KM) return@split null
                    distanceEstimated = true
                    totalKm - evCounterKm.coerceAtMost(totalKm)
                }
                else -> {
                    // No complete moving counter. Mode alone does not identify engine operation.
                    if (fuelCounterInvalid) return@split null
                    distanceEstimated = true
                    var estimatedIceKm = 0.0
                    for (i in 0 until signals.lastIndex) {
                        val a = signals[i]
                        val b = signals[i + 1]
                        val d = b.odometer - a.odometer
                        if (d == 0.0) continue
                        val dt = sortedPoints[i + 1].timestamp - sortedPoints[i].timestamp
                        if (dt !in 1L..MAX_MODE_GAP_MS ||
                            EvSegmentEnergy.isChargeInterval(sortedPoints[i].timestamp, sortedPoints[i + 1].timestamp,
                                a.charging, b.charging, chargingIntervals)) return@split null
                        if (listOf(a, b).any { it.instantFuel?.let { v -> !v.isFinite() || v < 0.0 } == true }) return@split null
                        val fuelFlow = listOf(a, b).any { it.instantFuel?.let { v -> v > 0.0 } == true }
                        val fuelDelta = if (a.totalFuelL != null && b.totalFuelL != null)
                            b.totalFuelL - a.totalFuelL else null
                        val observedFuel = fuelFlow || (fuelDelta != null && fuelDelta > 0.0)
                        // Both endpoints must agree on the mode family. A sampled transition
                        // cannot assign its entire distance to either power source.
                        if (a.energyMode in 1..2 && b.energyMode in 1..2) {
                            val stableFuel = fuelDelta == 0.0
                            val stableIce = a.iceKm != null && a.iceKm == b.iceKm
                            if (observedFuel || (a.iceKm != null && b.iceKm != null && !stableIce) ||
                                !(stableFuel || (stableIce && a.instantFuel == 0.0 && b.instantFuel == 0.0))) return@split null
                        } else if (isIceMode(a.energyMode) && isIceMode(b.energyMode) && observedFuel) {
                            estimatedIceKm += d
                        } else return@split null
                    }
                    // A fuel tick or positive flow while stopped may be delayed from driving.
                    if (estimatedIceKm == 0.0 && (fuelLiters > 0.0 || signals.any {
                            it.instantFuel?.let { v -> !v.isFinite() || v != 0.0 } == true
                        })) return@split null
                    estimatedIceKm.coerceIn(0.0, totalKm)
                }
            }
        }
        // A partial whole-km counter is a lower bound up to one tick of
        // quantisation. Keep the existing stricter rule for zero allocation.
        fun contradicts(counter: MileageDelta, allocatedKm: Double): Boolean =
            (allocatedKm == 0.0 && counter.observedDelta > 0.0) ||
                (counter.delta == null && counter.observedDelta >
                    allocatedKm + PARTIAL_MILEAGE_TOLERANCE_KM + 1e-8)
        val iceKm = proposedIceKm?.takeUnless {
            contradicts(iceCounter, it) || contradicts(evCounter, totalKm - it)
        }
        val evKm = iceKm?.let { totalKm - it }
        if (iceKm == null && !fuelCounterComplete) return null

        // Zero fuel alone is not proof: a quantised total may not have ticked yet.
        // A known stationary charge is not a driving interval, but moving/unknown
        // charging boundaries, positive fuel flow or missing mode evidence exclude physics.
        val allElectricEvidence = !odometer.hasRejectedPairs && iceKm == 0.0 && fuelCounterComplete && fuelLiters == 0.0 &&
            !iceCounter.invalid && !evCounter.invalid && signals.all {
                it.instantFuel == null || it.instantFuel == 0.0
            } && signals.indices.all { !signals[it].charging || EvSegmentEnergy.stationary(sortedPoints[it].speed) } &&
            (0 until signals.lastIndex).all { i ->
                val a = signals[i]
                val b = signals[i + 1]
                val t0 = sortedPoints[i].timestamp
                val t1 = sortedPoints[i + 1].timestamp
                val knownCharge = EvSegmentEnergy.overlapsCharge(t0, t1, chargingIntervals)
                val charge = EvSegmentEnergy.isChargeInterval(t0, t1, a.charging, b.charging, chargingIntervals)
                val stopped = a.odometer == b.odometer &&
                    EvSegmentEnergy.stationary(sortedPoints[i].speed) && EvSegmentEnergy.stationary(sortedPoints[i + 1].speed)
                val stoppedWithCounters = stopped && a.totalFuelL != null && a.totalFuelL == b.totalFuelL &&
                    a.iceKm != null && a.iceKm == b.iceKm
                val bothEv = a.energyMode in 1..2 && b.energyMode in 1..2
                // At a measured charging edge the SDK may report mode 0 (unavailable).
                // Outside the charge interval accept that only while stopped, with
                // stable independent counters and an adjacent EV-mode sample.
                val stationaryUnknownChargeEdge = stoppedWithCounters && t1 - t0 in 1L..MAX_MODE_GAP_MS &&
                    ((a.energyMode in 1..2 && b.energyMode == 0 && chargingIntervals.any {
                        it.first < it.last && it.first == t1
                    }) || (a.energyMode == 0 && b.energyMode in 1..2 && chargingIntervals.any {
                        it.first < it.last && it.last == t0
                    }))
                when {
                    t0 == t1 -> a == b && sortedPoints[i].speed == sortedPoints[i + 1].speed
                    knownCharge -> {
                        // Mere overlap must not exempt a sample outside the charge.
                        // Fully covered stationary charging can have any SDK mode;
                        // otherwise uncovered endpoints need EV evidence and stable
                        // counters across the stationary interval.
                        val fullyCovered = chargingIntervals.any {
                            it.first < it.last && it.first <= t0 && it.last >= t1
                        }
                        fun atKnownCharge(t: Long) = chargingIntervals.any {
                            it.first < it.last && t in it
                        }
                        stopped && (fullyCovered || (stoppedWithCounters &&
                            (a.energyMode in 1..2 || atKnownCharge(t0)) &&
                            (b.energyMode in 1..2 || atKnownCharge(t1))))
                    }
                    charge -> false // Raw-only flags do not prove the physics charge boundaries.
                    bothEv -> t1 - t0 in 1L..MAX_MODE_GAP_MS || stoppedWithCounters
                    else -> stationaryUnknownChargeEdge
                }
            }

        val evEnergy = evKm?.let { EvSegmentEnergy.estimate(
                sortedPoints.zip(signals) { p, s ->
                    EvSegmentEnergy.Sample(
                        p.timestamp, p.odometer, p.totalDischarge, s.energyMode,
                        s.instantFuel, s.totalFuelL, s.iceKm, s.charging,
                        p.power, p.isRegenerating, p.speed,
                    )
                },
                it,
                chargingIntervals,
            ) }

        return PhevTripBreakdown(
            totalKm = totalKm,
            iceKm = iceKm,
            evKm = evKm,
            evSharePct = evKm?.let { (it / totalKm * 100.0).coerceIn(0.0, 100.0) },
            fuelLiters = fuelLiters.takeIf { fuelCounterComplete },
            fuelLPer100IceKm = if (fuelCounterComplete && iceKm != null && iceKm >= 0.5 && fuelLiters > 0.0) fuelLiters / iceKm * 100.0 else null,
            fuelLPer100TotalKm = if (fuelCounterComplete && (!odometer.hasRejectedPairs || iceKm != null))
                fuelLiters / totalKm * 100.0 else null,
            evKwhPer100EvKm = evEnergy?.rate,
            evEnergyPartial = evEnergy?.partial == true,
            distanceEstimated = iceKm != null && (distanceEstimated || (iceKm == 0.0 && !allElectricEvidence)),
            allElectricEvidence = allElectricEvidence,
        )
    }

    private data class MileageDelta(val delta: Double? = null, val invalid: Boolean = false, val observedDelta: Double = 0.0)

    /** Inspect all observed values even when either endpoint is missing. Integer
     * ticks can be deferred; spend a bounded distance allowance, not a fresh
     * tolerance per sample. Missing observations bridge the actual odometer span.
     */
    private fun mileageDelta(signals: List<PointSignals>, points: List<TripDataPointEntity>,
        odometer: OdometerAudit, initialAllowance: Double = 1.0, read: (PointSignals) -> Long?): MileageDelta {
        var previous: Long? = null
        var observedDelta = 0.0
        var previousOdo = 0.0
        var credit = initialAllowance
        // A bounded temporary lead needs corroboration by sampled speed; positive
        // credit represents odometer distance not yet booked by the counter.
        val maxLagKm = 3.0
        var leadEvidence = 0.0
        var rejectedSincePrevious = false
        for ((index, signal) in signals.withIndex()) {
            if (index > 0) {
                if (!odometer.usable[index - 1]) {
                    rejectedSincePrevious = true
                    leadEvidence = 0.0
                } else {
                    val a = points[index - 1]; val b = points[index]
                    val dt = b.timestamp - a.timestamp
                    val d = b.odometer - a.odometer
                    if (dt in 1L..MAX_MODE_GAP_MS && d >= 0.0 &&
                        !signals[index - 1].charging && !signal.charging &&
                        a.speed in 0.0..300.0 && b.speed in 0.0..300.0) {
                        val travel = (a.speed + b.speed) / 2.0 * dt / 3_600_000.0
                        leadEvidence = (leadEvidence + travel - d).coerceIn(0.0, maxLagKm)
                    } else if (dt > MAX_MODE_GAP_MS) leadEvidence = 0.0
                }
            }
            val current = read(signal) ?: continue
            if (current < 0) return MileageDelta(invalid = true)
            previous?.let { prev ->
                val delta = current.toDouble() - prev.toDouble()
                val distance = signal.odometer - previousOdo
                val available = credit + distance
                if (delta < 0.0) return MileageDelta(invalid = true)
                if (rejectedSincePrevious) {
                    // Never treat a reset as missing. Across a rejected odometer
                    // pair only both lifetime totals may corroborate the split.
                    if (delta > signals.last().odometer - signals.first().odometer + MILEAGE_RECONCILIATION_KM)
                        return MileageDelta(invalid = true)
                    credit = 0.0
                    leadEvidence = 0.0
                } else {
                    val remaining = available - delta
                    if (remaining < -leadEvidence - 1e-8 || remaining < -maxLagKm - 1e-8)
                        return MileageDelta(invalid = true)
                    credit = remaining.coerceAtMost(maxLagKm + initialAllowance)
                    if (distance > 0.0 && credit >= 0.0) leadEvidence = 0.0
                }
                observedDelta += delta
            } ?: run { leadEvidence = 0.0 }
            previous = current
            previousOdo = signal.odometer
            rejectedSincePrevious = false
        }
        // A lead must be reconciled before the trip can claim a full split.
        if (credit < -1e-8) return MileageDelta(invalid = true)
        val first = read(signals.first()) ?: return MileageDelta(observedDelta = observedDelta)
        val last = read(signals.last()) ?: return MileageDelta(observedDelta = observedDelta)
        return MileageDelta(last.toDouble() - first.toDouble(), observedDelta = observedDelta)
    }
}
