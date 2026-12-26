package stream.streammux.app.title

import co.touchlab.kermit.Logger
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import stream.streammux.app.StreamMux
import stream.streammux.app.keep
import stream.streammux.app.kept

private val log = Logger.withTag("TrailerSearch")
private const val LONGEST_MS = 60_000L

internal actual suspend fun findTrailer(wanted: WantedTrailer): TrailerPlaybackSource? {
    val tongue = Tongue.ofUser() ?: return null
    return try {
        withTimeoutOrNull(LONGEST_MS) { withContext(Dispatchers.Default) { hunt(wanted, tongue) } }
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (error: Exception) {
        log.w { "Trailer of ${wanted.title}: ${error.message}" }
        null
    }
}

private suspend fun hunt(wanted: WantedTrailer, tongue: Tongue): TrailerPlaybackSource? = coroutineScope {
    val names = async(start = CoroutineStart.LAZY) { wanted.names() }
    val picks = TrailerSearch.find(wanted, tongue, names::await)
    val found = TrailerHunt(
        tongue = tongue,
        hear = { clip -> TrailerPlaybackResolver.resolveFromYouTubeUrl("https://www.youtube.com/watch?v=${clip.id}")?.let { Heard(clip, it, listOfNotNull(it.audioLanguage).ifEmpty { it.heard }) } },
        originals = { TrailerSearch.originals(wanted, names::await) },
        shift = TrailerSearch::shift,
    ).best(picks)
    names.cancel()
    found?.let { log.i { "Trailer of ${wanted.title}: ${it.how}, ${it.source.lines} lines" } }
    found?.takeIf { it.wanted }?.source
}

/** The videos of a page of YouTube results, in its order. */
internal fun clipsOf(page: String, most: Int = 10): List<Clip> {
    val start = page.indexOf("ytInitialData = ").takeIf { it >= 0 }?.plus("ytInitialData = ".length) ?: return emptyList()
    val end = page.indexOf(";</script>", start).takeIf { it > 0 } ?: return emptyList()
    val clips = mutableListOf<Clip>()
    fun look(at: JsonElement) {
        if (clips.size >= most) return
        when (at) {
            is JsonObject -> at.forEach { (name, value) -> if (name == "videoRenderer" && value is JsonObject) clipOf(value)?.let(clips::add) else look(value) }
            is JsonArray -> at.forEach(::look)
            else -> Unit
        }
    }
    look(Json.parseToJsonElement(page.substring(start, end)))
    return clips.take(most)
}

private val inYears = Regex("(\\d+) (?:anos?|years?|años?|ans?|Jahr\\w*|ann[io])\\b")

private fun clipOf(video: JsonObject): Clip? {
    fun JsonElement?.text() = (this as? JsonPrimitive)?.content
    fun text(name: String): String {
        val field = video[name] as? JsonObject ?: return ""
        return field["simpleText"].text() ?: (field["runs"] as? JsonArray).orEmpty().joinToString("") { (it as? JsonObject)?.get("text").text().orEmpty() }
    }
    val length = text("lengthText").split(':').map { it.trim().toIntOrNull() ?: return null }
    return Clip(
        id = video["videoId"].text() ?: return null,
        title = text("title"),
        seconds = length.fold(0) { sum, part -> sum * 60 + part },
        fourK = (video["badges"] as? JsonArray).orEmpty().any { "\"4K\"" in it.toString() },
        verified = "ownerBadges" in video,
        channel = text("ownerText"),
        // "há 9 anos"; what is newer comes in months, weeks or days.
        published = text("publishedTimeText").takeIf { it.isNotEmpty() }
            ?.let { java.time.LocalDate.now().year - (inYears.find(it)?.groupValues?.get(1)?.toInt() ?: 0) },
    )
}

/** Looks for a trailer in the user's language where most of them are. */
internal object TrailerSearch {
    private const val MOST = 4
    private const val MOST_ORIGINALS = 8
    private const val MOST_SOUND = 8 * 1024 * 1024
    private const val PART = 1024 * 1024
    private const val KEPT = 150
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val QUIET_MS = 20 * 60 * 1000L

    @Volatile
    private var quietUntil = 0L
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).callTimeout(12, TimeUnit.SECONDS).build() }

    /** Without the system: a phone would be sent to pages of another make. */
    private val agent get() = StreamMux.appAgent.orEmpty().substringBefore(" (")

    /** Trailers in the user's language, best first. */
    suspend fun find(wanted: WantedTrailer, tongue: Tongue, names: suspend () -> Names): List<Pick> = withContext(Dispatchers.IO) {
        val key = keyOf(tongue, wanted)
        remembered(key)?.let { return@withContext it }
        val called = names()
        val own = (called.own + wanted.title.takeIf { it !in called.elsewhere }).filterNotNull().distinct().ifEmpty { listOf(wanted.title) }
        val foreign = (called.elsewhere + own.mapNotNull(TrailerChoice::subtitle)).distinct() - own.toSet()
        fun pick(clips: List<Clip>) = TrailerChoice.order(clips, own, wanted.year, wanted.series, tongue, fourK = false, foreign = foreign, rivals = called.rivals)
        val about = listOfNotNull(own.first(), wanted.year).joinToString(" ")
        val first = ask("$about ${tongue.ask}", tongue)
        var answered = first != null
        var clips = first.orEmpty()
        var picks = pick(clips)
        // Some go by their original name here too.
        val other = foreign.firstOrNull()
        if (answered && other != null && picks.none { it.voice <= Voice.HOME }) {
            val more = ask("$other ${tongue.ask}", tongue)
            answered = more != null
            clips = clips + more.orEmpty()
            picks = pick(clips)
        }
        log.i { "$about: ${clips.size} videos, ${picks.groupingBy { it.voice }.eachCount()}" }
        // Of each voice, or many bad dubs would leave no room for a good subtitled one.
        picks.groupBy { it.voice }.flatMap { (_, same) -> same.take(MOST) }.also { if (answered) remember(key, it) }
    }

    /** Trailers in the original language, best first. */
    suspend fun originals(wanted: WantedTrailer, names: suspend () -> Names): List<Pick> = withContext(Dispatchers.IO) {
        val tongue = Tongue.Original
        val key = keyOf(tongue, wanted)
        remembered(key)?.let { return@withContext it }
        val called = names()
        val known = called.elsewhere.ifEmpty { listOf(wanted.title) }
        val asked = ask("${listOfNotNull(known.first(), wanted.year).joinToString(" ")} ${tongue.ask}", tongue)
        val listed = wanted.known.map { Clip(it, "", listed = true) }
        val picks = TrailerChoice.originals(asked.orEmpty() + listed, known, wanted.year, wanted.series, fourK = false, rivals = called.rivals)
        picks.take(MOST_ORIGINALS).also { if (asked != null) remember(key, it) }
    }

    /** By how many milliseconds the picture of [picture] runs behind the sound of [dub]; null when they are not the same cut. */
    suspend fun shift(dub: Heard, picture: Heard): Int? {
        if (!comparesSounds) return null
        val key = "cut|${dub.clip.id}|${picture.clip.id}"
        lines()[key]?.let { return it.toIntOrNull() }
        val (a, b) = coroutineScope { listOf(dub, picture).map { async(Dispatchers.IO) { download(it.sound)?.let { data -> soundSwells(data) } } }.awaitAll() }
        if (a == null || b == null) return null
        return withContext(Dispatchers.Default) { SameCut.shift(a, b) }.also { write(key, it?.toString() ?: "no") }
    }

    /** In parts: asked for a whole one, YouTube sends it no faster than it plays. */
    private fun download(url: String): ByteArray? {
        val whole = java.io.ByteArrayOutputStream()
        while (whole.size() < MOST_SOUND) {
            val request = Request.Builder().url(url).header("User-Agent", agent)
                .header("Range", "bytes=${whole.size()}-${whole.size() + PART - 1}").build()
            val part = client.newCall(request).execute().use { if (it.isSuccessful) it.body?.bytes() else null } ?: return null
            whole.write(part)
            if (part.size < PART) return whole.toByteArray()
        }
        return null
    }

    /** Null when YouTube did not answer, which says nothing about the title. */
    private fun ask(words: String, tongue: Tongue): List<Clip>? {
        if (System.currentTimeMillis() < quietUntil) return null
        val url = "https://www.youtube.com/results".toHttpUrl().newBuilder()
            .addQueryParameter("search_query", words).addQueryParameter("hl", tongue.code).addQueryParameter("gl", tongue.region).build()
        val request = Request.Builder().url(url).header("User-Agent", agent)
            .header("Accept-Language", "${tongue.code}-${tongue.region}").build()
        return try {
            client.newCall(request).execute().use { answer ->
                // Asked too much: it says so, or sends to a page for people. It is left alone for a while.
                if (answer.code == 429 || answer.isRedirect) quietUntil = System.currentTimeMillis() + QUIET_MS
                if (!answer.isSuccessful) return null
                val page = answer.body?.string().orEmpty()
                if ("ytInitialData" !in page) null else clipsOf(page)
            }
        } catch (error: Exception) {
            log.w { "Search failed: ${error.message}" }
            null
        }
    }

    private fun keyOf(tongue: Tongue, wanted: WantedTrailer) =
        listOf("1", tongue.code, tongue.region, tongue.ask.length, wanted.title.replace(Regex("\\s+"), " "), wanted.year, wanted.series).joinToString("|")

    private fun remembered(key: String): List<Pick>? {
        val saved = lines()[key]?.split(';') ?: return null
        val picks = saved.drop(1).mapNotNull { one ->
            val (id, voice, seconds) = one.split(',').takeIf { it.size == 3 } ?: return@mapNotNull null
            Pick(Clip(id, "", seconds.toIntOrNull() ?: 0), Voice.entries.firstOrNull { it.name == voice } ?: return@mapNotNull null, 1, false)
        }
        val age = System.currentTimeMillis() - (saved[0].toLongOrNull() ?: 0L)
        // A dub often comes out after the first trailer.
        return picks.takeIf { age in 0..(if (picks.any { it.voice == Voice.DUBBED }) 14 * DAY_MS else DAY_MS) }
    }

    private fun remember(key: String, picks: List<Pick>) =
        write(key, (listOf("${System.currentTimeMillis()}") + picks.map { "${it.clip.id},${it.voice.name},${it.clip.seconds}" }).joinToString(";"))

    private fun lines(): Map<String, String> = kept("trailers").orEmpty().lines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

    @Synchronized
    private fun write(key: String, value: String) {
        val name = key.replace(Regex("\\s+"), " ")
        keep("trailers", ((lines() - name).entries.toList().takeLast(KEPT).map { "${it.key}\t${it.value}" } + "$name\t$value").joinToString("\n"))
    }
}
