package stream.streammux.app

import kotlin.random.Random
import kotlin.time.TimeSource

/** What the player does with a play of StreamMux. */
internal enum class Says { PLAYING, PAUSED }

/** [status] is HTTP's, 0 when nothing answered. */
internal class Answer(val status: Int, val body: String)

internal class Word(val link: String, val says: Says?)

/**
 * Turns what the player does into what StreamMux must hear: every few seconds while it is open, at
 * once when it pauses or goes on, and when it closes. A pause keeps the play ready; leaving it
 * frees its source and its screen of the plan right then; silence ends it a little later.
 */
internal class Talk {
    private var last: Pair<String, Says>? = null
    private var at = 0L

    fun next(now: Pair<String, Says>?, clockMs: Long): List<Word> {
        val before = last
        val words = mutableListOf<Word>()
        if (before != null && before.first != now?.first) words += Word(before.first, null)
        if (now != null && (now != before || clockMs - at >= EVERY_MS)) {
            words += Word(now.first, now.second)
            at = clockMs
        }
        last = now
        return words
    }

    private companion object {
        const val EVERY_MS = 10_000L
    }
}

/** The addresses beside a play of StreamMux; null for any other link. */
internal object PlayLinks {
    fun newSession(): String = Random.nextBytes(16).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    /** `decides`: this app chooses when the source changes ([FilmKeeper]), and StreamMux never does. */
    fun ping(link: String, session: String, says: Says) = beside(link, "ping", "s=$session&state=${says.name.lowercase()}&decides=1")

    fun close(link: String, session: String) = beside(link, "close", "s=$session")

    fun another(link: String, session: String, need: Need, second: Long) =
        beside(link, "another", "s=$session&why=${need.why.word}&at=$second&max=${need.maxMbps}")

    fun isPlay(link: String) = beside(link, "ping", "") != null

    /** ".../mux/ID/playlist.m3u8?k" becomes ".../mux/ID/ping?k&more". */
    private fun beside(link: String, what: String, more: String): String? {
        val path = link.substringBefore('?').substringBefore('#').split('/')
        if (!StreamMuxConfig.ENABLED || !link.startsWith("http") || path.size < 6) return null
        if (path.last() != "playlist.m3u8" || path[path.size - 3] != "mux") return null
        val query = listOf(link.substringBefore('#').substringAfter('?', ""), more).filter { it.isNotEmpty() }.joinToString("&")
        return (path.dropLast(1) + what).joinToString("/") + "?" + query
    }
}

private val started = TimeSource.Monotonic.markNow()

/** Milliseconds of a clock that never jumps; never 0. */
internal fun clockMs(): Long = started.elapsedNow().inWholeMilliseconds + 1
