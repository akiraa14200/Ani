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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.doubleOrNull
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
        .rateLimit(permits = 1, period = 1, unit = TimeUnit.SECONDS)
        .build()

    /** Tenrai public catalogue client; stay below its documented 4 requests/second limit. */
    private val tenraiClient = client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .rateLimit(permits = 3, period = 1, unit = TimeUnit.SECONDS)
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
        val key = "$mediaType:$sort"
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

    /**
     * Loads Tenrai's measured growth ranking and resolves its MAL IDs to AniList IDs.
     * Tenrai returns ranked candidates in order; AniList remains the source for artwork,
     * titles and navigation IDs. category: ANIME, MANGA, MANHWA or MANHUA; period: 7d or 30d.
     */
    suspend fun getRisingMedia(
        category: String,
        period: String,
        forceRefresh: Boolean = false,
    ): List<RisingCatalogueItem> = withIOContext {
        val normalizedCategory = category.uppercase()
        val normalizedPeriod = if (period == "30d" || period.equals("MONTHLY", true)) "30d" else "7d"
        require(normalizedCategory in setOf("ANIME", "MANGA", "MANHWA", "MANHUA")) {
            "Unsupported Rising category."
        }
        val key = "$normalizedCategory:$normalizedPeriod"
        val lock = risingLocks.getOrPut(key) { Mutex() }
        lock.withLock {
            val cached = risingCache[key]
            if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.savedAt < RISING_CACHE_TTL) {
                return@withLock cached.items
            }

            val endpoint = if (normalizedCategory == "ANIME") {
                "$TENRAI_API_URL/anime/trending?filter=trending&period=$normalizedPeriod&limit=50&sfw"
            } else {
                val tenraiType = when (normalizedCategory) {
                    "MANHWA" -> "manhwa"
                    "MANHUA" -> "manhua"
                    else -> "manga"
                }
                "$TENRAI_API_URL/manga/trending?filter=trending&period=$normalizedPeriod&type=$tenraiType&limit=50&sfw"
            }
            val trendResponse = tenraiClient.newCall(Request.Builder().url(endpoint).get().build())
                .awaitSuccess().parseAs<JsonObject>()
            val trendRows = trendResponse["data"]?.jsonArray.orEmpty()
            val trendByMalId = linkedMapOf<Int, Double>()
            trendRows.forEach { element ->
                val row = element.jsonObject
                val malId = row["mal_id"]?.jsonPrimitive?.intOrNull
                val value = row["trend"]?.jsonObject?.get("value")?.jsonPrimitive?.doubleOrNull
                if (malId != null && value != null) trendByMalId[malId] = value
            }
            if (trendByMalId.isEmpty()) {
                risingCache[key] = CachedRising(System.currentTimeMillis(), emptyList())
                return@withLock emptyList()
            }

            val payload = buildJsonObject {
                put("query", BY_MAL_IDS_QUERY)
                putJsonObject("variables") {
                    put("type", if (normalizedCategory == "ANIME") "ANIME" else "MANGA")
                    put("ids", kotlinx.serialization.json.buildJsonArray {
                        trendByMalId.keys.forEach { add(JsonPrimitive(it)) }
                    })
                }
            }
            val mediaResponse = catalogueClient.newCall(
                POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
            ).awaitSuccess().parseAs<CatalogueResponse>()
            val byMalId = mediaResponse.requireData().page.media.associateBy { it.idMal }
            val ranked = trendByMalId.mapNotNull { (malId, value) ->
                byMalId[malId]?.let { RisingCatalogueItem(media = it, growth = value) }
            }.take(30)
            risingCache[key] = CachedRising(System.currentTimeMillis(), ranked)
            ranked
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


    /**
     * Loads episodes from jikan-edge, the maintained Jikan-compatible API hosted from
     * https://github.com/LucasHenriqueDiniz/jikan-edge. The original public api.jikan.moe
     * service was discontinued in October 2026.
     */
    suspend fun getAnimeEpisodes(malId: Int, page: Int = 1): JikanEpisodesPage = withIOContext {
        require(malId > 0 && page > 0) { "Valid anime and page IDs are required." }
        val request = Request.Builder()
            .url("$JIKAN_EDGE_API_URL/anime/$malId/episodes?page=$page")
            .get()
            .build()
        val response = jikanClient.newCall(request).awaitSuccess().parseAs<JikanEdgeEpisodesResponse>()
        JikanEpisodesPage(
            episodes = response.data,
            hasNextPage = response.meta?.pagination?.hasNextPage == true,
        )
    }

    /** Loads runtime and synopsis from jikan-edge's individual episode route. */
    suspend fun getAnimeEpisodeDetails(malId: Int, episodeNumber: Int): JikanAnimeEpisodeDetails = withIOContext {
        require(malId > 0 && episodeNumber > 0) { "Valid anime and episode IDs are required." }
        val request = Request.Builder()
            .url("$JIKAN_EDGE_API_URL/anime/$malId/episodes/$episodeNumber")
            .get()
            .build()
        jikanClient.newCall(request).awaitSuccess()
            .parseAs<JikanEdgeEpisodeDetailsResponse>()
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
                mutation RykoUpdateAnimeProgress(${'$'}entryId: Int!, ${'$'}progress: Int!) {
                  SaveMediaListEntry(id: ${'$'}entryId, progress: ${'$'}progress) { id progress }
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
                query RykoAnimeProgress(${'$'}userId: Int!, ${'$'}mediaId: Int!) {
                  Page {
                    mediaList(userId: ${'$'}userId, type: ANIME, mediaId: ${'$'}mediaId) {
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
    private data class CachedRising(val savedAt: Long, val items: List<RisingCatalogueItem>)

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"
        private const val JIKAN_EDGE_API_URL = "https://jikan.lucashdo.com/v1"
        private const val TENRAI_API_URL = "https://api.tenrai.org/v1"
        private const val CACHE_TTL = 30 * 60 * 1000L
        private const val RISING_CACHE_TTL = 30 * 60 * 1000L
        private val risingCache = ConcurrentHashMap<String, CachedRising>()
        private val risingLocks = ConcurrentHashMap<String, Mutex>()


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

        private val BY_MAL_IDS_QUERY = """
            query RykoRisingByMalIds(${'$'}type: MediaType!, ${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'$'}type, idMal_in: ${'$'}ids, isAdult: false) {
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
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}type: MediaType!, ${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}type, id_in: ${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}ids, isAdult: false) {
                  id
                  title { userPreferred romaji english native }
                  coverImage { large }
                  bannerImage
                }
              }
            }
        """.trimIndent()

        private val BY_MAL_IDS_QUERY = """
            query RykoRisingByMalIds(${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}type: MediaType!, ${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}ids: [Int]) {
              Page(perPage: 50) {
                media(type: ${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}type, idMal_in: ${'    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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
}ids, isAdult: false) {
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
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class JikanEdgeEpisodesResponse(
    val data: List<JikanAnimeEpisode> = emptyList(),
    val meta: JikanEdgeMeta? = null,
)

@Serializable
private data class JikanEdgeEpisodeDetailsResponse(
    val data: JikanAnimeEpisodeDetails,
)

@Serializable
private data class JikanEdgeMeta(
    val pagination: JikanEdgePagination? = null,
)

@Serializable
private data class JikanEdgePagination(
    val hasNextPage: Boolean = false,
)

@Serializable
data class JikanAnimeEpisode(
    val number: Int,
    val url: String? = null,
    val title: String,
    val titleJapanese: String? = null,
    val aired: String? = null,
    val score: Double? = null,
    val forumReplies: Int? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
)

@Serializable
data class JikanAnimeEpisodeDetails(
    val malId: Int,
    val episode: Int,
    val title: String? = null,
    val titleAlternative: String? = null,
    val duration: String? = null,
    val aired: String? = null,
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

data class RisingCatalogueItem(val media: CatalogueManga, val growth: Double)
