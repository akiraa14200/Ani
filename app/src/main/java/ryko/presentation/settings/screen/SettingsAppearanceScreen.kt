package ryko.presentation.settings.screen

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import dev.icerock.moko.resources.compose.stringResource
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import uy.kohesive.injekt.injectLazy
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

object SettingsAppearanceScreen : ComposableSettings() {

    private fun readResolve(): Any = SettingsAppearanceScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.appearance

    @Composable
    override fun getPreferences(): List<Preference> {
        val preferences: PreferencesHelper by injectLazy()

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Theme",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.nightMode(),
                        title = "App theme",
                        entries = persistentMapOf(
                            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM to "Follow system",
                            AppCompatDelegate.MODE_NIGHT_NO to "Light",
                            AppCompatDelegate.MODE_NIGHT_YES to "Dark",
                        ),
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.rykoAccent(),
                        title = "Accent colour",
                        subtitle = "Choose Ryko’s expressive colour palette",
                        entries = persistentMapOf(
                            "OLIVE" to "Olive green",
                            "PINK" to "Pink",
                            "BLUE" to "Blue",
                            "GREEN" to "Green",
                            "PURPLE" to "Purple",
                            "ORANGE" to "Orange",
                            "TEAL" to "Teal",
                            "RED" to "Red",
                            "INDIGO" to "Indigo",
                            "AMBER" to "Amber",
                            "CYAN" to "Cyan",
                        ),
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.rykoContrast(),
                        title = "Contrast",
                        subtitle = "Adjust text and outline contrast",
                        entries = persistentMapOf(
                            "STANDARD" to "Standard",
                            "MEDIUM" to "Medium",
                            "HIGH" to "High",
                        ),
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.rykoDynamicColors(),
                        title = "Dynamic Android colours",
                        subtitle = "Use your device wallpaper palette on Android 12 and newer",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.themeDarkAmoled(),
                        title = "AMOLED black",
                        subtitle = "Use black surfaces in dark mode",
                        enabled = preferences.nightMode().get() != AppCompatDelegate.MODE_NIGHT_NO,
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Live preview",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.CustomPreference(
                        title = "Theme preview",
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("Ryko appearance", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Preview your selected palette, surfaces and typography.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(onClick = {}) {
                                        Text("Primary")
                                    }
                                    Text(
                                        "Expressive theme",
                                        modifier = Modifier.alignByBaseline(),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    },
                ),
            ),
            Preference.PreferenceGroup(
                title = "Layout",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.useLargeToolbar(),
                        title = "Expanded toolbar",
                        subtitle = "Show a larger toolbar on supported screens",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.hideBottomNavOnScroll(),
                        title = "Hide bottom navigation on scroll",
                        subtitle = "Give content more vertical space while scrolling",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Details",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.themeMangaDetails(),
                        title = "Use cover-based detail colours",
                        subtitle = "Tint detail page actions using the cover artwork",
                    ),
                ),
            ),
        )
    }
}
