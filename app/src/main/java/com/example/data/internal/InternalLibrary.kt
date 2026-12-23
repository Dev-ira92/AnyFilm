package com.example.data.internal

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Independent on-device library for Catalog 4; never shares storage keys with other providers. */
data class InternalHistoryEntry(val item: InternalMedia, val watchedAt: Long)

object InternalLibrary {
    private const val FILE = "internal_catalog4_library_v1"
    private const val FAVORITES = "favorites"
    private const val HISTORY = "history"
    private const val MAX_HISTORY = 100

    var favorites by mutableStateOf<List<InternalMedia>>(emptyList())
        private set
    var history by mutableStateOf<List<InternalHistoryEntry>>(emptyList())
        private set

    private var loaded = false

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        favorites = decode(prefs.getString(FAVORITES, null))
        history = runCatching {
            val array = JSONArray(prefs.getString(HISTORY, "[]") ?: "[]")
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val item = decodeItem(obj) ?: return@mapNotNull null
                InternalHistoryEntry(item, obj.optLong("watchedAt"))
            }
        }.getOrDefault(emptyList())
        loaded = true
    }

    fun ensureLoaded(context: Context) { if (!loaded) load(context) }

    fun isFavorite(item: InternalMedia): Boolean = favorites.any { it.cacheKey == item.cacheKey }

    fun toggleFavorite(context: Context, item: InternalMedia): Boolean {
        val saved = !isFavorite(item)
        favorites = if (saved) listOf(item) + favorites.filterNot { it.cacheKey == item.cacheKey }
            else favorites.filterNot { it.cacheKey == item.cacheKey }
        persist(context)
        return saved
    }

    fun recordPlay(context: Context, item: InternalMedia) {
        history = (listOf(InternalHistoryEntry(item, System.currentTimeMillis())) +
            history.filterNot { it.item.cacheKey == item.cacheKey }).take(MAX_HISTORY)
        persist(context)
    }

    fun clearHistory(context: Context) { history = emptyList(); persist(context) }
    fun clearFavorites(context: Context) { favorites = emptyList(); persist(context) }

    private fun persist(context: Context) {
        runCatching {
            val fav = JSONArray().apply { favorites.forEach { put(encodeItem(it)) } }
            val hist = JSONArray().apply { history.forEach { entry ->
                put(encodeItem(entry.item).put("watchedAt", entry.watchedAt))
            } }
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString(FAVORITES, fav.toString()).putString(HISTORY, hist.toString()).apply()
        }
    }

    private fun decode(raw: String?): List<InternalMedia> = runCatching {
        val array = JSONArray(raw ?: "[]")
        (0 until array.length()).mapNotNull { decodeItem(array.optJSONObject(it) ?: return@mapNotNull null) }
    }.getOrDefault(emptyList())

    private fun encodeItem(item: InternalMedia) = JSONObject().apply {
        put("id", item.id); put("series", item.isSeries); put("title", item.title)
        put("description", item.description); put("year", item.year); put("imdb", item.imdb)
        put("rating", item.rating); put("duration", item.duration ?: "")
        put("image", item.image); put("cover", item.cover)
        put("genres", JSONArray().apply { item.genres.forEach { put(JSONObject().put("id", it.id).put("title", it.title)) } })
    }

    private fun decodeItem(o: JSONObject): InternalMedia? {
        val id = o.optInt("id")
        if (id <= 0) return null
        val genres = o.optJSONArray("genres") ?: JSONArray()
        return InternalMedia(
            id = id, isSeries = o.optBoolean("series"), title = o.optString("title"),
            description = o.optString("description"), year = o.optInt("year"),
            imdb = o.optDouble("imdb"), rating = o.optDouble("rating"),
            duration = o.optString("duration").takeIf { it.isNotBlank() },
            image = o.optString("image"), cover = o.optString("cover"),
            genres = (0 until genres.length()).mapNotNull { i ->
                val g = genres.optJSONObject(i) ?: return@mapNotNull null
                InternalGenre(g.optInt("id"), g.optString("title"))
            }, sources = emptyList()
        )
    }
}
