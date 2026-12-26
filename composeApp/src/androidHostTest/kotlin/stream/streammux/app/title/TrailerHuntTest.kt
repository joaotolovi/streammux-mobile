package stream.streammux.app.title

import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val TrailerPlaybackSource.youtubeKey get() = videoUrl.removePrefix("v-")

class TrailerHuntTest {
    private val pt = Tongue.of("pt-BR")!!

    private class Video(val id: String, val voice: Voice, val lines: Int, val spoken: String? = null, val seconds: Int = 140, val captions: List<String> = emptyList())

    private fun best(own: List<Video>, original: List<Video> = emptyList(), ahead: Int? = null): Found? = runBlocking {
        fun pick(it: Video) = Pick(Clip(it.id, it.id, it.seconds), it.voice, 1, false)
        TrailerHunt(
            pt,
            hear = { clip ->
                (own + original).first { it.id == clip.id }.let {
                    Heard(
                        clip, TrailerPlaybackSource("v-${it.id}", "a-${it.id}", lines = it.lines, heard = it.captions), listOfNotNull(it.spoken)
                    )
                }
            },
            originals = { original.map(::pick) },
            shift = { _, _ -> ahead }
        ).best(own.map(::pick))
    }

    @Test
    fun `a sharp dub comes first, and one that is not dubbed does not count`() {
        val soft = Video("soft", Voice.DUBBED, 720, "pt")
        val liar = Video("liar", Voice.DUBBED, 2160, "en")
        val sharp = Video("sharp", Voice.DUBBED, 1080, "pt")
        assertEquals("sharp", best(listOf(soft, liar, sharp), listOf(Video("o", Voice.UNSAID, 2160, "en")), ahead = 0)?.source?.youtubeKey)
    }

    @Test
    fun `the sound of a soft dub goes over a sharp picture of the same cut`() {
        val dub = Video("dub", Voice.DUBBED, 360, "pt", seconds = 154)
        val picture = Video("o", Voice.UNSAID, 2160, "en", seconds = 155)
        val mixed = best(listOf(dub), listOf(picture), ahead = -81)!!
        assertEquals("v-o", mixed.source.videoUrl)
        assertEquals("a-dub" to -81L, splitAhead(mixed.source.audioUrl!!))
        // Another cut, or another length: the original goes with its own sound.
        assertEquals("a-o", best(listOf(dub), listOf(picture), ahead = null)?.source?.audioUrl)
        assertEquals("a-far", best(listOf(dub), listOf(Video("far", Voice.UNSAID, 2160, "en", seconds = 157)), ahead = 0)?.source?.audioUrl)
    }

    @Test
    fun `without a dub, subtitled, then the plain original`() {
        val plain = Video("plain", Voice.UNSAID, 2160, "en")
        assertEquals("leg", best(listOf(Video("leg", Voice.SUBTITLED, 1080, "en")), listOf(plain))?.source?.youtubeKey)
        assertEquals("plain", best(listOf(Video("leg", Voice.SUBTITLED, 480, "en")), listOf(plain))?.source?.youtubeKey)
    }

    @Test
    fun `a soft one only when nothing is sharp, and a stamp is no answer`() {
        assertEquals("dub", best(listOf(Video("dub", Voice.DUBBED, 720, "pt")), listOf(Video("o", Voice.UNSAID, 480, "en")))?.also { assertTrue(it.wanted) }?.source?.youtubeKey)
        assertEquals(false, best(listOf(Video("dub", Voice.DUBBED, 240, "pt")))?.wanted)
        assertNull(best(emptyList()))
    }

    @Test
    fun `an address keeps how far its sound is ahead`() {
        assertEquals("https://a/b?c=d" to 440L, splitAhead(soundAhead("https://a/b?c=d", 440)))
        assertEquals("https://a/b?c=d" to 0L, splitAhead("https://a/b?c=d"))
    }

    /** Music both have, and a voice of its own over it. */
    private fun sound(music: Int, voice: Int, late: Double = 0.0, seconds: Int = 120): FloatArray {
        val rate = 8000
        val beats = Random(music).let { r -> List(400) { r.nextDouble() * 140 to 2000 + r.nextInt(9000) } }.sortedBy { it.first }
        val words = Random(voice).let { r -> List(150) { r.nextDouble() * 140 to 1000 + r.nextInt(5000) } }.sortedBy { it.first }
        val samples = DoubleArray(rate * seconds)
        for ((all, shift) in listOf(beats to late, words to 0.0)) for ((at, loud) in all) for (i in 0 until rate / 6) {
            val k = ((at + shift) * rate).toInt() + i
            if (k in samples.indices) samples[k] += loud * (1 - i / (rate / 6.0)) * sin(2 * PI * 220 * i / rate)
        }
        return Loudness(rate, 1).apply { add(samples.size) { samples[it].toInt().coerceIn(-32768, 32767).toShort() } }.swells()
    }

    @Test
    fun `the same music under other voices is the same cut, and its delay is found`() {
        val dub = sound(music = 1, voice = 2)
        assertEquals(0.0, SameCut.shift(dub, sound(music = 1, voice = 3))!!.toDouble(), 15.0)
        assertEquals(440.0, SameCut.shift(dub, sound(music = 1, voice = 3, late = .44))!!.toDouble(), 15.0)
        assertEquals(-300.0, SameCut.shift(dub, sound(music = 1, voice = 3, late = -.3))!!.toDouble(), 15.0)
        assertNull(SameCut.shift(dub, sound(music = 4, voice = 3)))
    }

    @Test
    fun `a trailer published for the user's country counts under the original name, and its subtitles are in the picture`() {
        fun judge(title: String, channel: String) = TrailerChoice.judge(
            Clip("x", title, 145, channel = channel), listOf("His Dark Materials: Fronteiras do Universo"), 2019, true, pt, listOf("His Dark Materials")
        )?.voice
        assertEquals(Voice.SUBTITLED, judge("His Dark Materials - Trailer legendado  | HBO BRASIL", "HBO Brasil"))
        assertEquals(Voice.HOME, judge("His Dark Materials | Trailer Oficial HBO", "HBO Brasil"))
        assertNull(judge("His Dark Materials: Season 1 | Official Trailer | HBO", "HBO"))
        assertNull(judge("His Dark Materials | Trailer (HBO)", "HBO Latinoamérica"))
        val home = Video("home", Voice.HOME, 1080, "en")
        assertEquals("home", best(listOf(home), listOf(Video("o", Voice.UNSAID, 2160, "en")))?.source?.youtubeKey)
        assertEquals("leg", best(listOf(Video("leg", Voice.SUBTITLED, 1080, "en"), home))?.source?.youtubeKey)
    }

    @Test
    fun `a name is known however it is written, and a longer one is another title`() {
        fun judge(title: String, year: Int, own: List<String>, elsewhere: List<String> = emptyList(), channel: String = "") =
            TrailerChoice.judge(Clip("x", title, 140, channel = channel), own, year, false, pt, elsewhere + own.mapNotNull(TrailerChoice::subtitle))?.voice
        val dune = listOf("Duna: Parte Dois", "Duna 2")
        for (title in listOf("DUNA 2 TRAILER OFICIAL DUBLADO 4K", "Duna: Parte 2 | Trailer Dublado", "Duna Parte II - Trailer Dublado", "Dune Part Two | Trailer Dublado")) {
            assertEquals(title, Voice.DUBBED, judge(title, 2024, dune, listOf("Dune: Part Two")))
        }
        for (title in listOf("Duna: Parte Três | Trailer Final Dublado", "Duna | Trailer Dublado", "DUNA 3 Trailer 2 Dublado Oficial (2026)")) assertNull(title, judge(title, 2024, dune, listOf("Dune: Part Two")))
        val potter = listOf("Harry Potter e as Relíquias da Morte - Parte 1")
        assertEquals(Voice.DUBBED, judge("Harry Potter Relíquias da Morte Parte 1 - Trailer Dublado", 2010, potter))
        assertNull(judge("Harry Potter e as Relíquias da Morte - Parte 2 | Trailer Dublado", 2010, potter))
        val mission = listOf("Missão: Impossível - O Acerto Final")
        assertEquals(Voice.DUBBED, judge("Missão Impossível 8 - O Acerto Final | Trailer 2 Dublado", 2025, mission))
        assertNull(judge("Missão: Impossível | Trailer Dublado", 2025, mission))
        assertNull(judge("INTERSTELLAR - Trailer #3 Legendado Português", 2014, listOf("Interestelar"), listOf("Interstellar"), "WarnerBrosPortugal"))
        // One word of a name says little.
        assertNull(judge("Us Again 2019 Trailer Dublado", 2019, listOf("Nós"), listOf("Us")))
    }

    @Test
    fun `a film made again is not taken for the first one`() {
        fun judge(title: String, year: Int, published: Int?, rival: Int) = TrailerChoice.judge(
            Clip("x", title, 142, channel = "Walt Disney Studios BR", published = published),
            listOf("Moana: Um Mar de Aventuras"), year, false, pt, listOf("Moana"), listOf(rival)
        )?.voice
        assertNull(judge("Moana | Trailer Oficial Dublado", 2016, 2026, rival = 2026))
        assertEquals(Voice.DUBBED, judge("Moana | Trailer Oficial Dublado", 2026, 2026, rival = 2016))
        assertEquals(Voice.DUBBED, judge("Moana | Trailer Oficial Dublado", 2016, 2017, rival = 2026))
        assertNull(judge("Moana | Trailer Dublado", 2026, 2016, rival = 2016))
        assertEquals(Voice.DUBBED, judge("Moana (2016) | Trailer Dublado", 2016, 2026, rival = 2026))
        assertTrue(TrailerChoice.same("O Rei Leão", "Rei Leao") && !TrailerChoice.same("Mufasa: O Rei Leão", "O Rei Leão"))
    }

    @Test
    fun `a sound labelled in the user's language counts only if YouTube heard it`() {
        val labelled = Video("home", Voice.HOME, 1080, "pt-BR", captions = listOf("en", "es-US"))
        assertEquals("subtitled, unsaid", best(listOf(labelled))?.how)
        assertEquals("dubbed, unsaid", best(listOf(Video("home", Voice.HOME, 1080, "pt-BR", captions = listOf("pt"))))?.how)
    }

    @Test
    fun `originals leave out versions for others and copies made larger`() {
        fun originals(vararg titles: String) = TrailerChoice.originals(titles.map { Clip(it, it, 140, fourK = true) }, listOf("Spirited Away"), 2001, false, true).map { it.clip.title }
        assertEquals(
            listOf("Spirited Away - English Theatrical Trailer [4K] [35mm Film Scan]"),
            originals(
                "Spirited Away - U.S. Home Video Trailer (Upscaled HD) (2001)", "Spirited Away (2001) Trailer 3D SBS VR 4K",
                "Spirited Away Trailer Subtitulado Español", "Spirited Away - English Theatrical Trailer [4K] [35mm Film Scan]"
            )
        )
        assertNull(TrailerChoice.judge(Clip("x", "A Viagem de Chihiro (2001) - Trailer Oficial (Áudio PT-PT)", 140), listOf("A Viagem de Chihiro"), 2001, false, pt))
        assertEquals(Voice.FAN_DUB, TrailerChoice.judge(Clip("x", "A Viagem de Chihiro-Trailer(fanDUBLADO)", 169), listOf("A Viagem de Chihiro"), 2001, false, pt)?.voice)
        assertEquals(Voice.UNSAID, TrailerChoice.judge(Clip("x", "Spirited Away [2001] Theatrical Trailer [English Dub]", 169), listOf("Spirited Away"), 2001, false, pt)?.voice)
    }
}
