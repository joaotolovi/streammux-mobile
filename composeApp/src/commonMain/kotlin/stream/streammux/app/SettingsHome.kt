package stream.streammux.app

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.People
import com.nuvio.app.features.settings.SettingsCategory
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsPage
import com.nuvio.app.features.settings.icon
import com.nuvio.app.features.settings.settingsFooterContent
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val rows: Map<SettingsCategory, List<Pair<SettingsPage, StringResource>>> = mapOf(
    SettingsCategory.You to listOf(SettingsPage.Account to Res.string.compose_settings_root_account_description),
    SettingsCategory.Look to listOf(
        SettingsPage.Appearance to Res.string.settings_appearance_description,
        SettingsPage.Layout to Res.string.compose_settings_root_layout_description,
    ),
    SettingsCategory.Watch to listOf(SettingsPage.Playback to Res.string.settings_playback_subtitle),
    SettingsCategory.System to listOf(
        SettingsPage.Notifications to Res.string.compose_settings_root_notifications_description,
        SettingsPage.About to Res.string.compose_settings_root_about_description,
    ),
)

/** The groups that have something to set in this edition. */
internal val settingsGroups: List<SettingsCategory>
    get() = if (StreamMuxConfig.ENABLED) rows.keys.toList() else SettingsCategory.entries

/** The settings' first page: what is about this phone. The rest lives in the StreamMux account. */
internal fun LazyListScope.settingsHome(
    isTablet: Boolean,
    category: SettingsCategory?,
    onPageClick: (SettingsPage) -> Unit,
    onSwitchProfileClick: (() -> Unit)?,
) {
    settingsGroups.filter { category == null || it == category }.forEach { group ->
        item(key = group.name) {
            SettingsGroup(isTablet = isTablet) {
                rows.getValue(group).forEachIndexed { index, (page, description) ->
                    if (index > 0) SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(page.titleRes),
                        description = stringResource(description),
                        icon = page.icon,
                        isTablet = isTablet,
                        onClick = { onPageClick(page) },
                    )
                }
                if (group == SettingsCategory.You && onSwitchProfileClick != null) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.compose_settings_root_switch_profile_title),
                        description = stringResource(Res.string.compose_settings_root_switch_profile_description),
                        icon = Icons.Default.People,
                        isTablet = isTablet,
                        onClick = onSwitchProfileClick,
                    )
                }
            }
        }
    }
    settingsFooterContent(isTablet)
}
