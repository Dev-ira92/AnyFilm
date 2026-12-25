package com.example.ui.screens
import com.example.util.tr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.data.internal.InternalCatalogApi
import com.example.data.internal.InternalCatalogSelection
import com.example.data.internal.InternalCatalogStore
import com.example.data.internal.InternalFilterType
import com.example.data.internal.InternalLibrary
import com.example.data.internal.InternalMedia
import com.example.data.internal.InternalSeason
import com.example.data.internal.InternalSource
import com.example.ui.theme.CinematicRed
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.InternalCatalogViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

private sealed interface InternalRoute {
    data object Catalog : InternalRoute
    data class Detail(val id: Int, val isSeries: Boolean, val title: String) : InternalRoute
    data class Player(val sources: List<InternalSource>, val initialIndex: Int, val title: String) : InternalRoute
}

/**
 * Catalog 4 entry point. Fully self-contained: its own list, its own detail screen, its own
 * player (InternalCatalogPlayer.kt — not the MovieBox/AniFam/Castle pipeline in MovieViewModel/
 * PlayerScreen). Call this from HomeScreen's catalog switcher instead of viewModel.switchProvider(...).
 */
@Composable
fun InternalCatalogScreen(onBack: () -> Unit) {
    val backStack = remember {
        val initial = mutableStateListOf<InternalRoute>(InternalRoute.Catalog)
        // A search result tapped from the main Search tab asked to open straight into this title.
        val pendingId = InternalCatalogSelection.pendingOpenId
        if (pendingId != null) {
            initial.add(InternalRoute.Detail(pendingId, InternalCatalogSelection.pendingOpenIsSeries, InternalCatalogSelection.pendingOpenTitle))
            InternalCatalogSelection.pendingOpenId = null
        }
        initial
    }

    // Catalog 4 is a whole catalog, not a sub-screen — the hardware back button only pops its own
    // Detail/Player stack. At the root list it's left unhandled so the outer "press back to exit"
    // behavior fires, same as it would from the MovieBox/AniFam/Castle dashboard.
    BackHandler(enabled = backStack.size > 1) {
        backStack.removeAt(backStack.lastIndex)
    }

    when (val current = backStack.last()) {
        is InternalRoute.Catalog -> InternalCatalogListScreen(
            onBack = onBack,
            onOpen = { media -> backStack.add(InternalRoute.Detail(media.id, media.isSeries, media.title)) }
        )
        is InternalRoute.Detail -> InternalCatalogDetailScreen(
            id = current.id,
            isSeries = current.isSeries,
            fallbackTitle = current.title,
            onBack = { backStack.removeAt(backStack.lastIndex) },
            onPlay = { sources, index, title -> backStack.add(InternalRoute.Player(sources, index, title)) }
        )
        is InternalRoute.Player -> InternalCatalogPlayerScreen(
            sources = current.sources,
            initialIndex = current.initialIndex,
            title = current.title,
            onBack = { backStack.removeAt(backStack.lastIndex) }
        )
    }
}

@Composable
private fun InternalCatalogListScreen(
    onBack: () -> Unit,
    onOpen: (InternalMedia) -> Unit,
    vm: InternalCatalogViewModel = viewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var searchInput by remember { mutableStateOf("") }
    val gridState = rememberLazyGridState()

    LaunchedEffect(Unit) { vm.start() }
    LaunchedEffect(state.isSeries) { searchInput = "" }
    LaunchedEffect(searchInput) {
        delay(450)
        vm.setQuery(searchInput)
        vm.searchNow(searchInput)
    }
    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 6
        }.distinctUntilChanged().collect { shouldLoad ->
            if (shouldLoad && searchInput.trim().length < 2) vm.load()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(ObsidianDark)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back"), tint = TextPrimary)
            }
            Spacer(Modifier.width(4.dp))
            Text(tr("Catalog 4"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(Modifier.weight(1f))
            if (state.loading || state.loadingMore) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = CinematicRed, strokeWidth = 2.dp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            listOf(false to "Movies", true to "Series").forEach { (isSeries, label) ->
                val selected = state.isSeries == isSeries
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (selected) CinematicRed else ObsidianCard)
                        .clickable { vm.setTab(isSeries) }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    Text(tr(label), color = if (selected) Color.White else TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Sort + genre filters — same idea as CCloud's GenreFilterSection, hidden while searching.
        if (searchInput.trim().length < 2) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                var showSortDialog by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianCard)
                        .clickable { showSortDialog = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        when (state.selectedFilterType) {
                            InternalFilterType.DEFAULT -> tr("Sort: Newest")
                            InternalFilterType.BY_YEAR -> tr("Sort: Year")
                            InternalFilterType.BY_IMDB -> tr("Sort: IMDb")
                        },
                        color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                }

                var showGenreDialog by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianCard)
                        .clickable { showGenreDialog = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    val genreTitle = if (state.selectedGenreId == 0) tr("All genres")
                        else state.genres.firstOrNull { it.id == state.selectedGenreId }?.title ?: tr("All genres")
                    Text(genreTitle, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                }

                if (showSortDialog) {
                    InternalOptionPickerDialog(
                        title = tr("Sort by"),
                        options = listOf(
                            tr("Newest") to (state.selectedFilterType == InternalFilterType.DEFAULT),
                            tr("By Year") to (state.selectedFilterType == InternalFilterType.BY_YEAR),
                            tr("By IMDb") to (state.selectedFilterType == InternalFilterType.BY_IMDB)
                        ),
                        onSelect = { index ->
                            vm.selectFilterType(listOf(InternalFilterType.DEFAULT, InternalFilterType.BY_YEAR, InternalFilterType.BY_IMDB)[index])
                            showSortDialog = false
                        },
                        onDismiss = { showSortDialog = false }
                    )
                }
                if (showGenreDialog) {
                    val genreOptions = listOf(0 to tr("All genres")) + state.genres.map { it.id to it.title }
                    InternalOptionPickerDialog(
                        title = tr("Genre"),
                        options = genreOptions.map { (id, label) -> label to (id == state.selectedGenreId) },
                        onSelect = { index ->
                            vm.selectGenre(genreOptions[index].first)
                            showGenreDialog = false
                        },
                        onDismiss = { showGenreDialog = false }
                    )
                }
            }
        }

        OutlinedTextField(
            value = searchInput,
            onValueChange = { searchInput = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            placeholder = { Text(tr("Search Catalog 4")) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedContainerColor = ObsidianCard,
                unfocusedContainerColor = ObsidianCard,
                focusedBorderColor = CinematicRed,
                unfocusedBorderColor = Color.Transparent
            )
        )

        Spacer(Modifier.height(4.dp))

        when {
            state.error != null && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.error ?: "", color = TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = vm::retry) { Text(tr("Retry"), color = CinematicRed) }
                }
            }
            state.loading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CinematicRed)
            }
            state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (searchInput.trim().length >= 2) tr("No results found") else tr("Nothing to show yet"),
                    color = TextSecondary, fontSize = 14.sp
                )
            }
            else -> LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 80.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items = state.items, key = { it.cacheKey }) { media ->
                    InternalPosterCard(media = media, onClick = { onOpen(media) })
                }
                if (state.loadingMore) {
                    item(span = { GridItemSpan(3) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = CinematicRed, strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reliable, theme-correct replacement for a plain Material3 DropdownMenu (whose default surface
 * color here came out white-on-white). Reuses AlertDialog's containerColor, which is explicit
 * and already proven correct elsewhere in this file.
 */
@Composable
internal fun InternalOptionPickerDialog(
    title: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (index: Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { index, (label, selected) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(index) }.padding(vertical = 8.dp)
                    ) {
                        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = CinematicRed))
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = TextPrimary, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close"), color = CinematicRed) } },
        containerColor = ObsidianDark,
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
internal fun InternalPosterCard(media: InternalMedia, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(ObsidianCard)
        ) {
            AsyncImage(
                model = media.image.takeIf { it.startsWith("http") },
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (media.rating > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text("★ " + "%.1f".format(media.rating), color = Color(0xFFFFC107), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(media.title, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val subtitle = listOf(media.year.takeIf { it > 0 }?.toString(), media.genreLine.takeIf { it.isNotBlank() })
            .filterNotNull().joinToString(" · ")
        if (subtitle.isNotBlank()) {
            Text(subtitle, fontSize = 11.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun InternalCatalogDetailScreen(
    id: Int,
    isSeries: Boolean,
    fallbackTitle: String,
    onBack: () -> Unit,
    onPlay: (sources: List<InternalSource>, index: Int, title: String) -> Unit
) {
    val context = LocalContext.current
    var media by remember(id, isSeries) { mutableStateOf(InternalCatalogStore.get(id, isSeries)) }
    var seasons by remember(id) { mutableStateOf<List<InternalSeason>>(emptyList()) }
    var selectedSeason by remember(id) { mutableIntStateOf(0) }
    var loading by remember(id) { mutableStateOf(media == null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var favoriteTick by remember { mutableStateOf(0) }

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) { InternalLibrary.ensureLoaded(context) }

    LaunchedEffect(id, isSeries) {
        if (media == null) {
            loading = true
            val found = withContext(Dispatchers.IO) { InternalCatalogApi.findById(id, isSeries, fallbackTitle) }
            media = found
            found?.let(InternalCatalogStore::put)
            if (found == null) error = "Could not load details for this title."
        }
        if (isSeries) {
            runCatching { InternalCatalogApi.seasons(id) }
                .onSuccess { seasons = it }
                .onFailure { error = it.message ?: "Could not load seasons." }
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().background(ObsidianDark)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back"), tint = TextPrimary)
            }
            Spacer(Modifier.width(4.dp))
            Text(tr("Details"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.TopCenter) {
                    CircularProgressIndicator(color = CinematicRed)
                }
                media == null -> Text(error?.let { tr(it) } ?: tr("Title not found."), color = TextSecondary)
                else -> {
                    val item = media!!
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .width(116.dp)
                                .height(174.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianCard)
                        ) {
                            AsyncImage(
                                model = item.image.takeIf { it.startsWith("http") },
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(item.title, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            val meta = listOf(
                                item.year.takeIf { it > 0 }?.toString(),
                                if (item.rating > 0) "★ " + "%.1f".format(item.rating) else null,
                                item.duration
                            ).filterNotNull().filter { it.isNotBlank() }
                            if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = TextSecondary, fontSize = 12.sp)
                            if (item.genreLine.isNotBlank()) Text(item.genreLine, color = TextSecondary, fontSize = 12.sp)
                        }
                    }

                    val isSaved = remember(item.cacheKey, favoriteTick) { InternalLibrary.isFavorite(item) }
                    OutlinedButton(
                        onClick = {
                            InternalLibrary.toggleFavorite(context, item)
                            favoriteTick++
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isSaved) CinematicRed else TextPrimary),
                        border = BorderStroke(1.dp, if (isSaved) CinematicRed else ObsidianCard)
                    ) {
                        Icon(if (isSaved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSaved) tr("Saved to favorites") else tr("Add to favorites"))
                    }

                    if (item.description.isNotBlank()) {
                        Text(item.description, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                    }

                    if (!isSeries) {
                        Text(tr("Sources"), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (item.sources.isEmpty()) {
                            Text(tr("No playable source for this title."), color = TextSecondary, fontSize = 13.sp)
                        }
                        item.sources.forEach { source ->
                            SourceButton(
                                allSources = item.sources,
                                source = source,
                                displayTitle = item.title,
                                onPlay = { sources, index, playTitle ->
                                    InternalLibrary.recordPlay(context, item)
                                    onPlay(sources, index, playTitle)
                                }
                            )
                        }
                    } else {
                        Text(tr("Seasons & Episodes"), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (seasons.isEmpty()) {
                            Text(tr("No episodes available for this title."), color = TextSecondary, fontSize = 13.sp)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            seasons.forEachIndexed { index, season ->
                                val selected = selectedSeason == index
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (selected) CinematicRed else ObsidianCard)
                                        .clickable { selectedSeason = index }
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(season.title, color = if (selected) Color.White else TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        val season = seasons.getOrNull(selectedSeason)
                        season?.episodes?.forEach { episode ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ObsidianCard)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(episode.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                if (episode.description.isNotBlank()) {
                                    Text(episode.description, color = TextSecondary, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                                if (episode.sources.isEmpty()) {
                                    Text(tr("No source available."), color = TextSecondary, fontSize = 12.sp)
                                }
                                episode.sources.forEach { source ->
                                    SourceButton(
                                        allSources = episode.sources,
                                        source = source,
                                        displayTitle = "${item.title} · ${season.title} · ${episode.title}",
                                        onPlay = { sources, index, playTitle ->
                                            InternalLibrary.recordPlay(context, item)
                                            onPlay(sources, index, playTitle)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (error != null) Text(tr(error!!), color = Color(0xFFEF5350), fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * One quality row. Tapping it offers Play (Catalog 4's own player) or Download & Play Options
 * (external apps / browser / copy link) — same two-step flow as CCloud's SingleMovieScreen.
 */
@Composable
private fun SourceButton(
    allSources: List<InternalSource>,
    source: InternalSource,
    displayTitle: String,
    onPlay: (sources: List<InternalSource>, index: Int, title: String) -> Unit
) {
    val context = LocalContext.current
    var showActionDialog by remember { mutableStateOf(false) }
    var showDownloadDialog by remember { mutableStateOf(false) }

    Button(
        onClick = { showActionDialog = true },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary),
        shape = RoundedCornerShape(10.dp)
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = CinematicRed, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            listOf(source.quality, source.type).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { tr("Play") },
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.Filled.Download, contentDescription = tr("Download"), tint = TextSecondary, modifier = Modifier.size(18.dp))
    }

    if (showActionDialog) {
        InternalSourceActionDialog(
            source = source,
            onDismiss = { showActionDialog = false },
            onPlay = {
                val index = allSources.indexOf(source).let { if (it < 0) 0 else it }
                onPlay(allSources, index, displayTitle)
            },
            onDownloadOptions = { showDownloadDialog = true }
        )
    }
    if (showDownloadDialog) {
        InternalDownloadOptionsDialog(
            onDismiss = { showDownloadDialog = false },
            onCopyLink = { InternalDownloadUtils.copyToClipboard(context, source.url) },
            onDownloadWithBrowser = { InternalDownloadUtils.openUrl(context, source.url) },
            onDownloadWithADM = { InternalDownloadUtils.openWithADM(context, source.url) },
            onOpenInVLC = { InternalDownloadUtils.openWithVLC(context, source.url) },
            onOpenInMXPlayer = { InternalDownloadUtils.openWithMXPlayer(context, source.url) },
            onOpenInKMPlayer = { InternalDownloadUtils.openWithKMPlayer(context, source.url) }
        )
    }
}

