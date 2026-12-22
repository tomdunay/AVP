package com.avp.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.remember
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

internal val HudAccent = Color(0xFF62EDD0)
internal val HudInk = Color(0xFF061B1C)
internal val HudHairline = Color.White.copy(alpha = 0.16f)
private val CompactTransport = staticCompositionLocalOf { false }

// Start transparent even when controls are already requested on the first video frame.
// Keep the same transition through rapid show/hide input so the fade reverses in place.
@Composable
internal fun HudFade(visible: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = visible
    AnimatedVisibility(visibleState = visibility, modifier = modifier, enter = HudEnter, exit = HudExit) {
        content()
    }
}

@Composable
internal fun PlaybackDeck(
    modifier: Modifier,
    timeline: @Composable () -> Unit,
    transport: @Composable () -> Unit,
    tools: @Composable () -> Unit
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = maxWidth < 480.dp
        val short = maxHeight < 390.dp
        val compact = maxWidth < 360.dp || short
        Column(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(HudBottomScrimBrush)
                .padding(horizontal = if (narrow) 14.dp else 36.dp)
                .padding(top = if (short) 18.dp else 48.dp, bottom = if (short) 8.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            timeline()
            Spacer(Modifier.height(if (short) 2.dp else 8.dp))
            CompositionLocalProvider(CompactTransport provides compact) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { transport() }
            }
            Spacer(Modifier.height(if (short) 3.dp else 12.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { tools() }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HudIconButton(
    icon: ImageVector,
    contentDescription: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    seekSeconds: Int? = null,
    onClick: () -> Unit
) {
    val compact = CompactTransport.current
    val size = if (primary) (if (compact) 50.dp else 62.dp) else (if (compact) 42.dp else 50.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) HudAccent else Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = if (primary) HudInk else Color.White,
            focusedContentColor = HudInk
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HudAccent), inset = 3.dp, shape = CircleShape)
        ),
        modifier = modifier.size(size)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (seekSeconds != null) {
                Icon(
                    icon, contentDescription,
                    Modifier.size(if (compact) 34.dp else 40.dp)
                        .scale(if (seekSeconds < 0) 1f else -1f, 1f)
                )
                Text(
                    kotlin.math.abs(seekSeconds).toString(), modifier = Modifier.offset(y = 3.dp),
                    fontSize = if (compact) 10.sp else 12.sp, lineHeight = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Icon(icon, contentDescription, Modifier.size(if (primary) 34.dp else 26.dp))
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HudPillButton(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.035f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (highlighted) HudAccent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.085f),
            focusedContainerColor = Color.White,
            contentColor = if (highlighted) HudAccent else AvpColors.TextPrimary,
            focusedContentColor = HudInk
        ),
        modifier = modifier.heightIn(min = 42.dp)
            .border(1.dp, if (highlighted) HudAccent.copy(alpha = 0.6f) else HudHairline, shape)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
                maxLines = 1, softWrap = false)
        }
    }
}
