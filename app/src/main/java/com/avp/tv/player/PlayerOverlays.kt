package com.avp.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import java.util.Locale

/** Title strip of the small floating player. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PipTitleBar(title: String, onExpand: () -> Unit) {
    Surface(
        onClick = onExpand,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF131A2C),
            focusedContainerColor = AvpColors.Primary,
            contentColor = Color.White,
            focusedContentColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PictureInPictureAlt,
                contentDescription = str(R.string.cd_expand),
                tint = AvpColors.Secondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = str(R.string.menu_expand),
                style = MaterialTheme.typography.labelSmall,
                color = AvpColors.TextSecondary
            )
        }
    }
}

/** Shown while the video plays on a Chromecast instead of this screen. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CastBanner(deviceName: String, title: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CastConnected,
                contentDescription = str(R.string.casting),
                tint = AvpColors.Secondary,
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = str(R.string.casting_to, deviceName),
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** A dimmed message over the video with a row of buttons under it. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlaybackNotice(message: String, color: Color, actions: @Composable RowScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.titleLarge, color = color)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
        }
    }
}

// Not inline (unlike Column), so a new percentage recomposes only this label.
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun BufferingLabel(state: State<PlayerUiState>) {
    val current = state.value
    val text = when {
        current.isReconnecting && current.reconnectAttempt > 0 ->
            str(R.string.reconnecting_attempt, current.reconnectAttempt, current.reconnectLimit)
        current.isReconnecting -> str(R.string.reconnecting_stream)
        current.bufferingPercent > 0f && current.bufferingPercent < 99f ->
            str(R.string.buffering_pct, current.bufferingPercent.toInt())
        else -> return
    }
    Column {
        Spacer(Modifier.height(10.dp))
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

/** Back button, title and playback status along the top of the player controls. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlayerTopBar(
    session: PlaybackSession,
    uiState: PlayerUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(HudTopScrimBrush)
            .padding(horizontal = 36.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Touch-friendly Back button (non-focusable so TV D-pad navigation stays unchanged)
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .pointerInput(Unit) {
                    detectTapGestures { onBack() }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = str(R.string.cd_back),
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = session.currentItem.name,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (session.playlist.size > 1) {
                Text(
                    text = if (session.isIptv) str(R.string.channel_x_of_y, session.currentIndex + 1, session.playlist.size) else str(R.string.video_x_of_y, session.currentIndex + 1, session.playlist.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.TextSecondary
                )
            }
        }

        val rateText = remember(uiState.playbackRate) {
            String.format(Locale.US, "%.2gx", uiState.playbackRate)
        }
        val statusText = buildString {
            append(uiState.scaleMode.label)
            uiState.activeBitrateCapLabel?.let { append("  •  ").append(it) }
            append("  •  ").append(rateText)
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelLarge,
            color = AvpColors.Secondary
        )
    }
}

/** Vertical volume level with a mute button, for touch screens. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TabletVolumeBar(percent: Int, isMuted: Boolean, onToggleMute: () -> Unit) {
    val volPct = if (isMuted) 0 else percent.coerceIn(0, 100)
    val volFrac = volPct / 100f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(AvpColors.SurfaceElevated.copy(alpha = 0.92f))
            .border(
                1.dp,
                if (isMuted) AvpColors.Danger.copy(alpha = 0.7f) else AvpColors.Divider,
                RoundedCornerShape(18.dp)
            )
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    if (isMuted) AvpColors.Danger.copy(alpha = 0.25f)
                    else Color.White.copy(alpha = 0.12f)
                )
                .pointerInput(Unit) {
                    detectTapGestures { onToggleMute() }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isMuted || volPct == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (isMuted) str(R.string.cd_unmute) else str(R.string.cd_mute),
                tint = if (isMuted) AvpColors.Danger else AvpColors.Primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(130.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(volFrac)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(AvpColors.Secondary, AvpColors.Primary)
                        )
                    )
            )
        }
        Text(
            text = if (isMuted) str(R.string.cd_mute) else "$volPct%",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (isMuted) AvpColors.Danger else Color.White
        )
    }
}
