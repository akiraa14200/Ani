package ryko.presentation.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.database.models.Category
import ryko.domain.category.interactor.GetCategories
import kotlinx.coroutines.runBlocking
import kotlinx.collections.immutable.toPersistentMap
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.ui.category.CategoryController
import eu.kanade.tachiyomi.util.compose.LocalRouter
import eu.kanade.tachiyomi.util.compose.currentOrThrow
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import uy.kohesive.injekt.injectLazy

object SettingsLibraryScreen : ComposableSettings() {
    private fun readResolve(): Any = SettingsLibraryScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.library

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val router = LocalRouter.currentOrThrow
        val preferences: PreferencesHelper by injectLazy()
        val getCategories: GetCategories by injectLazy()
        val categories = listOf(Category.createDefault(context)) + runBlocking { getCategories.await() }
        val categoryEntries = buildMap<Int, String> {
            put(-2, "Last used")
            put(-1, "Always ask")
            categories.forEach { category -> category.id?.let { put(it, category.name) } }
        }.toPersistentMap()

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Library",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.removeArticles(),
                        title = "Ignore articles when sorting",
                        subtitle = "Sort titles without considering “the”, “a” or “an”.",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.showLibrarySearchSuggestions(),
                        title = "Search suggestions",
                        subtitle = "Show periodic tips and suggestions in Library search.",
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.libraryUpdateInterval(),
                        title = "Automatic update frequency",
                        subtitle = "Choose how often the library checks for new chapters.",
                        entries = persistentMapOf(
                            0 to "Manual",
                            12 to "Every 12 hours",
                            24 to "Daily",
                            48 to "Every 2 days",
                            72 to "Every 3 days",
                            168 to "Weekly",
                        ),
                        onValueChanged = { interval -> LibraryUpdateJob.setupTask(context, interval); true },
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = preferences.defaultCategory(),
                        title = "Default category",
                        subtitle = "Choose how new entries are assigned.",
                        entries = categoryEntries,
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = "Manage categories",
                        subtitle = "Create, rename, reorder and remove library categories.",
                        onClick = { router.pushController(CategoryController().withFadeTransaction()) },
                    ),
                ),
            ),
        )
    }
}
