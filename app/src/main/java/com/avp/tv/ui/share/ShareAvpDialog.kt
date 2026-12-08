package com.avp.tv.ui.share

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.data.share.AdbTarget
import com.avp.tv.data.share.ApkShareServer
import com.avp.tv.data.share.ShareSupport
import com.avp.tv.data.share.TvPusher
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface PushState {
    data object Connecting : PushState
    data class Installing(val model: String, val percent: Int) : PushState
    data class Done(val model: String) : PushState
    data class Failed(val message: String) : PushState
}

/**
 * Share AVP (phones and tablets only): serves this device's APK over Wi-Fi for another phone to
 * download via QR code (or a TV via the Downloader app), and pushes it straight onto Android TVs
 * that have network ADB debugging enabled.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ShareAvpDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apk = remember { ShareSupport.installedApk(context) }
    val localIp = remember { ShareSupport.localIpv4(context)?.first }
    val pusher = remember { TvPusher(context) }
    val server = remember(apk) { apk?.let { ApkShareServer(it) } }

    var port by remember { mutableStateOf<Int?>(null) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var lastDownloadFrom by remember { mutableStateOf<String?>(null) }

    var isScanning by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var targets by remember { mutableStateOf<List<AdbTarget>>(emptyList()) }
    val pushStates = remember { mutableStateMapOf<String, PushState>() }
    var activePush by remember { mutableStateOf<String?>(null) }

    // Run the download server only while this dialog is open
    LaunchedEffect(server, localIp) {
        if (server == null || localIp == null) return@LaunchedEffect
        server.onDownloadStarted = { client -> lastDownloadFrom = client }
        runCatching { withContext(Dispatchers.IO) { server.start(localIp) } }
            .onSuccess { port = it }
            .onFailure { serverError = it.message ?: "Could not start sharing" }
    }
    DisposableEffect(server) {
        onDispose { server?.shutdown() }
    }
    // Keep the screen on while sharing: if it turns off mid-push (especially with Battery Saver on)
    // Android cuts the app's network and the TV install fails with "broken pipe".
    val hostView = LocalView.current
    DisposableEffect(hostView) {
        val previous = hostView.keepScreenOn
        hostView.keepScreenOn = true
        onDispose { hostView.keepScreenOn = previous }
    }

    val address = if (localIp != null && port != null) "${localIp.hostAddress}:$port" else null
    val downloadUrl = address?.let { "http://$it/AVP.apk" }
    val qr = remember(downloadUrl) { downloadUrl?.let { qrBitmap(it) } }

    fun startScan() {
        if (isScanning) return
        isScanning = true
        scanError = null
        scope.launch {
            try {
                targets = pusher.scan()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                scanError = e.message ?: "Scan failed"
            } finally {
                isScanning = false
                scanned = true
            }
        }
    }

    fun pushTo(target: AdbTarget) {
        val file = apk ?: return
        if (activePush != null) return
        activePush = target.host
        pushStates[target.host] = PushState.Connecting
        scope.launch {
            try {
                val model = pusher.install(target, file) { stage ->
                    pushStates[target.host] = when (stage) {
                        TvPusher.Stage.Connecting -> PushState.Connecting
                        is TvPusher.Stage.Installing -> PushState.Installing(
                            stage.model,
                            if (stage.totalBytes > 0) ((stage.sentBytes * 100) / stage.totalBytes).toInt() else 0
                        )
                    }
                }
                pushStates[target.host] = PushState.Done(model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val wasConnecting = pushStates[target.host] is PushState.Connecting
                pushStates[target.host] = PushState.Failed(
                    if (wasConnecting) {
                        "Couldn't connect. Check ADB debugging is on and press Allow on the TV, then try again."
                    } else {
                        e.message ?: "Install failed"
                    }
                )
            } finally {
                activePush = null
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 760.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Share AVP", style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)

            when {
                apk == null -> ErrorText("This copy of AVP was installed in a way that can't be shared.")
                localIp == null -> ErrorText("Connect this device to your home Wi-Fi to share AVP.")
                serverError != null -> ErrorText("Couldn't start sharing: $serverError")
            }

            if (apk != null && localIp != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    // --- Phones / tablets: scan the QR code ---
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionTitle("PHONE OR TABLET")
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (qr != null) {
                                Image(
                                    bitmap = qr,
                                    contentDescription = "QR code for $downloadUrl",
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier.size(174.dp)
                                )
                            } else if (serverError == null) {
                                CircularProgressIndicator(color = AvpColors.Primary)
                            }
                        }
                        BodyText("Scan with the other device's camera, open the link, then tap the downloaded file to install.")
                        if (address != null) {
                            BodyText("Or open this address in its browser:")
                            Text(address, style = MaterialTheme.typography.titleLarge, color = AvpColors.Secondary)
                        }
                        lastDownloadFrom?.let {
                            Text("Sent AVP to $it", style = MaterialTheme.typography.bodyMedium, color = AvpColors.Secondary)
                        }
                        val sizeMb = apk.length() / (1024 * 1024)
                        Text("Size: $sizeMb MB · works on 32-bit and 64-bit devices", style = MaterialTheme.typography.bodySmall, color = AvpColors.TextMuted)
                    }

                    // --- TVs: push over ADB, Downloader as fallback ---
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionTitle("ANDROID TV OR FIRE TV")
                        BodyText("Install straight onto a TV. The TV needs Developer options → ADB debugging turned on. The first time, press Allow on the TV (tick \"Always allow\").")

                        ActionButton(
                            label = when {
                                isScanning -> "Searching…"
                                scanned -> "Search again"
                                else -> "Find TVs"
                            },
                            enabled = !isScanning && activePush == null,
                            onClick = { startScan() }
                        )

                        if (isScanning) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(color = AvpColors.Primary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                BodyText("Looking for TVs on your Wi-Fi…")
                            }
                        }
                        scanError?.let { ErrorText(it) }
                        if (scanned && !isScanning && targets.isEmpty() && scanError == null) {
                            BodyText("No TVs with ADB debugging found. Make sure the TV is on and ADB debugging is enabled.")
                        }

                        targets.forEach { target ->
                            TvRow(
                                target = target,
                                state = pushStates[target.host],
                                enabled = activePush == null,
                                onClick = { pushTo(target) }
                            )
                        }

                        if (address != null) {
                            Spacer(Modifier.height(4.dp))
                            BodyText("No ADB debugging? On the TV, open the Downloader app and type:")
                            Text(address, style = MaterialTheme.typography.titleMedium, color = AvpColors.Secondary)
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ActionButton(label = "Close", enabled = true, primary = false, onClick = onDismiss)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvRow(target: AdbTarget, state: PushState?, enabled: Boolean, onClick: () -> Unit) {
    val (statusText, statusColor) = when (state) {
        null -> "Tap to install" to AvpColors.TextSecondary
        PushState.Connecting -> "Connecting… press Allow on the TV if asked" to AvpColors.FavoriteGold
        is PushState.Installing ->
            (if (state.percent < 100) "Sending to ${state.model}… ${state.percent}%" else "Installing on ${state.model}…") to AvpColors.Primary
        is PushState.Done -> "Installed on ${state.model}" to AvpColors.Secondary
        is PushState.Failed -> state.message to AvpColors.Danger
    }
    val busy = state is PushState.Connecting || state is PushState.Installing
    Surface(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface,
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                val title = when (state) {
                    is PushState.Installing -> state.model
                    is PushState.Done -> state.model
                    else -> "TV at ${target.host}"
                }
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(statusText, style = MaterialTheme.typography.bodySmall, color = statusColor)
            }
            if (busy) {
                CircularProgressIndicator(color = AvpColors.Primary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ActionButton(label: String, enabled: Boolean, primary: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else AvpColors.Surface,
            focusedContainerColor = AvpColors.PrimaryGlow,
            contentColor = if (primary) Color(0xFF061124) else AvpColors.TextPrimary,
            focusedContentColor = Color.White,
            disabledContainerColor = AvpColors.Surface,
            disabledContentColor = AvpColors.TextMuted
        )
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = AvpColors.TextMuted)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BodyText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ErrorText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = AvpColors.Danger)
}

private fun qrBitmap(content: String, size: Int = 512): ImageBitmap {
    val matrix = QRCodeWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(EncodeHintType.MARGIN to 1)
    )
    val pixels = IntArray(size * size) { i ->
        if (matrix.get(i % size, i / size)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
