package com.avp.tv.player

import com.avp.tv.data.model.cleanTitle
import com.avp.tv.ui.theme.LocalModernUi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Speed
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
            containerColor = AvpColors.Surface,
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
    val back = rememberUpdatedState(onBack)
    val playlist = session.playlist.size
    val caption = when {
        session.channelListName != null && session.currentIndex >= 0 ->
            "${session.channelListName}  ·  ${session.currentIndex + 1} / $playlist"
        session.channelListName != null -> "${session.channelListName}  ·  ${str(R.string.channel_list_outside)}"
        playlist > 1 && session.currentIndex >= 0 -> str(if (session.isIptv) R.string.channel_x_of_y else R.string.video_x_of_y,
            session.currentIndex + 1, playlist)
        session.isIptv -> str(R.string.badge_live)
        else -> str(R.string.now_playing)
    }
    val rate = remember(uiState.playbackRate) {
        String.format(Locale.US, "%.2gx", uiState.playbackRate)
    }
    val picture = listOfNotNull(uiState.scaleMode.label, uiState.activeBitrateCapLabel).joinToString(" · ")
    BoxWithConstraints(modifier.fillMaxWidth().background(HudTopScrimBrush)) {
        val narrow = maxWidth < 600.dp
        val short = maxHeight < 390.dp
        val inset = if (narrow) 16.dp else 36.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = inset)
                .padding(top = if (short) 10.dp else 22.dp, bottom = if (short) 18.dp else 46.dp),
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The touch Back target must not enter the TV's directional focus order.
            Box(
                Modifier.size(46.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, HudHairline, CircleShape)
                    .pointerInput(Unit) { detectTapGestures { back.value() } },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.cd_back), Modifier.size(23.dp), Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (h in listOf(6, 12, 9, 5)) {
                            Box(Modifier.size(3.dp, h.dp).background(HudAccent, CircleShape))
                        }
                    }
                    Text(caption.uppercase(), color = HudAccent, fontWeight = FontWeight.Bold,
                        fontSize = 11.sp, letterSpacing = 1.35.sp, lineHeight = 14.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Text(if (LocalModernUi.current && !session.isIptv) cleanTitle(session.currentItem.name) else session.currentItem.name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontSize = if (narrow || short) 18.sp else 25.sp, lineHeight = if (narrow || short) 22.sp else 30.sp,
                    letterSpacing = (-0.45).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (narrow) {
                    Text("$picture  ·  $rate", style = MaterialTheme.typography.labelMedium,
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!narrow) {
                Row(
                    Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * 0.42f)
                        .background(Color(0x73091522), CircleShape).border(1.dp, HudHairline, CircleShape)
                        .padding(horizontal = 15.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(Icons.Rounded.AspectRatio, null, Modifier.size(17.dp), HudAccent)
                    Text(picture, modifier = Modifier.weight(1f, fill = false), color = Color.White,
                        style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 15.dp).background(HudHairline))
                    Icon(Icons.Rounded.Speed, null, Modifier.size(17.dp), HudAccent)
                    Text(rate, color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Vertical volume level with a mute button, for touch screens. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TabletVolumeBar(percent: Int, isMuted: Boolean, onToggleMute: () -> Unit) {
    BoxWithConstraints {
        // Leave the duration and the full width of the seek target unobstructed.
        val compact = maxHeight < 390.dp
        val trackHeight = (maxHeight - if (compact) 315.dp else 395.dp).coerceIn(0.dp, 126.dp)
        val bottomInset = if (compact) 62.dp else 88.dp
        VolumeMeter(percent, isMuted, onToggleMute, trackHeight,
            Modifier.padding(end = if (maxWidth < 480.dp) 12.dp else 30.dp, bottom = bottomInset))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun VolumeMeter(
    percent: Int, isMuted: Boolean, onToggleMute: () -> Unit,
    trackHeight: androidx.compose.ui.unit.Dp, modifier: Modifier
) {
    val toggle = rememberUpdatedState(onToggleMute)
    val volPct = if (isMuted) 0 else percent.coerceIn(0, 100)
    val volFrac = volPct / 100f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .clip(RoundedCornerShape(27.dp))
            .background(Color(0xDA07111B))
            .border(
                1.dp,
                if (isMuted) AvpColors.Danger.copy(alpha = 0.7f) else HudHairline,
                RoundedCornerShape(27.dp)
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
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
                    detectTapGestures { toggle.value() }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isMuted || volPct == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (isMuted) str(R.string.cd_unmute) else str(R.string.cd_mute),
                tint = if (isMuted) AvpColors.Danger else Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        if (trackHeight >= 28.dp) Box(
            modifier = Modifier
                .width(6.dp)
                .height(trackHeight)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(volFrac)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(AvpColors.PrimaryGlow, AvpColors.Primary)))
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
