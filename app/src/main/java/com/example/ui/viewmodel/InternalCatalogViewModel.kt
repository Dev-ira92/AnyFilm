package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.internal.InternalCatalogApi
import com.example.data.internal.InternalCatalogStore
import com.example.data.internal.InternalMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InternalCatalogState(
    val items: List<InternalMedia> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val endReached: Boolean = false,
    val query: String = "",
    val isSeries: Boolean = false
)

class InternalCatalogViewModel : ViewModel() {
    private val _state = MutableStateFlow(InternalCatalogState())
    val state: StateFlow<InternalCatalogState> = _state.asStateFlow()
    private var page = 0
    private var busy = false
    private var searchMode = false
    private var requestVersion = 0

    fun start() { if (_state.value.items.isEmpty() && !_state.value.loading) load(reset = true) }

    fun setTab(series: Boolean) {
        if (_state.value.isSeries == series) return
        requestVersion++
        busy = false
        _state.update { it.copy(isSeries = series, query = "", items = emptyList(), error = null, endReached = false) }
        searchMode = false
        load(reset = true)
    }

    fun setQuery(value: String) { _state.update { it.copy(query = value) } }

    fun searchNow(query: String) {
        if (query.trim().length < 2) {
            if (searchMode) {
                requestVersion++
                busy = false
                searchMode = false
                load(reset = true)
            }
            return
        }
        searchMode = true
        val token = ++requestVersion
        viewModelScope.launch {
            busy = true
            _state.update { it.copy(loading = true, loadingMore = false, error = null, items = emptyList(), endReached = true) }
            try {
                val results = InternalCatalogApi.search(query.trim())
                if (token != requestVersion) return@launch
                results.forEach(InternalCatalogStore::put)
                _state.update { current -> current.copy(items = results.filter { m -> m.isSeries == current.isSeries }, loading = false, error = null) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (token == requestVersion) _state.update { it.copy(loading = false, error = e.message ?: "Search failed") } }
            finally { if (token == requestVersion) busy = false }
        }
    }

    fun load(reset: Boolean = false) {
        if (busy || searchMode) return
        if (reset) { page = 0; _state.update { it.copy(items = emptyList(), loading = true, loadingMore = false, error = null, endReached = false) } }
        if (_state.value.endReached) return
        busy = true
        val token = ++requestVersion
        val tabIsSeries = _state.value.isSeries
        if (!reset) _state.update { it.copy(loadingMore = true, error = null) }
        viewModelScope.launch {
            try {
                val batch = if (tabIsSeries) InternalCatalogApi.series(page) else InternalCatalogApi.movies(page)
                if (token != requestVersion) return@launch
                batch.forEach(InternalCatalogStore::put)
                _state.update { current ->
                    val merged = (if (reset) emptyList() else current.items) + batch.filter { n -> current.items.none { it.cacheKey == n.cacheKey } }
                    current.copy(items = merged, loading = false, loadingMore = false, error = null, endReached = batch.isEmpty())
                }
                if (batch.isNotEmpty()) page++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (token == requestVersion) _state.update { it.copy(loading = false, loadingMore = false, error = e.message ?: "Failed to load") } }
            finally { if (token == requestVersion) busy = false }
        }
    }

    fun retry() { if (searchMode) searchNow(_state.value.query) else load(reset = _state.value.items.isEmpty()) }
}
