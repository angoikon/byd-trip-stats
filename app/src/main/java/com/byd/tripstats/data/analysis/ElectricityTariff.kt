package com.byd.tripstats.data.analysis

import com.byd.tripstats.data.local.entity.ChargingSessionEntity

/** How a charge was fed: through the car's on-board charger (AC), or straight into the pack (DC). */
enum class ChargeType {
    AC, DC;

    companion object {
        /**
         * A charge that went above this was DC. No BYD has an on-board charger above 11 kW (checked
         * 2026-12); the extra 1 kW is for mains above 230 V, where 3 × 16 A gives 11.5 kW at 240 V.
         * Not 22 kW, the most a three-phase wallbox offers: a slow DC charge can stay below that
         * (18–20 kW seen). A BYD with a 22 kW on-board charger would need this raised.
         */
        const val AC_MAX_KW = 12.0

        /**
         * The type of a charge, worked out from its power because no car reports it reliably.
         *
         * [peakKw] decides when there is one. A *Reconstructed* charge has none, so its average is
         * used: kWh added over its duration. On the dev Seal (95 charges, to 2026-09) every recorded
         * AC charge peaked at 10.2 kW or less and every DC one at 49.9 kW or more, and three of the
         * 15 reconstructed ones averaged 56 kW and up.
         *
         * Two DC charges read as AC: one on a charger (or a PHEV) that never exceeds 12 kW, and a
         * reconstructed one after which the car stayed parked, since its duration includes the
         * parking. The price entered on the charge covers both.
         *
         * Null while there is nothing to go by, as in the first moments of a charge. The web
         * companion holds the same rule (`chargeType` in docs/pwa/index.html).
         */
        fun of(peakKw: Double, kwhAdded: Double?, durationMs: Long?): ChargeType? {
            val kw = when {
                peakKw > 0.0 -> peakKw
                kwhAdded != null && kwhAdded > 0.0 && durationMs != null && durationMs > 0L ->
                    kwhAdded / (durationMs / 3_600_000.0)
                else -> return null
            }
            return if (kw > AC_MAX_KW) DC else AC
        }
    }
}

/**
 * The electricity prices from Settings, in currency/kWh, for the charges without a price of their
 * own. 0 is "not set" for both.
 *
 * [dc] prices DC charges and only refines [standard]: unset, or with no [standard] price, DC
 * charges cost what the others do. (With a DC price alone, home charges would count as free.)
 */
data class ElectricityTariff(val standard: Double, val dc: Double = 0.0) {

    /** The DC price in force, or null when DC charges cost the standard price. */
    val dcInForce: Double? get() = dc.takeIf { it > 0.0 && standard > 0.0 }

    /** What the settings say this charge cost per kWh, whatever its own price; 0 when not set. */
    fun estimateFor(session: ChargingSessionEntity): Double =
        dcInForce?.takeIf { session.chargeType == ChargeType.DC } ?: standard

    /** The charge's own price when it has one (0.0 is a valid "free"), else the estimate; null without either. */
    fun rateFor(session: ChargingSessionEntity): Double? =
        session.pricePerKwh ?: estimateFor(session).takeIf { it > 0.0 }
}
