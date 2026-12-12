package ryko.presentation.extension

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.extension.details.ExtensionDetailsController as LegacyExtensionDetailsController
import eu.kanade.tachiyomi.util.compose.LocalBackPress
import eu.kanade.tachiyomi.util.compose.LocalRouter
import eu.kanade.tachiyomi.util.compose.currentOrThrow
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import ryko.presentation.AppBarType
import ryko.presentation.RykoScaffold
import ryko.presentation.core.enterAlwaysAppBarScrollBehavior
import uy.kohesive.injekt.injectLazy

class ExtensionDetailsController(bundle: Bundle? = null) : BaseComposeController(bundle) {
    constructor(pkgName: String) : this(Bundle().apply { putString(KEY_PACKAGE, pkgName) })

    @Composable
    override fun ScreenContent() {
        val back = LocalBackPress.currentOrThrow
        val router = LocalRouter.currentOrThrow
        val context = LocalContext.current
        val manager: ExtensionManager by injectLazy()
        val preferences: PreferencesHelper by injectLazy()
        val installed by manager.installedExtensionsFlow.collectAsState()
        val pkgName = args.getString(KEY_PACKAGE).orEmpty()
        val extension = installed.firstOrNull { it.pkgName == pkgName }
        var confirmRemove by remember { mutableStateOf(false) }

        RykoScaffold(
            title = extension?.name ?: "Extension details",
            appBarType = AppBarType.SMALL,
            onNavigationIconClicked = back,
            scrollBehavior = enterAlwaysAppBarScrollBehavior(),
        ) { padding ->
            if (extension == null) {
                Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("This extension is no longer installed.", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = back) { Text("Back") }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        Card(
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Surface(Modifier.size(72.dp), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                                            if (extension.icon != null) {
                                                AsyncImage(extension.icon, contentDescription = "${extension.name} icon", modifier = Modifier.size(56.dp), contentScale = ContentScale.Fit)
                                            } else {
                                                Icon(Icons.Outlined.Extension, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                            }
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(extension.name, style = MaterialTheme.typography.titleLarge)
                                        Text("Version ${extension.versionName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(extension.lang, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Text(extension.pkgName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (extension.isObsolete) {
                                    Text("This extension is obsolete and may no longer work.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(onClick = { router.pushController(LegacyExtensionDetailsController(pkgName).withFadeTransaction()) }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Outlined.Settings, contentDescription = null)
                                        Text("  Source settings")
                                    }
                                    FilledTonalButton(onClick = { confirmRemove = true }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = null)
                                        Text("  Remove")
                                    }
                                }
                                if (extension.repoUrl != null) {
                                    TextButton(onClick = {
                                        val url = extension.repoUrl
                                        val github = Regex("""https://raw.githubusercontent.com/(.+?)/(.+?)/.+""").find(url)
                                            ?.destructured?.let { (owner, repo) -> "https://github.com/$owner/$repo" } ?: url
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(github)))
                                    }) {
                                        Icon(Icons.Outlined.Language, contentDescription = null)
                                        Text("  Open repository")
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Text("Sources", style = MaterialTheme.typography.titleLarge)
                        Text("Enable or disable individual sources provided by this extension.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(extension.sources, key = { it.id }) { source ->
                        val enabledLanguages = preferences.enabledLanguages().get()
                        val hidden = preferences.hiddenSources().get()
                        val languageEnabled = source.lang in enabledLanguages
                        val enabled = source.id.toString() !in hidden && languageEnabled
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(source.name, style = MaterialTheme.typography.titleSmall)
                                    Text("${source.lang} · ${source.baseUrl}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                    if (!languageEnabled) Text("Enable this language in Extension filters first.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                                Switch(
                                    checked = enabled,
                                    enabled = languageEnabled,
                                    onCheckedChange = { checked ->
                                        val current = preferences.hiddenSources().get().toMutableSet()
                                        if (checked) current.remove(source.id.toString()) else current.add(source.id.toString())
                                        preferences.hiddenSources().set(current)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (confirmRemove && extension != null) {
            AlertDialog(
                onDismissRequest = { confirmRemove = false },
                title = { Text("Remove extension?") },
                text = { Text("Remove ${extension.name} and its sources from Ryko?") },
                confirmButton = {
                    TextButton(onClick = {
                        manager.uninstallExtension(pkgName)
                        confirmRemove = false
                        back()
                    }) { Text("Remove") }
                },
                dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
            )
        }
    }

    private companion object {
        const val KEY_PACKAGE = "pkg_name"
    }
}
