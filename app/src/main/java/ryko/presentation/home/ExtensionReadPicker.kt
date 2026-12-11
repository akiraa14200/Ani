package ryko.presentation.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.tachiyomi.data.database.models.copyFrom
import eu.kanade.tachiyomi.data.database.models.create
import eu.kanade.tachiyomi.domain.manga.models.Manga
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ryko.domain.manga.interactor.GetManga
import ryko.domain.manga.interactor.InsertManga
import ryko.presentation.manga.components.MangaCover
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private data class ExtensionReadMatch(
    val source: CatalogueSource,
    val entries: List<SManga>,
)

@Composable
fun ExtensionReadPicker(
    title: String,
    alternativeTitles: List<String>,
    onDismiss: () -> Unit,
    onMangaSelected: (Manga) -> Unit,
) {
    val sourceManager = remember { Injekt.get<SourceManager>() }
    val getManga = remember { Injekt.get<GetManga>() }
    val insertManga = remember { Injekt.get<InsertManga>() }
    val scope = rememberCoroutineScope()
    var matches by remember { mutableStateOf<List<ExtensionReadMatch>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var hasInstalledSources by remember { mutableStateOf(true) }
    var expandedSource by remember { mutableStateOf<Long?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selecting by remember { mutableStateOf(false) }

    fun chooseEntry(source: CatalogueSource, entry: SManga) {
        if (selecting) return
        selecting = true
        scope.launch {
            try {
                val local = getManga.awaitByUrlAndSource(entry.url, source.id) ?:
                    Manga.create(entry.url, entry.title, source.id).also { manga ->
                        manga.copyFrom(entry)
                        manga.id = insertManga.await(manga)
                    }
                onMangaSelected(local)
            } catch (error: Exception) {
                errorMessage = error.message ?: "Could not open this entry. Try another result."
                selecting = false
            }
        }
    }

    LaunchedEffect(title, alternativeTitles) {
        loading = true
        errorMessage = null
        val sources = sourceManager.getCatalogueSources()
            .sortedBy { "${it.name} (${it.lang})" }
        hasInstalledSources = sources.isNotEmpty()
        if (sources.isEmpty()) {
            matches = emptyList()
            loading = false
            return@LaunchedEffect
        }

        val queries = (listOf(title) + alternativeTitles)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinctBy { it.lowercase() }
            .take(4)
        val semaphore = Semaphore(4)
        matches = coroutineScope {
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        val found = mutableListOf<SManga>()
                        for (query in queries) {
                            val page = runCatching {
                                withContext(Dispatchers.IO) {
                                    source.getSearchManga(1, query, source.getFilterList())
                                }
                            }.getOrNull()
                            page?.mangas.orEmpty().forEach { manga ->
                                if (found.none { it.url == manga.url }) found += manga
                            }
                        }
                        if (found.isEmpty()) null else ExtensionReadMatch(source, found.take(12))
                    }
                }
            }.awaitAll().filterNotNull().sortedBy { it.source.name.lowercase() }
        }
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 560.dp).heightIn(min = 240.dp, max = 760.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Choose an extension with a matching entry",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                when {
                    loading -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text("Searching installed extensions…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    !hasInstalledSources -> {
                        GuideCard(
                            heading = "No compatible extensions installed",
                            body = "Install a manga extension first. Open Browse → Extensions, install a source, then return here and tap Read again.",
                        )
                    }
                    matches.isEmpty() -> {
                        GuideCard(
                            heading = "No matching entries found",
                            body = "None of your installed extensions returned this title. Install or enable more compatible extensions in Browse → Extensions, then try again.",
                        )
                    }
                    else -> {
                        Text(
                            text = "${matches.size} EXTENSIONS FOUND",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(matches, key = { it.source.id }) { match ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().animateContentSize(),
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (expandedSource == match.source.id) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        },
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            expandedSource = if (expandedSource == match.source.id) null else match.source.id
                                        }.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(match.source.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                text = "${match.source.lang.uppercase()}  •  ${match.entries.size} entr${if (match.entries.size == 1) "y" else "ies"}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            if (expandedSource == match.source.id) "▲" else "▼",
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    AnimatedVisibility(visible = expandedSource == match.source.id) {
                                        Column(
                                            modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            match.entries.forEach { entry ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth()
                                                        .clickable(enabled = !selecting) { chooseEntry(match.source, entry) }
                                                        .padding(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    MangaCover(
                                                        data = entry.thumbnail_url,
                                                        modifier = Modifier.size(width = 52.dp, height = 72.dp),
                                                        contentDescription = entry.title,
                                                    )
                                                    Spacer(Modifier.width(12.dp))
                                                    Text(
                                                        text = entry.title,
                                                        modifier = Modifier.weight(1f),
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (errorMessage != null) {
                    Text(errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error)
                }
                if (selecting) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally).size(22.dp))
                }
                if (!loading && hasInstalledSources && matches.isNotEmpty()) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}


@Composable
private fun GuideCard(
    heading: String,
    body: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
