package com.example.ui.screens
import com.example.util.tr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.internal.InternalSource
import com.example.ui.theme.CinematicRed
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianDark
import com.example.ui.theme.TextPrimary

/**
 * External "open/download with" helpers for Catalog 4 — ported as-is from CCloud's DownloadUtils
 * (same target packages for ADM / VLC / MX Player / KM Player), since this app doesn't manage
 * downloads itself. Unlike CCloud, when a target app is missing this also offers its Play Store
 * listing instead of just a "not installed" toast.
 */
object InternalDownloadUtils {
    fun openUrl(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to open URL: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun copyToClipboard(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Video URL", text))
        Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    fun openWithADM(context: Context, url: String) {
        val packages = arrayOf("com.dv.adm", "com.dv.adm.pay", "com.dv.get", "com.dv.adm.old")
        var success = false
        for (pkg in packages) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { `package` = pkg }
                context.startActivity(intent)
                success = true
                break
            } catch (e: Exception) { /* try next package */ }
        }
        if (!success) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("adm://$url")))
                success = true
            } catch (e: Exception) { /* fall through */ }
        }
        if (!success) offerInstall(context, "com.dv.adm", "ADM")
    }

    fun openWithVLC(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), "video/*")
                setPackage("org.videolan.vlc")
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            offerInstall(context, "org.videolan.vlc", "VLC Player")
        }
    }

    fun openWithMXPlayer(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), "video/*")
                setPackage("com.mxtech.videoplayer.ad")
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), "video/*")
                    setPackage("com.mxtech.videoplayer.pro")
                }
                context.startActivity(intent)
            } catch (e2: Exception) {
                offerInstall(context, "com.mxtech.videoplayer.ad", "MX Player")
            }
        }
    }

    fun openWithKMPlayer(context: Context, url: String) {
        val packages = arrayOf("com.kmplayer", "com.kmplayerpro", "com.kmplayer.google", "com.kmplayer.d")
        var success = false
        for (pkg in packages) {
            try {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), "video/*")
                    setPackage(pkg)
                }
                context.startActivity(intent)
                success = true
                break
            } catch (e: Exception) { /* try next package */ }
        }
        if (!success) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse(url), "video/*") })
            } catch (e: Exception) {
                offerInstall(context, "com.kmplayer", "KM Player")
            }
        }
    }

    /** App isn't installed: toast once, then send the person straight to its Play Store listing. */
    private fun offerInstall(context: Context, packageId: String, friendlyName: String) {
        Toast.makeText(context, "$friendlyName not installed — opening Play Store", Toast.LENGTH_LONG).show()
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageId"))
                    .apply { setPackage("com.android.vending") }
            )
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageId")))
            } catch (e2: Exception) {
                Toast.makeText(context, "Couldn't open Play Store", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** First tap on a source row: choose to play it in Catalog 4's own player, or open the download/open-with sheet. */
@Composable
fun InternalSourceActionDialog(
    source: InternalSource,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onDownloadOptions: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(listOf(source.quality, source.type).filter { it.isNotBlank() }.joinToString(" · "), color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(tr("Choose how to handle this video"), color = TextPrimary) },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onPlay(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CinematicRed, contentColor = TextPrimary)
                ) { Text(tr("Play")) }
                Button(
                    onClick = { onDownloadOptions(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Download & Play Options")) }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel"), color = TextPrimary) }
            }
        },
        containerColor = ObsidianDark,
        shape = RoundedCornerShape(20.dp)
    )
}

/** The actual "Download Options" sheet — ported from CCloud's DownloadOptionsDialog, same actions. */
@Composable
fun InternalDownloadOptionsDialog(
    onDismiss: () -> Unit,
    onCopyLink: () -> Unit,
    onDownloadWithBrowser: () -> Unit,
    onDownloadWithADM: () -> Unit,
    onOpenInVLC: () -> Unit,
    onOpenInMXPlayer: () -> Unit,
    onOpenInKMPlayer: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Download & Play Options"), fontWeight = FontWeight.Bold, color = TextPrimary) },
        text = { Text(tr("Choose how to handle this video"), color = TextPrimary) },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Download Options"), color = CinematicRed, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = { onCopyLink(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Copy Link")) }
                Button(
                    onClick = { onDownloadWithBrowser(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Download with Browser")) }
                Button(
                    onClick = { onDownloadWithADM(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Download with ADM")) }

                Text(tr("Play Options"), color = CinematicRed, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = { onOpenInVLC(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Open in VLC Player")) }
                Button(
                    onClick = { onOpenInMXPlayer(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Open in MX Player")) }
                Button(
                    onClick = { onOpenInKMPlayer(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianCard, contentColor = TextPrimary)
                ) { Text(tr("Open in KM Player")) }

                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel"), color = TextPrimary) }
            }
        },
        containerColor = ObsidianDark,
        shape = RoundedCornerShape(20.dp)
    )
}
