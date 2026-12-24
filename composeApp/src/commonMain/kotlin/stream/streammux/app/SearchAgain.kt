package stream.streammux.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.delay

/** How often a title that brought nothing is searched again before anybody hears of it. */
internal object SearchAgain {
    private val afterFailure = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)
    private val afterNothing = longArrayOf(3_000L, 10_000L)

    /** The wait before the next search, null when there is none. [failed]: StreamMux did not answer, so it may be on its way back. */
    fun waitMs(attempt: Int, failed: Boolean): Long? = (if (failed) afterFailure else afterNothing).getOrNull(attempt)

    fun failed(state: StreamsUiState): Boolean = state.groups.any { it.error != null }

    /**
     * True while the title's stream is still looked for: the screen shows its loading picture
     * and never a list of sources. False once nothing came in every search, or without a plan.
     * [opened]: the stream was handed to a player; back from another app's, there is nothing to do here.
     */
    @Composable
    fun goesOn(state: StreamsUiState, request: String, opened: Boolean, leave: () -> Unit, again: () -> Unit): Boolean {
        if (!StreamMuxConfig.ENABLED) return false
        var stopped by remember { mutableStateOf(false) }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stopped = true }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            if (stopped && opened) leave()
            stopped = false
        }
        val noPlan = PlanState.missing() != null
        val now by rememberUpdatedState(state)
        var attempt by remember(request) { mutableIntStateOf(0) }
        var gaveUp by remember(request) { mutableStateOf(false) }
        val searching = state.requestToken != request || !state.autoPlayDecided || state.isAnyLoading
        val empty = !searching && !state.showDirectAutoPlayOverlay && state.autoPlayStream == null && !opened
        LaunchedEffect(empty, request) {
            if (!empty || gaveUp) return@LaunchedEffect
            val wait = waitMs(attempt, failed(now))
            if (wait == null) {
                gaveUp = true
                return@LaunchedEffect
            }
            delay(wait)
            attempt++
            again()
        }
        LaunchedEffect(searching) {
            // Asked again by hand.
            if (searching && gaveUp) {
                gaveUp = false
                attempt = 0
            }
        }
        return !gaveUp && !noPlan
    }
}
