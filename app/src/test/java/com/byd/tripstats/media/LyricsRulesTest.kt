package com.byd.tripstats.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which lyrics belong to the track that plays, and which line is being sung. Pure JVM; made-up texts. */
class LyricsRulesTest {

    private val query = LyricsQuery("Night Road", "Someone", 200)
    private fun hit(
        title: String = "Night Road", sec: Double = 200.0, synced: String? = null, plain: String? = null, instrumental: Boolean = false,
    ) = LyricsHit(title, sec, instrumental, synced, plain)

    @Test fun `a track without title, artist or length isn't looked up`() {
        assertEquals(LyricsQuery("Night Road", "Someone", 200), lyricsQuery(" Night Road ", "Someone", 199_600))
        assertNull(lyricsQuery(null, "Someone", 200_000))
        assertNull(lyricsQuery("Night Road", " ", 200_000))
        assertNull(lyricsQuery("Some radio", "Someone", 0))
    }

    @Test fun `what players add to a title is left out, what belongs to it stays`() {
        assertEquals("Night Road", plainTitle("Night Road - 2011 Remaster"))
        assertEquals("Night Road", plainTitle("Night Road (feat. Someone Else)"))
        assertEquals("Night Road", plainTitle("Night Road [Live at Home] - Radio Edit"))
        assertEquals("(I Went) Home", plainTitle("(I Went) Home"))
        assertEquals("Home - Again", plainTitle("Home - Again"))
        assertEquals("(Live)", plainTitle("(Live)"))
    }

    @Test fun `the first of several artists`() {
        assertEquals("Someone", firstArtist("Someone, Another"))
        assertEquals("Someone", firstArtist("Someone feat. Another"))
        assertEquals("Someone", firstArtist("Someone"))
    }

    @Test fun `timed lyrics only from a recording of the same length, the closest first`() {
        val hits = listOf(
            hit(sec = 260.0, synced = "[00:01.00] far"),
            hit(sec = 202.5, synced = "[00:01.00] near"),
            hit(sec = 200.4, synced = "[00:01.00] nearest"),
        )
        assertEquals(Lyrics.Synced(listOf(LyricLine(1000, "nearest"))), chooseLyrics(query, hits))
        assertEquals(Lyrics.NotFound, chooseLyrics(query, hits.take(1)))
    }

    @Test fun `another cut of the song gives its words without the times`() {
        assertEquals(
            Lyrics.Plain(listOf("one", "", "two")),
            chooseLyrics(query, listOf(hit(sec = 212.0, synced = "[00:01.00] one\n[00:03.00]\n[00:04.00] two")))
        )
    }

    @Test fun `timed lyrics win over plain ones of a closer length`() {
        val hits = listOf(hit(plain = "words"), hit(sec = 202.0, synced = "[00:01.00] timed"))
        assertTrue(chooseLyrics(query, hits) is Lyrics.Synced)
        assertEquals(Lyrics.Plain(listOf("words")), chooseLyrics(query, hits.take(1)))
    }

    @Test fun `another song is never taken`() {
        assertEquals(Lyrics.NotFound, chooseLyrics(query, listOf(hit(title = "Night Roads", synced = "[00:01.00] no"))))
        assertTrue(chooseLyrics(query, listOf(hit(title = "NIGHT ROAD (Remastered)", synced = "[00:01.00] yes"))) is Lyrics.Synced)
    }

    @Test fun `instrumental, and nothing at all`() {
        assertEquals(Lyrics.Instrumental, chooseLyrics(query, listOf(hit(instrumental = true))))
        assertEquals(Lyrics.NotFound, chooseLyrics(query, listOf(hit(synced = "", plain = " "))))
        assertEquals(Lyrics.NotFound, chooseLyrics(query, emptyList()))
    }

    @Test fun `LRC times, repeats, tags and gaps`() {
        val lines = parseLrc("[ar:Someone]\n[00:12.5] b\n[00:02.34][01:05.120] a <00:03.00>[x]\n[00:20.00]\n[00:21.00] \nno time\n[00:30] c")
        assertEquals(
            listOf(
                LyricLine(2_340, "a [x]"), LyricLine(12_500, "b"), LyricLine(20_000, ""),
                LyricLine(30_000, "c"), LyricLine(65_120, "a [x]"),
            ),
            lines
        )
    }

    @Test fun `the line being sung`() {
        val lines = listOf(LyricLine(1000, "a"), LyricLine(2000, "b"))
        assertEquals(-1, lineAt(lines, 999))
        assertEquals(0, lineAt(lines, 1000))
        assertEquals(0, lineAt(lines, 1999))
        assertEquals(1, lineAt(lines, 60_000))
        assertEquals(-1, lineAt(emptyList(), 5))
    }
}
