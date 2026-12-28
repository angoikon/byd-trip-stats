package com.byd.tripstats.ui.screens.dashboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.byd.tripstats.R
import com.byd.tripstats.media.BydSource
import com.byd.tripstats.media.LyricsQuery
import com.byd.tripstats.media.MusicControls
import com.byd.tripstats.media.MusicSource
import com.byd.tripstats.media.MusicState
import com.byd.tripstats.media.formatTrackTime
import com.byd.tripstats.media.lyricsQuery
import kotlinx.coroutines.delay

/**
 * From this window width the top bar has room for the controls beside the car's name and the icons
 * ([MusicTopBarSlot]); below it, in split screen, they get a bar of their own ([MusicSecondBar]).
 */
internal const val MUSIC_IN_TOP_BAR_FROM_DP = 1100

/** From this width of the title slot the track's texts get more room, with enough left for the car's longest names. */
private val WIDE_TEXT_FROM: Dp = 800.dp

/** Larger than the icons beside them: a skip or pause symbol fills only half of its icon. */
private val BAR_ICON_SIZE: Dp = 42.dp

/**
 * The top bar's title slot at full width, the same in all three layouts: [name] (the car's), and at
 * its end what's playing with previous, play/pause and next, set apart from the icons after it. The
 * buttons keep their place whatever the length of the title, so a finger finds them again.
 *
 * The player is watched only while this is on screen, so [shown] off, or another screen, costs nothing.
 */
@Composable
internal fun MusicTopBarSlot(shown: Boolean, name: @Composable () -> Unit) {
    if (!shown) {
        name()
        return
    }
    val state = watchedPlayer()
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val textWidth = if (maxWidth >= WIDE_TEXT_FROM) 280.dp else 200.dp
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) { name() }
            if (state != MusicState.Hidden) {
                Spacer(Modifier.width(12.dp))
                when (state) {
                    is MusicState.Track -> TrackControls(state, textWidth, onOpen = { showDialog = true })
                    else -> Box {
                        val sources = offeredSources()
                        var showSources by remember { mutableStateOf(false) }
                        IconButton(
                            onClick = { if (sources.isEmpty()) MusicControls.openPlayer(context) else showSources = true }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = if (sources.isEmpty()) stringResource(R.string.music_open_app, "Spotify")
                                else stringResource(R.string.music_source),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        SourceMenu(showSources, sources, onDismiss = { showSources = false })
                    }
                }
                // The brand's own divider, so the music reads as a group and not as the first icon.
                VerticalDivider(
                    modifier = Modifier.padding(start = 16.dp, end = 12.dp).height(24.dp),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.4f)
                )
            }
        }
    }
    MusicDialogHost(state, showDialog, onDismiss = { showDialog = false })
}

/**
 * Split screen: a slim bar of its own, as the top bar has no room left beside the car's name and the
 * icons. Only while there is a track, so the dashboard keeps its height otherwise.
 *
 * It goes under the top bar in Cards and Essentials. Classic has it as a card above the range chart
 * ([asCard]): the chart can give the height, the eight vehicle cards beside it can't (their last lines
 * were cut off on a 540 dp high window, the dev Seal's).
 */
@Composable
internal fun MusicSecondBar(asCard: Boolean = false) {
    val state = watchedPlayer()
    var showDialog by remember { mutableStateOf(false) }
    if (state is MusicState.Track) {
        if (asCard) {
            val shape = RoundedCornerShape(12.dp)
            Card(
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
                shape = shape,
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                SecondBarRow(state, buttonWidth = 52.dp, onOpen = { showDialog = true })
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer)) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f)
                )
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer) {
                    SecondBarRow(state, buttonWidth = 60.dp, onOpen = { showDialog = true })
                }
            }
        }
    }
    MusicDialogHost(state, showDialog, onDismiss = { showDialog = false })
}

@Composable
private fun SecondBarRow(track: MusicState.Track, buttonWidth: Dp, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackLabel(track, coverSize = 38.dp, onOpen = onOpen, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        // As tall as the bar, which has no height to spare in split screen, and wider than that.
        TransportButtons(track, buttonSize = buttonWidth, iconSize = BAR_ICON_SIZE, gap = 0.dp)
    }
}

/** What the player shows, watched for as long as the caller is on screen. */
@Composable
private fun watchedPlayer(): MusicState {
    WatchPlayerWhileVisible()
    val state by MusicControls.state.collectAsState()
    return state
}

@Composable
private fun MusicDialogHost(state: MusicState, shown: Boolean, onDismiss: () -> Unit) {
    if (!shown) return
    if (state is MusicState.Track) MusicDialog(state, onDismiss)
    // The player went away: nothing left to control.
    else LaunchedEffect(Unit) { onDismiss() }
}

@Composable
private fun WatchPlayerWhileVisible() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var started = false
        fun set(on: Boolean) {
            if (on == started) return
            started = on
            if (on) MusicControls.start(context) else MusicControls.stop()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) set(true)
            if (event == Lifecycle.Event.ON_STOP) set(false)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            set(false)
        }
    }
}

@Composable
private fun TrackControls(track: MusicState.Track, textWidth: Dp, onOpen: () -> Unit) {
    val favourites = track.offersFavourites()
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The star takes its room from the texts, which are short for a station, and not from the car's name.
        val room = if (favourites) textWidth - 56.dp else textWidth
        TrackLabel(track, coverSize = 44.dp, onOpen = onOpen, textModifier = Modifier.widthIn(max = room))
        Spacer(Modifier.width(4.dp))
        if (favourites) {
            TransportButton(
                Icons.Filled.Star, stringResource(R.string.music_radio_favourites),
                enabled = true, buttonSize = 56.dp, iconSize = 30.dp, onClick = openFavourites(track)
            )
        }
        TransportButtons(track, buttonSize = 56.dp, iconSize = BAR_ICON_SIZE, gap = 0.dp)
    }
}

/** Cover, title and artist; a tap opens the larger view, except in that view itself ([onOpen] null). */
@Composable
private fun TrackLabel(
    track: MusicState.Track,
    coverSize: Dp,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                enabled = onOpen != null,
                onClickLabel = stringResource(R.string.music_now_playing),
                onClick = { onOpen?.invoke() }
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(track.cover, size = coverSize, corner = 6.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = textModifier) {
            Text(
                text = track.title ?: track.appName,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            track.artist?.let {
                Text(
                    text = it,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** The cover, or a note on a plain tile until it has loaded (or where the player has none). */
@Composable
private fun Cover(cover: ImageBitmap?, size: Dp, corner: Dp) {
    val shape = RoundedCornerShape(corner)
    if (cover != null) {
        Image(
            bitmap = cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(shape)
        )
    } else {
        Box(
            modifier = Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.55f)
            )
        }
    }
}

/** The radio's favourites open on BYD's screen, which in split screen would cover the app beside this one. */
@Composable
private fun MusicState.Track.offersFavourites(): Boolean = hasFavourites && !inSplitScreen()

/** Opens the list of favourites; while the app knows too few of them, it says first how it learns them. */
@Composable
private fun openFavourites(track: MusicState.Track): () -> Unit {
    val context = LocalContext.current
    var explain by remember { mutableStateOf(false) }
    if (explain) LearnFavouritesDialog(onDismiss = { explain = false })
    return { if (track.stepsFavourites) MusicControls.openFavourites(context) else explain = true }
}

/** The app can't read BYD's list, so each favourite has to play once ([MusicControls.openFavourites]). */
@Composable
private fun LearnFavouritesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MusicControls.favouritesExplained(context) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        icon = {
            Icon(
                Icons.Filled.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = { Text(stringResource(R.string.music_radio_favourites), fontWeight = FontWeight.Bold) },
        text = {
            Text(
                stringResource(R.string.music_radio_learn),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); MusicControls.openFavourites(context) }) {
                Text(stringResource(R.string.music_radio_open_list))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/**
 * Previous, play/pause, next — in that order in every language, as on any player. On the car's radio
 * previous and next go through the favourites.
 */
@Composable
private fun TransportButtons(track: MusicState.Track, buttonSize: Dp, iconSize: Dp, gap: Dp) {
    val favourites = track.stepsFavourites
    val mayCover = !inSplitScreen()
    val context = LocalContext.current
    var explain by remember { mutableStateOf(false) }
    if (explain) LearnFavouritesDialog(onDismiss = { explain = false })
    fun step(up: Boolean) {
        if (favourites) MusicControls.playFavourite(up, mayCover)
        else {
            if (up) MusicControls.next() else MusicControls.previous()
            // Said once: without favourites in BYD's list, going from station to station is all there is.
            if (track.hasFavourites && mayCover && !MusicControls.areFavouritesExplained(context)) explain = true
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            TransportButton(
                Icons.Filled.SkipPrevious, stringResource(R.string.music_previous),
                track.canPrevious || favourites, buttonSize, iconSize,
                { step(up = false) },
                onHold = if (track.canSearchStations) ({ MusicControls.searchStation(up = false) }) else null
            )
            TransportButton(
                if (track.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                stringResource(if (track.playing) R.string.music_pause else R.string.music_play),
                track.canPlayPause, buttonSize, iconSize, MusicControls::playPause
            )
            TransportButton(
                Icons.Filled.SkipNext, stringResource(R.string.music_next),
                track.canNext || favourites, buttonSize, iconSize,
                { step(up = true) },
                onHold = if (track.canSearchStations) ({ MusicControls.searchStation(up = true) }) else null
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransportButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    buttonSize: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
    onHold: (() -> Unit)? = null,
) {
    if (onHold != null && enabled) {
        // An IconButton takes no long press; this looks and measures the same.
        Box(
            modifier = Modifier.size(buttonSize).clip(CircleShape).combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.music_radio_search),
                onLongClick = onHold,
                onClick = onClick
            ),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(iconSize))
        }
        return
    }
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(buttonSize).clip(CircleShape)) {
        Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(iconSize))
    }
}

/** From this width the lyrics go beside the track; below it, in split screen, under it. */
private val LYRICS_BESIDE_FROM: Dp = 640.dp

/**
 * What's playing at a size the passenger can use: a large cover, large buttons and the position. The
 * lyrics take the cover's room once asked for, and stay open from track to track; the next time the
 * view opens, it starts with the cover again.
 */
@Composable
private fun MusicDialog(track: MusicState.Track, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showLyrics by remember { mutableStateOf(false) }
    val query = lyricsQuery(track.title, track.artist, track.durationMs)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Card(
            modifier = if (showLyrics) Modifier.widthIn(max = 1040.dp).fillMaxWidth(0.92f).fillMaxHeight(0.92f)
            else Modifier.widthIn(max = 820.dp).fillMaxWidth(0.92f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            // The lyrics scroll by themselves, in the height that is left.
            Column(
                modifier = (if (showLyrics) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.music_now_playing),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    SourceButton(onAppOpened = onDismiss)
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                }
                Spacer(Modifier.height(8.dp))
                if (showLyrics) TrackWithLyrics(track, query, Modifier.fillMaxWidth().weight(1f))
                else TrackWithCover(track)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // The radio has no lyrics to look up; its favourites take their place.
                    if (!showLyrics && track.offersFavourites()) TextButton(onClick = openFavourites(track)) {
                        Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.music_radio_favourites))
                    } else TextButton(onClick = { showLyrics = !showLyrics }, enabled = showLyrics || query != null) {
                        Icon(Icons.Filled.Lyrics, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (showLyrics) R.string.music_lyrics_hide else R.string.music_lyrics))
                    }
                    TextButton(onClick = { onDismiss(); MusicControls.openPlayer(context) }) {
                        Text(stringResource(R.string.music_open_app, track.appName))
                    }
                }
            }
        }
    }
}

/**
 * The sources to offer. In split screen, only those that switch without BYD's screen: it would take
 * the place of the app beside this one, the driver's navigation say.
 */
@Composable
private fun offeredSources(): List<MusicSource> {
    val sources by MusicControls.sources.collectAsState()
    return if (inSplitScreen()) sources.filter { !it.needsScreen } else sources
}

@Composable
private fun inSplitScreen(): Boolean {
    LocalConfiguration.current // Read again when the window goes in or out of split screen.
    return LocalContext.current.findActivity()?.isInMultiWindowMode == true
}

@Composable
private fun MusicSource.label(): String = when (byd) {
    BydSource.RADIO -> stringResource(R.string.music_source_radio)
    BydSource.BLUETOOTH -> "Bluetooth"
    null -> appName
}

private val MusicSource.icon: ImageVector
    get() = when (byd) {
        BydSource.RADIO -> Icons.Filled.Radio
        BydSource.BLUETOOTH -> Icons.Filled.Bluetooth
        null -> Icons.Filled.MusicNote
    }

/** The larger view's source: what plays now, and a tap for the others. Not there with nothing to choose. */
@Composable
private fun SourceButton(onAppOpened: () -> Unit) {
    val sources = offeredSources()
    if (sources.none { !it.current }) return
    val current = sources.firstOrNull { it.current }
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(R.string.music_source)
    Box {
        TextButton(onClick = { expanded = true }) {
            Icon(current?.icon ?: Icons.Filled.MusicNote, contentDescription = label, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(current?.label() ?: label, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        SourceMenu(expanded, sources, onDismiss = { expanded = false }, onAppOpened = onAppOpened)
    }
}

@Composable
private fun SourceMenu(
    expanded: Boolean,
    sources: List<MusicSource>,
    onDismiss: () -> Unit,
    onAppOpened: () -> Unit = {},
) {
    val context = LocalContext.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 0.dp
    ) {
        sources.forEach { source ->
            val color = if (source.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            DropdownMenuItem(
                text = {
                    Text(
                        text = source.label(),
                        fontWeight = if (source.current) FontWeight.Bold else FontWeight.Normal,
                        color = color
                    )
                },
                leadingIcon = { Icon(source.icon, contentDescription = null, tint = color) },
                trailingIcon = if (source.current) {
                    { Icon(Icons.Filled.Check, contentDescription = null, tint = color) }
                } else null,
                onClick = {
                    onDismiss()
                    if (MusicControls.select(context, source)) onAppOpened()
                },
                modifier = Modifier.height(56.dp).semantics { selected = source.current }
            )
        }
    }
}

@Composable
private fun TrackWithCover(track: MusicState.Track) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth >= 480.dp) {
            val coverSize = (maxWidth * 0.36f).coerceAtMost(260.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(track.cover, size = coverSize, corner = 12.dp)
                Spacer(Modifier.width(24.dp))
                TrackDetails(track, Modifier.weight(1f))
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(track.cover, size = 200.dp, corner = 12.dp)
                Spacer(Modifier.height(16.dp))
                TrackDetails(track, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TrackWithLyrics(track: MusicState.Track, query: LyricsQuery?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier) {
        if (maxWidth >= LYRICS_BESIDE_FROM) {
            val sideWidth = (maxWidth * 0.36f).coerceAtMost(320.dp)
            // The cover takes the height the title, the position and the buttons leave.
            val coverSize = minOf(sideWidth, maxHeight - 236.dp)
            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.width(sideWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (coverSize >= 72.dp) {
                        Cover(track.cover, size = coverSize, corner = 12.dp)
                        Spacer(Modifier.height(12.dp))
                    }
                    TrackDetails(track, Modifier.fillMaxWidth(), buttonSize = 72.dp, iconSize = 48.dp)
                }
                Spacer(Modifier.width(24.dp))
                LyricsPane(track, query, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TrackLabel(track, coverSize = 56.dp, onOpen = null, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    TransportButtons(track, buttonSize = 56.dp, iconSize = 40.dp, gap = 0.dp)
                }
                LyricsPane(track, query, Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp))
                if (track.durationMs > 0) TrackPosition(track)
            }
        }
    }
}

@Composable
private fun TrackDetails(
    track: MusicState.Track,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 88.dp,
    iconSize: Dp = 64.dp,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = track.title ?: track.appName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        track.artist?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(12.dp))
        // A radio station has no length, so no position either.
        if (track.durationMs > 0) TrackPosition(track)
        TransportButtons(track, buttonSize = buttonSize, iconSize = iconSize, gap = 8.dp)
    }
}

@Composable
private fun TrackPosition(track: MusicState.Track) {
    var positionMs by remember { mutableLongStateOf(track.positionMs()) }
    // Where the finger is, or was let go: kept until the player reports the new position.
    var draggedMs by remember { mutableStateOf<Long?>(null) }
    var letGo by remember { mutableStateOf(false) }
    LaunchedEffect(track.reportedAtMs, track.reportedPositionMs, track.playing, track.durationMs) {
        if (letGo) { draggedMs = null; letGo = false }
        while (true) {
            positionMs = track.positionMs()
            if (!track.playing) break
            delay(500)
        }
    }
    LaunchedEffect(letGo) {
        // A player that never answers the seek: back to where it really is.
        if (letGo) { delay(2_000); draggedMs = null; letGo = false }
    }
    val shown = draggedMs ?: positionMs
    val label = stringResource(R.string.music_position)
    // Time runs left to right in every language, as on any player.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column {
            Slider(
                value = shown.toFloat().coerceIn(0f, track.durationMs.toFloat()),
                onValueChange = { letGo = false; draggedMs = it.toLong() },
                onValueChangeFinished = { draggedMs?.let { MusicControls.seekTo(it); letGo = true } },
                valueRange = 0f..track.durationMs.toFloat(),
                enabled = track.canSeek,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTrackTime(shown), style = MaterialTheme.typography.bodyMedium)
                Text(formatTrackTime(track.durationMs), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
