package com.byd.tripstats.sdk

/**
 * Adds up the pack current over time, so a reader that looks once in a while gets the average rather
 * than the one instant it happened to hit.
 *
 * It matters most for the AC. A Seal's (2026-12-29) draws in bursts every 15 s, flipping between 1 A
 * and up to 27 A every 100 ms: at full blast a single reading was mostly 1.5 A while the average
 * reached 9 A, so the energy Home Assistant worked out from single readings couldn't be right.
 *
 * A reading holds until the next one, as the car sends the current only when it changes. Fed on
 * DiLink 3 only. Times are elapsedRealtime, passed in.
 */
class PackCurrentMeter {

    /** The total up to [atMs]. [run] changes when the meter is cleared: totals compare only within one. */
    data class Reading(val amps: Double, val ampMs: Double, val atMs: Long, val run: Int)

    private var amps: Double? = null
    private var ampMs = 0.0
    private var atMs = 0L
    private var run = 0

    @Synchronized
    fun add(newAmps: Double, nowMs: Long) {
        advanceTo(nowMs)
        amps = newAmps
    }

    /** Null until the car has sent a current. */
    @Synchronized
    fun read(nowMs: Long): Reading? {
        advanceTo(nowMs)
        return amps?.let { Reading(it, ampMs, atMs, run) }
    }

    @Synchronized
    fun clear() {
        amps = null
        ampMs = 0.0
        atMs = 0L
        run++
    }

    private fun advanceTo(nowMs: Long) {
        amps?.let { ampMs += it * (nowMs - atMs).coerceAtLeast(0L) }
        atMs = maxOf(atMs, nowMs)
    }

    companion object {
        /** Past this the average would describe a stretch long gone, such as a drive without a connection. */
        internal const val MAX_AVERAGE_MS = 10 * 60_000L

        /** The average current from [since] to [now]; [now]'s own reading when the two can't be compared. */
        fun average(since: Reading?, now: Reading): Double {
            if (since == null || since.run != now.run) return now.amps
            val ms = now.atMs - since.atMs
            return if (ms in 1..MAX_AVERAGE_MS) (now.ampMs - since.ampMs) / ms else now.amps
        }
    }
}
