package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.local.FavoriteEntity
import com.example.data.local.HistoryEntity
import com.example.data.model.Episode
import com.example.data.model.MovieSubject
import com.example.data.model.StreamItem
import com.example.data.model.SubtitleItem
import com.example.ui.theme.*
import com.example.ui.components.SupportUnlockDialog
import com.example.ui.viewmodel.MovieViewModel
import com.example.ui.viewmodel.ActiveDownload
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import android.net.Uri
import android.content.Intent
import com.example.R
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.input.PasswordVisualTransformation
import android.widget.Toast
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt


import com.example.ui.player.*

@Composable
fun MovieGridItem(
    movie: MovieSubject,
    modifier: Modifier = Modifier.width(110.dp),
    showRating: Boolean = false,
    titleMaxLines: Int = 1,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
        ) {
            val optimalPosterUrl = androidx.compose.runtime.remember(movie.poster) {
                com.example.util.ImageOptimizer.getOptimalUrl(movie.poster, 360)
            }
            val placeholderColor = androidx.compose.runtime.remember(movie.averageHue) {
                com.example.util.ImageOptimizer.parseAverageHue(movie.averageHue)
            }
            val placeholderPainter = androidx.compose.runtime.remember(movie.blurHash, placeholderColor) {
                com.example.util.ImageOptimizer.getBlurHashPainter(movie.blurHash, 20, 20)
                    ?: androidx.compose.ui.graphics.painter.ColorPainter(placeholderColor)
            }

            AsyncImage(
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(optimalPosterUrl)
                    .memoryCacheKey(optimalPosterUrl)
                    .diskCacheKey(optimalPosterUrl)
                    .size(width = 330, height = 480) // Decode at exact 110dp x 160dp card resolution (~3x density) like Vega
                    .precision(coil.size.Precision.INEXACT) // Fast decoding without full uncompressed bitmap in RAM
                    .crossfade(false)
                    .build(),
                contentDescription = movie.name,
                contentScale = ContentScale.Crop,
                placeholder = placeholderPainter,
                error = placeholderPainter,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = movie.name,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary,
            maxLines = titleMaxLines,
            overflow = TextOverflow.Ellipsis
        )
        if (!movie.year.isNullOrBlank() && movie.year != "Not available") {
            Text(
                text = movie.year,
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
fun SearchScreen(viewModel: MovieViewModel, onOpenCatalog4: () -> Unit = {}) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val context = LocalContext.current
    val results by viewModel.searchResults.collectAsState()
    var searchInput by remember { mutableStateOf(viewModel.searchQuery) }
    var isSearchSubmitted by remember { mutableStateOf(false) }
    val searchGridState = rememberLazyGridState()

    // Which catalog this screen searches in — shared with Home's catalog picker and Settings'
    // Manage Providers, so changing it here changes it everywhere, and vice versa.
    LaunchedEffect(Unit) { com.example.data.internal.InternalCatalogSelection.ensureLoaded(context) }
    val isCatalog4 = com.example.data.internal.InternalCatalogSelection.isActive
    val catalogOptions = listOf(
        com.example.data.preferences.PreferencesManager.PROVIDER_MOVIEBOX to "Catalog 1",
        com.example.data.preferences.PreferencesManager.PROVIDER_ANIFAM to "Catalog 2",
        com.example.data.preferences.PreferencesManager.PROVIDER_CASTLE to "Catalog 3",
        "internal_catalog4" to "Catalog 4"
    )
    val currentCatalogKey = if (isCatalog4) "internal_catalog4" else viewModel.activeProvider

    var internalResults by remember { mutableStateOf<List<com.example.data.internal.InternalMedia>>(emptyList()) }
    var isInternalSearching by remember { mutableStateOf(false) }
    var internalError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(searchInput, isCatalog4) {
        if (!isCatalog4) return@LaunchedEffect
        val query = searchInput.trim()
        if (query.length < 2) {
            internalResults = emptyList()
            isInternalSearching = false
            return@LaunchedEffect
        }
        delay(450)
        isInternalSearching = true
        internalError = null
        try {
            internalResults = com.example.data.internal.InternalCatalogApi.search(query)
        } catch (e: Exception) {
            internalError = e.message ?: "Search failed"
        } finally {
            isInternalSearching = false
        }
    }

    LaunchedEffect(viewModel.customCountryIso) {
        viewModel.loadSearchSuggestions()
    }

    // Auto-load more results when scrolling near the bottom of search results
    val shouldLoadMore = remember {
        derivedStateOf {
            val totalItems = searchGridState.layoutInfo.totalItemsCount
            val lastVisible = searchGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 4
        }
    }
    LaunchedEffect(shouldLoadMore.value) {
        if (shouldLoadMore.value && viewModel.canSearchLoadMore && !viewModel.isSearchLoadingMore) {
            viewModel.loadMoreSearchResults()
        }
    }

    BackHandler(enabled = searchInput.isNotEmpty()) {
        searchInput = ""
        isSearchSubmitted = false
        viewModel.searchMovies("")
        focusManager.clearFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDark)
            .padding(16.dp)
    ) {
        OutlinedTextField(
            value = searchInput,
            onValueChange = {
                searchInput = it
                isSearchSubmitted = false
                if (it.isBlank()) {
                    viewModel.searchMovies("")
                } else {
                    viewModel.loadSearchSuggestions(it)
                }
            },
            placeholder = { Text(stringResource(R.string.search), color = TextSecondary) },
            leadingIcon = {
                IconButton(onClick = {
                    if (searchInput.isNotBlank()) {
                        isSearchSubmitted = true
                        viewModel.searchMovies(searchInput, immediate = true)
                        focusManager.clearFocus()
                    }
                }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search), tint = if (searchInput.isNotBlank()) CinematicRed else TextSecondary)
                }
            },
            trailingIcon = {
                if (searchInput.isNotEmpty()) {
                    IconButton(onClick = {
                        searchInput = ""
                        isSearchSubmitted = false
                        viewModel.searchMovies("")
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear), tint = TextSecondary)
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    if (searchInput.isNotBlank()) {
                        isSearchSubmitted = true
                        viewModel.searchMovies(searchInput, immediate = true)
                        focusManager.clearFocus()
                    }
                }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedContainerColor = ObsidianCard,
                unfocusedContainerColor = ObsidianCard,
                focusedBorderColor = CinematicRed,
                unfocusedBorderColor = Color.Transparent
            ),
            shape = RoundedCornerShape(12.dp),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_text_input")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Which catalog to search in — was missing entirely before; now shared with Home/Settings.
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            catalogOptions.forEach { (key, label) ->
                val selected = key == currentCatalogKey
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) CinematicRed else ObsidianCard)
                        .clickable {
                            if (key == "internal_catalog4") {
                                com.example.data.internal.InternalCatalogSelection.setActive(context, true)
                            } else {
                                com.example.data.internal.InternalCatalogSelection.setActive(context, false)
                                if (viewModel.activeProvider != key) viewModel.switchProvider(key)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(label, color = if (selected) Color.White else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isCatalog4) {
            when {
                isInternalSearching -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CinematicRed)
                }
                internalError != null -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(internalError ?: "", color = TextSecondary, fontSize = 14.sp)
                }
                searchInput.trim().length < 2 -> {
                    // Nothing typed yet — just the catalog picker and empty search box.
                }
                internalResults.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.SearchOff, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.no_results_for, searchInput), color = TextSecondary, fontSize = 15.sp)
                    }
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 80.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(internalResults, key = { it.cacheKey }) { media ->
                        InternalPosterCard(media = media) {
                            focusManager.clearFocus()
                            com.example.data.internal.InternalCatalogSelection.openFromSearch(context, media.id, media.isSeries, media.title)
                            onOpenCatalog4()
                        }
                    }
                }
            }
        } else if (viewModel.isSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CinematicRed)
            }
        } else if (!isSearchSubmitted || searchInput.isEmpty()) {
            // Suggestions are hidden: only the search box is active
        } else if (results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.SearchOff, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(64.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.no_results_for, searchInput), color = TextSecondary, fontSize = 15.sp)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = searchGridState,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 80.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(results) { movie ->
                    MovieGridItem(
                        movie = movie,
                        modifier = Modifier.fillMaxWidth(),
                        titleMaxLines = 2
                    ) {
                        focusManager.clearFocus()
                        viewModel.selectSubject(movie)
                    }
                }

                if (viewModel.isSearchLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = CinematicRed,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }
        }
    }
}
