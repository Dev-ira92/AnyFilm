package com.example.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Translation through the unofficial Google Translate web endpoint (no key).
 * It is undocumented and may be rate-limited or blocked, so callers must handle failures.
 *
 * Reused from the Cinema project's TranslateApi/SubtitleTranslator, adapted for translating
 * app UI text instead of subtitle cues. See [AutoTranslate] for the UI-facing cache + composable.
 */
object TranslateApi {

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** Translates [text] into the language [tl] (a code such as "fa", "en", "ar", "tr"). */
    suspend fun translate(text: String, tl: String, sl: String = "auto"): String = withContext(Dispatchers.IO) {
        splitIntoChunks(text, 800).joinToString(" ") { translateChunk(it, tl, sl) }
    }

    /**
     * Translates many short strings in one HTTP call by joining them with a separator the
     * translator is unlikely to touch, then splitting the result back apart. Falls back to
     * translating one-by-one if the split doesn't line up (rare, e.g. on punctuation-only input).
     */
    suspend fun translateBatch(texts: List<String>, tl: String, sl: String = "auto"): List<String> =
        withContext(Dispatchers.IO) {
            if (texts.isEmpty()) return@withContext emptyList()
            val sep = "\n§§\n"
            val joined = texts.joinToString(sep) { it.replace("\n", " ⏎ ") }
            val result = runCatching { translateChunk(joined, tl, sl) }.getOrNull()
            val parts = result?.split(Regex("\\s*§§\\s*"))
            if (parts != null && parts.size == texts.size) {
                parts.map { it.replace("⏎", "\n").trim() }
            } else {
                texts.map { t -> runCatching { translateChunk(t, tl, sl) }.getOrDefault(t) }
            }
        }

    private fun translateChunk(query: String, tl: String, sl: String): String {
        val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl()
            .newBuilder()
            .addQueryParameter("client", "gtx")
            .addQueryParameter("sl", sl)
            .addQueryParameter("tl", tl)
            .addQueryParameter("dt", "t")
            .addQueryParameter("q", query)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AnyFilm/1.0")
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Translate HTTP ${response.code}")
            val body = response.body?.string() ?: throw IOException("Empty translate response")

            // Shape: [[["translated","original",...], ...], null, "en", ...]
            val segments = JSONArray(body).getJSONArray(0)
            return buildString {
                for (i in 0 until segments.length()) {
                    val piece = segments.getJSONArray(i)
                    if (!piece.isNull(0)) append(piece.getString(0))
                }
            }.trim()
        }
    }

    private fun splitIntoChunks(text: String, maxLength: Int): List<String> {
        val sentences = text.trim().split(Regex("(?<=[.!?])\\s+"))
        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            if (current.isNotEmpty() && current.length + sentence.length + 1 > maxLength) {
                chunks += current.toString()
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) chunks += current.toString()

        return chunks.ifEmpty { listOf(text) }
    }
}
