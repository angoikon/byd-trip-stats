package com.byd.tripstats.ui.screens.tripdetail

import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.JourneyEntity
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.preferences.UnitSystem
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** Trip 1 / Trip 2's export: the summary, the drives CSV, and the JSON the trip viewer reads. */
class JourneyExportTest {

    private val utc = ZoneId.of("UTC")
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, utc).toInstant().toEpochMilli()

    private fun trip(id: Long, start: Long, minutes: Long, km: Double, kwh: Double, panel: Double = 0.0) = TripEntity(
        id = id,
        startTime = start,
        endTime = start + minutes * 60_000L,
        startOdometer = 1000.0,
        endOdometer = 1000.0 + km,
        startSoc = 80.0,
        endSoc = 70.5,
        startSocPanel = panel,
        endSocPanel = if (panel > 0.0) panel - 10.0 else null,
        startTotalDischarge = 500.0,
        endTotalDischarge = 500.0 + kwh,
        isActive = false,
        maxSpeed = 112.0,
    )

    private fun point(tripId: Long, t: Long, lat: Double, lon: Double, speed: Double = 50.0, gear: String = "D") =
        TripDataPointEntity(
            tripId = tripId, timestamp = t, latitude = lat, longitude = lon, altitude = 100.0,
            speed = speed, power = 12.5, soc = 75.0, odometer = 1001.0, batteryTemp = 25.0,
            totalDischarge = 501.0, gear = gear, isRegenerating = false,
            rawJson = "{\"secret\":1}",
        )

    private val journey = JourneyEntity(
        slot = 1, startTime = at(12, 9), endTime = at(14, 19), autoStop = JourneyAutoStop.WEEKEND.name,
    )
    private val drives = listOf(
        trip(41, at(12, 9, 14), minutes = 70, km = 84.2, kwh = 14.1, panel = 90.0),
        trip(42, at(13, 16, 5), minutes = 30, km = 20.0, kwh = 4.0),
    )
    private val data = JourneyExportData(slot = 1, journey = journey, drives = drives)

    @Test
    fun `the totals are worked out as the card works them out`() {
        val totals = journeyExportTotals(drives)
        assertEquals(2, totals.drives)
        assertEquals(104.2, totals.distanceKm, 1e-9)
        assertEquals(100 * 60_000L, totals.drivingMs)
        assertEquals(18.1, totals.energyKwh, 1e-9)
        assertEquals(18.1 / 104.2 * 100.0, totals.consumptionKwhPer100km!!, 1e-9)
        assertEquals(104.2 / (100 / 60.0), totals.avgSpeedKmh!!, 1e-9)
        // Nothing driven yet: no average and no consumption, rather than a division by nothing.
        val none = journeyExportTotals(emptyList())
        assertEquals(null, none.avgSpeedKmh)
        assertEquals(null, none.consumptionKwhPer100km)
    }

    @Test
    fun `the summary gives the period, the totals and a line per drive`() {
        val summary = buildJourneySummary("Trip 1", data, UnitSystem.METRIC, utc, Locale.US)
        val lines = summary.lines()
        assertEquals("🚗 BYD Trip Stats — Trip 1", lines[0])
        assertTrue(summary.contains("📅 Dec 12, 2026 09:00 → Dec 14, 2026 19:00"))
        assertTrue(summary.contains("🚙 Drives: 2"))
        assertTrue(summary.contains("🛣️ Distance: 104.2 km"))
        assertTrue(summary.contains("⏱️ Driving time: 1h 40min"))
        assertTrue(summary.contains("⚡ Energy: 18.10 kWh"))
        assertTrue(summary.contains("🌿 Consumption: 17.4 kWh/100km"))
        assertEquals("1. Dec 12, 09:14 · 84.2 km · 1h 10min · 14.10 kWh · 16.7 kWh/100km", lines[lines.size - 2])
        assertEquals("2. Dec 13, 16:05 · 20.0 km · 30min · 4.00 kWh · 20.0 kWh/100km", lines.last())
    }

    @Test
    fun `a running journey says since when, in the user's units`() {
        val running = data.copy(journey = journey.copy(endTime = null))
        val summary = buildJourneySummary("Trip 1", running, UnitSystem.IMPERIAL, utc, Locale.US)
        assertTrue(summary.contains("📅 Since Dec 12, 2026 09:00"))
        assertTrue(summary.contains("🛣️ Distance: 64.7 mi"))
        assertTrue(summary.contains("kWh/100mi"))
    }

    @Test
    fun `the CSV has a row per drive, metric, with a full stop for decimals`() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)  // a decimal comma, which would split a CSV cell
        val csv = try {
            buildJourneyDrivesCsv(data, utc)
        } finally {
            Locale.setDefault(before)
        }
        val rows = csv.trimEnd().lines()
        assertEquals(3, rows.size)
        assertTrue(rows[0].startsWith("drive,tripId,start,end,distanceKm,drivingTimeMin,energyKwh"))
        assertEquals(
            "1,41,2026-12-12 09:14,2026-12-12 10:24,84.20,70.0,14.100,16.7,72.2,112.0,80.0,70.5,90,80,1000.0,1084.2",
            rows[1]
        )
        // No panel SoC from the car: those two cells stay empty.
        assertTrue(rows[2].contains(",80.0,70.5,,,1000.0,1020.0"))
    }

    @Test
    fun `the JSON holds every drive with its located readings, without the raw blob`() = runBlocking {
        val points = mapOf(
            41L to listOf(
                point(41, at(12, 9, 14), 38.25, 21.73),
                point(41, at(12, 9, 15), 0.0, 0.0),           // no position: left out
                point(41, at(12, 9, 16), 38.26, 21.74, speed = Double.NaN),
            ),
            42L to listOf(point(42, at(13, 16, 5), 37.98, 23.72, gear = "<P>")),
        )
        val out = StringBuilder()
        writeJourneyJson(out, "Trip 1", data) { id -> points.getValue(id) }
        val json = JSONObject(out.toString())

        val j = json.getJSONObject("journey")
        assertEquals("Trip 1", j.getString("name"))
        assertEquals(2, j.getInt("drives"))
        assertEquals(104.2, j.getDouble("distance"), 1e-9)
        assertFalse(j.getBoolean("running"))

        val list = json.getJSONArray("drives")
        assertEquals(2, list.length())
        val first = list.getJSONObject(0)
        assertEquals(41L, first.getLong("tripId"))
        assertEquals(90.0, first.getDouble("startSocPanel"), 1e-9)
        assertTrue(list.getJSONObject(1).isNull("startSocPanel"))
        val readings = first.getJSONArray("dataPoints")
        assertEquals(2, readings.length())
        val reading = readings.getJSONObject(0)
        assertEquals(38.25, reading.getDouble("latitude"), 1e-9)
        assertEquals("D", reading.getString("gear"))
        assertTrue(reading.has("altitudeAboveSeaLevel"))
        assertFalse(reading.has("rawJson"))
        // A reading that isn't a number is written as null, which JSON can hold.
        assertTrue(readings.getJSONObject(1).isNull("speed"))
        // A '<' can't close the viewer's script tag.
        assertEquals("<P>", list.getJSONObject(1).getJSONArray("dataPoints").getJSONObject(0).getString("gear"))
        assertFalse(out.contains("<P>"))
    }

    @Test
    fun `the HTML is the viewer with the journey inside its head`() = runBlocking {
        val template = "<html><head><title>v</title></head><body>viewer</body></html>"
        val out = StringBuilder()
        writeJourneyHtml(out, template, "Trip 1", data, UnitSystem.METRIC) { emptyList() }
        val html = out.toString()
        assertTrue(html.startsWith("<html><head><title>v</title><script>window.__embeddedTrip = {"))
        assertTrue(html.endsWith(";</script>\n</head><body>viewer</body></html>"))
        // An imperial driver's file tells the viewer so; the figures in it stay metric.
        val imperial = StringBuilder()
        writeJourneyHtml(imperial, template, "Trip 1", data, UnitSystem.IMPERIAL) { emptyList() }
        assertEquals(
            html.replace("</head>", "<script>window.__displayUnits = \"IMPERIAL\";</script>\n</head>"),
            imperial.toString()
        )
        val embedded = html.substringAfter("window.__embeddedTrip = ").substringBefore(";</script>")
        assertEquals(2, JSONObject(embedded).getJSONArray("drives").length())
    }

    @Test
    fun `the file name says which trip and the day it started`() {
        val name = journeyExportFileName(data, "csv", utc)
        assertTrue(name, name.matches(Regex("trip1_2026-12-12_\\d+\\.csv")))
    }
}
