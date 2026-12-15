package com.avp.tv.player

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay

internal fun formatAudioDelayMs(ms: Long): String = if (ms > 0L) "+$ms ms" else "$ms ms"

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AudioSyncStepButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.Primary,
            contentColor = Color.White,
            focusedContentColor = Color.White
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LiveAudioSyncBar(
    audioDelayMs: Long,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    val barFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { barFocus.requestFocus() }
    }

    val subtitleText = when {
        audioDelayMs == 0L -> str(R.string.audio_synced_hint)
        audioDelayMs > 0L -> str(R.string.audio_delayed_hint)
        else -> str(R.string.audio_advanced_hint)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .width(620.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AvpColors.Background.copy(alpha = 0.86f))
            .border(1.5.dp, AvpColors.Primary.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
            .focusRequester(barFocus)
            .focusable()
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        Text(text = str(R.string.live_audio_sync), style = MaterialTheme.typography.titleMedium, color = AvpColors.TextSecondary)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            AudioSyncStepButton(onClick = onDecrease) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = str(R.string.cd_advance_audio), modifier = Modifier.size(26.dp))
                Text("− 50ms", style = MaterialTheme.typography.titleMedium)
            }

            Text(
                text = formatAudioDelayMs(audioDelayMs),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (audioDelayMs == 0L) AvpColors.Secondary else AvpColors.FavoriteGold
            )

            AudioSyncStepButton(onClick = onIncrease) {
                Text("+ 50ms", style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Rounded.ChevronRight, contentDescription = str(R.string.cd_delay_audio), modifier = Modifier.size(26.dp))
            }
        }

        Text(text = subtitleText, style = MaterialTheme.typography.labelMedium, color = AvpColors.TextSecondary)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TrackOptionList(
    tracks: List<TrackOption>,
    selectedId: Int,
    emptyText: String,
    onSelect: (Int) -> Unit
) {
    if (tracks.isEmpty()) {
        Text(emptyText, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(tracks, key = { it.id }) { track ->
                val isSelected = track.id == selectedId
                Surface(
                    onClick = { onSelect(track.id) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isSelected) AvpColors.Primary.copy(alpha = 0.25f) else AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(track.name, style = MaterialTheme.typography.titleMedium)
                        if (isSelected) {
                            Text(str(R.string.badge_active), style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AudioSettingsDialog(
    tracks: List<TrackOption>,
    selectedId: Int,
    audioDelayMs: Long,
    onSelectTrack: (Int) -> Unit,
    onOpenLiveSync: () -> Unit,
    onDismiss: () -> Unit
) {
    AvpDialogContainer(width = 460.dp, verticalSpacing = 12.dp, onDismiss = onDismiss) {
        Text(str(R.string.audio), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)

        Surface(
            onClick = onOpenLiveSync,
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AvpColors.Surface,
                focusedContainerColor = AvpColors.Primary,
                contentColor = AvpColors.TextPrimary,
                focusedContentColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(str(R.string.audio_sync_live), style = MaterialTheme.typography.titleMedium)
                    Text(text = str(R.string.audio_sync_live_hint), style = MaterialTheme.typography.labelMedium, color = AvpColors.TextSecondary)
                }
                Text(
                    text = formatAudioDelayMs(audioDelayMs),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (audioDelayMs == 0L) AvpColors.Secondary else AvpColors.FavoriteGold
                )
            }
        }

        Text(str(R.string.audio_tracks), style = MaterialTheme.typography.labelMedium, color = AvpColors.TextMuted)
        TrackOptionList(tracks = tracks, selectedId = selectedId, emptyText = str(R.string.no_audio_tracks), onSelect = onSelectTrack)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TrackPickerDialog(
    title: String,
    tracks: List<TrackOption>,
    selectedId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AvpDialogContainer(width = 420.dp, verticalSpacing = 10.dp, onDismiss = onDismiss) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
        TrackOptionList(tracks = tracks, selectedId = selectedId, emptyText = str(R.string.no_tracks), onSelect = onSelect)
    }
}
