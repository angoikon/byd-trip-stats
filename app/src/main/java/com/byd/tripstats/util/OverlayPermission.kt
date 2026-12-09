package com.byd.tripstats.util

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import android.provider.Settings

/**
 * Whether this app may draw over other apps. Android's answer ([Settings.canDrawOverlays]) can
 * disagree with the permission itself on BYD head units: some report it allowed while the app op
 * is explicitly refused (Overdrive's OverlayPermissionChecker, which met it). So an explicit
 * verdict of the app op wins, and Android's answer settles the rest (the op's default, and on
 * DiLink 5 its "foreground only" mode).
 */
object OverlayPermission {
    fun granted(context: Context): Boolean {
        val framework = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        val op = runCatching {
            context.getSystemService(AppOpsManager::class.java)?.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, Process.myUid(), context.packageName,
            )
        }.getOrNull()
        return overlayVerdict(op, framework)
    }
}

/** [opMode]: the app op's mode, null when unreadable; [frameworkSays]: Settings.canDrawOverlays. */
internal fun overlayVerdict(opMode: Int?, frameworkSays: Boolean): Boolean = when (opMode) {
    AppOpsManager.MODE_ALLOWED -> true
    AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> false
    else -> frameworkSays
}
