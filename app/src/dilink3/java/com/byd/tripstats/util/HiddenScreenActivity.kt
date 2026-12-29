package com.byd.tripstats.util

import android.app.Activity
import android.os.Bundle
import android.view.Display

/**
 * An empty screen the daemon opens on its hidden display, to have a task there that BYD's radio screen
 * can then open in without coming to the front ([HiddenRadioServer]). Goes with that display. Only the
 * daemon can open it: the manifest asks for a permission that adb's shell holds.
 */
class HiddenScreenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        if (windowManager.defaultDisplay.displayId == Display.DEFAULT_DISPLAY) finish()
    }
}
