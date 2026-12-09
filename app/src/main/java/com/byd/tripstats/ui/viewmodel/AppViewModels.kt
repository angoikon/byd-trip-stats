package com.byd.tripstats.ui.viewmodel

import android.app.Application
import androidx.annotation.MainThread
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * The dashboard's ViewModel, one for the whole process rather than one per MainActivity.
 *
 * Its live trip figures (the open drive's distance, time and energy, the range over each window)
 * are what the Essentials trip card shows, in the app and floating over other apps
 * ([com.byd.tripstats.service.FloatingTripCard]). The floating card shows exactly while the app's
 * screen doesn't, often with no MainActivity at all, so both must read the same instance. Its inputs
 * were already process-wide: TripRepository, fed by the telemetry service.
 *
 * So Back no longer ends it: the live projection keeps running after Back as it already did after
 * Home, and the app reopens onto it as it was instead of rebuilding it from the database
 * (restoreTripState still covers a new process). Main thread only, as ViewModelProvider is.
 */
object AppViewModels : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()

    @MainThread
    fun dashboard(application: Application): DashboardViewModel =
        ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[
            DashboardViewModel::class.java
        ]
}
