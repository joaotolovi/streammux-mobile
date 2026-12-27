package stream.streammux.app.title

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenTitleTest {
    private fun read(sent: String, heard: (String, String) -> Boolean) = EventReader(heard).let { reader -> sent.split("\n").all(reader::line) }

    @Test
    fun `the page asks the same question at another address`() {
        assertEquals(
            "https://api.example/stremio/u/p/open/series/tt1:1:4.json?preview=1&voice=main",
            OpenTitle.addressOf("https://api.example/stremio/u/p/stream/series/tt1:1:4.json", preview = true)
        )
        assertEquals("https://api.example/managed/a/b/open/movie/tt1.json", OpenTitle.addressOf("https://api.example/managed/a/b/stream/movie/tt1.json", preview = false))
        assertNull(OpenTitle.addressOf("https://api.example/stream", preview = true))
        assertEquals("https://api.example/open/movie/tt1.json?preview=1&voice=main&at=754", OpenTitle.addressOf("https://api.example/stream/movie/tt1.json", preview = true, atMs = 754_900L))
    }

    @Test
    fun `events are read one by one until it is enough`() {
        val sent = (": \n\nevent: preview\ndata: {\"url\":\"p\"}\n\n: \n\nevent: streams\ndata: {}\n\nevent: late\ndata: x\n\n")
        val heard = mutableListOf<Pair<String, String>>()
        read(sent) { event, data -> heard += event to data; event != "streams" }
        assertEquals(listOf("preview" to "{\"url\":\"p\"}", "streams" to "{}"), heard)
    }

    @Test
    fun `a connection that ends early ends the reading`() {
        val heard = mutableListOf<String>()
        read("event: preview\ndata: {}") { event, _ -> heard += event; true }
        assertEquals(emptyList<String>(), heard)
    }
}
