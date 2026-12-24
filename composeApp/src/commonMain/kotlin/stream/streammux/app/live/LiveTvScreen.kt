package stream.streammux.app.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.HidePlayerSystemBars
import com.nuvio.app.features.player.LockPlayerToLandscape
import com.nuvio.app.features.player.PlatformPlayerSurface
import kotlin.math.abs
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_plan_missing
import nuvio.composeapp.generated.resources.smx_plan_missing_hint
import nuvio.composeapp.generated.resources.smx_tv_close
import nuvio.composeapp.generated.resources.smx_tv_down
import nuvio.composeapp.generated.resources.smx_tv_favorite
import nuvio.composeapp.generated.resources.smx_tv_favorites
import nuvio.composeapp.generated.resources.smx_tv_fullscreen
import nuvio.composeapp.generated.resources.smx_tv_next
import nuvio.composeapp.generated.resources.smx_tv_no_guide
import nuvio.composeapp.generated.resources.smx_tv_nothing
import nuvio.composeapp.generated.resources.smx_tv_recent
import nuvio.composeapp.generated.resources.smx_tv_search
import nuvio.composeapp.generated.resources.smx_tv_search_hint
import nuvio.composeapp.generated.resources.smx_tv_title
import org.jetbrains.compose.resources.stringResource
import stream.streammux.app.SpeedTest

private const val RETRIES = 3
private const val CONTROLS_MS = 3_500L

/** The channels under the one playing. Turning the phone, or the button on the picture, fills the screen. */
@Composable
internal fun LiveTvScreen(modifier: Modifier = Modifier) {
    val lineup by LiveTv.lineup.collectAsStateWithLifecycle()
    val timetable by LiveTv.timetable.collectAsStateWithLifecycle()
    val favorites by LiveTv.favorites.collectAsStateWithLifecycle()
    val recent by LiveTv.recent.collectAsStateWithLifecycle()
    val active = LocalScreenActive.current
    val now by produceState(nowSeconds()) { while (true) { delay(15_000); value = nowSeconds() } }
    var playing by remember { mutableStateOf<LiveChannel?>(null) }
    var among by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var asked by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    // A folder's place, or one of the tabs before the folders.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(active) { while (active) { LiveTv.refresh(); delay(5 * 60_000L) } }
    // Another tab, or the app in the background: the channel's place goes back to the lists.
    LaunchedEffect(active) { if (!active) { playing = null; asked = false } }
    LaunchedEffect(playing?.id) { playing?.let { LiveTv.loadGuide(it.id); delay(15_000); LiveTv.watched(it.id) } }

    fun watch(channel: LiveChannel, list: List<LiveChannel>) { if (lineup?.link(channel) != null) { playing = channel; among = list } }

    BoxWithConstraints(modifier.background(MaterialTheme.nuvio.colors.background)) {
        val lying = maxWidth > maxHeight && maxHeight < 500.dp
        val full = playing != null && (asked || lying)
        LaunchedEffect(full) { LiveTv.fullscreen.value = full }
        DisposableEffect(Unit) { onDispose { LiveTv.fullscreen.value = false } }
        PlatformBackHandler(enabled = active && playing != null) { if (asked) asked = false else playing = null }
        if (full) { HidePlayerSystemBars(); if (asked) LockPlayerToLandscape() }

        Column(Modifier.fillMaxSize()) {
            playing?.let { channel ->
                Picture(
                    channel, lineup?.link(channel).orEmpty(), timetable[channel.id] ?: channel.shows, now, full, channel.id in favorites,
                    onFull = { asked = !asked }, onClose = { asked = false; playing = null },
                    onZap = { step ->
                        val at = among.indexOfFirst { it.id == channel.id }
                        if (among.isNotEmpty()) playing = among[(at + step).mod(among.size)]
                    },
                    // Keeping the same place in the tree keeps the picture going when it grows.
                    modifier = if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().aspectRatio(16f / 9f)
                )
            }
            if (!full) Channels(
                lineup, favorites, recent, search, { search = it }, chosen, { chosen = it }, playing, now,
                Modifier.weight(1f).then(if (playing == null) Modifier.statusBarsPadding() else Modifier), ::watch
            )
        }
    }
}

@Composable
private fun Picture(
    channel: LiveChannel, link: String, shows: List<LiveShow>, now: Long, full: Boolean, favorite: Boolean,
    onFull: () -> Unit, onClose: () -> Unit, onZap: (Int) -> Unit, modifier: Modifier
) {
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    var opening by remember(channel.id) { mutableStateOf(true) }
    var failures by remember(channel.id) { mutableIntStateOf(0) }
    var attempt by remember(channel.id) { mutableIntStateOf(0) }
    var played by remember(channel.id) { mutableStateOf(false) }
    // The server already tried every list before it said no; only a channel that was playing is worth insisting on.
    val retries = if (played) RETRIES else 0
    val down = failures > retries
    LaunchedEffect(channel.id, touched, full) { controls = true; delay(CONTROLS_MS); controls = false }
    LaunchedEffect(channel.id, failures) { if (failures in 1..retries) { delay(1_000L * failures); attempt++ } }

    Box(modifier.background(Color.Black).pointerInput(Unit) { detectTapGestures(onDoubleTap = { onFull() }) { if (controls) controls = false else touched++ } }
        .pointerInput(full, channel.id) {
            // Up and down over the full picture change channel, like the remote's arrows.
            if (!full) return@pointerInput
            var moved = 0f
            detectVerticalDragGestures(onDragStart = { moved = 0f }, onDragEnd = { if (abs(moved) > 90.dp.toPx()) onZap(if (moved < 0) 1 else -1) }) { _, by -> moved += by }
        }) {
        SpeedTest.Quiet()
        if (!down) key(channel.id, attempt) {
            PlatformPlayerSurface(
                sourceUrl = link, streamType = "hls", modifier = Modifier.fillMaxSize(), playbackEngine = AndroidPlaybackEngine.ExoPlayer,
                onControllerReady = {},
                onSnapshot = { state ->
                    opening = state.isLoading
                    if (state.isPlaying && !state.isLoading) { played = true; failures = 0 }
                    if (state.isEnded) failures++
                },
                onError = { if (it != null) { opening = true; failures++ } }
            )
        }
        if (opening && !down) NuvioLoadingIndicator(Modifier.align(Alignment.Center))
        if (down) Text(stringResource(Res.string.smx_tv_down), Modifier.align(Alignment.Center).padding(24.dp), color = Color.White, textAlign = TextAlign.Center)
        AnimatedVisibility(controls || opening || down, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            val current = shows.firstOrNull { it.airs(now) }
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .85f))))
                    .padding(start = if (full) 32.dp else 14.dp, end = if (full) 24.dp else 6.dp, top = 28.dp, bottom = if (full) 18.dp else 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, color = Color.White.copy(alpha = .75f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        Text(current?.title ?: channel.name, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton({ LiveTv.toggleFavorite(channel.id) }) {
                        Icon(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline, stringResource(Res.string.smx_tv_favorite), tint = Color.White)
                    }
                    IconButton(onFull) { Icon(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, stringResource(Res.string.smx_tv_fullscreen), tint = Color.White) }
                }
                if (current != null) Progress(current.progress(now), Modifier.fillMaxWidth().padding(end = 8.dp))
            }
        }
        if (controls) IconButton(onClose, Modifier.align(Alignment.TopStart).padding(4.dp)) { Icon(Icons.Rounded.Close, stringResource(Res.string.smx_tv_close), tint = Color.White) }
    }
}

@Composable
private fun Channels(
    lineup: LiveLineup?, favorites: List<Int>, recent: List<Int>, search: String, onSearch: (String) -> Unit, chosen: String?, onChoose: (String) -> Unit,
    playing: LiveChannel?, now: Long, modifier: Modifier, onWatch: (LiveChannel, List<LiveChannel>) -> Unit
) {
    val tokens = MaterialTheme.nuvio
    if (lineup == null) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { NuvioLoadingIndicator() }
        return
    }
    val sections = remember(lineup, favorites, recent) { lineup.sections(favorites, recent) }
    val section = sections.firstOrNull { it.toString() == chosen } ?: sections.firstOrNull { it is LiveSection.Folder } ?: LiveSection.Search
    val channels = remember(lineup, section, favorites, recent, search) { lineup.channelsOf(section, favorites, recent, search, now) }
    val list = rememberSaveable(section.toString(), saver = LazyListState.Saver) { LazyListState() }
    val edge = tokens.spacing.screenHorizontal

    Column(modifier) {
        if (playing == null) Text(stringResource(Res.string.smx_tv_title), Modifier.padding(start = edge, end = edge, top = 16.dp),
            color = tokens.colors.textPrimary, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (!lineup.playable) Column(Modifier.padding(horizontal = edge, vertical = 10.dp)) {
            Text(stringResource(Res.string.smx_plan_missing), color = tokens.colors.textPrimary, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(Res.string.smx_plan_missing_hint), color = tokens.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sections, key = { it.toString() }) { item ->
                val selected = item == section
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (selected) tokens.colors.accent else tokens.colors.surfaceCard)
                        .clickable { onChoose(item.toString()) }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val tone = if (selected) tokens.colors.onAccent else tokens.colors.textSecondary
                    if (item == LiveSection.Search) Icon(Icons.Rounded.Search, stringResource(Res.string.smx_tv_search), Modifier.size(18.dp), tint = tone)
                    else Text(
                        when (item) {
                            LiveSection.Favorites -> stringResource(Res.string.smx_tv_favorites)
                            LiveSection.Recent -> stringResource(Res.string.smx_tv_recent)
                            is LiveSection.Folder -> lineup.folders.getOrNull(item.index).orEmpty()
                            LiveSection.Search -> ""
                        }, color = tone, style = MaterialTheme.typography.labelLarge, maxLines = 1
                    )
                }
            }
        }
        if (section == LiveSection.Search) NuvioInputField(search, onSearch, stringResource(Res.string.smx_tv_search_hint), Modifier.padding(horizontal = edge))
        if (channels.isEmpty() && search.isNotBlank()) Text(stringResource(Res.string.smx_tv_nothing), Modifier.padding(edge), color = tokens.colors.textSecondary)
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = edge - 8.dp, end = edge - 8.dp, top = 4.dp, bottom = nuvioSafeBottomPadding(16.dp))) {
            items(channels, key = { it.id }, contentType = { 0 }) { channel ->
                ChannelRow(channel, now, channel.id == playing?.id, channel.id in favorites, { LiveTv.toggleFavorite(channel.id) }) { onWatch(channel, channels) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(channel: LiveChannel, now: Long, playing: Boolean, favorite: Boolean, onHold: () -> Unit, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val haptics = LocalHapticFeedback.current
    val current = channel.shows.firstOrNull { it.airs(now) }
    val next = channel.shows.firstOrNull { it.start >= (current?.stop ?: now) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (playing) tokens.colors.surfaceCard else Color.Transparent)
            .combinedClickable(onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onHold() }, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Logo(channel)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(channel.name, Modifier.weight(1f, fill = false), color = if (playing) tokens.colors.accent else tokens.colors.textPrimary, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (channel.quality.isNotEmpty()) Text(channel.quality, color = tokens.colors.textMuted, style = MaterialTheme.typography.labelSmall)
                if (favorite) Icon(Icons.Rounded.Star, null, Modifier.size(14.dp), tint = tokens.colors.accent)
            }
            Text(current?.title ?: stringResource(Res.string.smx_tv_no_guide), color = if (current != null) tokens.colors.textSecondary else tokens.colors.textMuted,
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current != null) Progress(current.progress(now), Modifier.fillMaxWidth())
            if (next != null) Text(stringResource(Res.string.smx_tv_next, timeOfDay(next.start), next.title), color = tokens.colors.textMuted,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Logo(channel: LiveChannel) {
    val tokens = MaterialTheme.nuvio
    var failed by remember(channel.logo) { mutableStateOf(channel.logo.isEmpty()) }
    Box(Modifier.width(76.dp).height(50.dp).clip(RoundedCornerShape(8.dp)).background(tokens.colors.surfaceCard), contentAlignment = Alignment.Center) {
        if (failed) Text(channel.name.split(' ').take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString(""), color = tokens.colors.textSecondary, style = MaterialTheme.typography.labelLarge)
        else AsyncImage(channel.logo, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit, onError = { failed = true })
    }
}

@Composable
private fun Progress(fraction: Float, modifier: Modifier) {
    val tokens = MaterialTheme.nuvio
    Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(tokens.colors.textPrimary.copy(alpha = .16f))) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(tokens.colors.accent))
    }
}
