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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AssistChip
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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import android.widget.FrameLayout
import android.content.Intent
import android.net.Uri
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.track.anilist.AnilistCatalogueApi
import eu.kanade.tachiyomi.data.track.anilist.CatalogueManga
import eu.kanade.tachiyomi.data.track.anilist.CatalogueCharacterEdge
import eu.kanade.tachiyomi.data.track.anilist.AiringEpisode
import eu.kanade.tachiyomi.domain.manga.models.Manga
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.manga.MangaDetailsController
import com.bluelinelabs.conductor.RouterTransaction
import eu.kanade.tachiyomi.ui.source.BrowseController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import ryko.data.DatabaseHandler
import ryko.domain.manga.interactor.GetManga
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
import ryko.presentation.components.RykoSectionHeader
import ryko.presentation.components.RykoStatusPill
import ryko.presentation.components.RykoOutlinedCard
import ryko.presentation.components.RykoSectionDivider

private enum class HomeMode { Anime, Manga }

private data class EmbeddedChapterListState(
    val totalCount: Int = 0,
    val visibleCount: Int = 0,
    val isLoading: Boolean = true,
    val error: String? = null,
)

class HomeController : BaseComposeController() {

    private var embeddedChapterMangaId: Long? = null
    private var embeddedChapterController: MangaDetailsController? = null
    // A Compose AndroidView can recreate its FrameLayout while the manga selection stays the same.
    // Track the actual host so a new Conductor child router never remains empty.
    private var embeddedChapterContainer: FrameLayout? = null
    private var activeProviderUrl: String? = null

    private fun attachChapterList(
        container: FrameLayout,
        manga: Manga,
        onChangeSource: () -> Unit,
        onStateChanged: (EmbeddedChapterListState) -> Unit,
    ) {
        val childRouter = getChildRouter(container, "catalogue-detail-chapters")
        val hostChanged = embeddedChapterContainer !== container
        val needsController = hostChanged ||
            embeddedChapterMangaId != manga.id ||
            embeddedChapterController == null

        if (needsController) {
            // Do not rely on the manga ID alone: the previous AndroidView host may have
            // been disposed, leaving its child router/controller attached to an old view.
            val controller = MangaDetailsController(
                manga,
                fromCatalogue = true,
                chapterListOnly = true,
                embeddedChapterList = true,
            )
            controller.onChapterListStateChanged = { total, visible, loading, error ->
                onStateChanged(EmbeddedChapterListState(total, visible, loading, error))
            }
            controller.onChangeSourceRequested = onChangeSource
            childRouter.setRoot(RouterTransaction.with(controller))
            embeddedChapterController = controller
            embeddedChapterMangaId = manga.id
            embeddedChapterContainer = container
        } else {
            embeddedChapterController?.onChapterListStateChanged = { total, visible, loading, error ->
                onStateChanged(EmbeddedChapterListState(total, visible, loading, error))
            }
            embeddedChapterController?.onChangeSourceRequested = onChangeSource
        }
    }

    private fun refreshEmbeddedChapterList() {
        embeddedChapterController?.refreshEmbeddedChapterList()
    }

    private fun showEmbeddedChapterSortFilter() {
        embeddedChapterController?.showEmbeddedChapterSortFilter()
    }

    private val mangaLinksHandler by lazy { Injekt.get<DatabaseHandler>() }
    private val linkedMangaInteractor by lazy { Injekt.get<GetManga>() }
    private val linkedSourceManager by lazy { Injekt.get<SourceManager>() }

    private data class LinkedMangaRecord(
        val mangaId: Long,
        val sourceId: Long,
        val createdAt: Long,
    )

    private suspend fun findLinkedManga(mediaId: Long): Manga? {
        val link = mangaLinksHandler.awaitOneOrNull {
            ryko_manga_linksQueries.selectByAniListMediaId(mediaId) { _, _, mangaId, sourceId, _, _, _, createdAt, _ ->
                LinkedMangaRecord(mangaId, sourceId, createdAt)
            }
        } ?: return null
        if (linkedSourceManager.get(link.sourceId) !is CatalogueSource) return null
        return linkedMangaInteractor.awaitById(link.mangaId)?.takeIf { it.source == link.sourceId }
    }

    private suspend fun saveLinkedManga(mediaId: Long, manga: Manga) {
        val mangaId = manga.id ?: return
        val now = System.currentTimeMillis()
        val existing = mangaLinksHandler.awaitOneOrNull {
            ryko_manga_linksQueries.selectByAniListMediaId(mediaId) { _, _, localId, sourceId, _, _, _, createdAt, _ ->
                LinkedMangaRecord(localId, sourceId, createdAt)
            }
        }
        val sourceName = linkedSourceManager.getOrStub(manga.source).name
        mangaLinksHandler.await(inTransaction = true) {
            ryko_manga_linksQueries.insert(
                anilistMediaId = mediaId,
                mangaId = mangaId,
                sourceId = manga.source,
                sourceUrl = manga.url,
                sourceTitle = manga.title,
                sourceName = sourceName,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
        }
    }

    private val catalogueApi by lazy {
        AnilistCatalogueApi(Injekt.get<NetworkHelper>().client, Injekt.get<Json>())
    }
    private val carouselRepository by lazy {
        GoogleSheetCarouselRepository(Injekt.get<NetworkHelper>().client, catalogueApi)
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)
        if (activeProviderUrl != null) {
            menu.add(Menu.NONE, R.id.action_open_provider, Menu.NONE, "Open provider").apply {
                setIcon(R.drawable.ic_language_24dp)
                // Keep the provider shortcut visible beside the other primary toolbar actions.
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_open_provider) {
            val url = activeProviderUrl ?: return true
            runCatching {
                activity?.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            return true
        }
        return super.onOptionsItemSelected(item)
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
        var showFindChaptersPicker by remember { mutableStateOf(false) }
        var selectedChapterManga by remember { mutableStateOf<Manga?>(null) }
        val screenScope = rememberCoroutineScope()

        val selected = selectedMedia
        LaunchedEffect(selected?.id) {
            selectedChapterManga = selected?.let { media ->
                runCatching { findLinkedManga(media.id) }.getOrNull()
            }
        }
        LaunchedEffect(selectedChapterManga?.id, selectedChapterManga?.source, selectedChapterManga?.url) {
            activeProviderUrl = selectedChapterManga?.let { manga ->
                runCatching {
                    (linkedSourceManager.get(manga.source) as? HttpSource)
                        ?.getMangaUrl(manga)
                        ?.let(Uri::parse)
                        ?.takeIf { it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrBlank() }
                        ?.toString()
                }.getOrNull()
            }
            activity?.invalidateOptionsMenu()
        }
        if (selected != null) {
            CatalogueDetail(
                media = selected,
                type = selectedMediaType,
                catalogueApi = catalogueApi,
                onBack = {
                    selectedMedia = null
                    selectedChapterManga = null
                    embeddedChapterMangaId = null
                    embeddedChapterController = null
                    embeddedChapterContainer = null
                },
                onRead = {
                    val linked = selectedChapterManga
                    if (linked != null) {
                        router.pushController(
                            MangaDetailsController(linked, fromCatalogue = true, chapterListOnly = true).withFadeTransaction(),
                        )
                    } else {
                        showReadPicker = true
                    }
                },
                onFindChapters = {
                    if (selectedChapterManga == null) showFindChaptersPicker = true
                },
                selectedChapterManga = selectedChapterManga,
                onChapterHostReady = ::attachChapterList,
                chapterListRefresh = ::refreshEmbeddedChapterList,
                chapterListSortFilter = ::showEmbeddedChapterSortFilter,
            )
            if ((showReadPicker || showFindChaptersPicker) && selectedMediaType == "MANGA") {
                ExtensionReadPicker(
                    title = selected.title.userPreferred,
                    alternativeTitles = listOfNotNull(selected.title.english, selected.title.romaji, selected.title.native),
                    onDismiss = {
                        showReadPicker = false
                        showFindChaptersPicker = false
                    },
                    onMangaSelected = { sourceManga ->
                        screenScope.launch { runCatching { saveLinkedManga(selected.id, sourceManga) } }
                        selectedChapterManga = sourceManga
                        val isFindChaptersAction = showFindChaptersPicker
                        showReadPicker = false
                        showFindChaptersPicker = false
                        if (isFindChaptersAction) {
                            // Find Chapters embeds the selected source's live chapter list in the AniList tab.
                            selectedChapterManga = sourceManga
                        } else {
                            // Read keeps the original separate Manga Details / Chapters destination.
                            router.pushController(
                                MangaDetailsController(sourceManga, fromCatalogue = true, chapterListOnly = true)
                                    .withFadeTransaction(),
                            )
                        }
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
                        onClick = { feedStateFor(mode, animeFeedState, mangaFeedState).refreshToken++ },
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh catalogue")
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

private fun feedStateFor(
    mode: HomeMode,
    animeState: HomeFeedState,
    mangaState: HomeFeedState,
): HomeFeedState = if (mode == HomeMode.Anime) animeState else mangaState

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
        RykoSectionHeader(
            title = "Anime Schedule",
            supportingText = "Your releases, in real time",
            modifier = Modifier.padding(horizontal = 18.dp),
            trailingContent = {
                RykoStatusPill(label = "7 DAYS")
            },
        )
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
                Text(
                    if (loading) "LOADING DISCOVER" else "RYKO DISCOVERY",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Discover your next favourite",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Explore trending titles from AniList.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onExplore) { Text("Explore now") }
            }
        }
        return
    }

    // Start near the middle of the pager and align the first virtual page to item 0.
    // The modulo is safe because the empty state returned above.
    val middlePage = Int.MAX_VALUE / 2
    val initialPage = middlePage - (middlePage % slides.size)
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = initialPage,
        pageCount = { Int.MAX_VALUE },
    )
    val selectedIndex = pagerState.currentPage % slides.size

    // Advance after three seconds of inactivity. A manual swipe takes priority;
    // the timer waits until the pager is idle before moving to the next slide.
    LaunchedEffect(pagerState, slides.size) {
        while (true) {
            delay(3_000)
            if (!pagerState.isScrollInProgress) {
                pagerState.animateScrollToPage(pagerState.currentPage + 1)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 46.dp),
            pageSpacing = (-28).dp,
            modifier = Modifier.fillMaxWidth().height(252.dp),
        ) { page ->
            val item = slides[page % slides.size]
            val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            val distance = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
            var bannerFailed by remember(item.id) { mutableStateOf(false) }

            Card(
                onClick = { onSlideClick(item.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(236.dp)
                    .graphicsLayer {
                        val scale = 1f - (distance * 0.28f)
                        scaleX = scale
                        scaleY = scale
                        rotationY = pageOffset * 18f
                        translationY = distance * 18.dp.toPx()
                        alpha = 1f - (distance * 0.42f)
                        cameraDistance = 12f * density
                    },
                shape = RoundedCornerShape(28.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 5.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Box(Modifier.fillMaxSize()) {
                    val image = if (bannerFailed && item.fallbackBannerUrl.isNotBlank()) {
                        item.fallbackBannerUrl
                    } else {
                        item.bannerUrl
                    }
                    AsyncImage(
                        model = image,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onError = {
                            if (!bannerFailed && item.fallbackBannerUrl.isNotBlank()) {
                                bannerFailed = true
                            }
                        },
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0x55000000),
                                    Color(0xB3000000),
                                ),
                            ),
                        ),
                    )
                    Text(
                        item.title,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.CenterHorizontally),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Text(
                text = "${selectedIndex + 1} / ${slides.size}",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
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
        RykoSectionHeader(
            title = title,
            modifier = Modifier.padding(horizontal = 18.dp),
            trailingContent = {
                TextButton(onClick = onViewAll) { Text("View all") }
            },
        )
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

private enum class CatalogueDetailTab { Overview, Cast, Chapters, Status, Social }

@Composable
private fun CatalogueDetail(
    media: CatalogueManga,
    type: String,
    catalogueApi: AnilistCatalogueApi,
    onBack: () -> Unit,
    onRead: () -> Unit,
    onFindChapters: () -> Unit,
    selectedChapterManga: Manga?,
    onChapterHostReady: (FrameLayout, Manga, () -> Unit, (EmbeddedChapterListState) -> Unit) -> Unit,
    chapterListRefresh: () -> Unit,
    chapterListSortFilter: () -> Unit,
) {
    var chapterListState by remember(media.id, selectedChapterManga?.id) { mutableStateOf(EmbeddedChapterListState()) }
    var synopsisExpanded by rememberSaveable(media.id) { mutableStateOf(false) }
    var selectedTab by rememberSaveable(media.id) { mutableStateOf(CatalogueDetailTab.Overview) }
    var cast by remember(media.id) { mutableStateOf<List<CatalogueCharacterEdge>>(emptyList()) }
    var castLoading by remember(media.id) { mutableStateOf(false) }
    var castError by remember(media.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val aniListUrl = "https://anilist.co/${if (type == "MANGA") "manga" else "anime"}/${media.id}"
    val isManga = type == "MANGA"
    val title = media.title.userPreferred
    val synopsis = media.description?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")?.replace("&quot;", "\"")?.trim().orEmpty()
    val metadata = listOfNotNull(
        media.format?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() },
        media.status?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() },
        media.startDate?.year?.toString(),
        (if (isManga) media.chapters else media.episodes)?.let { if (isManga) "$it chapters" else "$it episodes" },
    )

    LaunchedEffect(media.id, selectedTab) {
        if (selectedTab == CatalogueDetailTab.Cast && cast.isEmpty() && !castLoading && castError == null) {
            castLoading = true
            runCatching { catalogueApi.getMediaCharacters(media.id.toInt()) }
                .onSuccess { cast = it }
                .onFailure { castError = it.message ?: "Unable to load cast" }
            castLoading = false
        }
    }

    // Chapters is a dedicated full-height destination. The native RecyclerView is
    // no longer nested as a scrollable child inside the detail LazyColumn.
    if (selectedTab == CatalogueDetailTab.Chapters) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                androidx.compose.material3.FilledTonalIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (isManga) "Chapters" else "Episodes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isManga) {
                    TextButton(onClick = onRead) { Text("Read") }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CatalogueDetailTab.entries.forEach { tab ->
                    val corner by animateDpAsState(
                        targetValue = if (selectedTab == tab) 24.dp else 14.dp,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium,
                        ),
                        label = "detailTabShape",
                    )
                    val label = when (tab) {
                        CatalogueDetailTab.Overview -> "Overview"
                        CatalogueDetailTab.Cast -> "Cast"
                        CatalogueDetailTab.Chapters -> if (isManga) "Chapters" else "Episodes"
                        CatalogueDetailTab.Status -> "Status"
                        CatalogueDetailTab.Social -> "Social"
                    }
                    Surface(
                        onClick = { selectedTab = tab },
                        shape = RoundedCornerShape(corner),
                        color = if (selectedTab == tab) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (selectedTab == tab) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Text(
                            label,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }

            if (!isManga) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Episode information", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Total episodes: ${media.episodes?.toString() ?: "Not announced"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { uriHandler.openUri(aniListUrl) }) { Text("View on AniList") }
                }
            } else if (selectedChapterManga == null) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Find your chapters", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Choose a manga extension entry to continue.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = onFindChapters) { Text("Find chapters") }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            FrameLayout(viewContext).apply {
                                id = android.view.View.generateViewId()
                                clipChildren = false
                                clipToPadding = false
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            }
                        },
                        update = { container ->
                            onChapterHostReady(container, selectedChapterManga, onFindChapters) { state ->
                                chapterListState = state
                            }
                        },
                    )
                    if (chapterListState.isLoading && chapterListState.totalCount == 0) {
                        Column(
                            Modifier.align(Alignment.TopCenter).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.height(10.dp))
                            Text("Loading chapters…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    chapterListState.error?.let { message ->
                        Surface(
                            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(message, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .nestedScroll(rememberNestedScrollInteropConnection()),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "detail-hero-${media.id}") {
            val background = MaterialTheme.colorScheme.background
            Box(Modifier.fillMaxWidth().height(388.dp)) {
                Box(Modifier.fillMaxWidth().height(258.dp).align(Alignment.TopCenter)) {
                    AsyncImage(
                        model = media.bannerImage?.takeIf { it.isNotBlank() } ?: media.coverImage.large,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color(0x18000000),
                                0.38f to Color(0x33000000),
                                0.70f to background.copy(alpha = 0.78f),
                                1f to background,
                            ),
                        ),
                    )
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.TopStart).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.FilledTonalIconButton(
                            onClick = onBack,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color(0x660D1117), contentColor = Color.White),
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.FilledTonalIconButton(
                                onClick = { uriHandler.openUri(aniListUrl) },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color(0x660D1117), contentColor = Color.White),
                            ) { Icon(Icons.Default.FavoriteBorder, contentDescription = "Open favourites on AniList") }
                            androidx.compose.material3.FilledTonalIconButton(
                                onClick = {
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        setType("text/plain")
                                        putExtra(android.content.Intent.EXTRA_TEXT, "$title\n$aniListUrl")
                                    }
                                    context.startActivity(android.content.Intent.createChooser(send, "Share title"))
                                },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color(0x660D1117), contentColor = Color.White),
                            ) { Icon(Icons.Default.Share, contentDescription = "Share title") }
                        }
                    }
                    if (!isManga) {
                        media.trailer?.let { trailer ->
                            val trailerUrl = when (trailer.site?.lowercase()) {
                                "youtube" -> trailer.id?.let { "https://www.youtube.com/watch?v=$it" }
                                "dailymotion" -> trailer.id?.let { "https://www.dailymotion.com/video/$it" }
                                else -> null
                            }
                            if (trailerUrl != null) {
                                Surface(
                                    onClick = { uriHandler.openUri(trailerUrl) },
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 14.dp),
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xB30D1117),
                                    contentColor = Color.White,
                                ) {
                                    Row(Modifier.padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Text("Trailer", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MangaCover(
                        data = media.coverImage.large,
                        modifier = Modifier.width(116.dp).height(174.dp),
                        ratio = 2f / 3f,
                        contentDescription = title,
                        shape = RoundedCornerShape(20.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                        Text(
                            listOfNotNull(media.title.native, media.title.romaji).distinct().firstOrNull().orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(metadata.filter { it.isNotBlank() }.take(3).joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Star, contentDescription = "AniList score", tint = Color(0xFFFFC34D))
                            Text(media.averageScore?.let { "%.1f".format(it / 10f) } ?: "N/A", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                            Text("weighted", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(Icons.Default.Info, contentDescription = "AniList score", modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        item(key = "detail-actions-${media.id}") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { uriHandler.openUri(aniListUrl) },
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("＋  Add to list", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                if (isManga) {
                    OutlinedButton(
                        onClick = onRead,
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(Icons.Default.BookmarkBorder, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Read", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    OutlinedButton(
                        onClick = { uriHandler.openUri(aniListUrl) },
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(50),
                    ) {
                        Icon(Icons.Default.BookmarkBorder, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Plan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (!isManga && media.nextAiringEpisode != null) {
            item(key = "detail-next-episode-${media.id}") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Episode ${media.nextAiringEpisode.episode} airs in ${((media.nextAiringEpisode.airingAt - System.currentTimeMillis() / 1000L).coerceAtLeast(0L) / 86400)}d ${(((media.nextAiringEpisode.airingAt - System.currentTimeMillis() / 1000L).coerceAtLeast(0L) % 86400) / 3600)}h", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item(key = "detail-tabs-${media.id}") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CatalogueDetailTab.entries.forEach { tab ->
                    val corner by animateDpAsState(
                        targetValue = if (selectedTab == tab) 24.dp else 14.dp,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium,
                        ),
                        label = "detailTabShape",
                    )
                    val label = when (tab) {
                        CatalogueDetailTab.Overview -> "Overview"
                        CatalogueDetailTab.Cast -> "Cast"
                        CatalogueDetailTab.Chapters -> if (isManga) "Chapters" else "Episodes"
                        CatalogueDetailTab.Status -> "Status"
                        CatalogueDetailTab.Social -> "Social"
                    }
                    Surface(
                        onClick = { selectedTab = tab },
                        modifier = Modifier,
                        shape = RoundedCornerShape(corner),
                        color = if (selectedTab == tab) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (selectedTab == tab) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Text(
                            label,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        when (selectedTab) {
            CatalogueDetailTab.Overview -> {
                item(key = "detail-synopsis-${media.id}") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            RykoSectionHeader(
                                title = "Synopsis",
                                trailingContent = {
                                    Icon(Icons.Default.Info, contentDescription = "Synopsis", tint = MaterialTheme.colorScheme.primary)
                                },
                            )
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
                item(key = "detail-information-${media.id}") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        RykoSectionHeader(title = "Information")
                        RykoOutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                val details = buildList {
                                    add("Format" to (media.format?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Unknown"))
                                    add("Status" to (media.status?.replace('_', ' ')?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Unknown"))
                                    add("Start year" to (media.startDate?.year?.toString() ?: "Unknown"))
                                    add((if (isManga) "Chapters" else "Episodes") to ((if (isManga) media.chapters else media.episodes)?.toString() ?: "Unknown"))
                                    add("Popularity" to (media.popularity?.toString() ?: "Unknown"))
                                    if (media.genres.isNotEmpty()) add("Genres" to media.genres.joinToString(", "))
                                }
                                details.forEachIndexed { index, detail ->
                                    DetailInfoRow(detail.first, detail.second)
                                    if (index != details.lastIndex) RykoSectionDivider()
                                }
                            }
                        }
                    }
                }
            }
            CatalogueDetailTab.Cast -> {
                item(key = "detail-cast-${media.id}") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(if (isManga) "Characters" else "Characters & Voice Actors", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        when {
                            castLoading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            castError != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(castError.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { scope.launch { castLoading = true; castError = null; runCatching { catalogueApi.getMediaCharacters(media.id.toInt()) }.onSuccess { cast = it }.onFailure { castError = it.message ?: "Unable to load cast" }; castLoading = false } }) { Text("Try again") }
                            }
                            cast.isEmpty() -> Text("No character information is available for this title.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> cast.forEach { edge ->
                                Card(
                                    shape = RoundedCornerShape(20.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AsyncImage(model = edge.node.image.large, contentDescription = edge.node.name.full, modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(edge.node.name.full ?: "Unknown character", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            Text(edge.role?.replaceFirstChar { it.uppercase() } ?: "Character", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                            if (!isManga) edge.voiceActors.firstOrNull()?.let { actor ->
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                    AsyncImage(model = actor.image.large, contentDescription = actor.name.full, modifier = Modifier.size(28.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                                    Column {
                                                        Text(actor.name.full ?: "Voice actor", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                                        Text(actor.languageV2 ?: "Voice actor", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            CatalogueDetailTab.Chapters -> {
                item(key = "detail-chapters-${media.id}") {
                    val chapterManga = selectedChapterManga
                    if (!isManga) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Episode information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Total episodes: ${media.episodes?.toString() ?: "Not announced"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = { uriHandler.openUri(aniListUrl) }) { Text("View on AniList") }
                            }
                        }
                    } else if (chapterManga == null) {
                        Column(
                            Modifier.fillParentMaxHeight().fillMaxWidth().padding(20.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("Find your chapters", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Text("Choose a manga extension entry to continue.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(16.dp))
                            FilledTonalButton(onClick = onFindChapters) { Text("Find chapters") }
                        }
                    } else {
                        Box(
                            Modifier
                                .fillParentMaxHeight()
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background),
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { context ->
                                    FrameLayout(context).apply {
                                        id = android.view.View.generateViewId()
                                        clipChildren = false
                                        clipToPadding = false
                                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                    }
                                },
                                update = { container ->
                                    onChapterHostReady(container, chapterManga, onFindChapters) { state ->
                                        chapterListState = state
                                    }
                                },
                            )
                            if (chapterListState.isLoading && chapterListState.totalCount == 0) {
                                Column(
                                    Modifier.align(Alignment.TopCenter).padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.height(10.dp))
                                    Text("Loading chapters…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            chapterListState.error?.let { message ->
                                Surface(
                                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(message, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }
                }
            }
            CatalogueDetailTab.Status -> {
                item(key = "detail-status-${media.id}") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Release status", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        RykoOutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                DetailInfoRow("Status", media.status?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Unknown")
                                RykoSectionDivider()
                                DetailInfoRow("Format", media.format?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Unknown")
                                RykoSectionDivider()
                                DetailInfoRow("Start year", media.startDate?.year?.toString() ?: "Unknown")
                                RykoSectionDivider()
                                DetailInfoRow(if (isManga) "Chapters" else "Episodes", (if (isManga) media.chapters else media.episodes)?.toString() ?: "Unknown")
                            }
                        }
                    }
                }
            }
            CatalogueDetailTab.Social -> {
                item(key = "detail-social-${media.id}") {
                    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Text("Community activity and discussions will be available in a future update.", modifier = Modifier.padding(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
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
