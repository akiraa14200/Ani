package eu.kanade.tachiyomi.ui.setting.controllers

import eu.kanade.tachiyomi.ui.setting.SettingsComposeController
import ryko.presentation.settings.ComposableSettings
import ryko.presentation.settings.screen.SettingsBrowseScreen

class SettingsBrowseController : SettingsComposeController() {
    override fun getComposableSettings(): ComposableSettings = SettingsBrowseScreen
}
