package com.byd.tripstats.ui.screens.dashboard

import com.byd.tripstats.ui.screens.dashboard.ReadingPart.FIGURE
import com.byd.tripstats.ui.screens.dashboard.ReadingPart.SEPARATOR
import com.byd.tripstats.ui.screens.dashboard.ReadingPart.UNIT
import org.junit.Assert.assertEquals
import org.junit.Test

/** [readingParts]: the Classic grid's readings split into full-size figures and smaller grey units. */
class StatReadingTest {

    private fun parts(value: String) = readingParts(value)

    @Test
    fun `figures lead and units recede`() {
        assertEquals(
            listOf("571" to FIGURE, " V " to UNIT, "/" to SEPARATOR, " " to UNIT, "13.70" to FIGURE, " V" to UNIT),
            parts("571 V / 13.70 V")
        )
        assertEquals(listOf("38048.7" to FIGURE, " km" to UNIT), parts("38048.7 km"))
        assertEquals(
            listOf("0" to FIGURE, " " to UNIT, "/" to SEPARATOR, " " to UNIT, "0" to FIGURE, " RPM" to UNIT),
            parts("0 / 0 RPM")
        )
    }

    @Test
    fun `a label before the figure and a source tag after it are both secondary`() {
        assertEquals(listOf("SoH: " to UNIT, "97.0" to FIGURE, "% (stat)" to UNIT), parts("SoH: 97.0% (stat)"))
        assertEquals(listOf("SoH：" to UNIT, "97.0" to FIGURE, "% (BMS)" to UNIT), parts("SoH：97.0% (BMS)"))
        assertEquals(listOf("Außentemperatur: " to UNIT, "18" to FIGURE, " °C" to UNIT), parts("Außentemperatur: 18 °C"))
    }

    @Test
    fun `the dash standing in for a missing figure is a figure`() {
        assertEquals(listOf("SoH: " to UNIT, "—" to FIGURE), parts("SoH: —"))
        assertEquals(
            listOf("—" to FIGURE, " V " to UNIT, "/" to SEPARATOR, " " to UNIT, "13.00" to FIGURE, " V" to UNIT),
            parts("— V / 13.00 V")
        )
        assertEquals(listOf("—" to FIGURE), parts("—"))
    }

    @Test
    fun `a minus sign and a decimal comma belong to the number`() {
        assertEquals(listOf("Ambient: " to UNIT, "-5" to FIGURE, " °C" to UNIT), parts("Ambient: -5 °C"))
        // Split screen's altitude and incline on one line.
        assertEquals(
            listOf("172" to FIGURE, " m " to UNIT, "/" to SEPARATOR, " " to UNIT, "+1.0" to FIGURE, "°" to UNIT),
            parts("172 m / +1.0°")
        )
        assertEquals(listOf("13,70" to FIGURE, " V" to UNIT), parts("13,70 V"))
        // A full stop that ends a word is not a decimal point.
        assertEquals(listOf("Temp. " to UNIT, "16" to FIGURE), parts("Temp. 16"))
    }

    @Test
    fun `the Environment card leads with particulates inside and outside`() {
        assertEquals("7" to "19", pm25Figures(7, 19))
        assertEquals("7" to "—", pm25Figures(7, null))
        assertEquals("—" to "19", pm25Figures(null, 19))
        // Cars without the sensors: the card leads with the outside temperature instead.
        assertEquals(null, pm25Figures(null, null))
        assertEquals(
            listOf("7" to FIGURE, " " to UNIT, "/" to SEPARATOR, " " to UNIT, "19" to FIGURE, " μg/m³" to UNIT),
            parts("7 / 19 μg/m³")
        )
    }

    @Test
    fun `the digits of PM2,5 belong to its name, not to the figures`() {
        assertEquals(
            listOf("PM2.5: " to UNIT, "7" to FIGURE, " " to UNIT, "/" to SEPARATOR, " " to UNIT, "19" to FIGURE, " μg/m³" to UNIT),
            parts("PM2.5: 7 / 19 μg/m³")
        )
        // German, French, Greek and Turkish write it with a comma; Japanese and Chinese with a full-width colon.
        assertEquals("PM2,5: " to UNIT, parts("PM2,5: 7 / 19 μg/m³").first())
        assertEquals("PM2.5：" to UNIT, parts("PM2.5：7 / 19 μg/m³").first())
        // A side not read yet keeps its dash as the figure.
        assertEquals(
            listOf("PM2.5: " to UNIT, "—" to FIGURE, " " to UNIT, "/" to SEPARATOR, " " to UNIT, "19" to FIGURE, " мкг/м³" to UNIT),
            parts("PM2.5: — / 19 мкг/м³")
        )
        // Hebrew's unit: the slash between its letters is part of it.
        assertEquals(" מק\"ג/מ³" to UNIT, parts("PM2.5: 7 / 19 מק\"ג/מ³").last())
    }

    @Test
    fun `a unit with a number in it is all unit`() {
        // Essentials' Consumption card: the 100 of kWh/100km is not a second figure.
        assertEquals(listOf("17" to FIGURE, " kWh/100km" to UNIT), parts("17 kWh/100km"))
        assertEquals(listOf("-12" to FIGURE, " kWh/100mi" to UNIT), parts("-12 kWh/100mi"))
        assertEquals(listOf("—" to FIGURE, " kWh/100km" to UNIT), parts("— kWh/100km"))
        // A duration's units still recede after their figures.
        assertEquals(listOf("1" to FIGURE, "h " to UNIT, "28" to FIGURE, "min" to UNIT), parts("1h 28min"))
    }

    @Test
    fun `a reading without figures keeps its words full size`() {
        assertEquals(
            listOf("Standard " to FIGURE, "/" to SEPARATOR, " Normal" to FIGURE),
            parts("Standard / Normal")
        )
        assertEquals(listOf("Eco" to FIGURE), parts("Eco"))
    }

    @Test
    fun `the parts put back together are the reading`() {
        listOf("571 V / 13.70 V", "SoH: 97.0% (stat)", "Standard / Normal", "", "— V / — V", "1015.1 kWh", "PM2,5: 7 / — μg/m³")
            .forEach { value -> assertEquals(value, parts(value).joinToString("") { it.first }) }
    }
}
