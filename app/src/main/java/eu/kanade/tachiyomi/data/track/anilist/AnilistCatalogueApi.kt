package eu.kanade.tachiyomi.data.track.anilist

import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import eu.kanade.tachiyomi.network.jsonMime
import eu.kanade.tachiyomi.network.parseAs
import eu.kanade.tachiyomi.util.system.withIOContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Public AniList GraphQL catalogue access; browsing works before account linking. */
class AnilistCatalogueApi(client: OkHttpClient, private val json: Json) {
    private val catalogueClient = client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .rateLimit(permits = 85, period = 1, unit = TimeUnit.MINUTES)
        .build()

    private val jikanClient = client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .rateLimit(permits = 2, period = 1, unit = TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, CachedDiscover>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    suspend fun getMangaPage(page: Int, search: String? = null): CataloguePage = withIOContext {
        val payload = buildJsonObject {
            put("query", CATALOGUE_QUERY)
            putJsonObject("variables") {
                put("page", page)
                put("search", search?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
            }
        }
        val response = catalogueClient.newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess().parseAs<CatalogueResponse>()
        response.requireData().page.let { CataloguePage(it.media, it.pageInfo?.hasNextPage ?: false) }
    }

    /** Three Home sections use independent cache keys and a 30-minute memory TTL. */
    suspend fun discover(type: String, sort: String, forceRefresh: Boolean = false): List<CatalogueManga> = withIOContext {
        val mediaType = if (type.equals("ANIME", true)) "ANIME" else "MANGA"
        val key = "$mediaType:${'$'}sort"
        val lock = locks.getOrPut(key) { Mutex() }
        lock.withLock {
            val cached = cache[key]
            if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.savedAt < CACHE_TTL) {
                return@withLock cached.media
            }
            val payload = buildJsonObject {
                put("query", DISCOVER_QUERY)
                putJsonObject("variables") {
                    put("type", mediaType)
                    put("sort", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(sort)) })
                    put("page", 1)
                }
            }
            val response = catalogueClient.newCall(
                POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
            ).awaitSuccess().parseAs<CatalogueResponse>()
            response.requireData().page.media.also { cache[key] = CachedDiscover(System.currentTimeMillis(), it) }
        }
    }

    /** Upcoming anime episode schedule from AniList, using Unix seconds for the requested range. */
    suspend fun getAiringSchedule(from: Long, until: Long): List<AiringEpisode> = withIOContext {
        val payload = buildJsonObject {
            put("query", AIRING_SCHEDULE_QUERY)
            putJsonObject("variables") {
                put("from", from.toInt())
                put("until", until.toInt())
            }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<AiringScheduleResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.page?.airingSchedules ?: throw IllegalStateException("AniList returned no airing schedule")
    }

    suspend fun getMediaByIds(type: String, ids: List<Int>): List<CatalogueManga> = withIOContext {
        val safeIds = ids.distinct().take(50)
        if (safeIds.isEmpty()) return@withIOContext emptyList()
        val payload = buildJsonObject {
            put("query", BY_IDS_QUERY)
            putJsonObject("variables") {
                put("type", if (type.equals("ANIME", true)) "ANIME" else "MANGA")
                put("ids", kotlinx.serialization.json.buildJsonArray { safeIds.forEach { add(JsonPrimitive(it)) } })
            }
        }
        val response = catalogueClient.newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess().parseAs<MediaListResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        response.data?.page?.media ?: throw IllegalStateException("AniList returned no media data")
    }


    /** Loads a paginated episode catalogue from Jikan using the AniList-linked MAL ID. */
    suspend fun getAnimeEpisodes(malId: Int, page: Int = 1): JikanEpisodesPage = withIOContext {
        require(malId > 0) { "A valid MyAnimeList ID is required." }
        val request = Request.Builder()
            .url("https://api.jikan.moe/v4/anime/$malId/episodes?page=$page")
            .get()
            .build()
        val response = jikanClient.newCall(request).awaitSuccess().parseAs<JikanEpisodesResponse>()
        JikanEpisodesPage(
            episodes = response.data,
            hasNextPage = response.pagination?.hasNextPage == true,
        )
    }

    /** Loads optional runtime and synopsis metadata for one Jikan episode. */
    suspend fun getAnimeEpisodeDetails(malId: Int, episodeNumber: Int): JikanAnimeEpisodeDetails = withIOContext {
        require(malId > 0 && episodeNumber > 0) { "Valid anime and episode IDs are required." }
        val request = Request.Builder()
            .url("https://api.jikan.moe/v4/anime/$malId/episodes/$episodeNumber")
            .get()
            .build()
        jikanClient.newCall(request).awaitSuccess()
            .parseAs<JikanEpisodeDetailsResponse>()
            .data
    }

    /** Returns the signed-in viewer's current anime progress, or null if the title is not on their list. */
    suspend fun getAnimeListProgress(mediaId: Int, accessToken: String): Int? =
        getAnimeListEntry(mediaId, accessToken)?.second

    /** Advances AniList progress to at least the selected episode; never silently moves progress backwards. */
    suspend fun syncAnimeEpisodeProgress(mediaId: Int, episode: Int, accessToken: String): Int = withIOContext {
        require(episode > 0) { "Episode number must be positive." }
        val entry = getAnimeListEntry(mediaId, accessToken)
            ?: throw IllegalStateException("Add this anime to your AniList list before syncing episode progress.")
        val targetProgress = maxOf(entry.second, episode)
        if (targetProgress == entry.second) return@withIOContext targetProgress

        val payload = buildJsonObject {
            put(
                "query",
                """
                mutation RykoUpdateAnimeProgress(${': Int!, ${': Int!) {
                  SaveMediaListEntry(id: $entryId, progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId: Int!, $progress: Int!) {
                  SaveMediaListEntry(id: ${', progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId, progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}progress: Int!) {
                  SaveMediaListEntry(id: $entryId, progress: ${') { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId: Int!, $progress: Int!) {
                  SaveMediaListEntry(id: ${', progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId, progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId: Int!, ${': Int!) {
                  SaveMediaListEntry(id: ${', progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId, progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}progress: Int!) {
                  SaveMediaListEntry(id: ${', progress: ${') { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId, progress: $progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}entryId, progress: ${') { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
}progress) { id progress }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("entryId", entry.first.toInt())
                put("progress", targetProgress)
            }
        }
        val response = authenticatedClient(accessToken)
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("AniList could not update episode progress.")
        }
        response["data"]?.jsonObject
            ?.get("SaveMediaListEntry")?.jsonObject
            ?.get("progress")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not confirm the updated episode progress.")
    }

    private suspend fun getAnimeListEntry(mediaId: Int, accessToken: String): Pair<Long, Int>? = withIOContext {
        val authClient = authenticatedClient(accessToken)
        val viewerPayload = buildJsonObject {
            put("query", "query RykoEpisodeViewer { Viewer { id } }")
        }
        val viewerResponse = authClient
            .newCall(POST(API_URL, body = viewerPayload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        viewerResponse["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to identify the signed-in AniList account.")
        }
        val userId = viewerResponse["data"]?.jsonObject
            ?.get("Viewer")?.jsonObject
            ?.get("id")?.jsonPrimitive?.intOrNull
            ?: throw IllegalStateException("AniList did not return the signed-in account.")

        val payload = buildJsonObject {
            put(
                "query",
                """
                query RykoAnimeProgress($userId: Int!, $mediaId: Int!) {
                  Page {
                    mediaList(userId: $userId, type: ANIME, mediaId: $mediaId) {
                      id
                      progress
                    }
                  }
                }
                """.trimIndent(),
            )
            putJsonObject("variables") {
                put("userId", userId)
                put("mediaId", mediaId)
            }
        }
        val response = authClient
            .newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
            .awaitSuccess()
            .parseAs<JsonObject>()
        response["errors"]?.let { errors ->
            if (errors !is JsonNull) throw IllegalStateException("Unable to read AniList episode progress.")
        }
        val entry = response["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("mediaList")?.jsonArray
            ?.firstOrNull()?.takeUnless { it is JsonNull }?.jsonObject
            ?: return@withIOContext null
        val id = entry["id"]?.jsonPrimitive?.longOrNull ?: return@withIOContext null
        val progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0
        id to progress
    }

    private fun authenticatedClient(accessToken: String): OkHttpClient =
        catalogueClient.newBuilder().addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
            )
        }.build()

    /** Character and voice actor credits for a single catalogue title. */
    suspend fun getMediaCharacters(mediaId: Int): List<CatalogueCharacterEdge> = withIOContext {
        val payload = buildJsonObject {
            put("query", CHARACTER_QUERY)
            putJsonObject("variables") { put("mediaId", mediaId) }
        }
        val response = catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CharacterResponse>()
        response.errors?.takeIf { it.isNotEmpty() }?.let {
            throw IllegalStateException(it.joinToString { error -> error.message })
        }
        response.data?.media?.characters?.edges ?: throw IllegalStateException("AniList returned no character data")
    }

    private data class CachedDiscover(val savedAt: Long, val media: List<CatalogueManga>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val CACHE_TTL = 30 * 60 * 1000L


        private val CHARACTER_QUERY = """
            query RykoMediaCharacters(${'$'}mediaId: Int!) {
              Media(id: ${'$'}mediaId) {
                characters(page: 1, perPage: 30, sort: [ROLE, RELEVANCE, ID]) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large }
                    }
                    voiceActors(language: JAPANESE, sort: [RELEVANCE, ID]) {
                      id
                      name { full }
                      image { large }
                      languageV2
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val CATALOGUE_QUERY = """
            query RykoMangaCatalogue(${'$'}page: Int!, ${'$'}search: String) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: MANGA, search: ${'$'}search, sort: [POPULARITY_DESC], format_not_in: [NOVEL]) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  format
                  status
                  chapters
                  description
                  averageScore
                  popularity
                  startDate { year month day }
                }
              }
            }
        """.trimIndent()

        private val DISCOVER_QUERY = """
            query RykoHomeDiscover(${'$'}type: MediaType!, ${'$'}sort: [MediaSort], ${'$'}page: Int!) {
              Page(page: ${'$'}page, perPage: 18) {
                pageInfo { hasNextPage }
                media(type: ${'$'}type, sort: ${'$'}sort, isAdult: false) {
                  id
                  idMal
                  type
                  title { userPreferred romaji english native }
                  coverImage { large extraLarge }
                  bannerImage
                  description(asHtml: false)
                  format
                  status
                  averageScore
                  episodes
                  chapters
                  genres
                  startDate { year }
                  synonyms
                  externalLinks { site url type }
                  trailer { id site }
                  nextAiringEpisode { airingAt episode }
                }
              }
            }
        """.trimIndent()

        private val AIRING_SCHEDULE_QUERY = """
            query RykoAiringSchedule(${'$'}from: Int!, ${'$'}until: Int!) {
              Page(page: 1, perPage: 50) {
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}until, sort: TIME) {
                  id
                  airingAt
                  episode
                  media {
                    id
                    title { userPreferred }
                    coverImage { large }
                    format
                  }
                }
              }
            }
        """.trimIndent()

        private val BY_IDS_QUERY = """
            query RykoHomeBanners(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, id_in: ${'$'}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val pagination: JikanPagination? = null,
)

@Serializable
private data class JikanPagination(
    @SerialName("last_visible_page") val lastVisiblePage: Int = 1,
    @SerialName("has_next_page") val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    @SerialName("forum_url") val forumUrl: String? = null,
)

@Serializable
private data class JikanEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    @SerialName("mal_id") val number: Int,
    val url: String? = null,
    val title: String,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    @SerialName("title_romanji") val titleRomanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val synopsis: String? = null,
)

data class JikanEpisodesPage(
    val episodes: List<JikanAnimeEpisode>,
    val hasNextPage: Boolean,
)

@Serializable
private data class CatalogueResponse(
    val data: CatalogueData? = null,
    val errors: List<GraphQlError>? = null,
) {
    fun requireData(): CatalogueData {
        errors?.takeIf { it.isNotEmpty() }?.let { throw IllegalStateException(it.joinToString { error -> error.message }) }
        return data ?: throw IllegalStateException("AniList returned no catalogue data")
    }
}

@Serializable
private data class MediaListResponse(
    val data: MediaListData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class GraphQlError(val message: String)

@Serializable
private data class MediaListData(
    @kotlinx.serialization.SerialName("Page") val page: MediaListPage,
)

@Serializable
private data class MediaListPage(val media: List<CatalogueManga>)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo? = null, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean = false)

@Serializable
data class CatalogueManga(
    val id: Long,
    val idMal: Int? = null,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val bannerImage: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val episodes: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
    val genres: List<String> = emptyList(),
    val nextAiringEpisode: CatalogueNextAiringEpisode? = null,
    val trailer: CatalogueTrailer? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)


@Serializable
data class AiringEpisode(
    val id: Long,
    val airingAt: Long,
    val episode: Int,
    val media: AiringMedia,
)

@Serializable
data class AiringMedia(
    val id: Long,
    val title: AiringTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
)

@Serializable
data class AiringTitle(val userPreferred: String)

@Serializable
private data class AiringScheduleResponse(
    val data: AiringScheduleData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class AiringScheduleData(
    @kotlinx.serialization.SerialName("Page") val page: AiringSchedulePage,
)

@Serializable
private data class AiringSchedulePage(val airingSchedules: List<AiringEpisode> = emptyList())

@Serializable
data class CatalogueCharacterEdge(
    val role: String? = null,
    val node: CatalogueCharacter,
    val voiceActors: List<CatalogueVoiceActor> = emptyList(),
)

@Serializable
data class CatalogueCharacter(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
)

@Serializable
data class CatalogueVoiceActor(
    val id: Long,
    val name: CataloguePersonName,
    val image: CataloguePersonImage,
    val languageV2: String? = null,
)

@Serializable
data class CataloguePersonName(val full: String? = null)

@Serializable
data class CataloguePersonImage(val large: String? = null)

@Serializable
private data class CharacterResponse(
    val data: CharacterData? = null,
    val errors: List<GraphQlError>? = null,
)

@Serializable
private data class CharacterData(@kotlinx.serialization.SerialName("Media") val media: CharacterMedia? = null)

@Serializable
private data class CharacterMedia(val characters: CharacterConnection? = null)

@Serializable
private data class CharacterConnection(val edges: List<CatalogueCharacterEdge> = emptyList())

@Serializable
data class CatalogueNextAiringEpisode(
    val airingAt: Long,
    val episode: Int,
)

@Serializable
data class CatalogueTrailer(val id: String? = null, val site: String? = null)
