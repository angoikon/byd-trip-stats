package com.byd.tripstats.ui.screens.tripdetail

import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** A trip's files written as they go (the web companion's Export) are the ones the app saves. */
class TripExportTest {

    private val trip = TripEntity(
        id = 965,
        startTime = 1_765_301_700_000L,
        endTime = 1_765_303_620_000L,
        startOdometer = 1000.0,
        endOdometer = 1025.1,
        startSoc = 80.0,
        endSoc = 70.5,
        startTotalDischarge = 500.0,
        endTotalDischarge = 506.2,
        isActive = false,
        maxSpeed = 112.0,
    )

    // A gear reading that would end a <script> if it went in as it is.
    private val points = (0 until 3).map { i ->
        TripDataPointEntity(
            tripId = 965, timestamp = trip.startTime + i * 1000L, latitude = 38.2 + i * 0.001, longitude = 21.7,
            altitude = 100.0, speed = 54.0, power = 12.5, soc = 75.0, odometer = 1001.0, batteryTemp = 25.0,
            totalDischarge = 501.0, gear = if (i == 1) "D</script>" else "D", isRegenerating = false,
        )
    }

    private val template = "<!DOCTYPE html><html><head><title>Viewer</title></head><body>x</body></html>"

    /** What buildTripEmbeddedHtml made before it wrote as it goes. */
    private fun previousHtml(): String {
        val safeJson = buildTripJson(trip, points).replace("</", "<\\/")
        return template.replaceFirst("</head>", "<script>window.__embeddedTrip = $safeJson;</script>\n</head>")
    }

    @Test
    fun `the streamed page is the page the app saved`() {
        val streamed = buildString { writeTripEmbeddedHtml(this, template, trip, points) }
        assertEquals(previousHtml(), streamed)
        assertFalse(streamed.substringAfter("__embeddedTrip").substringBefore(";</script>").contains("</"))
    }

    @Test
    fun `the streamed CSV and JSON match the built ones`() {
        assertEquals(buildTripCsv(points), StringBuilder().also { writeTripCsv(it, points) }.toString())
        assertEquals(buildTripJson(trip, points), StringBuilder().also { writeTripJson(it, trip, points) }.toString())
    }

    @Test
    fun `a close tag is escaped within one append and across two`() {
        fun safe(vararg parts: CharSequence) = StringBuilder().also { sb ->
            val out = ScriptSafeAppendable(sb)
            parts.forEach { out.append(it) }
        }.toString()
        assertEquals("a<\\/b", safe("a</b"))
        assertEquals("<\\/script>", safe("<", "/script>"))
        assertEquals("x/y", safe("x/", "y"))
        assertEquals("<\\/<\\/", safe("</</"))
        val chars = StringBuilder().also { sb ->
            val out = ScriptSafeAppendable(sb)
            "a</b".forEach { out.append(it) }
        }.toString()
        assertEquals("a<\\/b", chars)
    }
}
