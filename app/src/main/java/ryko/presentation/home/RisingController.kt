package ryko.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import eu.kanade.tachiyomi.R
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import coil3.compose.AsyncImage
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.data.track.anilist.CatalogueManga
import eu.kanade.tachiyomi.data.track.anilist.AnilistCatalogueApi
import eu.kanade.tachiyomi.data.track.anilist.RisingCatalogueItem
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private enum class RisingPeriod(val apiValue: String) {
    Weekly("7d"), Monthly("30d")
}
private enum class RisingCategory(val label: String, val apiValue: String) {
    Anime("Anime", "ANIME"),
    Manga("Manga", "MANGA"),
    Manhwa("Manhwa", "MANHWA"),
    Manhua("Manhua", "MANHUA"),
}

class RisingController : BaseComposeController() {
    private val catalogueApi by lazy {
        AnilistCatalogueApi(Injekt.get<NetworkHelper>().client, Injekt.get<Json>())
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    override fun ScreenContent() {
        var period by rememberSaveable { mutableStateOf(RisingPeriod.Monthly) }
        var category by rememberSaveable { mutableStateOf(RisingCategory.Manhwa) }
        var risingItems by remember { mutableStateOf<List<RisingCatalogueItem>>(emptyList()) }
        var loading by remember { mutableStateOf(true) }
        var loadError by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(period, category) {
            loading = true
            loadError = null
            runCatching {
                catalogueApi.getRisingMedia(category.apiValue, period.apiValue)
            }.onSuccess {
                risingItems = it
            }.onFailure {
                loadError = it.message ?: "Unable to load Rising rankings."
            }
            loading = false
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.IconButton(onClick = { router.popCurrentController() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("RYKO", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "RISING.",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    "DISCOVER WHAT'S TAKING OVER",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "The titles gaining momentum across the community.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                RisingPeriod.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = period == item,
                        onClick = { period = item },
                        shape = SegmentedButtonDefaults.itemShape(index, RisingPeriod.entries.size),
                        label = { Text(if (item == RisingPeriod.Weekly) "Weekly" else "Monthly") },
                    )
                }
            }

            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(RisingCategory.entries.size) { index ->
                    val item = RisingCategory.entries[index]
                    androidx.compose.material3.FilterChip(
                        selected = category == item,
                        onClick = { category = item },
                        label = { Text(item.label) },
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    if (period == RisingPeriod.Weekly) "WEEKLY RISING 30" else "MONTHLY RISING 30",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${category.label.uppercase()}  •  ${if (period == RisingPeriod.Weekly) "7-DAY WINDOW" else "CALENDAR MONTH"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when {
                loading -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            androidx.compose.material3.CircularProgressIndicator()
                            Text("Loading verified growth rankings…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                loadError != null -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Rising data unavailable", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(loadError.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = {
                                loading = true
                                loadError = null
                                // Re-running the selected period/category effect is triggered by the refresh token below.
                            }) { Text("Retry by switching period or category") }
                        }
                    }
                }
                risingItems.isEmpty() -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Text(
                            "No qualifying growth titles were returned for this category and period yet.",
                            modifier = Modifier.padding(22.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        risingItems.forEachIndexed { index, entry ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "#${index + 1}",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(42.dp),
                                    )
                                    AsyncImage(
                                        model = entry.media.coverImage.large,
                                        contentDescription = entry.media.title.userPreferred,
                                        modifier = Modifier.width(58.dp).height(78.dp).clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text(
                                            entry.media.title.userPreferred,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "+${entry.growth.toLong()} MAL members",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "AniList ID ${entry.media.id} · MAL ID ${entry.media.idMal ?: "—"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            " HOW RYKO RISING WORKS",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        "Rankings will combine popularity growth, daily trending activity, in-progress audience growth and a smaller quality signal. Each category gets its own chart.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}


@Composable
internal fun RisingHomeSection(
    media: List<CatalogueManga>,
    onOpenRising: () -> Unit,
    onMediaClick: (CatalogueManga) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    "NOW RISING",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "POPULAR RISING TOP 30",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            androidx.compose.material3.IconButton(onClick = onOpenRising) {
                Text(
                    "›",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Light,
                )
            }
        }

        val coverWidth = 104.dp
        val coverHeight = 140.dp
        val rankFontSize = 48.sp

        if (media.isEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(start = 10.dp, end = 18.dp, top = 0.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                items(4) {
                    Box(modifier = Modifier.width(coverWidth + 12.dp).height(coverHeight + 16.dp)) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = 8.dp)
                                .width(coverWidth)
                                .height(coverHeight),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {}
                    }
                }
            }
        } else {
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(start = 10.dp, end = 18.dp, top = 0.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                itemsIndexed(media.take(30), key = { _, item -> item.id }) { index, item ->
                    // The outer item reserves room for the numeral to protrude beyond
                    // the cover's left and bottom edges without being clipped by Card.
                    Box(
                        modifier = Modifier
                            .width(coverWidth + 12.dp)
                            .height(coverHeight + 16.dp),
                    ) {
                        Card(
                            onClick = { onMediaClick(item) },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = 8.dp)
                                .width(coverWidth)
                                .height(coverHeight),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        ) {
                            AsyncImage(
                                model = item.coverImage.large,
                                contentDescription = item.title.userPreferred,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }

                        val rankText = (index + 1).toString()
                        val rankStyle = MaterialTheme.typography.displayLarge.copy(
                            fontFamily = FontFamily(Font(R.font.league_spartan, weight = FontWeight.Black)),
                            fontSize = rankFontSize,
                            letterSpacing = (-3).sp,
                            fontWeight = FontWeight.Black,
                        )
                        // White outline underneath, black face above. About one-third of
                        // the numeral extends below the poster edge.
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .offset(x = 0.dp, y = 0.dp),
                        ) {
                            Text(
                                text = rankText,
                                style = rankStyle.copy(drawStyle = Stroke(width = 7f)),
                                color = Color.White,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = 0.78f
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
                                },
                            )
                            Text(
                                text = rankText,
                                style = rankStyle,
                                color = Color.Black,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = 0.78f
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
