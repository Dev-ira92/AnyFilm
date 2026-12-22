package com.example.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * App-wide "smart translator": instead of hand-maintaining every UI label in strings.xml,
 * any literal UI text wrapped in [tr] (see the `Text(tr("…"))` call sites across the screens)
 * is translated on the fly to whatever language the user picked in Settings, cached on disk so
 * it only hits the network once per string per language, and shown instantly from cache after that.
 *
 * Movie/show titles, people names, episode names etc. are never passed through [tr] — they come
 * from API data (variables), not literals, so they are left exactly as the source provides them.
 *
 * English strings are never translated (no-op) to avoid flicker/cost when the app is already in
 * its source language.
 */
object AutoTranslate {

    private const val PREFS = "auto_translate_cache"
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** In-memory mirror of the persisted cache, "lang|text" -> translation, filled lazily. */
    private val memCache = HashMap<String, String>()
    @Volatile private var loaded = false

    fun currentLang(): String {
        val tag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        return if (tag.isBlank()) "en" else tag.substringBefore('-').lowercase()
    }

    private fun key(lang: String, text: String) = "$lang|$text"

    private suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        mutex.withLock {
            if (loaded) return@withLock
            runCatching {
                val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("map", null)
                if (raw != null) {
                    val obj = JSONObject(raw)
                    obj.keys().forEach { k -> memCache[k] = obj.getString(k) }
                }
            }
            loaded = true
        }
    }

    private fun persist(context: Context) {
        runCatching {
            val obj = JSONObject()
            synchronized(memCache) { memCache.forEach { (k, v) -> obj.put(k, v) } }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("map", obj.toString())
                .apply()
        }
    }

    /** Cached lookup only; returns null if not yet translated (caller keeps showing [text] meanwhile). */
    fun cached(lang: String, text: String): String? = synchronized(memCache) { memCache[key(lang, text)] }

    suspend fun translateAndCache(context: Context, lang: String, text: String): String {
        ensureLoaded(context)
        cached(lang, text)?.let { return it }
        val result = runCatching { TranslateApi.translate(text, lang) }.getOrDefault(text)
        synchronized(memCache) { memCache[key(lang, text)] = result }
        persist(context)
        return result
    }

    /** Fire-and-forget warm-up for a batch of strings (e.g. all labels on a screen), one HTTP call. */
    fun warm(context: Context, lang: String, texts: List<String>) {
        if (lang == "en") return
        scope.launch {
            ensureLoaded(context)
            val missing = texts.distinct().filter { cached(lang, it) == null }
            if (missing.isEmpty()) return@launch
            val translated = runCatching { TranslateApi.translateBatch(missing, lang) }.getOrNull() ?: return@launch
            synchronized(memCache) { missing.forEachIndexed { i, t -> memCache[key(lang, t)] = translated.getOrElse(i) { t } } }
            persist(context)
        }
    }
}

/**
 * Translates [text] to the app's current language and remembers it across recompositions.
 * Shows [text] itself immediately, then swaps in the translation once it's fetched (from cache
 * instantly on repeat views). A no-op when the app language is English, or for blank/short
 * non-letter strings (icons, "-", numbers) where translation would be pointless.
 *
 * Usage: replace `Text("Settings")` with `Text(tr("Settings"))`.
 * Never wrap a movie/show title, person name, or any other value that came from API data —
 * only hardcoded UI literals.
 */
@Composable
fun tr(text: String): String {
    if (text.isBlank() || text.none { it.isLetter() }) return text
    val context = LocalContext.current
    val lang = AutoTranslate.currentLang()
    if (lang == "en") return text
    var shown by remember(text, lang) { mutableStateOf(AutoTranslate.cached(lang, text) ?: text) }
    LaunchedEffect(text, lang) {
        if (AutoTranslate.cached(lang, text) == null) {
            shown = AutoTranslate.translateAndCache(context, lang, text)
        }
    }
    return shown
}
