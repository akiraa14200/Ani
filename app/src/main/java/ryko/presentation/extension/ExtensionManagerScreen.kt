package ryko.presentation.extension

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.model.InstalledExtensionsOrder
import eu.kanade.tachiyomi.ui.extension.ExtensionFilterController
import ryko.presentation.extension.repo.ExtensionRepoController
import eu.kanade.tachiyomi.util.compose.LocalBackPress
import eu.kanade.tachiyomi.util.compose.LocalRouter
import eu.kanade.tachiyomi.util.compose.currentOrThrow
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.launch
import ryko.presentation.AppBarType
import ryko.presentation.RykoScaffold
import ryko.presentation.core.enterAlwaysAppBarScrollBehavior
import ryko.util.Screen
import uy.kohesive.injekt.injectLazy

private enum class ExtensionTab(val label: String) {
    INSTALLED("Installed"),
    AVAILABLE("Available"),
    UPDATES("Updates"),
    UNTRUSTED("Untrusted"),
}

class ExtensionManagerScreen : Screen() {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val back = LocalBackPress.currentOrThrow
        val router = LocalRouter.currentOrThrow
        val manager: ExtensionManager by injectLazy()
        val preferences: PreferencesHelper by injectLazy()
        val installed by manager.installedExtensionsFlow.collectAsState()
        val available by manager.availableExtensionsFlow.collectAsState()
        val untrusted by manager.untrustedExtensionsFlow.collectAsState()
        val scope = rememberCoroutineScope()
        var selectedTab by remember { mutableStateOf(ExtensionTab.INSTALLED) }
        var query by remember { mutableStateOf("") }
        var refreshing by remember { mutableStateOf(false) }
        var pendingTrust by remember { mutableStateOf<Extension.Untrusted?>(null) }
        var trustFailure by remember { mutableStateOf<String?>(null) }
        var trusting by remember { mutableStateOf(false) }
        var pendingUninstall by remember { mutableStateOf<Extension?>(null) }
        val progress = remember { mutableStateMapOf<String, InstallStep>() }

        LaunchedEffect(Unit) {
            if (available.isEmpty()) {
                refreshing = true
                manager.findAvailableExtensions()
                refreshing = false
            }
        }

        val updates = installed.filter { it.hasUpdate }
        val visibleItems: List<Extension> = when (selectedTab) {
            ExtensionTab.INSTALLED -> installed.filterNot { it.hasUpdate } + untrusted
            ExtensionTab.AVAILABLE -> available.filter { candidate ->
                installed.none { it.pkgName == candidate.pkgName } &&
                    untrusted.none { it.pkgName == candidate.pkgName } &&
                    (preferences.showNsfwSources().get() || !candidate.isNsfw) &&
                    candidate.lang in preferences.enabledLanguages().get()
            }
            ExtensionTab.UPDATES -> updates
            ExtensionTab.UNTRUSTED -> untrusted
        }.filter { it.name.contains(query, ignoreCase = true) }
            .sortedBy { it.name.lowercase() }

        RykoScaffold(
            title = "Extensions",
            appBarType = AppBarType.SMALL,
            onNavigationIconClicked = back,
            scrollBehavior = enterAlwaysAppBarScrollBehavior(),
            actions = {
                IconButton(onClick = {
                    router.pushController(ExtensionRepoController().withFadeTransaction())
                }) {
                    Icon(Icons.Outlined.Language, contentDescription = "Extension repositories")
                }
                IconButton(onClick = {
                    router.pushController(ExtensionFilterController().withFadeTransaction())
                }) {
                    Icon(Icons.Outlined.FilterList, contentDescription = "Filter languages")
                }
                IconButton(onClick = {
                    refreshing = true
                    scope.launch {
                        manager.findAvailableExtensions()
                        refreshing = false
                    }
                }) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.Refresh, contentDescription = "Refresh extensions")
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    placeholder = { Text("Search extensions") },
                    shape = RoundedCornerShape(24.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExtensionTab.entries.forEach { tab ->
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            label = {
                                Text(
                                    when (tab) {
                                        ExtensionTab.INSTALLED -> "${tab.label} ${installed.size + untrusted.size}"
                                        ExtensionTab.AVAILABLE -> "${tab.label} ${available.size}"
                                        ExtensionTab.UPDATES -> "${tab.label} ${updates.size}"
                                        ExtensionTab.UNTRUSTED -> "${tab.label} ${untrusted.size}"
                                    },
                                )
                            },
                        )
                    }
                }

                if (selectedTab == ExtensionTab.UPDATES && updates.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                updates.forEach { extension ->
                                    val candidate = available.find { it.pkgName == extension.pkgName } ?: return@forEach
                                    scope.launch {
                                        manager.installExtension(ExtensionManager.ExtensionInfo(candidate), this).collect {
                                            progress[extension.pkgName] = it.first
                                        }
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.Update, contentDescription = null)
                            Text("  Update all")
                        }
                    }
                }

                if (refreshing && visibleItems.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (visibleItems.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Extension, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Nothing here yet", style = MaterialTheme.typography.titleMedium)
                            Text(
                                when (selectedTab) {
                                    ExtensionTab.INSTALLED -> "Your installed extensions will appear here."
                                    ExtensionTab.AVAILABLE -> "No available extensions match your filters."
                                    ExtensionTab.UPDATES -> "All installed extensions are up to date."
                                    ExtensionTab.UNTRUSTED -> "No untrusted extensions."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(visibleItems, key = { it.pkgName }) { extension ->
                            ExtensionCard(
                                extension = extension,
                                installStep = progress[extension.pkgName],
                                onInstall = {
                                    if (extension is Extension.Available) scope.launch {
                                        manager.installExtension(ExtensionManager.ExtensionInfo(extension), this).collect {
                                            progress[extension.pkgName] = it.first
                                        }
                                    }
                                },
                                onUpdate = {
                                    val candidate = available.find { it.pkgName == extension.pkgName }
                                    if (candidate != null) scope.launch {
                                        manager.installExtension(ExtensionManager.ExtensionInfo(candidate), this).collect {
                                            progress[extension.pkgName] = it.first
                                        }
                                    }
                                },
                                onDetails = {
                                    if (extension is Extension.Installed) {
                                        router.pushController(eu.kanade.tachiyomi.ui.extension.details.ExtensionDetailsController(extension.pkgName).withFadeTransaction())
                                    }
                                },
                                onTrust = { pendingTrust = extension as? Extension.Untrusted; trustFailure = null },
                                onUninstall = { pendingUninstall = extension },
                            )
                        }
                    }
                }
            }
        }

        pendingTrust?.let { extension ->
            AlertDialog(
                onDismissRequest = { pendingTrust = null },
                icon = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                title = { Text("Trust extension?") },
                text = { Text(trustFailure ?: "Trusting ${extension.name} allows its sources and code to run. Only trust extensions from repositories you recognize.") },
                confirmButton = {
                    TextButton(
                        enabled = !trusting,
                        onClick = {
                            scope.launch {
                                trusting = true
                                val loaded = runCatching {
                                    manager.trust(extension.pkgName, extension.versionCode, extension.signatureHash)
                                }.getOrDefault(false)
                                trusting = false
                                if (loaded) {
                                    pendingTrust = null
                                    trustFailure = null
                                } else {
                                    trustFailure = "Ryko saved the trust decision, but couldn't load this extension's sources. It remains listed so the failure isn't hidden. Check the extension's API compatibility and app logs."
                                }
                            }
                        },
                    ) { Text(if (trusting) "Loading…" else "Trust") }
                },
                dismissButton = { TextButton(onClick = { pendingTrust = null }) { Text("Cancel") } },
            )
        }

        pendingUninstall?.let { extension ->
            AlertDialog(
                onDismissRequest = { pendingUninstall = null },
                title = { Text("Uninstall extension?") },
                text = { Text("Remove ${extension.name} and its sources from Ryko?") },
                confirmButton = {
                    TextButton(onClick = {
                        manager.uninstallExtension(extension.pkgName)
                        pendingUninstall = null
                    }) { Text("Uninstall") }
                },
                dismissButton = { TextButton(onClick = { pendingUninstall = null }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun ExtensionCard(
    extension: Extension,
    installStep: InstallStep?,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onDetails: () -> Unit,
    onTrust: () -> Unit,
    onUninstall: () -> Unit,
) {
    val installed = extension is Extension.Installed
    val untrusted = extension is Extension.Untrusted
    val updating = installStep != null && installStep !in listOf(InstallStep.Installed, InstallStep.Done, InstallStep.Error)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    modifier = Modifier.size(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = if (untrusted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val iconModel: Any? = when (extension) {
                            is Extension.Installed -> extension.icon
                            is Extension.Available -> extension.iconUrl.takeIf { it.isNotBlank() }
                            is Extension.Untrusted -> null
                        }
                        if (iconModel != null && !untrusted) {
                            AsyncImage(
                                model = iconModel,
                                contentDescription = "${extension.name} icon",
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Fit,
                            )
                        } else {
                            Icon(
                                imageVector = if (untrusted) Icons.Outlined.Warning else Icons.Outlined.Extension,
                                contentDescription = null,
                                tint = if (untrusted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(extension.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${extension.versionName} · ${extension.lang ?: "Unknown language"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (extension.isNsfw) {
                        AssistChip(onClick = {}, label = { Text("NSFW") }, leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) })
                    }
                }
                when {
                    untrusted -> AssistChip(onClick = onTrust, label = { Text("Untrusted") }, leadingIcon = { Icon(Icons.Outlined.Warning, contentDescription = null) })
                    extension is Extension.Installed && extension.hasUpdate -> AssistChip(onClick = {}, label = { Text("Update") }, leadingIcon = { Icon(Icons.Outlined.Update, contentDescription = null) })
                    installed -> AssistChip(onClick = {}, label = { Text("Installed") }, leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) })
                    else -> AssistChip(onClick = {}, label = { Text("Available") }, leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) })
                }
            }
            if (updating) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(installStep?.name?.lowercase()?.replaceFirstChar { it.uppercase() }.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    untrusted -> FilledTonalButton(onClick = onTrust, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.VerifiedUser, contentDescription = null)
                        Text("  Trust")
                    }
                    extension is Extension.Available -> FilledTonalButton(onClick = onInstall, modifier = Modifier.weight(1f), enabled = !updating) {
                        Icon(Icons.Outlined.Download, contentDescription = null)
                        Text("  Install")
                    }
                    extension is Extension.Installed && extension.hasUpdate -> FilledTonalButton(onClick = onUpdate, modifier = Modifier.weight(1f), enabled = !updating) {
                        Icon(Icons.Outlined.Update, contentDescription = null)
                        Text("  Update")
                    }
                    extension is Extension.Installed -> FilledTonalButton(onClick = onDetails, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Settings, contentDescription = null)
                        Text("  Details")
                    }
                }
                if (installed) {
                    IconButton(onClick = onUninstall) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Uninstall extension", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
