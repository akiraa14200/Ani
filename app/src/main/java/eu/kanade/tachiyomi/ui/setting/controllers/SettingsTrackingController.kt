package eu.kanade.tachiyomi.ui.setting.controllers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.transitions.CrossfadeTransition
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.widget.preference.TrackLoginDialog
import eu.kanade.tachiyomi.widget.preference.TrackLogoutDialog
import ryko.presentation.settings.screen.SettingsTrackingScreen

class SettingsTrackingController : BaseComposeController(), TrackLoginDialog.Listener, TrackLogoutDialog.Listener {
    var refreshVersion by mutableIntStateOf(0)
        private set

    @Composable
    override fun ScreenContent() {
        Navigator(
            screen = SettingsTrackingScreen(this),
            content = { CrossfadeTransition(navigator = it) },
        )
    }

    override fun trackLoginDialogClosed(service: TrackService) {
        refreshVersion++
    }

    override fun trackLogoutDialogClosed(service: TrackService) {
        refreshVersion++
    }
}
