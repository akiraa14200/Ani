package ryko.presentation.home

import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.track.anilist.AnilistCatalogueApi
import eu.kanade.tachiyomi.data.track.anilist.CatalogueManga
import eu.kanade.tachiyomi.data.track.anilist.RisingCatalogueItem
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.manga.MangaDetailsController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private enum class RisingPeriod(val label: String, val apiValue: String) { Weekly("Weekly", "7d"), Monthly("Monthly", "30d") }
private enum class RisingCategory(val label: String, val apiValue: String, val mediaType: String) {
    Anime("Anime", "ANIME", "ANIME"), Manga("Manga", "MANGA", "MANGA"),
    Manhwa("Manhwa", "MANHWA", "MANGA"), Manhua("Manhua", "MANHUA", "MANGA")
}
private enum class RisingSort(val label: String) { Rank("Ranking"), Growth("Growth"), Title("Title A–Z") }
private enum class RisingLayout { List, Grid }

class RisingController : BaseComposeController() {
    private var embeddedChapterMangaId: Long? = null

    private fun attachChapterList(container: android.widget.FrameLayout, manga: eu.kanade.tachiyomi.domain.manga.models.Manga) {
        val childRouter = getChildRouter(container, "rising-detail-chapters")
        if (embeddedChapterMangaId != manga.id) {
            childRouter.setRoot(
                com.bluelinelabs.conductor.RouterTransaction.with(
                    MangaDetailsController(manga, fromCatalogue = true, chapterListOnly = true),
                ),
            )
            embeddedChapterMangaId = manga.id
        }
    }

    private val catalogueApi by lazy { AnilistCatalogueApi(Injekt.get<NetworkHelper>().client, Injekt.get<Json>()) }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    override fun ScreenContent() {
        var period by rememberSaveable { mutableStateOf(RisingPeriod.Monthly) }
        var category by rememberSaveable { mutableStateOf(RisingCategory.Manhwa) }
        var entries by remember { mutableStateOf<List<RisingCatalogueItem>>(emptyList()) }
        var loading by remember { mutableStateOf(true) }
        var refreshing by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var refreshKey by remember { mutableIntStateOf(0) }
        var query by rememberSaveable { mutableStateOf("") }
        var sort by rememberSaveable { mutableStateOf(RisingSort.Rank) }
        var layout by rememberSaveable { mutableStateOf(RisingLayout.List) }
        var sortMenu by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<CatalogueManga?>(null) }
        var readPicker by remember { mutableStateOf(false) }
        var selectedChapterManga by remember { mutableStateOf<eu.kanade.tachiyomi.domain.manga.models.Manga?>(null) }
        val listState = rememberLazyListState()

        LaunchedEffect(period, category, refreshKey) {
            val hasData = entries.isNotEmpty()
            loading = !hasData
            refreshing = hasData
            error = null
            runCatching { catalogueApi.getRisingMedia(category.apiValue, period.apiValue, forceRefresh = refreshKey > 0) }
                .onSuccess { entries = it }
                .onFailure { error = it.message ?: "Unable to load Rising rankings." }
            loading = false
            refreshing = false
        }

        val visible = remember(entries, query, sort) {
            val filtered = entries.filter { query.isBlank() || it.media.title.userPreferred.contains(query.trim(), true) }
            when (sort) {
                RisingSort.Rank -> filtered
                RisingSort.Growth -> filtered.sortedByDescending { it.growth }
                RisingSort.Title -> filtered.sortedBy { it.media.title.userPreferred.lowercase() }
            }
        }

        selected?.let { media ->
            CatalogueDetail(
                media = media, type = category.mediaType, catalogueApi = catalogueApi,
                onBack = { selected = null; selectedChapterManga = null; embeddedChapterMangaId = null },
                onRead = { readPicker = true },
                selectedChapterManga = selectedChapterManga,
                onChapterHostReady = ::attachChapterList,
            )
            if (readPicker && category.mediaType == "MANGA") {
                ExtensionReadPicker(
                    title = media.title.userPreferred,
                    alternativeTitles = listOfNotNull(media.title.english, media.title.romaji, media.title.native),
                    onDismiss = { readPicker = false },
                    onMangaSelected = { manga ->
                        readPicker = false
                        selectedChapterManga = manga
                    },
                )
            }
            return
        }

        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { refreshKey++ },
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.IndicatorBox(
                    state = pullState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    elevation = 0.dp,
                ) {
                    CircularWavyProgressIndicator(
                        progress = { if (refreshing) Float.NaN else pullState.distanceFraction },
                        modifier = Modifier.size(38.dp),
                    )
                }
            },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "rising-controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { router.popCurrentController() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                            Column(Modifier.weight(1f)) {
                                Text("RYKO", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Text("RISING", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
                            }
                            IconButton(onClick = { refreshKey++ }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
                            Box {
                                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Default.Sort, contentDescription = "Sort") }
                                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                    RisingSort.entries.forEach { option ->
                                        DropdownMenuItem(text = { Text(option.label) }, onClick = { sort = option; sortMenu = false })
                                    }
                                }
                            }
                        }
                        Text("Discover the titles gaining momentum.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            RisingPeriod.entries.forEachIndexed { index, option ->
                                SegmentedButton(
                                    selected = period == option, onClick = { period = option },
                                    shape = SegmentedButtonDefaults.itemShape(index, RisingPeriod.entries.size),
                                    label = { Text(option.label) },
                                )
                            }
                        }
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(RisingCategory.entries, key = { it.name }) { option ->
                                FilterChip(selected = category == option, onClick = { category = option }, label = { Text(option.label) })
                            }
                        }
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                            singleLine = true, leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            placeholder = { Text("Search in Rising") }, shape = MaterialTheme.shapes.extraLarge,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(period.label.uppercase() + " " + category.label.uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(visible.size.toString() + " titles", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { layout = RisingLayout.List }) {
                                Icon(Icons.Default.ViewList, contentDescription = "List layout", tint = if (layout == RisingLayout.List) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { layout = RisingLayout.Grid }) {
                                Icon(Icons.Default.GridView, contentDescription = "Grid layout", tint = if (layout == RisingLayout.Grid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (loading) {
                    item(key = "rising-loading") {
                        Box(Modifier.fillMaxWidth().padding(44.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularWavyProgressIndicator()
                                Text("Loading verified growth rankings…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else if (error != null && entries.isEmpty()) {
                    item(key = "rising-error") {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Rising data unavailable", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(error.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer)
                                Button(onClick = { refreshKey++ }) { Text("Try again") }
                            }
                        }
                    }
                } else if (visible.isEmpty()) {
                    item(key = "rising-empty") {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("No matching titles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(if (query.isNotBlank()) "Try another search term." else "No qualifying growth titles were returned for this category and period yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    if (query.isBlank() && sort == RisingSort.Rank && layout == RisingLayout.List) {
                        item(key = "rising-top-three") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("TOP 3 RISING", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    itemsIndexed(visible.take(3), key = { _, entry -> entry.media.id }) { index, entry ->
                                        Card(onClick = { selected = entry.media }, modifier = Modifier.width(148.dp), shape = RoundedCornerShape(22.dp)) {
                                            Column {
                                                Box {
                                                    AsyncImage(entry.media.coverImage.large, entry.media.title.userPreferred, Modifier.fillMaxWidth().aspectRatio(0.72f), contentScale = ContentScale.Crop)
                                                    Text("#" + (index + 1), Modifier.align(Alignment.TopStart).padding(10.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 5.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Black)
                                                }
                                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(entry.media.title.userPreferred, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                    Text("+" + entry.growth.toLong() + " MAL members", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (layout == RisingLayout.List) {
                        itemsIndexed(visible, key = { _, entry -> entry.media.id }) { index, entry ->
                            RisingListItem(index + 1, entry) { selected = entry.media }
                        }
                    } else {
                        items(visible.chunked(2), key = { it.firstOrNull()?.media?.id ?: 0 }) { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEachIndexed { _, entry ->
                                    Card(onClick = { selected = entry.media }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(22.dp)) {
                                        Column {
                                            AsyncImage(entry.media.coverImage.large, entry.media.title.userPreferred, Modifier.fillMaxWidth().aspectRatio(0.72f), contentScale = ContentScale.Crop)
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text("#" + (visible.indexOf(entry) + 1), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Black)
                                                Text(entry.media.title.userPreferred, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                                Text("+" + entry.growth.toLong() + " MAL members", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                item(key = "rising-about") {
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(" HOW RYKO RISING WORKS", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Text("Ranked by measured MyAnimeList member growth over the selected 7-day or 30-day window. Tenrai refreshes these rankings daily; Ryko matches each result to its AniList ID for artwork and navigation.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RisingListItem(rank: Int, entry: RisingCatalogueItem, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#" + rank, Modifier.width(42.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            AsyncImage(entry.media.coverImage.large, entry.media.title.userPreferred, Modifier.size(58.dp, 78.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(entry.media.title.userPreferred, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("+" + entry.growth.toLong() + " MAL members", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Text("AniList ID " + entry.media.id + " · MAL ID " + (entry.media.idMal ?: "—"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun RisingHomeSection(
    media: List<CatalogueManga>,
    onOpenRising: () -> Unit,
    onMediaClick: (CatalogueManga) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "지금! 인기 급상승 TOP 30",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onOpenRising) {
                Text(
                    text = "›",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
        }

        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(media.take(30), key = { _, item -> item.id }) { index, item ->
                val rank = index + 1
                Box(
                    modifier = Modifier
                        .width(132.dp)
                        .height(188.dp)
                        .clickable { onMediaClick(item) },
                ) {
                    AsyncImage(
                        model = item.coverImage.large,
                        contentDescription = item.title.userPreferred,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    val fontSize = if (rank < 10) 52.sp else 42.sp
                    val outlineWidth = if (rank < 10) 11f else 9f
                    val rankText = rank.toString()
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = (-4).dp, y = 18.dp),
                    ) {
                        Text(
                            text = rankText,
                            style = androidx.compose.ui.text.TextStyle(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
                                fontSize = fontSize,
                                lineHeight = fontSize,
                                fontWeight = FontWeight.Black,
                                color = Color.Black,
                                drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = outlineWidth,
                                    join = androidx.compose.ui.graphics.StrokeJoin.Round,
                                    miter = 10f,
                                ),
                            ),
                        )
                        Text(
                            text = rankText,
                            style = androidx.compose.ui.text.TextStyle(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
                                fontSize = fontSize,
                                lineHeight = fontSize,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                            ),
                        )
                    }
                }
            }
        }
    }
}
