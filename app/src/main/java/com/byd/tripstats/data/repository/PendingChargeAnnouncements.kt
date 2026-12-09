package com.byd.tripstats.data.repository

import com.byd.tripstats.data.local.entity.ChargingSessionEntity
import com.byd.tripstats.data.notify.ChargeOrigin
import org.json.JSONArray
import org.json.JSONObject

/**
 * The rules of the closed charging sessions not yet announced, apart from the preferences file
 * they live in so they can be tested. [ChargingRepository] adds the lock and the disk.
 *
 * A session is closed in the database at once, but announced (MQTT, Telegram, the companion's
 * feed) only when [ChargingRepository]'s post-charge settle window has run out, for a near-full
 * charge that ended with the car off. On DiLink-5 the head unit goes to standby within minutes of
 * a charge ending, and standby force-stops the app: the wait never finished, the session stayed in
 * Charging History and no `charge_session` ever reached the broker (issue #37, a Sealion 7:
 * 13 → 98 % and 45 → 99 %, every session under 90 % arriving normally). The closed row is never
 * looked at again, so an entry is written here before the wait and removed once the session has
 * gone out; whatever is left at the next start was cut off, and goes out then.
 */
internal object PendingChargeAnnouncements {

    /** No more are kept than this: a session that can never be sent must not grow the file. */
    const val MAX_ENTRIES = 20

    /**
     * [endTime] identifies the row as well as [sessionId] does: a restored backup can hold a
     * different session under the same id, and a session's end never moves once it is closed
     * (the settle revises its levels and energy, not its times).
     */
    data class Entry(val sessionId: Long, val endTime: Long?, val origin: ChargeOrigin)

    /** A stored list that will not parse is discarded, and so is an entry that will not. */
    fun parse(stored: String?): MutableList<Entry> {
        if (stored.isNullOrBlank()) return mutableListOf()
        val array = runCatching { JSONArray(stored) }.getOrNull() ?: return mutableListOf()
        val entries = mutableListOf<Entry>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optLong(KEY_ID, -1L).takeIf { it > 0L } ?: continue
            val origin = ChargeOrigin.entries.firstOrNull { it.wireName == o.optString(KEY_ORIGIN) } ?: continue
            val endTime = if (o.has(KEY_END)) o.optLong(KEY_END) else null
            entries += Entry(id, endTime, origin)
        }
        return entries
    }

    /** Null for an empty list, so the caller removes the key instead of storing "[]". */
    fun encode(entries: List<Entry>): String? {
        if (entries.isEmpty()) return null
        val array = JSONArray()
        for (e in entries) {
            val o = JSONObject().put(KEY_ID, e.sessionId).put(KEY_ORIGIN, e.origin.wireName)
            if (e.endTime != null) o.put(KEY_END, e.endTime)
            array.put(o)
        }
        return array.toString()
    }

    /** Adds [entry], replacing one for the same session, then drops the oldest down to [max]. */
    fun add(entries: MutableList<Entry>, entry: Entry, max: Int = MAX_ENTRIES) {
        entries.removeAll { it.sessionId == entry.sessionId }
        entries += entry
        while (entries.size > max) entries.removeAt(0)
    }

    /** @return whether there was one to remove. */
    fun remove(entries: MutableList<Entry>, sessionId: Long): Boolean =
        entries.removeAll { it.sessionId == sessionId }

    /** Whether [row] is still the session [entry] was written for: closed, with the same end. */
    fun sameSession(entry: Entry, row: ChargingSessionEntity?): Boolean =
        row != null && row.id == entry.sessionId && !row.isActive && row.endTime == entry.endTime

    /**
     * Whether a session announced only at the next start still earns the push and the companion's
     * feed. MQTT takes it either way, as it takes every close. Only a live close was ever pushed,
     * and only while it is news: by the recovered rule ([ChargeOrigin.RECOVERED_NEWS_MS]), since
     * it is now as late as a recovered close. A DiLink-5 app revived seconds after the standby
     * kill is in time; one that waits for the next drive is not, and "charging complete" about
     * last night is no longer true in the present tense.
     */
    fun stillNews(entry: Entry, endTime: Long?, nowMs: Long): Boolean =
        entry.origin == ChargeOrigin.LIVE && endTime != null &&
            (nowMs - endTime) in 0..ChargeOrigin.RECOVERED_NEWS_MS

    private const val KEY_ID = "id"
    private const val KEY_END = "end"
    private const val KEY_ORIGIN = "origin"
}
