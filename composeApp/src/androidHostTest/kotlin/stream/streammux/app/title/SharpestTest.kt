package stream.streammux.app.title

import org.junit.Assert.assertEquals
import org.junit.Test

class SharpestTest {
    @Test
    fun `a small backdrop is asked for as wide as the screen`() {
        val full = "https://image.tmdb.org/t/p/w1920_and_h1080_bestv2/a.jpg"
        assertEquals(full, sharpest("https://image.tmdb.org/t/p/w1280/a.jpg"))
        assertEquals(full, sharpest("https://image.tmdb.org/t/p/w780/a.jpg"))
    }

    @Test
    fun `any other picture is left as it is`() = listOf(
        "https://image.tmdb.org/t/p/original/a.jpg", "https://image.tmdb.org/t/p/w500/a.jpg",
        "https://images.metahub.space/background/medium/tt1/img", "https://example.com/t/p/w1280/a.jpg"
    ).forEach { assertEquals(it, sharpest(it)) }
}
