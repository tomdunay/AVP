package com.avp.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.i18n.str
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

// Keep opacity transitions in sync across the controls, volume and scrub-only overlays.
internal val HudEnter = fadeIn(tween(180, easing = LinearOutSlowInEasing))
internal val HudExit = fadeOut(tween(210, easing = FastOutLinearInEasing))
internal val ScrubFillBrush = Brush.horizontalGradient(listOf(Color(0xFF3B6FD8), AvpColors.Primary))
internal val ScrubOverlayScrimBrush = Brush.verticalGradient(
    0f to Color.Transparent, 0.65f to Color(0xBC060B13), 1f to Color(0xF5060B13)
)
internal val HudTopScrimBrush = Brush.verticalGradient(
    0f to Color(0xEB040911), 0.47f to Color(0xB3040911), 1f to Color.Transparent
)
internal val HudBottomScrimBrush = Brush.verticalGradient(
    0f to Color.Transparent, 0.25f to Color(0x99030911), 0.66f to Color(0xDF030911), 1f to Color(0xF7030911)
)

/**
 * Takes the place of the progress bar on live TV, where there is nothing to seek in.
 * [arrowsChange] shows what Left and Right do, for as long as they change the channel.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LiveBar(arrowsChange: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(38.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val line = Modifier.height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f))
        // Equal halves keep LIVE in the middle, however long the two names are.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(arrowsChange, enter = HudEnter + expandHorizontally(), exit = HudExit + shrinkHorizontally()) {
                Row(Modifier.padding(end = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    ArrowHint(Icons.AutoMirrored.Rounded.ArrowBack)
                    ArrowHint(str(R.string.previous_channel))
                }
            }
            Box(line.weight(1f))
        }
        Text(str(R.string.badge_live), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = 0.7f))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(line.weight(1f))
            AnimatedVisibility(arrowsChange, enter = HudEnter + expandHorizontally(), exit = HudExit + shrinkHorizontally()) {
                Row(Modifier.padding(start = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    ArrowHint(str(R.string.next_channel))
                    ArrowHint(Icons.AutoMirrored.Rounded.ArrowForward)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ArrowHint(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ArrowHint(icon: ImageVector) = Icon(icon, null, Modifier.size(20.dp), tint = Color.White)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun InteractiveScrubBar(
    positionFlow: StateFlow<Long>,
    scrubTargetMs: Long,
    originProgress: Float,
    durationMs: Long,
    deltaMs: Long,
    isScrubbing: Boolean,
    isHolding: Boolean,
    isFocused: Boolean,
    speedTier: Int,
    thumbnail: ImageBitmap?,
    focusable: Boolean,
    onSeekToFraction: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val livePositionMs by positionFlow.collectAsState()
    val displayedPosMs = if (isScrubbing) scrubTargetMs else livePositionMs
    val rawProgress = if (durationMs > 0L) {
        (displayedPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    // Keep animatedProgress as State<Float> so draw/offset lambdas read it without 60fps recomposition!
    val animatedProgressState = animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = if (isScrubbing) Spring.StiffnessMediumLow else Spring.StiffnessHigh
        ),
        label = "scrubProgress"
    )
    val barHeight by animateDpAsState(
        targetValue = if (isFocused || isScrubbing) 7.dp else 4.dp,
        label = "barHeight"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isFocused || isScrubbing) 18.dp else 11.dp,
        label = "thumbSize"
    )
    val density = LocalDensity.current
    // The timestamps flank the track and change width at hour boundaries.
    val startWidth = remember { mutableIntStateOf(0) }
    val endWidth = remember { mutableIntStateOf(0) }
    val clockGap = 14.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusable) Modifier.focusable() else Modifier)
    ) {
        // Floating Preview Window (Live Decoded Frame + Timestamp + Delta + Play Prompt)
        AnimatedVisibility(
            visible = isScrubbing || isFocused,
            enter = HudEnter,
            exit = HudExit
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                val trackWidthPx = constraints.maxWidth.toFloat()
                val cardWidthDp = if (isScrubbing) 224.dp else 184.dp
                val cardWidthPx = with(density) { cardWidthDp.toPx() }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset {
                            val left = startWidth.intValue + clockGap.roundToPx()
                            val right = endWidth.intValue + clockGap.roundToPx()
                            val lineWidth = (trackWidthPx - left - right).coerceAtLeast(0f)
                            val rawX = left + animatedProgressState.value * lineWidth - cardWidthPx / 2f
                            val clampedX = rawX.coerceIn(0f, (trackWidthPx - cardWidthPx).coerceAtLeast(0f))
                            IntOffset(clampedX.roundToInt(), 0)
                        }
                        .width(cardWidthDp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xF50A141E))
                        .border(1.dp, HudAccent.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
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
                                    contentDescription = str(R.string.cd_preview_frame),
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
                                color = HudAccent
                            )
                        }
                    }

                    when {
                        isScrubbing && isHolding && speedTier >= 2 -> {
                            val speedLabel = when (speedTier) {
                                2 -> str(R.string.seek_fast)
                                3 -> str(R.string.seek_faster)
                                else -> str(R.string.seek_turbo)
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
                                text = str(R.string.paused_press_ok),
                                style = MaterialTheme.typography.labelMedium,
                                color = HudAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        isFocused && !isScrubbing -> {
                            Text(
                                text = str(R.string.hold_to_scrub),
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(clockGap)
        ) {
            Text(
                text = FileFormatUtils.formatDuration(displayedPosMs),
                modifier = Modifier.onSizeChanged { startWidth.intValue = it.width },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = if (isScrubbing) HudAccent else Color.White
            )
            // Smooth scrub track with origin marker + glowing thumb (tap or drag to seek on tablets)
            val currentOnSeek by rememberUpdatedState(onSeekToFraction)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .then(
                        if (onSeekToFraction != null && durationMs > 0L) {
                            Modifier
                                .pointerInput(durationMs) {
                                    detectTapGestures { offset ->
                                        if (size.width > 0) {
                                            currentOnSeek?.invoke((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                                        }
                                    }
                                }
                                .pointerInput(durationMs) {
                                    detectHorizontalDragGestures { change, _ ->
                                        change.consume()
                                        if (size.width > 0) {
                                            currentOnSeek?.invoke((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                                        }
                                    }
                                }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.CenterStart
            ) {
                val trackWidthPx = constraints.maxWidth.toFloat()

                val trackColor = Color.White.copy(alpha = if (isFocused || isScrubbing) 0.46f else 0.32f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(barHeight)
                        .clip(CircleShape)
                        .drawBehind {
                            drawRect(color = trackColor)
                            val fillWidth = size.width * animatedProgressState.value.coerceIn(0f, 1f)
                            if (fillWidth > 0f) {
                                drawRoundRect(
                                    brush = ScrubFillBrush,
                                    size = Size(fillWidth, size.height),
                                    cornerRadius = CornerRadius(size.height / 2f)
                                )
                            }
                        }
                )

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
                    Box(
                        modifier = Modifier
                            .offset {
                                val thumbOffsetX = ((animatedProgressState.value * trackWidthPx) - (thumbPx / 2f))
                                    .coerceIn(0f, (trackWidthPx - thumbPx).coerceAtLeast(0f))
                                IntOffset(thumbOffsetX.roundToInt(), 0)
                            }
                            .size(thumbSize)
                            .clip(CircleShape)
                            .background(Color.White)
                            .border(if (isFocused || isScrubbing) 3.dp else 1.dp, HudAccent, CircleShape)
                    )
                }
            }
            Text(
                text = FileFormatUtils.formatDuration(durationMs),
                modifier = Modifier.onSizeChanged { endWidth.intValue = it.width },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = Color(0xFFE0E7EE)
            )
        }
    }
}
