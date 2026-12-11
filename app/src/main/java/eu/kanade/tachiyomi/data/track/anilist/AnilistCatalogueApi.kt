package eu.kanade.tachiyomi.data.track.anilist

import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import eu.kanade.tachiyomi.network.jsonMime
import eu.kanade.tachiyomi.network.parseAs
import eu.kanade.tachiyomi.util.system.withIOContext
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

/** Public AniList GraphQL catalogue access; browsing works before account linking. */
class AnilistCatalogueApi(client: OkHttpClient, private val json: Json) {
    private val catalogueClient = client.newBuilder()
        .rateLimit(permits = 85, period = 1, unit = TimeUnit.MINUTES)
        .build()

    suspend fun getMangaPage(page: Int, search: String? = null): CataloguePage = withIOContext {
        val payload = buildJsonObject {
            put("query", CATALOGUE_QUERY)
            putJsonObject("variables") {
                put("page", page)
                put("search", search?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
            }
        }

        catalogueClient.newCall(
            POST(API_URL, body = payload.toString().toRequestBody(jsonMime)),
        ).awaitSuccess().parseAs<CatalogueResponse>()
            .data.page.let { CataloguePage(it.media, it.pageInfo.hasNextPage) }
    }

    companion object {
        private const val API_URL = "https://graphql.anilist.co/"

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
    }
}

data class CataloguePage(val media: List<CatalogueManga>, val hasNextPage: Boolean)

@Serializable
private data class CatalogueResponse(val data: CatalogueData)

@Serializable
private data class CatalogueData(
    @kotlinx.serialization.SerialName("Page") val page: CataloguePageData,
)

@Serializable
private data class CataloguePageData(val pageInfo: CataloguePageInfo, val media: List<CatalogueManga>)

@Serializable
private data class CataloguePageInfo(val hasNextPage: Boolean)

@Serializable
data class CatalogueManga(
    val id: Long,
    val title: CatalogueTitle,
    val coverImage: CatalogueCover,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val description: String? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: CatalogueDate? = null,
)

@Serializable
data class CatalogueTitle(val userPreferred: String, val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class CatalogueCover(val large: String)

@Serializable
data class CatalogueDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)
