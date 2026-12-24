package com.example.data.internal

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Catalog 4 ("Internal") data adapter, ported from the Cinema app's Internal Server feature.
 * It supplies data only — this screen owns its own UI and its own playback, independent of the
 * MovieBox / AniFam / Castle provider pipeline in MovieViewModel.
 */
/** Matches CCloud's FilterType: which "sort" segment of the catalog API to query. */
enum class InternalFilterType { DEFAULT, BY_YEAR, BY_IMDB }

data class InternalSource(val id: Int, val quality: String, val type: String, val url: String)
data class InternalGenre(val id: Int, val title: String)
data class InternalEpisode(
    val id: Int, val title: String, val description: String,
    val duration: String?, val image: String, val sources: List<InternalSource>
)
data class InternalSeason(val id: Int, val title: String, val episodes: List<InternalEpisode>)
data class InternalMedia(
    val id: Int, val isSeries: Boolean, val title: String, val description: String,
    val year: Int, val imdb: Double, val rating: Double, val duration: String?,
    val image: String, val cover: String, val genres: List<InternalGenre>,
    val sources: List<InternalSource>
) {
    val cacheKey: String get() = (if (isSeries) "series:" else "movie:") + id
    val genreLine: String get() = genres.joinToString(", ") { it.title }
}

object InternalCatalogStore {
    private val entries = LinkedHashMap<String, InternalMedia>()
    @Synchronized fun put(item: InternalMedia) { entries[item.cacheKey] = item }
    @Synchronized fun get(id: Int, isSeries: Boolean): InternalMedia? = entries[(if (isSeries) "series:" else "movie:") + id]
}

object InternalCatalogApi {
    private const val API_KEY = "4F5A9C3D9A86FA54EACEDDD635185"
    private const val MOVIES = "https://server-hi-speed-iran.info/api/movie/by/filtres"
    private const val SERIES = "https://server-hi-speed-iran.info/api/serie/by/filtres"
    private const val SEARCH = "https://server-hi-speed-iran.info/api/search"
    private const val SEASONS = "https://server-hi-speed-iran.info/api/season/by/serie"
    private const val GENRES = "https://server-hi-speed-iran.info/api/genre/all"
    private val helpers = listOf("https://hostinnegar.com", "https://windowsdiba.info")
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS).build()

    suspend fun movies(page: Int, genreId: Int = 0, filterType: InternalFilterType = InternalFilterType.DEFAULT): List<InternalMedia> =
        fetchList("$MOVIES/$genreId/${filterType.sortSegment}/$page/$API_KEY", false)

    suspend fun series(page: Int, genreId: Int = 0, filterType: InternalFilterType = InternalFilterType.DEFAULT): List<InternalMedia> =
        fetchList("$SERIES/$genreId/${filterType.sortSegment}/$page/$API_KEY", true)

    suspend fun genres(): List<InternalGenre> {
        val array = JSONArray(request("$GENRES/$API_KEY"))
        return buildList {
            for (i in 0 until array.length()) {
                val g = array.optJSONObject(i) ?: continue
                add(InternalGenre(g.optInt("id"), g.optString("title", "Unknown")))
            }
        }.sortedBy { it.title }
    }

    private val InternalFilterType.sortSegment: String get() = when (this) {
        InternalFilterType.DEFAULT -> "created"
        InternalFilterType.BY_YEAR -> "year"
        InternalFilterType.BY_IMDB -> "imdb"
    }

    suspend fun search(query: String): List<InternalMedia> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20")
        val json = request("$SEARCH/$encoded/$API_KEY/")
        val posters = JSONObject(json).optJSONArray("posters") ?: JSONArray()
        return buildList {
            for (i in 0 until posters.length()) {
                val obj = posters.optJSONObject(i) ?: continue
                val type = obj.optString("type")
                if (type != "movie" && type != "serie") continue
                parseMedia(obj, type == "serie")?.let { add(it) }
            }
        }
    }

    suspend fun seasons(seriesId: Int): List<InternalSeason> {
        val json = request("$SEASONS/$seriesId/$API_KEY/")
        val array = JSONArray(json)
        return buildList {
            for (i in 0 until array.length()) {
                val season = array.optJSONObject(i) ?: continue
                val episodes = season.optJSONArray("episodes") ?: JSONArray()
                val parsedEpisodes = buildList {
                    for (j in 0 until episodes.length()) {
                        val ep = episodes.optJSONObject(j) ?: continue
                        add(InternalEpisode(
                            id = ep.optInt("id"), title = ep.optString("title", "Episode ${j + 1}"),
                            description = ep.optString("description"), duration = ep.optString("duration").takeUnless { it.isBlank() || it == "null" || it == "N/A" },
                            image = ep.optString("image"), sources = parseSources(ep.optJSONArray("sources"))
                        ))
                    }
                }
                add(InternalSeason(season.optInt("id"), season.optString("title", "Season ${i + 1}"), parsedEpisodes))
            }
        }
    }

    suspend fun findById(id: Int, isSeries: Boolean, title: String): InternalMedia? {
        val result = runCatching { search(title) }.getOrNull()
        return result?.firstOrNull { it.id == id && it.isSeries == isSeries }
    }

    private suspend fun fetchList(url: String, isSeries: Boolean): List<InternalMedia> {
        val array = JSONArray(request(url))
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                parseMedia(obj, isSeries)?.let { add(it) }
            }
        }
    }

    private suspend fun request(primary: String): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        val urls = listOf(primary) + helpers.map { helper -> primary.replace(Regex("^https?://[^/]+"), helper) }
        for (url in urls) {
            try {
                val req = Request.Builder().url(url).header("Accept", "application/json").build()
                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                    return@withContext response.body?.string()?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Empty response from Catalog 4")
                }
            } catch (e: Exception) { last = e }
        }
        throw IllegalStateException("Could not reach Catalog 4: ${last?.message ?: "unknown error"}")
    }

    private fun parseMedia(obj: JSONObject, isSeries: Boolean): InternalMedia? {
        val id = obj.optInt("id", 0)
        if (id <= 0) return null
        val genresArray = obj.optJSONArray("genres") ?: JSONArray()
        val genres = buildList {
            for (i in 0 until genresArray.length()) {
                val g = genresArray.optJSONObject(i) ?: continue
                add(InternalGenre(g.optInt("id"), g.optString("title")))
            }
        }
        return InternalMedia(
            id = id, isSeries = isSeries, title = obj.optString("title", "Untitled"),
            description = obj.optString("description"), year = obj.optInt("year"),
            imdb = obj.optDouble("imdb"), rating = obj.optDouble("rating"),
            duration = obj.optString("duration").takeUnless { it.isBlank() || it == "null" || it == "N/A" },
            image = obj.optString("image"), cover = obj.optString("cover"), genres = genres,
            sources = parseSources(obj.optJSONArray("sources"))
        )
    }

    private fun parseSources(array: JSONArray?): List<InternalSource> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val s = array.optJSONObject(i) ?: continue
                val url = s.optString("url").trim()
                if (url.startsWith("https://") || url.startsWith("http://")) {
                    add(InternalSource(s.optInt("id"), s.optString("quality", "Unknown"), s.optString("type"), url))
                }
            }
        }
    }
}
