package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.notify.ChargeOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #37 (Sealion 7, DiLink-5): a near-full charge that ended with the car off was closed in the
 * database and then announced only after the post-charge settle window, and the head unit's standby
 * stopped the app before that, so the `charge_session` never reached the broker.
 *
 * - [PendingChargeAnnouncements] — a close is written down before the wait and crossed off once
 *   announced, so one cut off goes out at the next start;
 * - [ChargingRepository.sinceChargeStoppedMs] / [ChargingRepository.settleWindowMs] — on DiLink-5 the
 *   window is measured from when the current stopped, not from the end of the data source's hold.
 */
class PendingChargeAnnouncementsTest {

    private val p = PendingChargeAnnouncements

    private fun entry(id: Long, end: Long? = 1_000L * id, origin: ChargeOrigin = ChargeOrigin.LIVE) =
        PendingChargeAnnouncements.Entry(id, end, origin)

    // ── Storage ───────────────────────────────────────────────────────────────

    @Test
    fun `entries survive a round trip`() {
        val entries = listOf(
            entry(5, end = 1_733_664_000_000L),
            entry(6, end = null, origin = ChargeOrigin.RECOVERED),
            entry(7, origin = ChargeOrigin.SOC_ESTIMATE),
        )
        assertEquals(entries, p.parse(p.encode(entries)))
    }

    @Test
    fun `an empty list is no key at all`() {
        assertNull(p.encode(emptyList()))
        assertTrue(p.parse(null).isEmpty())
        assertTrue(p.parse("").isEmpty())
    }

    @Test
    fun `a damaged list is discarded, and so is a damaged entry`() {
        assertTrue(p.parse("not json").isEmpty())
        val parsed = p.parse(
            """[{"id":5,"end":5000,"origin":"live"},{"id":6,"origin":"nonsense"},{"origin":"live"},7,""" +
                """{"id":8,"end":8000,"origin":"recovered"}]"""
        )
        assertEquals(listOf(entry(5, end = 5000L), entry(8, end = 8000L, origin = ChargeOrigin.RECOVERED)), parsed)
    }

    @Test
    fun `a session is written down once`() {
        val entries = mutableListOf(entry(5), entry(6))
        p.add(entries, entry(5, origin = ChargeOrigin.RECOVERED))
        assertEquals(listOf(entry(6), entry(5, origin = ChargeOrigin.RECOVERED)), entries)
    }

    @Test
    fun `the list is bounded, the oldest going first`() {
        val entries = mutableListOf<PendingChargeAnnouncements.Entry>()
        for (id in 1L..25L) p.add(entries, entry(id))
        assertEquals(PendingChargeAnnouncements.MAX_ENTRIES, entries.size)
        assertEquals(6L, entries.first().sessionId)
        assertEquals(25L, entries.last().sessionId)
    }

    @Test
    fun `crossing off removes that session only`() {
        val entries = mutableListOf(entry(5), entry(6))
        assertTrue(p.remove(entries, 5))
        assertEquals(listOf(entry(6)), entries)
        assertFalse(p.remove(entries, 5))
    }

    // ── Which row it was ──────────────────────────────────────────────────────

    private fun row(id: Long = 5, end: Long? = 5_000L, active: Boolean = false) = ChargingSessionEntity(
        id = id, startTime = 1_000L, endTime = end, socStart = 45.0, socEnd = 99.0, isActive = active,
    )

    @Test
    fun `the closed row it was written for is the same session`() {
        assertTrue(p.sameSession(entry(5, end = 5_000L), row()))
    }

    @Test
    fun `a row that is gone, open again or ends elsewhere is not`() {
        assertFalse(p.sameSession(entry(5, end = 5_000L), null))
        assertFalse(p.sameSession(entry(5, end = 5_000L), row(active = true)))
        // A restored backup holding another session under the same id.
        assertFalse(p.sameSession(entry(5, end = 5_000L), row(end = 9_000L)))
        assertFalse(p.sameSession(entry(5, end = 5_000L), row(id = 6)))
    }

    // ── Push at the next start ────────────────────────────────────────────────

    private val ended = 1_733_664_000_000L

    @Test
    fun `a live close is still news when the app is back within minutes`() {
        // DiLink-5: standby force-stop, the supervisor revives the app ~10 s later.
        assertTrue(p.stillNews(entry(5), ended, ended + 7 * 60_000L))
        assertTrue(p.stillNews(entry(5), ended, ended + ChargeOrigin.RECOVERED_NEWS_MS))
    }

    @Test
    fun `a live close found at the next drive is not news`() {
        assertFalse(p.stillNews(entry(5), ended, ended + ChargeOrigin.RECOVERED_NEWS_MS + 1))
        assertFalse(p.stillNews(entry(5), ended, ended + 9 * 3_600_000L))
    }

    @Test
    fun `only a live close is ever pushed from here`() {
        assertFalse(p.stillNews(entry(5, origin = ChargeOrigin.RECOVERED), ended, ended + 60_000L))
        assertFalse(p.stillNews(entry(5, origin = ChargeOrigin.SOC_ESTIMATE), ended, ended + 60_000L))
    }

    @Test
    fun `no end, or an end in the future, is not news`() {
        assertFalse(p.stillNews(entry(5), null, ended))
        assertFalse(p.stillNews(entry(5), ended, ended - 60_000L))
    }

    // ── Settle window ─────────────────────────────────────────────────────────

    private val grace = ChargingRepository.SETTLE_GRACE_MS
    private val minWindow = ChargingRepository.SETTLE_MIN_WINDOW_MS
    private val di5Hold = com.byd.tripstats.sdk.DI5_CHARGING_PAUSE_HOLD_MS

    @Test
    fun `a close as the current stops gets the whole window`() {
        assertEquals(grace, ChargingRepository.settleWindowMs(0L))
        assertEquals(grace - 30_000L, ChargingRepository.settleWindowMs(30_000L))
    }

    @Test
    fun `a close after a hold gets the minimum`() {
        assertEquals(minWindow, ChargingRepository.settleWindowMs(ChargingRepository.CHARGE_PAUSE_HOLD_MS))
        assertEquals(minWindow, ChargingRepository.settleWindowMs(di5Hold))
        assertEquals(grace, ChargingRepository.settleWindowMs(-5_000L))
    }

    @Test
    fun `DiLink-5 measures from the last point, since its hold keeps the packets coming`() {
        // Issue #37: the data source held the charge 5 min at 0 kW, so the last charging packet
        // came just now; the last point stored is when the current stopped.
        val since = ChargingRepository.sinceChargeStoppedMs(
            isDiLink5 = true, sinceLastChargingPacketMs = 1_000L, sinceLastPointMs = di5Hold + 2_000L,
        )
        assertEquals(di5Hold + 2_000L, since)
        assertEquals(minWindow, ChargingRepository.settleWindowMs(since))
    }

    @Test
    fun `DiLink-3 keeps measuring from the last charging packet`() {
        assertEquals(10_000L, ChargingRepository.sinceChargeStoppedMs(
            isDiLink5 = false, sinceLastChargingPacketMs = 10_000L, sinceLastPointMs = 600_000L,
        ))
    }

    @Test
    fun `a DiLink-5 clock that stepped back counts as nothing`() {
        assertEquals(1_000L, ChargingRepository.sinceChargeStoppedMs(
            isDiLink5 = true, sinceLastChargingPacketMs = 1_000L, sinceLastPointMs = -3_600_000L,
        ))
        assertEquals(0L, ChargingRepository.sinceChargeStoppedMs(
            isDiLink5 = true, sinceLastChargingPacketMs = -1L, sinceLastPointMs = null,
        ))
    }
}
