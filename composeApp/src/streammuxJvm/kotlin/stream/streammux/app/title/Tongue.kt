package stream.streammux.app.title

/** How trailers in a language are asked for, and how their titles say they are dubbed or subtitled. */
internal class Tongue(
    val code: String,
    val region: String,
    /** What follows the name and the year in the search. */
    val ask: String,
    dubbed: String,
    subtitled: String,
    fans: String = "fandub|fan dub",
    /** Said by trailers for another country: in the same language, or in one that is easily taken for it. */
    abroad: String? = null,
    /** How channels for the user's country call themselves. */
    home: String? = null
) {
    val dubbed = Regex("\\b(?:$dubbed)\\b")
    val subtitled = Regex("\\b(?:$subtitled)\\b")
    val fans = Regex("\\b(?:$fans)\\b")
    val abroad = abroad?.let { Regex("\\b(?:$it)\\b") }
    val home = home?.let { Regex("\\b(?:$it)\\b") }

    companion object {
        /** For trailers as they were first made; any that names a language is a version for somebody else. */
        val Original = Tongue(
            "en", "US", "official trailer",
            dubbed = "dub|dubbed|dublad\\w+|doblad\\w+|latino|castellano|espanol|spanish|deutsch|german|french|francais|vf|italiano|ita|hindi|tamil|telugu|russian|portugues\\w*",
            subtitled = "legendad\\w+|subtitulad\\w+|vost\\w*|sub \\w+|subs|untertitel|omu"
        )

        /** The language of the app, or null where a trailer in English is what the app already finds. */
        fun ofUser(): Tongue? = of(TrailerVoice.tag)

        /** Only languages whose searches were tried out. */
        fun of(tag: String): Tongue? {
            val parts = tag.replace('_', '-').split('-')
            val region = parts.drop(1).firstOrNull { it.length == 2 }?.uppercase()
            return when (parts[0].lowercase()) {
                // Portugal has its own dubs, and they are not told apart by these words.
                "pt" -> if (region == "PT") null else Tongue(
                    "pt", "BR", "trailer dublado",
                    dubbed = "dublad[oa]|(?<!english |hindi |spanish )dub(?:bed)?", subtitled = "legendad[oa]|leg|legendas?",
                    fans = "fan ?dublad\\w+|fandub|fan dub", abroad = "pt pt|portugal|dobrad[oa]|doblad[oa]|subtitulad\\w*|espanol|castellano|latino",
                    home = "brasil\\w*|brazil|br"
                )
                "es" -> if (region == "ES") Tongue(
                    "es", "ES", "tráiler español castellano",
                    dubbed = "doblad[oa]|castellano|espanol", subtitled = "subtitulad[oa]|subs?|vose|subtitulos|latino", fans = "fandub|fan dub|fandoblaje",
                    home = "espana|spain"
                ) else Tongue(
                    "es", region ?: "MX", "tráiler español latino doblado",
                    dubbed = "doblad[oa]|latino|espanol", subtitled = "subtitulad[oa]|subs?|vose|subtitulos", fans = "fandub|fan dub|fandoblaje",
                    home = "latinoamerica|latin america|latam|latino|mexico|argentina|colombia|chile"
                )
                "fr" -> Tongue(
                    "fr", region ?: "FR", "bande annonce VF",
                    dubbed = "vf|francais|francaise", subtitled = "vost|vostfr|stfr|vo",
                    home = "france|fr"
                )
                "de" -> Tongue(
                    "de", region ?: "DE", "trailer deutsch",
                    dubbed = "deutsch|german|synchro", subtitled = "omu|untertitel|ov",
                    home = "deutschland|germany|austria"
                )
                "it" -> Tongue(
                    "it", region ?: "IT", "trailer italiano",
                    dubbed = "italiano|ita|doppiato", subtitled = "subs?|subita|sottotitoli|sottotitolato",
                    home = "italia|italy"
                )
                else -> null
            }
        }
    }
}
