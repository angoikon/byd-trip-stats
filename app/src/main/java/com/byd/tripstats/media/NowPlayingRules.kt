package com.byd.tripstats.media

import android.media.session.PlaybackState

/** Spotify as it ships on the head unit: the player, and BYD's app with the launcher icon in front of it. */
internal const val SPOTIFY_PACKAGE = "com.spotify.music"
internal const val SPOTIFY_BYD_LAUNCHER = "com.vivid.music.byd"

/** A media session as the choice in [pickSession] sees it. */
internal data class SessionCandidate(val packageName: String, val state: Int, val hasTitle: Boolean)

/** Playing, or on its way there: buffering and skipping between tracks still count. */
internal fun isActivelyPlaying(state: Int): Boolean = when (state) {
    PlaybackState.STATE_PLAYING,
    PlaybackState.STATE_BUFFERING,
    PlaybackState.STATE_CONNECTING,
    PlaybackState.STATE_FAST_FORWARDING,
    PlaybackState.STATE_REWINDING,
    PlaybackState.STATE_SKIPPING_TO_NEXT,
    PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
    else -> false
}

/**
 * Connecting without a track is a player that never got going: Spotify sat like that for minutes
 * after the dev Seal woke with another source chosen (2026-12-24).
 */
private fun playsNow(session: SessionCandidate): Boolean =
    isActivelyPlaying(session.state) && (session.hasTitle || session.state != PlaybackState.STATE_CONNECTING)

/**
 * Which session the controls follow: the index in [candidates], or null when there is nothing to show.
 *
 * Several stay listed at once: on the dev Seal, BYD's radio sits there paused while Spotify plays
 * (2026-12-23). So the one that plays wins, and between two that play, the one already [followed].
 * With none playing, the followed one stays (it was just paused, and is what play should resume),
 * then Spotify. Any other paused session is left out: it would show a radio nobody turned on.
 */
internal fun pickSession(candidates: List<SessionCandidate>, followed: String?): Int? {
    fun first(match: (SessionCandidate) -> Boolean): Int? = candidates.indexOfFirst(match).takeIf { it >= 0 }
    return first { playsNow(it) && it.packageName == followed }
        ?: first { playsNow(it) }
        ?: first { it.hasTitle && it.packageName == followed }
        ?: first { it.hasTitle && it.packageName == SPOTIFY_PACKAGE }
}

/**
 * Whether what the player reports now is the track shown with something missing, rather than another
 * one: its title gone, or its length. Spotify reloads the track on every seek (dev Seal, 2026-12-23)
 * and says nothing complete about it for about half a second.
 */
internal fun isGap(shownTitle: String?, shownDurationMs: Long, title: String?, durationMs: Long): Boolean =
    shownTitle != null && (title == null || (title == shownTitle && shownDurationMs > 0 && durationMs <= 0))

/** What the player says it accepts right now. */
internal data class PlayerActions(
    val playPause: Boolean,
    val previous: Boolean,
    val next: Boolean,
    val seek: Boolean,
)

internal fun playerActions(actions: Long, playing: Boolean, durationMs: Long): PlayerActions {
    fun has(action: Long) = actions and action != 0L
    return PlayerActions(
        playPause = has(PlaybackState.ACTION_PLAY_PAUSE) ||
            has(if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY),
        previous = has(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
        next = has(PlaybackState.ACTION_SKIP_TO_NEXT),
        seek = durationMs > 0 && has(PlaybackState.ACTION_SEEK_TO),
    )
}

/**
 * Where the track is at [nowMs] (elapsed realtime). A player reports its position only when it
 * changes course (play, pause, seek), so the rest is counted from there.
 */
internal fun positionAt(reportedMs: Long, reportedAtMs: Long, speed: Float, playing: Boolean, durationMs: Long, nowMs: Long): Long {
    val moved = if (playing && reportedAtMs > 0) ((nowMs - reportedAtMs).coerceAtLeast(0) * speed).toLong() else 0L
    val position = (reportedMs + moved).coerceAtLeast(0)
    return if (durationMs > 0) position.coerceAtMost(durationMs) else position
}

/** The first text that isn't blank: BYD's radio reports its artist as a single space. */
internal fun firstText(vararg texts: CharSequence?): String? =
    texts.firstNotNullOfOrNull { text -> text?.toString()?.trim()?.takeIf { it.isNotEmpty() } }

/** Covers are read from the player's own provider only; a web address is never fetched. */
internal fun isLocalCover(uri: String?): Boolean = uri?.startsWith("content://") == true

/** The power of two to shrink a picture by so its longer side comes down to about [targetPx]. */
internal fun coverSampleSize(width: Int, height: Int, targetPx: Int): Int {
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= targetPx) sample *= 2
    return sample
}

/** 3:07, or 1:02:45 from an hour. */
internal fun formatTrackTime(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    val (h, m, s) = Triple(total / 3600, total % 3600 / 60, total % 60)
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}
