package ryko.presentation.settings.screen

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.os.LocaleListCompat
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.updater.AppDownloadInstallJob
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.systemLangContext
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentMap
import ryko.domain.base.BasePreferences
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import ryko.util.lang.getString
import uy.kohesive.injekt.injectLazy
import java.util.Locale

object SettingsGeneralScreen : ComposableSettings() {
    private fun readResolve(): Any = SettingsGeneralScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.general

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val preferences: PreferencesHelper by injectLazy()
        val basePreferences: BasePreferences by injectLazy()

        val startingTabs = linkedMapOf(
            0 to context.getString(MR.strings.last_used_library_recents),
            -1 to context.getString(MR.strings.library),
            -2 to context.getString(MR.strings.recents),
            -3 to context.getString(MR.strings.browse),
            -4 to context.getString(MR.strings.home),
        )
        val dateFormats = linkedMapOf(
            "" to context.getString(MR.strings.system_default),
            "MM/dd/yy" to "MM/dd/yy",
            "dd/MM/yy" to "dd/MM/yy",
            "yyyy-MM-dd" to "yyyy-MM-dd",
        )

        val languageEntries = buildMap {
            put("", context.systemLangContext.getString(MR.strings.system_default))
            val parser = context.resources.getXml(R.xml.locales_config)
            try {
                var eventType = parser.eventType
                while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "locale") {
                        for (i in 0 until parser.attributeCount) {
                            if (parser.getAttributeName(i) == "name") {
                                val tag = parser.getAttributeValue(i)
                                val displayName = LocaleHelper.getLocalizedDisplayName(tag)
                                if (displayName.isNotEmpty()) put(tag, displayName)
                            }
                        }
                    }
                    eventType = parser.next()
                }
            } finally {
                parser.close()
            }
        }.toSortedMap(compareBy<String> { if (it.isEmpty()) "" else languageEntriesSortKey(it) })

        val longTapRecents = BasePreferences.LongTapRecents.entries.associate {
            it.name to context.getString(it.titleResId)
        }
        val longTapBrowse = BasePreferences.LongTapBrowse.entries.associate {
            it.name to context.getString(it.titleResId)
        }

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Startup",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.startingTab(),
                        title = "Starting screen",
                        subtitle = "Choose which page opens when Ryko starts",
                        subtitleProvider = { value, entries -> entries[value] },
                        entries = startingTabs.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.backReturnsToStart(),
                        title = "Back to start",
                        subtitle = "Return to the starting screen when pressing back",
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = context.getString(MR.strings.pref_manage_notifications),
                        subtitle = "Configure Ryko notification permissions",
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                })
                            }
                        },
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "App shortcuts",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.showSeriesInShortcuts(),
                        title = "Show recent series",
                        subtitle = "Includes recently read, updated and added series",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.showSourcesInShortcuts(),
                        title = "Show recently used sources",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.openChapterInShortcuts(),
                        title = "Series shortcuts open new chapters",
                        subtitle = "When no new chapters are available, open series details instead",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Auto updates",
                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && BuildConfig.INCLUDE_UPDATER,
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.appShouldAutoUpdate(),
                        title = "Automatically update Ryko",
                        subtitle = "Choose when app updates may be downloaded",
                        entries = linkedMapOf(
                            AppDownloadInstallJob.ONLY_ON_ANY_NETWORK to context.getString(MR.strings.over_any_network),
                            AppDownloadInstallJob.ONLY_ON_UNMETERED to context.getString(MR.strings.over_wifi_only),
                            AppDownloadInstallJob.NEVER to context.getString(MR.strings.dont_auto_update),
                        ).toPersistentMap(),
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Locale",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.dateFormatRaw(),
                        title = "Date format",
                        subtitle = "Current: %s",
                        entries = dateFormats.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.appLanguage(),
                        title = "Language",
                        subtitle = "Current: %s",
                        entries = languageEntries.toPersistentMap(),
                        onValueChanged = { value ->
                            val appLocale = if (value.isBlank()) {
                                preferences.appLanguage().delete()
                                LocaleListCompat.getEmptyLocaleList()
                            } else {
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                    preferences.appLanguage().set(value)
                                }
                                LocaleListCompat.forLanguageTags(value)
                            }
                            AppCompatDelegate.setApplicationLocales(appLocale)
                            true
                        },
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Navigation",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = basePreferences.longTapRecentsNavBehaviour(),
                        title = "Recents long press",
                        subtitle = "Choose the action for long-pressing Recents",
                        entries = longTapRecents.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = basePreferences.longTapBrowseNavBehaviour(),
                        title = "Browse long press",
                        subtitle = "Choose the action for long-pressing Browse",
                        entries = longTapBrowse.toPersistentMap(),
                    ),
                ),
            ),
        )
    }
}

private fun languageEntriesSortKey(tag: String): String =
    Locale.forLanguageTag(tag).getDisplayName(Locale.getDefault()).lowercase(Locale.getDefault())
