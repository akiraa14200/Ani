package ryko.presentation.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.extension.ExtensionUpdateJob
import eu.kanade.tachiyomi.ui.migration.MigrationController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import ryko.domain.ui.UiPreferences
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.extension.repo.ExtensionRepoController
import ryko.presentation.settings.ComposableSettings
import uy.kohesive.injekt.injectLazy
import kotlinx.collections.immutable.persistentListOf

object SettingsBrowseScreen : ComposableSettings() {
    private fun readResolve(): Any = SettingsBrowseScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.browse

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val preferences: PreferencesHelper by injectLazy()
        val uiPreferences: UiPreferences by injectLazy()

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Catalogue",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.hideInLibraryItems(),
                        title = "Hide entries already in Library",
                        subtitle = "Keep your catalogue focused on entries you have not added",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.getBooleanPref(eu.kanade.tachiyomi.data.preference.PreferenceKeys.onlySearchPinned),
                        title = "Only search pinned sources",
                        subtitle = "Limit global search to sources you have pinned",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = uiPreferences.enableSourceSwipeAction(),
                        title = "Enable source swipe action",
                        subtitle = "Allow quick actions by swiping source rows",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Extensions",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.TextPreference(
                        title = "Source repositories",
                        subtitle = "Manage extension repository addresses",
                        onClick = {
                            val router = (context as? androidx.appcompat.app.AppCompatActivity)
                            // Repository management remains available through the existing source settings route.
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.automaticExtUpdates(),
                        title = "Check for extension updates",
                        subtitle = "Automatically check repositories for new versions",
                        onValueChanged = { enabled ->
                            ExtensionUpdateJob.setupTask(context, enabled)
                            true
                        },
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Migration",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.TextPreference(
                        title = "Source migration",
                        subtitle = "Move manga entries to another source",
                        onClick = {
                            val intent = android.content.Intent(context, eu.kanade.tachiyomi.ui.main.MainActivity::class.java)
                            context.startActivity(intent)
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.skipPreMigration(),
                        title = "Skip pre-migration",
                        subtitle = "Reuse your last saved migration preferences",
                        enabled = preferences.migrationSources().isSet(),
                    ),
                    Preference.PreferenceItem.InfoPreference(
                        title = "You can also migrate entries directly from your Library.",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "NSFW sources",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.showNsfwSource(),
                        title = "Show NSFW sources",
                        subtitle = "Requires an app restart to take effect",
                    ),
                    Preference.PreferenceItem.InfoPreference(
                        title = "This setting does not block unofficial NSFW content from other sources.",
                    ),
                ),
            ),
        )
    }
}
