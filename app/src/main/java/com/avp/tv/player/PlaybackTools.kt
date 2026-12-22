package com.avp.tv.player

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackTools(
    controller: VlcPlayerController, state: PlayerUiState, settings: AppSettings, deadline: Long, subtitleDelay: Long,
    intro: IntroPlayback?, onTimer: (Int) -> Unit, onDelay: (Long) -> Unit, onDismiss: () -> Unit
) {
    var metrics by remember(state.activeMediaUri) { mutableStateOf(PlaybackMetrics()) }
    LaunchedEffect(controller, state.activeMediaUri) {
        while (true) {
            controller.samplePlayback { metrics = it }
            delay(1500)
        }
    }
    var timer by remember { mutableStateOf(false) }
    var remaining by remember(deadline) { mutableLongStateOf(0L) }
    LaunchedEffect(deadline) {
        while (deadline > 0L) {
            remaining = (deadline - SystemClock.elapsedRealtime() + 59999) / 60000
            delay(1000)
        }
    }
    key(timer) {
        AvpContextDialog(str(if (timer) R.string.sleep_timer else R.string.playback_info),
            onDismiss = { if (timer) timer = false else onDismiss() }) { focus ->
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (timer) {
                    listOf(0, 15, 30, 45, 60, 90, 120).forEach { minutes ->
                        AvpDialogActionRow(Icons.Rounded.Timer,
                            if (minutes == 0) str(R.string.value_off) else "$minutes min",
                            modifier = if (minutes == 0) Modifier.focusRequester(focus) else Modifier) { onTimer(minutes) }
                    }
                } else {
                    Text(listOfNotNull(Build.MODEL, state.resolution.takeIf { it.isNotEmpty() },
                        state.videoFps.takeIf { it > 0 }?.let { "%.3f fps".format(it) },
                        settings.hwDecodingMode.label).joinToString(" / "), color = AvpColors.TextPrimary)
                    Text(str(R.string.audio) + "  " +
                        state.audioTracks.find { it.id == state.selectedAudioTrackId }?.name.orEmpty() +
                        "  " + state.audioDelayMs + " ms", color = AvpColors.TextSecondary)
                    AvpDialogActionRow(Icons.Rounded.Timer, str(R.string.sleep_timer) +
                        if (deadline > 0) "  $remaining min" else "", modifier = Modifier.focusRequester(focus)) { timer = true }
                    Text("%.2f Mbps   •   %d displayed   •   %d dropped".format(
                        metrics.bitrateMbps, metrics.displayed, metrics.dropped), color = AvpColors.TextSecondary)
                    if (!controller.currentIsIptv && state.durationMs > 0L) {
                        if (intro?.key != null) {
                            val start = intro.pending
                            if (start == null) {
                                AvpDialogActionRow(Icons.Rounded.Flag, str(R.string.intro_start)) {
                                    intro.pending = controller.currentPositionMs()
                                    onDismiss()
                                }
                            } else {
                                val position by controller.positionMs.collectAsState()
                                if (position - start in 2000..240000) {
                                    AvpDialogActionRow(Icons.Rounded.Flag, str(R.string.intro_end)) {
                                        intro.markEnd(controller.currentPositionMs())
                                        onDismiss()
                                    }
                                }
                                AvpDialogActionRow(Icons.Rounded.Close, str(R.string.intro_cancel)) {
                                    intro.pending = null
                                }
                            }
                            if (intro.manual != null || intro.hasSong) {
                                AvpDialogActionRow(Icons.Rounded.Delete, str(R.string.intro_clear)) {
                                    intro.forget()
                                    onDismiss()
                                }
                            }
                        }
                        AvpDialogActionRow(Icons.Rounded.SkipNext, str(R.string.intro_jump)) {
                            controller.seekTo(introTarget(controller.currentPositionMs(), state.durationMs, metrics.chapters))
                            onDismiss()
                        }
                        metrics.chapters.forEachIndexed { i, (offset, title) ->
                            AvpDialogActionRow(Icons.Rounded.PlayArrow,
                                title.ifBlank { "Chapter " + (i + 1) } + "   %d:%02d".format(offset / 60000, offset / 1000 % 60)) {
                                controller.seekTo(offset)
                                onDismiss()
                            }
                        }
                    }
                    CaptionOptions()
                    if (state.subtitleTracks.isNotEmpty()) {
                        Text(str(R.string.subtitles) + "  $subtitleDelay ms", color = AvpColors.Secondary)
                        AvpDialogActionRow(Icons.Rounded.Remove, "-100 ms") { onDelay(subtitleDelay - 100) }
                        AvpDialogActionRow(Icons.Rounded.Add, "+100 ms") { onDelay(subtitleDelay + 100) }
                        AvpDialogActionRow(Icons.Rounded.RestartAlt, "0 ms") { onDelay(0) }
                    }
                    AvpDialogActionRow(Icons.Rounded.Close, str(R.string.action_cancel), onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun CaptionOptions() {
    val prefs = LocalContext.current.getSharedPreferences("captions", 0)
    Text("Text subtitles · applies next player session", color = AvpColors.Secondary)
    @Composable fun option(key: String, label: String, values: List<Pair<Int, String>>) {
        var current by remember { mutableIntStateOf(prefs.getInt(key, values.first().first)) }
        val index = values.indexOfFirst { it.first == current }.coerceAtLeast(0)
        AvpDialogActionRow(Icons.Rounded.Subtitles, label + "   " + values[index].second) {
            current = values[(index + 1) % values.size].first
            prefs.edit { putInt(key, current) }
        }
    }
    option("size", "Size", listOf(16 to "Normal", 13 to "Large", 10 to "Extra large", 20 to "Small"))
    option("color", "Color", listOf(16777215 to "White", 16776960 to "Yellow", 65535 to "Cyan"))
    option("background", "Background", listOf(0 to "Clear", 128 to "50%", 255 to "Black"))
}
