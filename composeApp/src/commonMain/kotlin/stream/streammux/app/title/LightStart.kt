package stream.streammux.app.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import co.touchlab.kermit.Logger
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerSettingsRepository
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import stream.streammux.app.StreamMux
import stream.streammux.app.StreamMuxConfig
import stream.streammux.app.network

/**
 * Play, wherever it was pressed. While the search and the player get the film ready, the title's
 * light version plays from the second they start at, across both screens, and the film takes over at
 * the same scene. When the film is ready first it just starts.
 */
internal object LightStart {
    /** One press of Play. */
    private class Play(val videoId: String, val save: (Long) -> Unit) {
        /** Where the light version was when it left the screen. */
        var from: Long? = null
        /** No light version comes anymore. */
        var alone = false
        /** The player opened. */
        var opened = false
    }

    /** What the film's player last said. */
    private class Film(val at: Long, val upTo: Long, val playing: Boolean, val seek: (Long) -> Unit)

    private val log = Logger.withTag("LightStart")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var play: Play? = null
    private var look: Job? = null
    private var bring: Job? = null
    private var preview: TitlePreview? = null
    private var film: Film? = null
    private var scene = 0L
    private var away = false

    var video by mutableStateOf<LightVideo?>(null)
        private set
    /** It has the whole screen. */
    var covers by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    /** The film gets ready and stands still. */
    var held by mutableStateOf(false)
        private set

    /** Whether a Play here can start with a light version. */
    fun possible(): Boolean = StreamMuxConfig.ENABLED && StreamMux.showsPreview && network()?.metered == false &&
        !PlayerSettingsRepository.uiState.value.externalPlayerEnabled && PartyRepository.state.value.party == null

    /**
     * The screen that looks for the film of [videoId], which starts at [stoppedAtMs], is here.
     * [save] keeps where the person stopped.
     */
    @Composable
    fun Expect(metaId: String, videoId: String?, stoppedAtMs: Long, wanted: Boolean, save: (Long) -> Unit) {
        DisposableEffect(videoId) {
            if (wanted && videoId != null && possible()) pressed(metaId, videoId, stoppedAtMs, save)
            onDispose { if (videoId != null) scope.launch { delay(OpenTitle.SETTLE_MS); if (play?.videoId == videoId && play?.opened == false) end() } }
        }
    }

    private fun pressed(metaId: String, videoId: String, stoppedAtMs: Long, save: (Long) -> Unit) {
        if (play?.videoId == videoId) return
        // What already plays behind this title's page goes on: it can be read only once.
        if (play != null || preview?.videoId != videoId) end()
        val mine = Play(videoId, save)
        play = mine
        away = false
        OpenTitle.enter(metaId, videoId, stoppedAtMs)
        look = scope.launch { watchFor(mine) }
    }

    val taken: Boolean get() = play != null
    fun takes(videoId: String): Boolean = play?.videoId == videoId

    /** The light version comes: it takes the screen, whichever has it now. */
    private suspend fun watchFor(mine: Play) {
        val found = merge(
            OpenTitle.preview.filterNotNull().map { it.videoId to it },
            OpenTitle.none.filterNotNull().map { it to null },
        ).first { it.first == mine.videoId }.second
        if (found == null) { mine.alone = true; return }
        log.i { "the light version starts at ${found.atMs} ms" }
        val shown = open(found)
        shown.playing(!away)
        val seen = withTimeoutOrNull(START_MS) { while (!shown.pictureOut && !shown.over) delay(LOOK_MS); shown.pictureOut && !shown.over }
        if (play !== mine || video !== shown) return
        if (seen != true) { log.i { "the light version did not start" }; return leaveLight() }
        now()
        paused = false
        covers = true
        shown.volume(1f)
        var last = scene
        var still = 0L
        while (video === shown) {
            still = if (paused || now() > last) 0L else still + LOOK_MS
            last = scene
            if (shown.over || still > STILL_MS) {
                log.i { if (shown.over) "the light version ended before the film was ready" else "the light version stood still" }
                return leaveLight()
            }
            delay(LOOK_MS)
        }
    }

    /** The one video of [wanted], which starts when somebody shows it. */
    fun open(wanted: TitlePreview): LightVideo {
        video?.takeIf { it.url == wanted.url }?.let { return it }
        video?.release()
        preview = wanted
        scene = wanted.atMs
        return LightVideo(wanted.url).also { video = it }
    }

    private fun now(): Long {
        val shown = video
        val from = preview
        if (shown != null && from != null) scene = max(scene, from.atMs + shown.positionMs)
        return scene
    }

    /** The light version leaves the screen; the film goes on by itself. */
    private fun leaveLight() {
        if (covers) play?.from = now()
        play?.alone = true
        drop()
    }

    private fun drop() {
        covers = false
        paused = false
        preview = null
        video?.release()
        video = null
    }

    /** The player opens the film of [videoId]: where it starts, or null for where it would anyway. */
    fun filmStart(videoId: String?): Long? {
        val mine = play?.takeIf { it.videoId == videoId } ?: return null
        val light = preview
        val start = if (covers && light != null) now().let { max(it, min(it + Meeting.LEAD_MS, light.atMs + LENGTH_MS - END_MS)) } else mine.from
        if (mine.opened) return start
        mine.opened = true
        film = null
        held = true
        bring = scope.launch { bring(mine) }
        return start
    }

    /**
     * What the film's player says while it is held; the same back, but where the person is: at the
     * scene of the light version.
     */
    fun heard(videoId: String?, snapshot: PlayerPlaybackSnapshot, seek: (Long) -> Unit): PlayerPlaybackSnapshot {
        val mine = play?.takeIf { it.videoId == videoId && it.opened } ?: return snapshot
        film = Film(snapshot.positionMs, snapshot.bufferedPositionMs, snapshot.isPlaying && !snapshot.isLoading, seek)
        val at = if (covers) now() else mine.from
        return if (held && at != null) snapshot.copy(positionMs = at) else snapshot
    }

    private suspend fun bring(mine: Play) {
        var seeks = 0
        while (play === mine) {
            val ready = film
            var near = false
            if (ready == null || away) {
                delay(LOOK_MS)
                continue
            }
            if (!covers) {
                // Whichever is ready first starts.
                if (mine.alone || ready.upTo - ready.at >= FIRST_MS) return showFilm(mine, ready)
            } else if (!paused) when (val next = Meeting.next(now(), ready.at, ready.upTo, seeks)) {
                Meeting.Next.Now -> return change(mine, ready)
                is Meeting.Next.Seek -> { seeks++; film = null; ready.seek(next.toMs) }
                Meeting.Next.Wait -> near = ready.at - scene in 0..LOOK_MS * 3
            }
            delay(if (near) FRAME_MS else LOOK_MS)
        }
    }

    private suspend fun change(mine: Play, ready: Film) {
        val light = video
        val off = ready.at - now()
        held = false
        scope.launch {
            for (part in FADE_STEPS - 1 downTo 0) {
                light?.takeIf { it === video }?.volume(part.toFloat() / FADE_STEPS)
                delay(FADE_MS / FADE_STEPS)
            }
        }
        val out = withTimeoutOrNull(PICTURE_WAIT_MS) { while (play === mine && film?.let { it.playing && it.at > ready.at } != true) delay(FRAME_MS); true }
        if (play !== mine) return
        log.i { if (out == true) "the film took over, $off ms from the scene" else "the film showed no picture in time" }
        over()
    }

    private fun showFilm(mine: Play, ready: Film) {
        val seen = mine.from
        log.i { if (seen == null) "the film was ready first" else "the film goes on alone from $seen ms" }
        if (seen != null && seen - ready.at > 1_000L) ready.seek(seen)
        over()
    }

    /** The film plays: nothing of its start is left. */
    private fun over() {
        val mine = play
        play = null
        held = false
        film = null
        drop()
        look?.cancel()
        if (mine != null) OpenTitle.close(mine.videoId)
    }

    /** Play was given up, or something else takes the screen. */
    fun end() {
        bring?.cancel()
        over()
    }

    /** The player of [videoId] is gone. */
    fun left(videoId: String?) { if (play?.videoId == videoId && play?.opened == true) end() }

    /** The film cannot play: its error shows over nothing else. */
    fun failed() {
        val mine = play ?: return
        if (held) { bring?.cancel(); mine.from = mine.from ?: scene.takeIf { covers }; over() }
    }

    fun pauseOrGoOn() {
        paused = !paused
        video?.playing(!paused)
    }

    /** The person leaves while the light version plays: where they were is kept. */
    fun giveUp() {
        val mine = play
        if (covers && mine != null) mine.save(now())
        if (mine?.opened != true) end()
    }

    /** The app left the screen: on its return the film goes on by itself. */
    fun onScreen(on: Boolean) {
        away = !on
        if (on || play == null) return
        if (covers) play?.save?.invoke(now())
        leaveLight()
    }

    /** The light version [url] behind the title's page. */
    @Composable
    fun behind(url: String): LightVideo? {
        val shown = remember(url) { OpenTitle.preview.value?.takeIf { it.url == url }?.let(::open) }
        return shown?.takeIf { it === video }
    }

    /** The page or the search that brought it is over. */
    fun gone() { if (play == null) drop() }

    /** It is about this long. */
    private const val LENGTH_MS = 60_000L
    private const val END_MS = 2_000L
    /** With this much of it here, the film starts as ever. */
    private const val FIRST_MS = 1_000L
    private const val START_MS = 8_000L
    /** Longer than any stumble of a connection worth waiting for. */
    private const val STILL_MS = 5_000L
    private const val PICTURE_WAIT_MS = 10_000L
    private const val FADE_MS = 200L
    private const val FADE_STEPS = 8
    private const val LOOK_MS = 50L
    private const val FRAME_MS = 16L
}
