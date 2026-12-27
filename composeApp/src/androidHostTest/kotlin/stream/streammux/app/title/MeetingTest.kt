package stream.streammux.app.title

import org.junit.Assert.assertEquals
import org.junit.Test
import stream.streammux.app.bufferMb

class MeetingTest {
    @Test
    fun `the film waits for the scene and for enough of itself`() {
        assertEquals(Meeting.Next.Wait, Meeting.next(scene = 10_000, at = 14_000, upTo = 40_000, seeks = 0))
        assertEquals(Meeting.Next.Wait, Meeting.next(scene = 13_970, at = 14_000, upTo = 18_000, seeks = 0))
        assertEquals(Meeting.Next.Now, Meeting.next(scene = 13_970, at = 14_000, upTo = 40_000, seeks = 0))
    }

    @Test
    fun `the film goes further on when the light version went past it`() {
        assertEquals(Meeting.Next.Seek(20_460), Meeting.next(scene = 20_000, at = 14_000, upTo = 40_000, seeks = 0))
        assertEquals(Meeting.Next.Wait, Meeting.next(scene = 20_000, at = 14_000, upTo = 22_000, seeks = 0))
        assertEquals(Meeting.Next.Seek(52_000), Meeting.next(scene = 43_000, at = 14_000, upTo = 44_000, seeks = 0))
        assertEquals(Meeting.Next.Now, Meeting.next(scene = 20_000, at = 14_000, upTo = 40_000, seeks = 4))
    }

    @Test
    fun `a phone with memory to spare holds more of a film`() {
        assertEquals(null, bufferMb(256))
        assertEquals(230L, bufferMb(512))
        assertEquals(256L, bufferMb(1024))
    }
}
