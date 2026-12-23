package com.byd.tripstats.media

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which player the top bar's music controls follow, and what they offer. Pure JVM. */
class NowPlayingRulesTest {

    private val radio = "com.byd.mediacenter"
    private val tidal = "com.aspiro.tidal"
    private fun playing(pkg: String) = SessionCandidate(pkg, PlaybackState.STATE_PLAYING, hasTitle = true)
    private fun paused(pkg: String, title: Boolean = true) = SessionCandidate(pkg, PlaybackState.STATE_PAUSED, title)

    // What the dev Seal listed on 2026-12-23: Spotify playing, the radio paused, Bluetooth disconnected.
    private val bluetooth = SessionCandidate("com.android.bluetooth", PlaybackState.STATE_ERROR, hasTitle = false)

    @Test fun `the player that plays wins, wherever it is in the list`() {
        assertEquals(0, pickSession(listOf(playing(SPOTIFY_PACKAGE), paused(radio), bluetooth), followed = null))
        assertEquals(1, pickSession(listOf(paused(radio), playing(SPOTIFY_PACKAGE), bluetooth), followed = radio))
    }

    @Test fun `another player that starts takes over from the paused one`() {
        assertEquals(1, pickSession(listOf(paused(SPOTIFY_PACKAGE), playing(tidal)), followed = SPOTIFY_PACKAGE))
    }

    @Test fun `of two that play, the one already followed stays`() {
        assertEquals(1, pickSession(listOf(playing(SPOTIFY_PACKAGE), playing(tidal)), followed = tidal))
    }

    @Test fun `paused, the player stays so play resumes it`() {
        assertEquals(1, pickSession(listOf(paused(SPOTIFY_PACKAGE), paused(radio)), followed = radio))
    }

    @Test fun `a radio nobody turned on is not shown`() {
        assertNull(pickSession(listOf(paused(radio), bluetooth), followed = null))
        assertEquals(1, pickSession(listOf(paused(radio), paused(SPOTIFY_PACKAGE)), followed = null))
    }

    @Test fun `an open Spotify with no track yet is nothing playing`() {
        assertNull(pickSession(listOf(paused(SPOTIFY_PACKAGE, title = false)), followed = SPOTIFY_PACKAGE))
        assertNull(pickSession(emptyList(), followed = SPOTIFY_PACKAGE))
    }

    @Test fun `skipping and buffering count as playing, so the controls don't jump between tracks`() {
        assertTrue(isActivelyPlaying(PlaybackState.STATE_SKIPPING_TO_NEXT))
        assertTrue(isActivelyPlaying(PlaybackState.STATE_BUFFERING))
        assertFalse(isActivelyPlaying(PlaybackState.STATE_PAUSED))
        assertFalse(isActivelyPlaying(PlaybackState.STATE_NONE))
    }

    @Test fun `Spotify's own list of actions offers everything`() {
        // As the dev Seal reported it, playing.
        val a = playerActions(2_506_550L, playing = true, durationMs = 120_014)
        assertEquals(PlayerActions(playPause = true, previous = true, next = true, seek = true), a)
    }

    @Test fun `BYD's radio has no seek`() {
        assertEquals(PlayerActions(playPause = true, previous = true, next = true, seek = false), playerActions(182L, playing = false, durationMs = 0))
    }

    @Test fun `a player that can only pause offers no play once paused`() {
        assertTrue(playerActions(PlaybackState.ACTION_PAUSE, playing = true, durationMs = 0).playPause)
        assertFalse(playerActions(PlaybackState.ACTION_PAUSE, playing = false, durationMs = 0).playPause)
        assertFalse(playerActions(0L, playing = true, durationMs = 1000).seek)
    }

    @Test fun `the position runs on from the last report, and stops at the end or when paused`() {
        assertEquals(13_428, positionAt(9_428, 1_000, 1f, playing = true, durationMs = 120_014, nowMs = 5_000))
        assertEquals(9_428, positionAt(9_428, 1_000, 1f, playing = false, durationMs = 120_014, nowMs = 5_000))
        assertEquals(120_014, positionAt(119_000, 1_000, 1f, playing = true, durationMs = 120_014, nowMs = 60_000))
        assertEquals(9_428, positionAt(9_428, 0, 1f, playing = true, durationMs = 120_014, nowMs = 5_000))
    }

    @Test fun `blank texts are skipped`() {
        assertEquals("BEST 926", firstText(null, " ", " BEST 926 "))
        assertNull(firstText(" ", null))
    }

    @Test fun `only covers on the device are read`() {
        assertTrue(isLocalCover("content://com.spotify.music.mediaapi/x?transformation=NONE"))
        assertFalse(isLocalCover("https://i.scdn.co/image/x"))
        assertFalse(isLocalCover("file:///sdcard/x.png"))
        assertFalse(isLocalCover(null))
    }

    @Test fun `a cover is shrunk to about the size shown, never below it`() {
        assertEquals(1, coverSampleSize(300, 300, 512))
        assertEquals(1, coverSampleSize(1000, 1000, 512))
        assertEquals(2, coverSampleSize(1024, 1024, 512))
        assertEquals(4, coverSampleSize(3000, 2000, 512))
    }

    @Test fun `track times`() {
        assertEquals("0:09", formatTrackTime(9_428))
        assertEquals("2:00", formatTrackTime(120_014))
        assertEquals("1:02:45", formatTrackTime(3_765_000))
    }

    @Test fun `a track whose title or length is missing for a moment is still the same one`() {
        assertTrue(isGap("Song", 200_000, title = null, durationMs = 0))
        assertTrue(isGap("Song", 200_000, title = "Song", durationMs = 0))
    }

    @Test fun `another track, a complete one, or a station without a length isn't a gap`() {
        assertFalse(isGap("Song", 200_000, title = "Song", durationMs = 200_000))
        assertFalse(isGap("Song", 200_000, title = "Next", durationMs = 0))
        assertFalse(isGap("Station", 0, title = "Station", durationMs = 0))
        assertFalse(isGap(null, 0, title = null, durationMs = 0))
    }
}
