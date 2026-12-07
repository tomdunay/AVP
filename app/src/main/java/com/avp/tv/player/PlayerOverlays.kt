package com.avp.tv.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.ui.theme.AvpColors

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

    val valueText = when {
        audioDelayMs > 0L -> "+$audioDelayMs ms"
        else -> "$audioDelayMs ms"
    }
    val subtitleText = when {
        audioDelayMs == 0L -> "Synced  •  Use ◀ (−) / ▶ (+) arrows while watching  •  Press Back when done"
        audioDelayMs > 0L -> "Audio Delayed  •  Use ◀ (−) / ▶ (+) arrows while watching  •  Press Back when done"
        else -> "Audio Advanced  •  Use ◀ (−) / ▶ (+) arrows while watching  •  Press Back when done"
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
        Text(
            text = "Live Audio Sync",
            style = MaterialTheme.typography.titleMedium,
            color = AvpColors.TextSecondary
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Surface(
                onClick = onDecrease,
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
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Advance audio (-)", modifier = Modifier.size(26.dp))
                    Text("− 50ms", style = MaterialTheme.typography.titleMedium)
                }
            }

            Text(
                text = valueText,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (audioDelayMs == 0L) AvpColors.Secondary else AvpColors.FavoriteGold
            )

            Surface(
                onClick = onIncrease,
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
                    Text("+ 50ms", style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Delay audio (+)", modifier = Modifier.size(26.dp))
                }
            }
        }

        Text(
            text = subtitleText,
            style = MaterialTheme.typography.labelMedium,
            color = AvpColors.TextSecondary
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
    Column(
        modifier = Modifier
            .width(340.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEB101524))
            .border(BorderStroke(1.5.dp, AvpColors.Primary.copy(alpha = 0.7f)), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "UP NEXT IN ${secondsRemaining}s",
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
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Primary,
                    focusedContainerColor = AvpColors.PrimaryGlow,
                    contentColor = Color.White,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play Now", style = MaterialTheme.typography.labelLarge)
                }
            }
            Surface(
                onClick = onDismiss,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Surface,
                    contentColor = AvpColors.TextSecondary,
                    focusedContentColor = Color.White
                )
            ) {
                Text(
                    text = "Dismiss",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}
