package stream.streammux.app.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import stream.streammux.app.StreamMux

/** What plays behind a title's page: a trailer, or the light version, which Play goes on with. */
@Composable
internal fun BehindSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    playWhenReady: Boolean,
    muted: Boolean,
    modifier: Modifier,
    onReady: () -> Unit,
    onEnded: () -> Unit,
    onError: () -> Unit,
) {
    if (StreamMux.serves(sourceUrl)) LightBehind(sourceUrl, playWhenReady, muted, modifier, onReady, onEnded)
    else HeroTrailerPlayerSurface(sourceUrl, sourceAudioUrl, playWhenReady, muted, modifier, onReady, onEnded, onError)
}
