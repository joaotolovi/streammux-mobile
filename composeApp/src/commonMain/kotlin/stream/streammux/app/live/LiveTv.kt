package stream.streammux.app.live

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.streams.BingeGroupCacheStorage
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import stream.streammux.app.StreamMux
import stream.streammux.app.StreamMuxConfig

internal fun nowSeconds(): Long = Clock.System.now().epochSeconds

/** A time of day the way this phone writes it. */
internal expect fun timeOfDay(seconds: Long): String

/** The account's channels. They are asked for when the app opens, so the tab is ready before it is touched. */
internal object LiveTv {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asking = Mutex()
    private var following = false
    private var account: String? = null
    private var askedAt = 0L

    private val _lineup = MutableStateFlow<LiveLineup?>(null)
    val lineup: StateFlow<LiveLineup?> = _lineup
    private val _timetable = MutableStateFlow<Map<Int, List<LiveShow>>>(emptyMap())
    val timetable: StateFlow<Map<Int, List<LiveShow>>> = _timetable
    private val _favorites = MutableStateFlow(emptyList<Int>())
    val favorites: StateFlow<List<Int>> = _favorites
    private val _recent = MutableStateFlow(emptyList<Int>())
    val recent: StateFlow<List<Int>> = _recent

    /** The channel fills the screen: the app's menu makes room for it. */
    val fullscreen = MutableStateFlow(false)

    fun follow() {
        if (!StreamMuxConfig.ENABLED || following) return
        following = true
        scope.launch {
            AddonRepository.uiState
                .map { state -> state.addons.firstOrNull { it.enabled && StreamMux.serves(it.manifestUrl) }?.manifestUrl?.substringBefore("/manifest.json") }
                .distinctUntilChanged()
                .collect { address ->
                    account = address
                    askedAt = 0
                    _lineup.value = null
                    _timetable.value = emptyMap()
                    _favorites.value = kept(FAVORITES)
                    _recent.value = kept(RECENT)
                    if (address != null) refresh()
                }
        }
    }

    /** Asks again when the answer is older than a few minutes. */
    suspend fun refresh() = asking.withLock {
        val address = account ?: return@withLock
        if (nowSeconds() - askedAt < REFRESH_SECONDS) return@withLock
        val fresh = quietly { LiveLineup.read(httpGetText("$address/tv.json")) } ?: return@withLock
        if (address != account) return@withLock
        _lineup.value = fresh
        askedAt = nowSeconds()
    }

    suspend fun loadGuide(id: Int) {
        val address = account ?: return
        val from = nowSeconds()
        if ((_timetable.value[id]?.lastOrNull()?.stop ?: 0) > from + 2 * 3600) return
        val answer = quietly { LiveLineup.readGuide(httpGetText("$address/tv/guide.json?ids=$id&from=$from&to=${from + 12 * 3600}")) } ?: return
        if (address == account) answer.shows[id.toString()]?.let { shows -> _timetable.update { it + (id to shows) } }
    }

    fun toggleFavorite(id: Int) {
        _favorites.update { if (id in it) it - id else it + id }
        keep(FAVORITES, _favorites.value)
    }

    fun watched(id: Int) {
        _recent.update { (listOf(id) + (it - id)).take(12) }
        keep(RECENT, _recent.value)
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (left: CancellationException) {
        throw left
    } catch (_: Throwable) {
        null
    }

    private fun kept(name: String) = BingeGroupCacheStorage.load(name).orEmpty().split(',').mapNotNull(String::toIntOrNull)
    private fun keep(name: String, ids: List<Int>) = BingeGroupCacheStorage.save(name, ids.joinToString(","))

    private const val FAVORITES = "streammux_live_favorites"
    private const val RECENT = "streammux_live_recent"
    private const val REFRESH_SECONDS = 300
}
