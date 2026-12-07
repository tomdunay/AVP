package com.avp.tv.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ItemContextDialog(
    item: NetworkFileItem,
    isFavorite: Boolean,
    isWatched: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayFromBeginning: () -> Unit,
    onToggleWatched: () -> Unit,
    onRequestDelete: () -> Unit
) {
    // Guard against the trailing ACTION_UP from the user's long-press OK key
    // accidentally triggering the first menu item the moment the dialog opens!
    var hasSeenFreshKeyDown by remember { mutableStateOf(false) }
    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { firstItemFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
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
                                if (native.repeatCount == 0) {
                                    hasSeenFreshKeyDown = true
                                } else if (!hasSeenFreshKeyDown) {
                                    // Swallow key-repeat events still coming from the long-press
                                    return@onPreviewKeyEvent true
                                }
                            }
                            android.view.KeyEvent.ACTION_UP -> {
                                if (!hasSeenFreshKeyDown) {
                                    // Swallow the trailing release of the long-press!
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                    }
                    false
                }
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleLarge,
                color = AvpColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))

            DialogActionRow(
                icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                label = if (isFavorite) "Remove from Favorites" else "Pin to Favorites",
                modifier = Modifier.focusRequester(firstItemFocus),
                onClick = onToggleFavorite
            )

            if (!item.isDirectory) {
                DialogActionRow(
                    icon = Icons.Rounded.PlayArrow,
                    label = "Play From Beginning",
                    onClick = onPlayFromBeginning
                )
                DialogActionRow(
                    icon = Icons.Rounded.CheckCircle,
                    label = if (isWatched) "Mark as Unwatched" else "Mark as Watched",
                    onClick = onToggleWatched
                )
            }

            DialogActionRow(
                icon = Icons.Rounded.DeleteForever,
                label = if (item.isDirectory) "Delete Folder" else "Delete File",
                danger = true,
                onClick = onRequestDelete
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DeleteConfirmationDialog(
    item: NetworkFileItem,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { cancelFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = AvpColors.Danger,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = if (item.isDirectory) "Delete Folder?" else "Delete File?",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AvpColors.TextPrimary
                )
            }

            Text(
                text = if (item.isDirectory) {
                    "Do you really want to delete \"${item.name}\" and all subfolders and files inside it? This cannot be undone."
                } else {
                    "Do you really want to delete \"${item.name}\"? This cannot be undone."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = AvpColors.TextSecondary
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f).focusRequester(cancelFocus)
                ) {
                    Box(modifier = Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                        Text("Cancel", style = MaterialTheme.typography.titleMedium)
                    }
                }

                Surface(
                    onClick = onConfirmDelete,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Danger.copy(alpha = 0.22f),
                        focusedContainerColor = AvpColors.Danger,
                        contentColor = AvpColors.Danger,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(modifier = Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                        Text("Yes, Delete", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DialogActionRow(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (danger) AvpColors.Danger.copy(alpha = 0.14f) else AvpColors.Surface,
            focusedContainerColor = if (danger) AvpColors.Danger else AvpColors.Primary,
            contentColor = if (danger) AvpColors.Danger else AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text = label, style = MaterialTheme.typography.titleMedium)
        }
    }
}
