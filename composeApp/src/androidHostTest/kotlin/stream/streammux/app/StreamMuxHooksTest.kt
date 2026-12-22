package stream.streammux.app

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.appUserAgent
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.ThemeColors
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.MpvStartupWatchdogPolicy
import com.nuvio.app.features.player.PlayerPlaybackNetworking
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.settings.SettingsCategory
import com.nuvio.app.features.settings.SettingsPage
import com.nuvio.app.features.settings.visiblePlaybackSections
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before

/** Run with -Pnuvio.android.distribution=streammux: an upstream update that moves a hook shows here. */
class StreamMuxHooksTest {
    private val ours = "${StreamMuxConfig.API_URL}/stremio/x/manifest.json"

    @Before
    fun onlyInOurEdition() = assumeTrue(StreamMuxConfig.ENABLED)

    @Test
    fun onlyStreamMuxHearsAboutTheDevice() {
        assertTrue(StreamMux.serves(ours))
        for (other in listOf("https://example.com/", "http://${StreamMuxConfig.API_URL.substringAfter("://")}:81/", "not a url", "")) {
            assertFalse(StreamMux.serves(other), other)
            assertTrue(StreamMux.headersFor(other).isEmpty(), other)
        }
    }

    @Test
    fun unmeasuredAbilitiesAreLeftOut() {
        assertEquals("4k=0,hevc=1", StreamMux.describe(linkedMapOf("4k" to false, "hdr" to null, "hevc" to true)))
        assertEquals("Zos phone", StreamMux.headerText(" Zoë's phone\n".replace("ë", "").replace("'", "")))
        assertTrue(StreamMux.headerText("日本").isNotBlank())
    }

    @Test
    fun theAppAndItsPlayerSayWhoTheyAre() {
        assertTrue(appUserAgent.startsWith("StreamMuxMobile/") && "Android" in appUserAgent)
        assertEquals(appUserAgent, PlayerPlaybackNetworking.DEFAULT_USER_AGENT)
    }

    @Test
    fun theFirstStreamPlaysAndAStartMayTakeMinutes() {
        val settings = StreamMux.playback(PlayerSettingsUiState())
        assertEquals(StreamAutoPlayMode.FIRST_STREAM, settings.streamAutoPlayMode)
        assertFalse(settings.streamReuseLastLinkEnabled || settings.streamAutoPlayFallbackOnFailure)
        val patient = MpvStartupWatchdogPolicy.limitsFor(ours, usenetSession = false)
        assertTrue(patient != MpvStartupWatchdogPolicy.limitsFor("https://example.com/a.mkv", usenetSession = false))
        assertTrue(StreamMux.START_WAIT_MS > 180_000L)
    }

    @Test
    fun nothingToSetUpInTheApp() {
        for (page in listOf(SettingsPage.Addons, SettingsPage.Integrations, SettingsPage.Streams, SettingsPage.PlaybackStreamSelection)) {
            assertFalse(StreamMux.showsSettings(page), page.name)
        }
        assertFalse(SettingsCategory.Services in settingsGroups)
        assertTrue(visiblePlaybackSections(false, AndroidPlaybackEngine.entries.first(), true).all { StreamMux.showsSettings(it.page) })
        assertFalse(AppFeaturePolicy.p2pEnabled || AppFeaturePolicy.usenetEnabled || AppFeaturePolicy.pluginsEnabled)
    }

    @Test
    fun ourServerAndColors() {
        assertEquals(StreamMuxConfig.API_URL, ServerConfigurationRepository.active.value.backendUrl)
        assertEquals(StreamMux.palette, ThemeColors.getColorPalette(AppTheme.WHITE))
    }

    @Test
    fun withoutAPlanTheSearchSaysSoAndOffersNothing() {
        val refusal = StreamParser.parse(
            """{"streams":[{"name":"StreamMux","externalUrl":"${StreamMuxConfig.API_URL}/account?upgrade=1"}]}""", "StreamMux", "smx",
        )
        val film = StreamParser.parse("""{"streams":[{"url":"${StreamMuxConfig.API_URL}/mux/1/playlist.m3u8"}]}""", "StreamMux", "smx")

        assertEquals(refusal, PlanState.hear("https://example.com/stream/movie/tt1.json", refusal) {})
        assertNull(PlanState.missing.value)

        assertTrue(PlanState.hear("${StreamMuxConfig.API_URL}/stremio/a/b/stream/movie/tt1.json", refusal) {}.isEmpty())
        assertEquals(false, PlanState.missing.value?.managed)
        PlanState.hear("${StreamMuxConfig.API_URL}/managed/a/b/stream/movie/tt1.json", refusal) {}
        assertEquals(true, PlanState.missing.value?.managed)

        assertEquals(film, PlanState.hear("${StreamMuxConfig.API_URL}/stremio/a/b/stream/movie/tt1.json", film) {})
        assertNull(PlanState.missing.value)
    }
}
