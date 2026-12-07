package com.avp.tv.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpColors
import java.util.Locale

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HudIconButton(
    icon: ImageVector,
    contentDescription: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else Color.White.copy(alpha = 0.16f),
            focusedContainerColor = if (primary) AvpColors.PrimaryGlow else AvpColors.Primary,
            contentColor = if (primary) Color(0xFF061124) else Color.White,
            focusedContentColor = Color.White
        ),
        modifier = modifier.size(if (primary) 52.dp else 44.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(if (primary) 28.dp else 22.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HudPillButton(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (highlighted) AvpColors.Secondary.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.14f),
            focusedContainerColor = AvpColors.Primary,
            contentColor = if (highlighted) AvpColors.Secondary else Color.White,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)))
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Centered spinner with optional "Reconnecting" / "Buffering NN%" status text. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlayerBufferingIndicator(uiState: PlayerUiState) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 3.5.dp)
            val statusText = when {
                uiState.isReconnecting -> "Reconnecting stream..."
                uiState.bufferingPercent > 0f && uiState.bufferingPercent < 99f -> "Buffering ${uiState.bufferingPercent.toInt()}%"
                else -> null
            }
            if (statusText != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }
        }
    }
}

/** Full-screen playback error with a button back to the browser. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlayerErrorOverlay(message: String, onExit: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.titleLarge, color = AvpColors.Danger)
            Spacer(Modifier.height(16.dp))
            HudPillButton(icon = Icons.Rounded.PlayArrow, label = "Back to Browser", onClick = onExit)
        }
    }
}

/** Top HUD scrim: title, "Channel/Video N of M", and current scale mode / playback rate. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlayerHudTitleBar(
    session: PlaybackSession,
    uiState: PlayerUiState,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.86f),
                        Color.Black.copy(alpha = 0.42f),
                        Color.Transparent
                    )
                )
            )
            .padding(horizontal = 36.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = session.currentItem.name,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (session.playlist.size > 1) {
                val itemWord = if (session.isIptv) "Channel" else "Video"
                Text(
                    text = "$itemWord ${session.currentIndex + 1} of ${session.playlist.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.TextSecondary
                )
            }
        }

        Text(
            text = "${uiState.scaleMode.label}  •  ${String.format(Locale.US, "%.2gx", uiState.playbackRate)}",
            style = MaterialTheme.typography.labelLarge,
            color = AvpColors.Secondary
        )
    }
}

/** Bottom HUD remote-control row: transport buttons on the left, feature pills on the right. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlayerHudControlBar(
    session: PlaybackSession,
    uiState: PlayerUiState,
    settings: AppSettings,
    playPauseModifier: Modifier,
    onPrevious: () -> Unit,
    onRewind: () -> Unit,
    onPlayPause: () -> Unit,
    onFastForward: () -> Unit,
    onNext: () -> Unit,
    onLastChannel: () -> Unit,
    onEnhance: () -> Unit,
    onAudio: () -> Unit,
    onSubtitles: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleAspect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (session.playlist.size > 1) {
                HudIconButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    onClick = onPrevious
                )
            }
            HudIconButton(
                icon = Icons.Rounded.FastRewind,
                contentDescription = "Rewind",
                onClick = onRewind
            )
            HudIconButton(
                icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "Play/Pause",
                primary = true,
                modifier = playPauseModifier,
                onClick = onPlayPause
            )
            HudIconButton(
                icon = Icons.Rounded.FastForward,
                contentDescription = "Fast Forward",
                onClick = onFastForward
            )
            if (session.playlist.size > 1) {
                HudIconButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    onClick = onNext
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (session.isIptv && session.previousChannelItem != null) {
                HudPillButton(
                    icon = Icons.Rounded.History,
                    label = "Last Ch",
                    onClick = onLastChannel
                )
            }
            val activeEnhCount = settings.activeEnhancementCount
            HudPillButton(
                icon = Icons.Rounded.AutoFixHigh,
                label = if (activeEnhCount > 0) "Enhance ($activeEnhCount)" else "Enhance",
                highlighted = activeEnhCount > 0,
                onClick = onEnhance
            )
            val audioLabel = if (uiState.audioDelayMs != 0L) {
                val sign = if (uiState.audioDelayMs > 0L) "+" else ""
                "Audio (${sign}${uiState.audioDelayMs}ms)"
            } else {
                "Audio"
            }
            HudPillButton(
                icon = Icons.Rounded.Audiotrack,
                label = audioLabel,
                highlighted = uiState.audioDelayMs != 0L,
                onClick = onAudio
            )
            HudPillButton(
                icon = Icons.Rounded.Subtitles,
                label = "Subtitles",
                onClick = onSubtitles
            )
            HudPillButton(
                icon = Icons.Rounded.Speed,
                label = String.format(Locale.US, "%.2gx", uiState.playbackRate),
                onClick = onCycleSpeed
            )
            HudPillButton(
                icon = Icons.Rounded.AspectRatio,
                label = uiState.scaleMode.label,
                onClick = onCycleAspect
            )
        }
    }
}
