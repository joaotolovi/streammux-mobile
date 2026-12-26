package stream.streammux.app.title

import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** A video whose streams are known. */
internal class Heard(
    val clip: Clip,
    val source: TrailerPlaybackSource,
    /** The languages spoken in it, where YouTube knows. */
    val spoken: List<String>
) {
    /** Where its sound is, alone or with its picture. */
    val sound: String get() = source.audioUrl ?: source.videoUrl
}

/** [wanted] is false for what only serves when nothing else has a trailer. */
internal class Found(
    val source: TrailerPlaybackSource,
    val wanted: Boolean = true,
    val how: String
)

/**
 * Which trailer the user gets. The picture has to be sharp first; among the sharp ones, the user's language decides:
 * dubbed, then a dub's sound over a sharper copy of the same cut, then the original with subtitles in the picture.
 */
internal class TrailerHunt(
    private val tongue: Tongue,
    private val hear: suspend (Clip) -> Heard?,
    /** Trailers in the original language, best first. */
    private val originals: suspend () -> List<Pick>,
    /** By how much the picture runs behind the dub, or null when they are not the same cut. */
    private val shift: suspend (dub: Heard, picture: Heard) -> Int?,
    private val blocked: () -> Boolean = { false }
) {
    private val asked = HashMap<String, Heard?>()

    private suspend fun heard(clip: Clip): Heard? {
        if (clip.id !in asked) asked[clip.id] = if (blocked()) null else hear(clip)
        return asked[clip.id]
    }

    /** Two at a time: one that does not answer holds up nobody, and YouTube is not flooded. */
    private suspend fun first(clips: List<Clip>, good: (Heard) -> Boolean): Heard? {
        for (two in clips.chunked(2)) {
            coroutineScope {
                val answers = two.filter { it.id !in asked }.map { clip -> async { clip.id to if (blocked()) null else hear(clip) } }.awaitAll()
                asked.putAll(answers)
            }
            two.firstNotNullOfOrNull { clip -> asked[clip.id]?.takeIf(good) }?.let { return it }
        }
        return null
    }

    private val Heard.lines get() = source.lines ?: 0
    private val Heard.sharp get() = lines >= SHARP
    private fun mine(language: String) = language.substringBefore('-').equals(tongue.code, ignoreCase = true)
    private val Heard.mine get() = spoken.any(::mine)

    /** The label of a sound is written by whoever sends the video, and may be wrong; what YouTube heard in it is not. */
    private val Heard.surelyMine get() = mine && source.heard.let { it.isEmpty() || it.any(::mine) }

    suspend fun best(picks: List<Pick>): Found? {
        fun of(vararg voices: Voice) = picks.filter { it.voice in voices }.map { it.clip }
        val dubs = of(Voice.DUBBED).take(4)
        // Some that say they are dubbed are not.
        fun dubbed(it: Heard) = it.mine || it.spoken.isEmpty()
        first(dubs) { dubbed(it) && it.sharp }?.let { return Found(it.source, how = "dubbed") }
        // A distributor often calls its dub just "official trailer".
        val unsaid = of(Voice.HOME, Voice.UNSAID).take(2)
        if (dubs.isEmpty()) first(unsaid) { it.surelyMine && it.sharp }?.let { return Found(it.source, how = "dubbed, unsaid") }

        val blurred = dubs.mapNotNull { asked[it.id] }.filter(::dubbed)
        val sharper = originals().map { it.clip }
        val pairs = blurred.flatMap { dub -> (sharper + of(Voice.HOME, Voice.UNSAID)).distinctBy { it.id }.map { dub to it } }
            .filter { (dub, clip) -> dub.clip.seconds > 0 && clip.seconds > 0 && clip.id != dub.clip.id && abs(dub.clip.seconds - clip.seconds) <= 1 }
            .sortedBy { (dub, clip) -> abs(dub.clip.seconds - clip.seconds) }
            .take(PAIRS)
        for ((dub, clip) in pairs) {
            val picture = heard(clip)?.takeIf { it.sharp } ?: continue
            if (picture.surelyMine) return Found(picture.source, how = "original with a dub")
            val ahead = shift(dub, picture) ?: continue
            return Found(picture.source.copy(audioUrl = soundAhead(dub.sound, ahead), audioLanguage = null), how = "sound of ${dub.clip.id}, $ahead ms")
        }

        first(of(Voice.DUBBED_TEASER).take(2)) { dubbed(it) && it.sharp }?.let { return Found(it.source, how = "dubbed teaser") }
        val plain = sharper.take(4)
        first(plain.take(2)) { it.sharp && it.surelyMine }?.let { return Found(it.source, how = "original with a dub") }
        first(of(Voice.SUBTITLED).take(2)) { it.sharp }?.let { return Found(it.source, how = "subtitled") }
        first(of(Voice.HOME).take(2)) { it.sharp }?.let { return Found(it.source, how = "subtitled, unsaid") }
        first(plain) { it.sharp }?.let { return Found(it.source, how = "original") }

        val rest = asked.values.filterNotNull()
        rest.filter { it.lines >= WATCHABLE && (it.mine || it.spoken.isEmpty() && it.clip.id in dubs.map(Clip::id)) }.maxByOrNull { it.lines }
            ?.let { return Found(it.source, how = "dubbed, soft") }
        // Blurred stamps from years ago: only when nothing else has a trailer.
        return rest.maxByOrNull { it.lines }?.let { Found(it.source, wanted = false, how = "spare") }
    }

    private companion object {
        /** A picture 1920 wide, whatever its bars. */
        const val SHARP = 1000
        const val WATCHABLE = 690
        const val PAIRS = 3
    }
}
