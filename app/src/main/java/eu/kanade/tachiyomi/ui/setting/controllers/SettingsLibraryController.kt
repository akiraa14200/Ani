package eu.kanade.tachiyomi.ui.setting.controllers

import androidx.compose.runtime.Composable
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.transitions.CrossfadeTransition
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import ryko.presentation.settings.ComposableSettings
import ryko.presentation.settings.screen.SettingsLibraryScreen

class SettingsLibraryController : BaseComposeController() {
    @Composable
    override fun ScreenContent() {
        Navigator(screen = SettingsLibraryScreen, content = { CrossfadeTransition(navigator = it) })
    }
}
