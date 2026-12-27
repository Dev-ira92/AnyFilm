package com.example.data.filmhub

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Observable, isolated selection state for Catalog 5. It never mutates ANYFILM's providers. */
object FilmHubCatalogSelection {
    private const val PREFS = "filmhub_catalog5_selection"
    private const val KEY_ACTIVE = "active"

    var isActive: Boolean by mutableStateOf(false)
        private set

    var isPlaying: Boolean by mutableStateOf(false)

    @Volatile
    private var loaded = false

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        isActive = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ACTIVE, false)
        loaded = true
    }

    fun setActive(context: Context, active: Boolean) {
        isActive = active
        loaded = true
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ACTIVE, active).apply()
    }
}
