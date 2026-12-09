package com.byd.tripstats.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ScreenInFront] / [screenInFrontAfter]: which app's screen is in front, from Android's record.
 * The sequences are the Seal's own (2026-12-09): the camera view is com.byd.avc, the home screen
 * com.android.launcher3, and the screen leaving and the next one coming up share a moment.
 */
class CameraScreenWatchTest {

    private val avc = "com.byd.avc"
    private val launcher = "com.android.launcher3"
    private val nav = "com.telenav.app.arp"

    private fun up(at: Long, pkg: String) = ScreenChange(at, pkg, cameUp = true)
    private fun gone(at: Long, pkg: String) = ScreenChange(at, pkg, cameUp = false)

    /** A record and a reader that keeps what [ScreenInFront] asks for, like the real one. */
    private class Record {
        val changes = mutableListOf<ScreenChange>()
        val tracker = ScreenInFront(lookbackMs = 60 * 60_000L, settleMs = 5_000L)
        var lastFrom = 0L

        fun look(now: Long): String? {
            val from = tracker.readFrom(now)
            lastFrom = from
            tracker.update(now, changes.filter { it.atMs >= from && it.atMs < now }.sortedBy { it.atMs })
            return tracker.top
        }
    }

    @Test fun `cameras turned on over the home screen, then closed`() {
        val start = 1_000_000L
        val r = Record()
        assertNull(r.look(start))
        r.changes += listOf(gone(start + 100, launcher), up(start + 100, avc))
        assertEquals(avc, r.look(start + 500))
        assertEquals(avc, r.look(start + 12_000))
        // Closed: the camera pauses, the home screen comes up, the camera stops a second later.
        r.changes += listOf(gone(start + 12_100, avc), up(start + 12_100, launcher))
        assertEquals(launcher, r.look(start + 12_500))
    }

    @Test fun `the leaving screen filed after the one coming up still leaves the new one in front`() {
        assertEquals(nav, screenInFrontAfter(avc, listOf(up(10, nav), gone(10, avc))))
        assertEquals(nav, screenInFrontAfter(avc, listOf(gone(10, avc), up(10, nav))))
    }

    @Test fun `another screen leaving doesn't clear the camera`() {
        assertEquals(avc, screenInFrontAfter(null, listOf(gone(5, launcher), up(5, avc), gone(6, launcher))))
    }

    @Test fun `the camera found in the record at the first look`() {
        val start = 5_000_000L
        val r = Record()
        r.changes += listOf(up(start - 30 * 60_000L, nav), gone(start - 60_000L, nav), up(start - 60_000L, avc))
        assertEquals(avc, r.look(start))
        assertEquals(start - 60 * 60_000L, r.lastFrom)
    }

    @Test fun `a change filed late, after a look that ended past its time, is still seen`() {
        val start = 2_000_000L
        val r = Record()
        r.look(start)
        r.look(start + 1_000)
        // Came up at +900 but reached the record only after the look at +1000.
        r.changes += up(start + 900, avc)
        assertEquals(avc, r.look(start + 1_500))
    }

    @Test fun `each look reads only the last few seconds once settled`() {
        val start = 3_000_000L
        val r = Record()
        r.changes += up(start - 10 * 60_000L, nav)
        r.look(start)
        r.look(start + 20_000)
        assertEquals(start + 20_000 - 5_000, r.tracker.readFrom(start + 20_500))
        // And what was settled carries on: the nav app is still in front.
        assertEquals(nav, r.look(start + 20_500))
    }

    @Test fun `the clock going back starts over from the record`() {
        val start = 4_000_000L
        val r = Record()
        r.changes += up(start - 60_000L, avc)
        assertEquals(avc, r.look(start))
        r.look(start + 30_000)
        // Set back ten minutes: read the last hour again rather than nothing.
        val back = start - 10 * 60_000L
        r.changes.clear()
        r.changes += up(back - 1_000, nav)
        assertEquals(nav, r.look(back))
        assertEquals(back - 60 * 60_000L, r.lastFrom)
    }

    @Test fun `only BYD's camera screens count`() {
        assertTrue(isCameraScreen("com.byd.avc"))
        assertTrue(isCameraScreen("com.byd.avm"))
        assertFalse(isCameraScreen(launcher))
        assertFalse(isCameraScreen(nav))
        assertFalse(isCameraScreen(null))
    }

    @Test fun `a BYD camera app of a model not seen yet is known by its name`() {
        assertTrue(isCameraScreen("com.byd.apa"))
        assertTrue(isCameraScreen("com.byd.panorama"))
        assertTrue(isCameraScreen("com.byd.cameramanager"))
        assertTrue(isCameraScreen("com.ts.avm"))
    }

    @Test fun `names that only contain those letters don't count, nor other makers' cameras`() {
        // "apa" inside a word, and "camera" outside BYD's own apps.
        assertFalse(isCameraScreen("com.byd.capacity"))
        assertFalse(isCameraScreen("com.byd.tripstats"))
        assertFalse(isCameraScreen("com.android.camera2"))
        assertFalse(isCameraScreen("com.byd"))
    }
}
