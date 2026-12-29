package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.TripDataPointEntity

/*
 * Ending a trip where the driving ended, when the car stayed on after it (#45): a charge at the end
 * of the trip, and the optional time in P. Pure rules, used by TripRepository.
 */

/** Speed (km/h) above which a recorded point is the car being driven, not a reading that wanders. */
private const val DRIVEN_SPEED_KMH = 5.0

/** Odometer rise that is a step of the counter (0.1) and not rounding. */
private const val ODOMETER_STEP_KM = 0.05

/** An overlap with the last trip up to this is the two counters' rounding, not a repeated stretch. */
private const val JOURNEY_OVERLAP_TOLERANCE_KM = 0.3

/** Less than this since the last trip's end is no driving worth starting the new trip earlier for. */
private const val MIN_JOURNEY_BACKDATE_KM = 0.15

/**
 * When the car was last driven in this trip, or null if it never was: the last point at speed, or
 * the last one that took the odometer to a new high. [points] in time order. The high, and not any
 * rise, because a DiLink-5 odometer restarts on its whole number after a boot.
 */
internal fun lastDrivenAt(points: List<TripDataPointEntity>): Long? {
    var last: Long? = null
    var highest = 0.0
    for (p in points) {
        val movedOn = highest > 0.0 && p.odometer > highest + ODOMETER_STEP_KM
        if (movedOn || p.speed > DRIVEN_SPEED_KMH) last = p.timestamp
        if (p.odometer > highest) highest = p.odometer
    }
    return last
}

/**
 * Where a trip that ended on a charger really ended: the start of the first charge after which the
 * car wasn't driven again. Null when it drove on after every charge, which is a stop on the way and
 * stays inside the trip (TripCharges).
 *
 * Without this, a car left on while it charged at the end of a drive kept its trip open through the
 * charge, and the trip showed the battery fuller at the end than at the start: 45.5 → 98.5 %
 * on an Atto 3 (#45).
 */
internal fun trailingChargeStart(points: List<TripDataPointEntity>, chargeStarts: List<Long>): Long? {
    val lastDriven = lastDrivenAt(points) ?: return null
    return chargeStarts.filter { it >= lastDriven }.minOrNull()
}

/**
 * The energy taken from the pack over [points], in kWh, from the car's discharge counter: the net of
 * each step, so regen counts back. A 0 is no reading. A step of 50 kWh or more is a glitch, and a
 * fall to nearly 0 is the counter starting over at switch-on, as some firmwares do.
 */
internal fun netDischargeKwh(points: List<TripDataPointEntity>): Double {
    var sum = 0.0
    var prev: Double? = null
    for (p in points) {
        val now = p.totalDischarge.takeIf { it.isFinite() && it > 0.0 } ?: continue
        val step = prev?.let { now - it }
        val restarted = step != null && step < -0.5 && now < 1.0
        if (step != null && !restarted && step > -50.0 && step < 50.0) sum += step
        prev = now
    }
    return sum
}

/**
 * Since when the car stands in P with the power on, or 0 if it doesn't. It starts when the car
 * itself reports P ([readsPark]); a gear the app assumes doesn't count. Once started, a reading that
 * went stale doesn't restart it, only another gear or movement.
 */
internal fun parkedSince(current: Long, readsPark: Boolean, gear: String?, speedKmh: Double, now: Long): Long = when {
    gear != "P" || speedKmh > 2.0 -> 0L
    current > 0L                  -> current
    readsPark                     -> now
    else                          -> 0L
}

/** How far back a trip starts: [km] before the current odometer and [backdateMs] before now. */
internal data class JourneyAnchor(val km: Double, val backdateMs: Long)

/**
 * A trip that opens while the car is already driving starts from the car's journey counter, which
 * counts from switch-on. When the last trip ended without the car being switched off, that counter
 * holds the last trip's drive too, and the new trip would repeat it. This keeps the new trip from
 * starting before the last one ended, on the road or on the clock.
 *
 * It changes nothing when the last trip belongs to an earlier switch-on, when the car hasn't an
 * odometer, or when the odometer is below the last trip's end (another car's history).
 */
internal fun journeyAnchorAfterLastTrip(
    odometerKm: Double,
    journeyKm: Double,
    backdateMs: Long,
    nowMs: Long,
    lastEndOdometerKm: Double?,
    lastEndMs: Long?,
): JourneyAnchor {
    val unchanged = JourneyAnchor(journeyKm, backdateMs)
    if (journeyKm <= 0.0 || lastEndOdometerKm == null || lastEndMs == null) return unchanged
    if (lastEndOdometerKm <= 0.0 || lastEndMs > nowMs) return unchanged
    val sinceKm = odometerKm - lastEndOdometerKm
    if (sinceKm < -ODOMETER_STEP_KM) return unchanged
    val endedSinceSwitchOn = lastEndMs > nowMs - backdateMs
    val repeatsLastTrip = journeyKm - sinceKm > JOURNEY_OVERLAP_TOLERANCE_KM
    if (!endedSinceSwitchOn && !repeatsLastTrip) return unchanged
    val km = minOf(journeyKm, sinceKm)
    if (km < MIN_JOURNEY_BACKDATE_KM) return JourneyAnchor(0.0, 0L)
    // How long that stretch took isn't known; the journey's own average speed stands in.
    val ms = (backdateMs * (km / journeyKm)).toLong()
    return JourneyAnchor(km, minOf(ms, nowMs - lastEndMs))
}
