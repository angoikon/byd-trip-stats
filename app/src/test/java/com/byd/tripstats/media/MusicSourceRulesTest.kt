package com.byd.tripstats.media

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The source list of the larger music view, and how it gets to a source. Pure JVM. */
class MusicSourceRulesTest {

    private val own = "com.byd.tripstats"
    private fun session(pkg: String, title: Boolean = true) =
        SessionCandidate(pkg, PlaybackState.STATE_PAUSED, title)

    @Test fun `BYD's mode and source name the radio and Bluetooth`() {
        assertEquals(true, isBydSource(BydSource.RADIO, mode = 0, source = 0))
        assertEquals(true, isBydSource(BydSource.RADIO, mode = 0, source = null))
        assertEquals(true, isBydSource(BydSource.BLUETOOTH, mode = 1, source = 3))
        assertEquals(true, isBydSource(BydSource.BLUETOOTH, mode = 8, source = null))
    }

    @Test fun `USB, local files and DAB are neither`() {
        for ((mode, source) in listOf(1L to 0L, 1L to 1L, 1L to 2L, 9L to 0L, 2L to 3L)) {
            assertEquals(false, isBydSource(BydSource.RADIO, mode, source))
            assertEquals(false, isBydSource(BydSource.BLUETOOTH, mode, source))
        }
    }

    @Test fun `a player that doesn't say is neither yes nor no`() {
        assertNull(isBydSource(BydSource.RADIO, mode = null, source = null))
        assertNull(isBydSource(BydSource.BLUETOOTH, mode = null, source = 3))
    }

    @Test fun `other players are listed once, and only with something loaded`() {
        val list = listOf(
            session(BYD_MEDIA_PACKAGE), session(SPOTIFY_PACKAGE), session(ANDROID_BLUETOOTH_PACKAGE), session(own),
            session("com.aspiro.tidal"), session("com.aspiro.tidal"), session("org.videolan.vlc", title = false),
        )
        assertEquals(listOf("com.aspiro.tidal"), otherPlayers(list, own))
    }

    @Test fun `what is loaded is told to play, without leaving the dashboard`() {
        assertEquals(SwitchStep.PLAY, switchStep(byd = false, needsScreen = false, hasTrack = true))
        assertEquals(SwitchStep.PLAY, switchStep(byd = true, needsScreen = false, hasTrack = true))
        // Bluetooth has no title until the phone sends one.
        assertEquals(SwitchStep.PLAY, switchStep(byd = true, needsScreen = false, hasTrack = false))
    }

    @Test fun `another of BYD's sources takes its screen, a player with nothing loaded its app`() {
        assertEquals(SwitchStep.BYD_SCREEN, switchStep(byd = true, needsScreen = true, hasTrack = true))
        assertEquals(SwitchStep.OPEN_APP, switchStep(byd = false, needsScreen = false, hasTrack = false))
    }

    @Test fun `never back over the reversing camera or another app`() {
        assertTrue(mayComeBack("D", BYD_MEDIA_PACKAGE, own))
        assertTrue(mayComeBack(null, null, own))
        // Android files a change of screen a moment late: still ours.
        assertTrue(mayComeBack("P", own, own))
        assertFalse(mayComeBack("R", BYD_MEDIA_PACKAGE, own))
        assertFalse(mayComeBack("R", null, own))
        assertFalse(mayComeBack("P", "com.byd.avc", own))
        assertFalse(mayComeBack("D", "com.google.android.apps.maps", own))
    }

    // The dev Seal, 2026-12-24: woken with the radio chosen, Spotify stays at "connecting" with no track.
    @Test fun `a Spotify that never got going isn't playing`() {
        val stuck = SessionCandidate(SPOTIFY_PACKAGE, PlaybackState.STATE_CONNECTING, hasTitle = false)
        assertNull(pickSession(listOf(session(BYD_MEDIA_PACKAGE), stuck), followed = null))
        assertEquals(1, pickSession(listOf(stuck, session(BYD_MEDIA_PACKAGE)), followed = BYD_MEDIA_PACKAGE))
        val playing = SessionCandidate(BYD_MEDIA_PACKAGE, PlaybackState.STATE_PLAYING, hasTitle = true)
        assertEquals(1, pickSession(listOf(stuck, playing), followed = SPOTIFY_PACKAGE))
    }

    @Test fun `only the radio and DAB search for stations`() {
        for (mode in listOf(0L, 9L)) assertTrue(searchesStations(mode))
        for (mode in listOf(null, 1L, 2L, 8L)) assertFalse(searchesStations(mode))
    }

    @Test fun `another station that plays means one was chosen`() {
        val before = RadioStation(band = 1, frequency = 92_600)
        val other = RadioStation(band = 1, frequency = 101_300)
        assertTrue(choseAnotherStation(before, other, playing = true, searching = false))
        assertTrue(choseAnotherStation(before, before.copy(band = 2), playing = true, searching = false))
        assertFalse(choseAnotherStation(before, before, playing = true, searching = false))
        assertFalse(choseAnotherStation(before, other, playing = false, searching = false))
        assertFalse(choseAnotherStation(before, other, playing = true, searching = true))
    }

    @Test fun `a radio that doesn't name its station never brings the app back`() {
        val station = RadioStation(band = 1, frequency = 92_600)
        assertFalse(choseAnotherStation(null, station, playing = true, searching = false))
        assertFalse(choseAnotherStation(station, null, playing = true, searching = false))
    }
}
