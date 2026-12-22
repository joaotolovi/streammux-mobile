package stream.streammux.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_plan_missing_hint
import nuvio.composeapp.generated.resources.smx_plan_missing_managed
import org.jetbrains.compose.resources.stringResource

private const val ASK_AGAIN_MS = 20_000L

/** Without an active plan StreamMux answers a search with one link, to the account's page. */
object PlanState {
    /** [managed] accounts get their access from somebody else; [askAgain] repeats the refused search. */
    class Missing(val managed: Boolean, val askAgain: suspend () -> Unit)

    private val state = MutableStateFlow<Missing?>(null)
    val missing: StateFlow<Missing?> = state

    /** Learns from StreamMux's answer to [request] and takes the link to the account's page out of it. */
    fun hear(request: String, answer: List<StreamItem>, askAgain: suspend () -> Unit): List<StreamItem> {
        if (!StreamMux.serves(request)) return answer
        val offered = answer.filterNot { it.externalUrl?.contains("/account?upgrade=") == true }
        state.value = if (offered.size == answer.size) null else Missing("/managed/" in request, askAgain)
        return offered
    }

    /** Non-null while the account has no active plan. Back from the site with one, Play unlocks by itself. */
    @Composable
    fun missing(): Missing? {
        if (!StreamMuxConfig.ENABLED) return null
        val missing by state.collectAsStateWithLifecycle()
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val active = LocalScreenActive.current
        LaunchedEffect(lifecycle, active, missing != null) {
            if (!active || missing == null) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    try {
                        state.value?.askAgain?.invoke()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Throwable) {
                        // Without a connection the page stays as it is and asks again.
                    }
                    delay(ASK_AGAIN_MS)
                }
            }
        }
        return missing
    }

    /** What to do about it; for the account's owner, a tap opens the plan's page. */
    @Composable
    fun Hint(missing: Missing, modifier: Modifier = Modifier) {
        val uriHandler = LocalUriHandler.current
        Text(
            text = stringResource(if (missing.managed) Res.string.smx_plan_missing_managed else Res.string.smx_plan_missing_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            textDecoration = if (missing.managed) null else TextDecoration.Underline,
            modifier = modifier
                .fillMaxWidth()
                .clickable(enabled = !missing.managed) { runCatching { uriHandler.openUri(siteUrl("dashboard?section=account")) } }
                .padding(vertical = 12.dp),
        )
    }
}
