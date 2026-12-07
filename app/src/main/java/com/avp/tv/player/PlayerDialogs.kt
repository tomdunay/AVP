package com.avp.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.ui.theme.AvpColors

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
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Audio", style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)

            // Launch live translucent arrow-based Audio Sync overlay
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
                        Text("Audio Sync (Live Adjust)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Use ◀ (−) / ▶ (+) arrows while video plays",
                            style = MaterialTheme.typography.labelMedium,
                            color = AvpColors.TextSecondary
                        )
                    }
                    val syncText = when {
                        audioDelayMs > 0L -> "+$audioDelayMs ms"
                        else -> "$audioDelayMs ms"
                    }
                    Text(
                        text = syncText,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (audioDelayMs == 0L) AvpColors.Secondary else AvpColors.FavoriteGold
                    )
                }
            }

            // --- Audio Tracks ---
            Text("AUDIO TRACKS", style = MaterialTheme.typography.labelMedium, color = AvpColors.TextMuted)
            if (tracks.isEmpty()) {
                Text("No audio tracks available", style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tracks, key = { it.id }) { track ->
                        val isSelected = track.id == selectedId
                        Surface(
                            onClick = { onSelectTrack(track.id) },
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
                                    Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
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
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
            if (tracks.isEmpty()) {
                Text("No tracks available", style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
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
                                    Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
