package stream.streammux.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.intl.Locale
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.network.ServerCapabilities
import com.nuvio.app.core.network.ServerConfiguration
import com.nuvio.app.core.sync.SyncClientIdentity
import com.nuvio.app.core.auth.currentDeviceClientMetadata
import com.nuvio.app.core.ui.ThemeColorPalette
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.settings.SettingsPage
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.isIos
import io.ktor.http.Url

/**
 * What StreamMux changes in Nuvio Mobile. Upstream files call in here with one line each,
 * and every answer is upstream's own unless [StreamMuxConfig.ENABLED].
 */
internal object StreamMux {
    /**
     * StreamMux opens and compares the title's sources before the first byte: most starts take
     * seconds, a hard title up to three minutes. The player waits that long for it.
     */
    const val START_WAIT_MS = 200_000L

    private val system = if (isIos) "iOS" else "Android"

    /** How the app and its player introduce themselves; null in upstream's editions. */
    val appAgent: String? = "StreamMuxMobile/${AppVersionConfig.VERSION_NAME} ($system)".takeIf { StreamMuxConfig.ENABLED }

    /** Whether this system's player shows a piece of the film behind its page. */
    val showsPreview = !isIos

    /** A trailer with more lines is lost on this screen, and heavy. */
    const val TRAILER_LINES = 1080

    /** Where new versions are announced, in GitHub's format and in the phone's language; null in upstream's editions. */
    val updates: String? get() = if (!StreamMuxConfig.ENABLED) null else
        StreamMuxConfig.LINK_URL.substringBeforeLast('/') + "/updates/${Locale.current.language.ifBlank { "en" }}/repos/streammux/phone/"

    private val address by lazy { runCatching { Url(StreamMuxConfig.API_URL) }.getOrNull() }

    /** Whether [url] is StreamMux's own, by host and port. */
    fun serves(url: String): Boolean = StreamMuxConfig.ENABLED && runCatching { Url(url.trim()) }.getOrNull()
        ?.let { it.host == address?.host && it.port == address?.port } == true

    /** The account server: StreamMux itself speaks the app's sync protocol. */
    fun server(): ServerConfiguration? = if (!StreamMuxConfig.ENABLED) null else ServerConfiguration(
        backendUrl = StreamMuxConfig.API_URL.trimEnd('/'),
        publishableKey = "streammux-mobile",
        capabilities = ServerCapabilities(emailPasswordAuth = true, tvLogin = true, watchParty = false),
        isCustom = false,
    )

    /**
     * Tells StreamMux, and only StreamMux, which phone asks and what it was measured to play.
     * What could not be measured is left out: StreamMux then keeps what it knows.
     */
    fun headersFor(url: String): Map<String, String> = if (!serves(url)) emptyMap() else mapOf(
        "X-StreamMux-Device" to SyncClientIdentity.currentClientId(),
        "X-StreamMux-Device-Name" to headerText(currentDeviceClientMetadata().deviceName),
        "X-StreamMux-Plays" to describe(measuredPlayback()),
    ) + listOfNotNull(network()?.let(Speed::known)?.let { "X-StreamMux-Speed" to it.toString() })

    /** The iOS player takes its headers per title; elsewhere the name is the player's default. */
    fun playerHeaders(url: String, headers: Map<String, String>): Map<String, String> =
        if (serves(url)) headers + ("User-Agent" to appAgent.orEmpty()) else headers

    fun describe(abilities: Map<String, Boolean?>): String =
        abilities.mapNotNull { (name, plays) -> plays?.let { "$name=${if (it) 1 else 0}" } }.joinToString(",")

    /** Header values carry ASCII only. */
    fun headerText(value: String): String =
        value.filter { it in ' '..'~' }.trim().take(80).ifBlank { "$system phone" }

    /** StreamMux already chose the best stream when it answers: its first stream plays. */
    fun playback(settings: PlayerSettingsUiState): PlayerSettingsUiState =
        if (!StreamMuxConfig.ENABLED) settings else settings.copy(
            streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM,
            streamAutoPlaySource = StreamAutoPlaySource.ALL_SOURCES,
            streamAutoPlayTimeoutSeconds = 1,
            streamAutoPlayFallbackOnFailure = false,
            // A StreamMux link belongs to one viewing; asking again is instant.
            streamReuseLastLinkEnabled = false,
            streamAutoPlayReuseBingeGroup = false,
            preloadNextEpisodeSources = true,
        )

    private val settingsPages = setOf(
        SettingsPage.Root, SettingsPage.Account, SettingsPage.Appearance, SettingsPage.Layout,
        SettingsPage.Homescreen, SettingsPage.MetaScreen, SettingsPage.ContinueWatching, SettingsPage.PosterCustomization,
        SettingsPage.Playback, SettingsPage.PlaybackPlayer, SettingsPage.PlaybackAudio, SettingsPage.PlaybackSubtitles,
        SettingsPage.PlaybackUpNext, SettingsPage.PlaybackSkipSegments, SettingsPage.PlaybackInterface,
        SettingsPage.Notifications, SettingsPage.About, SettingsPage.LicensesAttributions,
    )

    /** Sources, add-ons and services are set up in the StreamMux account, not on the phone. */
    fun showsSettings(page: SettingsPage): Boolean = !StreamMuxConfig.ENABLED || page in settingsPages

    /** The colors of StreamMux's DESIGN.md, in the place of upstream's default theme. */
    val palette = ThemeColorPalette(
        secondary = Color(0xFF7867FF),
        secondaryVariant = Color(0xFF5B43FF),
        nativeAccentHex = "#7867FF",
        focusRing = Color(0xFF7867FF),
        focusBackground = Color(0xFF1B1640),
        background = Color(0xFF050506),
        backgroundElevated = Color(0xFF111116),
        backgroundCard = Color(0xFF16161C),
    )
}

/** What this device decodes and shows. Null means "could not be read". */
internal expect fun measuredPlayback(): Map<String, Boolean?>
