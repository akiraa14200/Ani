package ryko.presentation.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.track.anilist.AnilistCatalogueApi
import eu.kanade.tachiyomi.data.track.anilist.CatalogueManga
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.manga.MangaDetailsController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import ryko.presentation.manga.components.MangaCover

class HomeController : BaseComposeController() {

    private val catalogueApi by lazy {
        AnilistCatalogueApi(
            Injekt.get<NetworkHelper>().client,
            Injekt.get<Json>(),
        )
    }

    @Composable
    override fun ScreenContent() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val manga = remember { mutableStateListOf<CatalogueManga>() }
        var selectedManga by remember { mutableStateOf<CatalogueManga?>(null) }
        var searchText by remember { mutableStateOf("") }
        var activeSearch by remember { mutableStateOf<String?>(null) }
        var page by remember { mutableStateOf(1) }
        var hasNextPage by remember { mutableStateOf(true) }
        var isLoading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var selectedTab by remember { mutableStateOf(0) }
        var synopsisExpanded by remember { mutableStateOf(false) }
        var showReadPicker by remember { mutableStateOf(false) }

        suspend fun loadPage(reset: Boolean) {
            if (isLoading) return
            isLoading = true
            error = null
            if (reset) {
                page = 1
                hasNextPage = true
            }
            try {
                val result = catalogueApi.getMangaPage(page, activeSearch)
                if (reset) manga.clear()
                manga.addAll(result.media.filterNot { item -> manga.any { it.id == item.id } })
                hasNextPage = result.hasNextPage
                page += 1
            } catch (e: Exception) {
                error = e.message ?: "Could not load AniList catalogue."
            } finally {
                isLoading = false
            }
        }

        LaunchedEffect(Unit) {
            loadPage(reset = true)
        }

        val selected = selectedManga
        if (selected != null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
            ) {
                TextButton(
                    onClick = {
                        selectedManga = null
                        selectedTab = 0
                        synopsisExpanded = false
                    },
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text("‹  Back to catalogue")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    MangaCover(
                        data = selected.coverImage.large,
                        modifier = Modifier.weight(0.38f),
                        ratio = 2f / 3f,
                        contentDescription = selected.title.userPreferred,
                    )
                    Column(modifier = Modifier.weight(0.62f)) {
                        Text(
                            text = selected.title.userPreferred,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "MANGA  •  ${selected.startDate?.year ?: "Unknown year"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "★  ${selected.averageScore?.let { "%.1f".format(it / 10f) } ?: "N/A"}   •   ${selected.popularity?.let { "Popularity $it" } ?: "AniList"}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = listOfNotNull(selected.format?.replace('_', ' '), selected.status?.replace('_', ' '), selected.chapters?.let { "$it chapters" }).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { showReadPicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Read")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/manga/${selected.id}")))
                        },
                    ) {
                        Text("AniList")
                    }
                }
                Spacer(Modifier.height(12.dp))
                TabRow(selectedTabIndex = selectedTab) {
                    listOf("Overview", "Cast", "Stats", "Social").forEachIndexed { index, label ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                when (selectedTab) {
                    0 -> {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text("SYNOPSIS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = selected.description?.replace(Regex("<[^>]*>"), "") ?: "No synopsis available.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 6,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = { synopsisExpanded = !synopsisExpanded }) {
                                    Text(if (synopsisExpanded) "Read less" else "Read more")
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("Information", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(10.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                InfoLine("Format", selected.format?.replace('_', ' ') ?: "Unknown")
                                InfoLine("Status", selected.status?.replace('_', ' ') ?: "Unknown")
                                InfoLine("Chapters", selected.chapters?.toString() ?: "Unknown")
                                InfoLine("Popularity", selected.popularity?.toString() ?: "Unknown")
                                InfoLine("Start date", listOfNotNull(selected.startDate?.year, selected.startDate?.month, selected.startDate?.day).joinToString("-").ifBlank { "Unknown" })
                                InfoLine("AniList ID", selected.id.toString())
                            }
                        }
                    }
                    1 -> Text("Character and staff information is not included in the public catalogue response yet.")
                    2 -> Text("AniList score: ${selected.averageScore?.let { "%.1f / 10".format(it / 10f) } ?: "Not rated"}\nPopularity: ${selected.popularity ?: "Unknown"}")
                    else -> Text("Social and community features will appear here when connected to an AniList account.")
                }
            }
            if (showReadPicker) {
                ExtensionReadPicker(
                    title = selected.title.userPreferred,
                    alternativeTitles = listOfNotNull(
                        selected.title.english,
                        selected.title.romaji,
                        selected.title.native,
                    ),
                    onDismiss = { showReadPicker = false },
                    onMangaSelected = { sourceManga ->
                        showReadPicker = false
                        router.pushController(
                            MangaDetailsController(
                                sourceManga,
                                fromCatalogue = true,
                                chapterListOnly = true,
                            ).withFadeTransaction(),
                        )
                    },
                )
            }
            return
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        ) {
            Text(
                text = "Discover manga",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
            )
            Text(
                text = "Explore the AniList manga catalogue",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Search manga") },
                )
                Button(
                    onClick = {
                        activeSearch = searchText.trim().ifBlank { null }
                        scope.launch { loadPage(reset = true) }
                    },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text("Search")
                }
            }

            when {
                error != null && manga.isEmpty() -> {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                    Button(onClick = { scope.launch { loadPage(reset = true) } }) { Text("Retry") }
                }
                manga.isEmpty() && isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(manga, key = { it.id }) { item ->
                            Card(
                                onClick = { selectedManga = item },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    MangaCover(
                                        data = item.coverImage.large,
                                        modifier = Modifier.fillMaxWidth(),
                                        ratio = 2f / 3f,
                                        contentDescription = item.title.userPreferred,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = item.title.userPreferred,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        minLines = 2,
                                    )
                                    Text(
                                        text = listOfNotNull(item.format?.replace('_', ' '), item.averageScore?.let { "${it}%" }).joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (hasNextPage) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Button(
                                    onClick = { scope.launch { loadPage(reset = false) } },
                                    enabled = !isLoading,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                ) {
                                    if (isLoading) CircularProgressIndicator()
                                    else Text("Load more")
                                }
                            }
                        }
                    }
                    if (error != null) {
                        Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
