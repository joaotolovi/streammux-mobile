package stream.streammux.app.title

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import stream.streammux.app.StreamMuxConfig

private val SmallBackdrop = Regex("(?<=image\\.tmdb\\.org/t/p/)w(780|1280)(?=/)")

/** TMDB makes a picture for screens of this size out of the original; the usual ones are too small to fill a page. */
internal fun sharpest(url: String): String = if (StreamMuxConfig.ENABLED) SmallBackdrop.replace(url, "w1920_and_h1080_bestv2") else url

/** Copies of the picture, each more out of focus and starting lower than the one before: no line shows where the blur begins. */
internal val FootBlurs: List<Pair<Dp, Float>> = if (StreamMuxConfig.ENABLED) listOf(3.dp to .46f, 9.dp to .62f) else emptyList()

/** Out of focus by [most], and see-through above [top], where the picture under it is still sharp. */
internal fun Modifier.footBlur(most: Dp, top: Float): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, .5f to Color.Black.copy(alpha = .5f), 1f to Color.Black, startY = size.height * top, endY = size.height * (top + .24f)),
            blendMode = BlendMode.DstIn,
        )
    }
    .blur(most)
