package com.byd.tripstats.data.preferences

/**
 * The cards the Essentials layout can show in its row under the trip card. Persisted by [name] (see
 * `PreferencesManager.essentialsCards`), so a constant must never be renamed. The first five are its
 * own; the rest are the Cards layout's ([DashboardCardId]), offered for those who want them back.
 */
enum class EssentialsCardId {
    BATTERY_TEMP,
    HV_12V,
    MOTORS,
    ALTITUDE_INCLINE,
    AIR_QUALITY,
    TYRES,
    ENVIRONMENT,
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
        val DEFAULT_SHOWN: List<EssentialsCardId> = listOf(BATTERY_TEMP, HV_12V, MOTORS, ALTITUDE_INCLINE, AIR_QUALITY)

        /**
         * The saved choice, in order: unknown names dropped, at most [MAX_SHOWN], and the default
         * when nothing (or nothing valid) was saved, so the row is never empty.
         */
        fun parseShown(csv: String?): List<EssentialsCardId> {
            val saved = csv?.split(',')
                ?.mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }
                ?.distinct()
                ?.take(MAX_SHOWN)
                .orEmpty()
            return saved.ifEmpty { DEFAULT_SHOWN }
        }

        fun toCsv(cards: List<EssentialsCardId>): String = cards.joinToString(",") { it.name }
    }
}
