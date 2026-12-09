package com.byd.tripstats.service

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Whether one of the car's camera screens (the 360° / reversing view) is in front. The floating
 * trip card can't sit under it: Android draws every "over other apps" window above every app's
 * screen, and the camera view is an ordinary app screen of BYD's. So the card steps aside while it
 * is up instead, which looks the same: never over the cameras, back as soon as they close.
 *
 * Read from Android's record of which app's screen comes up and goes ([UsageStatsManager]), which
 * needs usage access: the app grants it itself over the adb channel, with the card's other
 * permission. Without it the watch is [CameraLook.BLIND]: where the car reports its gear the card
 * still never shows in R (the gear rule); where it doesn't (DiLink 5), the card waits for the watch.
 */
internal class CameraScreenWatch(context: Context) {
    private val appContext = context.applicationContext
    private val usage: UsageStatsManager? =
        runCatching { appContext.getSystemService(UsageStatsManager::class.java) }.getOrNull()
    private val inFront = ScreenInFront(lookbackMs = LOOKBACK_MS, settleMs = SETTLE_MS)
    /** Whether any screen change has been read yet: proof the record reaches this app. */
    private var sawAnyScreen = false

    /** The app whose screen is in front, as of the last [look]; null when unknown. */
    val screenInFront: String? get() = inFront.top

    fun look(nowMs: Long = System.currentTimeMillis()): CameraLook {
        val manager = usage ?: return CameraLook.BLIND
        if (!hasUsageAccess(appContext)) return CameraLook.BLIND
        val from = inFront.readFrom(nowMs)
        // A failed read keeps the last answer: the next look, half a second on, reads from the same place.
        read(manager, from, nowMs)?.let { changes ->
            if (changes.isNotEmpty()) sawAnyScreen = true
            inFront.update(nowMs, changes)
        }
        return when {
            // Usage access granted but nothing read yet: the record may be off on this head unit.
            !sawAnyScreen -> CameraLook.BLIND
            isCameraScreen(inFront.top) -> CameraLook.CAMERA
            else -> CameraLook.OTHER
        }
    }

    private fun read(manager: UsageStatsManager, fromMs: Long, toMs: Long): List<ScreenChange>? = runCatching {
        val events = manager.queryEvents(fromMs, toMs) ?: return null
        val event = UsageEvents.Event()
        buildList {
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> add(ScreenChange(event.timeStamp, event.packageName, cameUp = true))
                    UsageEvents.Event.ACTIVITY_PAUSED -> add(ScreenChange(event.timeStamp, event.packageName, cameUp = false))
                }
            }
        }
    }.getOrNull()

    companion object {
        /**
         * BYD's camera screens:
         * - `com.byd.avc` (AutoVideoActivity): the Seal's 360° and reversing view, DiLink 3. Seen
         *   in Android's record for R and for the cameras turned on by hand (2026-12-09).
         * - `com.byd.avm`: the reversing view on a Sealion 7, DiLink 5 (seen in front through a
         *   reverse, 2026-09-30).
         * Other models' are matched by name ([isCameraScreen]); diag.log's `🪟 in front:` lines
         * name BYD's screens as they come up, to add a car whose camera app this doesn't know.
         */
        val CAMERA_PACKAGES = setOf("com.byd.avc", "com.byd.avm")

        /** At the first look: far enough back to find the screen that is in front now. */
        const val LOOKBACK_MS = 60 * 60_000L

        /** Read again on every look: Android files a screen change a moment after it happens. */
        const val SETTLE_MS = 5_000L

        fun hasUsageAccess(context: Context): Boolean = runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
                AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}

/** What [CameraScreenWatch.look] found. */
internal enum class CameraLook {
    /** A camera screen is in front. */
    CAMERA,
    /** Another screen is in front (or none known since the last one left). */
    OTHER,
    /** Can't tell: no usage access, or nothing read from Android's record yet. */
    BLIND,
}

/**
 * Whether [packageName] is one of the car's camera screens: a known one ([CameraScreenWatch.CAMERA_PACKAGES]),
 * or a BYD app named like one (a part `avc`, `avm`, `apa`, `pano…` or `…camera…`), for models not
 * seen yet. Taking another BYD screen for a camera only hides the card while it is up.
 */
internal fun isCameraScreen(packageName: String?): Boolean {
    if (packageName == null) return false
    if (packageName in CameraScreenWatch.CAMERA_PACKAGES) return true
    if (!packageName.startsWith("com.byd.") && !packageName.startsWith("com.ts.")) return false
    return packageName.split('.').drop(2).any { part ->
        part in CAMERA_NAME_PARTS || part.startsWith("pano") || part.contains("camera")
    }
}

private val CAMERA_NAME_PARTS = setOf("avc", "avm", "apa")

/** An app's screen coming to the front ([cameUp]) or leaving it, at [atMs] (wall clock). */
internal data class ScreenChange(val atMs: Long, val packageName: String, val cameUp: Boolean)

/**
 * Which app's screen is in front after [changes] (oldest first), from [start]. A screen leaving
 * clears it only if it was the one in front: the next screen comes up at the same moment, and its
 * order around the leaving one isn't fixed.
 */
internal fun screenInFrontAfter(start: String?, changes: List<ScreenChange>): String? =
    changes.fold(start) { inFront, change ->
        when {
            change.cameUp -> change.packageName
            change.packageName == inFront -> null
            else -> inFront
        }
    }

/**
 * Keeps which app's screen is in front from Android's record, read a little at a time. Pure, for
 * the tests; [CameraScreenWatch] does the reading.
 *
 * Android files a screen change from a queue, so the record can gain an entry a moment after its
 * time stamp, which a read that ended at that moment would never see. So the last [settleMs] aren't
 * taken as final: every look reads them again, from the state before them.
 */
internal class ScreenInFront(private val lookbackMs: Long, private val settleMs: Long) {
    private var settledUntilMs = 0L
    private var settledTop: String? = null

    var top: String? = null
        private set

    /** Where the read for a look at [nowMs] starts. */
    fun readFrom(nowMs: Long): Long {
        // First look, or the clock went back (set from GPS or the network): start over.
        if (settledUntilMs == 0L || nowMs < settledUntilMs) {
            settledUntilMs = nowMs - lookbackMs
            settledTop = null
        }
        return settledUntilMs
    }

    /** [changes]: the record from [readFrom] up to [nowMs], oldest first. */
    fun update(nowMs: Long, changes: List<ScreenChange>) {
        top = screenInFrontAfter(settledTop, changes)
        val settleAt = nowMs - settleMs
        if (settleAt > settledUntilMs) {
            settledTop = screenInFrontAfter(settledTop, changes.filter { it.atMs < settleAt })
            settledUntilMs = settleAt
        }
    }
}
