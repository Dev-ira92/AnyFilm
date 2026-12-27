package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.euthopiar.ui.player.PipController
import com.example.data.network.LocalMovieBoxServer
import com.example.data.network.MovieBoxLocalRouter
import com.example.ui.screens.MovieBoxApp
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MovieViewModel
import com.example.util.AppNotificationHelper

class MainActivity : AppCompatActivity() {
    companion object {
        // PiP remote-action broadcast actions used by the Film-Hub Catalog 5 player's PIP controls.
        const val ACTION_PIP_PLAY_PAUSE = "com.example.PIP_PLAY_PAUSE"
        const val ACTION_PIP_REWIND = "com.example.PIP_REWIND"
        const val ACTION_PIP_FAST_FORWARD = "com.example.PIP_FAST_FORWARD"
    }

    private val viewModel: MovieViewModel by viewModels()
    private var localServer: LocalMovieBoxServer? = null

    private val pipReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PLAY_PAUSE -> {
                    PipController.onTogglePlayPause?.invoke()
                    updatePipActions(PipController.isPlaying())
                }
                ACTION_PIP_REWIND -> {
                    PipController.onSeekRelative?.invoke(-PipController.seekIntervalMs)
                }
                ACTION_PIP_FAST_FORWARD -> {
                    PipController.onSeekRelative?.invoke(PipController.seekIntervalMs)
                }
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val prefs = com.example.data.preferences.PreferencesManager(this)
            if (!prefs.welcomeNotificationSent) {
                AppNotificationHelper.showWelcomeNotification(this)
                prefs.welcomeNotificationSent = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The app is English-only: clear any language chosen earlier (e.g. Persian).
        if (androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags() != "en") {
            androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                androidx.core.os.LocaleListCompat.forLanguageTags("en")
            )
        }

        // Anti-tamper & Anti-Frida environment check
        if (com.example.util.SecurityGuard.isFridaOrHookDetected()) {
            finishAffinity()
            return
        }

        AppNotificationHelper.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !AppNotificationHelper.hasNotificationPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val prefs = com.example.data.preferences.PreferencesManager(this)
            if (!prefs.welcomeNotificationSent) {
                AppNotificationHelper.showWelcomeNotification(this)
                prefs.welcomeNotificationSent = true
            }
        }
        
        try {
            com.google.android.gms.cast.framework.CastContext.getSharedInstance(this)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        
        // Initialize DNS-over-HTTPS before network/image clients
        com.example.data.network.AppDohDns.init(applicationContext)
        com.example.data.network.PikaShowNetworkClient.init(applicationContext)

        // Pre-warm in-process MovieBox token router without opening any local proxy socket
        MovieBoxLocalRouter.getInstance(applicationContext)

        val imageDispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 128
            maxRequestsPerHost = 48
        }

        // Dedicated high-speed OkHttpClient for image/poster loading with parallel connection pool
        val imageOkHttpClient = okhttp3.OkHttpClient.Builder()
            .dns(com.example.data.network.AppDohDns)
            .dispatcher(imageDispatcher)
            .connectionPool(com.example.data.network.AppDohDns.registerConnectionPool(okhttp3.ConnectionPool(64, 15, java.util.concurrent.TimeUnit.MINUTES)))
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        // Configure high-performance Coil ImageLoader with instant Memory & Disk cache and SVG support
        val imageLoader = coil.ImageLoader.Builder(applicationContext)
            .components {
                add(coil.decode.SvgDecoder.Factory())
            }
            .okHttpClient(imageOkHttpClient)
            .memoryCache {
                coil.memory.MemoryCache.Builder(applicationContext)
                    .maxSizePercent(0.35) // 35% app memory dedicated to instant poster display
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(applicationContext.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(250L * 1024 * 1024) // 250MB persistent fast disk cache
                    .build()
            }
            .respectCacheHeaders(false) // Cache posters aggressively regardless of remote headers
            .crossfade(false) // Instant 0ms transition for zero display lag
            .allowHardware(true) // Direct GPU rendering for fastest draw speed
            .allowRgb565(true) // Reduce memory footprint by 50% for 2x faster bitmap decode
            .build()
        coil.Coil.setImageLoader(imageLoader)

        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.parseColor("#0D0D11"))
        )
        setContent {
            MyApplicationTheme {
                MovieBoxApp(viewModel = viewModel)
            }
        }
        viewModel.handleNotificationIntent(intent)

        // Film-Hub Catalog 5 player PiP wiring
        PipController.setPipSupported(packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE))
        PipController.onRequestPip = { enterPipMode() }
        val pipFilter = android.content.IntentFilter().apply {
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_REWIND)
            addAction(ACTION_PIP_FAST_FORWARD)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.registerReceiver(this, pipReceiver, pipFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(pipReceiver, pipFilter)
        }
    }

    fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            try {
                enterPictureInPictureMode(buildPipParams(PipController.isPlaying()))
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Failed to enter PiP: ${e.message}", e)
            }
        }
    }

    fun updatePipActions(isPlaying: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            try {
                setPictureInPictureParams(buildPipParams(isPlaying))
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Failed to update PiP params: ${e.message}", e)
            }
        }
    }

    fun disableAutoPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Api31PipHelper.disableAutoPip(this)
        }
    }

    private fun buildPipParams(isPlaying: Boolean): android.app.PictureInPictureParams {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            throw UnsupportedOperationException("PiP requires Android 8.0+")
        }
        val actions = mutableListOf<android.app.RemoteAction>()
        val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE

        actions.add(
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_rew),
                "Rewind", "Rewind 10 seconds",
                android.app.PendingIntent.getBroadcast(this, 1, Intent(ACTION_PIP_REWIND).setPackage(packageName), flags)
            )
        )
        val playPauseIcon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseTitle = if (isPlaying) "Pause" else "Play"
        actions.add(
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, playPauseIcon),
                playPauseTitle, playPauseTitle,
                android.app.PendingIntent.getBroadcast(this, 2, Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName), flags)
            )
        )
        actions.add(
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_ff),
                "Fast Forward", "Forward 10 seconds",
                android.app.PendingIntent.getBroadcast(this, 3, Intent(ACTION_PIP_FAST_FORWARD).setPackage(packageName), flags)
            )
        )

        val builder = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 9))
            .setActions(actions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Api31PipHelper.configureAutoEnter(builder)
        }
        return builder.build()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipController.setInPipMode(isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            updatePipActions(PipController.isPlaying())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleNotificationIntent(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!com.example.cast.CastForegroundService.isCasting) {
            LocalMovieBoxServer.getInstance(applicationContext, 3000).stop()
        }
        try {
            unregisterReceiver(pipReceiver)
        } catch (_: Exception) {}
        PipController.onRequestPip = null
        PipController.clearCallbacks()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (PipController.isPlaying()) {
            enterPipMode()
        } else if (viewModel.playInfo != null) {
            val pipBuilder = android.app.PictureInPictureParams.Builder()
            val aspectRatio = android.util.Rational(16, 9)
            pipBuilder.setAspectRatio(aspectRatio)
            enterPictureInPictureMode(pipBuilder.build())
        }
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
private object Api31PipHelper {
    fun disableAutoPip(activity: android.app.Activity) {
        runCatching {
            activity.setPictureInPictureParams(
                android.app.PictureInPictureParams.Builder()
                    .setAutoEnterEnabled(false)
                    .build()
            )
        }
    }

    fun configureAutoEnter(builder: android.app.PictureInPictureParams.Builder) {
        builder.setAutoEnterEnabled(true)
        builder.setSeamlessResizeEnabled(true)
    }
}
