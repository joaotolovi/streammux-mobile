package stream.streammux.app.title

import java.text.Normalizer

/** A video that may be the trailer of a title. */
internal data class Clip(
    val id: String,
    val title: String,
    val seconds: Int = 0,
    val fourK: Boolean = false,
    /** From a channel YouTube has verified. */
    val verified: Boolean = false,
    /** TMDB lists it under this very title, so its name proves nothing more. */
    val listed: Boolean = false,
    val channel: String = "",
    /** The year it was put there, give or take one. */
    val published: Int? = null
)

/**
 * In the order they are wanted. [HOME] says nothing of its language, but was published for the user's country:
 * when it is not dubbed, the subtitles are in the picture.
 */
internal enum class Voice { DUBBED, DUBBED_TEASER, SUBTITLED, HOME, FAN_DUB, UNSAID }

internal data class Pick(val clip: Clip, val voice: Voice, val season: Int, val stray: Boolean)

/**
 * A search for a trailer also brings scenes, reviews, sequels and other films. This tells which of
 * the videos are a trailer of the title, and which of those the user would rather watch.
 */
internal object TrailerChoice {
    private const val TRAILER = "trailers?|teaser|bandes?|annonce"
    private const val ORDINALS = "[2-9]|ii|iii|iv|vi?|dois|duas|tres|quatro|dos|cuatro|deuxieme|deux|trois|zwei|drei|due|two|three"
    private const val PART = "parte?|part|teil|partie|capitulo|chapter|chapitre|kapitel|capitolo|vol|volume"
    private const val SEASON = "temporada|season|saison|staffel|stagione"

    private val aTrailer = Regex("\\b(?:$TRAILER)\\b")
    private val aFullTrailer = Regex("\\b(?:trailers?|bandes?|annonce)\\b")
    private val notATrailer = Regex(
        "\\b(?:acessibilidade|audiodescri\\w+|libras|chamada|react\\w*|reacao|reagindo|analise|analisando|explic\\w+|cenas?|clips?|review|critica|vale a pena|concept|" +
            "conceito|fan ?made|parodia|jogo|game|gameplay|bastidores|easter eggs|detalhes|filme completo|final alternativo|" +
            "trilha|menu|compara\\w+|versus|vs|escena|scene|critique|kritik|recensione|honest|soundtrack|ost)\\b"
    )
    /** Copies made larger or repainted by a machine: many lines, and nothing more to see in them. */
    private val altered = Regex("\\b(?:upscal\\w*|ai|remaster\\w*|enhanced|topaz|colou?r grading|colou?ri[sz]\\w+|3d|sbs|vr|side by side|tv spot|extended|recut|trailer clips)\\b")
    private val sequel = Regex("^[|: ]*(?:(?:$PART) )?(?:$ORDINALS)(?= |$)")
    private val anotherPart = Regex("(?:$PART) ?0?(?:$ORDINALS)\\b")
    private val firstPart = Regex("^[|: ]*(?:$PART) (?:1|i|um|uno|one|un|eins)(?= |$)")

    /** Words that may come right after the name. Any other makes it the start of a longer name. */
    private val afterName = Regex(
        "(?:$TRAILER|oficial|official|officiel(?:le)?|offizieller|ufficiale|final|finale|novo|nuevo|primeiro|segundo|dub\\w*|" +
            "doblad\\w|legendad\\w|subtitulad\\w|leg|hd|full|uhd|4k|8k|imax|films?|filme|pelicula|movie|der|le|il|la|o|em|en|in|no|de|" +
            "series?|$SEASON|deutsch|german|ita|italiano|vf|vost\\w*|espanol|latino|castellano|portugues|brasileiro|brasil|" +
            "main|theatrical|classic|original|english|" +
            "netflix|apple|hbo|max|prime|disney|(?:19|20)\\d\\d|\\d+[ao]|s0?\\d{1,2}|1080p|2160p|kino)"
    )
    private val beforeName = Regex(
        "(?:(?:$TRAILER|oficial|official|novo|nuevo|dublad[oa]|doblad[oa]|exklusiv|do|da|de|del|filme|film|serie|hd|4k|la|le)[ |:]*)+"
    )
    private val seasonNumber = Regex("(?:$SEASON) 0?(\\d{1,2})\\b|\\bs0?(\\d{1,2})\\b|\\b(\\d{1,2}) ?(?:a|o|e|er|eme|th|nd|rd)? (?:$SEASON)")
    private val laterSeason = Regex(
        "\\b(?:segunda|terceira|quarta|quinta|ultima|final|tercera|cuarta|seconda|terza) (?:$SEASON)|(?:$SEASON) (?:final|finale)"
    )
    private val years = Regex("\\b(?:19[2-9]\\d|20[0-3]\\d)\\b")
    private val marks = Regex("\\p{M}+")
    private val stuck = Regex("(dublad[oa]|doblad[oa])(?=\\d)")
    private val breaks = Regex("[|()\\[\\]{}–—•/~\\-｜\"“”]+| l ")
    private val rest = Regex("[^\\p{L}\\p{N}|:]+")
    private val signs = Regex("[|: ]+")
    /** Between the words of "WarnerBrosPortugal". */
    private val joined = Regex("(?<=\\p{Ll})(?=\\p{Lu})")
    private val NUMBERS = listOf(
        listOf("i", "um", "uno", "one", "un", "eins", "primeira"), listOf("ii", "dois", "dos", "deuxieme", "deux", "zwei", "due", "two"),
        listOf("iii", "tres", "trois", "drei", "three"), listOf("iv", "quatro", "cuatro", "four")
    )
    private val numbered = Regex("\\b($PART) (${NUMBERS.flatten().joinToString("|")})(?= |$)")
    private val roman = Regex("(?<=[^|:] )(ii|iii)(?= |$)")

    /** Lower case without accents, with `|` where the title is parted and `:` kept. */
    private fun plain(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD)
            .replace(marks, "")
            .replace("'", "").replace("’", "")
            .replace(stuck, "$1 ")
            .replace(":", " : ")
            .replace(breaks, " | ")
            .replace(rest, " ")
            .trim().replace(Regex(" +"), " ")
            .replace(numbered) { "${it.groupValues[1]} ${NUMBERS.indexOfFirst { same -> it.groupValues[2] in same } + 1}" }
            .replace(roman) { "${it.groupValues[1].length}" }

    private fun words(text: String) = plain(text).replace(signs, " ").trim()

    /** Words that come and go when a name is written: "e as", "the", and the "parte" of "Duna: Parte 2". */
    private const val SMALL = "e|a|as|o|os|um|uma|de|da|do|das|dos|the|an|of|and|y|el|la|los|las|et|le|les|der|die|und|il|$PART"
    private val small = Regex(SMALL)

    /** What has to be there for the name to be there. */
    private fun big(name: String) = name.split(' ').filterNot(small::matches)

    /** A name of one word has to be written as it is; a longer one may lose or gain the small words. */
    private fun spelling(name: String): Regex {
        val big = big(name)
        val body = if (big.size < 2) name.split(' ').joinToString("[ |:]+") { Regex.escape(it) }
        else "(?:(?:$SMALL) )?" + big.joinToString("[ |:]+(?:(?:$SMALL)[ |:]+)*") { Regex.escape(it) }
        return Regex("(?:^|(?<= ))$body(?= |$)")
    }

    /** "Fronteiras do Universo", of "His Dark Materials: Fronteiras do Universo": enough to tell a title by, if it is no number. */
    fun subtitle(name: String): String? = plain(name).split('|', ':').map { it.trim() }.filter { it.isNotEmpty() }
        .takeIf { it.size > 1 }?.last()?.takeIf { big(it).size > 1 && it.none(Char::isDigit) }

    /** Whether two names are the same but for signs, accents and small words. */
    fun same(one: String, other: String) = big(words(one)).ifEmpty { listOf(words(one)) } == big(words(other)).ifEmpty { listOf(words(other)) }

    /** A film made again keeps its name: what came with the other one, of [rivals], is about that. */
    private fun ofAnother(published: Int?, year: Int, rivals: List<Int>) = published != null &&
        rivals.any { if (it > year) published > year + 1 && published >= it - 2 else published < year - 2 }

    /**
     * [foreign] are names it has elsewhere: they only count for a video that is clearly meant for the user.
     * [rivals] are the years of others with the same name.
     */
    fun judge(
        clip: Clip, names: List<String>, year: Int?, series: Boolean, tongue: Tongue,
        foreign: List<String> = emptyList(), rivals: List<Int> = emptyList()
    ): Pick? {
        judgeNamed(clip, names, year, series, tongue, rivals)?.let { return it }
        return if (foreign.isEmpty()) null else judgeNamed(clip, foreign, year, series, tongue, rivals)?.takeIf { it.voice != Voice.UNSAID }
    }

    private fun judgeNamed(clip: Clip, names: List<String>, year: Int?, series: Boolean, tongue: Tongue, rivals: List<Int>): Pick? {
        val title = plain(clip.title)
        val flat = title.replace(signs, " ").trim()
        if (notATrailer.containsMatchIn(flat)) return null
        val channel = words(clip.channel.replace(joined, " "))
        if (tongue.abroad?.let { it.containsMatchIn(flat) || it.containsMatchIn(channel) } == true) return null
        if (tongue === Tongue.Original && altered.containsMatchIn(flat) && names.none { altered.containsMatchIn(words(it)) }) return null
        if (clip.seconds != 0 && clip.seconds !in 30..300) return null

        var stray = false
        if (!clip.listed) {
            if (!aTrailer.containsMatchIn(flat)) return null
            val (name, at) = names.map(::words).filter { it.isNotEmpty() }.distinct().firstNotNullOfOrNull { name ->
                spelling(name).find(title)?.let { name to it.range }
            } ?: return null
            val after = title.substring(at.last + 1).trim()
            val said = years.findAll(title.removeRange(at)).map { it.value.toInt() }.toList()
            if (sequel.containsMatchIn(after)) return null
            if (anotherPart.findAll(flat).any { it.value !in name }) return null
            if (!firstPart.containsMatchIn(after)) {
                val next = after.removePrefix(":").trim().substringBefore(' ')
                // The start of a longer name, unless the year says it is this one.
                if (next.isNotEmpty() && next != "|" && !afterName.matches(next) && (year !in said || big(name).size < 2)) return null
            }
            if (!series && year != null && said.isNotEmpty() && said.none { it in year - 1..year + 1 }) return null
            if (year != null && said.none { it in year - 1..year + 1 } && ofAnother(clip.published, year, rivals)) return null
            // Something else before the name: it may only be mentioned.
            val before = title.substring(0, at.first).trim(' ', '|', ':')
            stray = before.isNotEmpty() && !beforeName.matches(before)
            if (stray && ' ' !in name && year !in said) return null
        }

        val dubbed = tongue.dubbed.containsMatchIn(flat)
        val teaser = !aFullTrailer.containsMatchIn(flat.replace("teaser trailer", "teaser").replace("trailer teaser", "teaser")) && "teaser" in flat
        val voice = when {
            tongue.fans.containsMatchIn(flat) -> Voice.FAN_DUB
            // "Sub Ita" and "VOST Deutsch" name the language of the subtitles.
            tongue.subtitled.containsMatchIn(flat) && !(dubbed && tongue.code == "pt") -> Voice.SUBTITLED
            dubbed -> if (teaser) Voice.DUBBED_TEASER else Voice.DUBBED
            tongue.home != null && (clip.listed || tongue.home.containsMatchIn(flat) || tongue.home.containsMatchIn(channel)) -> Voice.HOME
            else -> Voice.UNSAID
        }
        val season = when {
            laterSeason.containsMatchIn(flat) -> 9
            else -> seasonNumber.find(flat)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toInt() ?: 1
        }
        return Pick(clip, voice, season, stray)
    }

    /** What strangers send in 4K is most often a small copy made larger, with less to see in it than the studio's own in 1080p. */
    private fun grade(clip: Clip, fourK: Boolean): Int {
        val large = fourK && clip.fourK
        return if (clip.verified || clip.listed) (if (large) 0 else 1) else (if (large) 2 else 3)
    }

    /** [clips] in the order YouTube gave them. A first season comes before others, which tell what happened in it. */
    fun order(
        clips: List<Clip>,
        names: List<String>,
        year: Int?,
        series: Boolean,
        tongue: Tongue,
        fourK: Boolean,
        foreign: List<String> = emptyList(),
        rivals: List<Int> = emptyList()
    ): List<Pick> = clips
        .groupBy { it.id }
        // The same video found twice: what one of the searches knew about it holds for both.
        .map { (_, same) -> same.first().copy(fourK = same.any { it.fourK }, listed = same.any { it.listed }, verified = same.any { it.verified }, seconds = same.maxOf { it.seconds }) }
        .mapNotNull { judge(it, names, year, series, tongue, foreign, rivals) }
        .sortedWith(
            compareBy<Pick> { it.voice }
                .thenBy { if (it.stray) 1 else 0 }
                .thenBy { if (it.season > 1) 1 else 0 }
                .thenBy { grade(it.clip, fourK) }
                .thenBy { if (it.clip.listed) 0 else 1 }
                .thenBy { if (it.clip.verified) 0 else 1 }
        )

    /** Trailers in the original language, best first; [clips] may be in any other too. */
    fun originals(clips: List<Clip>, names: List<String>, year: Int?, series: Boolean, fourK: Boolean, rivals: List<Int> = emptyList()): List<Pick> =
        order(clips, names, year, series, Tongue.Original, fourK, rivals = rivals).filter { it.voice == Voice.UNSAID }
            .sortedBy { if ("teaser" in it.clip.title.lowercase()) 1 else 0 }
}
