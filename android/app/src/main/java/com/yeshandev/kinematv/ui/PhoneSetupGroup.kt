package com.yeshandev.kinematv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.data.DebridService
import com.yeshandev.kinematv.data.PhoneSetupServer
import com.yeshandev.kinematv.data.Secret
import java.text.DateFormat
import java.util.Date

/**
 * Settings › From your phone: a QR code for a page on this TV where a phone
 * pastes the API keys. The page exists only while this view is open.
 */
@Composable
fun PhoneSetupGroup(app: KinemaApp) {
    var url by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val server = PhoneSetupServer(
            isSet = { app.secrets.has(it) },
            onSave = { keys ->
                keys.forEach { (secret, value) -> app.secrets.set(secret, value) }
                // A single debrid key also picks that service.
                val rd = Secret.RealDebrid in keys
                val ad = Secret.AllDebrid in keys
                if (rd != ad) app.settings.update { it.copy(debrid = if (rd) DebridService.RealDebrid else DebridService.AllDebrid) }
                if (rd || ad) app.playback.onCredentialChanged()
                if (Secret.OpenSubtitlesKey in keys || Secret.OpenSubtitlesUser in keys || Secret.OpenSubtitlesPassword in keys) app.openSubtitles.reset()
                val n = keys.size
                status = "Saved $n ${if (n == 1) "key" else "keys"} from your phone at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())}."
            },
        )
        try {
            server.start()
            url = server.url()
            failed = url == null
        } catch (e: Exception) {
            failed = true
        }
        onDispose { server.stop() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Set up from your phone", style = MaterialTheme.typography.headlineSmall, color = Palette.text)
            Text(
                "Scan the code with your phone's camera, then paste your keys on the page that opens. Easier than typing them with the remote.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.muted,
            )
        }
        val link = url
        when {
            failed -> Text(
                "This TV isn't on a network right now. Connect it to Wi-Fi or Ethernet, then open this page again.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.error,
            )
            link == null -> Text("Starting…", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            else -> Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                val qr = remember(link) { qrBitmap(link) }
                Box(Modifier.background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(12.dp)).padding(12.dp)) {
                    Image(qr, contentDescription = "QR code for $link", filterQuality = FilterQuality.None, modifier = Modifier.size(200.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    Text("Or open this address on a phone or computer on the same network:", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                    Text(link, style = MaterialTheme.typography.titleMedium, color = Palette.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(if (status != null) Palette.ok else Palette.accent, CircleShape))
                        Text(status ?: "Waiting for your phone…", style = MaterialTheme.typography.titleSmall, color = Palette.text)
                    }
                    Text(
                        "The page works only while this screen is open, and its address changes each time. Use it on your home network.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.muted,
                    )
                }
            }
        }
    }
}

/** A QR code as a bitmap with one pixel per module; drawn scaled up without smoothing. */
private fun qrBitmap(text: String): androidx.compose.ui.graphics.ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
        bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    return bitmap.asImageBitmap()
}
