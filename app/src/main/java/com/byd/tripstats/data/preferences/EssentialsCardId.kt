package com.byd.tripstats.data.preferences

/**
 * The cards the Essentials layout can show in its row under the trip card. Persisted by [name] (see
 * `PreferencesManager.essentialsCards`), so a constant must never be renamed; a removed one is mapped
 * in [REPLACED]. The first five are the defaults; then the instant consumption, the other layouts'
 * Power tile in its second view (Essentials leaves out the power, which the car's cluster shows); the
 * rest the Cards layout's ([DashboardCardId]), offered for those who want them back. The Edit dialog
 * lists them in this order.
 */
enum class EssentialsCardId {
    BATTERY_TEMP,
    HV_12V,
    MOTORS,
    ALTITUDE_INCLINE,
    ENVIRONMENT,
    CONSUMPTION,
    TYRES,
    DRIVING,
    ODOMETER,
    DISCHARGE;

    companion object {
        /**
         * The driver chooses this many at most: split screen shows them in three pairs, and the
         * full-width row the first [MAX_IN_ROW].
         */
        const val MAX_SHOWN = 6

        /** The full-width row holds this many: five across. A sixth shows in split screen only. */
        const val MAX_IN_ROW = 5

        /**
         * Shown until the driver chooses: what the car's own cluster doesn't show, and the instant
         * consumption sixth, for split screen's three pairs. Tyres are left out as the cluster shows
         * their pressures and temperatures.
         */
        val DEFAULT_SHOWN: List<EssentialsCardId> =
            listOf(BATTERY_TEMP, HV_12V, MOTORS, ALTITUDE_INCLINE, ENVIRONMENT, CONSUMPTION)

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
