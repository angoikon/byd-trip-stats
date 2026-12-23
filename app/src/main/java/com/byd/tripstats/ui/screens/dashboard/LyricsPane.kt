package com.byd.tripstats.ui.screens.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.byd.tripstats.R
import com.byd.tripstats.data.preferences.PreferencesManager
import com.byd.tripstats.media.LyricLine
import com.byd.tripstats.media.Lyrics
import com.byd.tripstats.media.LyricsFinder
import com.byd.tripstats.media.LyricsQuery
import com.byd.tripstats.media.MusicControls
import com.byd.tripstats.media.MusicState
import com.byd.tripstats.media.lineAt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The list goes back to the line being sung this long after a finger last moved it. */
private const val FOLLOW_AGAIN_AFTER_MS = 4_000L

/**
 * The track's lyrics in the larger music view: the question first, as looking them up goes online, and
 * nothing is sent before it is allowed. [query] is null for a track that can't be looked up.
 */
@Composable
internal fun LyricsPane(track: MusicState.Track, query: LyricsQuery?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { PreferencesManager(context.applicationContext) }
    val allowed by prefs.lyricsAllowed.collectAsState(initial = prefs.getCachedLyricsAllowed())
    val scope = rememberCoroutineScope()
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!allowed) {
            LyricsMessage(
                text = stringResource(R.string.music_lyrics_consent),
                action = stringResource(R.string.d5_consent_allow),
                onAction = { scope.launch { prefs.saveLyricsAllowed(true) } }
            )
        } else if (query == null) {
            LyricsMessage(stringResource(R.string.music_lyrics_none))
        } else {
            FoundLyrics(track, query)
        }
    }
}

@Composable
private fun FoundLyrics(track: MusicState.Track, query: LyricsQuery) {
    val context = LocalContext.current
    var attempt by remember(query) { mutableIntStateOf(0) }
    var lyrics by remember(query, attempt) { mutableStateOf(LyricsFinder.cached(query)) }
    LaunchedEffect(query, attempt) {
        if (lyrics != null) return@LaunchedEffect
        // Skipping through tracks, or a track whose details still arrive one by one, asks for nothing.
        delay(500)
        lyrics = LyricsFinder.find(context.applicationContext, query)
    }
    when (val found = lyrics) {
        null -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        is Lyrics.Synced -> SyncedLyrics(track, found.lines)
        is Lyrics.Plain -> PlainLyrics(found.lines)
        Lyrics.Instrumental -> LyricsMessage(stringResource(R.string.music_lyrics_instrumental))
        Lyrics.NotFound -> LyricsMessage(stringResource(R.string.music_lyrics_none))
        Lyrics.Failed -> LyricsMessage(
            text = stringResource(R.string.music_lyrics_failed),
            action = stringResource(R.string.retry),
            onAction = { attempt++ }
        )
    }
}

/** Moves with the music, the line being sung in full color; a tap on a line plays from there. */
@Composable
private fun SyncedLyrics(track: MusicState.Track, lines: List<LyricLine>) {
    val list = rememberLazyListState()
    var current by remember(lines) { mutableIntStateOf(lineAt(lines, track.positionMs())) }
    var following by remember(lines) { mutableStateOf(true) }
    val dragged by list.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(lines, track.reportedAtMs, track.reportedPositionMs, track.playing) {
        while (true) {
            val position = track.positionMs()
            current = lineAt(lines, position)
            if (!track.playing) break
            // Asleep until the next line, at most a second.
            val next = lines.getOrNull(current + 1) ?: break
            delay((next.atMs - position).coerceIn(50L, 1_000L))
        }
    }
    LaunchedEffect(lines, dragged) {
        if (dragged) following = false
        else if (!following) { delay(FOLLOW_AGAIN_AFTER_MS); following = true }
    }
    LaunchedEffect(lines) { list.scrollToItem(current.coerceAtLeast(0)) }
    LaunchedEffect(lines, current, following) {
        if (following) list.animateScrollToItem(current.coerceAtLeast(0))
    }

    val sung = MaterialTheme.colorScheme.onPrimaryContainer
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            // The line being sung sits a third of the way down, with room for the last one to get there.
            contentPadding = PaddingValues(top = maxHeight * 0.33f, bottom = maxHeight * 0.55f)
        ) {
            itemsIndexed(lines) { index, line ->
                val color by animateColorAsState(if (index == current) sung else sung.copy(alpha = 0.45f), label = "lyric")
                Text(
                    text = line.text.ifEmpty { "♪" },
                    style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                    fontWeight = FontWeight.Bold,
                    color = color,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = track.canSeek) {
                            MusicControls.seekTo(line.atMs)
                            following = true
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
            item { LyricsSource() }
        }
    }
}

@Composable
private fun PlainLyrics(lines: List<String>) {
    val scroll = remember(lines) { ScrollState(0) }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 8.dp)) {
        Text(
            text = stringResource(R.string.music_lyrics_untimed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = lines.joinToString("\n"),
            style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth()
        )
        LyricsSource()
    }
}

@Composable
private fun LyricsSource() {
    Text(
        text = "LRCLIB",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp)
    )
}

@Composable
private fun LyricsMessage(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center
        )
        if (action != null) {
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}
