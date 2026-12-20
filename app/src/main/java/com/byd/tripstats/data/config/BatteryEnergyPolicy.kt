package com.byd.tripstats.data.config

/** Shared calculation policy. A missing/invalid SDK reading is not a measured zero. */
internal object BatteryEnergyPolicy {
    fun validSoc(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..100.0 }

    /** PHEV reserve calibrations use panel SoC; BEVs retain the BMS-first policy.
     * Zero is ambiguous in the legacy telemetry schema, so prefer a positive alternate source. */
    fun rangeSoc(bms: Double, panel: Double, isPhev: Boolean): Double? {
        val first = validSoc(if (isPhev) panel else bms)
        val second = validSoc(if (isPhev) bms else panel)
        return first?.takeIf { it > 0.0 } ?: second?.takeIf { it > 0.0 } ?: first ?: second
    }

    fun validRemainingKwh(raw: Double?, soc: Double?, capacity: Double?, isPhev: Boolean): Double? {
        val value = raw?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        if (capacity != null && (!capacity.isFinite() || capacity <= 0.0 ||
                value > capacity * (if (isPhev) 1.0 else 1.05))) return null
        // Preserve the upstream PHEV percentage-as-kWh heuristic, consistently in both consumers.
        val validSoc = validSoc(soc)
        if (isPhev && validSoc != null && validSoc >= 10.0 && kotlin.math.abs(value - validSoc) < 5.0) return null
        return value
    }

    fun reserveEnergyKwh(usable: Double, gross: Double?, soc: Double?, reserve: Double?): Double? {
        val s = validSoc(soc) ?: return null
        if (!usable.isFinite() || usable <= 0.0 || gross == null || !gross.isFinite() || gross <= 0.0 ||
            reserve == null || !reserve.isFinite() || reserve !in 0.0..100.0) return null
        return (gross * ((s - reserve) / 100.0)).coerceIn(0.0, minOf(usable, gross))
    }

    fun projectionKwh(usable: Double, soc: Double?, raw: Double?, isPhev: Boolean,
                      gross: Double? = null, reserve: Double? = null): Double? {
        if (!usable.isFinite() || usable <= 0.0) return null
        if (isPhev) {
            validRemainingKwh(raw, soc, minOf(usable, gross?.takeIf { it.isFinite() && it > 0.0 } ?: usable), true)?.let { return it }
            reserveEnergyKwh(usable, gross, soc, reserve)?.let { return it }
        }
        // Compatibility fallback for vehicles without a calibrated reserve. It is not a BMS measurement.
        return validSoc(soc)?.let { usable * (it / 100.0) }
    }

    fun estimatedSoh(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 50.0..100.0 }
}
