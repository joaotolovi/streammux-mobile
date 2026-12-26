package stream.streammux.app.title

import java.util.Locale

internal actual fun spokenIn(said: String, reader: String, language: String?, country: String?, dubbed: String): String {
    val mine = Locale.forLanguageTag(reader)
    val spoken = languageNamed(said) ?: return said
    if (spoken.language == mine.language && isForeign(spoken.language, language, country)) return dubbed
    return spoken.getDisplayName(mine).replaceFirstChar { it.titlecase(mine) }
}

/** Only when it is known where the title comes from; "dubbed" is never a guess. */
private fun isForeign(spoken: String, language: String?, country: String?): Boolean {
    language?.trim()?.takeIf(String::isNotEmpty)?.let { return (languageNamed(it)?.language ?: it.lowercase().take(2)) != spoken }
    val from = country?.split(',', '/', '|')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
    if (from.isEmpty()) return false
    val home = Locale.getAvailableLocales().filter { it.language == spoken && it.country.length == 2 }
        .flatMap { listOf(it.country, it.getDisplayCountry(Locale.ENGLISH), it.getDisplayCountry(it)) }
    return from.none { name -> home.any { it.equals(name, ignoreCase = true) } }
}

private fun languageNamed(name: String): Locale? = when (name) {
    "Español Latino" -> Locale.forLanguageTag("es-419")
    "繁體中文" -> Locale.forLanguageTag("zh")
    else -> name.substringBefore(" (").trim().let { bare ->
        Locale.getISOLanguages().firstOrNull { code ->
            val locale = Locale.forLanguageTag(code)
            code.equals(bare, true) || locale.getDisplayLanguage(Locale.ENGLISH).equals(bare, true) || locale.getDisplayLanguage(locale).equals(bare, true)
        }?.let(Locale::forLanguageTag)
    }
}
