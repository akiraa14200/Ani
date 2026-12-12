package ryko.presentation.extension

import androidx.compose.runtime.Composable
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.transitions.CrossfadeTransition
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController

class ExtensionManagerController : BaseComposeController() {
    @Composable
    override fun ScreenContent() {
        Navigator(
            screen = ExtensionManagerScreen(),
            content = { CrossfadeTransition(navigator = it) },
        )
    }
}
