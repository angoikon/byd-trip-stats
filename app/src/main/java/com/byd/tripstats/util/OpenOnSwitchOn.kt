package com.byd.tripstats.util

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.byd.tripstats.adb.AdbPermissionManager
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.sdk.AaosPlatform
import com.byd.tripstats.sdk.DiLink5Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Brings the app to the screen when the car is switched on (Settings → App → Power & background,
 * on by default). DiLink-3 and DiLink 100 only. Never on DiLink-5: BYD force-stops the app at
 * every switch-off there and the supervisor revives it, and an activity start racing that is the
 * boot-loop pattern MD/DI5_PR_REVIEW_CHECKLIST.md is about, so DiLink-5 waits for proof on a car.
 *
 * Android 10 doesn't let an app start an activity from the background. Two starts are exempt: an
 * app holding "display over other apps" (DiLink 100, where the driving widget has it), and the
 * shell, uid 2000, over the ADB channel every install sets up, running `am start` as the launcher
 * would. That brings an existing task to the front rather than opening a second dashboard.
 *
 * Once per switch-on: armed when the process starts and whenever the car reads off, it opens at
 * the first "ready" reading (carOn 2) while armed, and disarms whatever it decided. So a dashboard
 * already on screen, or a car already rolling, costs the switch-on its launch rather than
 * postponing it to the next stop.
 */
object OpenOnSwitchOn {
    private const val TAG = "OpenOnSwitchOn"

    private val lock = Any()
    private var armed = true

    /**
     * From the telemetry loop, every tick. [carOn] is `VehicleTelemetrySnapshot.effectiveCarOn()`
     * (null: no reading yet), [uiVisible] whether the dashboard is on screen.
     */
    fun onTelemetry(
        context: Context,
        scope: CoroutineScope,
        carOn: Int?,
        speedKmh: Double,
        gear: String?,
        uiVisible: Boolean,
    ) {
        if (DiLink5Platform.isDiLink5) return
        val decision = synchronized(lock) {
            switchOnDecision(armed, carOn, speedKmh, gear, uiVisible).also { armed = it.armedAfter }
        }
        if (decision.skipped != null) {
            DiagLog.event(context, TAG, "switch-on: not opened — ${decision.skipped}")
        }
        if (!decision.open) return
        if (!PreferencesManager(context).getCachedOpenOnSwitchOn()) return
        scope.launch { DiagLog.event(context, TAG, "switch-on: ${bringToFront(context)}") }
    }

    /** Also how the app comes back after BYD's media screen (MusicControls). */
    internal suspend fun bringToFront(context: Context, animate: Boolean = true): String {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: return "not opened — no launch intent"
        if (Settings.canDrawOverlays(context)) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!animate) launch.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            return runCatching {
                withContext(Dispatchers.Main) { context.startActivity(launch) }
                "opened (display over other apps)"
            }.getOrElse { "start refused: ${it.javaClass.simpleName}" }
        }
        if (!AdbPermissionManager.isSetupComplete(context)) return "not opened — no adb setup"
        val component = launch.component?.flattenToShortString() ?: return "not opened — no component"
        val command = "am start --user ${AaosPlatform.myUserId} -a android.intent.action.MAIN " +
            "-c android.intent.category.LAUNCHER -n $component"
        val result = AdbPermissionManager.runShellBatch(context, listOf(command)).firstOrNull()
            ?: return "not opened — adb channel not available"
        return if (result.exitCode == 0) "opened over adb"
        else "am start failed (${result.exitCode}): ${result.output.take(120)}"
    }
}

/** What a telemetry tick means for opening the app at switch-on. [skipped]: a switch-on let pass, and why. */
internal data class SwitchOnDecision(val open: Boolean, val armedAfter: Boolean, val skipped: String? = null)

/** Below this the car is treated as standing, as the trip detector treats it. */
internal const val SWITCH_ON_STANDING_KMH = 5.0

internal fun switchOnDecision(
    armed: Boolean,
    carOn: Int?,
    speedKmh: Double,
    gear: String?,
    uiVisible: Boolean,
): SwitchOnDecision = when {
    // No reading yet, or the car waking (accessory): wait for "ready".
    carOn == null || carOn == 1 -> SwitchOnDecision(open = false, armedAfter = armed)
    // Off: the next switch-on opens the app.
    carOn <= 0 -> SwitchOnDecision(open = false, armedAfter = true)
    // On, and this switch-on is already handled.
    !armed -> SwitchOnDecision(open = false, armedAfter = false)
    uiVisible -> SwitchOnDecision(open = false, armedAfter = false, skipped = "already on screen")
    // A service restart mid-drive also reads "on" first: never over the driver's navigation.
    speedKmh >= SWITCH_ON_STANDING_KMH || (!gear.isNullOrBlank() && gear != "P") ->
        SwitchOnDecision(open = false, armedAfter = false, skipped = "car in $gear at ${speedKmh.toInt()} km/h")
    else -> SwitchOnDecision(open = true, armedAfter = false)
}
