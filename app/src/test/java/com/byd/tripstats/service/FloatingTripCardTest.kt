package com.byd.tripstats.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [floatingTripCardHiddenBecause]: when the trip card floats over other apps. Pure JVM. */
class FloatingTripCardTest {

    private fun hidden(
        enabled: Boolean = true,
        buildSupports: Boolean = true,
        essentialsShown: Boolean = true,
        canDrawOverlays: Boolean = true,
        gearReported: Boolean = true,
        gear: String? = "D",
        carOn: Boolean = true,
        appOnScreen: Boolean = false,
        cameraOnScreen: Boolean = false,
    ) = floatingTripCardHiddenBecause(
        enabled, buildSupports, essentialsShown, canDrawOverlays, gearReported, gear, carOn, appOnScreen,
        cameraOnScreen = { cameraOnScreen },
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

    @Test fun `never where R can't be told from D`() {
        assertEquals("gear not reported", hidden(gearReported = false, gear = "D"))
    }

    @Test fun `not while the app is on screen, so it never shows twice`() {
        assertEquals("app on screen", hidden(appOnScreen = true))
    }

    @Test fun `not while the car's camera view is in front, R or not`() {
        assertEquals("camera on screen", hidden(cameraOnScreen = true))
        assertEquals("camera on screen", hidden(gear = "D", cameraOnScreen = true))
        assertEquals("camera on screen", hidden(gear = "P", cameraOnScreen = true))
    }

    @Test fun `the camera is asked last, as it reads Android's record`() {
        var asked = false
        val reason = floatingTripCardHiddenBecause(
            enabled = true, buildSupports = true, essentialsShown = true, canDrawOverlays = true,
            gearReported = true, gear = "D", carOn = false, appOnScreen = false,
            cameraOnScreen = { asked = true; true },
        )
        assertEquals("car off", reason)
        assertEquals(false, asked)
    }

    @Test fun `not with the car off`() {
        assertEquals("car off", hidden(carOn = false, gear = "P"))
    }

    @Test fun `only once chosen, with Essentials the layout and the permission granted`() {
        assertEquals("off", hidden(enabled = false))
        assertEquals("Essentials isn't the layout", hidden(essentialsShown = false))
        assertEquals("no display-over-apps permission", hidden(canDrawOverlays = false))
    }

    @Test fun `never on a DiLink-5 build`() {
        assertEquals("not on this build", hidden(buildSupports = false))
    }

    @Test fun `turned off wins over everything, so nothing is logged for drivers who never chose it`() {
        assertEquals("off", hidden(enabled = false, gear = "R", carOn = false, appOnScreen = true))
    }

    @Test fun `a pinch stays within three quarters and one and four tenths of the card's size`() {
        assertEquals(0.75f, FloatingTripCardPrefs.clampScale(0.3f), 0f)
        assertEquals(1.4f, FloatingTripCardPrefs.clampScale(3f), 0f)
        assertEquals(1.1f, FloatingTripCardPrefs.clampScale(1.1f), 0f)
        assertEquals(1f, FloatingTripCardPrefs.clampScale(Float.NaN), 0f)
    }
}
