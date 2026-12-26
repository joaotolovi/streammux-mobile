package stream.streammux.app

import org.junit.Assert.assertEquals
import org.junit.Test
import stream.streammux.app.AfterSkip.Verdict

class AfterSkipTest {
    private val judge = AfterSkip.Judge()

    private fun seconds(vararg shown: Int, playing: Boolean = true, dropped: Int = 0) =
        shown.map { judge.second(playing, it, dropped) }.last()

    @Test
    fun `a picture that comes back is left alone`() {
        assertEquals(Verdict.UNSURE, seconds(0, 3))
        assertEquals(Verdict.FINE, seconds(24, 24, 24))
    }

    @Test
    fun `sound without picture for three seconds`() {
        assertEquals(Verdict.UNSURE, seconds(0, 0))
        assertEquals(Verdict.NO_PICTURE, seconds(0))
    }

    @Test
    fun `a few pictures a second, or more dropped than shown, is slow`() {
        assertEquals(Verdict.SLOW, seconds(0, 4, 5))
        assertEquals(Verdict.SLOW, AfterSkip.Judge().let { j -> (1..3).map { j.second(true, 10, 14) }.last() })
    }

    @Test
    fun `a film that is paused or loading says nothing`() {
        seconds(0, 0)
        assertEquals(Verdict.UNSURE, seconds(0, 0, 0, 0, playing = false))
        assertEquals(Verdict.UNSURE, seconds(0, 0))
    }
}
