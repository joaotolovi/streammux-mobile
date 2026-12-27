package stream.streammux.app.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The iPhone app has no player for it yet: StreamMux is not asked for one. */
internal actual class LightVideo actual constructor(actual val url: String) {
    actual val positionMs: Long = 0L
    actual val pictureOut: Boolean = false
    actual val over: Boolean = true
    actual val failed: Boolean = true

    actual fun playing(on: Boolean) = Unit
    actual fun volume(part: Float) = Unit
    actual fun release() = Unit
}

@Composable
internal actual fun LightPicture(video: LightVideo, fit: Boolean, modifier: Modifier) = Unit
