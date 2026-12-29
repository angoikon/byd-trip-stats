package com.byd.tripstats.sdk

/** Raw reading at 0 A. */
private const val PACK_CURRENT_ZERO_RAW = 5000.0

/** −499 A to +1500 A: past what any BYD charges or draws at, and short of every no-data value. */
private val PACK_CURRENT_RAW_RANGE = 10.0..20_000.0

/**
 * Pack current in amps from the statistic device's battery-current event (DiLink 3), positive =
 * discharge and negative = regen or charging, as on DiLink 5; null for a no-data value.
 *
 * The raw value counts 0.1 A steps from 5000 = 0 A. Checked on the dev Seal's recorded trips
 * (2026-12-29): current × pack voltage adds up to 422.8 kWh over 105 trips against 423.7 kWh on the
 * car's own discharge counter, and to −77 kW on a DC charge the car put at 76 kW. A UK Seal's trip
 * agrees within 3 %, and an Atto 3 Premium owner read the same encoding out of Google Maps (#44).
 */
internal fun decodeStatisticPackCurrentAmps(raw: Double): Double? =
    if (raw in PACK_CURRENT_RAW_RANGE) (raw - PACK_CURRENT_ZERO_RAW) / 10.0 else null

/**
 * Whether the AC compressor is on, from `getAcCompressorMode` (SDK: 0 = off, 1 = on); null for
 * anything else, which is no reading. It means the AC is on, not how hard it works: the value stays
 * 1 while the compressor idles near the set temperature.
 *
 * With the car off it is off, whatever the getter says: BYD keeps answering with the last setting, so
 * a Seal put to sleep with the AC on went on reading 1 (2026-12-29). The AC started from the phone
 * still counts, as the car reads as on while it runs.
 */
internal fun acCompressorOnFrom(mode: Int?, carOn: Boolean): Boolean? = when (mode) {
    0 -> false
    1 -> carOn
    else -> null
}
