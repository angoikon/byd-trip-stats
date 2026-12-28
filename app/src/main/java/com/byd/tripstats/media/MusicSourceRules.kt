package com.byd.tripstats.media

import androidx.compose.runtime.Immutable

/** BYD's own player for the radio, Bluetooth, USB and local files: one media session for all of them. */
internal const val BYD_MEDIA_PACKAGE = "com.byd.mediacenter"

/** Android's side of Bluetooth audio, which can list a session of its own beside BYD's. */
internal const val ANDROID_BLUETOOTH_PACKAGE = "com.android.bluetooth"

/** What BYD's player can be asked for by name; [mediaMode] is the number its screen takes. */
enum class BydSource(internal val mediaMode: Int) { RADIO(0), BLUETOOTH(8) }

/** One line of the source list. */
@Immutable
data class MusicSource(
    val packageName: String,
    /** Set for BYD's own sources, which share a package. */
    val byd: BydSource?,
    val appName: String,
    /** The one the controls show now. */
    val current: Boolean,
    /** Getting there takes BYD's screen, which covers the dashboard for a moment. */
    val needsScreen: Boolean,
)

/**
 * Whether BYD's player is on [wanted], from the mode and source it puts in its metadata: 0 is the
 * radio, 1 is music with source 3 for Bluetooth. Null when it doesn't say.
 */
internal fun isBydSource(wanted: BydSource, mode: Long?, source: Long?): Boolean? = when {
    mode == null -> null
    wanted == BydSource.RADIO -> mode == 0L
    else -> mode == 8L || (mode == 1L && source == 3L)
}

/** Players to list by their own name: not BYD's, Spotify or Bluetooth, which have lines of their own. */
internal fun otherPlayers(candidates: List<SessionCandidate>, ownPackage: String): List<String> {
    val known = setOf(BYD_MEDIA_PACKAGE, ANDROID_BLUETOOTH_PACKAGE, SPOTIFY_PACKAGE, SPOTIFY_BYD_LAUNCHER, ownPackage)
    return candidates.filter { it.hasTitle && it.packageName !in known }.map { it.packageName }.distinct()
}

/** How to get to a source. */
internal enum class SwitchStep {
    /** It has something to play: press play, the dashboard stays. */
    PLAY,

    /** Ask BYD's screen for it and come back once it plays. */
    BYD_SCREEN,

    /** Nothing loaded: open the app, for someone to choose what to play. */
    OPEN_APP,
}

internal fun switchStep(byd: Boolean, needsScreen: Boolean, hasTrack: Boolean): SwitchStep = when {
    byd -> if (needsScreen) SwitchStep.BYD_SCREEN else SwitchStep.PLAY
    hasTrack -> SwitchStep.PLAY
    else -> SwitchStep.OPEN_APP
}

/**
 * Whether the app may come back to the front after BYD's screen: never over the reversing camera, or
 * over anything else that was opened meanwhile. [screenInFront] is null where Android's record of it
 * can't be read, which leaves the gear.
 */
internal fun mayComeBack(gear: String?, screenInFront: String?, ownPackage: String): Boolean =
    gear != "R" && (screenInFront == null || screenInFront == BYD_MEDIA_PACKAGE || screenInFront == ownPackage)

/** A station of BYD's radio, as it reports it beside its play state: band 1 is FM, 2 AM; the frequency in kHz. */
internal data class RadioStation(val band: Int, val frequency: Int) {
    fun stored(): String = "$band:$frequency"

    companion object {
        fun fromStored(text: String): RadioStation? {
            val parts = text.split(':').mapNotNull(String::toIntOrNull)
            return if (parts.size == 2) RadioStation(parts[0], parts[1]) else null
        }
    }
}

/** Fewer known favourites than this, and the arrows go from station to station as BYD's own do. */
internal const val FAVOURITES_TO_STEP_THROUGH = 2

/** The favourite after [from], or before it, by frequency and round again at the end. Null when there is no other. */
internal fun favouriteFrom(favourites: Set<RadioStation>, from: RadioStation?, up: Boolean): RadioStation? {
    val order = compareBy(RadioStation::band, RadioStation::frequency)
    val sorted = favourites.filter { it != from }.sortedWith(order).let { if (up) it else it.reversed() }
    if (from == null) return sorted.firstOrNull()
    return sorted.firstOrNull { if (up) order.compare(it, from) > 0 else order.compare(it, from) < 0 } ?: sorted.firstOrNull()
}

/** FM/AM and DAB, by the mode in BYD's metadata: what the wheel's long press searches a station on. */
internal fun searchesStations(mode: Long?): Boolean = mode == 0L || mode == 9L
