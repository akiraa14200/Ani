package ryko.presentation.profile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.ui.base.controller.BaseComposeController
import eu.kanade.tachiyomi.ui.setting.controllers.SettingsMainController
import eu.kanade.tachiyomi.util.view.withFadeTransaction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.serialization.json.*
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ProfileController : BaseComposeController() {
    private val anilist by lazy { Injekt.get<TrackManager>().aniList }

    @Composable
    override fun ScreenContent() {
        var profile by remember { mutableStateOf<JsonObject?>(null) }
        var loading by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<String?>(null) }
        var refresh by remember { mutableIntStateOf(0) }

        LaunchedEffect(refresh) {
            loading = true
            error = null
            if (anilist.isLogged) {
                runCatching { anilist.getProfileData() }
                    .onSuccess { profile = it }
                    .onFailure { error = it.message ?: "Unable to load AniList profile." }
            } else profile = null
            loading = false
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            !anilist.isLogged -> GuestProfilePage(
                onConnect = { router.pushController(SettingsMainController().withFadeTransaction()) },
                onNotifications = { router.pushController(ryko.presentation.notifications.NotificationsController().withFadeTransaction()) },
            )
            profile == null -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't load your AniList profile", style = MaterialTheme.typography.titleLarge)
                Text(error ?: "Please try again.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { refresh++ }) { Text("Retry") }
            }
            else -> ProfilePage(profile!!, { router.pushController(SettingsMainController().withFadeTransaction()) }, { refresh++ }, { router.pushController(ryko.presentation.notifications.NotificationsController().withFadeTransaction()) })
        }
    }
}

@Composable
private fun ProfileSectionSelector(
    selected: String,
    options: List<String>,
    onSelected: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = selected == option,
                onCheckedChange = { onSelected(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                Text(option, maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun GuestProfilePage(onConnect: () -> Unit, onNotifications: () -> Unit) {
    var section by remember { mutableStateOf("Overview") }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Box(Modifier.fillMaxWidth().height(190.dp)) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer,
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ),
                    ),
                )
                Row(
                    Modifier.align(Alignment.TopEnd).padding(14.dp)
                        .clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = .92f))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNotifications) {
                        Icon(painterResource(R.drawable.ic_notifications_24dp), "Ryko notifications", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = onConnect) {
                        Icon(painterResource(R.drawable.ic_settings_24dp), "Tracking settings", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier.size(104.dp).clip(RoundedCornerShape(26.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_account_circle_24dp),
                        contentDescription = "Profile",
                        modifier = Modifier.size(68.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onConnect) { Text("Connect AniList") }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Your Profile", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                Text(
                    "Connect AniList whenever you're ready to show your account details and sync your reading progress.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("Anime", "Manga", "Episodes", "Chapters").forEach { label ->
                    Card(
                        Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("—", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
        item {
            ProfileSectionSelector(
                selected = section,
                options = listOf("Overview", "Statistics", "Activity", "Anime", "Manga"),
                onSelected = { section = it },
            )
        }
        item {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when (section) {
                            "Statistics" -> "Your statistics will appear here"
                            "Activity" -> "Your activity will appear here"
                            "Anime" -> "Your anime list will appear here"
                            "Manga" -> "Your manga list will appear here"
                            else -> "Make this profile yours"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "The profile screen is available without AniList. Connect an account only if you want AniList profile data and tracking sync.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onConnect) { Text("Connect AniList") }
                }
            }
        }
    }
    }
}

@Composable
private fun ProfilePage(result: JsonObject, onSettings: () -> Unit, onRefresh: () -> Unit, onNotifications: () -> Unit) {
    val data = result["data"]?.jsonObject ?: result
    val viewer = data["Viewer"]?.jsonObject
    val name = viewer?.str("name") ?: "AniList user"
    val about = viewer?.str("about").orEmpty().replace(Regex("<[^>]*>"), "")
    val avatar = viewer?.obj("avatar")?.str("large")
    val banner = viewer?.str("banner")
    val siteUrl = viewer?.str("siteUrl") ?: "https://anilist.co"
    val created = viewer?.num("createdAt")?.let { java.text.SimpleDateFormat("MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it.toLong() * 1000L)) }
    val stats = viewer?.obj("statistics")
    val anime = stats?.obj("anime")
    val manga = stats?.obj("manga")
    val uriHandler = LocalUriHandler.current
    var section by remember { mutableStateOf("Overview") }
    val scope = rememberCoroutineScope()
    var gear by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (gear) 90f else 0f, tween(320), label = "settings-gear")
    LaunchedEffect(gear) { if (gear) { delay(340); gear = false } }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(190.dp)) {
                if (!banner.isNullOrBlank()) AsyncImage(banner, "AniList banner", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.surfaceContainerHigh))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color(0x99000000)))))
                Row(
                    Modifier.align(Alignment.TopEnd).padding(14.dp)
                        .clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = .92f))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNotifications) {
                        Icon(painterResource(R.drawable.ic_notifications_24dp), "Ryko notifications", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = { gear = true; scope.launch { delay(180); onSettings() } }) {
                        Icon(painterResource(R.drawable.ic_settings_24dp), "Settings", Modifier.rotate(rotation), tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                AsyncImage(avatar, "AniList avatar", Modifier.size(104.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentScale = ContentScale.Crop)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = { uriHandler.openUri("https://anilist.co/notifications") }) { Icon(painterResource(R.drawable.ic_notifications_24dp), "AniList notifications") }
                    IconButton(onClick = onNotifications) {
                        Icon(
                            painterResource(R.drawable.ic_notifications_24dp),
                            contentDescription = "Ryko notifications",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    OutlinedButton(onClick = { uriHandler.openUri("https://anilist.co/settings") }) { Text("Edit profile") }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                if (created != null) Text("Member since " + created, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (about.isNotBlank()) Text(about.take(400), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ProfileStat("Anime", anime?.num("count") ?: 0, Modifier.weight(1f))
                ProfileStat("Manga", manga?.num("count") ?: 0, Modifier.weight(1f))
                ProfileStat("Episodes", anime?.num("episodesWatched") ?: 0, Modifier.weight(1f))
                ProfileStat("Chapters", manga?.num("chaptersRead") ?: 0, Modifier.weight(1f))
            }
        }
        item {
            ProfileSectionSelector(
                selected = section,
                options = listOf("Overview", "Statistics", "Activity", "Anime", "Manga"),
                onSelected = { section = it },
            )
        }
        if (section == "Overview" || section == "Anime") item { ProfileListSection("Anime list", data["anime"]?.jsonObject) }
        if (section == "Overview" || section == "Manga") item { ProfileListSection("Manga list", data["manga"]?.jsonObject) }
        if (section == "Overview") item { FavouriteSection(viewer?.obj("favourites")) }
        if (section == "Statistics") item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Statistics", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Anime · " + (anime?.num("count") ?: 0) + " entries · " + (anime?.num("episodesWatched") ?: 0) + " episodes watched")
                Text("Manga · " + (manga?.num("count") ?: 0) + " entries · " + (manga?.num("chaptersRead") ?: 0) + " chapters read")
                Text("Average anime score · " + (anime?.num("meanScore") ?: 0))
                Text("Average manga score · " + (manga?.num("meanScore") ?: 0))
            }
        }
        if (section == "Activity") item { ActivitySection(data["activityPage"]?.jsonObject?.get("activities")?.jsonArray) }
        item { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.End) { TextButton(onClick = onRefresh) { Text("Refresh profile") } } }
    }
    }
}


@Composable
private fun FavouriteSection(favourites: JsonObject?) {
    val anime = favourites?.get("anime")?.jsonObject?.get("nodes")?.jsonArray.orEmpty()
    val manga = favourites?.get("manga")?.jsonObject?.get("nodes")?.jsonArray.orEmpty()
    val entries = (anime + manga).take(8)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Favourites", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (entries.isEmpty()) Text("No public favourites available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            entries.forEach { element ->
                val item = element.jsonObject
                Column(Modifier.width(76.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    AsyncImage(item["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull, null, Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    Text(item["title"]?.jsonObject?.get("userPreferred")?.jsonPrimitive?.contentOrNull ?: "Favourite", style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ActivitySection(activities: JsonArray?) {
    var month by remember { mutableStateOf(true) }
    val days = if (month) 30 else 7
    val nowDay = System.currentTimeMillis() / 86_400_000L
    val activityDays = activities.orEmpty().mapNotNull { element ->
        element.jsonObject["createdAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.div(86_400L)
    }
    val counts = (days - 1 downTo 0).map { offset -> activityDays.count { it == nowDay - offset } }
    val maxCount = counts.maxOrNull()?.coerceAtLeast(1) ?: 1
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Activity history", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            ToggleButton(
                checked = month,
                onCheckedChange = { month = true },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier.semantics { role = Role.RadioButton },
            ) { Text("Month") }
            ToggleButton(
                checked = !month,
                onCheckedChange = { month = false },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier.semantics { role = Role.RadioButton },
            ) { Text("Week") }
        }
        Row(Modifier.fillMaxWidth().height(76.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            counts.forEach { count ->
                Box(Modifier.weight(1f).height((8 + (count.toFloat() / maxCount * 58)).dp).clip(RoundedCornerShape(4.dp)).background(if (count == 0) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primary.copy(alpha = .35f + .65f * count / maxCount)))
            }
        }
        Text("Based on the latest 50 AniList list updates.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Recent activity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (activities.isNullOrEmpty()) Text("No recent list activity available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        activities.orEmpty().take(12).forEach { element ->
            val activity = element.jsonObject
            val media = activity["media"]?.jsonObject
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(media?.get("coverImage")?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull, null, Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f)) {
                    Text(media?.get("title")?.jsonObject?.get("userPreferred")?.jsonPrimitive?.contentOrNull ?: "AniList activity", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text((activity["status"]?.jsonPrimitive?.contentOrNull ?: "Updated") + " · " + (activity["progress"]?.jsonPrimitive?.contentOrNull ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ProfileStat(label: String, value: Int, modifier: Modifier) {
    Card(modifier, shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun ProfileListSection(title: String, collection: JsonObject?) {
    val lists = collection?.get("lists")?.jsonArray.orEmpty()
    val entries = lists.flatMap { it.jsonObject["entries"]?.jsonArray.orEmpty().map { e -> e.jsonObject } }.take(8)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (entries.isEmpty()) Text("No entries to display.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        entries.forEach { entry ->
            val media = entry["media"]?.jsonObject
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(media?.get("coverImage")?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull, null, Modifier.size(56.dp, 76.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f)) {
                    Text(media?.get("title")?.jsonObject?.get("userPreferred")?.jsonPrimitive?.contentOrNull ?: "Untitled", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text((entry["status"]?.jsonPrimitive?.contentOrNull ?: "UNKNOWN") + " · " + (entry["progress"]?.jsonPrimitive?.contentOrNull ?: "0") + " progress · score " + (entry["score"]?.jsonPrimitive?.contentOrNull ?: "0"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
private fun JsonObject.num(key: String): Int? = this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
