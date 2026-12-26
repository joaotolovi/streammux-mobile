package stream.streammux.app.title

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Titles of videos YouTube really gave for these searches. */
class TrailerChoiceTest {
    private val pt = Tongue.of("pt-BR")!!

    private fun judge(title: String, name: String, year: Int? = null, series: Boolean = false, tongue: Tongue = pt, seconds: Int = 140) =
        TrailerChoice.judge(Clip("x", title, seconds), listOf(name), year, series, tongue)

    @Test
    fun `a trailer of the title says how it is spoken`() {
        assertEquals(Voice.DUBBED, judge("Interestelar - Trailer Oficial 4 (dub) [HD]", "Interestelar", 2014)?.voice)
        assertEquals(Voice.DUBBED, judge("Missão: Impossível - O Acerto Final | Trailer Oficial | DUB | Paramount Pictures Brasil", "Missão: Impossível - O Acerto Final", 2025)?.voice)
        assertEquals(Voice.DUBBED, judge("Um Sonho de Liberdade - Trailer Dublado1995", "Um Sonho de Liberdade", 1994)?.voice)
        assertEquals(Voice.DUBBED, judge("Duna: Parte 2 l Trailer Oficial 3 Dublado", "Duna: Parte 2", 2024)?.voice)
        assertEquals(Voice.DUBBED, judge("Duna: Parte Um - Trailer 2 Dublado (4k)", "Duna", 2021)?.voice)
        assertEquals(Voice.DUBBED, judge("Blade Runner 2049 | Trailer Dublado | 5 de outubro nos cinemas", "Blade Runner 2049", 2017)?.voice)
        assertEquals(Voice.DUBBED_TEASER, judge("Os incríveis (2004) Teaser Dublado de 2003", "Os Incríveis", 2004)?.voice)
        assertEquals(Voice.DUBBED, judge("IT - A Coisa | Teaser Trailer | Dublado", "It: A Coisa", 2017)?.voice?.let { Voice.DUBBED })
        assertEquals(Voice.SUBTITLED, judge("Honey, Não! | Trailer Legendado", "Honey, Não!", 2025)?.voice)
        assertEquals(Voice.FAN_DUB, judge("INTERSTELLAR (2014) - TRAILER FAN-DUBLADO", "Interstellar", 2014)?.voice)
        assertEquals(Voice.UNSAID, judge("A Escada | Trailer Oficial | HBO Max", "A Escada", 2022, series = true)?.voice)
    }

    @Test
    fun `sequels and other titles are left out`() {
        listOf(
            "Duna: Parte 2 | Trailer Dublado", "Duna - Parte Três | Trailer Final Dublado", "DUNA 2 TRAILER OFICIAL DUBLADO 4K",
            "Duna Trailer 4K Dublado  #DunaParte2", "UHD 4K DUBLADO !! Duna Parte 03 Trailer Final"
        ).forEach { assertNull(it, judge(it, "Duna", 2021)) }
        assertNull(judge("Os Incríveis 2 | Trailer Dublado", "Os Incríveis", 2004))
        assertNull(judge("IT: Bem-Vindos À Derry | Trailer Dublado", "It: A Coisa", 2017))
        assertNull(judge("Corra Que A Polícia Vem Aí | Trailer Oficial Dublado", "Corra!", 2017))
        assertNull(judge("Corra, Baby, Corra 2024 Trailer Oficial Dublado", "Corra!", 2017))
        listOf("O Mundo Depois de Nós | Trailer | Dublado (Brasil) [4K]", "Nós Somos A Onda | Trailer da temporada 01 | Dublado", "Freaks - Um de Nós | Trailer | Dublado")
            .forEach { assertNull(it, judge(it, "Nós", 2019)) }
        assertNull(judge("Interestelar 2 (2026) - Trailer Teaser | Versão Conceito", "Interestelar", 2014))
    }

    @Test
    fun `scenes, reviews and whole films are left out`() {
        assertNull(judge("1917 | Cena | Correndo DUBLADO", "1917", 2019))
        assertNull(judge("Barbie | Trailer Oficial com Acessibilidade", "Barbie", 2023))
        assertNull(judge("Cooper Sonhando Com a Queda (DUBLADO 4K) Interestelar (2014)", "Interestelar", 2014))
        assertNull(judge("Duna // Filme Completo Dublado", "Duna", 2021, seconds = 8101))
        assertNull(judge("VALE A PENA? Série WeCrashed da Apple TV+? Trailer", "WeCrashed", 2022, series = true))
    }

    @Test
    fun `seasons are read, and a resolution or a year is not one`() {
        assertEquals(1, judge("WeCrashed 1ª Temporada  - Trailer Dublado 2022", "WeCrashed", 2022, series = true)?.season)
        assertEquals(2, judge("Ruptura - Temporada 2 - Trailer 1 Dublado (4K)", "Ruptura", 2022, series = true)?.season)
        assertEquals(9, judge("The Umbrella Academy - Temporada Final - Trailer 1 Dublado (HD)", "The Umbrella Academy", 2019, series = true)?.season)
        assertEquals(1, judge("Interestelar | Relançamento | Trailer Dublado | Hoje nos cinemas 4K", "Interestelar", 2014)?.season)
    }

    @Test
    fun `dubbed first, and what the studio sent before what a stranger did`() {
        fun clip(id: String, title: String, fourK: Boolean = false, verified: Boolean = false, listed: Boolean = false) =
            Clip(id, title, 140, fourK, verified, listed)
        val clips = listOf(
            clip("leg", "WeCrashed - Trailer Legendado", fourK = true),
            clip("s2", "WeCrashed Temporada 2 Trailer Dublado", fourK = true),
            clip("hd", "WeCrashed | Trailer Dublado", verified = true),
            clip("teaser", "WeCrashed | Teaser Dublado", fourK = true),
            clip("uhd", "WECRASHED - SERIES - TRAILER DUBLADO 2022", fourK = true),
            clip("tmdb", "Trailer Oficial Dublado", listed = true)
        )
        fun order(fourK: Boolean) = TrailerChoice.order(clips, listOf("WeCrashed"), 2022, true, pt, fourK).map { it.clip.id }
        assertEquals(listOf("tmdb", "hd", "uhd", "s2", "teaser", "leg"), order(fourK = true))
        assertEquals("tmdb", order(fourK = false).first())
    }

    @Test
    fun `a stranger's 4K does not pass before the studio's own`() {
        val clips = listOf(
            Clip("fan", "Como Treinar o Seu Dragão | Trailer Teaser Dublado 4K", 74, fourK = true, channel = "Diego"),
            Clip("teaser", "Como Treinar o Seu Dragão - Trailer Teaser Oficial Dublado | (Universal Pictures) - HD", 78, verified = true),
            Clip("larger", "Como Treinar o Seu Dragão | Trailer Dublado 4K", 142, fourK = true),
            Clip("full", "Como Treinar o Seu Dragão - Trailer 1 Oficial Dublado | (Universal Pictures) - HD", 142, verified = true)
        )
        fun order(clips: List<Clip>) = TrailerChoice.order(clips, listOf("Como Treinar o Seu Dragão"), 2025, false, pt, true).map { it.clip.id }
        assertEquals(listOf("full", "larger", "teaser", "fan"), order(clips))
        assertEquals("uhd", order(clips + Clip("uhd", "Como Treinar o Seu Dragão | Trailer Dublado", 142, fourK = true, verified = true)).first())
    }

    @Test
    fun `the other languages`() {
        val fr = Tongue.of("fr")!!
        val de = Tongue.of("de-DE")!!
        val it = Tongue.of("it")!!
        val es = Tongue.of("es-419")!!
        assertEquals(Voice.DUBBED, judge("Us - Bande-Annonce Officielle VF [Au cinéma le 20 mars]", "Us", 2019, tongue = fr)?.voice)
        assertEquals(Voice.SUBTITLED, judge("INTERSTELLAR - Bande Annonce Officielle (VOST)", "Interstellar", 2014, tongue = fr)?.voice)
        assertEquals(Voice.DUBBED, judge("Exklusiv: INTERSTELLAR Offizieller Trailer Deutsch German | 2014 Nolan [HD]", "Interstellar", 2014, tongue = de)?.voice)
        assertEquals(Voice.DUBBED, judge("Il Padrino (film 1972) TRAILER ITALIANO", "Il padrino", 1972, tongue = it)?.voice)
        assertEquals(Voice.DUBBED, judge("Duna: Parte Dos | Tráiler Oficial | Doblado", "Duna: Parte Dos", 2024, tongue = es)?.voice)
        assertNull(Tongue.of("en-US"))
        assertNull(Tongue.of("pt-PT"))
    }

    @Test
    fun `a page of results`() {
        val page = """<script>var ytInitialData = {"a":[{"videoRenderer":{"videoId":"abc","title":{"runs":[{"text":"Barbie "},{"text":"Trailer"}]},
            "lengthText":{"simpleText":"2:26"},"badges":[{"metadataBadgeRenderer":{"label":"4K"}}],"ownerBadges":[{}]}},{"b":null},
            {"videoRenderer":{"videoId":"def","title":{"simpleText":"Outro"},"lengthText":{"simpleText":"1:02:03"}}}]};</script><p>"""
        val clips = clipsOf(page)
        assertEquals(listOf("abc", "def"), clips.map { it.id })
        assertEquals(Clip("abc", "Barbie Trailer", 146, fourK = true, verified = true), clips[0])
        assertEquals(3723, clips[1].seconds)
        assertTrue(clipsOf("<html>nada</html>").isEmpty())
    }
}
