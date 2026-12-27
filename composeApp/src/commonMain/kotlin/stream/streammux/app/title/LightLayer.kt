package stream.streammux.app.title

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nuvio.app.core.ui.PlatformBackHandler
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_light_preparing
import org.jetbrains.compose.resources.stringResource

/** The light version over every screen, from the press on Play to the film. */
@Composable
internal fun LightLayer(onBack: () -> Unit, modifier: Modifier) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { LightStart.onScreen(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { LightStart.onScreen(true) }
    val video = LightStart.video?.takeIf { LightStart.covers } ?: return
    val leave = { LightStart.giveUp(); onBack() }
    PlatformBackHandler(enabled = true, onBack = leave)
    val keys = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(keys)
            .onPreviewKeyEvent { event ->
                val act = when (event.key) {
                    Key.Spacebar, Key.K, Key.MediaPlayPause -> LightStart::pauseOrGoOn
                    Key.Escape, Key.Backspace -> leave
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) act()
                true
            }
            .focusable()
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = LightStart::pauseOrGoOn),
    ) {
        LightPicture(video, fit = true, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
            if (LightStart.paused) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.Center).size(72.dp).clip(CircleShape).background(Veil).padding(12.dp), Color.White)
            }
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack, null,
                Modifier.align(Alignment.TopStart).size(44.dp).clip(CircleShape).background(Veil).clickable(onClick = leave).padding(10.dp),
                Color.White,
            )
            Row(
                Modifier.align(Alignment.BottomStart).clip(CircleShape).background(Veil).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), Color.White, strokeWidth = 2.dp)
                Text(stringResource(Res.string.smx_light_preparing), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val Veil = Color.Black.copy(alpha = 0.45f)

/** The light version [url] behind its title's page. */
@Composable
internal fun LightBehind(url: String, playWhenReady: Boolean, muted: Boolean, modifier: Modifier, onReady: () -> Unit, onEnded: () -> Unit) {
    val video = LightStart.behind(url)
    if (video == null || LightStart.covers) return
    LaunchedEffect(video, playWhenReady) { if (!LightStart.taken) video.playing(playWhenReady) }
    LaunchedEffect(video, muted) { if (!LightStart.taken) video.volume(if (muted) 0f else 1f) }
    LaunchedEffect(video, video.pictureOut) { if (video.pictureOut) onReady() }
    LaunchedEffect(video, video.over) { if (video.over) onEnded() }
    LightPicture(video, fit = false, modifier = modifier)
}
