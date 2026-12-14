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
    /** Total trip distance covered by the analysed points, km. */
    val totalKm: Double,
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
)

object PhevTripAnalysis {

    private val json = Json { ignoreUnknownKeys = true }

    // Conservative plausibility limits. Factory trip summaries have 0.1 L/kWh
    // resolution on a tested DiLink 3 PHEV; live SDK counter resolution may differ.
    private const val MAX_FUEL_L_PER_HOUR = 100.0
    private const val FUEL_COUNTER_TOLERANCE_L = 0.1
    private const val FUEL_DEFERRED_L = 0.3
    private const val MAX_PAIR_MILEAGE_KM = 50.0
    private const val MILEAGE_RECONCILIATION_KM = 2.0
    private const val MAX_MODE_GAP_MS = 60_000L
    private const val MAX_MODE_SPEED_KMH = 300.0
    private const val ODOMETER_TOLERANCE_KM = 0.2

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
        if (signals.any { !it.odometer.isFinite() || it.odometer < 0.0 } ||
            signals.zipWithNext().any { (a, b) -> b.odometer < a.odometer } ||
            sortedPoints.zipWithNext().any { (a, b) -> a.timestamp == b.timestamp && a.odometer != b.odometer }) return null
        // Same instant with contradictory signals has no reliable ordering. Identical
        // duplicate signals are harmless for the cumulative-distance calculation.
        if (sortedPoints.zip(signals).zipWithNext().any { (a, b) ->
                a.first.timestamp == b.first.timestamp && a.second != b.second
            }) return null

        // Apply speed sanity check to all distance paths.
        val odometerBudget = CounterDeltaBudget(MAX_MODE_SPEED_KMH,
            ODOMETER_TOLERANCE_KM, ODOMETER_TOLERANCE_KM)
        if (sortedPoints.zipWithNext().any { (a, b) ->
                !odometerBudget.accept(b.odometer - a.odometer, b.timestamp - a.timestamp)
            }) return null

        var fuelLiters = 0.0
        var fuelCounterComplete = listOf(signals.first(), signals.last()).all {
            it.totalFuelL?.let { v -> v.isFinite() && v >= 0.0 } == true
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
        var lastFuelTimestamp = sortedPoints.first().timestamp
        signals.forEachIndexed { index, s ->
            s.totalFuelL?.let { cur ->
                // REVIEW 12: a reset/invalid delta cannot be reported as a complete fuel total.
                if (!cur.isFinite() || cur < 0.0) {
                    fuelCounterComplete = false
                    fuelCounterInvalid = true
                } else {
                    lastFuelL?.let { prev ->
                        val delta = cur - prev
                        if (fuelBudget.accept(delta, sortedPoints[index].timestamp - lastFuelTimestamp)) fuelLiters += delta
                        else {
                            fuelCounterComplete = false
                            fuelCounterInvalid = true
                        }
                    }
                    lastFuelL = cur
                    lastFuelTimestamp = sortedPoints[index].timestamp
                }
            }
        }
        val totalKm = (signals.last().odometer - signals.first().odometer)
            .takeIf { it.isFinite() && it >= 0.0 } ?: return null
        // Fuel used while stationary remains a valid total; rates/share have no denominator.
        if (totalKm == 0.0) return if (fuelCounterComplete) PhevTripBreakdown(
            totalKm = 0.0, iceKm = null, evKm = null, evSharePct = null,
            fuelLiters = fuelLiters, fuelLPer100IceKm = null,
            fuelLPer100TotalKm = null, evKwhPer100EvKm = null,
        ) else null

        val iceCounter = mileageDelta(signals) { it.iceKm }
        val evCounter = mileageDelta(signals) { it.evKm }
        val iceCounterKm = iceCounter.delta
        val evCounterKm = evCounter.delta
        var distanceEstimated = false
        val proposedIceKm: Double? = run split@ {
            // Invalid observed counters must not silently become missing counters.
            if (iceCounter.invalid || evCounter.invalid) return@split null
            when {
                totalKm >= 1.0 && iceCounterKm != null && evCounterKm != null && iceCounterKm + evCounterKm > 0.0 -> {
                    val sum = iceCounterKm + evCounterKm
                    if (kotlin.math.abs(sum - totalKm) > MILEAGE_RECONCILIATION_KM) return@split null
                    distanceEstimated = kotlin.math.abs(sum - totalKm) > 1e-6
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
                            a.charging || b.charging ||
                            chargingIntervals.any { sortedPoints[i].timestamp <= it.last && sortedPoints[i + 1].timestamp >= it.first }) return@split null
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
        // Even incomplete but valid observed movement contradicts a split that assigns
        // that propulsion source exactly zero km. Do not ignore it via a complement.
        val iceKm = proposedIceKm?.takeUnless {
            (it == 0.0 && iceCounter.observedDelta > 0.0) ||
                (it == totalKm && evCounter.observedDelta > 0.0)
        }
        val evKm = iceKm?.let { totalKm - it }
        if (iceKm == null && !fuelCounterComplete) return null

        // Zero fuel alone is not proof: a quantised total may not have ticked yet.
        // A known stationary charge is not a driving interval, but moving/unknown
        // charging boundaries, positive fuel flow or missing mode evidence exclude physics.
        val allElectricEvidence = iceKm == 0.0 && fuelCounterComplete && fuelLiters == 0.0 &&
            !iceCounter.invalid && !evCounter.invalid && signals.all {
                it.instantFuel == null || it.instantFuel == 0.0
            } && (0 until signals.lastIndex).all { i ->
                val a = signals[i]
                val b = signals[i + 1]
                val t0 = sortedPoints[i].timestamp
                val t1 = sortedPoints[i + 1].timestamp
                val knownCharge = chargingIntervals.any { t0 <= it.last && t1 >= it.first }
                if (knownCharge) a.odometer == b.odometer
                else !a.charging && !b.charging && a.energyMode in 1..2 && b.energyMode in 1..2 &&
                    t1 - t0 in 0L..MAX_MODE_GAP_MS
            }

        return PhevTripBreakdown(
            totalKm = totalKm,
            iceKm = iceKm,
            evKm = evKm,
            evSharePct = evKm?.let { (it / totalKm * 100.0).coerceIn(0.0, 100.0) },
            fuelLiters = fuelLiters.takeIf { fuelCounterComplete },
            fuelLPer100IceKm = if (fuelCounterComplete && iceKm != null && iceKm >= 0.5 && fuelLiters > 0.0) fuelLiters / iceKm * 100.0 else null,
            fuelLPer100TotalKm = if (fuelCounterComplete) fuelLiters / totalKm * 100.0 else null,
            evKwhPer100EvKm = evKm?.let { EvSegmentEnergy.rate(
                sortedPoints.zip(signals) { p, s ->
                    EvSegmentEnergy.Sample(
                        p.timestamp, p.odometer, p.totalDischarge, s.energyMode,
                        s.instantFuel, s.totalFuelL, s.iceKm, s.charging,
                        p.power, p.isRegenerating,
                    )
                },
                it,
                chargingIntervals,
            ) },
            distanceEstimated = iceKm != null && (distanceEstimated || (iceKm == 0.0 && !allElectricEvidence)),
            allElectricEvidence = allElectricEvidence,
        )
    }

    private data class MileageDelta(val delta: Double? = null, val invalid: Boolean = false, val observedDelta: Double = 0.0)

    /** Inspect all observed values even when either endpoint is missing. Integer
     * ticks can be deferred; spend a bounded distance allowance, not a fresh
     * tolerance per sample. Missing observations bridge the actual odometer span.
     */
    private fun mileageDelta(signals: List<PointSignals>, read: (PointSignals) -> Int?): MileageDelta {
        var previous: Int? = null
        var observedDelta = 0.0
        var previousOdo = 0.0
        var credit = 1.0 // one whole-km quantisation phase at the first observation
        for (signal in signals) {
            val current = read(signal) ?: continue
            if (current < 0) return MileageDelta(invalid = true)
            previous?.let { prev ->
                val delta = current.toDouble() - prev.toDouble()
                val distance = signal.odometer - previousOdo
                val available = credit + distance
                if (delta !in 0.0..MAX_PAIR_MILEAGE_KM || delta > available + 1e-8 ||
                    (distance == 0.0 && delta > 1.0)) return MileageDelta(invalid = true)
                credit = (available - delta).coerceIn(0.0, MILEAGE_RECONCILIATION_KM)
                observedDelta += delta
            }
            previous = current
            previousOdo = signal.odometer
        }
        val first = read(signals.first()) ?: return MileageDelta(observedDelta = observedDelta)
        val last = read(signals.last()) ?: return MileageDelta(observedDelta = observedDelta)
        return MileageDelta(last.toDouble() - first.toDouble(), observedDelta = observedDelta)
    }
}
