package stream.streammux.app.title

import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Asks YouTube itself, so it only runs when told to: SMX_LIVE="name;original;year". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-rBR")
class LiveTrailerTest {
    @Test
    fun `finds a trailer in the user's language`() = runBlocking {
        val asked = System.getenv("SMX_LIVE")
        assumeTrue(asked != null)
        Locale.setDefault(Locale.forLanguageTag("pt-BR"))
        for (one in asked!!.split('|')) {
            val (name, original, year) = one.split(';')
            val began = System.currentTimeMillis()
            val found = findTrailer(WantedTrailer(original, year.toInt(), false, emptyList()) { Names(listOf(name), listOf(original)) })
            println("LIVE $name: ${System.currentTimeMillis() - began} ms, ${found?.lines} lines, ${found?.audioLanguage} ${found?.heard}, sound apart ${found?.audioUrl != null} ${found?.audioUrl?.substringAfterLast('#')?.take(20)}")
        }
    }
}
