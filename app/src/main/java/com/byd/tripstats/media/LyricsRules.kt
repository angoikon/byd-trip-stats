package com.byd.tripstats.media

import kotlin.math.abs

/** The track lyrics are looked up for. Only these three leave the car. */
data class LyricsQuery(val title: String, val artist: String, val durationSec: Int)

/** One line and the moment it is sung; blank [text] is a passage without words. */
data class LyricLine(val atMs: Long, val text: String)

sealed interface Lyrics {
    /** Timed to the track, in order. */
    data class Synced(val lines: List<LyricLine>) : Lyrics
    data class Plain(val lines: List<String>) : Lyrics
    object Instrumental : Lyrics
    object NotFound : Lyrics
    /** No answer from the service; worth another try. */
    object Failed : Lyrics
}

/** One entry of the lyrics service. */
internal data class LyricsHit(
    val title: String,
    val durationSec: Double,
    val instrumental: Boolean,
    val synced: String?,
    val plain: String?,
)

/** Without a title, an artist and a length (a radio station) any match would be a guess. */
internal fun lyricsQuery(title: String?, artist: String?, durationMs: Long): LyricsQuery? {
    if (title.isNullOrBlank() || artist.isNullOrBlank() || durationMs <= 0) return null
    return LyricsQuery(title.trim(), artist.trim(), ((durationMs + 500) / 1000).toInt())
}

private val VERSION_WORDS = Regex(
    "\\b(feat|ft|featuring|with|remaster(ed)?|live|edit|version|mix|mono|stereo|single|deluxe|bonus|from|acoustic|soundtrack)\\b",
    RegexOption.IGNORE_CASE,
)
private val BRACKETED = Regex("\\s*[(\\[][^()\\[\\]]*[)\\]]")

/**
 * The song's name without what players add to it: "Song - 2011 Remaster" and "Song (feat. X)" are both
 * "Song". A dash or brackets that belong to the name stay.
 */
internal fun plainTitle(title: String): String {
    val unbracketed = BRACKETED.replace(title) { if (VERSION_WORDS.containsMatchIn(it.value)) "" else it.value }
    val dash = unbracketed.indexOf(" - ")
    val undashed = if (dash > 0 && VERSION_WORDS.containsMatchIn(unbracketed.substring(dash))) unbracketed.substring(0, dash)
    else unbracketed
    return undashed.trim().ifEmpty { title.trim() }
}

/** The first of several artists: the service lists a song under one, players name them all. */
internal fun firstArtist(artist: String): String =
    artist.split(", ", "; ", " & ", " feat. ", " ft. ").first().trim().ifEmpty { artist.trim() }

private fun sameName(a: String, b: String): Boolean {
    fun key(s: String) = plainTitle(s).lowercase().filter(Char::isLetterOrDigit)
    return key(a) == key(b)
}

/** Recordings whose length differs by up to this are taken for the same one, so the times fit. */
private const val SAME_RECORDING_SEC = 3.0
/** Up to this, the same song in another cut: the words fit, the times don't. */
private const val SAME_SONG_SEC = 20.0

/** The lyrics among [hits] that belong to [query]; timed ones only when the recording's length fits. */
internal fun chooseLyrics(query: LyricsQuery, hits: List<LyricsHit>): Lyrics {
    val near = hits
        .filter { sameName(it.title, query.title) && abs(it.durationSec - query.durationSec) <= SAME_SONG_SEC }
        .sortedBy { abs(it.durationSec - query.durationSec) }
    val same = near.filter { abs(it.durationSec - query.durationSec) <= SAME_RECORDING_SEC }
    same.forEach { hit ->
        val lines = hit.synced?.let(::parseLrc).orEmpty()
        if (lines.any { it.text.isNotEmpty() }) return Lyrics.Synced(lines)
    }
    near.forEach { hit ->
        val lines = (hit.plain ?: hit.synced?.let(::parseLrc)?.joinToString("\n") { it.text })
            ?.trim()?.lines()?.map(String::trim).orEmpty()
        if (lines.any(String::isNotEmpty)) return Lyrics.Plain(lines)
    }
    return if (same.any { it.instrumental }) Lyrics.Instrumental else Lyrics.NotFound
}

private val TIME_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")
private val WORD_TIME = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")

/**
 * LRC: `[mm:ss.xx] text`, with several times in front of a line that repeats. Lines without a time
 * (`[ar:…]` and the like) are left out, and so is every blank one after another blank one.
 */
internal fun parseLrc(lrc: String): List<LyricLine> {
    val lines = ArrayList<LyricLine>()
    lrc.lineSequence().forEach { raw ->
        val line = raw.trim()
        val times = ArrayList<Long>()
        var end = 0
        while (true) {
            val tag = TIME_TAG.find(line, end)?.takeIf { line.substring(end, it.range.first).isBlank() } ?: break
            val (min, sec, fraction) = tag.destructured
            times += (min.toLong() * 60 + sec.toLong()) * 1000 + fraction.padEnd(3, '0').toLong()
            end = tag.range.last + 1
        }
        val text = line.substring(end).replace(WORD_TIME, "").trim()
        times.forEach { lines += LyricLine(it, text) }
    }
    lines.sortBy { it.atMs }
    return lines.filterIndexed { i, line -> line.text.isNotEmpty() || i == 0 || lines[i - 1].text.isNotEmpty() }
}

/** The line being sung at [positionMs], or -1 before the first. */
internal fun lineAt(lines: List<LyricLine>, positionMs: Long): Int = lines.indexOfLast { it.atMs <= positionMs }
