package com.avp.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.ui.theme.AvpColors
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun InteractiveScrubBar(
    animatedProgress: Float,
    originProgress: Float,
    displayedPosMs: Long,
    durationMs: Long,
    deltaMs: Long,
    isScrubbing: Boolean,
    isHolding: Boolean,
    isFocused: Boolean,
    speedTier: Int,
    thumbnail: ImageBitmap?,
    focusable: Boolean,
    modifier: Modifier = Modifier
) {
    val barHeight by animateDpAsState(
        targetValue = if (isFocused || isScrubbing) 10.dp else 6.dp,
        label = "barHeight"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isFocused || isScrubbing) 20.dp else 0.dp,
        label = "thumbSize"
    )
    val density = LocalDensity.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusable) Modifier.focusable() else Modifier)
    ) {
        // Floating Preview Window (Live Decoded Frame + Timestamp + Delta + Play Prompt)
        AnimatedVisibility(
            visible = isScrubbing || isFocused,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                val trackWidthPx = constraints.maxWidth.toFloat()
                val cardWidthDp = if (isScrubbing) 224.dp else 184.dp
                val cardWidthPx = with(density) { cardWidthDp.toPx() }
                val rawX = (animatedProgress * trackWidthPx) - (cardWidthPx / 2f)
                val clampedX = rawX.coerceIn(0f, (trackWidthPx - cardWidthPx).coerceAtLeast(0f))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset { IntOffset(clampedX.roundToInt(), 0) }
                        .width(cardWidthDp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AvpColors.SurfaceElevated.copy(alpha = 0.96f))
                        .border(1.5.dp, AvpColors.Primary.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                        .padding(6.dp)
                ) {
                    if (isScrubbing) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(118.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbnail != null) {
                                Image(
                                    bitmap = thumbnail,
                                    contentDescription = "Preview frame",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = AvpColors.Primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = FileFormatUtils.formatDuration(displayedPosMs),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        if (isScrubbing && deltaMs != 0L) {
                            val sign = if (deltaMs > 0L) "+" else "-"
                            Text(
                                text = "$sign${FileFormatUtils.formatDuration(abs(deltaMs))}",
                                style = MaterialTheme.typography.labelLarge,
                                color = AvpColors.Secondary
                            )
                        }
                    }

                    when {
                        isScrubbing && isHolding && speedTier >= 2 -> {
                            val speedLabel = when (speedTier) {
                                2 -> "FAST"
                                3 -> "FASTER"
                                else -> "TURBO"
                            }
                            Text(
                                text = if (deltaMs >= 0) "⏩ $speedLabel" else "⏪ $speedLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.FavoriteGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        isScrubbing && !isHolding -> {
                            Text(
                                text = "PAUSED  •  Press OK to Play",
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.Secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        isFocused && !isScrubbing -> {
                            Text(
                                text = "Hold ◀ / ▶ to scrub fast",
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Timestamp header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = FileFormatUtils.formatDuration(displayedPosMs),
                style = MaterialTheme.typography.labelLarge,
                color = if (isScrubbing) AvpColors.Secondary else Color.White
            )
            Text(
                text = FileFormatUtils.formatDuration(durationMs),
                style = MaterialTheme.typography.labelLarge,
                color = AvpColors.TextSecondary
            )
        }

        Spacer(Modifier.height(8.dp))

        // Smooth scrub track with origin marker + glowing thumb
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val trackWidthPx = constraints.maxWidth.toFloat()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (isFocused || isScrubbing) 0.30f else 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(AvpColors.Primary, AvpColors.Secondary)
                            )
                        )
                )
            }

            if (isScrubbing && durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((originProgress * trackWidthPx).roundToInt(), 0) }
                        .width(3.dp)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.7f))
                )
            }

            if (thumbSize > 0.dp) {
                val thumbPx = with(density) { thumbSize.toPx() }
                val thumbOffsetX = ((animatedProgress * trackWidthPx) - (thumbPx / 2f))
                    .coerceIn(0f, (trackWidthPx - thumbPx).coerceAtLeast(0f))
                Box(
                    modifier = Modifier
                        .offset { IntOffset(thumbOffsetX.roundToInt(), 0) }
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(3.dp, AvpColors.Primary, CircleShape)
                )
            }
        }
    }
}
