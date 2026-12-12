package ryko.presentation.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.database.models.MangaChapter
import eu.kanade.tachiyomi.domain.manga.models.Manga
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.manga.MangaDetailsController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ryko.domain.recents.interactor.GetRecents
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NotificationMediaTab { Anime, Manga }
private enum class MangaNotificationTab { New, Updates }

class NotificationsController : BaseComposeController() {
    @Composable
    override fun ScreenContent() {
        var mediaTab by rememberSaveable { mutableStateOf(NotificationMediaTab.Anime) }
        var mangaTab by rememberSaveable { mutableStateOf(MangaNotificationTab.New) }
        var chapters by remember { mutableStateOf<List<MangaChapter>>(emptyList()) }
        var loading by remember { mutableStateOf(false) }
        var loadError by remember { mutableStateOf<String?>(null) }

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
                }.onSuccess { chapters = it }
                    .onFailure { loadError = it.message ?: "Couldn't load manga updates." }
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Default.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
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
                    title = "No anime notifications yet",
                    subtitle = "Anime alerts will appear here when an anime notification source is connected.",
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

                    val visibleChapters = when (mangaTab) {
                        MangaNotificationTab.New -> chapters.filterNot { it.chapter.read }
                        MangaNotificationTab.Updates -> chapters
                    }

                    when {
                        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        loadError != null -> EmptyNotifications("Couldn't load updates", loadError!!)
                        visibleChapters.isEmpty() -> EmptyNotifications(
                            title = if (mangaTab == MangaNotificationTab.New) "You're all caught up" else "No manga updates",
                            subtitle = if (mangaTab == MangaNotificationTab.New) {
                                "New unread chapters from your sources will appear here."
                            } else {
                                "Chapter updates from Recents → Updates will appear here.",
                            },
                        )
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(visibleChapters, key = { it.chapter.id ?: it.manga.id ?: it.hashCode().toLong() }) { item ->
                                MangaNotificationCard(
                                    manga = item.manga,
                                    chapterTitle = item.chapter.name,
                                    timestamp = item.chapter.date_fetch,
                                    onClick = {
                                        item.manga.id?.let { id ->
                                            router.pushController(MangaDetailsController(id).withFadeTransaction())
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

@Composable
private fun MangaNotificationCard(
    manga: Manga,
    chapterTitle: String,
    timestamp: Long,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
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
                modifier = Modifier.size(62.dp, 86.dp).clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(manga.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(chapterTitle.ifBlank { "New chapter" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    timestamp.takeIf { it > 0L }?.let {
                        SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(it))
                    } ?: "Recently added",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EmptyNotifications(title: String, subtitle: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
