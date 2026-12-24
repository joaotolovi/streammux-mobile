package stream.streammux.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.nuvio.app.features.addons.AddonHttpClientProvider
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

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

private val notes get() = deviceContext?.getSharedPreferences("streammux_device", Context.MODE_PRIVATE)

internal actual fun kept(name: String): String? = notes?.getString(name, null)

internal actual fun keep(name: String, value: String) {
    notes?.edit()?.putString(name, value)?.apply()
}

private val networks get() = deviceContext?.getSystemService(ConnectivityManager::class.java)

internal actual fun network(): Net? = runCatching {
    val manager = networks ?: return null
    val active = manager.activeNetwork ?: return null
    val mobile = manager.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    Net(if (mobile) "mobile" else "wifi", active.toString(), manager.isActiveNetworkMetered)
}.getOrNull()

internal actual fun onNetworkChange(changed: () -> Unit) {
    runCatching {
        networks?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed()
        })
    }
}

/** Null when nothing answered. */
private suspend fun <T> ask(request: Request.Builder, waitMs: Long, headers: Map<String, String>, read: (Response) -> T): T? =
    suspendCancellableCoroutine { waits ->
        headers.forEach { (name, value) -> request.header(name, value) }
        val call = AddonHttpClientProvider.get().newBuilder()
            .readTimeout(waitMs, TimeUnit.MILLISECONDS).callTimeout(waitMs, TimeUnit.MILLISECONDS).build().newCall(request.build())
        waits.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = waits.resume(null)
            override fun onResponse(call: Call, response: Response) = waits.resume(runCatching { response.use(read) }.getOrNull()).also { call.cancel() }
        })
    }

internal actual suspend fun post(url: String, headers: Map<String, String>, waitMs: Long): Answer =
    ask(Request.Builder().url(url).post(ByteArray(0).toRequestBody()), waitMs, headers) { Answer(it.code, it.body.string()) } ?: Answer(0, "")

internal actual suspend fun receive(url: String, headers: Map<String, String>, meter: RateMeter) {
    ask(Request.Builder().url(url).header("Cache-Control", "no-store"), 20_000L, headers) { answer ->
        val from = if (answer.isSuccessful) answer.body.byteStream() else return@ask
        val block = ByteArray(64 * 1024)
        while (true) {
            val read = from.read(block)
            if (read < 0 || !meter.took(read, clockMs())) break
        }
    }
}

/** Keeps what ExoPlayer knows of an error for [FilmKeeper]; the player's screen only hears its message. */
internal fun noteFilmError(link: String, error: PlaybackException) {
    val status = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
    FilmErrors.note(link, kindOf(error.errorCode, status), status)
}

internal fun kindOf(errorCode: Int, status: Int?): Retries.Kind = FilmErrors.kindOf(status) ?: when {
    errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> Retries.Kind.GONE
    errorCode in 2000..2999 || errorCode == PlaybackException.ERROR_CODE_TIMEOUT -> Retries.Kind.NETWORK
    else -> Retries.Kind.FORMAT
}

/** Hears how fast the pieces of [link]'s film arrive. */
internal fun filmLoads(link: String) = object : AnalyticsListener {
    override fun onLoadCompleted(time: AnalyticsListener.EventTime, load: LoadEventInfo, media: MediaLoadData) {
        if (media.dataType == C.DATA_TYPE_MEDIA && media.trackType != C.TRACK_TYPE_AUDIO && media.trackType != C.TRACK_TYPE_TEXT) {
            FilmLoads.arrived?.invoke(link, load.bytesLoaded, load.loadDurationMs)
        }
    }
}
