package com.byd.tripstats.data.analysis

import kotlin.math.min

/** Plausibility envelope for sampled, quantised cumulative counters.
 * A small initial allowance covers the unknown quantisation phase at trip start.
 * Unused allowance accrues over elapsed time, capped to allow modest deferred SDK
 * updates, but is spent on each accepted change rather than renewed each sample.
 * Limits are conservative heuristics, not measured SDK resolution or fuel/power rates.
 */
internal class CounterDeltaBudget(
    private val maxPerHour: Double,
    initialAllowance: Double,
    private val maxDeferred: Double,
) {
    private var credit = initialAllowance

    fun accept(change: Double, elapsedMs: Long): Boolean {
        if (!change.isFinite() || change < 0.0 || elapsedMs < 0L) return false
        val available = credit + maxPerHour * elapsedMs / 3_600_000.0
        // The lifetime counters are floating-point values; allow rounding error only.
        if (change > available + 1e-8) return false
        credit = min(maxDeferred, (available - change).coerceAtLeast(0.0))
        return true
    }
}
