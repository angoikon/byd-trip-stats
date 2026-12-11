package com.byd.tripstats.connections

/**
 * The newest projected (calculated) range from DashboardViewModel.projectRange, shared with the
 * ABRP uploader. The service and the UI run in the same process, so a plain in-memory holder is
 * enough. Empty until the dashboard has projected once since the app started.
 */
object CalculatedRangeHolder {
    /** A projection older than this is treated as stale and not sent to ABRP. */
    const val MAX_AGE_MS = 5 * 60 * 1000L

    @Volatile private var rangeKm: Double? = null
    @Volatile private var updatedAtMs: Long = 0L

    fun publish(km: Double?) {
        if (km == null || !km.isFinite() || km <= 0.0) return
        rangeKm = km
        updatedAtMs = System.currentTimeMillis()
    }

    /** The calculated range if it was projected within [MAX_AGE_MS], else null. */
    fun fresh(nowMs: Long = System.currentTimeMillis()): Double? {
        val km = rangeKm ?: return null
        return if (nowMs - updatedAtMs <= MAX_AGE_MS) km else null
    }
}
