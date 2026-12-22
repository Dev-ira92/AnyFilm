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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
                    obj.keys().forEach { k ->
                        val v = obj.getString(k)
                        // Older versions cached the English text when a translation failed; drop those so they retry.
                        if (v != k.substringAfter('|')) memCache[k] = v
                    }
                }
            }
            loaded = true
        }
        prefetchModel()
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

    private var persistJob: Job? = null

    /** Writes the cache to disk once things go quiet, instead of after every single string. */
    private fun schedulePersist(context: Context) {
        val app = context.applicationContext
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(1000)
            persist(app)
        }
    }

    /** Cached lookup only; returns null if not yet translated (caller keeps showing [text] meanwhile). */
    fun cached(lang: String, text: String): String? = synchronized(memCache) { memCache[key(lang, text)] }

    /** Strings that came back unchanged this session (brand names, "OK"...), so we don't retry them forever. */
    private val unchanged = HashSet<String>()

    /** Translates one UI string: ML Kit on-device first, then the online endpoint. Failures are never cached. */
    private suspend fun translateOne(lang: String, text: String): String? {
        // Online Google Translate gives the best quality; ML Kit (on-device) is the offline backup.
        runCatching { TranslateApi.translate(text, lang) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        return MlKitTranslate.translate(text, "en", lang)?.takeIf { it.isNotBlank() }
    }

    suspend fun translateAndCache(context: Context, lang: String, text: String): String {
        ensureLoaded(context)
        cached(lang, text)?.let { return it }
        val k = key(lang, text)
        if (synchronized(unchanged) { unchanged.contains(k) }) return text
        val result = translateOne(lang, text) ?: return text
        if (result == text) {
            synchronized(unchanged) { unchanged.add(k) }
            return text
        }
        synchronized(memCache) { memCache[k] = result }
        schedulePersist(context)
        return result
    }

    /** Fire-and-forget warm-up for a batch of strings (e.g. all labels on a screen). */
    fun warm(context: Context, lang: String, texts: List<String>) {
        if (lang == "en") return
        scope.launch {
            ensureLoaded(context)
            texts.distinct().filter { cached(lang, it) == null }.forEach { translateAndCache(context, lang, it) }
        }
    }

    // ---------------------------------------------------------------------------------
    // Long / dynamic content (movie descriptions, genres...). Kept in memory only so the
    // persisted UI-string cache above stays small; on-device translation is fast anyway.
    // ---------------------------------------------------------------------------------

    private val dataCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 300
    }

    fun cachedData(lang: String, text: String): String? = synchronized(dataCache) { dataCache[key(lang, text)] }

    /** True when most letters are Latin, i.e. the text is (probably) English and worth translating. */
    private fun looksLatin(text: String): Boolean {
        var letters = 0
        var latin = 0
        for (c in text) {
            if (c.isLetter()) {
                letters++
                if (c.code < 0x250) latin++
            }
        }
        return letters > 0 && latin * 100 / letters >= 70
    }

    /** Splits long text into pieces of at most [max] chars, cutting at sentence ends where possible. */
    private fun chunk(text: String, max: Int = 450): List<String> {
        if (text.length <= max) return listOf(text)
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (sentence in text.split(Regex("(?<=[.!?\\n])\\s+"))) {
            if (cur.isNotEmpty() && cur.length + sentence.length + 1 > max) {
                out.add(cur.toString())
                cur.setLength(0)
            }
            if (sentence.length > max) {
                sentence.chunked(max).forEach { out.add(it) }
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(sentence)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    /** Translates description-like text from English into [lang]. Returns [text] untouched when it can't. */
    suspend fun translateData(lang: String, text: String): String {
        if (lang == "en" || text.isBlank() || !looksLatin(text)) return text
        cachedData(lang, text)?.let { return it }
        val pieces = chunk(text)
        val translated = ArrayList<String>(pieces.size)
        for (piece in pieces) {
            val t = runCatching { TranslateApi.translate(piece, lang) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: MlKitTranslate.translate(piece, "en", lang)
                ?: return text
            translated.add(t)
        }
        val result = translated.joinToString(" ")
        synchronized(dataCache) { dataCache[key(lang, text)] = result }
        return result
    }

    // ---------------------------------------------------------------------------------
    // Search: turn a non-English query into English so both give the same results.
    // ---------------------------------------------------------------------------------

    private fun scriptLang(text: String, appLang: String): String? {
        for (c in text) {
            if (!c.isLetter()) continue
            val code = c.code
            return when {
                code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF ->
                    if (appLang == "ar" || appLang == "ur" || appLang == "fa") appLang else "fa"
                code in 0x0400..0x04FF -> if (appLang == "uk" || appLang == "bg") appLang else "ru"
                code in 0x0590..0x05FF -> "he"
                code in 0x0900..0x097F -> if (appLang == "mr") appLang else "hi"
                code in 0x0980..0x09FF -> "bn"
                code in 0x0E00..0x0E7F -> "th"
                code in 0x0370..0x03FF -> "el"
                code in 0x3040..0x30FF -> "ja"
                code in 0xAC00..0xD7AF -> "ko"
                code in 0x4E00..0x9FFF -> if (appLang == "ja") "ja" else "zh"
                code < 0x250 -> null // Latin letters: assume it's already English
                else -> null
            }
        }
        return null
    }

    /** English version of a search [query], or null when it is already English (or can't be translated). */
    suspend fun queryToEnglish(query: String): String? {
        val q = query.trim()
        if (q.isBlank()) return null
        val src = scriptLang(q, currentLang()) ?: return null
        val result = runCatching { TranslateApi.translate(q, "en", src) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: MlKitTranslate.translate(q, src, "en")
        return result?.trim()?.takeIf { it.isNotBlank() && !it.equals(q, ignoreCase = true) }
    }

    /** Begin downloading the on-device model for the app's language (safe to call repeatedly). */
    fun prefetchModel() {
        val lang = currentLang()
        if (lang != "en") MlKitTranslate.prefetch("en", lang)
    }

    /** Non-composable lookup for Toasts etc.: cached text now, otherwise English now and a translation for next time. */
    fun now(context: Context, text: String?): String {
        if (text.isNullOrBlank() || text.none { it.isLetter() }) return text ?: ""
        val lang = currentLang()
        if (lang == "en") return text
        cached(lang, text)?.let { return it }
        val app = context.applicationContext
        scope.launch { translateAndCache(app, lang, text) }
        return text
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

/**
 * Same idea as [tr], but for content that comes from the API and is not a fixed UI label:
 * movie / series descriptions and other free text written in English. Translation runs on
 * the device (ML Kit) and is kept in memory only. Text that is already not English is left as is.
 *
 * Never use it for titles or people names.
 */
@Composable
fun trData(text: String): String {
    if (text.isBlank() || text.none { it.isLetter() }) return text
    val lang = AutoTranslate.currentLang()
    if (lang == "en") return text
    var shown by remember(text, lang) { mutableStateOf(AutoTranslate.cachedData(lang, text) ?: text) }
    LaunchedEffect(text, lang) {
        if (AutoTranslate.cachedData(lang, text) == null) {
            shown = AutoTranslate.translateData(lang, text)
        }
    }
    return shown
}

/** Genre / category name in the app's language: hand-written table first, ML Kit for the rest. */
@Composable
fun trGenre(name: String): String {
    val lang = AutoTranslate.currentLang()
    if (lang == "en") return name
    val mapped = GenreTranslations.lookup(lang, name)
    if (mapped != null) return mapped
    return trData(name)
}

/**
 * Non-composable version of [tr] for places where `tr()` can't be called: Toasts, onClick
 * lambdas, callbacks. Returns the cached translation, or the original text (and translates it in
 * the background for next time) when it isn't cached yet.
 */
fun trNow(context: Context, text: String?): String = AutoTranslate.now(context, text)
