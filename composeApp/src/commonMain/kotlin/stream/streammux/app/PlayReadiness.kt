package stream.streammux.app

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.streams.StreamsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_play_waiting
import org.jetbrains.compose.resources.stringResource
import stream.streammux.app.title.BehindChoice
import stream.streammux.app.title.LightStart
import stream.streammux.app.title.OpenTitle

/** Play never stays locked: past this, a press opens the search's own screen. */
private const val LONGEST_WAIT_MS = 45_000L

/** The page first settles on which episode Play opens; then one search is enough. */
private const val SETTLE_MS = 300L

/**
 * StreamMux looks for the stream as soon as the title's page opens. Play shows that it is
 * looking and unlocks with the answer, so a press goes straight to the player.
 */
internal object PlayReadiness {
    /** The search the page on screen waits for. */
    private val searching = MutableStateFlow<String?>(null)

    /** The search whose answer the page on screen has. */
    var prepared by mutableStateOf<String?>(null)
        private set

    /**
     * Searches exactly as the press on Play would, so that press finds this answer.
     * [videoId] is null while the page does not yet know what Play opens.
     */
    @Composable
    fun Prepare(type: String, videoId: String?, parentMetaId: String, season: Int?, episode: Int?, stoppedAtMs: Long) {
        if (!StreamMuxConfig.ENABLED) return
        val active = LocalScreenActive.current
        DisposableEffect(active, videoId, BehindChoice.chosen) {
            if (active && videoId != null) OpenTitle.enter(parentMetaId, videoId, stoppedAtMs)
            onDispose { if (active && videoId != null) OpenTitle.leave(videoId) }
        }
        LaunchedEffect(active, type, videoId, season, episode) {
            if (!active || videoId == null) return@LaunchedEffect
            val token = StreamsRepository.requestToken(type, videoId, season, episode)
            searching.value = token
            prepared = null
            try {
                withTimeoutOrNull(LONGEST_WAIT_MS) {
                    delay(SETTLE_MS)
                    AddonRepository.initialize()
                    AddonRepository.awaitManifestsLoaded()
                    StreamsRepository.load(type, videoId, parentMetaId, season, episode)
                    val found = StreamsRepository.uiState.first { it.requestToken != token || !it.isAnyLoading }
                    // Nothing found yet: forget it, so that Play asks again instead of repeating the answer.
                    if (found.requestToken == token && !found.hasAnyStreams) StreamsRepository.clear()
                    else if (found.requestToken == token) {
                        prepared = token
                        OpenTitle.again(videoId)
                    }
                }
            } finally {
                searching.compareAndSet(token, null)
            }
        }
    }

    /** Whether the page on screen is still waiting for its stream. */
    @Composable
    fun isWaiting(): Boolean = StreamMuxConfig.ENABLED && LocalScreenActive.current &&
        searching.collectAsStateWithLifecycle().value != null &&
        // The light version is here, and Play starts with it.
        !(OpenTitle.preview.collectAsStateWithLifecycle().value != null && LightStart.possible())

    @Composable
    fun label(): String = stringResource(Res.string.smx_play_waiting)

    @Composable
    fun Searching(isTablet: Boolean) = CircularProgressIndicator(
        modifier = Modifier.size(if (isTablet) 20.dp else 18.dp),
        color = LocalContentColor.current,
        strokeWidth = 2.dp,
    )
}
