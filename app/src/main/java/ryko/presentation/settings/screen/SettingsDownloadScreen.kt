package ryko.presentation.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.preference.changesIn
import eu.kanade.tachiyomi.domain.download.DownloadPreferences
import eu.kanade.tachiyomi.domain.category.interactor.GetCategories
import eu.kanade.tachiyomi.data.updater.AppDownloadInstallJob
import eu.kanade.tachiyomi.core.storage.preference.collectAsState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentMap
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import uy.kohesive.injekt.injectLazy

object SettingsDownloadScreen : ComposableSettings() {
    private fun readResolve(): Any = SettingsDownloadScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.downloads

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val preferences: PreferencesHelper by injectLazy()
        val downloadPreferences: DownloadPreferences by injectLazy()
        val getCategories: GetCategories by injectLazy()
        val categories by produceState(initialValue = listOf(Category.createDefault(context))) {
            value = listOf(Category.createDefault(context)) + getCategories.await()
        }
        val removeSlots by preferences.removeAfterReadSlots().collectAsState()
        val downloadNew by preferences.downloadNewChapters().collectAsState()

        val categoryEntries = categories.associate { it.id.toString() to it.name }.toPersistentMap()
        val removeRules = linkedMapOf(
            -1 to context.getString(MR.strings.never),
            0 to context.getString(MR.strings.last_read_chapter),
            1 to context.getString(MR.strings.second_to_last),
            2 to context.getString(MR.strings.third_to_last),
            3 to context.getString(MR.strings.fourth_to_last),
            4 to context.getString(MR.strings.fifth_to_last),
        ).toPersistentMap()
        val aheadRules = linkedMapOf(
            0 to context.getString(MR.strings.never),
            2 to context.resources.getQuantityString(MR.plurals.next_unread_chapters.resourceId, 2, 2),
            3 to context.resources.getQuantityString(MR.plurals.next_unread_chapters.resourceId, 3, 3),
            5 to context.resources.getQuantityString(MR.plurals.next_unread_chapters.resourceId, 5, 5),
            10 to context.resources.getQuantityString(MR.plurals.next_unread_chapters.resourceId, 10, 10),
        ).toPersistentMap()

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Download behavior",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.downloadOnlyOverWifi(),
                        title = "Only download over Wi-Fi",
                        subtitle = "Prevent chapter downloads on mobile data",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.saveChaptersAsCBZ(),
                        title = "Save as CBZ archive",
                        subtitle = "Store downloaded chapters as a single archive",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.splitTallImages(),
                        title = "Split tall images",
                        subtitle = "Improve reader performance with long images",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = downloadPreferences.downloadWithId(),
                        title = "Auto-append ID · Beta",
                        subtitle = "Avoid conflicts when downloaded chapters have identical names",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Remove after read",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.removeAfterMarkedAsRead(),
                        title = "Remove when marked as read",
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.removeAfterReadSlots(),
                        title = "Remove after read",
                        subtitle = "Keep: %s",
                        entries = removeRules,
                    ),
                    Preference.PreferenceItem.MultiSelectListPreference(
                        pref = preferences.removeExcludeCategories(),
                        title = "Excluded categories",
                        subtitle = "Categories protected from automatic removal",
                        entries = categoryEntries,
                        enabled = removeSlots != -1,
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.removeBookmarkedChapters(),
                        title = "Allow deleting bookmarked chapters",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Download new chapters",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.downloadNewChapters(),
                        title = "Download new chapters",
                        subtitle = "Automatically download chapters when sources update",
                    ),
                    Preference.PreferenceItem.MultiSelectListPreference(
                        pref = preferences.downloadNewChaptersInCategories(),
                        title = "Included categories",
                        subtitle = "Choose which categories receive automatic downloads",
                        entries = categoryEntries,
                        enabled = downloadNew,
                    ),
                    Preference.PreferenceItem.MultiSelectListPreference(
                        pref = preferences.excludeCategoriesInDownloadNew(),
                        title = "Excluded categories",
                        subtitle = "Categories that should never be downloaded automatically",
                        entries = categoryEntries,
                        enabled = downloadNew,
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Download ahead",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.autoDownloadWhileReading(),
                        title = "Auto download while reading",
                        subtitle = "Download: %s",
                        entries = aheadRules,
                    ),
                    Preference.PreferenceItem.InfoPreference(
                        title = context.getString(MR.strings.download_ahead_info),
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Automatic removal",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.deleteRemovedChapters(),
                        title = "Delete removed chapters",
                        subtitle = "When a chapter disappears from its source: %s",
                        entries = linkedMapOf(
                            0 to context.getString(MR.strings.ask_on_chapters_page),
                            1 to context.getString(MR.strings.always_keep),
                            2 to context.getString(MR.strings.always_delete),
                        ).toPersistentMap(),
                    ),
                ),
            ),
        )
    }
}
