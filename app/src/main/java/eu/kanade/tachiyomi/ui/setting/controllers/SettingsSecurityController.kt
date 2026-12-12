package eu.kanade.tachiyomi.ui.setting.controllers

import eu.kanade.tachiyomi.ui.setting.SettingsComposeController
import ryko.presentation.settings.ComposableSettings
import ryko.presentation.settings.screen.SettingsSecurityScreen

class SettingsSecurityController : SettingsComposeController() {
    override fun getComposableSettings(): ComposableSettings = SettingsSecurityScreen
}
