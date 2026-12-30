package com.byd.tripstats.sdk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which head units count as a DiLink 50F: it opens features there, so an unknown unit must not match. */
class DiLink50FTest {

    @Test fun `the unit of a 2026 Atto 3 Premium matches`() {
        assertTrue(DiLink5Platform.isDiLink50F("D50F_LC for BYD AUTO", 33, "DiLink50_5.0UI"))
    }

    @Test fun `other platforms don't`() {
        assertFalse("DiLink 3 with the same vehicle type", DiLink5Platform.isDiLink50F("DiLink3.0", 29, "DiLink50_5.0UI"))
        assertFalse("Android 10", DiLink5Platform.isDiLink50F("D50F_LC for BYD AUTO", 29, "DiLink50_5.0UI"))
        assertFalse("DiLink 5", DiLink5Platform.isDiLink50F("D50F_LC for BYD AUTO", 30, "Di5.0"))
        assertFalse("DiLink 100", DiLink5Platform.isDiLink50F("DiLink100", 34, "DiLink100_5.0UI"))
        assertFalse("unknown", DiLink5Platform.isDiLink50F("", 33, ""))
    }
}
