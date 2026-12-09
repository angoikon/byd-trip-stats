package com.byd.tripstats.data.analysis

/**
 * Height gained along a run of GPS altitude readings, held against the GPS's own noise. One set of
 * rules for every gravity term: the range projection's hill levelling
 * (`DashboardViewModel.WindowLeveller`) and the trip energy breakdown ([calculateTripEnergyBreakdown]).
 *
 * - A reading of exactly 0 is no fix (see CLAUDE.md, *GPS altitude is ellipsoidal*) and is passed over.
 * - A step's rise is the reading now less the last good one, so the noise in between cancels and over
 *   a run of steps only its two ends count. Comparing each reading with the one before it doesn't
 *   cancel: a jump up and back counts as a climb and a descent.
 * - A step's rise is held to [MAX_GRADE] of the distance driven since that reading. Few roads pass
 *   15 m per 100 m; GPS altitude does: luads' Sealion 7 logged a 54.8 m jump over 94 m of road at
 *   68 km/h (2026-10-20).
 * - The reading becomes the reference even when its rise was clipped, so a jump that stays (a fix
 *   re-acquired 50 m off) counts once, clipped, and one that comes back cancels.
 *
 * Feed it about once per 100 m driven ([STEP_KM]), not every reading: the cap is sized for steps that
 * long. Stored trip points can be 1–2 s apart, some 20 m, where 15 % is 3 m, under the GPS's ordinary
 * jitter of several metres from one second to the next; held that tight, the readings that jitter the
 * way the road goes are clipped, and a climb loses height (fed every reading, a dev-Seal mountain
 * trip that ended 400 m up read 94 m down; fed every 100 m, 223 m up — the rest are GPS jumps that
 * stayed, clipped as above; replayed 2026-12-09). Readings taken standing still are not fed at all, as the projection never
 * feeds them, so a GPS that wanders at a stop counts only as far as it moved by the next step.
 *
 * Heights are raw (ellipsoidal); only differences are taken, so no geoid conversion is needed.
 * One instance per trip, so nothing is counted across the stand between two.
 */
class AltitudeRise {
    private var referenceM: Double? = null
    private var sinceKm = 0.0

    /** Takes [altitudeM] as the height the next step rises from, counting nothing. */
    fun anchor(altitudeM: Double) {
        rise(altitudeM, 0.0)
    }

    /**
     * Metres gained over a step of [stepKm] that ends at [altitudeM]; negative for height lost.
     * Null when the step can't be measured: [altitudeM] is no fix, or there is no good reading yet
     * to measure from. The step's distance still counts toward the next measured step's allowance.
     */
    fun rise(altitudeM: Double, stepKm: Double): Double? {
        if (stepKm > 0.0) sinceKm += stepKm
        if (!altitudeM.isFinite() || altitudeM == 0.0) return null
        val previous = referenceM
        val maxRiseM = MAX_GRADE * sinceKm * 1000.0
        referenceM = altitudeM
        sinceKm = 0.0
        if (previous == null) return null
        return (altitudeM - previous).coerceIn(-maxRiseM, maxRiseM)
    }

    companion object {
        /** The steepest a step's rise may be, as a share of the distance it covers (15 m per 100 m). */
        const val MAX_GRADE = 0.15

        /** The distance a step should cover: the range projection's sample interval, 100 m. */
        const val STEP_KM = 0.1
    }
}
