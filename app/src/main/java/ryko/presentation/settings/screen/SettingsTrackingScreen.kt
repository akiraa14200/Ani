package ryko.presentation.settings.screen

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.EnhancedTrackService
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.data.track.bangumi.BangumiApi
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeListApi
import eu.kanade.tachiyomi.data.track.shikimori.ShikimoriApi
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsTrackingController
import eu.kanade.tachiyomi.util.compose.LocalRouter
import eu.kanade.tachiyomi.util.compose.currentOrThrow
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.widget.preference.TrackLoginDialog
import eu.kanade.tachiyomi.widget.preference.TrackLogoutDialog
import kotlinx.collections.immutable.persistentListOf
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import ryko.util.lang.getString
import uy.kohesive.injekt.injectLazy

class SettingsTrackingScreen(private val controller: SettingsTrackingController) : ComposableSettings() {
    @Composable
    @ReadOnlyComposable
    override fun getTitleRes(): StringResource = MR.strings.tracking

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val activity = context as? Activity
        val router = LocalRouter.currentOrThrow
        val preferences: PreferencesHelper by injectLazy()
        val manager: TrackManager by injectLazy()
        val sourceManager: SourceManager by injectLazy()
        val refresh = controller.refreshVersion

        fun trackerPreference(service: TrackService, login: () -> Unit = {}) =
            Preference.PreferenceItem.TextPreference(
                title = context.getString(service.nameRes()),
                subtitle = if (service.isLogged) "Connected" else "Not connected",
                onClick = {
                    if (service.isLogged) {
                        TrackLogoutDialog(service).apply {
                            targetController = controller
                        }.showDialog(router)
                    } else if (service is EnhancedTrackService) {
                        service.loginNoop()
                    } else {
                        login()
                    }
                },
            )

        return persistentListOf(
            Preference.PreferenceGroup(
                title = "Progress updates",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.autoUpdateTrack(),
                        title = "Update tracking after reading",
                        subtitle = "Automatically sync chapter progress after a chapter is completed.",
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        pref = preferences.trackMarkedAsRead(),
                        title = "Update when marked as read",
                        subtitle = "Also sync progress when chapters are marked as read manually.",
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = "Tracking services",
                preferenceItems = persistentListOf(
                    trackerPreference(manager.myAnimeList) {
                        activity?.openInBrowser(MyAnimeListApi.authUrl(), manager.myAnimeList.getLogoColor(), true)
                    },
                    trackerPreference(manager.aniList) {
                        activity?.openInBrowser(AnilistApi.authUrl(), manager.aniList.getLogoColor(), true)
                    },
                    trackerPreference(manager.kitsu) {
                        TrackLoginDialog(manager.kitsu, MR.strings.email).apply {
                            targetController = controller
                        }.showDialog(router)
                    },
                    trackerPreference(manager.mangaUpdates) {
                        TrackLoginDialog(manager.mangaUpdates, MR.strings.username).apply {
                            targetController = controller
                        }.showDialog(router)
                    },
                    trackerPreference(manager.shikimori) {
                        activity?.openInBrowser(ShikimoriApi.authUrl(), manager.shikimori.getLogoColor(), true)
                    },
                    trackerPreference(manager.bangumi) {
                        activity?.openInBrowser(BangumiApi.authUrl(), manager.bangumi.getLogoColor(), true)
                    },
                ),
            ),
            Preference.PreferenceGroup(
                title = "Enhanced tracking",
                enabled = true,
                preferenceItems = persistentListOf(
                    *manager.services.filterIsInstance<EnhancedTrackService>()
                        .filter { service -> sourceManager.getCatalogueSources().any { service.accept(it) } }
                        .mapNotNull { service ->
                            (service as? TrackService)?.let { trackService ->
                                trackerPreference(trackService) { service.loginNoop() }
                            }
                        }
                        .toTypedArray(),
                ),
            ),
        )
    }
}
