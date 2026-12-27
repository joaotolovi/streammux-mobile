package stream.streammux.app.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import stream.streammux.app.StreamMux
import stream.streammux.app.StreamMuxConfig
import stream.streammux.app.keep
import stream.streammux.app.kept
import stream.streammux.app.network

/** What plays by itself behind a title's page. */
internal enum class Behind { TRAILER, FILM, NOTHING }

internal object BehindChoice {
    private const val KEY = "behind"

    val offered: List<Behind> = Behind.entries.filter { it != Behind.FILM || StreamMux.showsPreview }

    var chosen: Behind by mutableStateOf(offered.find { it.name == kept(KEY) } ?: Behind.TRAILER)
        private set

    fun choose(behind: Behind) {
        chosen = behind
        keep(KEY, behind.name)
    }

    /** Nothing plays by itself on a network that costs. */
    fun now(): Behind = if (network()?.metered != false) Behind.NOTHING else chosen
}

/** The light version of [videoId], in the main language of the profile, from its second at [atMs] on. */
internal data class TitlePreview(val metaId: String, val videoId: String, val url: String, val atMs: Long)

/**
 * The one connection a title has with StreamMux, from its page or from the press on Play until the
 * film plays. It asks once for the title's sources; the answer brings its light version as soon as
 * one source opened, then the stream of the film.
 */
internal object OpenTitle {
    private class Page(val metaId: String, val videoId: String, val stoppedAtMs: Long) {
        var line: Job? = null
        var answered = false
        var screens = 0
        var closed = false
    }

    /** The screens of one title follow each other within this. */
    const val SETTLE_MS = 600L
    /** Past the first black pictures. */
    private const val START_MS = 5_000L

    // Everything here runs on the main thread.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val shown = MutableStateFlow<TitlePreview?>(null)
    private val without = MutableStateFlow<String?>(null)
    private var page: Page? = null
    private val asked = LinkedHashMap<String, String>()

    val preview: StateFlow<TitlePreview?> = shown
    /** The title that has no light version in the profile's main language. */
    val none: StateFlow<String?> = without

    /** A screen of [metaId] is here, and its Play opens [videoId] from [stoppedAtMs]. */
    fun enter(metaId: String, videoId: String, stoppedAtMs: Long) {
        val open = page?.takeIf { it.videoId == videoId } ?: run {
            page?.let { close(it.videoId) }
            Page(metaId, videoId, stoppedAtMs).also { page = it; without.value = null }
        }
        open.screens++
    }

    /** The screen closed. The next one of the same title may be about to open. */
    fun leave(videoId: String) {
        val open = page?.takeIf { it.videoId == videoId } ?: return
        open.screens--
        scope.launch {
            delay(SETTLE_MS)
            if (page === open && open.screens <= 0 && !LightStart.takes(videoId)) close(videoId)
        }
    }

    /** The source of the light version is let go. The search Play waits for goes on. */
    fun close(videoId: String) {
        val open = page?.takeIf { it.videoId == videoId } ?: return
        open.closed = true
        if (open.answered) open.line?.cancel()
        page = null
        shown.value = null
        LightStart.gone()
    }

    /** StreamMux's answer to [streamUrl] over the title's connection; null when no screen asks or it could not be had this way. */
    suspend fun streams(streamUrl: String, videoId: String): String? {
        if (!StreamMux.serves(streamUrl)) return null
        val answer = CompletableDeferred<String?>()
        val line = scope.launch {
            val open = page?.takeIf { it.videoId == videoId && it.line == null }
            try {
                if (open == null) return@launch
                val light = BehindChoice.now() == Behind.FILM || (BehindChoice.now() != Behind.NOTHING || LightStart.takes(videoId)) && LightStart.possible()
                val url = addressOf(streamUrl, preview = light, atMs = maxOf(START_MS, open.stoppedAtMs)) ?: return@launch
                open.line = coroutineContext[Job]
                asked.remove(videoId)
                asked[videoId] = streamUrl
                if (asked.size > 24) asked.remove(asked.keys.first())
                listen(url, StreamMux.headersFor(url) + ("Accept" to "text/event-stream")) { event, data -> heard(event, data, open, answer) }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Throwable) {
                // Lost: whoever still waits asks the ordinary way.
            } finally {
                answer.complete(null)
                if (open != null && page === open && shown.value == null) without.value = videoId
            }
        }
        try {
            return answer.await()
        } catch (stopped: CancellationException) {
            line.cancel()
            throw stopped
        }
    }

    /** The title opens again with the answer still at hand: only its light version is asked for. */
    fun again(videoId: String) {
        scope.launch {
            if (BehindChoice.now() == Behind.NOTHING && !LightStart.takes(videoId) || page?.line != null) return@launch
            asked[videoId]?.let { streams(it, videoId) }
        }
    }

    private fun heard(event: String, data: String, open: Page, answer: CompletableDeferred<String?>): Boolean {
        when (event) {
            "preview" -> if (!open.closed) {
                val light = lightOf(data, open)
                if (light != null) shown.value = light else without.value = open.videoId
            }
            "nopreview" -> if (!open.closed) without.value = open.videoId
            "streams" -> {
                answer.complete(data)
                open.answered = true
                return !open.closed
            }
            "error" -> return false
        }
        return true
    }

    /** An older StreamMux may offer another language: that is no light version. */
    private fun lightOf(data: String, open: Page): TitlePreview? {
        val said = Json.parseToJsonElement(data).jsonObject
        fun text(name: String) = said[name]?.jsonPrimitive?.content
        if (text("dubbed") != "true") return null
        val atMs = text("atMs")?.toLongOrNull() ?: (text("at")?.toLongOrNull() ?: 0L) * 1000L
        return text("url")?.let { TitlePreview(open.metaId, open.videoId, it, atMs) }
    }

    /** ".../stream/movie/tt1.json" becomes ".../open/movie/tt1.json". */
    fun addressOf(streamUrl: String, preview: Boolean, atMs: Long = 0L): String? {
        val url = runCatching { Url(streamUrl) }.getOrNull() ?: return null
        val at = url.encodedPath.split('/').let { it.size - 3 }
        val parts = url.encodedPath.split('/').toMutableList()
        if (at < 0 || parts[at] != "stream") return null
        parts[at] = "open"
        return URLBuilder(url).apply {
            encodedPathSegments = parts
            if (preview) parameters["preview"] = "1"
            // In the main language of the profile, or none.
            if (preview) parameters["voice"] = "main"
            if (preview && atMs >= 1_000L) parameters["at"] = (atMs / 1000L).toString()
        }.buildString()
    }
}

/** Puts the lines of server-sent events together; [heard] says whether to go on. */
internal class EventReader(private val heard: (event: String, data: String) -> Boolean) {
    private var event = ""
    private val data = StringBuilder()

    fun line(line: String): Boolean {
        when {
            line.isEmpty() -> {
                val goOn = event.isEmpty() || heard(event, data.toString())
                event = ""
                data.clear()
                return goOn
            }
            line.startsWith("event:") -> event = line.substring(6).trim()
            line.startsWith("data:") -> data.append(line.substring(5).trim())
        }
        return true
    }
}

/** Reads the events at [url] until they end or [heard], called on the main thread, says it is enough. */
internal expect suspend fun listen(url: String, headers: Map<String, String>, heard: (event: String, data: String) -> Boolean)

internal val playsBehind: Boolean get() = StreamMuxConfig.ENABLED && BehindChoice.now() != Behind.NOTHING
