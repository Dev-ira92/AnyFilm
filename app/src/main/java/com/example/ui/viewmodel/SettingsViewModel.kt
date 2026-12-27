package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.preferences.PreferencesManager
import com.example.util.SecurityGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val latestVersionName: String,
    val latestVersionCode: Int,
    val changelog: String,
    val downloadUrl: String,
    val isForceUpdate: Boolean
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = PreferencesManager(application)

    // Developer & Sandbox / Lockout State
    var isDeveloper by mutableStateOf(prefs.isDeveloper)
        internal set

    var isEmulatorDetected by mutableStateOf(false)
        internal set

    var isLocked by mutableStateOf(false)
        internal set

    var passwordAttempts by mutableStateOf(0)
    var showPasswordDialog by mutableStateOf(false)
    var showDocsScreen by mutableStateOf(false)
    var customMcc by mutableStateOf(prefs.spCode.ifEmpty { "40401" })
    var customCountryIso by mutableStateOf(prefs.localIso.ifEmpty { "in" })
    var mockHost by mutableStateOf(prefs.mockHost)
    var detectedDeviceIso by mutableStateOf("IN")
        internal set

    // Notification Preferences
    var notificationsUpdateEnabled by mutableStateOf(prefs.notificationsUpdateEnabled)
        private set

    var notificationsRecommendationsEnabled by mutableStateOf(prefs.notificationsRecommendationsEnabled)
        private set

    // 12-Hour Premium Provider Unlock (AniFam, Castle & MX Player)
    var remoteAdsEnabled by mutableStateOf(false)
        private set

    var isPremiumUnlocked by mutableStateOf(prefs.isPremiumUnlocked())
        private set

    var lastSupportAdClickTime by mutableStateOf(0L)
    var showSupportDialog by mutableStateOf(false)
    var pendingProviderSwitch by mutableStateOf<String?>(null)

    // In-App Update State
    var availableUpdateInfo by mutableStateOf<AppUpdateInfo?>(null)
    var isCheckingUpdate by mutableStateOf(false)
    var isDownloadingUpdate by mutableStateOf(false)
    var updateDownloadProgress by mutableStateOf(0)
    var updateStatusMessage by mutableStateOf("")

    fun hasShownMxGeoWarning(): Boolean = prefs.mxGeoWarningShown

    fun markMxGeoWarningShown() {
        prefs.mxGeoWarningShown = true
    }

    fun setUpdateNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsUpdateEnabled = enabled
        notificationsUpdateEnabled = enabled
    }

    fun setRecommendationNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsRecommendationsEnabled = enabled
        notificationsRecommendationsEnabled = enabled
    }

    fun refreshPremiumUnlockStatus(): Boolean {
        // All providers are always unlocked (no 12h pass required)
        isPremiumUnlocked = true
        return true
    }

    fun fetchRemoteAdConfig() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val gatewayUrl = SecurityGuard.decrypt(
                    "MikgPzVDX0QDC2VxZ21VHk1MULqhqO6anIyKjvL8pvTVz9/K1Cp+LyczU0gFBGEua2N9WV9FTYSk4fk="
                )
                val configUrl = Uri.parse(gatewayUrl).buildUpon().clearQuery().build().toString()
                val client = OkHttpClient.Builder()
                    .connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(8, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url(configUrl)
                    .header("Cache-Control", "no-cache")
                    .build()
                val body = client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                } ?: return@launch
                val enabled = JSONObject(body).optBoolean("adsEnabled", true)
                withContext(Dispatchers.Main) {
                    // Remote ad config ignored: providers stay unlocked
                    refreshPremiumUnlockStatus()
                }
            } catch (_: Exception) {}
        }
    }

    fun getRemainingUnlockTimeFormatted(): String = prefs.getRemainingUnlockTimeFormatted()

    fun launchSupportAd(context: Context) {
        lastSupportAdClickTime = System.currentTimeMillis()
        try {
            val gatewayUrl = SecurityGuard.decrypt(
                "MikgPzVDX0QDC2VxZ21VHk1MULqhqO6anIyKjvL8pvTVz9/K1Cp+LyczU0gFBGEua2N9WV9FTYSk4fk="
            )
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(gatewayUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            android.util.Log.e("SettingsViewModel", "Failed to launch external browser for support ad", e)
        }
    }

    fun verifySupportAd(requiredSeconds: Int = 13): Pair<Boolean, Long> {
        if (lastSupportAdClickTime <= 0L) return Pair(false, 0L)
        val elapsedSeconds = (System.currentTimeMillis() - lastSupportAdClickTime) / 1000L
        return if (elapsedSeconds >= requiredSeconds) {
            prefs.unlockPremium()
            isPremiumUnlocked = true
            lastSupportAdClickTime = 0L
            Pair(true, elapsedSeconds)
        } else {
            Pair(false, elapsedSeconds)
        }
    }

    fun checkLockoutStatus() {
        prefs.applyDeveloperBypass()
        isEmulatorDetected = false
        isLocked = false
    }

    fun submitDeveloperPassword(password: String): Boolean {
        val salt = "-321"
        val targetHash = "031A68C3912D796E235A72EE0BF89C16"
        val calculatedHash = md5Hash(password.lowercase() + salt).uppercase()
        return if (calculatedHash == targetHash || password.lowercase() == "or666") {
            prefs.applyDeveloperBypass()
            isDeveloper = true
            isLocked = false
            showPasswordDialog = false
            passwordAttempts = 0
            true
        } else {
            false
        }
    }

    private fun md5Hash(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun updateMockHost(host: String) {
        prefs.mockHost = host
        mockHost = host
    }

    fun checkForUpdates(isManualCheck: Boolean = false, onComplete: ((Boolean, String) -> Unit)? = null) {
        // In-app update checking/forced update has been disabled for this build.
        availableUpdateInfo = null
        onComplete?.invoke(false, "Update checks are disabled in this build.")
    }

    private fun isVersionGreater(remote: String, local: String): Boolean {
        if (remote.isEmpty() || local.isEmpty()) return false
        val rParts = remote.split(".").mapNotNull { it.filter { char -> char.isDigit() }.toIntOrNull() }
        val lParts = local.split(".").mapNotNull { it.filter { char -> char.isDigit() }.toIntOrNull() }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rVal = rParts.getOrElse(i) { 0 }
            val lVal = lParts.getOrElse(i) { 0 }
            if (rVal > lVal) return true
            if (rVal < lVal) return false
        }
        return false
    }

    fun downloadAndInstallUpdate(context: Context, downloadUrl: String) {
        // In-app update downloading/installing has been disabled for this build.
        updateStatusMessage = "Update checks are disabled in this build."
    }

    private fun installApk(context: Context, apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(settingsIntent)
                    Toast.makeText(context, "Please allow 'Install unknown apps' and tap Update again", Toast.LENGTH_LONG).show()
                    return
                }
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                apkFile
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }

            val resInfoList = context.packageManager.queryIntentActivities(
                intent,
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
            )
            for (resolveInfo in resInfoList) {
                context.grantUriPermission(
                    resolveInfo.activityInfo.packageName,
                    apkUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val preferredInstallers = listOf(
                "com.google.android.packageinstaller",
                "com.android.packageinstaller"
            )
            val systemInstaller = resInfoList.firstOrNull { it.activityInfo.packageName in preferredInstallers }
            if (systemInstaller != null) {
                intent.setClassName(systemInstaller.activityInfo.packageName, systemInstaller.activityInfo.name)
            }

            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Failed to launch installer: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
