package com.example.data.internal

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Single source of truth for "is Catalog 4 the currently selected catalog". Backed by its own
 * SharedPreferences file so the choice survives both navigating between tabs (Home/Search/
 * Settings all read this same object) and fully exiting and relaunching the app.
 *
 * Also doubles as the cross-cutting flag the outer Scaffold (AppNavigation.kt) checks to hide
 * the bottom navigation bar while Catalog 4's own player is on screen — matching how the
 * MovieBox/AniFam/Castle pipeline hides it via `viewModel.playInfo`.
 */
object InternalCatalogSelection {
    private const val FILE = "internal_catalog4_selection_v1"
    private const val KEY_ACTIVE = "active"
    private var loaded = false

    var isActive by mutableStateOf(false)
        private set

    /** Set by a search result tap outside Catalog 4's own screen (e.g. the main Search tab), so
     * InternalCatalogScreen can open straight to that title instead of its list. */
    var pendingOpenId: Int? = null
    var pendingOpenIsSeries: Boolean = false
    var pendingOpenTitle: String = ""

    /** True while Catalog 4's own player (InternalCatalogPlayerScreen) is on screen. */
    var isPlaying by mutableStateOf(false)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        isActive = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_ACTIVE, false)
    }

    fun setActive(context: Context, active: Boolean) {
        isActive = active
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_ACTIVE, active).apply()
    }

    /** Called from the Search tab: switches the app to Catalog 4 and opens this exact title. */
    fun openFromSearch(context: Context, id: Int, isSeries: Boolean, title: String) {
        pendingOpenId = id
        pendingOpenIsSeries = isSeries
        pendingOpenTitle = title
        setActive(context, true)
    }
}
