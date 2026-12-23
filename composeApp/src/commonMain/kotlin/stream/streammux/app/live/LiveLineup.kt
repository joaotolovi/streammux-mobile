package stream.streammux.app.live

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** StreamMux's answer for the TV tab: every channel of the account, in the order they are shown. */
@Serializable
data class LiveLineup(
    /** False while the account has no active plan. */
    val playable: Boolean = false,
    val folders: List<String> = emptyList(),
    /** A channel's link, with "{id}" for its id. */
    val play: String = "",
    val channels: List<LiveChannel> = emptyList()
) {
    fun link(channel: LiveChannel): String? =
        play.takeIf { playable && "{id}" in it }?.replace("{id}", channel.id.toString())

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun read(text: String): LiveLineup = json.decodeFromString(serializer(), text)
        fun readGuide(text: String): LiveTimetable = json.decodeFromString(LiveTimetable.serializer(), text)
    }
}

@Serializable
data class LiveChannel(
    val id: Int,
    val name: String,
    val logo: String = "",
    val folder: Int = 0,
    val quality: String = "",
    val shows: List<LiveShow> = emptyList()
)

/** Times are Unix seconds. */
@Serializable
data class LiveShow(val start: Long, val stop: Long, val title: String, val desc: String = "") {
    fun airs(at: Long) = at in start until stop
    fun progress(at: Long): Float = if (stop <= start) 0f else ((at - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

@Serializable
data class LiveTimetable(val from: Long = 0, val to: Long = 0, val shows: Map<String, List<LiveShow>> = emptyMap())

/** The tabs over the channels. */
sealed interface LiveSection {
    data object Search : LiveSection
    data object Favorites : LiveSection
    data object Recent : LiveSection
    data class Folder(val index: Int) : LiveSection
}

fun LiveLineup.sections(favorites: List<Int>, recent: List<Int>): List<LiveSection> = buildList {
    val known = channels.mapTo(HashSet()) { it.id }
    add(LiveSection.Search)
    if (favorites.any(known::contains)) add(LiveSection.Favorites)
    if (recent.any(known::contains)) add(LiveSection.Recent)
    folders.indices.forEach { add(LiveSection.Folder(it)) }
}

fun LiveLineup.channelsOf(section: LiveSection, favorites: List<Int>, recent: List<Int>, search: String, now: Long): List<LiveChannel> =
    when (section) {
        LiveSection.Favorites -> pick(favorites)
        LiveSection.Recent -> pick(recent)
        is LiveSection.Folder -> channels.filter { it.folder == section.index }
        LiveSection.Search -> find(search, now)
    }

private fun LiveLineup.pick(ids: List<Int>): List<LiveChannel> {
    val byId = channels.associateBy { it.id }
    return ids.mapNotNull(byId::get)
}

/** Channels by name first, then the ones showing it now. */
private fun LiveLineup.find(search: String, now: Long): List<LiveChannel> {
    val words = plain(search).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val byName = channels.filter { channel -> plain(channel.name).let { name -> words.all { it in name } } }
    val named = byName.mapTo(HashSet()) { it.id }
    val byShow = channels.filter { channel ->
        channel.id !in named && channel.shows.firstOrNull { it.airs(now) }?.let { show -> plain(show.title).let { title -> words.all { it in title } } } == true
    }
    return byName + byShow
}

private val accents = "áàâãäéèêëíìîïóòôõöúùûüçñ".zip("aaaaaeeeeiiiiooooouuuucn").toMap()

private fun plain(text: String): String = buildString(text.length) { text.lowercase().forEach { append(accents[it] ?: it) } }
