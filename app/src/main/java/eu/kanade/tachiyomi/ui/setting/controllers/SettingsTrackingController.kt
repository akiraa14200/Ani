package eu.kanade.tachiyomi.ui.setting.controllers

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.ui.setting.SettingsComposeController
import eu.kanade.tachiyomi.widget.preference.TrackLoginDialog
import eu.kanade.tachiyomi.widget.preference.TrackLogoutDialog
import ryko.presentation.settings.ComposableSettings
import ryko.presentation.settings.screen.SettingsTrackingScreen

class SettingsTrackingController : SettingsComposeController(), TrackLoginDialog.Listener, TrackLogoutDialog.Listener {
    var refreshVersion by mutableIntStateOf(0)
        private set

    override fun getComposableSettings(): ComposableSettings = SettingsTrackingScreen(this)

    override fun trackLoginDialogClosed(service: TrackService) {
        refreshVersion++
    }

    override fun trackLogoutDialogClosed(service: TrackService) {
        refreshVersion++
    }
}
