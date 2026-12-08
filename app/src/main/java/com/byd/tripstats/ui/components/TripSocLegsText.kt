package com.byd.tripstats.ui.components

import com.byd.tripstats.data.analysis.TripSocLegs
import kotlin.math.roundToInt

/**
 * A trip's SoC across the charges taken inside it, in whole percent: "33 → 15 · 76 → 8%" for one
 * stop, "99 → 36% · ⚡2" for more (the legs don't fit a list row then). Whole percent for the BMS
 * figures too — with decimals two legs no longer fit a third of a half-width card.
 */
fun tripSocLegsLabel(legs: TripSocLegs): String {
    fun p(v: Double) = v.roundToInt().toString()
    val first = legs.legs.first()
    val last = legs.legs.last()
    return if (legs.stops == 1) {
        "${p(first.first)} → ${p(first.second)} · ${p(last.first)} → ${p(last.second)}%"
    } else {
        "${p(first.first)} → ${p(last.second)}% · ⚡${legs.stops}"
    }
}

/** Every leg spelled out, for the trip screen and the shared text: "33 → 15 ⚡ 76 → 8%". */
fun tripSocLegsFull(legs: TripSocLegs, decimals: Int = 0): String {
    fun p(v: Double) = if (decimals == 0) v.roundToInt().toString() else "%.${decimals}f".format(v)
    return legs.legs.joinToString(" ⚡ ") { (from, to) -> "${p(from)} → ${p(to)}" } + "%"
}
