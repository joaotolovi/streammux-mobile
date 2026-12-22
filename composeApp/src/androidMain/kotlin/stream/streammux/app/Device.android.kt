package stream.streammux.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor

/** Set by the application before anything asks the network. */
internal var deviceContext: Context? = null

private val measured by lazy { measure() }

internal actual fun measuredPlayback(): Map<String, Boolean?> = measured

@Suppress("DEPRECATION")
private fun measure(): Map<String, Boolean?> {
    val display = runCatching {
        deviceContext?.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    }.getOrNull()
    val hdr = runCatching { display?.hdrCapabilities?.supportedHdrTypes }.getOrNull()
    val decoders = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
    }.getOrNull()
    return linkedMapOf(
        // What the phone plays, not what its screen shows: it scales a 4K picture down.
        "4k" to decoders?.decodes("video/hevc", 3840, 2160),
        "hdr" to hdr?.let { Display.HdrCapabilities.HDR_TYPE_HDR10 in it },
        "dv" to hdr?.let {
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in it && decoders?.any { d -> d.supports("video/dolby-vision") } == true
        },
        "hevc" to decoders?.decodes("video/hevc", 1920, 1080),
        "av1" to decoders?.decodes("video/av01", 1920, 1080),
        // The app brings its own decoders for these.
        "dd" to true, "ddp" to true, "truehd" to true, "dts" to true,
    )
}

private fun MediaCodecInfo.supports(type: String) = supportedTypes.any { it.equals(type, ignoreCase = true) }

/** Software decoders do not count: they drain the battery and drop frames in a film. */
private fun List<MediaCodecInfo>.decodes(type: String, width: Int, height: Int): Boolean = any { info ->
    val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isSoftwareOnly
        else info.name.startsWith("OMX.google.") || info.name.startsWith("c2.android.")
    !software && info.supports(type) && runCatching {
        info.getCapabilitiesForType(type).videoCapabilities?.isSizeSupported(width, height) == true
    }.getOrDefault(false)
}

/** Gives StreamMux its time to prepare a title; every other server keeps upstream's limits. */
internal val streamMuxPatience = Interceptor { chain ->
    val request = chain.request()
    if (!StreamMux.serves(request.url.toString())) chain.proceed(request)
    else chain.withReadTimeout(StreamMux.START_WAIT_MS.toInt(), TimeUnit.MILLISECONDS).proceed(request)
}
