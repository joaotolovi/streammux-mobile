package stream.streammux.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.addonTransportBaseUrl
import com.nuvio.app.features.addons.enabledAddons
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The network in use. [metered]: every byte of it may cost the viewer. */
internal data class Net(val name: String, val id: String, val metered: Boolean)

/**
 * How fast films arrive here, told to StreamMux with every search so that a film starts in a
 * source this network carries. Wi-Fi and mobile data are kept apart: a phone changes between them.
 */
internal object Speed {
    private const val WEEK_MS = 7 * 86_400_000L

    private fun wallMs() = kotlin.time.Clock.System.now().toEpochMilliseconds()

    private fun read(net: Net): Pair<Double, Long>? {
        val (mbps, at) = kept("speed_${net.name}")?.split('@')?.takeIf { it.size == 2 } ?: return null
        val age = wallMs() - (at.toLongOrNull() ?: return null)
        return mbps.toDoubleOrNull()?.takeIf { it > 0 && age in 0..WEEK_MS }?.let { it to age }
    }

    /** Mbps, null when nothing was measured lately on this kind of network. */
    fun known(net: Net): Double? = read(net)?.first

    fun ageMs(net: Net): Long? = read(net)?.second

    fun save(net: Net, mbps: Double) = keep("speed_${net.name}", "${tenth(mbps)}@${wallMs()}")

    fun tenth(mbps: Double) = (mbps.coerceAtMost(999.0) * 10).roundToInt() / 10.0
}

/** Keeps the speed right by the films that play. */
internal class Speedometer(private var kept: Double, private val save: (Double) -> Unit) {
    private val sure = ArrayDeque<Double>()
    private val brief = ArrayDeque<Double>()

    fun loaded(bytes: Long, tookMs: Long) {
        if (bytes <= 0 || tookMs <= 0) return
        val mbps = bytes * 8.0 / tookMs / 1_000
        if (tookMs >= LEAST_MS || bytes >= LEAST_BYTES) {
            if (sure.took(mbps) >= ENOUGH) keep(sure.usual())
        } else if (brief.took(mbps) >= ENOUGH && kept > 0 && brief.usual() > kept) {
            // Too short to tell how fast it is, but it is at least this fast.
            keep(brief.usual())
        }
    }

    /** A film was too heavy: this is what arrived of it. */
    fun stoppedAt(mbps: Double) {
        if (mbps <= 0) return
        sure.clear()
        brief.clear()
        keep(mbps)
    }

    private fun keep(mbps: Double) {
        if (abs(mbps - kept) <= kept * .05) return
        kept = Speed.tenth(mbps)
        save(kept)
    }

    private fun ArrayDeque<Double>.took(rate: Double): Int {
        addLast(rate)
        if (size > KEPT) removeFirst()
        return size
    }

    /** What most downloads come near to, whatever held some of them back. */
    private fun ArrayDeque<Double>.usual() = sorted()[((size - 1) * .75).toInt()]

    private companion object {
        const val KEPT = 10
        const val ENOUGH = 3
        /** A shorter download says how it starts, not how fast it goes. */
        const val LEAST_MS = 1_000L
        const val LEAST_BYTES = 8_000_000L
    }
}

/** Reads how fast a download comes once it is at speed. */
internal class RateMeter(private val mostBytes: Long) {
    private var first = -1L
    private var since = 0L
    private var last = 0L
    private var bytes = 0L
    private var all = 0L

    /** False once enough was seen. */
    fun took(count: Int, atMs: Long): Boolean {
        last = atMs
        all += count
        when {
            first < 0 -> { first = atMs; since = atMs }
            since == first && atMs - first >= RAMP_MS -> { since = atMs; bytes = 0 }
            else -> bytes += count
        }
        return atMs - first < TEST_MS && all < mostBytes
    }

    /** 0 when it says nothing. */
    val mbps: Double get() = if (last > since) bytes * 8.0 / (last - since) / 1_000 else 0.0

    private companion object {
        /** The connection takes this long to reach its speed. */
        const val RAMP_MS = 500L
        const val TEST_MS = 2_500L
    }
}

/** Measures this network when the app opens and when the network changes, before any film. */
internal object SpeedTest {
    private const val FRESH_MS = 30 * 60_000L
    /** Mobile data costs: once a day is enough, and films keep it right. */
    private const val METERED_FRESH_MS = 24 * 3_600_000L
    private const val METERED_BYTES = 6_000_000L
    private const val WHOLE_BYTES = 32_000_000L
    private const val FIRST_MS = 1_500L
    private const val SETTLED_MS = 6_000L
    private const val LONGEST_WAIT_MS = 8_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false
    private var running = false
    private var measured: Net? = null
    private var measuredAt = 0L

    /** Open while nothing is known of the network in use and its first test is not over. */
    private var first: CompletableDeferred<Unit>? = null

    /** Films and channels on the screen: they need the network, and films measure it. */
    private var showing = 0

    @Composable
    fun Quiet() = DisposableEffect(Unit) {
        showing++
        onDispose { showing-- }
    }

    /** The app came to the screen. */
    fun look() {
        if (!StreamMuxConfig.ENABLED) return
        scope.launch {
            if (!started) {
                started = true
                onNetworkChange { scope.launch { measure() } }
            }
            measure()
        }
    }

    private suspend fun measure() {
        val net = network() ?: return
        if (running || showing > 0 || isFresh(net)) return
        running = true
        val known = Speed.known(net) != null
        if (!known) first = CompletableDeferred()
        var again = false
        try {
            // The app is still drawing its first screen: a busy phone would look like a slow network.
            delay(if (known) SETTLED_MS else FIRST_MS)
            val address = AddonRepository.uiState
                .map { state -> state.addons.enabledAddons().map { it.manifestUrl }.firstOrNull(StreamMux::serves) }
                .first { it != null }!!
            if (showing == 0) {
                val mbps = download(addonTransportBaseUrl(address), if (net.metered) METERED_BYTES else WHOLE_BYTES)
                if (network() != net) again = true
                else if (mbps > 0) {
                    Speed.save(net, mbps)
                    measured = net
                    measuredAt = clockMs()
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // Not measured now: films measure it, and the next opening tries again.
        } finally {
            running = false
            first?.complete(Unit)
            first = null
        }
        if (again) measure()
    }

    private fun isFresh(net: Net): Boolean =
        if (net.metered) (Speed.ageMs(net) ?: Long.MAX_VALUE) < METERED_FRESH_MS
        else net == measured && clockMs() - measuredAt < FRESH_MS

    private suspend fun download(address: String, mostBytes: Long): Double {
        val answer = post("$address/speed-test", emptyMap(), 10_000L)
        if (answer.status != 200) return 0.0
        val said = Json.parseToJsonElement(answer.body).jsonObject
        val url = said["url"]?.jsonPrimitive?.content.orEmpty()
        if (!StreamMux.serves(url)) return 0.0
        val meter = RateMeter(mostBytes)
        withTimeoutOrNull(15_000L) { receive(url, mapOf("Authorization" to "Bearer ${said["ticket"]?.jsonPrimitive?.content}"), meter) }
        return meter.mbps
    }

    /** The first search on a network nobody measured waits for its test. Gives [request] back. */
    suspend fun before(request: String): String {
        if (StreamMux.serves(request)) first?.let { test -> withTimeoutOrNull(LONGEST_WAIT_MS) { test.await() } }
        return request
    }
}

/** A small note this device keeps between openings. */
internal expect fun kept(name: String): String?
internal expect fun keep(name: String, value: String)

/** Null without a network. */
internal expect fun network(): Net?
internal expect fun onNetworkChange(changed: () -> Unit)

/** Asks StreamMux, waiting at most [waitMs]; status 0 when nothing answered. */
internal expect suspend fun post(url: String, headers: Map<String, String>, waitMs: Long): Answer

/** Downloads [url] into [meter] until it has seen enough. */
internal expect suspend fun receive(url: String, headers: Map<String, String>, meter: RateMeter)
