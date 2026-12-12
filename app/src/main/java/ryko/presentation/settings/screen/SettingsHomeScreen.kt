package ryko.presentation.settings.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsAppearanceController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsAdvancedController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsDownloadController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsGeneralController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsLibraryController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsReaderController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsSecurityController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsTrackingController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsBrowseController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsDataController
import eu.kanade.tachiyomi.ui.source.BrowseController
import eu.kanade.tachiyomi.util.compose.LocalRouter
import eu.kanade.tachiyomi.util.compose.currentOrThrow
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import ryko.i18n.MR
import ryko.presentation.settings.ComposableSettings
import ryko.presentation.component.preference.Preference

private data class SettingsDestination(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

object SettingsHomeScreen : ComposableSettings() {

    private fun readResolve() = SettingsHomeScreen

    @Composable
    @ReadOnlyComposable
    override fun getTitleRes(): StringResource = MR.strings.settings

    @Composable
    override fun getPreferences(): List<Preference> = emptyList()

    @Composable
    override fun Content() {
        val router = LocalRouter.currentOrThrow
        val destinations = listOf(
            SettingsDestination("General", "Language, startup and app behaviour", Icons.Outlined.Settings) {
                router.pushController(SettingsGeneralController().withFadeTransaction())
            },
            SettingsDestination("Appearance", "Themes, layout and visual styles", Icons.Outlined.Palette) {
                router.pushController(SettingsAppearanceController().withFadeTransaction())
            },
            SettingsDestination("Library", "Categories, sorting and display", Icons.Outlined.LibraryBooks) {
                router.pushController(SettingsLibraryController().withFadeTransaction())
            },
            SettingsDestination("Reader", "Reading modes, gestures and pages", Icons.Outlined.MenuBook) {
                router.pushController(SettingsReaderController().withFadeTransaction())
            },
            SettingsDestination("Downloads", "Download settings and automation", Icons.Outlined.Download) {
                router.pushController(SettingsDownloadController().withFadeTransaction())
            },
            SettingsDestination("Browse", "Sources and catalogue discovery", Icons.Outlined.TravelExplore) {
                router.pushController(SettingsBrowseController().withFadeTransaction())
            },
            SettingsDestination("Tracking", "AniList and reading progress", Icons.Outlined.Sync) {
                router.pushController(SettingsTrackingController().withFadeTransaction())
            },
            SettingsDestination("Extensions", "Install, update and manage manga sources", Icons.Outlined.Extension) {
                router.pushController(
                    BrowseController().apply {
                        showingExtensions = true
                        launchedFromSettings = true
                    }.withFadeTransaction(),
                )
            },
            SettingsDestination("Migration", "Move manga entries between sources", Icons.Outlined.SwapHoriz) {
                router.pushController(eu.kanade.tachiyomi.ui.migration.MigrationController().withFadeTransaction())
            },
            SettingsDestination("Data & Storage", "Cache, backups and storage management", Icons.Outlined.Storage) {
                router.pushController(SettingsDataController().withFadeTransaction())
            },
            SettingsDestination("Security", "App lock and privacy controls", Icons.Outlined.Security) {
                router.pushController(SettingsSecurityController().withFadeTransaction())
            },
            SettingsDestination("Advanced", "Diagnostics and advanced options", Icons.Outlined.Code) {
                router.pushController(SettingsAdvancedController().withFadeTransaction())
            },
            SettingsDestination("About Ryko", "Version, licences and project information", Icons.Outlined.Info) {
                router.pushController(eu.kanade.tachiyomi.ui.more.AboutController().withFadeTransaction())
            },
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            contentPadding = PaddingValues(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Personalize your Ryko experience",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SettingsDestinationGroup(
                    title = "PERSONALIZATION",
                    destinations = destinations.take(2),
                )
            }
            item {
                SettingsDestinationGroup(
                    title = "READING EXPERIENCE",
                    destinations = destinations.subList(2, 5),
                )
            }
            item {
                SettingsDestinationGroup(
                    title = "SOURCES & TRACKING",
                    destinations = destinations.subList(5, 9),
                )
            }
            item {
                SettingsDestinationGroup(
                    title = "APP & DATA",
                    destinations = destinations.drop(9),
                )
            }
        }
    }
}

@Composable
private fun SettingsDestinationGroup(
    title: String,
    destinations: List<SettingsDestination>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            destinations.forEachIndexed { index, destination ->
                val shape = when {
                    destinations.size == 1 -> RoundedCornerShape(24.dp)
                    index == 0 -> RoundedCornerShape(
                        topStart = 24.dp, topEnd = 24.dp,
                        bottomStart = 4.dp, bottomEnd = 4.dp,
                    )
                    index == destinations.lastIndex -> RoundedCornerShape(
                        topStart = 4.dp, topEnd = 4.dp,
                        bottomStart = 24.dp, bottomEnd = 24.dp,
                    )
                    else -> RoundedCornerShape(4.dp)
                }
                SettingsDestinationRow(destination = destination, shape = shape)
            }
        }
    }
}

@Composable
private fun SettingsDestinationRow(
    destination: SettingsDestination,
    shape: RoundedCornerShape,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(onClick = destination.onClick)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = destination.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = destination.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
