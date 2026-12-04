package com.byd.tripstats.data.preferences

import com.byd.tripstats.data.preferences.EssentialsCardId.ALTITUDE_INCLINE
import com.byd.tripstats.data.preferences.EssentialsCardId.BATTERY_TEMP
import com.byd.tripstats.data.preferences.EssentialsCardId.CONSUMPTION
import com.byd.tripstats.data.preferences.EssentialsCardId.DISCHARGE
import com.byd.tripstats.data.preferences.EssentialsCardId.ENVIRONMENT
import com.byd.tripstats.data.preferences.EssentialsCardId.HV_12V
import com.byd.tripstats.data.preferences.EssentialsCardId.MOTORS
import com.byd.tripstats.data.preferences.EssentialsCardId.ODOMETER
import com.byd.tripstats.data.preferences.EssentialsCardId.TYRES
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Essentials layout's saved card row ([EssentialsCardId.parseShown]). Pure JVM. */
class EssentialsCardIdTest {

    @Test fun `nothing saved shows the five it was designed with, and the consumption sixth for split screen`() {
        assertEquals(EssentialsCardId.DEFAULT_SHOWN, EssentialsCardId.parseShown(null))
        assertEquals(
            listOf(BATTERY_TEMP, HV_12V, MOTORS, ALTITUDE_INCLINE, ENVIRONMENT, CONSUMPTION),
            EssentialsCardId.DEFAULT_SHOWN
        )
        // The full-width row holds the first five.
        assertEquals(5, EssentialsCardId.MAX_IN_ROW)
    }

    @Test fun `the saved order is kept`() {
        assertEquals(listOf(TYRES, BATTERY_TEMP, ODOMETER), EssentialsCardId.parseShown("TYRES,BATTERY_TEMP,ODOMETER"))
    }

    @Test fun `unknown and repeated names are dropped, and no more than six are shown`() {
        assertEquals(listOf(MOTORS, TYRES), EssentialsCardId.parseShown("MOTORS, SPEEDO ,TYRES,MOTORS"))
        assertEquals(
            listOf(BATTERY_TEMP, HV_12V, MOTORS, ALTITUDE_INCLINE, TYRES, DISCHARGE),
            EssentialsCardId.parseShown("BATTERY_TEMP,HV_12V,MOTORS,ALTITUDE_INCLINE,TYRES,DISCHARGE,ODOMETER"),
        )
    }

    @Test fun `a five-card choice saved before the sixth existed stays five`() {
        assertEquals(
            listOf(BATTERY_TEMP, HV_12V, MOTORS, ALTITUDE_INCLINE, ENVIRONMENT),
            EssentialsCardId.parseShown("BATTERY_TEMP,HV_12V,MOTORS,ALTITUDE_INCLINE,ENVIRONMENT"),
        )
    }

    @Test fun `an empty or unreadable choice never leaves the row empty`() {
        assertEquals(EssentialsCardId.DEFAULT_SHOWN, EssentialsCardId.parseShown(""))
        assertEquals(EssentialsCardId.DEFAULT_SHOWN, EssentialsCardId.parseShown("NOT_A_CARD"))
    }

    @Test fun `a saved particulates card comes back as Environment, in its place and only once`() {
        assertEquals(listOf(TYRES, ENVIRONMENT, MOTORS), EssentialsCardId.parseShown("TYRES,AIR_QUALITY,MOTORS"))
        assertEquals(listOf(ENVIRONMENT, HV_12V), EssentialsCardId.parseShown("ENVIRONMENT,AIR_QUALITY,HV_12V"))
    }

    @Test fun `a choice survives writing and reading back`() {
        val choice = listOf(DISCHARGE, TYRES, HV_12V)
        assertEquals(choice, EssentialsCardId.parseShown(EssentialsCardId.toCsv(choice)))
    }
}
