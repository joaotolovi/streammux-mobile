package stream.streammux.app.title

import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.features.settings.SettingsChipRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.smx_behind
import nuvio.composeapp.generated.resources.smx_behind_film
import nuvio.composeapp.generated.resources.smx_behind_nothing
import nuvio.composeapp.generated.resources.smx_behind_sub
import nuvio.composeapp.generated.resources.smx_behind_trailer
import org.jetbrains.compose.resources.stringResource

/** What plays by itself when a title opens. */
@Composable
internal fun BehindSetting(isTablet: Boolean) = SettingsChipRow(
    title = stringResource(Res.string.smx_behind),
    description = stringResource(Res.string.smx_behind_sub),
    isTablet = isTablet,
) {
    BehindChoice.offered.forEach { behind ->
        val label = when (behind) {
            Behind.TRAILER -> Res.string.smx_behind_trailer
            Behind.FILM -> Res.string.smx_behind_film
            Behind.NOTHING -> Res.string.smx_behind_nothing
        }
        Chip(label = stringResource(label), selected = BehindChoice.chosen == behind, onClick = { BehindChoice.choose(behind) })
    }
}
