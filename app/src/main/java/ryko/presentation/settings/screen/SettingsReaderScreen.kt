package ryko.presentation.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.ui.reader.settings.OrientationType
import eu.kanade.tachiyomi.ui.reader.settings.ReaderBackgroundColor
import eu.kanade.tachiyomi.ui.reader.settings.ReadingModeType
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import ryko.util.lang.getString
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.persistentListOf
import uy.kohesive.injekt.injectLazy

object SettingsReaderScreen : ComposableSettings() {
    private fun readResolve(): Any = SettingsReaderScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.reader

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val preferences: PreferencesHelper by injectLazy()
        val readingModes = ReadingModeType.entries.drop(1).associate { it.flagValue to context.getString(it.stringRes) }
        val orientations = OrientationType.entries.drop(1).associate { it.flagValue to context.getString(it.stringRes) }
        val backgrounds = ReaderBackgroundColor.entries.associate { it.prefValue to context.getString(it.longStringRes ?: it.stringRes) }

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Reading",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.defaultReadingMode(),
                        title = "Default reading mode",
                        subtitle = "Choose the default page direction and reading layout.",
                        entries = readingModes.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.defaultOrientationType(),
                        title = "Default orientation",
                        entries = orientations.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.pageTransitions(),
                        title = "Animate page transitions",
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.doubleTapAnimSpeed(),
                        title = "Double-tap animation speed",
                        entries = mapOf(1 to "No animation", 250 to "Fast", 500 to "Normal").toPersistentMap(),
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.preloadSize(),
                        title = "Page preload amount",
                        subtitle = "Number of pages loaded ahead of the current page.",
                        entries = (listOf(4, 6, 8, 10, 12, 14, 16, 20).associateWith { "$it pages" }).toPersistentMap(),
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Display",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.readerTheme(),
                        title = "Reader background",
                        entries = backgrounds.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.fullscreen(),
                        title = "Fullscreen reader",
                        subtitle = "Hide system bars while reading.",
                    ),
                ),
            ),
        )
    }
}
