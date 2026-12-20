package com.byd.tripstats.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.byd.tripstats.BydStatsApplication
import com.byd.tripstats.adb.AdbPermissionManager
import com.byd.tripstats.sdk.DiLink5Platform
import com.byd.tripstats.service.ServiceRestarterJobService
import com.byd.tripstats.service.VehicleTelemetryService
import com.byd.tripstats.util.DiagLog
import com.byd.tripstats.util.McuWakeHelper
import com.byd.tripstats.util.RtDispatch
import com.byd.tripstats.util.RtInProcessPatches
import com.byd.tripstats.util.RtShellPatches
import com.byd.tripstats.util.ServiceIdleState
import com.byd.tripstats.worker.ServiceWatchdogWorker
import com.byd.tripstats.data.preferences.OffStateMode
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.receiver.OffStateKeepaliveReceiver
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Receives boot/package/ACC/car-off style events and kicks the telemetry service twice:
 * immediately, then again after short delays in case BYD system services are
 * not ready yet during early boot or right after the car transitions off.
 */
class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BootReceiver"

        /**
         * Maintenance hook: gracefully release all BYD SDK listeners *before* an external
         * force-kill that skips onDestroy (e.g. `adb install -r`). Without this, the SDK keeps
         * the dead process's stale registrations and wedges event delivery for the next process.
         * Not advertised in the manifest (delivered only via explicit-component broadcast):
         *   adb shell am broadcast -a com.byd.tripstats.action.PREPARE_UPDATE \
         *       -n com.byd.tripstats/.receiver.BootReceiver
         */
        const val ACTION_PREPARE_UPDATE = "com.byd.tripstats.action.PREPARE_UPDATE"

        private val START_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_USER_UNLOCKED,
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_REBOOT,
            Intent.ACTION_POWER_CONNECTED,
            Intent.ACTION_POWER_DISCONNECTED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            "com.byd.action.ACC_ON",
            "com.byd.action.ACC_OFF",
            "com.byd.action.IGN_ON",
            "com.byd.accmode.ACC_MODE_CHANGED",
        )

        private val WHITELIST_REFRESH_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_USER_UNLOCKED,
            "com.byd.action.ACC_OFF",
            "com.byd.action.ACC_ON",
            "com.byd.action.IGN_ON",
            "com.byd.accmode.ACC_MODE_CHANGED",
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return

        // Graceful pre-kill unregister (see ACTION_PREPARE_UPDATE). Runs synchronously so the
        // unregister completes before the caller's `adb install -r` force-kills the process.
        if (action == ACTION_PREPARE_UPDATE) {
            DiagLog.event(context.applicationContext, TAG, "PREPARE_UPDATE — releasing SDK listeners before kill")
            runCatching { VehicleTelemetryService.prepareForUpdate() }
            return
        }

        if (action !in START_ACTIONS) {
            Log.d(TAG, "Ignoring action=$action")
            return
        }

        // Android Automotive (DiLink 100): the copy in the headless system user stays idle — no
        // service, no supervisor dispatch, no keepalives. See AaosPlatform.isHeadlessSystemUserInstance.
        if (com.byd.tripstats.sdk.AaosPlatform.isHeadlessSystemUserInstance) return

        // Before the user unlock nothing below can work — preferences, database and adb key are
        // all locked — and the app's own start-up is waiting for the unlock (BydStatsApplication.
        // onCreate). BOOT_COMPLETED follows it and does the real start.
        if (!AdbPermissionManager.isUserUnlocked(context)) {
            DiagLog.event(
                context.applicationContext, TAG,
                "onReceive action=$action before user unlock — left to BOOT_COMPLETED " +
                    "sinceBoot=${SystemClock.elapsedRealtime() / 1000}s",
            )
            return
        }
        (context.applicationContext as? BydStatsApplication)?.startIfDeferred()

        // sinceBoot on this line too: it shows *where in the boot cycle* the wake arrived, which
        // separates "broadcast landed during early boot, platform not ready" from a normal late one.
        DiagLog.event(
            context.applicationContext, TAG,
            "onReceive action=$action sinceBoot=${SystemClock.elapsedRealtime() / 1000}s",
        )
        try {
            val appContext = context.applicationContext

            // Re-inject BYD whitelists on car-on / boot / package-replace events.
            // BYD firmware can reset these on ACC cycles, so we re-apply each time.
            if (action in WHITELIST_REFRESH_ACTIONS) {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        withTimeout(8_000L) {
                            RtInProcessPatches.apply(appContext)
                            RtShellPatches.apply(appContext)
                            // No supervisor-log snapshot and no post-dispatch verify on this path —
                            // the 8 s budget above has to cover the probe and the re-dispatch, and
                            // starving the re-dispatch to copy a log or re-probe would be the wrong
                            // trade. Application.onCreate and the watchdog do both, moments later.
                            RtDispatch.launch(
                                appContext,
                                snapshotSupervisor = false,
                                verifyDispatch = false,
                            )
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Whitelist injection failed/timed out on $action: ${e.message}")
                    } finally {
                        pending.finish()
                    }
                }
            }

            // ── ACC_OFF / POWER_DISCONNECTED: idle path, no restart re-arming ──
            // Schedule the 90-min off-state keepalive chain and send one MCU
            // keepalive (not on DiLink-5) — but do NOT start the service or schedule any periodic
            // restart sources. The existing service (if still running from the
            // trip) will detect carOff+notCharging and self-stop after 5 min.
            // Re-arming restart kicks here would defeat that self-stop and
            // burn the 12V battery overnight.
            val isOffEvent = action == "com.byd.action.ACC_OFF" ||
                action == "com.byd.accmode.ACC_MODE_CHANGED" ||
                action == Intent.ACTION_POWER_DISCONNECTED
            if (isOffEvent) {
                val isAccOff = action == "com.byd.action.ACC_OFF" || action == "com.byd.accmode.ACC_MODE_CHANGED"
                // Not on DiLink-5: the car owns the head unit's sleep there, and the app sends it no
                // power commands. The MCU keepalive goes through the power device, never exercised on
                // DiLink-5, and the chain's RTC_WAKEUP alarm would wake the sleeping unit at +90 min
                // only for OffStateKeepaliveReceiver to cancel itself. Logged to see whether a
                // DiLink-5 car delivers this broadcast at all.
                if (isAccOff && DiLink5Platform.isDiLink5) {
                    DiagLog.event(appContext, TAG, "DiLink-5 — no MCU keepalive or keepalive chain on $action")
                } else if (isAccOff) {
                    val offStateMode = PreferencesManager(appContext).getCachedOffStateMode()
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            withTimeout(10_000L) {
                                McuWakeHelper.keepAlive(appContext)
                            }
                            Log.i(TAG, "MCU keepalive sent on $action")
                        } catch (e: Exception) {
                            Log.w(TAG, "MCU keepalive failed/timed out on $action: ${e.message}")
                        } finally {
                            pending.finish()
                        }
                    }
                    // Off-state keepalive chain — only arm when not in deep sleep mode. The cached
                    // reader returns Minimal (removed) as Deep Sleep, so this is Always On only.
                    if (offStateMode != OffStateMode.DEEP_SLEEP) {
                        OffStateKeepaliveReceiver.schedule(appContext, iteration = 0, source = "boot:$action")
                    } else {
                        DiagLog.event(appContext, TAG, "deep sleep mode — skipping keepalive schedule on $action")
                    }
                }
                DiagLog.event(appContext, TAG, "off-event $action — skipping service start and restart re-arm")
                return
            }

            // ── ACC_ON / IGN_ON / POWER_CONNECTED / boot actions: real start ──
            // Cancel the off-state keepalive chain (we're back online) and clear
            // the staying_idle flag so periodic restart sources resume.
            if (action == "com.byd.action.ACC_ON" || action == "com.byd.action.IGN_ON") {
                OffStateKeepaliveReceiver.cancel(appContext)
            }
            DiagLog.event(appContext, TAG, "on-event $action — clearing idle flag, starting service")
            ServiceIdleState.setStayingIdle(appContext, false)

            VehicleTelemetryService.start(appContext)
            ServiceWatchdogWorker.schedule(appContext)
            // Kick at 15s and 45s for fast service readiness.
            ServiceRestartReceiver.schedule(appContext, delayMs = 15_000L, reason = "boot:$action")
            ServiceRestartReceiver.schedule(appContext, delayMs = 45_000L, reason = "boot-followup:$action")
            // Kick at 2 min for cold boot, when platform services may still be settling.
            ServiceRestartReceiver.schedule(appContext, delayMs = 120_000L, reason = "boot-platform-ready:$action")
            ServiceRestarterJobService.schedulePeriodic(appContext, "boot:$action")
            ServiceRestarterJobService.scheduleEarlyKick(appContext, delayMs = 15_000L, reason = "boot:$action")
            ServiceRestarterJobService.scheduleLateKick(appContext, delayMs = 45_000L, reason = "boot-followup:$action")
            Log.i(TAG, "✅ Vehicle telemetry start dispatched for action=$action")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Failed to dispatch vehicle telemetry start for action=$action", e)
        }
    }
}
