package stream.streammux.app.title

import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nuvio.app.features.player.PlatformPlaybackDataSourceFactory
import stream.streammux.app.StreamMux
import stream.streammux.app.deviceContext

@androidx.annotation.OptIn(UnstableApi::class)
internal actual class LightVideo actual constructor(actual val url: String) {
    private val context = checkNotNull(deviceContext)
    internal var shape by mutableFloatStateOf(16f / 9f)
        private set
    private var drawn by mutableStateOf(false)
    actual val pictureOut: Boolean get() = drawn
    private var ended by mutableStateOf(false)
    actual val over: Boolean get() = ended
    private var broken by mutableStateOf(false)
    actual val failed: Boolean get() = broken

    internal val player: ExoPlayer = ExoPlayer.Builder(
        context,
        // The film's sound, which many phones do not decode by themselves.
        DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
        DefaultMediaSourceFactory(PlatformPlaybackDataSourceFactory.create(context, StreamMux.headersFor(url), emptyMap(), false)),
    ).build().apply {
        addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { drawn = true }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) shape = size.width * size.pixelWidthHeightRatio / size.height
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended = true }
            override fun onPlayerError(error: PlaybackException) { fail() }
            override fun onTracksChanged(tracks: Tracks) {
                val sounds = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                if (sounds.isNotEmpty() && sounds.none { it.isSupported }) fail() // a silent film is worse than a wait
            }
        })
        setMediaItem(MediaItem.fromUri(url))
        volume = 0f
        prepare()
    }

    private fun fail() {
        broken = true
        ended = true
    }

    actual val positionMs: Long get() = player.currentPosition

    actual fun playing(on: Boolean) { player.playWhenReady = on }
    actual fun volume(part: Float) { player.volume = part }
    actual fun release() { player.release() }
}

@Composable
internal actual fun LightPicture(video: LightVideo, fit: Boolean, modifier: Modifier) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val wide = maxWidth / maxHeight > video.shape
        val byHeight = wide == fit
        val size = if (byHeight) Modifier.requiredSize(maxHeight * video.shape, maxHeight) else Modifier.requiredSize(maxWidth, maxWidth / video.shape)
        Box(size) {
            // The whole screen gets a surface of its own, with the film's colors; the page needs one that fades.
            if (fit) AndroidView(
                factory = { SurfaceView(it).apply { setZOrderMediaOverlay(true); video.player.setVideoSurfaceView(this) } },
                onRelease = { video.player.clearVideoSurfaceView(it) },
            ) else AndroidView(
                factory = { TextureView(it).apply { video.player.setVideoTextureView(this) } },
                onRelease = { video.player.clearVideoTextureView(it) },
            )
        }
    }
}
