package stream.streammux.app.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The picture and sound of a light version. It is read once, so the same one goes from the title's
 * page to the full screen. Everything here is called on the main thread.
 */
internal expect class LightVideo(url: String) {
    val url: String
    /** How far into it the picture is. */
    val positionMs: Long
    /** Its first picture was drawn; Compose sees it change. */
    val pictureOut: Boolean
    /** It ended, or this device does not play it. */
    val over: Boolean
    val failed: Boolean

    fun playing(on: Boolean)
    fun volume(part: Float)
    fun release()
}

/** Draws [video]: all of it, or, when it does not [fit], filling the place. */
@Composable
internal expect fun LightPicture(video: LightVideo, fit: Boolean, modifier: Modifier)
