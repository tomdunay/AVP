package com.avp.tv.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.theme.AvpColors
import java.util.Locale

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun VideoEnhancementsPanel(
    settings: AppSettings,
    videoFps: Float,
    matchedRefreshHz: Float?,
    onCycleSharpening: () -> Unit,
    onToggleDebanding: () -> Unit,
    onCycleColorPreset: () -> Unit,
    onCycleDeinterlace: () -> Unit,
    onToggleAutoFrameRate: () -> Unit,
    onResetAll: () -> Unit,
    onClose: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(370.dp)
            .background(AvpColors.Background.copy(alpha = 0.88f))
            .border(1.dp, AvpColors.Divider)
            .padding(horizontal = 22.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Video Enhancements",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Text(
                    text = "GPU-accelerated • Toggle one or multiple",
                    style = MaterialTheme.typography.labelMedium,
                    color = AvpColors.Secondary
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        EnhancementOptionRow(
            title = "Video Sharpening",
            subtitle = "VLC sharpen filter for crisper 720p/1080p detail",
            value = settings.sharpeningLevel.label,
            active = settings.sharpeningLevel != SharpeningLevel.OFF,
            modifier = Modifier.focusRequester(firstFocus),
            onClick = onCycleSharpening
        )

        EnhancementOptionRow(
            title = "Cinema Audio Clarity",
            subtitle = "LibVLC equalizer boosting dialogue & warm bass",
            value = if (settings.debandingEnabled) "ON" else "OFF",
            active = settings.debandingEnabled,
            onClick = onToggleDebanding
        )

        EnhancementOptionRow(
            title = "Color & Contrast",
            subtitle = "VLC hardware-friendly tone, gamma & saturation",
            value = settings.colorPreset.label,
            active = settings.colorPreset != ColorPreset.STANDARD,
            onClick = onCycleColorPreset
        )

        EnhancementOptionRow(
            title = "Hardware Deinterlacing",
            subtitle = "Smooths interlaced 1080i / DVD streams",
            value = settings.deinterlaceMode.label,
            active = settings.deinterlaceMode == DeinterlaceMode.ON,
            onClick = onCycleDeinterlace
        )

        val fpsSubtitle = if (settings.autoFrameRateMatch && matchedRefreshHz != null) {
            "Matched ${String.format(Locale.US, "%.2f", matchedRefreshHz)}Hz (Video ${String.format(Locale.US, "%.2f", videoFps)}fps)"
        } else {
            "Matches TV HDMI Hz to video FPS (zero judder)"
        }
        EnhancementOptionRow(
            title = "Auto Frame-Rate Match",
            subtitle = fpsSubtitle,
            value = if (settings.autoFrameRateMatch) "ON" else "OFF",
            active = settings.autoFrameRateMatch,
            onClick = onToggleAutoFrameRate
        )

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onResetAll,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Danger,
                    contentColor = AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset All", style = MaterialTheme.typography.labelLarge)
                }
            }

            Surface(
                onClick = onClose,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Primary,
                    focusedContainerColor = AvpColors.PrimaryGlow,
                    contentColor = Color(0xFF061124),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Box(modifier = Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Text("Done", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun EnhancementOptionRow(
    title: String,
    subtitle: String,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) AvpColors.SurfaceElevated else AvpColors.Surface.copy(alpha = 0.8f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = Color.White,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (active) Border(BorderStroke(1.dp, AvpColors.Secondary.copy(alpha = 0.55f))) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = AvpColors.TextSecondary,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = if (active) AvpColors.Secondary else AvpColors.TextMuted
            )
        }
    }
}
