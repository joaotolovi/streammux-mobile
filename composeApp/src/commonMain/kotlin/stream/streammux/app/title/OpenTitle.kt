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

/** A piece of the title [metaId], ready to play once. */
internal data class TitlePreview(val metaId: String, val url: String)

/**
 * The one connection a title's page has with StreamMux. It asks once for the title's sources; the
 * answer brings a piece of the film as soon as one source opened, then the stream that Play opens.
 */
internal object OpenTitle {
    private class Page(val metaId: String, val videoId: String, val stoppedAtMs: Long) {
        var line: Job? = null
        var answered = false
        var left = false
    }

    // Everything here runs on the main thread.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val shown = MutableStateFlow<TitlePreview?>(null)
    private var page: Page? = null
    private val asked = LinkedHashMap<String, String>()

    val preview: StateFlow<TitlePreview?> = shown

    /** The page of [metaId] is on the screen, and Play would open [videoId] from [stoppedAtMs]. */
    fun enter(metaId: String, videoId: String, stoppedAtMs: Long) {
        leave()
        page = Page(metaId, videoId, stoppedAtMs)
    }

    /** The page closed or the player opened: the source of the preview is let go. The search Play waits for goes on. */
    fun leave() {
        val open = page ?: return
        open.left = true
        if (open.answered) open.line?.cancel()
        page = null
        shown.value = null
    }

    /** StreamMux's answer to [streamUrl] over the page's connection; null when no page asks or it could not be had this way. */
    suspend fun streams(streamUrl: String, videoId: String): String? {
        if (!StreamMux.serves(streamUrl)) return null
        val answer = CompletableDeferred<String?>()
        val line = scope.launch {
            try {
                val open = page?.takeIf { it.videoId == videoId && it.line == null } ?: return@launch
                val url = addressOf(streamUrl, preview = BehindChoice.now() == Behind.FILM, atMs = open.stoppedAtMs) ?: return@launch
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
            }
        }
        try {
            return answer.await()
        } catch (stopped: CancellationException) {
            line.cancel()
            throw stopped
        }
    }

    /** The page opens again with the answer still at hand: only its piece of the film is asked for. */
    fun again(videoId: String) {
        if (BehindChoice.now() != Behind.FILM || page?.line != null) return
        val streamUrl = asked[videoId] ?: return
        scope.launch { streams(streamUrl, videoId) }
    }

    private fun heard(event: String, data: String, open: Page, answer: CompletableDeferred<String?>): Boolean {
        when (event) {
            "preview" -> if (!open.left) {
                Json.parseToJsonElement(data).jsonObject["url"]?.jsonPrimitive?.content
                    ?.let { shown.value = TitlePreview(open.metaId, it) }
            }
            "streams" -> {
                answer.complete(data)
                open.answered = true
                return !open.left
            }
            "error" -> return false
        }
        return true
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
