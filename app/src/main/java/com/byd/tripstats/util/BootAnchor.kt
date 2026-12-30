package com.byd.tripstats.util

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.byd.tripstats.adb.AdbPermissionManager
import com.byd.tripstats.data.preferences.OffStateMode
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.sdk.DiLink5Platform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps notification access for the boot listener (`service/BootAnchorListenerService`, dilink3
 * build only) in step with the background mode, over the adb channel.
 *
 * Why: on DiLink-3 a head-unit boot with the car switched off — BYD's daily cloud restart of a parked
 * car among them — lands in BYD's QuickBoot state, where no broadcast may start an app (BOOT_COMPLETED
 * included), so the app and the Tailscale it launches stayed down until the car was next switched on.
 * Android binds an enabled notification listener at every boot regardless, which starts the app
 * (verified on the dev Seal, 2026-11-15: back 48 s after a reboot with the car off). It also brings the
 * app back ~11 s after BYD's switch-off sweep, where the background helper takes 60–90 s.
 *
 * Granted only in Always On, the one mode meant to keep running while parked: in Deep Sleep the
 * listener would restart the app after every switch-off and every boot, and that mode is meant to
 * stay dark — so leaving Always On withdraws it (a stored Minimal runs as Deep Sleep).
 *
 * Only on DiLink-3 proper and DiLink 50F, which has QuickBoot too: there, nothing started the app after
 * a cold boot, and the first 47 km of a morning went unrecorded (Atto 3 Premium, 2026-12-30). Not on
 * DiLink-5, which doesn't ship the listener, nor on DiLink-100, which has no QuickBoot.
 *
 * [sync] also keeps [MusicAccess] in step, which has a listener of its own and holds in Deep Sleep too.
 *
 * Idempotent and cheap when nothing needs changing: the current state is read locally and the shell
 * is used only to change it. Never throws; a channel that isn't up yet is retried by the next caller
 * (app start, the 15-minute watchdog, a mode change).
 */
object BootAnchor {
    private const val TAG = "BootAnchor"
    const val COMPONENT = "com.byd.tripstats/com.byd.tripstats.service.BootAnchorListenerService"

    /** Whether the boot listener should hold notification access. */
    fun shouldHoldAccess(hasQuickBoot: Boolean, mode: OffStateMode): Boolean =
        hasQuickBoot && mode == OffStateMode.ENABLED

    suspend fun sync(context: Context) {
        runCatching { syncInternal(context.applicationContext) }
            .onFailure { DiagLog.event(context.applicationContext, TAG, "sync failed: ${it.javaClass.simpleName}: ${it.message}") }
        MusicAccess.sync(context)
    }

    private suspend fun syncInternal(app: Context) {
        val hasQuickBoot = DiLink5Platform.isClassicDiLink3 || DiLink5Platform.isDiLink50F
        setAccess(app, COMPONENT, shouldHoldAccess(hasQuickBoot, PreferencesManager(app).offStateMode.first()), "the boot listener")
    }

    private val accessLock = Mutex()

    /** Grants or withdraws notification access for one of the app's listeners. True when it is held afterwards. */
    internal suspend fun setAccess(app: Context, component: String, want: Boolean, what: String): Boolean = accessLock.withLock {
        val cn = ComponentName.unflattenFromString(component) ?: return@withLock false
        // Not in this build (dilink5): never touch the setting.
        val present = runCatching {
            app.packageManager.getServiceInfo(cn, PackageManager.MATCH_DISABLED_COMPONENTS); true
        }.getOrDefault(false)
        if (!present) return@withLock false
        val nm = app.getSystemService(NotificationManager::class.java) ?: return@withLock false
        val have = nm.isNotificationListenerAccessGranted(cn)
        if (want == have || !AdbPermissionManager.isSetupComplete(app)) return@withLock have
        val verb = if (want) "allow_listener" else "disallow_listener"
        val r = AdbPermissionManager.runShellBatch(app, listOf("cmd notification $verb $component"), perCommandTimeoutMs = 5_000L)
            .firstOrNull()
        val after = nm.isNotificationListenerAccessGranted(cn)
        DiagLog.event(
            app, TAG,
            "notification access for $what ${if (want) "granted" else "withdrawn"}: " +
                if (after == want) "ok" else "FAILED (exit=${r?.exitCode ?: "no channel"})",
        )
        after
    }
}
