package stream.streammux.app.title

import com.nuvio.app.features.streams.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Test

class BadgesTest {
    private fun said(text: String) = badgesOf(
        StreamItem(description = text, addonName = "StreamMux", addonId = "s")
    )

    @Test
    fun `the badges are those of the picture and of the sound that play`() {
        assertEquals(
            listOf("4K", "Dolby Vision", "Dolby Atmos"),
            said("2024 • ★ 7.9\nVídeo: 2160p • WEB-DL • HEVC • HDR10 • DV • HDR+DV\nÁudio: Portuguese (Brazil) • Atmos • DD+ • 5.1")
        )
        assertEquals(listOf("4K", "HDR10+", "7.1"), said("Vídeo: 2160p • HDR10+ • HDR\nÁudio: English • TrueHD • 7.1"))
        assertEquals(listOf("HD", "5.1"), said("Vídeo: 1080p • WEB-DL\nÁudio: Portuguese (Brazil) • DD • 5.1"))
    }

    @Test
    fun `what is not known is not claimed`() {
        assertEquals(emptyList<String>(), said("Original audio."))
        assertEquals(emptyList<String>(), said("Vídeo: 480p • AVC\nÁudio: English • AAC • 2.0"))
    }

    private fun spoken(audio: String, language: String? = null, country: String? = null) =
        voiceOf(StreamItem(description = "Vídeo: 2160p\nÁudio: $audio", addonName = "StreamMux", addonId = "s"))!!
            .let { if (it == "Original") "Áudio original" else spokenIn(it, "pt-BR", language, country, "Dublado") }

    @Test
    fun `a foreign title in the reader's language is dubbed and a home one is not`() {
        assertEquals("Dublado", spoken("Português (+1) • DD+ • 5.1", language = "en"))
        assertEquals("Dublado", spoken("Português • AAC", country = "United States, Canada"))
        assertEquals("Português", spoken("Português • AAC", language = "pt", country = "US"))
        assertEquals("Português", spoken("Português • AAC", country = "Brazil"))
        assertEquals("Português", spoken("Português • AAC", country = "BR"))
        assertEquals("Português", spoken("Português • AAC"))
    }

    @Test
    fun `any other language is told by its name for the reader`() {
        assertEquals("Inglês", spoken("English • Atmos • 7.1", language = "en"))
        assertEquals("Coreano", spoken("한국어 (+2) • AAC"))
        assertEquals("Japonês", spoken("日本語"))
        assertEquals("Francês", spoken("Français • 5.1", language = "fr"))
        assertEquals("Áudio original", spoken("Original • DDP"))
    }
}
