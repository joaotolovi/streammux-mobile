package stream.streammux.app.title

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_dubbed
import nuvio.composeapp.generated.resources.smx_original_audio
import org.jetbrains.compose.resources.stringResource
import stream.streammux.app.PlayReadiness
import stream.streammux.app.StreamMux
import stream.streammux.app.StreamMuxConfig

/** The badges of the stream Play would open, under it: the language it is spoken in first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PicturePromised(language: String?, country: String?, modifier: Modifier = Modifier) {
    if (!StreamMuxConfig.ENABLED || PlayReadiness.isWaiting()) return
    val found by StreamsRepository.uiState.collectAsStateWithLifecycle()
    val wanted = PlayReadiness.prepared ?: return
    val stream = found.takeIf { it.requestToken == wanted }?.groups?.firstNotNullOfOrNull { group -> group.streams.firstOrNull { StreamMux.serves(it.url.orEmpty()) } } ?: return
    val dubbed = stringResource(Res.string.smx_dubbed)
    val original = stringResource(Res.string.smx_original_audio)
    val reader = Locale.current.toLanguageTag()
    val badges = remember(stream, language, country, reader, dubbed) {
        listOfNotNull(voiceOf(stream)?.let { if (it == "Original") original else spokenIn(it, reader, language, country, dubbed) }) + badgesOf(stream)
    }
    FlowRow(modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { badges.forEach { Badge(it) } }
}

@Composable
private fun Badge(text: String) {
    val ink = MaterialTheme.colorScheme.onBackground
    Text(
        text, Modifier.border(1.dp, ink.copy(alpha = .28f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        color = ink.copy(alpha = .8f), fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

/**
 * The language [said], as StreamMux names it, in the words of [reader]: "dubbed" when it is the reader's own and the
 * title is known to come from elsewhere.
 */
internal expect fun spokenIn(said: String, reader: String, language: String?, country: String?, dubbed: String): String

private fun linesOf(stream: StreamItem) = listOfNotNull(stream.description, stream.title).flatMap(String::lines)

/** "Português (+1)", "한국어", "Original". */
internal fun voiceOf(stream: StreamItem): String? = linesOf(stream).firstOrNull { it.startsWith("Áudio:") }?.removePrefix("Áudio:")
    ?.substringBefore(" • ")?.replace(Regex("\\(\\+\\d+\\)"), "")?.trim()?.takeIf(String::isNotEmpty)

/** Reads them from the "Vídeo:" and "Áudio:" lines StreamMux writes about the files it chose. */
internal fun badgesOf(stream: StreamItem): List<String> {
    val lines = linesOf(stream)
    fun said(label: String) = lines.firstOrNull { it.startsWith(label) }?.removePrefix(label)?.split(" • ")?.map(String::trim).orEmpty()
    val picture = said("Vídeo:")
    val sound = said("Áudio:")
    return listOfNotNull(
        when {
            "2160p" in picture -> "4K"
            "1080p" in picture || "720p" in picture -> "HD"
            else -> null
        },
        when {
            "DV" in picture -> "Dolby Vision"
            "HDR10+" in picture -> "HDR10+"
            picture.any { it.startsWith("HDR") || it == "HLG" } -> "HDR"
            else -> null
        },
        if ("Atmos" in sound) "Dolby Atmos" else sound.firstOrNull { it == "7.1" || it == "5.1" },
    )
}
