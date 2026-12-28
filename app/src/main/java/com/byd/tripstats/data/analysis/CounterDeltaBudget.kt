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

/** Review #39: carry distance credit through delayed odometer ticks. A rejected
 * pair does not earn fresh credit. Only an isolated out-of-range reading can
 * be bridged, and neither of its adjacent energy intervals is used. */
internal class OdometerAudit private constructor(
    val usable: BooleanArray,
    val totalPlausible: Boolean,
) {
    val hasRejectedPairs: Boolean get() = usable.any { !it }

    companion object {
        fun inspect(times: List<Long>, odos: List<Double>): OdometerAudit {
            val usable = BooleanArray((odos.size - 1).coerceAtLeast(0))
            fun valid(x: Double) = x.isFinite() && x >= 0.0
            if (odos.size < 2 || !valid(odos.first()) || !valid(odos.last())) return OdometerAudit(usable, false)
            val total = odos.last() - odos.first()
            val elapsed = times.last() - times.first()
            val totalPlausible = elapsed >= 0L && total >= 0.0 && total <= 0.2 + 300.0 * elapsed / 3_600_000.0 + 1e-8
            var budget = CounterDeltaBudget(300.0, 0.2, 3.0)
            var i = 0
            while (i < odos.lastIndex) {
                val a = odos[i]; val b = odos[i + 1]
                val dt = times[i + 1] - times[i]
                // Test a single suspect interior observation before spending credit
                // on it. If the enclosing interval is plausible, drop both pairs.
                if (i + 2 < odos.size && valid(a) && valid(odos[i + 2])) {
                    val c = odos[i + 2]
                    if ((!valid(b) || b < a || b > c) && times[i + 2] > times[i] &&
                        budget.accept(c - a, times[i + 2] - times[i])) {
                        i += 2
                        continue
                    }
                }
                if (valid(a) && valid(b) && (dt > 0L || dt == 0L && a == b) && budget.accept(b - a, dt)) {
                    usable[i] = true
                    i++
                    continue
                }
                // An unresolved backwards step makes the preceding reading suspect
                // too. Do not book a forward spike as valid distance.
                if (b < a && i > 0) usable[i - 1] = false
                // Re-anchor but do not grant another initial tolerance for bad data.
                budget = CounterDeltaBudget(300.0, 0.0, 3.0)
                i++
            }
            return OdometerAudit(usable, totalPlausible)
        }
    }
}
