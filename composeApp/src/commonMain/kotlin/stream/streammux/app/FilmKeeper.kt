package stream.streammux.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import co.touchlab.kermit.Logger
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.PlayerScreenRuntime
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.player.isNetworkOffline
import com.nuvio.app.features.player.activePlaybackIdentity
import com.nuvio.app.features.player.playReplacementSource
import com.nuvio.app.features.player.rememberCurrentTrackPreferenceForEngineSwitch
import com.nuvio.app.features.player.switchToEpisodeStream
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_cannot_play
import nuvio.composeapp.generated.resources.smx_plan_missing_hint
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * Keeps a film of StreamMux playing. Each link is one source from its first to its last second;
 * this app sees what the phone holds and how fast it fills, so it is the one that decides when the
 * film needs another. It asks for the new link while the film goes on, and the player passes to
 * it at the same second once it is ready. It only ever goes down in quality; the next film
 * starts from the best again. An error is tried again, elsewhere if need be, before it is shown.
 * It also tells StreamMux what the player does ([Talk]).
 */
internal class FilmKeeper(private val player: PlayerScreenRuntime) {
    private val session = PlayLinks.newSession()
    private val watch = SourceWatch()
    private val tries = Retries()
    private val meters = mutableMapOf<String, Speedometer>()
    private var talk = Talk()
    private var change: Job? = null
    private var changing: Why? = null
    private var recovery: Job? = null
    private var changes = 0
    private var quietUntil = 0L
    private var playsSince = 0L
    private var title: String? = null
    private var heard: Pair<String, Facts>? = null
    private var passedTo by mutableStateOf<String?>(null)

    /** The film goes on in another link, so its opening picture is not shown again. */
    val goesOn: Boolean get() = passedTo != null && passedTo == player.activeSourceUrl

    private val scope: CoroutineScope get() = player.scope

    private val wanted: Boolean
        get() = player.playbackSnapshot.let { it.isPlaying || (it.isLoading && player.shouldPlay) }

    @Composable
    fun Keep() {
        if (!StreamMuxConfig.ENABLED) return
        SpeedTest.Quiet()
        LaunchedEffect(this) {
            while (isActive) {
                val doing = player.activeSourceUrl.takeIf(PlayLinks::isPlay)?.let { it to if (wanted) Says.PLAYING else Says.PAUSED }
                talk.next(doing, clockMs()).forEach { word -> launch { say(word) } }
                delay(SAY_MS)
            }
        }
        LaunchedEffect(this) {
            while (isActive) {
                delay(LOOK_MS)
                look()
            }
        }
        DisposableEffect(this) {
            FilmLoads.arrived = ::arrived
            onDispose {
                FilmLoads.arrived = null
                val last = talk.next(null, 0L)
                talk = Talk()
                afterwards.launch { last.forEach { say(it) } }
            }
        }
        val panel = player.episodeStreamsPanelState
        LaunchedEffect(panel.showStreams, panel.selectedEpisode?.id) {
            if (panel.showStreams) openEpisode()
        }
    }

    private suspend fun say(word: Word) {
        val url = if (word.says == null) PlayLinks.close(word.link, session) else PlayLinks.ping(word.link, session, word.says)
        val answer = post(url ?: return, emptyMap(), SHORT_MS)
        if (word.says != null) Facts.of(answer.body)?.let { heard = word.link to it }
    }

    private fun speed(): Speedometer? = network()?.let { net ->
        meters.getOrPut(net.name) { Speedometer(Speed.known(net) ?: 0.0) { Speed.save(net, it) } }
    }

    private fun arrived(link: String, bytes: Long, tookMs: Long) {
        // Only while the film waits at StreamMux is the network what holds it back.
        val ready = heard?.takeIf { it.first == link }?.second?.let { it.aheadMs >= SourceWatch.READY_MS } == true
        if (ready) speed()?.loaded(bytes, tookMs)
    }

    private suspend fun look() {
        val link = player.activeSourceUrl
        if (title != player.activeVideoId) {
            title = player.activeVideoId
            changes = 0
            tries.forget()
        }
        if (!player.initialLoadCompleted || recovery?.isActive == true || !PlayLinks.isPlay(link)) {
            watch.forget()
            playsSince = 0L
            return
        }
        val at = clockMs()
        val now = player.playbackSnapshot
        val held = (now.bufferedPositionMs - now.positionMs).coerceAtLeast(0L)
        // An engine that does not say whether it loads is judged only while it holds little.
        val loading = now.isFetching ?: (held < HOLDS_LITTLE_MS)
        val worried = watch.look(SourceWatch.Look(at, link, wanted, now.positionMs, held, loading, now.isLoading, now.durationMs))
        if (!now.isPlaying) playsSince = 0L else if (playsSince == 0L) playsSince = at
        if (playsSince != 0L && at - playsSince >= HEALTHY_MS) tries.forget()

        if (change?.isActive == true) {
            // It came back by itself: the film stays where it is.
            if (changing == Why.SLOW && !worried && held >= ENOUGH_MS) {
                note("the film recovered; it stays on its link")
                change?.cancel()
            }
            return
        }
        if (changes >= MOST_CHANGES || !wanted) return
        if (heard?.first == link && heard?.second?.lost?.isNotEmpty() == true) {
            if (at >= quietUntil) change(link, Need(Why.SOURCE, gone = true))
            return
        }
        if (!worried || at < quietUntil) return
        quietUntil = at + ASK_EVERY_MS
        val answer = post(PlayLinks.ping(link, session, Says.PLAYING) ?: return, emptyMap(), SHORT_MS)
        if (answer.status == 404 || answer.status == 410) {
            // An engine that waits for the film by itself does not say that its link is gone.
            note("the link is no longer known")
            recovery = scope.launch { recover(link, Retries.Step.Anew(0L)) { false } }
            return
        }
        val facts = Facts.of(answer.body) ?: return
        val need = watch.need(facts)
        note("holds ${held / 1000} s, fills at ${watch.fill}; source ${facts.mbps} Mbps, ${facts.aheadMs / 1000} s ahead, speed ${facts.speed}: ${need?.why ?: "wait"}")
        if (need != null && player.activeSourceUrl == link) change(link, need)
    }

    private fun change(link: String, need: Need) {
        changing = need.why
        if (need.why == Why.SLOW) speed()?.stoppedAt(need.maxMbps / SourceWatch.MARGIN)
        change = scope.launch {
            when (another(link, need)) {
                Got.IT -> Unit
                // Every known source was tried: what the title has now may be more.
                Got.NOTHING -> if (!need.gone) quietUntil = clockMs() + NOTHING_ELSE_MS else if (!anew(link)) quietUntil = clockMs() + TRY_LATER_MS
                Got.FAILED -> quietUntil = clockMs() + TRY_LATER_MS
            }
        }
    }

    private enum class Got { IT, NOTHING, FAILED }

    /** Has StreamMux prepare another link, and passes the film to it. */
    private suspend fun another(link: String, need: Need): Got {
        val second = positionMs() / 1000L
        note("asks for another source (${need.why.word}, up to ${need.maxMbps} Mbps) from $second s")
        val answer = post(PlayLinks.another(link, session, need, second) ?: return Got.FAILED, emptyMap(), StreamMux.START_WAIT_MS)
        if (answer.status == 410) return Got.NOTHING.also { note("no other source fits") }
        val next = if (answer.status != 200) null else runCatching {
            Json.parseToJsonElement(answer.body).jsonObject["url"]?.jsonPrimitive?.content
        }.getOrNull()
        if (next == null) return Got.FAILED.also { note("no other source started: ${answer.status}") }
        // A new link plays as soon as it opens: a paused film passes when it goes on.
        while (player.activeSourceUrl == link && !player.shouldPlay) delay(SAY_MS)
        if (player.activeSourceUrl != link) {
            PlayLinks.close(next, session)?.let { post(it, emptyMap(), SHORT_MS) }
            return Got.IT
        }
        note("passes to the new link")
        passed(next)
        player.passTo(next)
        return Got.IT
    }

    /** Searches the title again and opens what it answers. */
    private suspend fun anew(link: String): Boolean {
        note("searches the title again")
        val video = player.activeVideoId ?: return false
        PlayerStreamsRepository.loadSources(
            type = player.contentType ?: player.parentMetaType,
            videoId = video,
            season = player.activeSeasonNumber,
            episode = player.activeEpisodeNumber,
            forceRefresh = true,
            parentMetaId = player.parentMetaId,
        )
        val found = withTimeoutOrNull(StreamMux.START_WAIT_MS) { PlayerStreamsRepository.sourceState.first(::answered) }
        val stream = found?.playable() ?: return false
        val url = stream.playableDirectUrl ?: return false
        while (player.activeSourceUrl == link && !player.shouldPlay) delay(SAY_MS)
        if (player.activeSourceUrl != link) return true
        if (url == link) {
            player.playerController?.retry() ?: return false
            return true
        }
        val controls = player.controlsVisible
        passed(url)
        player.playReplacementSource(stream, url, video)
        player.controlsVisible = controls
        return true
    }

    private fun answered(state: StreamsUiState) = !state.isAnyLoading && (state.groups.isNotEmpty() || state.emptyStateReason != null)

    private fun StreamsUiState.playable(): StreamItem? = groups.flatMap { it.streams }.firstOrNull { it.playableDirectUrl != null }

    private fun passed(next: String) {
        passedTo = next.takeIf { player.initialLoadCompleted }
        changes++
        quietUntil = clockMs() + SETTLE_MS
        watch.forget()
        heard = null
    }

    private fun positionMs(): Long =
        if (player.initialLoadCompleted) player.playbackSnapshot.positionMs.coerceAtLeast(0L) else player.activeInitialPositionMs.coerceAtLeast(0L)

    /**
     * Takes an error over when the film is ours: it is shown only once nothing else helped.
     * [otherEngine] plays the same link in another engine, when the viewer's settings allow it.
     */
    fun caught(message: String, otherEngine: () -> Boolean): Boolean {
        val link = player.activeSourceUrl
        if (!PlayLinks.isPlay(link)) return false
        val trouble = FilmErrors.take(link, message)
        val kind = if (trouble.status == null && isNetworkOffline()) Retries.Kind.NETWORK else trouble.kind
        note("error $kind status=${trouble.status}")
        recovery?.cancel()
        player.errorMessage = null
        if (trouble.status == 403) {
            change?.cancel()
            show(Res.string.smx_plan_missing_hint)
            return true
        }
        // Another source is already on its way: with an answering StreamMux, it is the cure.
        val coming = change?.takeIf { it.isActive && kind != Retries.Kind.NETWORK }
        if (coming == null) change?.cancel()
        val step = tries.next(kind, clockMs())
        recovery = scope.launch {
            coming?.join()
            recover(link, step) { kind == Retries.Kind.FORMAT && otherEngine() }
        }
        return true
    }

    /** "Try again" on the error: from the search on. */
    fun retry() {
        val link = player.activeSourceUrl
        tries.forget()
        changes = 0
        player.errorMessage = null
        recovery?.cancel()
        recovery = scope.launch { recover(link, Retries.Step.Anew(0L)) { false } }
    }

    val canRetry: Boolean get() = PlayLinks.isPlay(player.activeSourceUrl)

    private suspend fun recover(link: String, first: Retries.Step, lastResort: () -> Boolean) {
        var step = first
        while (player.activeSourceUrl == link) {
            note("tries: $step")
            val done = when (step) {
                is Retries.Step.Again -> { delay(step.afterMs); player.playerController?.retry() != null }
                is Retries.Step.Other -> another(link, Need(step.why)) == Got.IT
                is Retries.Step.Anew -> { delay(step.afterMs); anew(link) }
                Retries.Step.GiveUp -> { if (!lastResort()) show(Res.string.smx_cannot_play); true }
            }
            if (done) return
            step = tries.next(Retries.Kind.GONE, clockMs())
        }
    }

    private fun show(what: StringResource) {
        scope.launch {
            player.errorMessage = getString(what)
            player.controlsVisible = !player.playerControlsLocked
        }
    }

    /** An episode was picked: its stream opens by itself, and is searched again when nothing comes. */
    private suspend fun openEpisode() {
        var attempt = 0
        while (true) {
            val found = PlayerStreamsRepository.episodeStreamsState.first(::answered)
            val episode = player.episodeStreamsPanelState.selectedEpisode ?: return
            found.playable()?.let { return player.switchToEpisodeStream(it, episode) }
            delay(SearchAgain.waitMs(attempt++, SearchAgain.failed(found)) ?: return)
            PlayerStreamsRepository.loadEpisodeStreams(
                type = player.contentType ?: player.parentMetaType,
                videoId = episode.id,
                season = episode.season,
                episode = episode.episode,
                forceRefresh = true,
                parentMetaId = player.parentMetaId,
            )
        }
    }

    private companion object {
        const val SAY_MS = 500L
        const val LOOK_MS = 1_000L
        /** A word that does not get through soon is not worth waiting for: the next one is. */
        const val SHORT_MS = 6_000L
        const val ASK_EVERY_MS = 5_000L
        const val HEALTHY_MS = 20_000L
        const val HOLDS_LITTLE_MS = 15_000L
        /** Film enough that the trouble is over. */
        const val ENOUGH_MS = 30_000L
        /** A new link shows what it can before it is judged. */
        const val SETTLE_MS = 45_000L
        const val TRY_LATER_MS = 20_000L
        const val NOTHING_ELSE_MS = 300_000L
        const val MOST_CHANGES = 8

        /** The last words of a player that closed. */
        val afterwards = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun note(what: String) = Logger.withTag("FilmKeeper").i { what }
    }
}

/** The pieces of film the player's engine downloaded: link, bytes, milliseconds. */
internal object FilmLoads {
    var arrived: ((String, Long, Long) -> Unit)? = null
}

/** Goes on in [next], another link of the same film, at the same second. */
private fun PlayerScreenRuntime.passTo(next: String) {
    // The sound and the subtitles that were chosen go along.
    if (initialLoadCompleted) rememberCurrentTrackPreferenceForEngineSwitch(playerController?.playbackEngine ?: AndroidPlaybackEngine.ExoPlayer)
    if (initialLoadCompleted) {
        activeInitialPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
        activeInitialProgressFraction = null
    }
    activeStream = activeStream?.copy(url = next)
    activeSourceUrl = next
    pendingEngineSwitchTrackPreference = pendingEngineSwitchTrackPreference?.copy(sourceIdentity = activePlaybackIdentity)
}
