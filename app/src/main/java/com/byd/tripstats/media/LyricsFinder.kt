package com.byd.tripstats.media

import android.content.Context
import com.byd.tripstats.BuildConfig
import com.byd.tripstats.util.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lyrics from LRCLIB (lrclib.net), a free community service without accounts or keys.
 *
 * The only part of the music controls that goes online, so it runs only once the user has allowed it
 * (`lyricsAllowed`) and only while they have the lyrics open. It sends the track's title, artist and
 * length, and the app's name and version. What comes back stays in memory, never on disk, and
 * `diag.log` gets no title and no artist.
 */
object LyricsFinder {
    private const val TAG = "Music"
    private const val API = "https://lrclib.net/api"
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val CACHED_TRACKS = 20

    private val cache = object : LinkedHashMap<LyricsQuery, Lyrics>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<LyricsQuery, Lyrics>?) = size > CACHED_TRACKS
    }
    private var lastFailure: String? = null

    fun cached(query: LyricsQuery): Lyrics? = synchronized(cache) { cache[query] }

    suspend fun find(context: Context, query: LyricsQuery): Lyrics {
        cached(query)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                lookUp(query).also { found ->
                    synchronized(cache) { cache[query] = found }
                    lastFailure = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = if (e is HttpStatus) "HTTP ${e.code}" else e.javaClass.simpleName
                if (reason != lastFailure) DiagLog.event(context, TAG, "lyrics lookup failed: $reason")
                lastFailure = reason
                Lyrics.Failed
            }
        }
    }

    /**
     * The exact entry first; then a search, under the song's plain name and its first artist. The album
     * isn't sent: a song is on many, and one the service doesn't know finds nothing.
     */
    private fun lookUp(query: LyricsQuery): Lyrics {
        val exact = request(
            "get", "track_name" to query.title, "artist_name" to query.artist, "duration" to query.durationSec.toString()
        )?.let(::hitOf)
        val first = exact?.let { chooseLyrics(query, listOf(it.copy(title = query.title))) } ?: Lyrics.NotFound
        if (first is Lyrics.Synced || first == Lyrics.Instrumental) return first
        val hits = (request("search", "track_name" to plainTitle(query.title), "artist_name" to firstArtist(query.artist)) as? JsonArray)
            .orEmpty().mapNotNull(::hitOf)
        val searched = chooseLyrics(query, hits)
        return if (first is Lyrics.Plain && searched !is Lyrics.Synced) first else searched
    }

    private fun hitOf(json: JsonElement): LyricsHit? {
        val entry = json as? JsonObject ?: return null
        fun field(name: String) = entry[name] as? JsonPrimitive
        return LyricsHit(
            title = field("trackName")?.contentOrNull ?: return null,
            durationSec = field("duration")?.doubleOrNull ?: return null,
            instrumental = field("instrumental")?.booleanOrNull == true,
            synced = field("syncedLyrics")?.contentOrNull,
            plain = field("plainLyrics")?.contentOrNull,
        )
    }

    private class HttpStatus(val code: Int) : IOException("HTTP $code")

    /** The parsed answer, or null for "no such track". */
    private fun request(endpoint: String, vararg params: Pair<String, String>): JsonElement? {
        val url = params.joinToString("&", prefix = "$API/$endpoint?") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            // Android's own names the head unit's model and firmware.
            setRequestProperty("User-Agent", "BydTripStats/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code != HttpURLConnection.HTTP_OK) throw HttpStatus(code)
            val body = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("answer too large")
                }
                out.toString("UTF-8")
            }
            return Json.parseToJsonElement(body)
        } finally {
            conn.disconnect()
        }
    }
}
