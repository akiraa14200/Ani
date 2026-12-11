package ryko.presentation.home

import eu.kanade.tachiyomi.data.track.anilist.AnilistCatalogueApi
import eu.kanade.tachiyomi.data.track.anilist.CatalogueManga
import eu.kanade.tachiyomi.util.system.withIOContext
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

data class CarouselMedia(
    val id: Int,
    val title: String,
    val bannerUrl: String,
    val fallbackBannerUrl: String = "",
    val custom: Boolean,
)

/** Public Google Sheets CSV source. Anime and Manga are cached independently for 15 minutes. */
class GoogleSheetCarouselRepository(
    private val client: OkHttpClient,
    private val catalogueApi: AnilistCatalogueApi,
) {
    private val sheetClient = client.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun load(type: String, forceRefresh: Boolean = false): List<CarouselMedia> = withIOContext {
        val normalized = if (type.equals("ANIME", true)) "ANIME" else "MANGA"
        val lock = locks.getOrPut(normalized) { Mutex() }
        lock.withLock {
            val cached = cache[normalized]
            if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.first < CACHE_TTL) {
                return@withLock cached.second
            }

            val trending = runCatching { catalogueApi.discover(normalized, "TRENDING_DESC", forceRefresh) }
                .getOrDefault(emptyList())
            val rows = runCatching { fetchRows(normalized) }.getOrDefault(emptyList())
            val customRows = rows.mapNotNull { row ->
                val title = row["Title"].orEmpty().trim()
                val banner = row["Banner URL"].orEmpty().trim()
                val id = row["AniList ID"]?.trim()?.toIntOrNull()
                if (title.isBlank() || id == null || id <= 0 || !isHttpUrl(banner)) null
                else SheetEntry(id, title, banner)
            }.distinctBy { it.id }.take(50)

            val fallbackMedia = runCatching {
                catalogueApi.getMediaByIds(normalized, customRows.map { it.id })
            }.getOrDefault(emptyList()).associateBy { it.id.toInt() }

            val custom = customRows.map { row ->
                val fallback = fallbackMedia[row.id]?.let { it.bannerImage?.takeIf(::isHttpUrl) ?: it.coverImage.large.takeIf(::isHttpUrl) }.orEmpty()
                CarouselMedia(row.id, row.title, row.banner, fallback, custom = true)
            }

            val result = buildList {
                addAll(custom)
                if (custom.size < 5) {
                    val existing = custom.mapTo(mutableSetOf()) { it.id }
                    trending.forEach { media ->
                        val id = media.id.toInt()
                        val banner = media.bannerImage?.takeIf(::isHttpUrl) ?: media.coverImage.large.takeIf(::isHttpUrl)
                        if (id > 0 && id !in existing && !banner.isNullOrBlank() && size < 5) {
                            add(CarouselMedia(id, media.title.userPreferred, banner, media.coverImage.large, custom = false))
                            existing += id
                        }
                    }
                }
            }
            cache[normalized] = System.currentTimeMillis() to result
            result
        }
    }

    private fun fetchRows(type: String): List<Map<String, String>> {
        val sheet = if (type == "ANIME") "Anime" else "Manga"
        val urls = listOf(
            "https://docs.google.com/spreadsheets/d/$SHEET_ID/export?format=csv&sheet=$sheet",
            "https://docs.google.com/spreadsheets/d/$SHEET_ID/gviz/tq?tqx=out:csv&sheet=$sheet",
        )
        var lastError: Exception? = null
        for (url in urls) {
            try {
                val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 Ryko Android").build()
                sheetClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Google Sheets returned HTTP ${response.code}")
                    val csv = response.body?.string().orEmpty()
                    if (csv.isBlank()) throw IllegalStateException("Google Sheets returned an empty sheet")
                    return parseCsv(csv)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Google Sheets is unavailable")
    }

    private fun parseCsv(csv: String): List<Map<String, String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < csv.length) {
            val c = csv[i]
            when {
                c == '"' && quoted && i + 1 < csv.length && csv[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { row += cell.toString(); cell.setLength(0) }
                (c == '\n' || c == '\r') && !quoted -> {
                    row += cell.toString()
                    cell.setLength(0)
                    if (row.any { it.isNotBlank() }) rows += row.toList()
                    row.clear()
                    if (c == '\r' && i + 1 < csv.length && csv[i + 1] == '\n') i++
                }
                else -> cell.append(c)
            }
            i++
        }
        row += cell.toString()
        if (row.any { it.isNotBlank() }) rows += row.toList()
        if (rows.isEmpty()) return emptyList()
        val headers = rows.first().map { it.trim().removePrefix("\uFEFF") }
        return rows.drop(1).map { values ->
            headers.mapIndexedNotNull { index, header ->
                if (header.isBlank()) null else header to values.getOrNull(index).orEmpty().trim()
            }.toMap()
        }
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    private data class SheetEntry(val id: Int, val title: String, val banner: String)

    companion object {
        private const val SHEET_ID = "1oRz3Sjx9vlJ0QX8lJkP48RhRa6uUAtzGPeu9347o5fw"
        private const val CACHE_TTL = 15 * 60 * 1000L
        private val cache = mutableMapOf<String, Pair<Long, List<CarouselMedia>>>()
        private val locks = mutableMapOf<String, Mutex>()
    }
}
