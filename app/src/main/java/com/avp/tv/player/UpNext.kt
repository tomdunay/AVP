package com.avp.tv.player

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun UpNextOverlaySlot(
    positionFlow: StateFlow<Long>,
    durationMs: Long,
    nextTitle: String,
    onPlayNow: () -> Unit,
    onDismiss: () -> Unit,
    onVisibilityChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    // Only emit when secondsRemaining actually changes (0 recompositions until final 30s, then 1Hz)
    val secondsRemaining by remember(positionFlow, durationMs) {
        positionFlow.map { pos ->
            val rem = if (pos > 0L) (durationMs - pos).coerceAtLeast(0L) else -1L
            if (rem in 1_000L..30_000L) ((rem + 999L) / 1000L).toInt().coerceAtLeast(1) else null
        }.distinctUntilChanged()
    }.collectAsState(initial = null)
    val show = secondsRemaining != null
    LaunchedEffect(show) {
        onVisibilityChanged(show)
    }
    DisposableEffect(Unit) {
        onDispose { onVisibilityChanged(false) }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = show,
        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        modifier = modifier
    ) {
        UpNextCornerCard(
            nextTitle = nextTitle,
            secondsRemaining = secondsRemaining ?: 1,
            onPlayNow = onPlayNow,
            onDismiss = onDismiss
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun UpNextCornerCard(
    nextTitle: String,
    secondsRemaining: Int,
    onPlayNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val playNowFocus = remember { FocusRequester() }
    val playNow by rememberUpdatedState(onPlayNow)
    LaunchedEffect(Unit) { playNowFocus.requestFocus() }
    Column(
        modifier = Modifier
            .width(340.dp)
            // A tap on the title/countdown also plays the episode. Child buttons
            // consume their own gestures first, including Dismiss.
            .pointerInput(Unit) { detectTapGestures(onTap = { playNow() }) }
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEB101524))
            .border(BorderStroke(1.5.dp, AvpColors.Primary.copy(alpha = 0.7f)), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = str(R.string.up_next_in, secondsRemaining),
            style = MaterialTheme.typography.labelMedium,
            color = AvpColors.Secondary,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = nextTitle,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onPlayNow,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Primary,
                    focusedContainerColor = AvpColors.PrimaryGlow,
                    contentColor = Color.White,
                    focusedContentColor = Color.White
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, Color.White))
                ),
                modifier = Modifier.weight(1f).focusRequester(playNowFocus)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str(R.string.play_now), style = MaterialTheme.typography.labelLarge)
                }
            }
            Surface(
                onClick = onDismiss,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextSecondary,
                    focusedContentColor = Color.White
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, Color.White))
                )
            ) {
                Text(
                    text = str(R.string.action_dismiss),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}
