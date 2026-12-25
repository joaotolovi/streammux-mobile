package stream.streammux.app

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SourceWatchTest {
    /** A film whose data comes at [fill] film seconds per second, one look a second. */
    private class Film(var fill: Double, var heldMs: Double, var link: String = "a", val holdsAtMost: Double = 45_000.0, val durationMs: Long = 7_200_000L) {
        val watch = SourceWatch()
        var clock = 1_000_000L
        var position = 600_000.0
        var loading = true
        var wanted = true

        fun second(): Boolean {
            clock += 1_000L
            if (heldMs >= holdsAtMost) loading = false
            if (heldMs <= 15_000.0) loading = true
            if (loading) heldMs += fill * 1_000.0
            val waiting = wanted && heldMs < 1_000.0
            if (wanted && !waiting) { position += 1_000.0; heldMs -= 1_000.0 }
            return watch.look(SourceWatch.Look(clock, link, wanted, position.toLong(), heldMs.toLong(), loading, waiting, durationMs))
        }

        /** Seconds until the watch worries, null when it does not within [most]. */
        fun worriesAfter(most: Int): Int? = (1..most).firstOrNull { second() }
    }

    @Test
    fun `a film that arrives faster than it plays is left alone`() {
        assertNull(Film(fill = 1.3, heldMs = 3_000.0).worriesAfter(600))
        assertNull(Film(fill = 4.0, heldMs = 20_000.0).worriesAfter(600))
    }

    @Test
    fun `a slow network is seen while the TV still has film to show`() {
        for (fill in listOf(.3, .5, .8, .9)) {
            val film = Film(fill, heldMs = 40_000.0)
            assertNotNull("fill $fill", film.worriesAfter(600))
            assertTrue("fill $fill left ${film.heldMs}", film.heldMs >= 2_500)
            assertEquals(fill, film.watch.fill!!, .06)
        }
    }

    @Test
    fun `barely short is not worth a change until the end is near`() {
        val film = Film(fill = .93, heldMs = 45_000.0, holdsAtMost = 60_000.0)
        val after = film.worriesAfter(3_000)
        assertNotNull(after)
        assertTrue("${film.heldMs}", film.heldMs < 4_000)
    }

    @Test
    fun `a stop is trouble after a few seconds and a jump after more`() {
        val film = Film(fill = 2.0, heldMs = 30_000.0)
        repeat(30) { assertFalse(film.second()) }
        film.fill = 0.0
        film.heldMs = 0.0
        assertEquals(5, film.worriesAfter(60))

        val jumped = Film(fill = 2.0, heldMs = 30_000.0)
        repeat(30) { jumped.second() }
        jumped.position += 900_000.0
        jumped.heldMs = 0.0
        jumped.fill = 0.0
        assertEquals(16, jumped.worriesAfter(60))
    }

    /** The picture stands still for two seconds, and what comes next is plenty. */
    private fun Film.hiccup(): Boolean {
        heldMs = 0.0
        fill = 0.0
        val worried = listOf(second(), second())
        heldMs = 30_000.0
        fill = 2.0
        return worried.any { it }
    }

    @Test
    fun `short stops that keep coming back are trouble`() {
        val film = Film(fill = 2.0, heldMs = 30_000.0)
        repeat(30) { assertFalse(film.second()) }
        assertFalse(film.hiccup())
        repeat(30) { assertFalse(film.second()) }
        assertFalse(film.hiccup())
        repeat(30) { assertFalse(film.second()) }
        assertTrue(film.hiccup())
        assertEquals(Why.SOURCE, film.watch.need(Facts(17.0, 0, .5, ""))!!.why)

        val rare = Film(fill = 2.0, heldMs = 30_000.0)
        repeat(6) {
            repeat(70) { assertFalse(rare.second()) }
            assertFalse(rare.hiccup())
        }
    }

    @Test
    fun `jumping around is not trouble`() {
        val film = Film(fill = 2.0, heldMs = 30_000.0)
        repeat(30) { film.second() }
        repeat(5) {
            film.position += 300_000.0
            assertFalse(film.hiccup())
            repeat(5) { assertFalse(film.second()) }
        }
    }

    @Test
    fun `nothing is wrong with a paused film or its last minutes`() {
        val paused = Film(fill = 0.0, heldMs = 500.0).apply { wanted = false }
        assertNull(paused.worriesAfter(120))
        val ending = Film(fill = 0.0, heldMs = 20_000.0, durationMs = 620_000L)
        assertNull(ending.worriesAfter(18))
    }

    @Test
    fun `who is to blame decides what is asked for`() {
        fun slow() = Film(fill = .5, heldMs = 30_000.0).also { assertNotNull(it.worriesAfter(120)) }.watch
        val network = slow().need(Facts(mbps = 60.0, aheadMs = 40_000, speed = 3.0, lost = ""))!!
        assertEquals(Why.SLOW, network.why)
        assertEquals(24.0, network.maxMbps.toDouble(), 3.0)
        assertEquals(Why.SOURCE, slow().need(Facts(60.0, 500, .6, ""))!!.why)
        assertEquals(Why.SOURCE, slow().need(Facts(60.0, 90_000, 3.0, "session ended"))!!.why)
        assertNull(slow().need(Facts(60.0, 2_000, 3.0, "")))
    }

    @Test
    fun `an answer of an older StreamMux says nothing of the source`() {
        assertNull(Facts.of(""))
        Facts.of("""{"mbps":62.5,"aheadMs":31000,"speed":1.4}""")!!.let {
            assertEquals(62.5, it.mbps, 0.0)
            assertEquals("", it.lost)
        }
    }

    @Test
    fun `an error is tried in other ways before it is shown`() {
        fun steps(kind: Retries.Kind, everyMs: Long = 1_000L) = Retries().let { r -> generateSequence(1_000L) { it + everyMs }.map { r.next(kind, it) }.takeWhile { it != Retries.Step.GiveUp }.take(500).toList() }
        assertEquals(Retries.Step.Again(500L), steps(Retries.Kind.FORMAT).first())
        assertEquals(2, steps(Retries.Kind.FORMAT).count { it == Retries.Step.Other(Why.FORMAT) })
        assertTrue(steps(Retries.Kind.GONE).any { it is Retries.Step.Anew })
        assertTrue(steps(Retries.Kind.SERVER).contains(Retries.Step.Other(Why.SOURCE)))
        // A restart of the server or of the router fits in it.
        assertEquals(18, steps(Retries.Kind.NETWORK, everyMs = 10_000L).size)

        val tries = Retries()
        repeat(9) { tries.next(Retries.Kind.FORMAT, 1_000L) }
        assertEquals(Retries.Step.GiveUp, tries.next(Retries.Kind.FORMAT, 1_000L))
        tries.forget()
        assertEquals(Retries.Step.Again(500L), tries.next(Retries.Kind.FORMAT, 900_000L))
    }

    @Test
    fun `errors are told apart by what cures them`() {
        assertEquals(Retries.Kind.SERVER, kindOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 502))
        assertEquals(Retries.Kind.GONE, kindOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404))
        assertEquals(Retries.Kind.NETWORK, kindOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertEquals(Retries.Kind.FORMAT, kindOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, null))
        assertEquals(Retries.Kind.FORMAT, kindOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, null))
    }

    @Test
    fun `a title that brings nothing is searched again, longer when StreamMux did not answer`() {
        fun total(failed: Boolean) = generateSequence(0) { it + 1 }.map { SearchAgain.waitMs(it, failed) }.takeWhile { it != null }.sumOf { it!! }
        assertTrue(total(failed = true) >= 60_000L)
        assertTrue(total(failed = false) in 5_000L..20_000L)
    }

    @Test
    fun `the next link is asked for beside the one that plays`() {
        assumeTrue(StreamMuxConfig.ENABLED)
        assertEquals(
            "https://api.example/mux/abc/another?r=1&s=x&why=slow&at=2530&max=25",
            PlayLinks.another("https://api.example/mux/abc/playlist.m3u8?r=1", "x", Need(Why.SLOW, 25), 2530)
        )
        assertEquals("https://api.example/mux/abc/close?s=x", PlayLinks.close("https://api.example/mux/abc/playlist.m3u8", "x"))
        for (other in listOf("https://api.example/live/abc/playlist.m3u8", "https://api.example/mux/abc/0.ts", "file:///mux/abc/playlist.m3u8", "")) {
            assertFalse(other, PlayLinks.isPlay(other))
        }
    }

    @Test
    fun `StreamMux hears at once what changes and otherwise every few seconds`() {
        val talk = Talk()
        fun said(link: String?, says: Says, at: Long) = talk.next(link?.let { it to says }, at).map { it.link to it.says }
        assertEquals(listOf("a" to Says.PLAYING), said("a", Says.PLAYING, 1_000))
        assertTrue(said("a", Says.PLAYING, 5_000).isEmpty())
        assertEquals(listOf("a" to Says.PAUSED), said("a", Says.PAUSED, 5_500))
        assertEquals(listOf("a" to Says.PAUSED), said("a", Says.PAUSED, 15_500))
        assertEquals(listOf("a" to null, "b" to Says.PLAYING), said("b", Says.PLAYING, 16_000))
        assertEquals(listOf("b" to null), said(null, Says.PLAYING, 16_500))
    }

    @Test
    fun `an engine that only tells in words is still understood`() {
        assertEquals(Retries.Kind.GONE, FilmErrors.take("a", "HTTP error 404 Not Found").kind)
        assertEquals(Retries.Kind.SERVER, FilmErrors.take("a", "loading failed").kind)
        FilmErrors.note("a", Retries.Kind.FORMAT, null)
        assertEquals(Retries.Kind.FORMAT, FilmErrors.take("a", "x").kind)
        FilmErrors.note("a", Retries.Kind.FORMAT, null)
        assertEquals(Retries.Kind.SERVER, FilmErrors.take("b", "x").kind)
    }

    @Test
    fun `the speed of the films is kept for the next search`() {
        val kept = mutableListOf<Double>()
        Speedometer(0.0) { kept += it }.run { listOf(5_000L, 5_200L, 9_000L, 5_100L, 4_900L).forEach { loaded(21_000_000L, it) } }
        assertEquals(33.6, kept.last(), 1.5)
        Speedometer(0.0) { kept += it }.stoppedAt(20.0)
        assertEquals(20.0, kept.last(), 0.0)
        // A light film hardly shows what a network can do: it only ever raises what is known.
        val light = mutableListOf<Double>()
        Speedometer(0.0) { light += it }.run { repeat(5) { loaded(1_500_000L, 300L) } }
        assertTrue(light.isEmpty())
        Speedometer(20.0) { light += it }.run { repeat(5) { loaded(1_500_000L, 300L) } }
        assertEquals(listOf(40.0), light)
    }

    @Test
    fun `the network is measured before any film`() {
        // 64 KiB every 16 ms is 33 Mbps, after a start six times slower.
        fun measure(most: Long, everyMs: Long = 16): Pair<Double, Long> {
            val meter = RateMeter(most)
            var now = 1_000L
            var blocks = 0L
            do now += if (blocks++ < 5) 100 else everyMs while (meter.took(65_536, now))
            return meter.mbps to blocks * 65_536
        }
        assertEquals(32.8, measure(32_000_000L).first, .5)
        // Mobile data: far fewer bytes, nearly the same answer.
        val (mbps, bytes) = measure(6_000_000L)
        assertEquals(32.8, mbps, 1.0)
        assertTrue("$bytes", bytes <= 6_100_000L)
        assertEquals(0.0, RateMeter(6_000_000L).mbps, 0.0)
    }
}
