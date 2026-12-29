package com.byd.tripstats.util

import android.content.Context
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.sdk.DiLink5Platform
import kotlinx.coroutines.CancellationException

/**
 * Notification access for the dashboard's music controls (`media/MusicControls`): Android lists the
 * media sessions only to an app with an approved notification listener.
 *
 * Its listener (`service/MusicAccessListenerService`, dilink3 build only) is switched off in the
 * manifest. Android checks the approval alone for the sessions, and has nothing to bind, so unlike
 * [BootAnchor]'s this one never restarts the app, and is safe in Deep Sleep. Checked on the Android 10
 * emulator (2026-12-24): sessions listed, no start within 20 s of a force-stop or after a reboot, where
 * an ordinary listener did start.
 *
 * Held while the music controls are shown, on DiLink-3 proper, whatever the background mode.
 */
object MusicAccess {
    const val COMPONENT = "com.byd.tripstats/com.byd.tripstats.service.MusicAccessListenerService"

    /** DiLink-3 proper: elsewhere the music controls see Spotify only. */
    val isSupported: Boolean get() = !DiLink5Platform.isDiLink5 && !DiLink5Platform.isPostDiLink3

    fun shouldHoldAccess(classicDiLink3: Boolean, controlsShown: Boolean): Boolean = classicDiLink3 && controlsShown

    /** Brings the access in step with the setting. True when it is held afterwards. Never throws. */
    suspend fun sync(context: Context): Boolean {
        val app = context.applicationContext
        return try {
            val want = shouldHoldAccess(isSupported, PreferencesManager(app).getCachedMusicControlsShown())
            BootAnchor.setAccess(app, COMPONENT, want, "the music controls")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagLog.event(app, "MusicAccess", "sync failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }
}
