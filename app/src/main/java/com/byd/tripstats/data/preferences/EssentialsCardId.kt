package com.byd.tripstats.data.preferences

/**
 * The cards the Essentials layout can show in its row under the trip card. Persisted by [name] (see
 * `PreferencesManager.essentialsCards`), so a constant must never be renamed; a removed one is mapped
 * in [REPLACED]. The first five are the defaults, the rest the Cards layout's ([DashboardCardId]),
 * offered for those who want them back. The Edit dialog lists them in this order.
 */
enum class EssentialsCardId {
    BATTERY_TEMP,
    HV_12V,
    MOTORS,
    ALTITUDE_INCLINE,
    ENVIRONMENT,
    TYRES,
    DRIVING,
    ODOMETER,
    DISCHARGE;

    companion object {
        /** The row holds this many at most: five across a full-width screen. */
        const val MAX_SHOWN = 5

        /**
         * Shown until the driver chooses: what the car's own cluster doesn't show. Tyres are left out
         * as the cluster shows their pressures and temperatures.
         */
        val DEFAULT_SHOWN: List<EssentialsCardId> = listOf(BATTERY_TEMP, HV_12V, MOTORS, ALTITUDE_INCLINE, ENVIRONMENT)

        /**
         * Saved names of removed cards, and the card that took their place. AIR_QUALITY (particulates
         * inside, outside under them) went once Environment led with the same pair.
         */
        private val REPLACED = mapOf("AIR_QUALITY" to ENVIRONMENT)

        /**
         * The saved choice, in order: unknown names dropped, at most [MAX_SHOWN], and the default
         * when nothing (or nothing valid) was saved, so the row is never empty.
         */
        fun parseShown(csv: String?): List<EssentialsCardId> {
            val saved = csv?.split(',')
                ?.mapNotNull { name -> name.trim().let { n -> entries.firstOrNull { it.name == n } ?: REPLACED[n] } }
                ?.distinct()
                ?.take(MAX_SHOWN)
                .orEmpty()
            return saved.ifEmpty { DEFAULT_SHOWN }
        }

        fun toCsv(cards: List<EssentialsCardId>): String = cards.joinToString(",") { it.name }
    }
}
