package com.avp.tv.player

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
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
    state: PlayerUiState, settings: AppSettings, deadline: Long, subtitleDelay: Long,
    onTimer: (Int) -> Unit, onDelay: (Long) -> Unit, onDismiss: () -> Unit
) {
    var timer by remember { mutableStateOf(false) }
    var remaining by remember(deadline) { mutableStateOf(0L) }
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
