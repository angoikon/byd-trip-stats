package com.byd.tripstats.sdk

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The unit the car counts distance in. A UK car set to miles reports its odometer, its ranges and
 * its trip counter in miles, and names the unit itself (`getMileageUnit()`: 1 = km, 2 = miles).
 * Speed is km/h either way. The app keeps every distance in km and converts it for display only, so
 * [VehicleTelemetrySnapshot.toTelemetry] puts the car's readings through here first.
 *
 * A 29.9 mile drive on a UK Seal (2026-12-25, unit 2 on every point) was recorded as 29.9 km while
 * its GPS track measured 48.8 km, so the app showed 18.6 mi and a consumption 1.6 times too high.
 */
internal object CarDistanceUnit {
    const val KM = 1
    const val MILES = 2
    const val KM_PER_MILE = 1.609344

    /** [raw] when it names a unit. Anything else (0 from a getter that isn't answering) is no reading. */
    fun known(raw: Int?): Int? = raw?.takeIf { it == KM || it == MILES }

    /** How many km one count of the car's distance is. Km when the car names no unit. */
    fun kmPerCount(unit: Int?): Double = if (unit == MILES) KM_PER_MILE else 1.0

    fun toKm(value: Double, unit: Int?): Double = value * kmPerCount(unit)

    fun toKm(value: Int, unit: Int?): Int =
        if (unit == MILES) (value * KM_PER_MILE).roundToInt() else value

    /**
     * Whether [km] is a whole number of the car's own counts: DiLink-5 reads the odometer without
     * its decimal right after a boot (TripRepository.odometerShowsMovement).
     */
    fun isWholeCount(km: Double, unit: Int?): Boolean {
        val count = km / kmPerCount(unit)
        return abs(count - Math.rint(count)) < WHOLE_COUNT_TOLERANCE
    }

    // The odometer moves in 0.1 counts read through a Float, so 0.001 can't take a tenth for a whole.
    private const val WHOLE_COUNT_TOLERANCE = 0.001
}

/**
 * The odometer in km, through the moments when its unit isn't certain:
 *
 *  - **The unit isn't known yet** (first start after installing or updating): 0, the app's "not read
 *    yet", for up to [UNIT_WAIT_MS]. Taking miles for km and correcting that a second later would
 *    put thousands of km into a trip that opened in between. A car that never names its unit counts
 *    in km after the wait ([onNoUnit]). Both outcomes are remembered, so later starts don't wait.
 *  - **The driver switches the car between km and miles**: the odometer and its unit are read a few
 *    seconds apart, so for a moment one is new and the other old, and the result steps by exactly
 *    the ratio of a mile to a km. No drive does that; the last value stands until both agree, for
 *    [SWITCH_HOLD_MS] at most.
 */
internal class OdometerInKm(
    private val startedAtMs: Long,
    private var waitForUnit: Boolean,
    private val onNoUnit: () -> Unit = {},
) {
    private var lastKm = 0.0
    private var heldSinceMs: Long? = null

    @Synchronized
    fun read(raw: Double, unit: Int?, nowMs: Long): Double {
        if (!raw.isFinite() || raw <= 0.0) return 0.0
        if (waitForUnit && unit == null) {
            if (nowMs - startedAtMs < UNIT_WAIT_MS) return 0.0
            waitForUnit = false
            onNoUnit()
        }
        val km = CarDistanceUnit.toKm(raw, unit)
        if (lastKm > 0.0 && isUnitStep(km / lastKm)) {
            val since = heldSinceMs ?: nowMs.also { heldSinceMs = it }
            if (nowMs - since < SWITCH_HOLD_MS) return lastKm
        }
        heldSinceMs = null
        lastKm = km
        return km
    }

    private fun isUnitStep(ratio: Double): Boolean =
        abs(ratio / CarDistanceUnit.KM_PER_MILE - 1.0) < STEP_TOLERANCE ||
            abs(ratio * CarDistanceUnit.KM_PER_MILE - 1.0) < STEP_TOLERANCE

    companion object {
        const val UNIT_WAIT_MS = 5_000L
        const val SWITCH_HOLD_MS = 30_000L
        private const val STEP_TOLERANCE = 0.005
    }
}
