package com.example.ui.screens

import android.net.Uri
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MediaItem.SubtitleConfiguration
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import coil.compose.AsyncImage
import com.euthopiar.core.addons.AddonRepository
import com.euthopiar.core.js.JsPluginStorage
import com.euthopiar.core.model.CatalogRow
import com.euthopiar.core.model.EpisodeItem
import com.euthopiar.core.model.MediaDetail
import com.euthopiar.core.model.MediaItem
import com.euthopiar.core.model.MediaType
import com.euthopiar.core.model.DownloadOption
import com.euthopiar.core.model.StreamContainer
import com.euthopiar.core.repository.ProviderRepository
import com.euthopiar.core.p2p.P2pStreamingEngine
import com.euthopiar.core.p2p.P2pStreamingState
import com.euthopiar.core.p2p.P2pSettingsRepository
import com.euthopiar.core.p2p.extractP2pStreamRequest
import com.example.data.filmhub.FilmHubCatalogSelection
import com.example.ui.theme.CinematicRed
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.MovieViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


private suspend fun <T> cancellableRunCatching(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}

private sealed interface FilmHubRoute {
    data object Home : FilmHubRoute
    data class Detail(val item: MediaItem) : FilmHubRoute
    data class Player(val item: MediaItem, val episode: EpisodeItem?) : FilmHubRoute
}

@Composable
fun FilmHubCatalogScreen(onBack: () -> Unit, viewModel: MovieViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val addonRepository = remember(context) { AddonRepository.getInstance(context) }
    val pluginStorage = remember(context) { JsPluginStorage.getInstance(context) }
    val providerRepository = remember { ProviderRepository.Default }
    val addonsState by addonRepository.uiState.collectAsStateWithLifecycle()
    val pluginScrapers by pluginStorage.scrapersFlow.collectAsStateWithLifecycle()
    val pluginRepositories by pluginStorage.repositoriesFlow.collectAsStateWithLifecycle()
    var showSourcesManager by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf<FilmHubRoute>(FilmHubRoute.Home) }
    var rows by remember { mutableStateOf<List<CatalogRow>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun loadHome() {
        scope.launch {
            loading = true
            error = null
            try {
                addonRepository.initialize()
                pluginStorage.initialize()
                cancellableRunCatching { pluginStorage.checkAndAutoUpdatePlugins(installNewFromRepos = false) }
                // Restore installed JavaScript scrapers into Film-Hub's isolated registry.
                // Resolve the bundled default Stremio manifests before building the rails.
                addonRepository.uiState.value.addons.forEach { addon ->
                    if (addon.enabled && addon.manifest == null) addonRepository.refreshAddon(addon.manifestUrl)
                }
                rows = withContext(Dispatchers.IO) { providerRepository.getHomeCatalog() }
                if (rows.isEmpty()) error = "No catalog data is available. Check your connection or add-ons."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                error = t.message ?: "Could not load Film-Hub catalog."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { loadHome() }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            searchResults = emptyList()
        } else {
            delay(450)
            searchResults = cancellableRunCatching { withContext(Dispatchers.IO) { providerRepository.search(q, isGlobal = true) } }.getOrDefault(emptyList())
        }
    }

    BackHandler(enabled = route !is FilmHubRoute.Home) {
        route = when (val current = route) {
            is FilmHubRoute.Player -> FilmHubRoute.Detail(current.item)
            is FilmHubRoute.Detail -> FilmHubRoute.Home
            FilmHubRoute.Home -> FilmHubRoute.Home
        }
    }

    when (val current = route) {
        FilmHubRoute.Home -> FilmHubHome(
            rows = rows,
            searchResults = searchResults,
            query = query,
            onQuery = { query = it },
            loading = loading,
            error = error,
            onReload = ::loadHome,
            onBack = onBack,
            onManageSources = { showSourcesManager = true },
            onOpen = { route = FilmHubRoute.Detail(it) }
        )
        is FilmHubRoute.Detail -> FilmHubDetail(
            item = current.item,
            repository = providerRepository,
            viewModel = viewModel,
            onBack = { route = FilmHubRoute.Home },
            onPlay = { episode -> route = FilmHubRoute.Player(current.item, episode) }
        )
        is FilmHubRoute.Player -> com.euthopiar.ui.player.PlayerScreen(
            mediaId = current.item.id,
            provider = current.item.provider,
            type = current.item.type.name,
            episodeData = current.episode?.data,
            mediaTitle = current.item.title,
            episodeTitle = current.episode?.title,
            initialSeason = current.episode?.seasonNumber,
            initialEpisode = current.episode?.episodeNumber,
            onBack = { route = FilmHubRoute.Detail(current.item) }
        )
    }

    if (showSourcesManager) {
        // The full, unmodified Film-Hub "Plugins & Scrapers" settings page (repositories,
        // marketplace, installed addons, live tester, priority ordering) rather than the
        // lightweight dialog, as requested.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showSourcesManager = false; loadHome() },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            com.euthopiar.ui.settings.pages.PluginsSettingsPage(
                onBack = { showSourcesManager = false; loadHome() }
            )
        }
    }
}

@Composable
private fun FilmHubHome(
    rows: List<CatalogRow>, searchResults: List<MediaItem>, query: String,
    onQuery: (String) -> Unit, loading: Boolean, error: String?, onReload: () -> Unit,
    onBack: () -> Unit, onManageSources: () -> Unit, onOpen: (MediaItem) -> Unit
) {
    Column(Modifier.fillMaxSize().background(ObsidianDark)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = TextPrimary) }
            Text("Film-Hub · Catalog 5", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onManageSources) { Text("Sources", color = CinematicRed, fontSize = 12.sp) }
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = CinematicRed, strokeWidth = 2.dp)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(16.dp)).background(ObsidianCard).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, tint = TextSecondary)
            Spacer(Modifier.width(8.dp))
            BasicTextField(value = query, onValueChange = onQuery, modifier = Modifier.weight(1f), singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 14.sp), decorationBox = { inner -> if (query.isEmpty()) Text("Search movies and series", color = TextSecondary, fontSize = 14.sp); inner() })
        }
        if (error != null) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = TextSecondary)
                TextButton(onClick = onReload) { Text("Retry", color = CinematicRed) }
            }
        }
        val visible = if (query.trim().length >= 2) listOf(CatalogRow("Search results", searchResults)) else rows
        if (visible.isEmpty() && loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CinematicRed) }
        else LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(visible) { row ->
                Column {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(row.title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        row.subtitle?.let { Text(it, color = TextSecondary, fontSize = 11.sp) }
                    }
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(row.items, key = { "${it.type}:${it.id}" }) { item -> FilmHubPoster(item, onOpen) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilmHubSourcesManagerDialog(
    addonRepository: AddonRepository,
    pluginStorage: JsPluginStorage,
    addonsState: List<com.euthopiar.core.addons.ManagedAddon>,
    pluginRepositories: List<String>,
    pluginCount: Int,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var addonUrl by remember { mutableStateOf("") }
    var pluginRepoUrl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianCard,
        title = { Text("Film-Hub sources", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Stremio Add-ons · ${addonsState.size}", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(value = addonUrl, onValueChange = { addonUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Addon manifest URL") })
                Button(onClick = {
                    scope.launch {
                        busy = true
                        val result = addonRepository.installAddon(addonUrl)
                        message = if (result.isSuccess) "Addon installed" else result.exceptionOrNull()?.message ?: "Addon install failed"
                        addonUrl = ""
                        busy = false
                    }
                }, enabled = addonUrl.isNotBlank() && !busy, colors = ButtonDefaults.buttonColors(containerColor = CinematicRed)) { Text("Install add-on") }
                addonsState.forEach { addon ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(addon.displayTitle, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(addon.manifestUrl, color = TextSecondary, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(checked = addon.enabled, onCheckedChange = { enabled -> scope.launch { addonRepository.toggleAddon(addon.manifestUrl, enabled) } })
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = .1f))
                Text("JavaScript scraper repositories · $pluginCount scrapers", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(value = pluginRepoUrl, onValueChange = { pluginRepoUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Scraper repository URL") })
                Button(onClick = {
                    scope.launch {
                        busy = true
                        val result = pluginStorage.addRepository(pluginRepoUrl)
                        message = if (result.isSuccess) "Repository installed (${result.getOrNull()?.scrapers?.size ?: 0} scrapers)" else result.exceptionOrNull()?.message ?: "Repository install failed"
                        pluginRepoUrl = ""
                        busy = false
                    }
                }, enabled = pluginRepoUrl.isNotBlank() && !busy, colors = ButtonDefaults.buttonColors(containerColor = CinematicRed)) { Text("Download scrapers") }
                pluginRepositories.forEach { repo ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(repo, color = TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { scope.launch { pluginStorage.removeRepository(repo) } }) { Text("Remove", color = CinematicRed) }
                    }
                }
                message?.let { Text(it, color = TextSecondary, fontSize = 11.sp) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinematicRed)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = CinematicRed) } }
    )
}

@Composable
private fun FilmHubPoster(item: MediaItem, onOpen: (MediaItem) -> Unit) {
    Column(Modifier.width(116.dp).clickable { onOpen(item) }) {
        AsyncImage(model = item.posterUrl, contentDescription = item.title, modifier = Modifier.fillMaxWidth().height(166.dp).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.height(6.dp))
        Text(item.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(item.year?.toString() ?: item.type.name.replace('_', ' '), color = TextSecondary, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun FilmHubDetail(item: MediaItem, repository: ProviderRepository, viewModel: MovieViewModel, onBack: () -> Unit, onPlay: (EpisodeItem?) -> Unit) {
    val context = LocalContext.current
    var detail by remember(item.id) { mutableStateOf<MediaDetail?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    var downloadOptions by remember { mutableStateOf<List<DownloadOption>>(emptyList()) }
    var showDownloadDialog by remember { mutableStateOf(false) }
    var downloadLoading by remember { mutableStateOf(false) }
    var downloadMessage by remember { mutableStateOf<String?>(null) }
    var downloadTargetTitle by remember(item.id) { mutableStateOf(item.title) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.id) { detail = cancellableRunCatching { repository.getDetails(item) }.getOrNull(); loading = false }

    fun findDownloads(episode: EpisodeItem?) {
        scope.launch {
            downloadLoading = true
            downloadMessage = null
            val payload = episode?.data ?: item.id
            downloadTargetTitle = episode?.let { "${item.title} S${it.seasonNumber}E${it.episodeNumber} ${it.title}" } ?: item.title
            downloadOptions = cancellableRunCatching { repository.getDownloadLinks(payload, providerName = item.provider) }.getOrDefault(emptyList())
            downloadLoading = false
            showDownloadDialog = true
            if (downloadOptions.isEmpty()) downloadMessage = "No download sources were returned."
        }
    }

    Column(Modifier.fillMaxSize().background(ObsidianDark)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = TextPrimary) }
            Text(item.title, color = TextPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                AsyncImage(model = detail?.backdropUrl ?: item.backdropUrl ?: item.posterUrl, contentDescription = null, modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(18.dp)))
                Spacer(Modifier.height(12.dp))
                Text(item.title, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(listOfNotNull(item.year?.toString(), item.rating?.let { "★ $it" }, item.type.name.replace('_', ' ')).joinToString(" · "), color = TextSecondary, fontSize = 12.sp)
                detail?.synopsis?.let { Text(it, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp) }
                if (loading) CircularProgressIndicator(color = CinematicRed, modifier = Modifier.padding(12.dp))
            }
            if (item.type != MediaType.TV_SERIES && item.type != MediaType.ANIME) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { onPlay(null) }, colors = ButtonDefaults.buttonColors(containerColor = CinematicRed), modifier = Modifier.weight(1f)) { Icon(Icons.Filled.PlayArrow, null); Text(" Play") }
                        OutlinedButton(onClick = { findDownloads(null) }, modifier = Modifier.weight(1f)) { Text("Download") }
                    }
                }
            } else {
                items(detail?.episodes.orEmpty()) { episode ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ObsidianCard).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { onPlay(episode) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PlayArrow, null, tint = CinematicRed)
                            Spacer(Modifier.width(8.dp))
                            Column { Text("S${episode.seasonNumber} · E${episode.episodeNumber}  ${episode.title}", color = TextPrimary, fontWeight = FontWeight.SemiBold); episode.description?.let { Text(it, color = TextSecondary, maxLines = 2, fontSize = 11.sp) } }
                        }
                        TextButton(onClick = { findDownloads(episode) }) { Text("Download", color = CinematicRed, fontSize = 11.sp) }
                    }
                }
            }
        }
    }

    if (showDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            containerColor = ObsidianCard,
            title = { Text("Download sources", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (downloadLoading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinematicRed)
                    if (downloadOptions.isEmpty()) Text(downloadMessage ?: "No sources found.", color = TextSecondary)
                    downloadOptions.forEach { option ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = .05f)).clickable {
                            val pathExtension = option.url.substringBefore('?').substringAfterLast('.', "").lowercase()
                            val unsupported = option.container == StreamContainer.DASH ||
                                option.container == StreamContainer.P2P ||
                                option.container == StreamContainer.MKV ||
                                option.container == StreamContainer.WEBM ||
                                option.container == StreamContainer.TS ||
                                pathExtension in setOf("mkv", "webm", "ts", "avi", "mov")
                            val isHls = option.isM3u8 || option.container == StreamContainer.HLS || option.url.contains(".m3u8", ignoreCase = true)
                            val ok = if (unsupported) false else viewModel.startFilmHubDownload(
                                context = context,
                                title = downloadTargetTitle,
                                url = option.url,
                                headers = option.headers,
                                quality = option.quality,
                                posterUrl = item.posterUrl ?: "",
                                isHls = isHls
                            )
                            downloadMessage = when {
                                ok -> "Added to Film-Hub's in-app download queue. Manage it from Downloads."
                                option.container == StreamContainer.DASH -> "DASH downloading is not implemented yet. This source was not added."
                                option.container == StreamContainer.P2P -> "P2P downloading is not implemented yet. This source was not added."
                                option.container == StreamContainer.MKV || option.container == StreamContainer.WEBM || option.container == StreamContainer.TS || pathExtension in setOf("mkv", "webm", "ts", "avi", "mov") -> "This file format is not yet supported by the MP4 download pipeline."
                                else -> "This source could not be added. Check its URL or required headers."
                            }
                        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(option.title.ifBlank { option.source }, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text(listOfNotNull(option.quality, option.size, option.provider).joinToString(" · "), color = TextSecondary, fontSize = 10.sp)
                            }
                            Text("ADD", color = CinematicRed, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                    }
                    downloadMessage?.let { Text(it, color = TextSecondary, fontSize = 11.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { showDownloadDialog = false }) { Text("Done", color = CinematicRed) } }
        )
    }
}


private fun formatFilmHubTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}
