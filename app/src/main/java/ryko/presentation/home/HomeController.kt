package ryko.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.track.anilist.AnilistCatalogueApi
import eu.kanade.tachiyomi.data.track.anilist.CatalogueManga
import eu.kanade.tachiyomi.data.track.anilist.AiringEpisode
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.manga.MangaDetailsController
import eu.kanade.tachiyomi.ui.source.BrowseController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import ryko.presentation.manga.components.MangaCover

private enum class HomeMode { Anime, Manga }

class HomeController : BaseComposeController() {

    private val catalogueApi by lazy {
        AnilistCatalogueApi(Injekt.get<NetworkHelper>().client, Injekt.get<Json>())
    }
    private val carouselRepository by lazy {
        GoogleSheetCarouselRepository(Injekt.get<NetworkHelper>().client, catalogueApi)
    }

    @Composable
    override fun ScreenContent() {
        var mode by rememberSaveable { mutableStateOf(HomeMode.Anime) }
        val animeState = rememberLazyListState()
        val mangaState = rememberLazyListState()
        val animeFeedState = remember { HomeFeedState() }
        val mangaFeedState = remember { HomeFeedState() }
        var selectedMedia by remember { mutableStateOf<CatalogueManga?>(null) }
        var selectedMediaType by remember { mutableStateOf("ANIME") }
        var showReadPicker by remember { mutableStateOf(false) }

        val selected = selectedMedia
        if (selected != null) {
            CatalogueDetail(
                media = selected,
                type = selectedMediaType,
                onBack = { selectedMedia = null },
                onRead = { showReadPicker = true },
            )
            if (showReadPicker && selectedMediaType == "MANGA") {
                ExtensionReadPicker(
                    title = selected.title.userPreferred,
                    alternativeTitles = listOfNotNull(selected.title.english, selected.title.romaji, selected.title.native),
                    onDismiss = { showReadPicker = false },
                    onMangaSelected = { sourceManga ->
                        showReadPicker = false
                        router.pushController(
                            MangaDetailsController(sourceManga, fromCatalogue = true, chapterListOnly = true)
                                .withFadeTransaction(),
                        )
                    },
                )
            }
            return
        }

        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.58f),
                    ) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth().padding(4.dp),
                        ) {
                            HomeMode.entries.forEachIndexed { index, item ->
                                SegmentedButton(
                                    selected = mode == item,
                                    onClick = { mode = item },
                                    shape = SegmentedButtonDefaults.itemShape(index = index, count = HomeMode.entries.size),
                                    label = {
                                        Text(
                                            if (item == HomeMode.Anime) "Anime" else "Manga",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    androidx.compose.material3.FilledTonalIconButton(
                        onClick = { router.pushController(BrowseController().withFadeTransaction()) },
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Search catalogue")
                    }
                }
            }

            when (mode) {
                HomeMode.Anime -> AniListHomeFeed(
                    type = "ANIME",
                    listState = animeState,
                    feedState = animeFeedState,
                    catalogueApi = catalogueApi,
                    carouselRepository = carouselRepository,
                    onSearch = { router.pushController(BrowseController().withFadeTransaction()) },
                    onBrowse = { router.pushController(BrowseController().withFadeTransaction()) },
                    onMediaClick = { media -> selectedMedia = media; selectedMediaType = "ANIME" },
                )
                HomeMode.Manga -> AniListHomeFeed(
                    type = "MANGA",
                    listState = mangaState,
                    feedState = mangaFeedState,
                    catalogueApi = catalogueApi,
                    carouselRepository = carouselRepository,
                    onSearch = { router.pushController(BrowseController().withFadeTransaction()) },
                    onBrowse = { router.pushController(BrowseController().withFadeTransaction()) },
                    onMediaClick = { media -> selectedMedia = media; selectedMediaType = "MANGA" },
                )
            }
        }
    }
}

private class HomeFeedState {
    var trending by mutableStateOf<List<CatalogueManga>>(emptyList())
    var popular by mutableStateOf<List<CatalogueManga>>(emptyList())
    var updated by mutableStateOf<List<CatalogueManga>>(emptyList())
    var slides by mutableStateOf<List<CarouselMedia>>(emptyList())
    var airingEpisodes by mutableStateOf<List<AiringEpisode>>(emptyList())
    var airingLoading by mutableStateOf(true)
    var loading by mutableStateOf(true)
    var refreshing by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var carouselLoading by mutableStateOf(true)
    var refreshToken by mutableStateOf(0)
}

@Composable
private fun AniListHomeFeed(
    type: String,
    listState: LazyListState,
    feedState: HomeFeedState,
    catalogueApi: AnilistCatalogueApi,
    carouselRepository: GoogleSheetCarouselRepository,
    onSearch: () -> Unit,
    onBrowse: () -> Unit,
    onMediaClick: (CatalogueManga) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val trending = feedState.trending
    val popular = feedState.popular
    val updated = feedState.updated
    val slides = feedState.slides
    val airingEpisodes = feedState.airingEpisodes
    val airingLoading = feedState.airingLoading
    val loading = feedState.loading
    val refreshing = feedState.refreshing
    val error = feedState.error
    val carouselLoading = feedState.carouselLoading
    val refreshToken = feedState.refreshToken

    suspend fun load(force: Boolean) {
        val initial = trending.isEmpty() && popular.isEmpty() && updated.isEmpty()
        if (initial) feedState.loading = true else feedState.refreshing = true
        feedState.error = null
        val failures = mutableListOf<String>()
        runCatching { catalogueApi.discover(type, "TRENDING_DESC", force) }
            .onSuccess { feedState.trending = it }
            .onFailure { failures += "Trending: ${it.message ?: "unavailable"}" }
        runCatching { catalogueApi.discover(type, "POPULARITY_DESC", force) }
            .onSuccess { feedState.popular = it }
            .onFailure { failures += "Popular: ${it.message ?: "unavailable"}" }
        runCatching { catalogueApi.discover(type, "UPDATED_AT_DESC", force) }
            .onSuccess { feedState.updated = it }
            .onFailure { failures += "Recently updated: ${it.message ?: "unavailable"}" }
        if (type == "ANIME") {
            feedState.airingLoading = true
            val now = System.currentTimeMillis() / 1000L
            runCatching { catalogueApi.getAiringSchedule(now, now + 7L * 24L * 60L * 60L) }
                .onSuccess { feedState.airingEpisodes = it }
                .onFailure { feedState.airingEpisodes = emptyList() }
            feedState.airingLoading = false
        }
        feedState.error = failures.takeIf { it.size == 3 }?.joinToString("\n")
        feedState.loading = false
        feedState.refreshing = false
    }

    LaunchedEffect(type, refreshToken) {
        load(force = refreshToken > 0)
    }
    LaunchedEffect(type, refreshToken) {
        feedState.carouselLoading = true
        feedState.slides = runCatching { carouselRepository.load(type, forceRefresh = refreshToken > 0) }.getOrDefault(emptyList())
        feedState.carouselLoading = false
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(top = 10.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "refresh-$type") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                IconButton(onClick = { feedState.refreshToken++ }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh catalogue")
                }
            }
        }

        item(key = "hero-$type") {
            HomeHeroCarousel(
                slides = slides,
                loading = carouselLoading,
                onSlideClick = { id ->
                    (trending + popular + updated).firstOrNull { it.id == id.toLong() }?.let(onMediaClick)
                        ?: run {
                            scope.launch {
                                runCatching { catalogueApi.getMediaByIds(type, listOf(id)) }
                                    .getOrNull()?.firstOrNull()?.let(onMediaClick)
                            }
                        }
                },
                onExplore = onBrowse,
            )
        }

        if (loading && trending.isEmpty() && popular.isEmpty() && updated.isEmpty()) {
            item(key = "loading-$type") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }

        if (error != null && trending.isEmpty() && popular.isEmpty() && updated.isEmpty()) {
            item(key = "error-$type") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Catalogue unavailable", style = MaterialTheme.typography.titleMedium)
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { feedState.refreshToken++ }) { Text("Try again") }
                }
            }
        }

        if (trending.isNotEmpty()) {
            item(key = "trending-$type") {
                HomePosterSection("Trending", trending, onBrowse) { onMediaClick(it) }
            }
        }
        if (type == "ANIME") {
            item(key = "airing-schedule-$type") {
                AiringScheduleSection(
                    episodes = airingEpisodes,
                    loading = airingLoading,
                    onMediaClick = { id ->
                        scope.launch {
                            runCatching { catalogueApi.getMediaByIds("ANIME", listOf(id.toInt())) }
                                .getOrNull()?.firstOrNull()?.let(onMediaClick)
                        }
                    },
                )
            }
        }
        if (popular.isNotEmpty()) {
            item(key = "popular-$type") {
                HomePosterSection("Popular", popular, onBrowse) { onMediaClick(it) }
            }
        }
        if (updated.isNotEmpty()) {
            item(key = "updated-$type") {
                HomePosterSection("Recently Updated", updated, onBrowse) { onMediaClick(it) }
            }
        }
        if (!loading && trending.isEmpty() && popular.isEmpty() && updated.isEmpty() && error == null) {
            item(key = "empty-$type") {
                Text("No catalogue titles are available right now.", modifier = Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AiringScheduleSection(
    episodes: List<AiringEpisode>,
    loading: Boolean,
    onMediaClick: (Long) -> Unit,
) {
    val today = remember { LocalDate.now() }
    var selectedDay by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var nowSeconds by remember { mutableStateOf(System.currentTimeMillis() / 1000L) }
    val selectedDate = LocalDate.ofEpochDay(selectedDay)
    val days = remember(today) { (0..6).map { today.plusDays(it.toLong()) } }
    val zone = remember { ZoneId.systemDefault() }
    val dayEpisodes = episodes.filter {
        Instant.ofEpochSecond(it.airingAt).atZone(zone).toLocalDate() == selectedDate
    }.sortedBy { it.airingAt }
    val releaseDays = remember(episodes, zone) {
        episodes.map { Instant.ofEpochSecond(it.airingAt).atZone(zone).toLocalDate().toEpochDay() }.toSet()
    }
    val nextIndex = dayEpisodes.indexOfFirst { it.airingAt >= nowSeconds }
    val timelineState = rememberLazyListState()

    LaunchedEffect(Unit) {
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1000L
            delay(30_000)
        }
    }
    LaunchedEffect(expanded, selectedDay, nextIndex, dayEpisodes.size) {
        if (expanded && nextIndex >= 0) {
            timelineState.animateScrollToItem((nextIndex - 1).coerceAtLeast(0))
        } else if (expanded && dayEpisodes.isNotEmpty()) {
            timelineState.animateScrollToItem(dayEpisodes.lastIndex)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Anime Schedule", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("Your releases, in real time", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text("7 DAYS", modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(days, key = { it.toEpochDay() }) { day ->
                val epochDay = day.toEpochDay()
                val selected = epochDay == selectedDay
                val count = episodes.count { Instant.ofEpochSecond(it.airingAt).atZone(zone).toLocalDate() == day }
                Surface(
                    onClick = { selectedDay = epochDay; expanded = false },
                    shape = RoundedCornerShape(18.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(
                        Modifier.width(48.dp).padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())).uppercase(Locale.getDefault()), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Box(Modifier.size(5.dp).clip(CircleShape).background(
                            if (count > 0) {
                                if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                            } else Color.Transparent,
                        ))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    selectedDate.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()).withZone(zone).format(Instant.ofEpochSecond(nowSeconds)) + " local time",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("${dayEpisodes.size} releases", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
            }
            dayEpisodes.isEmpty() -> Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    "No scheduled episodes for this day.",
                    modifier = Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                val visibleEpisodes = if (expanded) dayEpisodes else dayEpisodes.take(3)
                if (expanded) {
                    LazyColumn(
                        state = timelineState,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(max = 560.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(visibleEpisodes, key = { _, item -> item.id }) { index, episode ->
                            AiringTimelineRow(
                                episode = episode,
                                isNext = index == nextIndex,
                                isPast = episode.airingAt < nowSeconds,
                                zone = zone,
                                onClick = { onMediaClick(episode.media.id) },
                            )
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        visibleEpisodes.forEachIndexed { index, episode ->
                            AiringTimelineRow(
                                episode = episode,
                                isNext = index == nextIndex,
                                isPast = episode.airingAt < nowSeconds,
                                zone = zone,
                                onClick = { onMediaClick(episode.media.id) },
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Show less  ↑" else "Expand full timeline  ↓", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AiringTimelineRow(
    episode: AiringEpisode,
    isNext: Boolean,
    isPast: Boolean,
    zone: ZoneId,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            Modifier.width(58.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                DateTimeFormatter.ofPattern("h:mm", Locale.getDefault()).withZone(zone).format(Instant.ofEpochSecond(episode.airingAt)),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (isNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                DateTimeFormatter.ofPattern("a", Locale.getDefault()).withZone(zone).format(Instant.ofEpochSecond(episode.airingAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.width(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.padding(top = 4.dp).size(if (isNext) 12.dp else 9.dp).clip(CircleShape)
                    .background(if (isPast) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary),
            )
            Box(
                Modifier.padding(top = 4.dp).width(if (isNext) 3.dp else 2.dp).height(84.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isPast) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)),
            )
        }
        Card(
            onClick = onClick,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isNext) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = episode.media.coverImage.large,
                    contentDescription = episode.media.title.userPreferred,
                    modifier = Modifier.width(64.dp).height(86.dp).clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        episode.media.title.userPreferred,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isNext) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("Episode ${episode.episode}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        when {
                            isPast -> "Released"
                            isNext -> "NEXT UP"
                            else -> "Upcoming"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeHeroCarousel(
    slides: List<CarouselMedia>,
    loading: Boolean,
    onSlideClick: (Int) -> Unit,
    onExplore: () -> Unit,
) {
    if (slides.isEmpty()) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(218.dp),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(
                Modifier.fillMaxSize().padding(22.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(if (loading) "LOADING DISCOVER" else "RYKO DISCOVERY", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Discover your next favourite", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(6.dp))
                Text("Explore trending titles from AniList.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onExplore) { Text("Explore now") }
            }
        }
        return
    }

    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { slides.size })
    LaunchedEffect(pagerState, slides.size) {
        if (slides.size > 1) {
            while (true) {
                delay(3_000)
                if (!pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % slides.size)
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 18.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val item = slides[page]
            var bannerFailed by remember(item.id) { mutableStateOf(false) }
            Card(
                onClick = { onSlideClick(item.id) },
                modifier = Modifier.fillMaxWidth().height(236.dp),
                shape = RoundedCornerShape(28.dp),
            ) {
                Box(Modifier.fillMaxSize()) {
                    val image = if (bannerFailed && item.fallbackBannerUrl.isNotBlank()) item.fallbackBannerUrl else item.bannerUrl
                    AsyncImage(
                        model = image,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onError = { if (!bannerFailed && item.fallbackBannerUrl.isNotBlank()) bannerFailed = true },
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0x55000000), Color(0x99000000))),
                        ),
                    )
                    Text(
                        item.title,
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            slides.forEachIndexed { index, _ ->
                Box(
                    Modifier.padding(horizontal = 3.dp).size(if (index == pagerState.currentPage) 8.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (index == pagerState.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
                )
            }
        }
    }
}

@Composable
private fun HomePosterSection(
    title: String,
    media: List<CatalogueManga>,
    onViewAll: () -> Unit,
    onMediaClick: (CatalogueManga) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            TextButton(onClick = onViewAll) { Text("View all") }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(media, key = { it.id }) { item ->
                Card(
                    onClick = { onMediaClick(item) },
                    modifier = Modifier.width(132.dp),
                    shape = RoundedCornerShape(20.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        MangaCover(
                            data = item.coverImage.large,
                            modifier = Modifier.fillMaxWidth(),
                            ratio = 2f / 3f,
                            contentDescription = item.title.userPreferred,
                            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 0.dp, bottomEnd = 0.dp),
                        )
                        Text(
                            item.title.userPreferred,
                            modifier = Modifier.padding(horizontal = 9.dp).padding(bottom = 9.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            minLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogueDetail(
    media: CatalogueManga,
    type: String,
    onBack: () -> Unit,
    onRead: () -> Unit,
) {
    var synopsisExpanded by rememberSaveable(media.id) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val aniListUrl = "https://anilist.co/${if (type == "MANGA") "manga" else "anime"}/${media.id}"
    val isManga = type == "MANGA"
    val title = media.title.userPreferred
    val synopsis = media.description?.replace(Regex("<[^>]*>"), "")?.trim().orEmpty()
    val metadata = listOfNotNull(
        media.format?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() },
        media.status?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() },
        media.startDate?.year?.toString(),
        (if (isManga) media.chapters else media.episodes)?.let { if (isManga) "$it chapters" else "$it episodes" },
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "detail-hero-\${media.id}") {
            Box(Modifier.fillMaxWidth().height(264.dp)) {
                AsyncImage(
                    model = media.bannerImage?.takeIf { it.isNotBlank() } ?: media.coverImage.large,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0x33000000), Color(0x55000000), MaterialTheme.colorScheme.surface)),
                    ),
                )
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart).padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    TextButton(onClick = { uriHandler.openUri(aniListUrl) }) {
                        Text("Open AniList", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    shape = RoundedCornerShape(50),
                    color = Color(0xAA101418),
                    contentColor = Color.White,
                ) {
                    Text(
                        if (isManga) "MANGA" else "ANIME",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        item(key = "detail-heading-\${media.id}") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MangaCover(
                    data = media.coverImage.large,
                    modifier = Modifier.width(116.dp),
                    ratio = 2f / 3f,
                    contentDescription = title,
                    shape = RoundedCornerShape(20.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(media.title.native, media.title.romaji).distinct().firstOrNull().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Star, contentDescription = "AniList score", tint = Color(0xFFFFC34D))
                        Text(media.averageScore?.let { "%.1f".format(it / 10f) } ?: "N/A", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("AniList score", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(metadata.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item(key = "detail-actions-${media.id}") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { uriHandler.openUri(aniListUrl) },
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("Add to list", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                if (isManga) {
                    Button(
                        onClick = onRead,
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("Read", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = { uriHandler.openUri(aniListUrl) },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(50),
                    ) {
                        Text("Plan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item(key = "detail-meta-\${media.id}") {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AT A GLANCE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        metadata.forEach { value ->
                            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                Text(value, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (media.genres.isNotEmpty()) {
                        Text(media.genres.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item(key = "detail-tabs-\${media.id}") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp)); Text("Overview", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) }
                }
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Text("Information", modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        item(key = "detail-synopsis-\${media.id}") {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("SYNOPSIS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(
                        if (synopsis.isBlank()) "No synopsis available." else synopsis,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (synopsisExpanded) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (synopsis.length > 220) {
                        TextButton(onClick = { synopsisExpanded = !synopsisExpanded }) {
                            Text(if (synopsisExpanded) "Read less  ⌃" else "Read more  ⌄")
                        }
                    }
                }
            }
        }

        item(key = "detail-information-\${media.id}") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.width(4.dp).height(28.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary))
                    Text("Information", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailInfoRow("Format", media.format?.replace('_', ' ') ?: "Unknown")
                        DetailInfoRow("Status", media.status?.replace('_', ' ') ?: "Unknown")
                        DetailInfoRow("Start year", media.startDate?.year?.toString() ?: "Unknown")
                        DetailInfoRow(if (isManga) "Chapters" else "Episodes", (if (isManga) media.chapters else media.episodes)?.toString() ?: "Unknown")
                        DetailInfoRow("Popularity", media.popularity?.toString() ?: "Unknown")
                        if (media.genres.isNotEmpty()) DetailInfoRow("Genres", media.genres.joinToString(", "))
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
