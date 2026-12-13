package ryko.presentation.notifications

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.MangaChapter
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.domain.manga.models.Manga
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.manga.MangaDetailsController
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ryko.domain.chapter.interactor.UpdateChapter
import ryko.domain.recents.interactor.GetRecents
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class NotificationMediaTab { Anime, Manga }
private enum class MangaNotificationTab { New, Updates }
private data class MangaUpdateDay(val dayStart: Long, val label: String, val entries: List<MangaChapter>)

class NotificationsController : BaseComposeController() {
    @Composable
    override fun ScreenContent() {
        var mediaTab by rememberSaveable { mutableStateOf(NotificationMediaTab.Anime) }
        var mangaTab by rememberSaveable { mutableStateOf(MangaNotificationTab.New) }
        var chapters by remember { mutableStateOf<List<MangaChapter>>(emptyList()) }
        val readOverrides = remember { mutableStateMapOf<Long, Boolean>() }
        var loading by remember { mutableStateOf(false) }
        var loadError by remember { mutableStateOf<String?>(null) }
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val sortByFetched = remember { Injekt.get<PreferencesHelper>().sortFetchedTime().get() }

        LaunchedEffect(mediaTab) {
            if (mediaTab == NotificationMediaTab.Manga) {
                loading = true
                loadError = null
                runCatching {
                    withContext(Dispatchers.IO) {
                        Injekt.get<GetRecents>().awaitUpdates(
                            filterScanlators = true,
                            isResuming = false,
                            search = "",
                            offset = 0L,
                        )
                    }
                }.onSuccess {
                    chapters = it
                    readOverrides.clear()
                }.onFailure { loadError = it.message ?: "Couldn't load manga updates." }
                loading = false
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
        ) { scaffoldPadding ->
            Column(
                Modifier.fillMaxSize().padding(scaffoldPadding).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Column {
                        Text("Notifications", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Your anime and manga activity", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    NotificationMediaTab.entries.forEachIndexed { index, tab ->
                        SegmentedButton(
                            selected = mediaTab == tab,
                            onClick = { mediaTab = tab },
                            shape = SegmentedButtonDefaults.itemShape(index, NotificationMediaTab.entries.size),
                            label = { Text(tab.name) },
                        )
                    }
                }

                when (mediaTab) {
                    NotificationMediaTab.Anime -> EmptyNotifications(
                        "No anime notifications yet",
                        "Anime alerts will appear here when an anime notification source is connected.",
                    )
                    NotificationMediaTab.Manga -> {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            MangaNotificationTab.entries.forEachIndexed { index, tab ->
                                SegmentedButton(
                                    selected = mangaTab == tab,
                                    onClick = { mangaTab = tab },
                                    shape = SegmentedButtonDefaults.itemShape(index, MangaNotificationTab.entries.size),
                                    label = { Text(tab.name) },
                                )
                            }
                        }

                        val visibleChapters = chapters.filter { item ->
                            val id = item.chapter.id
                            val read = id?.let { readOverrides[it] } ?: item.chapter.read
                            mangaTab == MangaNotificationTab.Updates || !read
                        }
                        val dayGroups = remember(visibleChapters, sortByFetched) {
                            groupUpdatesByDay(visibleChapters, sortByFetched)
                        }

                        when {
                            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            loadError != null -> EmptyNotifications("Couldn't load updates", loadError!!)
                            visibleChapters.isEmpty() -> EmptyNotifications(
                                if (mangaTab == MangaNotificationTab.New) "You're all caught up" else "No manga updates",
                                if (mangaTab == MangaNotificationTab.New) "New unread chapters from your sources will appear here."
                                else "Chapter updates from Recents → Updates will appear here.",
                            )
                            else -> LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                dayGroups.forEach { group ->
                                    item(key = "day-${group.dayStart}") {
                                        Text(
                                            group.label,
                                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 8.dp),
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    items(group.entries, key = { it.chapter.id ?: it.manga.id ?: it.hashCode().toLong() }) { item ->
                                        val id = item.chapter.id
                                        val isRead = id?.let { readOverrides[it] } ?: item.chapter.read
                                        MangaNotificationCard(
                                            manga = item.manga,
                                            chapter = item.chapter,
                                            timestamp = if (sortByFetched) item.chapter.date_fetch else item.chapter.date_upload,
                                            isRead = isRead,
                                            onClick = {
                                                item.manga.id?.let { mangaId ->
                                                    router.pushController(MangaDetailsController(mangaId).withFadeTransaction())
                                                }
                                            },
                                            onToggleRead = {
                                                val chapterId = id ?: return@MangaNotificationCard
                                                val chapter = item.chapter
                                                val previousRead = isRead
                                                val previousLastPage = chapter.last_page_read
                                                val previousPagesLeft = chapter.pages_left
                                                val nextRead = !previousRead
                                                chapter.read = nextRead
                                                readOverrides[chapterId] = nextRead
                                                scope.launch {
                                                    val saved = runCatching {
                                                        withContext(Dispatchers.IO) {
                                                            Injekt.get<UpdateChapter>().await(chapter.toProgressUpdate())
                                                        }
                                                    }
                                                    if (saved.isFailure) {
                                                        chapter.read = previousRead
                                                        readOverrides[chapterId] = previousRead
                                                        snackbarHostState.showSnackbar("Couldn't update chapter status")
                                                        return@launch
                                                    }
                                                    val result = snackbarHostState.showSnackbar(
                                                        message = if (nextRead) "Marked as read" else "Marked as unread",
                                                        actionLabel = "Undo",
                                                        withDismissAction = true,
                                                        duration = SnackbarDuration.Indefinite,
                                                    )
                                                    if (result == SnackbarResult.ActionPerformed) {
                                                        chapter.read = previousRead
                                                        if (!previousRead) {
                                                            chapter.last_page_read = previousLastPage
                                                            chapter.pages_left = previousPagesLeft
                                                        }
                                                        readOverrides[chapterId] = previousRead
                                                        runCatching {
                                                            withContext(Dispatchers.IO) {
                                                                Injekt.get<UpdateChapter>().await(chapter.toProgressUpdate())
                                                            }
                                                        }.onFailure {
                                                            snackbarHostState.showSnackbar("Couldn't undo chapter status")
                                                        }
                                                    }
                                                }
                                            },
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
}

private fun groupUpdatesByDay(chapters: List<MangaChapter>, sortByFetched: Boolean): List<MangaUpdateDay> {
    val grouped = chapters.groupBy { item ->
        Calendar.getInstance().apply { timeInMillis = item.chapter.date_fetch }
            .let { it.get(Calendar.YEAR) * 1000L + it.get(Calendar.DAY_OF_YEAR) }
    }
    val today = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return grouped.entries.sortedByDescending { it.key }.map { (key, entries) ->
        val firstTimestamp = entries.first().chapter.date_fetch
        val itemDay = Calendar.getInstance().apply {
            timeInMillis = firstTimestamp
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val daysAgo = ((today.timeInMillis - itemDay.timeInMillis) / 86_400_000L).toInt().coerceAtLeast(0)
        val label = when (daysAgo) {
            0 -> "Fetched today"
            1 -> "Fetched yesterday"
            else -> "Fetched $daysAgo days ago"
        }
        MangaUpdateDay(
            dayStart = key,
            label = label,
            entries = entries.sortedByDescending { if (sortByFetched) it.chapter.date_fetch else it.chapter.date_upload },
        )
    }
}

@Composable
private fun MangaNotificationCard(
    manga: Manga,
    chapter: Chapter,
    timestamp: Long,
    isRead: Boolean,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
) {
    val context = LocalContext.current
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var rowWidth by remember { mutableStateOf(0f) }
    val chapterTextColor = Color(ChapterUtil.readColor(context, chapter))
    val contentAlpha = if (isRead) 0.52f else 1f

    Box(
        Modifier.fillMaxWidth().onSizeChanged { rowWidth = it.width.toFloat() }
            .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalArrangement = if (offset.value < 0f) Arrangement.Start else Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Check, contentDescription = "Toggle read status", tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Card(
            modifier = Modifier.fillMaxWidth()
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .pointerInput(isRead, rowWidth) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch { offset.snapTo((offset.value + dragAmount).coerceIn(-rowWidth, rowWidth)) }
                        },
                        onDragEnd = {
                            scope.launch {
                                if (rowWidth > 0f && abs(offset.value) >= rowWidth * 0.35f) {
                                    offset.animateTo(if (offset.value < 0f) -rowWidth * 0.9f else rowWidth * 0.9f, tween(100))
                                    onToggleRead()
                                }
                                offset.animateTo(0f, tween(220))
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f, tween(180)) } },
                    )
                }
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = manga.thumbnail_url,
                    contentDescription = manga.title,
                    modifier = Modifier.size(62.dp, 86.dp).clip(RoundedCornerShape(12.dp)).graphicsLayer { alpha = contentAlpha },
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        chapter.name.ifBlank { "New chapter" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isRead) chapterTextColor else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        manga.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isRead) chapterTextColor.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        timestamp.takeIf { it > 0L }?.let { SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(it)) } ?: "Recently added",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = contentAlpha),
                    )
                }
                Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha))
            }
        }
    }
}

@Composable
private fun EmptyNotifications(title: String, subtitle: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
