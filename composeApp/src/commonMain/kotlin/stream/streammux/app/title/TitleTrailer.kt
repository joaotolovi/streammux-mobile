package stream.streammux.app.title

import androidx.compose.ui.text.intl.Locale
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.addonTransportBaseUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import stream.streammux.app.StreamMux

/** What a title is called: for the user, best first, and [elsewhere]. [rivals] are the years of others called the same. */
internal class Names(val own: List<String>, val elsewhere: List<String>, val rivals: List<Int> = emptyList())

/** A title whose trailer is wanted; [known] are the YouTube videos its page already lists. */
internal class WantedTrailer(val title: String, val year: Int?, val series: Boolean, val known: List<String>, val names: suspend () -> Names)

/** The trailer the user would rather watch, or null where only the page's own can be had. */
internal expect suspend fun findTrailer(wanted: WantedTrailer): TrailerPlaybackSource?

/** Where a whole sound swells, for telling two copies of a trailer apart; null where this device cannot tell. */
internal expect suspend fun soundSwells(data: ByteArray): FloatArray?
internal expect val comparesSounds: Boolean

/** The language trailers are wanted in. */
internal object TrailerVoice {
    val tag: String get() = Locale.current.toLanguageTag()
    private val language get() = Locale.current.language.lowercase()
    private val region get() = Locale.current.region

    fun <T> pick(tracks: List<T>, languageOf: (T) -> String?): List<T> {
        val mine = tracks.filter { languageOf(it)?.substringBefore('-')?.lowercase() == language }
        return mine.filter { languageOf(it)?.substringAfter('-', "")?.equals(region, ignoreCase = true) == true }.ifEmpty { mine }
    }
}

/**
 * The sound at [audioUrl], from another copy of the trailer than the picture, in which every moment comes [ms]
 * milliseconds earlier. It travels with the address, after a mark that is never sent.
 */
internal fun soundAhead(audioUrl: String, ms: Int): String = "$audioUrl$AHEAD$ms"

/** The address of a sound, and by how many milliseconds it is ahead of the picture. */
internal fun splitAhead(audioUrl: String): Pair<String, Long> =
    audioUrl.substringBefore(AHEAD) to (audioUrl.substringAfter(AHEAD, "").toLongOrNull() ?: 0L)

private const val AHEAD = "#ahead="

@OptIn(ExperimentalCoroutinesApi::class)
/** What plays behind [meta]'s page. [listed] resolves the trailer the page already knows. */
internal fun videosBehind(meta: MetaDetails, listed: suspend () -> TrailerPlaybackSource?): Flow<TrailerPlaybackSource> = when (BehindChoice.now()) {
    Behind.FILM -> merge(
        OpenTitle.preview.filterNotNull().filter { it.metaId == meta.id }.map { it.url },
        // No light version in the profile's main language: the trailer plays instead.
        OpenTitle.none.filterNotNull().map { null },
    ).transformLatest { url -> (if (url != null) TrailerPlaybackSource(videoUrl = url) else trailerOf(meta, listed))?.let { emit(it) } }
    Behind.TRAILER -> flow { trailerOf(meta, listed)?.let { emit(it) } }
    Behind.NOTHING -> flow { }
}

private suspend fun trailerOf(meta: MetaDetails, listed: suspend () -> TrailerPlaybackSource?) = findTrailer(meta.wanted()) ?: listed()

private fun MetaDetails.wanted(): WantedTrailer {
    val year = releaseInfo?.take(4)?.toIntOrNull()
    val series = type != "movie"
    return WantedTrailer(
        title = name, year = year, series = series,
        known = trailers.filter { it.site.equals("YouTube", ignoreCase = true) && it.seasonNumber == null && it.type.equals("Trailer", ignoreCase = true) }.map { it.key }.distinct().take(3),
        names = { namesOf(this, year, series) },
    )
}

private const val NAMES_WAIT_MS = 5_000L

/** StreamMux's own search answers in the language of the profile. */
private suspend fun namesOf(meta: MetaDetails, year: Int?, series: Boolean): Names {
    val base = AddonRepository.uiState.value.addons.enabledAddons().map { it.manifestUrl }.firstOrNull(StreamMux::serves)?.let(::addonTransportBaseUrl)
    val words = listOfNotNull(meta.name, year).joinToString(" ").encodeURLPathPart()
    val found = try {
        base?.let { withTimeoutOrNull(NAMES_WAIT_MS) { httpGetText("$it/catalog/${if (series) "series" else "movie"}/smx-search/search=$words.json") } }?.let(::searchAnswer).orEmpty()
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (_: Throwable) {
        emptyList()
    }
    val mine = found.firstOrNull { it.id == meta.imdbId || it.id == meta.id }
    return Names(
        own = listOfNotNull(mine?.name),
        elsewhere = listOf(meta.name).filter { it != mine?.name },
        rivals = found.filter { it !== mine && it.name.equals(mine?.name ?: meta.name, ignoreCase = true) }.mapNotNull { it.year }.distinct(),
    )
}

internal class Named(val id: String, val name: String, val year: Int?)

internal fun searchAnswer(body: String): List<Named> =
    ((Json.parseToJsonElement(body) as? JsonObject)?.get("metas") as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { meta ->
        fun text(field: String) = (meta[field] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
        Named(text("imdb_id") ?: text("id") ?: return@mapNotNull null, text("name") ?: return@mapNotNull null, (text("releaseInfo") ?: text("year"))?.take(4)?.toIntOrNull())
    }
