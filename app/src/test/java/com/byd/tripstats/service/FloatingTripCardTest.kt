package com.byd.tripstats.service

import com.byd.tripstats.data.repository.carOnForDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [floatingTripCardHiddenBecause] and the card's other rules: when it floats over other apps. Pure JVM. */
class FloatingTripCardTest {

    private fun hidden(
        enabled: Boolean = true,
        essentialsShown: Boolean = true,
        canDrawOverlays: Boolean = true,
        gearReported: Boolean = true,
        gear: String? = "D",
        carOn: Boolean = true,
        appOnScreen: Boolean = false,
        closed: Boolean = false,
        camera: CameraLook = CameraLook.OTHER,
    ) = floatingTripCardHiddenBecause(
        enabled, essentialsShown, canDrawOverlays, gearReported, gear, carOn, appOnScreen, closed,
        camera = { camera },
    )

    @Test fun `shows while driving with the app off screen`() {
        assertNull(hidden())
    }

    @Test fun `shows in P and N too`() {
        assertNull(hidden(gear = "P"))
        assertNull(hidden(gear = "N"))
    }

    @Test fun `never in R`() {
        assertEquals("in R", hidden(gear = "R"))
    }

    @Test fun `not while the app is on screen, so it never shows twice`() {
        assertEquals("app on screen", hidden(appOnScreen = true))
    }

    @Test fun `not while the car's camera view is in front, R or not`() {
        assertEquals("camera on screen", hidden(camera = CameraLook.CAMERA))
        assertEquals("camera on screen", hidden(gear = "D", camera = CameraLook.CAMERA))
        assertEquals("camera on screen", hidden(gear = "P", camera = CameraLook.CAMERA))
    }

    @Test fun `where the gear is reported, the gear rule is enough without the camera watch`() {
        assertNull(hidden(gearReported = true, camera = CameraLook.BLIND))
    }

    @Test fun `where the gear isn't reported (DiLink 5), only with the camera watch seeing`() {
        assertEquals(
            "no gear reading, and the camera watch can't see yet",
            hidden(gearReported = false, camera = CameraLook.BLIND),
        )
        assertNull(hidden(gearReported = false, camera = CameraLook.OTHER))
        // DiLink 5's reverse: no R, but the camera view comes up.
        assertEquals("camera on screen", hidden(gearReported = false, gear = "D", camera = CameraLook.CAMERA))
    }

    @Test fun `the camera is asked last, as it reads Android's record`() {
        var asked = false
        val reason = floatingTripCardHiddenBecause(
            enabled = true, essentialsShown = true, canDrawOverlays = true,
            gearReported = true, gear = "D", carOn = false, appOnScreen = false, closed = false,
            camera = { asked = true; CameraLook.CAMERA },
        )
        assertEquals("car off", reason)
        assertFalse(asked)
    }

    @Test fun `not with the car off`() {
        assertEquals("car off", hidden(carOn = false, gear = "P"))
    }

    @Test fun `not once the driver has closed it`() {
        assertEquals("closed by the driver", hidden(closed = true))
    }

    @Test fun `only once chosen, with Essentials the layout and the permission granted`() {
        assertEquals("off", hidden(enabled = false))
        assertEquals("Essentials isn't the layout", hidden(essentialsShown = false))
        assertEquals("no display-over-apps permission", hidden(canDrawOverlays = false))
    }

    @Test fun `turned off wins over everything, so nothing is logged for drivers who never chose it`() {
        assertEquals("off", hidden(enabled = false, gear = "R", carOn = false, appOnScreen = true, closed = true))
    }

    // ── Car-on ──────────────────────────────────────────────────────────────

    @Test fun `DiLink 5 at a red light - the power level keeps it up`() {
        assertTrue(carOnForDisplay(isCarOn = false, isDiLink5 = true, powerLevel = 2, standstillHeld = false))
        assertTrue(carOnForDisplay(isCarOn = false, isDiLink5 = true, powerLevel = null, standstillHeld = true))
    }

    @Test fun `DiLink 5 switched off, or the level unread, at a standstill - off`() {
        assertFalse(carOnForDisplay(isCarOn = false, isDiLink5 = true, powerLevel = 0, standstillHeld = false))
        assertFalse(carOnForDisplay(isCarOn = false, isDiLink5 = true, powerLevel = null, standstillHeld = false))
    }

    @Test fun `DiLink 3 keeps its own car-on - the power level already counts there`() {
        assertFalse(carOnForDisplay(isCarOn = false, isDiLink5 = false, powerLevel = 2, standstillHeld = false))
        assertTrue(carOnForDisplay(isCarOn = true, isDiLink5 = false, powerLevel = 0, standstillHeld = false))
    }

    // ── × and _ ─────────────────────────────────────────────────────────────

    @Test fun `× lasts through a red light and comes back after a switch-off`() {
        val d = CardDismissal(offMs = 30_000L)
        d.close()
        assertNull(d.update(carOn = false, appOnScreen = false, nowMs = 1_000L))
        assertNull(d.update(carOn = false, appOnScreen = false, nowMs = 20_000L))
        assertNull(d.update(carOn = true, appOnScreen = false, nowMs = 21_000L))
        assertTrue(d.closed)
        d.update(carOn = false, appOnScreen = false, nowMs = 100_000L)
        assertEquals("× (car off)", d.update(carOn = false, appOnScreen = false, nowMs = 130_000L))
        assertFalse(d.closed)
    }

    @Test fun `opening the app brings a closed card back, and leaves the bubble a bubble`() {
        val d = CardDismissal(offMs = 30_000L)
        d.close()
        d.minimise()
        assertEquals("× (app opened)", d.update(carOn = true, appOnScreen = true, nowMs = 1_000L))
        assertFalse(d.closed)
        assertTrue(d.minimised)
    }

    @Test fun `the bubble lasts until tapped or the car is switched off`() {
        val d = CardDismissal(offMs = 30_000L)
        d.minimise()
        d.update(carOn = true, appOnScreen = false, nowMs = 1_000L)
        assertTrue(d.minimised)
        d.restore()
        assertFalse(d.minimised)
        d.minimise()
        d.update(carOn = false, appOnScreen = false, nowMs = 2_000L)
        assertEquals("_ (car off)", d.update(carOn = false, appOnScreen = false, nowMs = 32_000L))
        assertFalse(d.minimised)
    }

    @Test fun `nothing to forget, nothing logged`() {
        val d = CardDismissal(offMs = 30_000L)
        d.update(carOn = false, appOnScreen = true, nowMs = 1_000L)
        assertNull(d.update(carOn = false, appOnScreen = false, nowMs = 60_000L))
    }

    // ── Size ────────────────────────────────────────────────────────────────

    @Test fun `the card stays within three quarters and one and four tenths of its size`() {
        assertEquals(0.75f, FloatingTripCardPrefs.clampScale(0.3f), 0f)
        assertEquals(1.4f, FloatingTripCardPrefs.clampScale(3f), 0f)
        assertEquals(1.1f, FloatingTripCardPrefs.clampScale(1.1f), 0f)
        assertEquals(1f, FloatingTripCardPrefs.clampScale(Float.NaN), 0f)
    }

    @Test fun `the corner arrow dragged along the diagonal - the corner follows the finger`() {
        // 864 × 399 px window (the full card on the Seal at 1.5 density), dragged 10 % of its size out.
        assertEquals(1.1f, resizedScale(1f, 864, 399, dx = 86.4f, dy = 39.9f), 1e-4f)
        assertEquals(0.9f, resizedScale(1f, 864, 399, dx = -86.4f, dy = -39.9f), 1e-4f)
        // Across the diagonal: no change.
        assertEquals(1f, resizedScale(1f, 100, 100, dx = 50f, dy = -50f), 1e-4f)
    }

    @Test fun `the corner arrow stays within the limits`() {
        assertEquals(1.4f, resizedScale(1.2f, 800, 400, dx = 2000f, dy = 1000f), 0f)
        assertEquals(0.75f, resizedScale(0.8f, 800, 400, dx = -2000f, dy = -1000f), 0f)
        assertEquals(1f, resizedScale(1f, 0, 0, dx = 10f, dy = 10f), 0f)
    }

    // ── Crash guard ─────────────────────────────────────────────────────────

    @Test fun `a crash or an ANR turns the card off, a switch-off or an update doesn't`() {
        assertTrue(floatingCardCrashExit(4))   // CRASH
        assertTrue(floatingCardCrashExit(5))   // CRASH_NATIVE
        assertTrue(floatingCardCrashExit(6))   // ANR
        assertFalse(floatingCardCrashExit(10)) // USER_REQUESTED: BYD's force-stop at switch-off
        assertFalse(floatingCardCrashExit(2))  // SIGNALED
        assertFalse(floatingCardCrashExit(3))  // LOW_MEMORY
        assertFalse(floatingCardCrashExit(16)) // PACKAGE_UPDATED
    }
}
