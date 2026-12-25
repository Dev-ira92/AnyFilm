package com.example.ui.screens
import com.example.util.tr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.internal.InternalCatalogSelection
import com.example.data.internal.InternalSource
import com.example.ui.theme.CinematicRed
import com.example.ui.theme.ObsidianDark
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.delay

private val SPEED_OPTIONS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private const val SEEK_STEP_MS = 10_000L

/**
 * Catalog 4's own player — tap/double-tap gestures, speed control, audio/subtitle track
 * selection and quality switching, matching the feature set of CCloud's VideoPlayerActivity,
 * but written as a composable so it fits AnyFilm's single-activity Compose app.
 */
@Composable
fun InternalCatalogPlayerScreen(
    sources: List<InternalSource>,
    initialIndex: Int,
    title: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity

    BackHandler(onBack = onBack)

    // Lets the outer Scaffold (AppNavigation.kt) know to hide its bottom nav bar, the same way
    // it already does for the MovieBox/AniFam/Castle player via viewModel.playInfo.
    DisposableEffect(Unit) {
        InternalCatalogSelection.isPlaying = true
        onDispose { InternalCatalogSelection.isPlaying = false }
    }

    DisposableEffect(Unit) {
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity?.window?.let { win ->
            WindowCompat.setDecorFitsSystemWindows(win, false)
            WindowInsetsControllerCompat(win, win.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        onDispose {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                WindowCompat.setDecorFitsSystemWindows(win, true)
                WindowInsetsControllerCompat(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    var sourceIndex by remember { mutableIntStateOf(initialIndex.coerceIn(sources.indices)) }
    val activeSource = sources.getOrNull(sourceIndex)

    var isPlaying by remember { mutableStateOf(true) }
    var currentPosition by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var isSeeking by remember { mutableStateOf(false) }
    var wasPlayingBeforeSeek by remember { mutableStateOf(true) }
    var showRewindIndicator by remember { mutableStateOf(false) }
    var showForwardIndicator by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableStateOf(1f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var errorTick by remember { mutableStateOf(0) }

    val trackSelector = remember { DefaultTrackSelector(context) }
    val exoPlayer = remember { ExoPlayer.Builder(context).setTrackSelector(trackSelector).build() }

    // (Re)loads the media whenever the chosen quality changes, resuming from the current position.
    LaunchedEffect(sourceIndex) {
        val source = sources.getOrNull(sourceIndex) ?: return@LaunchedEffect
        val resumeFrom = currentPosition
        exoPlayer.setMediaItem(MediaItem.fromUri(source.url))
        exoPlayer.prepare()
        if (resumeFrom > 0) exoPlayer.seekTo(resumeFrom)
        exoPlayer.playWhenReady = isPlaying
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) { currentTracks = tracks }
            override fun onIsPlayingChanged(playing: Boolean) { if (!isSeeking) isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                when (state) {
                    Player.STATE_READY -> {
                        duration = exoPlayer.duration.coerceAtLeast(0L)
                        errorMessage = null
                    }
                    Player.STATE_ENDED -> isPlaying = false
                    else -> {}
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = error.message ?: "Playback error"
                errorTick++
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Smooth progress ticker.
    LaunchedEffect(exoPlayer) {
        while (true) {
            delay(250)
            if (!isSeeking) {
                currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (exoPlayer.duration > 0) duration = exoPlayer.duration
            }
        }
    }

    LaunchedEffect(playbackSpeed) { exoPlayer.setPlaybackSpeed(playbackSpeed) }

    LaunchedEffect(showControls, isPlaying) {
        if (showControls && isPlaying) {
            delay(3500)
            showControls = false
        }
    }
    LaunchedEffect(showRewindIndicator) { if (showRewindIndicator) { delay(500); showRewindIndicator = false } }
    LaunchedEffect(showForwardIndicator) { if (showForwardIndicator) { delay(500); showForwardIndicator = false } }

    // Transient network/server hiccups: retry once from the same position, like CCloud does.
    LaunchedEffect(errorTick) {
        if (errorTick == 0) return@LaunchedEffect
        val resumeFrom = currentPosition
        val wasPlaying = isPlaying
        delay(3000)
        val url = activeSource?.url ?: return@LaunchedEffect
        runCatching {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.seekTo(resumeFrom)
            exoPlayer.playWhenReady = wasPlaying
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { offset ->
                        wasPlayingBeforeSeek = isPlaying
                        isSeeking = true
                        val forward = offset.x > size.width / 2f
                        val target = if (forward) {
                            showForwardIndicator = true
                            (exoPlayer.currentPosition + SEEK_STEP_MS).coerceAtMost(exoPlayer.duration.coerceAtLeast(0L))
                        } else {
                            showRewindIndicator = true
                            (exoPlayer.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L)
                        }
                        exoPlayer.seekTo(target)
                        currentPosition = target
                        isSeeking = false
                        exoPlayer.playWhenReady = wasPlayingBeforeSeek
                    },
                    onTap = { showControls = !showControls }
                )
            }
    ) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = CinematicRed)
        }

        if (showRewindIndicator) {
            Box(modifier = Modifier.align(Alignment.CenterStart).padding(36.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Replay10, contentDescription = null, tint = Color.White, modifier = Modifier.size(52.dp))
            }
        }
        if (showForwardIndicator) {
            Box(modifier = Modifier.align(Alignment.CenterEnd).padding(36.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Forward10, contentDescription = null, tint = Color.White, modifier = Modifier.size(52.dp))
            }
        }

        if (showControls) {
            Column(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back"), tint = Color.White)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    RoundIconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = tr("Settings"), tint = Color.White)
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RoundIconButton(onClick = { isPlaying = !isPlaying }, size = 64.dp) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.65f)).padding(16.dp)) {
                    Slider(
                        value = if (duration > 0) (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f,
                        onValueChange = { fraction ->
                            if (!isSeeking) wasPlayingBeforeSeek = isPlaying
                            isSeeking = true
                            val target = (fraction * duration).toLong()
                            exoPlayer.seekTo(target)
                            currentPosition = target
                        },
                        onValueChangeFinished = {
                            isSeeking = false
                            exoPlayer.playWhenReady = wasPlayingBeforeSeek
                            isPlaying = wasPlayingBeforeSeek
                        },
                        colors = SliderDefaults.colors(thumbColor = CinematicRed, activeTrackColor = CinematicRed),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPlayerTime(currentPosition), color = Color.White, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.15f))
                                .clickable { showSpeedMenu = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(Icons.Filled.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("%.2fx".format(playbackSpeed), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        if (showSpeedMenu) {
                            InternalOptionPickerDialog(
                                title = tr("Playback speed"),
                                options = SPEED_OPTIONS.map { "%.2fx".format(it) to (it == playbackSpeed) },
                                onSelect = { index -> playbackSpeed = SPEED_OPTIONS[index]; showSpeedMenu = false },
                                onDismiss = { showSpeedMenu = false }
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(formatPlayerTime(duration), color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }

        if (errorMessage != null) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = CinematicRed, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(tr("Reconnecting…"), color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }

    if (showSettingsDialog) {
        InternalPlayerSettingsDialog(
            tracks = currentTracks,
            trackSelector = trackSelector,
            sources = sources,
            currentSourceIndex = sourceIndex,
            onSelectSource = { index ->
                if (index != sourceIndex) sourceIndex = index
                showSettingsDialog = false
            },
            onDismiss = { showSettingsDialog = false }
        )
    }
}

@Composable
private fun RoundIconButton(onClick: () -> Unit, size: Dp = 42.dp, content: @Composable () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(size).background(Color.Black.copy(alpha = 0.55f), CircleShape)) { content() }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Quality (Source) switch + embedded audio/subtitle track picker — same idea as CCloud's TrackSelectionDialog. */
@Composable
private fun InternalPlayerSettingsDialog(
    tracks: Tracks,
    trackSelector: DefaultTrackSelector,
    sources: List<InternalSource>,
    currentSourceIndex: Int,
    onSelectSource: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val audioGroups = remember(tracks) { tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO } }
    val textGroups = remember(tracks) { tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT } }
    val subtitlesOff = textGroups.none { it.isSelected }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Playback settings")) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (sources.size > 1) {
                    Text(tr("Quality"), fontWeight = FontWeight.Bold, color = CinematicRed, modifier = Modifier.padding(bottom = 6.dp))
                    sources.forEachIndexed { index, source ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onSelectSource(index) }.padding(vertical = 6.dp)
                        ) {
                            RadioButton(selected = index == currentSourceIndex, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = CinematicRed))
                            Spacer(Modifier.width(6.dp))
                            Text(listOf(source.quality, source.type).filter { it.isNotBlank() }.joinToString(" · "))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (audioGroups.isNotEmpty()) {
                    Text(tr("Audio"), fontWeight = FontWeight.Bold, color = CinematicRed, modifier = Modifier.padding(bottom = 6.dp))
                    audioGroups.forEachIndexed { groupIndex, group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val label = format.language?.takeIf { it.isNotBlank() } ?: format.label ?: "Track ${groupIndex + 1}.${i + 1}"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    trackSelector.setParameters(
                                        trackSelector.buildUponParameters()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                    )
                                }.padding(vertical = 6.dp)
                            ) {
                                RadioButton(selected = group.isTrackSelected(i), onClick = null, colors = RadioButtonDefaults.colors(selectedColor = CinematicRed))
                                Spacer(Modifier.width(6.dp))
                                Text(label)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (textGroups.isNotEmpty()) {
                    Text(tr("Subtitles"), fontWeight = FontWeight.Bold, color = CinematicRed, modifier = Modifier.padding(bottom = 6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            trackSelector.setParameters(trackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true))
                        }.padding(vertical = 6.dp)
                    ) {
                        RadioButton(selected = subtitlesOff, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = CinematicRed))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Off"))
                    }
                    textGroups.forEachIndexed { groupIndex, group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val label = format.language?.takeIf { it.isNotBlank() } ?: format.label ?: "Subtitle ${groupIndex + 1}.${i + 1}"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    trackSelector.setParameters(
                                        trackSelector.buildUponParameters()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                    )
                                }.padding(vertical = 6.dp)
                            ) {
                                RadioButton(selected = group.isTrackSelected(i), onClick = null, colors = RadioButtonDefaults.colors(selectedColor = CinematicRed))
                                Spacer(Modifier.width(6.dp))
                                Text(label)
                            }
                        }
                    }
                } else {
                    Text(tr("No subtitles available"), color = Color.Gray)
                }

                if (sources.size <= 1 && audioGroups.isEmpty() && textGroups.isEmpty()) {
                    Text(tr("Nothing to configure for this stream."), color = Color.Gray)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close"), color = CinematicRed) } },
        containerColor = ObsidianDark,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        shape = RoundedCornerShape(20.dp)
    )
}
