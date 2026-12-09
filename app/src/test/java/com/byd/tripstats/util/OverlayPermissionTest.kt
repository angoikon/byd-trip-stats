package com.byd.tripstats.util

import android.app.AppOpsManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [overlayVerdict]: an explicit app-op verdict wins over Settings.canDrawOverlays. */
class OverlayPermissionTest {

    @Test fun `an explicit allow or refusal wins`() {
        assertTrue(overlayVerdict(AppOpsManager.MODE_ALLOWED, frameworkSays = false))
        assertFalse(overlayVerdict(AppOpsManager.MODE_IGNORED, frameworkSays = true))
        assertFalse(overlayVerdict(AppOpsManager.MODE_ERRORED, frameworkSays = true))
    }

    @Test fun `otherwise Android's own answer`() {
        assertTrue(overlayVerdict(AppOpsManager.MODE_DEFAULT, frameworkSays = true))
        assertFalse(overlayVerdict(AppOpsManager.MODE_DEFAULT, frameworkSays = false))
        assertTrue(overlayVerdict(AppOpsManager.MODE_FOREGROUND, frameworkSays = true))
        assertFalse(overlayVerdict(null, frameworkSays = false))
    }
}
