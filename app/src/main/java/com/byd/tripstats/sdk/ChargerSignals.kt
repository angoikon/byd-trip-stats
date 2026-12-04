package com.byd.tripstats.sdk

/**
 * The charging device's gun and charger-work states, which the BYD SDK documents only by name.
 */
internal object ChargerSignals {

    /**
     * Whether `getChargingGunState()` means a cable is in. The SDK lists NONE, AC, DC, AC_DC and VTOL,
     * in that order. The maintainer's Seal (DiLink 3) reads 1 with no cable, parked and while driving,
     * and 2 from plugging in to unplugging, through the hours a charger's timer waits to start. So
     * NONE is 1 and a cable is 2..5. 0 means the car never reported it. The same car read 8 for
     * ~10 s around 06:00 on two days with or without a cable, which matches nothing in the SDK and
     * is ignored here.
     */
    fun cableIn(gunState: Int): Boolean = gunState in 2..5

    /**
     * Whether a switched-off DiLink-3 car should get the periodic MCU keepalive: while it charges,
     * or while a cable is in, waiting for a charger's timer. A charger work state that isn't 0
     * counts only on cars whose gun/work readings make sense: the Seal reads work=1 at all times,
     * driving included, and with gun=1 those two once woke its MCU every 10 minutes for the whole
     * time it was parked. [signalsUnreliable] is [BydVehicleDataSource.chargerSignalsAreUnreliable].
     */
    fun mcuKeepaliveWanted(
        isCharging: Boolean,
        gunState: Int,
        workState: Int,
        signalsUnreliable: Boolean,
    ): Boolean = isCharging || cableIn(gunState) || (workState != 0 && !signalsUnreliable)
}
