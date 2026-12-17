package ryko.presentation.settings.screen

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import ryko.presentation.theme.RykoPalette
import uy.kohesive.injekt.injectLazy
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

object SettingsAppearanceScreen : ComposableSettings() {

    private fun readResolve(): Any = SettingsAppearanceScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.appearance

    @Composable
    override fun getPreferences(): List<Preference> {
        val preferences: PreferencesHelper by injectLazy()
        val activity = LocalContext.current.findActivity()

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
                        onValueChanged = {
                            activity?.recreate()
                            true
                        },
                    ),
                    Preference.PreferenceItem.CustomPreference(
                        title = "Colour palette",
                    ) {
                        val selectedId by preferences.rykoAccent().changes().collectAsState(
                            initial = preferences.rykoAccent().get(),
                        )
                        val selectedPalette = RykoPalette.fromId(selectedId)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Choose a coordinated MaterialKolor palette for the whole app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                RykoPalette.entries.forEach { palette ->
                                    val selected = palette == selectedPalette
                                    Column(
                                        modifier = Modifier
                                            .width(78.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable {
                                                preferences.rykoAccent().set(palette.name)
                                                activity?.recreate()
                                            }
                                            .padding(6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(palette.seedColor)
                                                .border(
                                                    width = if (selected) 3.dp else 1.dp,
                                                    color = if (selected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.outlineVariant,
                                                    shape = CircleShape,
                                                ),
                                        )
                                        Text(
                                            text = palette.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    },
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.rykoContrast(),
                        title = "Contrast",
                        subtitle = "Adjust text and outline contrast",
                        entries = persistentMapOf(
                            "STANDARD" to "Standard",
                            "MEDIUM" to "Medium",
                            "HIGH" to "High",
                        ),
                        onValueChanged = {
                            activity?.recreate()
                            true
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.rykoDynamicColors(),
                        title = "Dynamic Android colours",
                        subtitle = "Use your device wallpaper palette on Android 12 and newer; this overrides the selected palette.",
                        onValueChanged = {
                            activity?.recreate()
                            true
                        },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.themeDarkAmoled(),
                        title = "AMOLED black",
                        subtitle = "Use black surfaces in dark mode",
                        enabled = preferences.nightMode().get() != AppCompatDelegate.MODE_NIGHT_NO,
                        onValueChanged = {
                            activity?.recreate()
                            true
                        },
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
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("Ryko appearance", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "The selected palette generates coordinated light and dark Material 3 Expressive colours.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.secondary,
                                        MaterialTheme.colorScheme.tertiary,
                                        MaterialTheme.colorScheme.primaryContainer,
                                    ).forEach { swatch ->
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(swatch),
                                        )
                                    }
                                    Text(
                                        "Material 3 Expressive",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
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


private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
