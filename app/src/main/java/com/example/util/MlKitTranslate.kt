package com.example.util

import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.common.model.DownloadConditions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device translation through Google ML Kit. Works offline once the language model
 * (about 30 MB per language, downloaded one time) is on the phone, has no rate limit
 * and no API key. English is the pivot language, so one downloaded model covers both
 * directions (en -> fa and fa -> en).
 *
 * Every function returns null when ML Kit can't do the job right now (unsupported language,
 * model still downloading, no internet for the first download...). Callers then fall back to
 * the online [TranslateApi].
 */
object MlKitTranslate {

    private val translators = HashMap<String, Translator>()
    private val readyPairs = HashSet<String>()

    /** How long we wait for a first-time model download before using the online fallback. */
    private const val DOWNLOAD_WAIT_MS = 4000L

    /** ML Kit's own language code for [tag] ("fa", "ar", "tr"...), or null when unsupported. */
    fun mlKitLang(tag: String): String? = TranslateLanguage.fromLanguageTag(tag.lowercase())

    private fun translatorFor(src: String, tgt: String): Translator = synchronized(translators) {
        translators.getOrPut("$src>$tgt") {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(tgt)
                    .build()
            )
        }
    }

    suspend fun translate(text: String, sourceTag: String, targetTag: String): String? {
        val src = mlKitLang(sourceTag) ?: return null
        val tgt = mlKitLang(targetTag) ?: return null
        if (src == tgt) return text
        return try {
            val translator = translatorFor(src, tgt)
            val pair = "$src>$tgt"
            val ready = synchronized(readyPairs) { readyPairs.contains(pair) }
            if (!ready) {
                val ok = withTimeoutOrNull(DOWNLOAD_WAIT_MS) {
                    translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()
                    true
                }
                if (ok != true) return null
                synchronized(readyPairs) { readyPairs.add(pair) }
            }
            translator.translate(text).awaitTask().trim()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Starts the model download in the background so the first real translation is instant. */
    fun prefetch(sourceTag: String, targetTag: String) {
        val src = mlKitLang(sourceTag) ?: return
        val tgt = mlKitLang(targetTag) ?: return
        if (src == tgt) return
        runCatching {
            translatorFor(src, tgt).downloadModelIfNeeded(DownloadConditions.Builder().build())
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result -> if (cont.isActive) cont.resume(result) }
        addOnFailureListener { error -> if (cont.isActive) cont.resumeWithException(error) }
        addOnCanceledListener { cont.cancel() }
    }
}
