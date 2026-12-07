package com.avp.tv.ui.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AddM3uDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(500.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Add Custom M3U Playlist", style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("M3U / M3U8 URL (https://...)") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AvpColors.Primary,
                    unfocusedBorderColor = AvpColors.Divider,
                    focusedTextColor = AvpColors.TextPrimary,
                    unfocusedTextColor = AvpColors.TextPrimary,
                    cursorColor = AvpColors.Primary
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    onClick = onDismiss,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    )
                ) {
                    Text("Cancel", modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                Spacer(Modifier.width(10.dp))
                Surface(
                    onClick = { if (url.isNotBlank()) onAdd(url) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Primary,
                        focusedContainerColor = AvpColors.PrimaryGlow,
                        contentColor = Color(0xFF061124),
                        focusedContentColor = Color.White
                    )
                ) {
                    Text("Import", modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ChannelContextDialog(
    title: String,
    pinLabel: String,
    isPinnedTop: Boolean,
    favoriteLabel: String,
    isFavorite: Boolean,
    hideLabel: String? = null,
    isHidden: Boolean = false,
    onDismiss: () -> Unit,
    onTogglePinTop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleHide: (() -> Unit)? = null
) {
    var hasSeenFreshKeyDown by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    val isSelectKey = native.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                        native.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                        native.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
                    if (isSelectKey) {
                        when (native.action) {
                            android.view.KeyEvent.ACTION_DOWN -> {
                                if (native.repeatCount == 0) hasSeenFreshKeyDown = true
                                else if (!hasSeenFreshKeyDown) return@onPreviewKeyEvent true
                            }
                            android.view.KeyEvent.ACTION_UP -> {
                                if (!hasSeenFreshKeyDown) return@onPreviewKeyEvent true
                            }
                        }
                    }
                    false
                }
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary, maxLines = 2)
            Spacer(Modifier.height(2.dp))

            Surface(
                onClick = onTogglePinTop,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Surface,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = if (isPinnedTop) AvpColors.PrimaryGlow else AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(firstFocus)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = pinLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            Surface(
                onClick = onToggleFavorite,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Surface,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = if (isFavorite) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = favoriteLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            if (hideLabel != null && onToggleHide != null) {
                Surface(
                    onClick = onToggleHide,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Danger,
                        contentColor = if (isHidden) AvpColors.Secondary else AvpColors.TextSecondary,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = hideLabel,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}
