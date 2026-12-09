package com.byd.tripstats.ui.screens.tripdetail

import com.byd.tripstats.data.local.entity.JourneyAutoStop
import com.byd.tripstats.data.local.entity.JourneyEntity
import com.byd.tripstats.data.local.entity.TripDataPointEntity
import com.byd.tripstats.data.local.entity.TripEntity
import com.byd.tripstats.data.preferences.UnitSystem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.xml.parsers.DocumentBuilderFactory

/** GPX and KML: a trip's route, and Trip 1 / Trip 2's drives, for other map apps. */
class RouteExportTest {

    private val utc = ZoneId.of("UTC")
    private fun at(day: Int, hour: Int, minute: Int = 0, second: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, second, 0, utc).toInstant().toEpochMilli()

    private fun trip(id: Long, start: Long, minutes: Long, km: Double, kwh: Double) = TripEntity(
        id = id,
        startTime = start,
        endTime = start + minutes * 60_000L,
        startOdometer = 1000.0,
        endOdometer = 1000.0 + km,
        startSoc = 80.0,
        endSoc = 70.5,
        startTotalDischarge = 500.0,
        endTotalDischarge = 500.0 + kwh,
        isActive = false,
        maxSpeed = 112.0,
    )

    private fun point(tripId: Long, t: Long, lat: Double, lon: Double, speed: Double = 54.0, altitude: Double = 100.0) =
        TripDataPointEntity(
            tripId = tripId, timestamp = t, latitude = lat, longitude = lon, altitude = altitude,
            speed = speed, power = 12.5, soc = 75.0, odometer = 1001.0, batteryTemp = 25.0,
            totalDischarge = 501.0, gear = "D", isRegenerating = false,
        )

    private fun parse(xml: String): Document = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

    private fun Document.all(name: String): List<Element> {
        val nodes = getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private val seal = trip(965, at(9, 17, 35), minutes = 32, km = 25.1, kwh = 6.2)
    private val sealPoints = listOf(
        point(965, at(9, 17, 35, 0), 38.246, 21.735),
        point(965, at(9, 17, 35, 1), 0.0, 0.0),                 // no fix yet
        point(965, at(9, 17, 35, 2), 38.2461, 21.7352),
        point(965, at(9, 17, 40, 0), 38.25, 21.74),             // 5 min later: the app was stopped
        point(965, at(9, 17, 40, 1), 38.2501, 21.7401, altitude = 0.0),
    )

    // ── GPX ─────────────────────────────────────────────────────────────────

    @Test fun `a trip's GPX is valid XML with its points, segments and times`() {
        val doc = parse(buildTripGpx(seal, sealPoints, UnitSystem.METRIC))
        assertEquals("gpx", doc.documentElement.localName)
        assertEquals("1.1", doc.documentElement.getAttribute("version"))
        assertEquals(1, doc.all("trk").size)
        // The position-less reading is left out, and the 5-minute gap starts a new segment.
        assertEquals(2, doc.all("trkseg").size)
        val points = doc.all("trkpt")
        assertEquals(4, points.size)
        assertEquals("38.246000", points[0].getAttribute("lat"))
        assertEquals("21.735000", points[0].getAttribute("lon"))
        assertEquals("2026-12-09T17:35:00Z", points[0].getElementsByTagNameNS("*", "time").item(0).textContent)
        // Named in the phone's own time zone.
        assertTrue(doc.all("name").first().textContent.contains("Trip #965 · Dec 09, 2026"))
    }

    @Test fun `GPX speed is in metres a second, and a point without altitude has no elevation`() {
        val doc = parse(buildTripGpx(seal, sealPoints, UnitSystem.METRIC))
        val points = doc.all("trkpt")
        assertEquals("15.00", points[0].getElementsByTagNameNS("*", "speed").item(0).textContent)
        assertEquals(1, points[0].getElementsByTagNameNS("*", "ele").length)
        assertEquals(0, points[3].getElementsByTagNameNS("*", "ele").length)
    }

    @Test fun `GPX elevation is above sea level, not the GPS's ellipsoid height`() {
        val doc = parse(buildTripGpx(seal, sealPoints, UnitSystem.METRIC))
        val ele = doc.all("trkpt")[0].getElementsByTagNameNS("*", "ele").item(0).textContent.toDouble()
        // Patras: the geoid sits about 30 m above the ellipsoid, so 100 m GPS is about 70 m above the sea.
        assertTrue("ele=$ele", ele in 60.0..80.0)
    }

    @Test fun `the summary line is in the driver's units`() {
        val metric = buildTripGpx(seal, sealPoints, UnitSystem.METRIC)
        assertTrue(metric.contains("25.1 km · 32min · 6.20 kWh"))
        val imperial = buildTripGpx(seal, sealPoints, UnitSystem.IMPERIAL)
        assertTrue(imperial.contains("15.6 mi"))
    }

    // ── KML ─────────────────────────────────────────────────────────────────

    @Test fun `a trip's KML is valid XML with its line and its two pins`() {
        val doc = parse(buildTripKml(seal, sealPoints, UnitSystem.METRIC))
        assertEquals("kml", doc.documentElement.localName)
        assertEquals(1, doc.all("LineString").size)
        val pins = doc.all("Point")
        assertEquals(2, pins.size)
        assertEquals("21.735000,38.246000", pins[0].textContent.trim())
        val line = doc.all("LineString").first().getElementsByTagNameNS("*", "coordinates").item(0).textContent
            .trim().lines()
        // Longitude first, as KML writes it; the position-less reading is left out.
        assertEquals("21.735000,38.246000", line.first())
        assertEquals("21.740100,38.250100", line.last())
        assertFalse(line.any { it.startsWith("0.000000") })
    }

    @Test fun `KML leaves out a car standing still, but keeps where it ended`() {
        val still = (0 until 60).map { point(1, at(9, 10, 0, it), 38.246, 21.735 + it * 1e-7) }  // under 1 m
        val moved = point(1, at(9, 10, 2), 38.247, 21.735)
        val line = kmlLinePoints(still + moved)
        assertEquals(2, line.size)
        assertEquals(moved, line.last())
    }

    @Test fun `a drive with a single position has its start pin and no line`() {
        val doc = parse(buildTripKml(seal, listOf(point(965, at(9, 17, 35), 38.246, 21.735)), UnitSystem.METRIC))
        assertEquals(0, doc.all("LineString").size)
        assertEquals(1, doc.all("Point").size)
    }

    @Test fun `a trip without positions still makes a valid, empty file`() {
        val empty = listOf(point(965, at(9, 17, 35), 0.0, 0.0))
        assertEquals(0, parse(buildTripKml(seal, empty, UnitSystem.METRIC)).all("Placemark").size)
        assertEquals(0, parse(buildTripGpx(seal, empty, UnitSystem.METRIC)).all("trkpt").size)
    }

    // ── Trip 1 / Trip 2 ─────────────────────────────────────────────────────

    private val journey = JourneyEntity(
        slot = 2, startTime = at(12, 9), endTime = at(14, 19), autoStop = JourneyAutoStop.WEEKEND.name,
    )
    private val drives = listOf(
        trip(41, at(12, 9, 14), minutes = 70, km = 84.2, kwh = 14.1),
        trip(42, at(13, 16, 5), minutes = 30, km = 20.0, kwh = 4.0),
    )
    private val data = JourneyExportData(slot = 2, journey = journey, drives = drives)
    private val readings = mapOf(
        41L to listOf(point(41, at(12, 9, 14), 37.98, 23.72), point(41, at(12, 9, 15), 37.99, 23.73)),
        42L to listOf(point(42, at(13, 16, 5), 38.0, 23.8), point(42, at(13, 16, 6), 38.01, 23.81)),
    )

    @Test fun `Trip 2's GPX has a track per drive, read a drive at a time`() {
        val asked = mutableListOf<Long>()
        val out = StringBuilder()
        runBlocking {
            writeJourneyGpx(out, "Trip 2", data, UnitSystem.METRIC, { id -> asked += id; readings.getValue(id) }, utc)
        }
        val doc = parse(out.toString())
        assertEquals(listOf(41L, 42L), asked)
        val tracks = doc.all("trk")
        assertEquals(2, tracks.size)
        assertEquals("Drive 1 · Dec 12, 09:14", tracks[0].getElementsByTagNameNS("*", "name").item(0).textContent)
        assertEquals("Drive 2 · Dec 13, 16:05", tracks[1].getElementsByTagNameNS("*", "name").item(0).textContent)
        assertTrue(out.contains("2 drives · 104.2 km · 1h 40min"))
    }

    @Test fun `Trip 2's KML has a folder per drive with its line and pins`() {
        val out = StringBuilder()
        runBlocking { writeJourneyKml(out, "Trip 2", data, UnitSystem.METRIC, { readings.getValue(it) }, utc) }
        val doc = parse(out.toString())
        assertEquals(2, doc.all("Folder").size)
        assertEquals(2, doc.all("LineString").size)
        assertEquals(4, doc.all("Point").size)
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    @Test fun `names are escaped, and characters XML can't hold are dropped`() {
        assertEquals("A &amp; B &lt;x&gt; &quot;q&quot; &apos;s&apos;", xmlEscape("A & B <x> \"q\" 's'"))
        assertEquals("ab", xmlEscape("a\u0001b"))
    }

    @Test fun `segments split only at a gap of two minutes or more`() {
        val points = listOf(
            point(1, 0L, 1.0, 1.0),
            point(1, 119_000L, 1.0, 1.0),
            point(1, 239_000L, 1.0, 1.0),
        )
        assertEquals(listOf(2, 1), routeSegments(points).map { it.size })
        assertNull(routeSegments(emptyList()).firstOrNull())
    }
}
