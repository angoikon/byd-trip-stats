package com.seanus94.tripstats.companion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Checks the car every 15 minutes (Android's minimum) and raises alerts. When the car's head unit
 * is asleep the check just fails quietly; the car's own event feed catches up once it wakes.
 */
class AlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = CompanionPrefs(applicationContext)
        if (prefs.address.isBlank()) return@withContext Result.success()
        val api = CarApi(applicationContext)
        try {
            checkLive(api.live(), prefs)
        } catch (e: Exception) { /* car asleep or unreachable */ }
        try {
            if (prefs.alertCarEvents) checkEvents(api.events(), prefs)
        } catch (e: Exception) { }
        Result.success()
    }

    private fun checkLive(s: LiveStatus, prefs: CompanionPrefs) {
        if (!s.available) return
        val ctx = applicationContext
        val range = (s.calculatedRangeKm ?: s.carRangeKm.toDouble()).roundToInt()

        if (prefs.alertChargeDone && prefs.lastWasCharging && !s.isCharging) {
            Notify.show(ctx, 1001, "Charging finished", "Battery ${s.soc.roundToInt()}% · about $range km range")
        }
        prefs.lastWasCharging = s.isCharging

        if (prefs.alertLowSoc) {
            if (!s.isCharging && s.soc > 0 && s.soc < prefs.lowSocPct && !prefs.lowSocAlerted) {
                Notify.show(ctx, 1002, "Battery low", "${s.soc.roundToInt()}% · about $range km left")
                prefs.lowSocAlerted = true
            } else if (s.soc >= prefs.lowSocPct + 5 || s.isCharging) {
                prefs.lowSocAlerted = false
            }
        }

        if (prefs.alertTyres) {
            val names = listOf("Front left", "Front right", "Rear left", "Rear right")
            val low = s.tyrePsi.mapIndexedNotNull { i, psi ->
                if (psi > 0 && psi < prefs.tyreMinPsi) "${names[i]} ${"%.1f".format(psi)} psi" else null
            }
            if (low.isNotEmpty() && !prefs.tyresAlerted) {
                Notify.show(ctx, 1003, "Low tyre pressure", low.joinToString(", "))
                prefs.tyresAlerted = true
            } else if (low.isEmpty()) {
                prefs.tyresAlerted = false
            }
        }
    }

    private fun checkEvents(events: List<CarEvent>, prefs: CompanionPrefs) {
        val newest = events.maxOfOrNull { it.timestamp } ?: return
        if (prefs.lastEventTs == 0L) { // first run: don't replay the whole history
            prefs.lastEventTs = newest
            return
        }
        events.filter { it.timestamp > prefs.lastEventTs }
            .sortedBy { it.timestamp }
            .takeLast(5)
            .forEach { e -> Notify.show(applicationContext, e.key.hashCode(), e.title, e.body) }
        prefs.lastEventTs = maxOf(prefs.lastEventTs, newest)
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("car-alerts", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

object Notify {
    private const val CHANNEL = "car_alerts"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Car alerts", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    fun show(context: Context, id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }
}
