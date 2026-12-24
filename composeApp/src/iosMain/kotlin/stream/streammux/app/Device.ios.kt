package stream.streammux.app

import com.nuvio.app.core.build.appUserAgent
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.eligibleForHDRPlayback
import platform.CoreMedia.kCMVideoCodecType_AV1
import platform.CoreMedia.kCMVideoCodecType_HEVC
import platform.Foundation.NSUserDefaults
import platform.VideoToolbox.VTIsHardwareDecodeSupported

@OptIn(ExperimentalForeignApi::class)
private val measured by lazy {
    linkedMapOf<String, Boolean?>(
        // Every device that decodes HEVC in hardware decodes it in 4K.
        "4k" to VTIsHardwareDecodeSupported(kCMVideoCodecType_HEVC),
        "hdr" to AVPlayer.eligibleForHDRPlayback,
        "hevc" to VTIsHardwareDecodeSupported(kCMVideoCodecType_HEVC),
        "av1" to VTIsHardwareDecodeSupported(kCMVideoCodecType_AV1),
        // The app's player decodes these itself.
        "dd" to true, "ddp" to true, "truehd" to true, "dts" to true,
    )
}

internal actual fun measuredPlayback(): Map<String, Boolean?> = measured

internal actual fun kept(name: String): String? = NSUserDefaults.standardUserDefaults.stringForKey("streammux_$name")

internal actual fun keep(name: String, value: String) = NSUserDefaults.standardUserDefaults.setObject(value, forKey = "streammux_$name")

/** iOS does not say cheaply which network is in use, so every one is treated as if it cost. */
internal actual fun network(): Net? = Net("any", "any", metered = true)

internal actual fun onNetworkChange(changed: () -> Unit) = Unit

private val client = HttpClient(Darwin) {
    install(HttpTimeout)
    expectSuccess = false
}

internal actual suspend fun post(url: String, headers: Map<String, String>, waitMs: Long): Answer = try {
    val answer = client.post(url) {
        header(HttpHeaders.UserAgent, appUserAgent)
        headers.forEach { (name, value) -> header(name, value) }
        timeout { requestTimeoutMillis = waitMs; socketTimeoutMillis = waitMs }
    }
    Answer(answer.status.value, answer.bodyAsText())
} catch (error: CancellationException) {
    throw error
} catch (_: Throwable) {
    Answer(0, "")
}

internal actual suspend fun receive(url: String, headers: Map<String, String>, meter: RateMeter) {
    client.prepareGet(url) {
        header(HttpHeaders.UserAgent, appUserAgent)
        headers.forEach { (name, value) -> header(name, value) }
        timeout { requestTimeoutMillis = 20_000L }
    }.execute { answer ->
        if (!answer.status.isSuccess()) return@execute
        val from = answer.bodyAsChannel()
        val block = ByteArray(64 * 1024)
        while (true) {
            val read = from.readAvailable(block)
            if (read < 0 || !meter.took(read, clockMs())) break
        }
    }
}
